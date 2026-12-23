// TapFlow Sync API — Cloudflare Worker (single-file, no npm deps)
// Endpoints:
//   GET  /health
//   POST /auth/register  { email, password }
//   POST /auth/login     { email, password } -> { token }
//   GET  /scripts        (auth) -> list of scripts
//   GET  /scripts/:id    (auth) -> script
//   PUT  /scripts/:id    (auth) body = script JSON
//   DELETE /scripts/:id  (auth)
//   POST /backup         (auth) body = zip bytes -> stores in R2
//   GET  /backup         (auth) -> latest zip
//
// Segredo obrigatório: wrangler secret put JWT_SECRET
// (sem ele o worker responde 500 e não emite/aceita tokens).

const MAX_JSON_BYTES = 512 * 1024;
const MAX_BACKUP_BYTES = 10 * 1024 * 1024;
const MAX_PASSWORD_LEN = 128;
const MAX_SCRIPT_UPDATED_SKEW_MS = 60_000;
const BACKUPS_TO_KEEP = 10;
const AUTH_RATE_LIMIT = 10;
const AUTH_RATE_WINDOW_MS = 60_000;

function cors(env) {
  const origin = (env && env.CORS_ORIGIN) || "https://vitortsouza.github.io";
  return {
    "Access-Control-Allow-Origin": origin,
    "Access-Control-Allow-Methods": "GET,POST,PUT,DELETE,OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type,Authorization",
    "Vary": "Origin",
  };
}

function json(data, status = 200, env = null) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", ...cors(env) },
  });
}

function err(msg, status = 400, env = null) {
  return json({ error: msg }, status, env);
}

// ---- Crypto helpers (Web Crypto) ----
function bytesToHex(bytes) {
  return Array.from(bytes).map((b) => b.toString(16).padStart(2, "0")).join("");
}

function hexToBytes(hex) {
  return new Uint8Array(hex.match(/.{2}/g).map((h) => parseInt(h, 16)));
}

function timingSafeEqualHex(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

function b64urlEncode(str) {
  return btoa(str).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function b64urlDecode(str) {
  const pad = str.length % 4 === 0 ? "" : "=".repeat(4 - (str.length % 4));
  return atob(str.replace(/-/g, "+").replace(/_/g, "/") + pad);
}

async function hashPassword(password) {
  const enc = new TextEncoder();
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const key = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" },
    key,
    256
  );
  return `${bytesToHex(salt)}:${bytesToHex(new Uint8Array(bits))}`;
}

async function verifyPassword(password, stored) {
  if (typeof stored !== "string") return false;
  const [saltHex, hashHex] = stored.split(":");
  if (!saltHex || !hashHex || saltHex.length % 2 !== 0 || hashHex.length % 2 !== 0) return false;
  try {
    const salt = hexToBytes(saltHex);
    const enc = new TextEncoder();
    const key = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
    const bits = await crypto.subtle.deriveBits(
      { name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" },
      key,
      256
    );
    return timingSafeEqualHex(bytesToHex(new Uint8Array(bits)), hashHex);
  } catch {
    return false;
  }
}

async function signToken(payload, secret) {
  const enc = new TextEncoder();
  const header = b64urlEncode(JSON.stringify({ alg: "HS256", typ: "JWT" }));
  const body = b64urlEncode(JSON.stringify(payload));
  const data = `${header}.${body}`;
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(data));
  const sigB64 = b64urlEncode(String.fromCharCode(...new Uint8Array(sig)));
  return `${data}.${sigB64}`;
}

async function verifyToken(token, secret) {
  try {
    const parts = token.split(".");
    if (parts.length !== 3) return null;
    const [header, body, sig] = parts;
    const enc = new TextEncoder();
    const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
    const pad = sig.length % 4 === 0 ? "" : "=".repeat(4 - (sig.length % 4));
    const sigBytes = Uint8Array.from(
      atob(sig.replace(/-/g, "+").replace(/_/g, "/") + pad),
      (c) => c.charCodeAt(0)
    );
    const ok = await crypto.subtle.verify("HMAC", key, sigBytes, enc.encode(`${header}.${body}`));
    if (!ok) return null;
    const payload = JSON.parse(b64urlDecode(body));
    if (typeof payload.exp !== "number" || Date.now() / 1000 > payload.exp) return null;
    return payload;
  } catch {
    return null;
  }
}

function jwtSecret(env) {
  const s = env && env.JWT_SECRET;
  return typeof s === "string" && s.length >= 32 ? s : null;
}

// ---- Rate limit simples por isolate (best-effort contra forca bruta) ----
const authHits = new Map();

function tooManyAuthAttempts(request) {
  const ip = request.headers.get("CF-Connecting-IP") || "unknown";
  const now = Date.now();
  const entry = authHits.get(ip);
  if (!entry || now - entry.start > AUTH_RATE_WINDOW_MS) {
    authHits.set(ip, { start: now, count: 1 });
    if (authHits.size > 5000) {
      for (const [k, v] of authHits) {
        if (now - v.start > AUTH_RATE_WINDOW_MS) authHits.delete(k);
      }
    }
    return false;
  }
  entry.count++;
  return entry.count > AUTH_RATE_LIMIT;
}

// ---- Input validation ----
function validEmail(email) {
  return typeof email === "string" && email.length <= 254 &&
    /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email);
}

function validPassword(password) {
  return typeof password === "string" && password.length >= 6 && password.length <= MAX_PASSWORD_LEN;
}

async function readJsonBody(request, maxBytes) {
  const len = request.headers.get("Content-Length");
  if (len && Number(len) > maxBytes) return { error: "payload too large", status: 413 };
  const text = await request.text();
  if (text.length > maxBytes) return { error: "payload too large", status: 413 };
  try {
    const data = JSON.parse(text);
    if (!data || typeof data !== "object" || Array.isArray(data)) {
      return { error: "invalid json", status: 400 };
    }
    return { data };
  } catch {
    return { error: "invalid json", status: 400 };
  }
}

// ---- DB helpers ----
async function getUser(env, email) {
  // COLLATE NOCASE: contas antigas podem ter sido criadas com maiusculas no email
  return env.DB.prepare("SELECT id, email, password_hash FROM users WHERE email = ? COLLATE NOCASE")
    .bind(email).first();
}

async function createUser(env, email, passwordHash) {
  const id = crypto.randomUUID();
  await env.DB.prepare("INSERT INTO users (id, email, password_hash, created_at) VALUES (?,?,?,?)")
    .bind(id, email, passwordHash, Date.now()).run();
  return id;
}

// ---- Auth middleware ----
async function authenticate(request, env) {
  const secret = jwtSecret(env);
  if (!secret) return { error: "server misconfigured", status: 500 };
  const auth = request.headers.get("Authorization") || "";
  const m = auth.match(/^Bearer\s+(.+)$/i);
  if (!m) return { error: "unauthorized", status: 401 };
  const payload = await verifyToken(m[1], secret);
  if (!payload || typeof payload.sub !== "string" || !payload.sub) {
    return { error: "unauthorized", status: 401 };
  }
  return { userId: payload.sub };
}

let schemaReady = false;

async function ensureSchema(env) {
  if (schemaReady) return;
  await env.DB.prepare(`CREATE TABLE IF NOT EXISTS users (
    id TEXT PRIMARY KEY,
    email TEXT UNIQUE NOT NULL,
    password_hash TEXT NOT NULL,
    created_at INTEGER NOT NULL
  )`).run();
  await env.DB.prepare(`CREATE TABLE IF NOT EXISTS scripts (
    id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    data TEXT NOT NULL,
    updated_at INTEGER NOT NULL,
    PRIMARY KEY (user_id, id)
  )`).run();
  await env.DB.prepare(`CREATE TABLE IF NOT EXISTS backups (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id TEXT NOT NULL,
    r2_key TEXT NOT NULL,
    created_at INTEGER NOT NULL
  )`).run();
  schemaReady = true;
}

async function handle(request, env) {
  const url = new URL(request.url);
  // aceita /v1/... e tambem os caminhos antigos sem versao
  const path = url.pathname.replace(/^\/v1(?=\/|$)/, "") || "/";
  const method = request.method;

  if (method === "OPTIONS") {
    return new Response(null, { status: 204, headers: cors(env) });
  }

  if (!jwtSecret(env)) {
    return err("server misconfigured: JWT_SECRET missing", 500, env);
  }

  await ensureSchema(env);

  if (path === "/health" && method === "GET") {
    return json({ status: "ok", version: "1.1.0" }, 200, env);
  }

  if (path === "/auth/register" && method === "POST") {
    if (tooManyAuthAttempts(request)) return err("too many attempts", 429, env);
    const parsed = await readJsonBody(request, MAX_JSON_BYTES);
    if (parsed.error) return err(parsed.error, parsed.status, env);
    const email = String(parsed.data.email || "").trim().toLowerCase();
    const password = parsed.data.password;
    if (!validEmail(email)) return err("invalid email", 400, env);
    if (!validPassword(password)) return err("password must have 6 to 128 characters", 400, env);
    const existing = await getUser(env, email);
    if (existing) return err("user already exists", 409, env);
    const hash = await hashPassword(password);
    let id;
    try {
      id = await createUser(env, email, hash);
    } catch {
      return err("user already exists", 409, env);
    }
    const token = await signToken(
      { sub: id, email, exp: Math.floor(Date.now() / 1000) + 86400 * 30 },
      jwtSecret(env)
    );
    return json({ token, userId: id }, 200, env);
  }

  if (path === "/auth/login" && method === "POST") {
    if (tooManyAuthAttempts(request)) return err("too many attempts", 429, env);
    const parsed = await readJsonBody(request, MAX_JSON_BYTES);
    if (parsed.error) return err(parsed.error, parsed.status, env);
    const email = String(parsed.data.email || "").trim().toLowerCase();
    const password = parsed.data.password;
    if (!validEmail(email) || typeof password !== "string" || password.length > MAX_PASSWORD_LEN) {
      return err("invalid credentials", 401, env);
    }
    const user = await getUser(env, email);
    if (!user) return err("invalid credentials", 401, env);
    const ok = await verifyPassword(password, user.password_hash);
    if (!ok) return err("invalid credentials", 401, env);
    const token = await signToken(
      { sub: user.id, email: user.email, exp: Math.floor(Date.now() / 1000) + 86400 * 30 },
      jwtSecret(env)
    );
    return json({ token, userId: user.id }, 200, env);
  }

  const auth = await authenticate(request, env);
  if (!auth.userId) return err(auth.error || "unauthorized", auth.status || 401, env);
  const userId = auth.userId;

  if (path === "/scripts" && method === "GET") {
    const r = await env.DB.prepare("SELECT id, data, updated_at FROM scripts WHERE user_id = ? ORDER BY updated_at DESC")
      .bind(userId).all();
    const scripts = [];
    for (const row of r.results || []) {
      try {
        scripts.push({ id: row.id, data: JSON.parse(row.data), updatedAt: row.updated_at });
      } catch {
        // linha corrompida nao derruba a listagem inteira
      }
    }
    return json({ scripts }, 200, env);
  }

  const getMatch = path.match(/^\/scripts\/([^/]+)$/);

  if (getMatch && method === "GET") {
    const id = decodeURIComponent(getMatch[1]);
    const row = await env.DB.prepare("SELECT id, data, updated_at FROM scripts WHERE user_id = ? AND id = ?")
      .bind(userId, id).first();
    if (!row) return err("not found", 404, env);
    try {
      return json({ id: row.id, data: JSON.parse(row.data), updatedAt: row.updated_at }, 200, env);
    } catch {
      return err("corrupted data", 500, env);
    }
  }

  if (getMatch && method === "PUT") {
    const id = decodeURIComponent(getMatch[1]);
    if (id.length > 128) return err("invalid id", 400, env);
    const parsed = await readJsonBody(request, MAX_JSON_BYTES);
    if (parsed.error) return err(parsed.error, parsed.status, env);
    const body = parsed.data;
    if (!Array.isArray(body.steps)) return err("invalid script: steps required", 400, env);
    body.id = id;
    const now = Date.now();
    const incoming = (typeof body.updatedAt === "number" && Number.isFinite(body.updatedAt) && body.updatedAt > 0)
      ? body.updatedAt : now;
    // nao aceita data futura (evita vencer conflitos para sempre com relogio errado)
    const updatedAt = Math.min(incoming, now + MAX_SCRIPT_UPDATED_SKEW_MS);
    await env.DB.prepare(
      "INSERT INTO scripts (id, user_id, data, updated_at) VALUES (?,?,?,?) ON CONFLICT(user_id, id) DO UPDATE SET data=excluded.data, updated_at=excluded.updated_at"
    ).bind(id, userId, JSON.stringify(body), updatedAt).run();
    return json({ id, updatedAt }, 200, env);
  }

  if (getMatch && method === "DELETE") {
    const id = decodeURIComponent(getMatch[1]);
    await env.DB.prepare("DELETE FROM scripts WHERE user_id = ? AND id = ?").bind(userId, id).run();
    return json({ ok: true }, 200, env);
  }

  if (path === "/backup" && method === "POST") {
    const len = request.headers.get("Content-Length");
    if (len && Number(len) > MAX_BACKUP_BYTES) return err("backup too large", 413, env);
    const bytes = await request.arrayBuffer();
    if (bytes.byteLength === 0 || bytes.byteLength > MAX_BACKUP_BYTES) {
      return err(bytes.byteLength === 0 ? "empty backup" : "backup too large", 400, env);
    }
    const key = `backups/${userId}/${Date.now()}.zip`;
    await env.FILES.put(key, bytes, { httpMetadata: { contentType: "application/zip" } });
    await env.DB.prepare("INSERT INTO backups (user_id, r2_key, created_at) VALUES (?,?,?)")
      .bind(userId, key, Date.now()).run();
    // retencao: mantem apenas os ultimos backups
    const old = await env.DB.prepare(
      "SELECT id, r2_key FROM backups WHERE user_id = ? ORDER BY created_at DESC LIMIT -1 OFFSET ?"
    ).bind(userId, BACKUPS_TO_KEEP).all();
    for (const row of old.results || []) {
      try { await env.FILES.delete(row.r2_key); } catch {}
      await env.DB.prepare("DELETE FROM backups WHERE id = ? AND user_id = ?").bind(row.id, userId).run();
    }
    return json({ key }, 200, env);
  }

  if (path === "/backup" && method === "GET") {
    const row = await env.DB.prepare("SELECT r2_key FROM backups WHERE user_id = ? ORDER BY created_at DESC LIMIT 1")
      .bind(userId).first();
    if (!row) return err("no backup", 404, env);
    const obj = await env.FILES.get(row.r2_key);
    if (!obj) return err("backup missing", 404, env);
    return new Response(obj.body, {
      headers: {
        "Content-Type": "application/zip",
        "Content-Disposition": "attachment; filename=\"tapflow-backup.zip\"",
        ...cors(env),
      },
    });
  }

  return err("not found", 404, env);
}

export default {
  async fetch(request, env, ctx) {
    try {
      return await handle(request, env);
    } catch (e) {
      console.error("tapflow-sync error", e && e.stack ? e.stack : e);
      return err("internal error", 500, env);
    }
  },
};

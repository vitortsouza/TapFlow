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

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET,POST,PUT,DELETE,OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type,Authorization",
};

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", ...CORS },
  });
}

function err(msg, status = 400) {
  return json({ error: msg }, status);
}

// ---- Crypto helpers (Web Crypto) ----
async function hashPassword(password) {
  const enc = new TextEncoder();
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const key = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" },
    key,
    256
  );
  const hash = new Uint8Array(bits);
  const saltHex = Array.from(salt).map((b) => b.toString(16).padStart(2, "0")).join("");
  const hashHex = Array.from(hash).map((b) => b.toString(16).padStart(2, "0")).join("");
  return `${saltHex}:${hashHex}`;
}

async function verifyPassword(password, stored) {
  const [saltHex, hashHex] = stored.split(":");
  if (!saltHex || !hashHex) return false;
  const salt = new Uint8Array(saltHex.match(/.{2}/g).map((h) => parseInt(h, 16)));
  const enc = new TextEncoder();
  const key = await crypto.subtle.importKey("raw", enc.encode(password), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "PBKDF2", salt, iterations: 100000, hash: "SHA-256" },
    key,
    256
  );
  const hash = new Uint8Array(bits);
  const computed = Array.from(hash).map((b) => b.toString(16).padStart(2, "0")).join("");
  return computed === hashHex;
}

async function signToken(payload, secret) {
  const enc = new TextEncoder();
  const header = btoa(JSON.stringify({ alg: "HS256", typ: "JWT" })).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
  const body = btoa(JSON.stringify(payload)).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
  const data = `${header}.${body}`;
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(data));
  const sigB64 = btoa(String.fromCharCode(...new Uint8Array(sig))).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
  return `${data}.${sigB64}`;
}

async function verifyToken(token, secret) {
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  const [header, body, sig] = parts;
  const enc = new TextEncoder();
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
  const sigBytes = Uint8Array.from(atob(sig.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
  const ok = await crypto.subtle.verify("HMAC", key, sigBytes, enc.encode(`${header}.${body}`));
  if (!ok) return null;
  const payload = JSON.parse(atob(body.replace(/-/g, "+").replace(/_/g, "/")));
  if (payload.exp && Date.now() / 1000 > payload.exp) return null;
  return payload;
}

// ---- DB helpers ----
async function db(env) {
  return env.DB;
}

async function getUser(env, email) {
  const r = await env.DB.prepare("SELECT id, email, password_hash FROM users WHERE email = ?").bind(email).first();
  return r;
}

async function createUser(env, email, passwordHash) {
  const id = crypto.randomUUID();
  await env.DB.prepare("INSERT INTO users (id, email, password_hash, created_at) VALUES (?,?,?,?)")
    .bind(id, email, passwordHash, Date.now()).run();
  return id;
}

// ---- Auth middleware ----
async function authenticate(request, env) {
  const auth = request.headers.get("Authorization") || "";
  const m = auth.match(/^Bearer\s+(.+)$/i);
  if (!m) return null;
  const payload = await verifyToken(m[1], env.JWT_SECRET || "tapflow-dev-secret-change-me");
  if (!payload || !payload.sub) return null;
  return payload.sub;
}

async function ensureSchema(env) {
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
}

// ---- Router ----
export default {
  async fetch(request, env, ctx) {
    await ensureSchema(env);
    const url = new URL(request.url);
    const path = url.pathname;
    const method = request.method;

    if (method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS });
    }

    // Health
    if (path === "/health" && method === "GET") {
      return json({ status: "ok", version: "1.0.0" });
    }

    // Register
    if (path === "/auth/register" && method === "POST") {
      let body;
      try { body = await request.json(); } catch { return err("invalid json"); }
      const { email, password } = body || {};
      if (!email || !password || password.length < 6) return err("email and password (>=6) required");
      const existing = await getUser(env, email);
      if (existing) return err("user already exists", 409);
      const hash = await hashPassword(password);
      const id = await createUser(env, email, hash);
      const token = await signToken({ sub: id, email, exp: Math.floor(Date.now() / 1000) + 86400 * 30 }, env.JWT_SECRET || "tapflow-dev-secret-change-me");
      return json({ token, userId: id });
    }

    // Login
    if (path === "/auth/login" && method === "POST") {
      let body;
      try { body = await request.json(); } catch { return err("invalid json"); }
      const { email, password } = body || {};
      if (!email || !password) return err("email and password required");
      const user = await getUser(env, email);
      if (!user) return err("invalid credentials", 401);
      const ok = await verifyPassword(password, user.password_hash);
      if (!ok) return err("invalid credentials", 401);
      const token = await signToken({ sub: user.id, email, exp: Math.floor(Date.now() / 1000) + 86400 * 30 }, env.JWT_SECRET || "tapflow-dev-secret-change-me");
      return json({ token, userId: user.id });
    }

    // All other routes require auth
    const userId = await authenticate(request, env);
    if (!userId) return err("unauthorized", 401);

    // List scripts
    if (path === "/scripts" && method === "GET") {
      const r = await env.DB.prepare("SELECT id, data, updated_at FROM scripts WHERE user_id = ? ORDER BY updated_at DESC")
        .bind(userId).all();
      const scripts = (r.results || []).map((row) => ({ id: row.id, data: JSON.parse(row.data), updatedAt: row.updated_at }));
      return json({ scripts });
    }

    // Get script
    const getMatch = path.match(/^\/scripts\/([^/]+)$/);
    if (getMatch && method === "GET") {
      const id = decodeURIComponent(getMatch[1]);
      const row = await env.DB.prepare("SELECT id, data, updated_at FROM scripts WHERE user_id = ? AND id = ?")
        .bind(userId, id).first();
      if (!row) return err("not found", 404);
      return json({ id: row.id, data: JSON.parse(row.data), updatedAt: row.updated_at });
    }

    // Create/update script
    if (getMatch && method === "PUT") {
      const id = decodeURIComponent(getMatch[1]);
      let body;
      try { body = await request.json(); } catch { return err("invalid json"); }
      const now = Date.now();
      const incoming = (body && typeof body.updatedAt === "number" && body.updatedAt > 0) ? body.updatedAt : now;
      const updatedAt = incoming;
      await env.DB.prepare(
        "INSERT INTO scripts (id, user_id, data, updated_at) VALUES (?,?,?,?) ON CONFLICT(user_id, id) DO UPDATE SET data=excluded.data, updated_at=excluded.updated_at"
      ).bind(id, userId, JSON.stringify(body), updatedAt).run();
      return json({ id, updatedAt });
    }

    // Delete script
    if (getMatch && method === "DELETE") {
      const id = decodeURIComponent(getMatch[1]);
      await env.DB.prepare("DELETE FROM scripts WHERE user_id = ? AND id = ?").bind(userId, id).run();
      return json({ ok: true });
    }

    // Backup: store zip in R2
    if (path === "/backup" && method === "POST") {
      const bytes = await request.arrayBuffer();
      const key = `backups/${userId}/${Date.now()}.zip`;
      await env.FILES.put(key, bytes, { httpMetadata: { contentType: "application/zip" } });
      // Track latest
      await env.DB.prepare(
        "INSERT INTO backups (user_id, r2_key, created_at) VALUES (?,?,?)"
      ).bind(userId, key, Date.now()).run();
      return json({ key });
    }

    // Backup: get latest
    if (path === "/backup" && method === "GET") {
      const row = await env.DB.prepare("SELECT r2_key FROM backups WHERE user_id = ? ORDER BY created_at DESC LIMIT 1")
        .bind(userId).first();
      if (!row) return err("no backup", 404);
      const obj = await env.FILES.get(row.r2_key);
      if (!obj) return err("backup missing", 404);
      return new Response(obj.body, {
        headers: { "Content-Type": "application/zip", "Content-Disposition": "attachment; filename=\"tapflow-backup.zip\"", ...CORS },
      });
    }

    return err("not found", 404);
  },
};

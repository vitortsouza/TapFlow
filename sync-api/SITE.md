# TapFlow Sync API

- Conta Cloudflare: própria do usuário (Sky-rel@hotmail.com's Account, ID 9ae3b4e4eeaadb71873aa8b1a210d4d9)
- Worker: https://tapflow-sync-api.sky-rel-9ae.workers.dev
- D1: tapflow-db (binding DB, id db46fefa-ef08-495f-85cc-f23bda35c7e5)
- R2: tapflow-files (binding FILES)
- Deploy via Wrangler 4.171.1 (instalado no WSL). Comando: `wrangler deploy` em sync-api/
- D1 binding: DB
- R2 binding: FILES

## Endpoints

- `GET /health` — health check
- `POST /auth/register` — { email, password } → { token, userId }
- `POST /auth/login` — { email, password } → { token, userId }
- `GET /scripts` — list scripts (Bearer token)
- `GET /scripts/:id` — get script (Bearer token)
- `PUT /scripts/:id` — create/update script (Bearer token, body = script JSON)
- `DELETE /scripts/:id` — delete script (Bearer token)
- `POST /backup` — upload zip (Bearer token, body = zip bytes)
- `GET /backup` — download latest zip (Bearer token)

## Auth

JWT (HS256), 30-day expiry. Secret stored as `JWT_SECRET` env var.

**Obrigatório:** `wrangler secret put JWT_SECRET` (mínimo 32 caracteres). Sem ele o
worker responde 500 e não emite/aceita tokens (não existe mais segredo padrão).

Opcional: `wrangler secret put CORS_ORIGIN` (padrão `https://vitortsouza.github.io`)
para restringir chamadas de navegador. O app Android não depende de CORS.

## Limites

- Login/registro: 10 tentativas por minuto por IP (por isolate).
- Script JSON: até 512 KB, com `steps` obrigatório; `updatedAt` futuro é limitado ao relógio do servidor.
- Backup: até 10 MB, mantendo os últimos 10 por usuário no R2.
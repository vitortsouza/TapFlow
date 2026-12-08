# TapFlow Sync API

- Site ID: `176f32a9-d31f-4dd6-a982-798e870964d7`
- Preview URL: https://tapflow-sync-api-sat2vh-preview.freebuff.site
- Production URL: https://tapflow-sync-api-sat2vh.freebuff.site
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
# Prompt para replicar em outros projetos

Copie o texto abaixo e cole no chat do outro projeto (com o agente de código). Ajuste os trechos entre colchetes.

---

## PROMPT (copiar a partir daqui)

Preciso adicionar **sincronização online** ao projeto [NOME DO PROJETO], de forma **offline-first**, usando **Cloudflare Workers + D1 + R2**, mais **reordenação manual** dos itens na tela principal e uma **fase de revisão R1**. Siga as convenções do repositório e faça commit após cada etapa. Não faça push sem autorização.

### Ambiente de build (não instalar ferramentas no Windows)
- Build via WSL Ubuntu 22.04. JDK 17 em `/usr/bin/java`, Android SDK em `/home/vitor/android-sdk`.
- Comando: `MSYS2_ARG_CONV_EXCL='*' wsl.exe -d Ubuntu bash -lc 'export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64; cd /mnt/c/Scripts/[PASTA] && bash ./gradlew compileDebugKotlin'`.
- Node.js via nvm: `source /home/vitor/.nvm/nvm.sh`.

### Parte 1 — Backend (Cloudflare)
Crie uma pasta `sync-api/` com um Worker single-file (sem npm deps, só Web APIs do Workers) que exponha:
- `GET /health`
- `POST /auth/register { email, password } → { token, userId }`
- `POST /auth/login { email, password } → { token, userId }`
- `GET /scripts`, `GET /scripts/:id`, `PUT /scripts/:id`, `DELETE /scripts/:id` (Bearer token)
- `POST /backup` (upload zip), `GET /backup` (download zip)

Auth por JWT HS256 (30 dias), secret em `JWT_SECRET` (env var, default de dev). Senhas com PBKDF2 (SHA-256, 100k iterações). D1 para usuários/scripts, R2 para backups. Tabelas criadas com `CREATE TABLE IF NOT EXISTS` no primeiro uso.

Crie `sync-api/wrangler.toml` com bindings `DB` (D1) e `FILES` (R2), e `sync-api/SITE.md` documentando URL, bindings e endpoints.

Deploy na conta Cloudflare do usuário via Wrangler:
1. `npm install -g wrangler` (no WSL).
2. `wrangler d1 create [nome]-db` e `wrangler r2 bucket create [nome]-files`.
3. Preencher `database_id` no `wrangler.toml`.
4. `wrangler secret put JWT_SECRET` (valor em `.secrets/jwt_secret.txt`, gitignored).
5. `wrangler deploy`.
6. Testar `/health` e register/login com curl.

Armazene o API token em `.secrets/cf_token.txt` (gitignored) e exporte como `CLOUDFLARE_API_TOKEN`.

### Parte 2 — Cliente (offline-first)
Crie `sync/SyncManager.kt` + `SyncActivity.kt`:
- Preferências: `serverUrl`, `syncEmail`, `syncToken`, `syncUserId`, `lastSyncAt`.
- `push()`: envia todos os itens locais (PUT por id).
- `pull()`: baixa a lista e mescla por `updatedAt` (last-write-wins).
- `sync()`: push + pull.
- UI: campo URL, email, senha, botões registrar/login/sincronizar, status.
- Permissão `INTERNET` + `ACCESS_NETWORK_STATE` no manifest; registrar `SyncActivity`.
- Botão "Abrir sincronização" em Ajustes.

Scripts locais são a fonte de verdade; rede é opcional. Nunca quebrar o uso offline.

### Parte 3 — Reordenação manual
Adicione campo `order: Long` (default 0) ao modelo de item, persistido em JSON e sincronizado:
- `ScriptRepo.list()` migra itens sem ordem (atribui ordem por recência, preservando `updatedAt`).
- Ordena por `order`.
- Métodos: `moveUp`, `moveDown`, `moveToTop`, `moveToBottom` (swap/renumerar e bumpar `updatedAt` para propagar via sync).
- Na tela principal, menu ⋮ oferece ▲ Subir, ▼ Descer, ⤒ Topo, ⤓ Final.
- Novo item recebe ordem = max + 1.
- Duplicar/importar recebem ordem nova.

### Parte 4 — Documentação e manutenção
- Atualizar `README.md` (versão, instruções de build/sync).
- Atualizar `docs/CONTINUIDADE.md` (arquitetura, estado, pendências).
- `.gitignore`: `.secrets/`, `sync-api/.wrangler/`, builds.
- Bump `versionCode`/`versionName` em `build.gradle.kts`.
- Commit após cada etapa (sem push).

### Parte 5 — R1 (revisão)
1. `compileDebugKotlin` OK.
2. `lintDebug` OK (abortOnError).
3. `assembleDebug` OK.
4. Instalar APK via adb (`adb install -r`).
5. Testar no aparelho: fluxo de sync (URL → conta → sincronizar), reordenação, offline.
6. Coletar log se falhar: `run-as br.com.[pacote] cat files/logs/...`.
7. Revisar diff, atualizar docs, commit final.
8. Não claim de sucesso sem verificação; relatar o que não foi testado.

### Restrições
- Não instalar SDKs/ferramentas no Windows; usar WSL.
- Não fazer `git push` sem autorização.
- Não imprimir tokens/secrets no chat.
- Manter o app offline funcional.

---

Fim do prompt.
# TapFlow — documentação de continuidade

> Última atualização: 23/12/2026 · versão **1.4.3 (13)** · M1–M5 concluídas + revisão técnica completa + sincronização online (backend Cloudflare + cliente Android) + reordenação manual + painel X para execução, barra de gravação móvel/desfazer, aninhamento de scripts.

Este documento existe para que qualquer pessoa (ou você mesmo, meses depois) consiga retomar o projeto sem reler o histórico da conversa.

---

## 1. O que é o app

Automatizador de toques por **acessibilidade** (sem root, offline, sem anúncios):

- **Grava** taps, toques longos e swipes dentro de qualquer app, com timing real e o caminho do swipe.
- **Grava em dois modos:** *overlay* (captura + reenvio, funciona em qualquer app) e *sem overlay / por eventos* (latência zero, mas só enxerga views clicáveis).
- **Edita** os passos: reordenar, mudar atraso/duração/posição, inserir, duplicar, excluir, repetir com deslocamento, **desfazer/refazer**.
- **Reproduz** com loop, intervalo, velocidade, variação humana e "parar após N".
- **Painel flutuante** (pílula 252×48 dp) com ▶/⏸, ⏺, ⏹, olho e menu com a lista de gravações.
- **Perfil por app:** script marcado com *rodar ao abrir* dispara quando o pacote alvo vem para a frente.
- **Backup** de todos os scripts em um `.zip`.
- **P2:** gatilho por texto/ID de botão/notificação, agendamento diário, gestos de 2 dedos.

**Fora de escopo por decisão:** anúncios, contas, nuvem, live wallpaper, desbloqueio de tela por senha, cobrança.

---

## 2. Ambiente de build

| Item | Valor |
|---|---|
| SO de trabalho | Windows + Git Bash; build dentro do **WSL Ubuntu** |
| Projeto | `/mnt/c/Scripts/Android/TapFlow` (Windows: `C:\Scripts\Android\TapFlow`) |
| JDK | OpenJDK 17 (`/usr/bin/java`) |
| Android SDK | `/home/vitor/android-sdk` (platforms 33/35, build-tools 33/34) |
| Gradle | wrapper 8.9 (offline já populado no cache) |
| AGP / Kotlin | 8.7.3 / 2.0.21 |

Comandos:

```bash
# compilar
MSYS2_ARG_CONV_EXCL='*' wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/Android/TapFlow && bash ./gradlew compileDebugKotlin'
# testar
MSYS2_ARG_CONV_EXCL='*' wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/Android/TapFlow && bash ./gradlew testDebugUnitTest'
# gerar APK
MSYS2_ARG_CONV_EXCL='*' wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/Android/TapFlow && bash ./gradlew assembleDebug'
# lint (aborta em erro)
MSYS2_ARG_CONV_EXCL='*' wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/Android/TapFlow && bash ./gradlew lintDebug'
# instalar
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> Caminhos começando com `/` são convertidos pelo Git Bash: sempre use `MSYS2_ARG_CONV_EXCL='*'` na frente do `wsl.exe`.

Aparelho de referência: Samsung **SM-S916B** (Galaxy S23+), serial `RQCW905T8LY`, 1080×2340.

---

## 3. Histórico de commits (uma fase por commit)

| Commit | Fase | Entrega |
|---|---|---|
| `85962a9` | **M1** | Projeto Gradle, `TapService`, painel flutuante, teste de toque |
| `6d2a975` | **M2** | Overlay de gravação, `Recorder`, salvar script, lista |
| `1cfb1d2` | **M3** | `EditorActivity`, mini-mapa, pinos, gravar mais |
| `b55caae` | **M4** | Ajustes, opções por script, atalhos, notificação, import/export |
| `4e98e6a` | **M5** | Gatilho, agendamento, 2 dedos, repetir com deslocamento |
| `c5ecb43` | Revisão | Gravação sem deadlock, pass-through por `FLAG_NOT_TOUCHABLE`, swipe com trajetória |
| `23d4189` | Revisão | Timeout de gesto, callback garantido, tela na rotação, sem probe de API oculta |
| `893c42d` | Revisão | `RunActivity` não exportada, `allowBackup=false`, lint bloqueante |
| `fb6d807` | Revisão | Escrita atômica, quarentena de JSON, cache, log assíncrono + crash handler |
| `d34e4cb` | Revisão | Painel 48 dp, sliders sem I/O por pixel, diálogos, deslocamento de swipe, 3-2-1 |
| `5845cd2` | Revisão | Gravação por eventos, perfil por app, backup zip, desfazer, diagnóstico |
| `0e7ec26` | Revisão | Release com R8 + assinatura opcional, versão 1.1.0, CI, limpeza |
| `f9faf79` | Docs | README, ARQUITETURA, CONTINUIDADE e 20 casos de teste novos |
| _(1.1.1)_ | Correção | Gravação duplicada: espera o `FLAG_NOT_TOUCHABLE` valer (2 frames) + descarte do eco do gesto reenviado |
| _(1.1.2)_ | Correção + recurso | Toque volta a chegar no app de baixo (camada tocável no reenvio + filtro de eco), dedupe no `Recorder`, app vinculado aberto e aguardado antes dos passos |
| _(1.1.3)_ | Correção | Reenvio adaptativo: quando o gesto injetado volta para a camada (o `FLAG_NOT_TOUCHABLE` só vale alguns ms depois), o mesmo gesto é injetado de novo com espera maior, até 4 tentativas |

---

## 4. Arquitetura e pontos de atenção

Detalhes em [`ARQUITETURA.md`](ARQUITETURA.md). Resumo das decisões que não devem ser desfeitas sem pensar:

1. **A janela de captura nunca é removida** — só alterna `FLAG_NOT_TOUCHABLE`. Remover/readicionar recria o *input channel* e perde toques.
2. **O reenvio é adaptativo (1.1.3).** Antes de injetar, a camada recebe `FLAG_NOT_TOUCHABLE`, porque um toque é entregue a **uma** janela: enquanto ela está tocável, o gesto injetado cai nela e o app de baixo não recebe nada (era o sintoma "só consigo tocar no app quando pauso"). O problema é que o `updateViewLayout` não vale na hora — o sistema aplica o flag alguns ms depois, então a injeção pode voltar como **eco**. O `CaptureView` marca esse eco (`relayAbsorbed`) e o `processQueue` **reinjeta o mesmo gesto** depois de `RELAY_RETRY_MS` (200 ms), até `RELAY_MAX_ATTEMPTS` (3) reenvios extras. Só um disparo atual libera a fila (token + tentativa + watchdog). O eco nunca vira passo: filtro no `CaptureView` (`ECHO_SLOP_DP`, `ECHO_WINDOW_MS`) e dedupe no `Recorder` (120 ms / 3 px). Não voltar a manter a camada tocável durante a injeção.
3. **Cada gesto da gravação tem exatamente um callback** (token + watchdog de 1,5 s).
4. **Reprodução encadeada por callback**, com `withTimeoutOrNull`; nunca `Thread.sleep`.
5. **Coordenadas normalizadas (0–1)** no JSON. Nunca salvar pixels.
6. **`TYPE_ACCESSIBILITY_OVERLAY`** é *trusted overlay*: por isso o toque injetado pode ser entregue ao app de baixo sem o bloqueio de "untrusted touch" do Android 12+ — mas só quando a camada já está `NOT_TOUCHABLE` (ver decisão 2).
7. **Pinos `FLAG_NOT_TOUCHABLE`** — se remover, o overlay passa a engolir toques.
8. **Escrita atômica** (`.tmp` + rename) e quarentena de JSON inválido.
9. **Sem rede**: nenhuma dependência de internet, nenhum dado sai do aparelho.
10. **App vinculado**: `Script.targetPackage` é aberto antes dos passos e o `Player` espera `AppWatcher.currentPackage` confirmar que ele veio para a frente (timeout 10 s + folga de 700 ms) em vez de dormir um tempo fixo. A gravação preenche esse campo sozinha com o app que estava na frente.

Limitações conhecidas:

- `dispatchGesture` é serial: um toque do usuário durante a execução cancela o gesto em curso (o `Player` segue para o próximo passo e registra no log).
- No modo *sem overlay* só entram Views clicáveis (nada de jogos/canvas).
- Gestos de 2 dedos funcionam em muitos apps, mas não em todos.
- Apps com `FLAG_SECURE` (bancos) podem bloquear a sobreposição.
- O modo *touch exploration* (`TouchInteractionController`) **não** é usado: ligaria exploração por toque no aparelho inteiro (toque simples deixaria de clicar). Ver `docs/ARQUITETURA.md`.
- `android:isAccessibilityTool` fica **ausente de propósito**: o app automatiza toques, não é ferramenta assistiva; o aviso de privacidade do Android 13+ é esperado.

---

## 5. Estado atual / o que falta

Concluído: M1–M5 + revisão técnica completa (bugs críticos, segurança, dados, UI, testes de build e release).

## Versão 1.4.0 — auditoria aplicada

- **Coordenadas:** toque salvo na posição do `ACTION_DOWN`; `Recorder` lê a tela na hora; `TapService` usa `maximumWindowMetrics`; pinos usam a dimensão física do display.
- **Player:** `runId` evita que uma execução antiga apague o estado da nova; subscripts respeitam atraso, jitter e WAIT; blocos `LOOP_START`/`LOOP_END` (JSON v3) com validação de loops e ciclos (`ScriptValidator`).
- **Gravação:** pinos visíveis durante a gravação (botão na barra e em Ajustes); na pausa, o botão *Ajustar* permite arrastar pinos; barra em duas linhas; rascunho da gravação em disco com recuperação na tela inicial.
- **Dados:** `ScriptRepo` usa `Files.move` atômico e ignora `.bad`/`.tmp`; `SyncManager` valida HTTPS, faz retry e não apaga locais antes de validar o `pullReplace`.
- **Segurança do Worker:** `JWT_SECRET` obrigatório (sem valor padrão), rate-limit em login/registro, validação de entrada, retenção de backups e erro 500 genérico. Configure com `wrangler secret put JWT_SECRET` (32+ caracteres) e, se quiser restringir o navegador, `wrangler secret put CORS_ORIGIN`.
- **Continuidade:** sync automático ao abrir o app (1× por dia), `MY_PACKAGE_REPLACED` no `BootReceiver`, painel cancela o escopo no detach, testes unitários de `ScriptValidator` no CI.
- **Editor:** campos de X/Y/X2/Y2 em %, mini-mapa na proporção real, undo/redo no cabeçalho, validação antes de testar/rodar.

## Versão 1.4.1 — pendências da auditoria

- **Falha de escrita visível:** `ScriptRepo.save/delete` devolvem `Boolean`; gravação com falha mantém o rascunho e avisa; editor, tela inicial e recuperação de rascunho avisam o usuário.
- **Pendências de sync:** `SyncState` marca scripts alterados localmente (SharedPreferences); `pushAll` limpa a pendência por script enviado; `pushReplace`/`pullReplace` limpam todas; Ajustes e Sincronização mostram a contagem de pendentes. Falha no meio do `pushAll` registra quantos já foram enviados.
- **API versionada:** cliente usa `/v1/...`; Worker aceita `/v1/...` e os caminhos antigos. Requer novo `wrangler deploy`.
- **Pré-visualização dos pinos:** `Player.preview` mostra os pinos e percorre os passos sem disparar gestos; opção nos menus ⋮ da tela inicial e do editor.
- **Acessibilidade:** botões das barras em Canvas (painel e gravação) expostos como nós virtuais ao TalkBack (`CanvasActionsHelper`); botões principais e da lista com alvos de 48 dp e descrições.
- **Testes:** 24 testes unitários (ScriptValidator 11, Models 5 com JSON v2→v3, Recorder 8 com relógio injetado).

Pendências assumidas (não aplicadas): textos ainda hardcoded em pt-BR (sem `strings.xml` completo), sem tema claro, sem ETag/versão nos conflitos de sync, sem upload automático de backup `.zip` separado do sync, `buildToolsVersion` 34.0.0 (SDK local só tem 33/34). FLAG_SECURE não é detectável por API pública.

## Versão 1.4.2 — ajustar pinos durante a execução

- **Entrada:** com um script rodando, o menu (segurar a pílula) mostra *Ajustar pinos*; a notificação também tem a ação *Ajustar*. Se a execução não estiver pausada, ela é pausada automaticamente. O item vira *Concluir ajuste de pinos* durante a edição.
- **Edição:** `PointOverlay` entra em modo tocável; os pinos de toque/toque longo/swipe ganham anel laranja e dica na tela. Arrastar move o pino (no swipe, move o caminho inteiro e mantém o tamanho do gesto) via `StepMover` (usado também pelo `Recorder`).
- **Persistência:** ao soltar, `Overlays.showPoints` salva o script pelo `ScriptRepo` (marca pendência de sync). O `Player` executa o mesmo objeto, então os passos seguintes já usam a posição nova ao continuar.
- **Painel na frente:** `PanelOverlay.bringToFront` readiciona a pílula acima dos pinos para o botão de concluir ficar acessível.
- **Saída:** continuar (`resume`), parar (`stop`), iniciar outro script ou desligar o serviço encerram o modo de edição; os pinos voltam a ficar ocultos se essa era a preferência.
- **Worker:** busca de usuário por e-mail com `COLLATE NOCASE` (contas antigas com maiúsculas continuam logando após normalização do e-mail no cliente).
- **Testes:** 27 testes unitários (`StepMoverTest` com 3 casos novos).

## Versão 1.4.3 — sugestões aplicadas

- **Mover vários pinos:** `PointOverlay` permite tocar pinos para selecionar/desselecionar (anel azul); arrastar um pino selecionado move todos os selecionados com `StepMover.applyDrag` (limita o conjunto à tela, preserva o tamanho do swipe). Menu do painel: *Selecionar todos os pinos* e *Limpar seleção*.
- **Desfazer ajuste de pinos:** cada arrasto concluído guarda um snapshot dos passos antes do movimento (até 30); *↶ Desfazer ajuste* no menu do painel restaura e salva. A pilha zera quando o script muda ou a execução termina.
- **Espera inteligente:** `Step` ganhou `waitKind` (`text`/`viewId`), `waitText` e `waitTimeoutMs` (JSON opcional, compatível com scripts antigos). `Player.waitForUi` consulta `rootInActiveWindow` a cada 120 ms antes de toque/toque longo/swipe; a pausa congela o tempo; ao expirar, registra log, avisa e executa o passo. Editável no diálogo do passo (que agora tem rolagem).
- **Regravar a partir de um passo:** `Recorder.start(initial)` mantém o prefixo; `RecordOverlay` recebe `baseScript` e `keepSteps` e, ao parar, substitui do passo escolhido em diante e salva no mesmo script (não salva se nada novo for gravado). Entrada no menu ⋮ do passo e em *Mais* → *Regravar a partir deste passo*; *Desfazer* restaura.
- **Menu do painel:** agora rola quando ha muitos itens (não passa do rodape da tela).
- **Testes:** 31 testes (`StepMoverTest` +2 de grupo, `ModelsTest` +1 de espera inteligente, `RecorderTest` +1 de prefixo). Ajustado o teste de `moveStep` para o novo limite em conjunto.
- **Versão:** 1.4.3 (13).

## Sincronização online (novo em 1.2.0)

- **Backend:** Cloudflare Worker em `sync-api/`, D1 (DB) + R2 (FILES), deployado na conta Cloudflare própria do usuário: https://tapflow-sync-api.sky-rel-9ae.workers.dev (Wrangler 4.x). Configuração em `sync-api/wrangler.toml`.
- **Endpoints:** /health, /auth/register, /auth/login, /scripts (CRUD), /backup (upload/download zip).
- **Auth:** JWT (HS256, 30 dias), secret em `JWT_SECRET` (Sites secret).
- **Cliente Android:** `br.com.tapflow.sync.SyncManager` + `SyncActivity` (config, login, sync).
- **Offline-first:** scripts locais são a fonte de verdade; push envia todos, pull mescla por updatedAt (last-write-wins).
- **Reordenação manual:** cada `Script` tem campo `order` persistido e sincronizado. Na tela inicial, menu ⋮ oferece ▲ Subir, ▼ Descer, ⤒ Topo, ⤓ Final. Migração automática atribui ordem por recência para scripts antigos. Mover bumpa `updatedAt`, propagando a ordem via sync.
- **Pendente:** sincronização automática em background, resolução de conflitos mais refinada, testes no aparelho.

Possíveis próximos passos (não implementados):

- [ ] Rodar a bateria de `docs/TESTES.md` no aparelho após a 1.1.3 (itens 71–75, 91–96 e os novos 101–104: toque chegando no app de baixo + app vinculado).
- [ ] Testes unitários de `Recorder`/`Models`/`Scheduler` com Robolectric (hoje não há; o cache offline do Gradle não tem as dependências).
- [ ] `targetSdk 36` (exige instalar a plataforma 36 no SDK).
- [ ] Recalcular pinos em mudança de orientação durante a execução.
- [ ] Detectar `FLAG_SECURE` e avisar em vez de falhar em silêncio.
- [ ] Exportar `.zip` também pela tela inicial (hoje só em Ajustes → Diagnóstico).
- [ ] Preencher `keystore.properties` e publicar um release assinado (sideload; a Play Store restringe automação por acessibilidade).

---

## 6. Onde estão as evidências dos apps originais

- `apks/<pacote>/base.apk` — APKs puxados do aparelho.
- `apks/_unzipped/<pacote>/` — conteúdo descompactado usado na análise.
- `tools/extract.sh`, `tools/analyze.sh` … `analyze4.sh` — scripts de extração/análise.

Esses arquivos são grandes e estão no `.gitignore`; ficam só na máquina. Nada de código foi copiado deles — o TapFlow é implementação própria das mesmas capacidades.

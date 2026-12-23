# TapFlow — clique automático com gravação de passos

> **Interactive demo:** https://vitortsouza.github.io/TapFlow/ (deployed by GitHub Actions)

App Android (sem root, offline) que **grava** toques e gestos em qualquer app, **edita** os passos e **reproduz** com o mesmo timing.

- **Pacote:** `br.com.tapflow`
- **Versão:** 1.4.3 (13)
- **minSdk 26 · targetSdk 35 · compileSdk 35**
- **Kotlin + Android Views (programáticas)**, sem Compose, sem Room, sem rede
- **APK:** `app/build/outputs/apk/debug/app-debug.apk`

## Como buildar (WSL)

```bash
wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/Android/TapFlow && bash ./gradlew compileDebugKotlin'
wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/Android/TapFlow && bash ./gradlew assembleDebug'
wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/Android/TapFlow && bash ./gradlew lintDebug'
```

SDK esperado em `/home/vitor/android-sdk` (configurado em `local.properties`).
Instalar no aparelho: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

**Release assinado:** crie `keystore.properties` na raiz (fora do git) com
`storeFile`, `storePassword`, `keyAlias` e `keyPassword`. Sem esse arquivo o
`assembleRelease` gera um APK **não assinado** (útil para conferir o R8).

## Como usar (3 toques)

1. **Ativar acessibilidade** (tela inicial → botão). Sem isso o app não dispara toques.
2. **● Gravar novo** → o app vai para segundo plano, abre o app que você quer automatizar e faça os toques (contagem 3-2-1, barra vermelha no topo com contador, **Pausar** e **Parar**).
3. Parar → o script é salvo e aparece na lista. **▶** roda; tocar no item abre o **editor**.

## Gravação: dois modos

| Modo | Como funciona | Quando usar |
|---|---|---|
| **Overlay** (padrão) | Uma camada de acessibilidade captura o gesto e o **reenvia** ao app de baixo com `dispatchGesture`. A camada só alterna `FLAG_NOT_TOUCHABLE` durante o envio (nunca é removida). | Qualquer app, inclusive jogos e canvas |
| **Sem overlay** (`Ajustes → Gravar sem overlay`) | O toque chega ao app **nativamente**; a posição vem dos limites do nó clicado nos eventos de acessibilidade. | Apps com botões/forms; latência zero |

## Recursos

- Gravar taps, toques longos, swipes (com o caminho real) e pausas.
- Editar passos: reordenar, mudar atraso/duração/posição (mini-mapa ou X/Y em %), inserir, duplicar, excluir, **desfazer/refazer** (20 níveis), repetir com deslocamento.
- **Loops**: envolver passos em Início/Fim do loop (N repetições) e chamar **subscripts** com repetição; validação de loops e ciclos antes de rodar.
- **Pinos durante a gravação**: ver/ocultar na barra; na pausa, o botão *Ajustar* permite arrastar os pinos para corrigir a posição. Rascunho da gravação é recuperável se o serviço cair.
- **Ajustar pinos durante a execução**: pause o script (ou toque em *Ajustar* na notificação / *Ajustar pinos* no menu do painel). Os pinos ficam arrastáveis; ao soltar, a nova posição é salva no script e vale ao continuar. Toque em *Concluir ajuste* no painel ou continue/ pare a execução para sair.
- **Mover vários pinos juntos**: no ajuste, toque nos pinos para selecionar (anel azul) ou use *Selecionar todos os pinos* no menu do painel; arrastar um selecionado move o grupo. *↶ Desfazer ajuste* reverte o último arrasto (até 30).
- **Espera inteligente por passo**: em toque, toque longo ou deslize, configure um texto ou ID de view que deve aparecer antes de agir, com tempo máximo (100–60000 ms). Se expirar, o passo segue e um aviso aparece.
- **Regravar a partir de um passo**: no menu ⋮ do passo ou em *Mais* no editor, escolha *Regravar daqui*. Os passos anteriores ficam e este e os seguintes são substituídos pelo que for gravado; *Desfazer* restaura o script original.
- Reproduzir com loop, intervalo, velocidade, variação humana e "parar após N".
- **Sincronização automática opcional** ao abrir o app (1× por dia), com contagem de scripts pendentes de envio.
- **Pré-visualizar pinos**: percorre os pinos do script sem tocar na tela (menu ⋮ na tela inicial ou no editor).
- Falha ao salvar script/gravação é avisada (o rascunho da gravação é mantido).
- Botões das barras flutuantes expostos ao TalkBack; alvos de toque principais com 48 dp.
- Painel flutuante (pílula 252×48 dp) com ▶/⏸, ⏺, ⏹, olho, recolher e menu com lista de gravações.
- Pinos numerados mostrando cada clique.
- Gatilho por texto/ID de botão/notificação, agendamento diário, gestos de 2 dedos.
- **Rodar sozinho ao abrir o app alvo** (perfil por app), marcado em *Configurar execução*.
- **Backup/restauração** de todos os scripts em um `.zip`.
- **Sincronização online** (opcional): envia e recebe scripts de um servidor Cloudflare (Workers + D1 + R2). Configurável em Ajustes → Sincronização online.
- **Diagnóstico** em Ajustes: serviço, tela, contagem de gestos, último resultado, teste de toque, exportação de log.

## Estrutura

```
app/src/main/java/br/com/tapflow/
  core/      Models.kt (Step, Script, Trigger, Schedule + JSON v2), MultiFinger.kt
  data/      ScriptRepo.kt (1 JSON por script; escrita atômica + cache),
             TapLog.kt (log assíncrono + crash handler), Backup.kt (zip),
             Settings.kt, Shortcuts.kt
  access/    TapService.kt (AccessibilityService, dispatchGesture, métricas),
             Triggers.kt (texto/ID/notificação), AppWatcher.kt (rodar ao abrir)
  playback/  Player.kt (fila de gestos com timeout, pause, loop, jitter, velocidade)
  record/    Recorder.kt (MotionEvent → Step com timing real)
  overlay/   Overlays.kt (gerência), PanelOverlay.kt + PanelView.kt (pílula),
             PointOverlay.kt (pinos), RecordOverlay.kt (captura + barra),
             RecordBridge.kt (gravação por eventos)
  receiver/  ControlReceiver.kt, Scheduler.kt, BootReceiver.kt
  ui/        MainActivity, EditorActivity, SettingsActivity, MiniMapView,
             AppPicker, Ui (helpers)
```

## Fluxo técnico

- Gravação: overlay `TYPE_ACCESSIBILITY_OVERLAY` em tela cheia captura o `MotionEvent` e **reenvia** o gesto no `ACTION_UP` (única forma sem root). A janela nunca é removida; só perde/ganha toque via `FLAG_NOT_TOUCHABLE`, porque `TYPE_ACCESSIBILITY_OVERLAY` é *trusted overlay* e o toque injetado atravessa para o app de baixo.
- Reprodução: gestos encadeados pelo `GestureResultCallback`, com timeout — nunca `sleep` fixo.
- Coordenadas gravadas **normalizadas (0–1)** e convertidas para pixels na execução; a tela é recalculada na rotação.
- Pinos são `FLAG_NOT_TOUCHABLE`, então nunca roubam toque do app de baixo.
- Scripts são gravados em duas etapas (`.tmp` + rename) e JSON corrompido vai para `.bad` em vez de sumir.

## Documentação relacionada

- [`docs/ARQUITETURA.md`](docs/ARQUITETURA.md) — fluxo de gravação, alternativas pesquisadas e decisões.
- [`docs/CONTINUIDADE.md`](docs/CONTINUIDADE.md) — estado do projeto, histórico e próximos passos.
- [`docs/TESTES.md`](docs/TESTES.md) — checklist de testes manuais no aparelho.
- `.github/workflows/android.yml` — CI: compile + lint + APK de debug.
- `apks/` e `tools/` — evidências e scripts da análise dos dois apps originais (fora do git por tamanho).

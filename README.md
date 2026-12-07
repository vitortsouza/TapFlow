# TapFlow — clique automático com gravação de passos

App Android (sem root, offline) que **grava** toques e gestos em qualquer app, **edita** os passos e **reproduz** com o mesmo timing. Unifica o que existe de melhor nos dois apps analisados (`com.ksxkq.autoclick` e `autoclicker...autoclickerforgames`).

- **Pacote:** `br.com.tapflow`
- **Versão:** 1.0.0 (M1–M5 concluídos)
- **minSdk 26 · targetSdk 35 · compileSdk 35**
- **Kotlin + Android Views (programáticas)**, sem Compose, sem Room, sem rede
- **APK:** `app/build/outputs/apk/debug/app-debug.apk`

## Como buildar (WSL)

```bash
wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/auto-clicker && bash ./gradlew compileDebugKotlin'
wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/auto-clicker && bash ./gradlew assembleDebug'
```

SDK esperado em `/home/vitor/android-sdk` (configurado em `local.properties`).
Instalar no aparelho: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

## Como usar (3 toques)

1. **Ativar acessibilidade** (tela inicial → botão). Sem isso o app não dispara toques.
2. **● Gravar novo** → o app vai para segundo plano, abre o app que você quer automatizar e faça os toques (contagem 3-2-1, barra vermelha no topo com contador e **Parar**).
3. Parar → o script é salvo e aparece na lista. **▶** roda; tocar no item abre o **editor**.

## Estrutura

```
app/src/main/java/br/com/tapflow/
  core/      Models.kt (Step, Script, Trigger, Schedule + JSON), MultiFinger.kt
  data/      ScriptRepo.kt (1 JSON por script em filesDir/scripts), Settings.kt, Shortcuts.kt
  access/    TapService.kt (AccessibilityService + dispatchGesture), Triggers.kt (P2)
  playback/  Player.kt (fila de gestos com pause, loop, jitter, velocidade)
  record/    Recorder.kt (MotionEvent → Step com timing real)
  overlay/   Overlays.kt (gerência), PanelOverlay.kt + PanelView.kt (pílula),
             PointOverlay.kt (pinos numerados), RecordOverlay.kt (captura + barra)
  receiver/  ControlReceiver.kt (ações da notificação), Scheduler.kt, BootReceiver.kt
  ui/        MainActivity, EditorActivity, SettingsActivity, RunActivity,
             MiniMapView (posicionar passo), AppPicker, Ui (helpers)
```

## Fluxo técnico

- A gravação usa um **overlay de acessibilidade em tela cheia** que recebe o `MotionEvent` e **reenvia** o gesto com `dispatchGesture` no `ACTION_UP` (é a única forma de gravar toques reais sem root; custa ~50 ms por toque).
- A reprodução encadeia gestos pelo callback `GestureResultCallback` (nunca `sleep` fixo), o que mantém o timing real.
- Coordenadas são gravadas **normalizadas (0–1)** e convertidas para pixels no momento de executar.
- Pinos são uma janela `FLAG_NOT_TOUCHABLE`, então nunca roubam toque do app de baixo.
- Painel é `TYPE_ACCESSIBILITY_OVERLAY` (não pede "sobrepor outros apps" quando o serviço está ligado).

## Documentação relacionada

- [`docs/CONTINUIDADE.md`](docs/CONTINUIDADE.md) — estado do projeto, decisões e próximos passos.
- [`docs/TESTES.md`](docs/TESTES.md) — checklist de testes manuais no aparelho.
- `apks/` e `tools/` — evidências e scripts da análise dos dois apps originais (fora do git por tamanho).

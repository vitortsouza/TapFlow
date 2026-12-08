# TapFlow — arquitetura e decisões técnicas

> Última atualização: 08/12/2026 · versão 1.1.0

## 1. Fluxo de gravação (o núcleo do app)

```
toque do usuário
      │
      ▼
CaptureView (TYPE_ACCESSIBILITY_OVERLAY, tela cheia, transparente)
      │  onTouchEvent: DOWN/MOVE/UP → Recorder (passos normalizados 0..1)
      ▼
fila (ArrayDeque<RecJob>)  ── single-flight ──►  setTouchable(false)
      │                                              │  (só FLAG_NOT_TOUCHABLE)
      │                                              ▼
      │                                    dispatchGesture (toque real)
      │                                              │
      └────────── callback / watchdog ◄──────────────┘
                       │
                       ▼
             setTouchable(true) → próximo da fila
```

Regras que **não** devem ser quebradas sem pensar:

1. **A janela de captura nunca é removida.** Remover/readicionar recria o *input
   channel* e os toques que chegam no intervalo são perdidos (era o bug do
   "preciso tocar 10 vezes"). Alterna-se apenas `FLAG_NOT_TOUCHABLE`.
2. **Cada gesto tem exatamente um callback.** Token + watchdog de 1,5 s garantem
   que um gesto cancelado não trave a fila.
3. **`TYPE_ACCESSIBILITY_OVERLAY` é *trusted overlay*.** Por isso o toque injetado
   chega ao app de baixo mesmo com o bloqueio de "untrusted touch" do Android 12+
   (`WindowManagerService.isTrustedOverlay` inclui esse tipo).
4. **Coordenadas normalizadas (0–1)** no JSON; pixels só no momento de executar.
5. **Reprodução encadeada por callback** (`GestureResultCallback`), com timeout —
   nunca `Thread.sleep`.

## 2. Alternativas avaliadas para "gravar sem atrapalhar"

| Abordagem | Situação | Decisão |
|---|---|---|
| Overlay captura + reenvia | Funciona em qualquer app; custa ~16–60 ms por toque | **Adotada** (padrão) |
| `AccessibilityServiceInfo.setObservedMotionEventSources` | Público só a partir do Android 14 **e** exige `ACCESSIBILITY_MOTION_EVENT_OBSERVING`, permissão de sistema | Impossível para app comum |
| `setMotionEventSources` + `onMotionEvent` | Público (API 34), mas a documentação diz que os eventos "are not sent to the rest of the system" | Consome o toque |
| `TouchInteractionController` + `requestDelegating()` | API 33+; entrega o `DOWN` e delega o resto ao app, porém exige `canRequestTouchExplorationMode` + `FLAG_REQUEST_TOUCH_EXPLORATION_MODE`, que liga o modo *exploração por toque* global (toque simples deixa de clicar) | **Não adotada**: mudaria o comportamento do aparelho inteiro |
| Gravação por eventos de acessibilidade | Só enxerga Views clicáveis (nada de canvas/jogos); zero interferência | **Adotada como opção** (`Ajustes → Gravar sem overlay`) |
| `getevent` / `/dev/input` | Precisa de root ou ADB | Fora de escopo |
| MediaProjection + visão computacional | Pesado, frágil, dreno de bateria | Descartada |

### Por que o "modo sem overlay" existe

Em apps com botões (calculadora, formulários, jogos de tabuleiro por view), a
gravação por eventos é **melhor**: o toque chega ao app sem nenhum atraso e a
posição vem de `AccessibilityNodeInfo.getBoundsInScreen()` do nó clicado. Para
jogos/canvas, onde não há nó clicável, é preciso o overlay — daí a escolha ser
um ajuste do usuário, não um modo automático.

## 3. Camadas

| Pacote | Responsabilidade | Arquivos |
|---|---|---|
| `core` | Modelo + JSON (versão 2) | `Models.kt`, `MultiFinger.kt` |
| `data` | Persistência e preferências | `ScriptRepo.kt` (atômico + cache + quarentena), `Settings.kt`, `TapLog.kt` (assíncrono), `Backup.kt`, `Shortcuts.kt` |
| `access` | Serviço de acessibilidade | `TapService.kt` (gestos, tamanho de tela, estatísticas), `Triggers.kt`, `AppWatcher.kt` |
| `playback` | Execução | `Player.kt` |
| `record` | MotionEvent → Step | `Recorder.kt` |
| `overlay` | Janelas | `Overlays.kt` (fachada), `PanelOverlay/PanelView`, `PointOverlay`, `RecordOverlay`, `RecordBridge` |
| `receiver` | Notificação, agendamento, boot | `ControlReceiver`, `Scheduler`, `BootReceiver` |
| `ui` | Telas | `MainActivity`, `EditorActivity`, `SettingsActivity`, `MiniMapView`, `AppPicker`, `Ui` |

## 4. Resiliência

O app não tem serviços externos (sem rede, sem contas), então retry/circuit
breaker não se aplicam. O equivalente local:

- **Escrita atômica** (`.tmp` + rename) em `ScriptRepo.save` — queda no meio da
  escrita não corrompe script.
- **Quarentena** de JSON inválido (`.bad`) em vez de sumir da lista.
- **Timeout de gesto** e callback garantido no `Player`.
- **Watchdog** de reenvio na gravação.
- **Crash handler** que grava o stack trace no `TapLog` antes do processo morrer.
- **Diagnóstico** em Ajustes: serviço, tela, contagem de gestos, último
  resultado, teste de toque e exportação de log.
- **Log rotativo** com dois arquivos e escrita fora da *main thread*.

## 5. O que ficou de fora (de propósito)

- `android:isAccessibilityTool="true"`: o TapFlow automatiza toques, não é uma
  ferramenta assistiva; declarar isso reduziria o aviso do Android 13+ mas seria
  uma declaração incorreta. O aviso de privacidade é esperado.
- Modo "touch exploration" (ver tabela acima): risco de deixar o aparelho em
  modo de exploração se o serviço morrer no meio.
- `targetSdk 36`: exige instalar a plataforma 36 no SDK; quando isso for feito,
  revisar mudanças de comportamento de janelas/privacidade.

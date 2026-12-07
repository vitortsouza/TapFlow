# TapFlow — documentação de continuidade

> Última atualização: 07/12/2026 · versão instalada no aparelho: **1.0.0 (debug)** · fases M1–M5 concluídas.

Este documento existe para que qualquer pessoa (ou você mesmo, meses depois) consiga retomar o projeto sem reler o histórico da conversa.

---

## 1. O que é o app

Automatizador de toques por **acessibilidade** (sem root, offline, sem anúncios):

- **Grava** taps, toques longos e swipes dentro de qualquer app, com timing real.
- **Edita** os passos: reordenar, mudar atraso/duração/posição, inserir, duplicar, excluir, repetir com deslocamento.
- **Reproduz** com loop, intervalo, velocidade, variação humana e "parar após N".
- **Painel flutuante pequeno** (pílula 180×44 dp) com ▶/⏸, ⏹, olho (mostra/oculta cliques) e contador; colapsa em bolha.
- **Pinos numerados** mostram onde cada clique vai acontecer.
- **P2:** gatilho por texto/ID de botão/notificação, agendamento diário, gestos de 2 dedos.

**Fora de escopo por decisão:** anúncios, contas, nuvem, live wallpaper, desbloqueio de tela por senha, cobrança.

---

## 2. Ambiente de build

| Item | Valor |
|---|---|
| SO de trabalho | Windows + Git Bash; build dentro do **WSL Ubuntu** |
| Projeto | `/mnt/c/Scripts/auto-clicker` (Windows: `C:\Scripts\auto-clicker`) |
| JDK | OpenJDK 17 (`/usr/bin/java`) |
| Android SDK | `/home/vitor/android-sdk` (platforms 33/35, build-tools 33/34) |
| Gradle | wrapper 8.9 (offline já populado no cache) |
| AGP / Kotlin | 8.7.3 / 2.0.21 |

Comandos:

```bash
# compilar
MSYS2_ARG_CONV_EXCL='*' wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/auto-clicker && bash ./gradlew compileDebugKotlin'
# gerar APK
MSYS2_ARG_CONV_EXCL='*' wsl.exe -d Ubuntu bash -lc 'cd /mnt/c/Scripts/auto-clicker && bash ./gradlew assembleDebug'
# instalar
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> Caminhos começando com `/` são convertidos pelo Git Bash: sempre use `MSYS2_ARG_CONV_EXCL='*'` na frente do `wsl.exe`.

Aparelho de referência: Samsung **SM-S916B** (Galaxy S23+), Android 17 / API 37, 1080×2340, 450 dpi, serial `RQCW905T8LY`.

---

## 3. Histórico de commits (uma fase por commit)

| Commit | Fase | Entrega |
|---|---|---|
| `85962a9` | **M1** | Projeto Gradle, `TapService` (acessibilidade + `dispatchGesture`), painel flutuante, teste de toque |
| `6d2a975` | **M2** | Overlay de gravação com contagem 3-2-1, `Recorder` com timing real, salvar script, lista de scripts |
| `1cfb1d2` | **M3** | `EditorActivity`: lista de passos, arrastar para reordenar, diálogo de edição, mini-mapa, pinos, gravar mais |
| `b55caae` | **M4** | `SettingsActivity`, opções por script (loop/jitter/app alvo), atalhos na home, ações na notificação, importar/exportar, modo silencioso |
| `4e98e6a` | **M5** | Gatilho por texto/ID/notificação, agendamento diário (`AlarmManager`), gestos de 2 dedos, repetir com deslocamento |

---

## 4. Arquitetura e pontos de atenção

```
core/Models.kt      Step / Script / Trigger / Schedule + JSON manual (org.json)
data/ScriptRepo.kt  1 arquivo JSON por script em filesDir/scripts (sem banco)
data/Settings.kt    SharedPreferences (painel, pinos, jitter, velocidade, silencioso)
access/TapService   AccessibilityService; guarda screenW/H; dispatchPath/tap/swipe/dispatchTwoFingers
access/Triggers     varre a árvore só quando há gatilho; throttle de 400 ms
playback/Player     StateFlow<PlayState>; fila com pause, jitter, velocidade, repeat
record/Recorder     MotionEvent → Step (delay medido do fim do passo anterior, piso 40 ms)
overlay/Overlays    ponto único; painel, pinos, gravação, notificação
overlay/PanelView   pílula desenhada em Canvas (sem XML), arrastável, colapsa
overlay/PointOverlay pinos em um único Canvas, FLAG_NOT_TOUCHABLE
overlay/RecordOverlay overlay full-screen que captura e reenvia o gesto
receiver/*          ações da notificação, agendamento, reagendamento no boot
ui/*                Main, Editor, Settings, Run (atalho), MiniMapView, AppPicker, Ui helpers
```

Decisões que não devem ser desfeitas sem pensar:

1. **Gravação por overlay + reenvio** é a única forma sem root. Custo: ~50 ms de latência por toque durante a gravação.
2. **Reprodução encadeada por callback** do gesto, não por `Thread.sleep`. Se trocar isso, o timing degrada.
3. **Coordenadas normalizadas (0–1)** no JSON. Nunca salvar pixels.
4. **Pinos `FLAG_NOT_TOUCHABLE`** — se remover, o overlay passa a engolir toques do usuário.
5. **`TYPE_ACCESSIBILITY_OVERLAY`** quando o serviço está ligado; `TYPE_APPLICATION_OVERLAY` como fallback (aí exige a permissão "sobrepor").
6. **UI programática** (sem XML/Compose) para manter o APK pequeno (~2,4 MB) e o build rápido.
7. **Sem rede**: nenhuma dependência de internet, nenhum dado sai do aparelho.

Limitações conhecidas:

- `dispatchGesture` é serial: toque do usuário durante a execução cancela o gesto em curso.
- Gestos de 2 dedos usam dois `StrokeDescription` simultâneos — funciona em muitos apps, mas não em todos; precisa de validação caso a caso.
- Apps com `FLAG_SECURE` (bancos) podem bloquear a sobreposição; o app não detecta isso ainda.
- Pinos não são redesenhados se a rotação mudar durante a execução.

---

## 5. Estado atual / o que falta

Concluído e compilando: M1 a M5. APK instalado no SM-S916B.

Possíveis próximos passos (não implementados):

- [ ] Detectar `FLAG_SECURE`/tela de sistema e avisar em vez de falhar em silêncio.
- [ ] Recalcular pinos em mudança de orientação.
- [ ] Reconhecimento de imagem em região (mais caro; provavelmente não vale).
- [ ] Gravar 2 dedos nativamente (hoje o gesto de 2 dedos é criado no editor, não gravado).
- [ ] Perfil por app: aplicar automaticamente um script ao abrir o app alvo.
- [ ] Exportar todos os scripts em um único arquivo (backup).
- [ ] Assinatura release + `versionCode` incremental antes de distribuir fora do debug.
- [ ] Se for publicar na Play Store: a política restringe automação por acessibilidade — avaliar distribuição por sideload.

---

## 6. Onde estão as evidências dos apps originais

- `apks/<pacote>/base.apk` — APKs puxados do aparelho.
- `apks/_unzipped/<pacote>/` — conteúdo descompactado (resources, DEX) usado na análise.
- `tools/extract.sh`, `tools/analyze.sh` … `analyze4.sh` — scripts de extração/análise.

Esses arquivos são grandes e estão no `.gitignore`; ficam só na máquina. Nada de código foi copiado deles — o TapFlow é implementação própria das mesmas capacidades.

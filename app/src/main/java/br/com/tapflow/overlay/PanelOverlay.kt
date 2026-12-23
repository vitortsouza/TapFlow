package br.com.tapflow.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.Settings
import br.com.tapflow.playback.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Mostra/esconde a pílula e mantém seu estado sincronizado com o Player. */
class PanelOverlay(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val settings = Settings(ctx)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var root: FrameLayout? = null
    private var view: PanelView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var observing = false

    val isShown: Boolean get() = root != null

    fun show() {
        if (root != null) {
            render()
            return
        }
        val container = FrameLayout(ctx)
        val pill = PanelView(ctx)
        container.addView(pill, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ))
        pill.collapsed = settings.panelCollapsed

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            Overlays.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = settings.panelX
            y = settings.panelY
        }

        pill.onAction = { action -> handle(pill, action) }
        pill.onMove = { dx, dy ->
            val p = lp
            if (p != null) {
                p.x = (p.x + dx.toInt()).coerceIn(-dp(40), screenW() - dp(60))
                p.y = (p.y + dy.toInt()).coerceIn(0, screenH() - dp(80))
                runCatching { wm.updateViewLayout(container, p) }
                settings.panelX = p.x
                settings.panelY = p.y
            }
        }
        pill.onLongPress = { showMenu() }
        pill.onAutoCollapse = {
            if (!Player.state.value.running) {
                pill.collapsed = true
                settings.panelCollapsed = true
                applySize(pill)
            }
        }

        val added = runCatching { wm.addView(container, params) }.isSuccess
        if (!added) {
            Overlays.toast(ctx, "Não foi possível mostrar o painel")
            return
        }
        root = container
        view = pill
        lp = params
        applySize(pill)
        render()
        if (!observing) {
            observing = true
            observe()
        }
    }

    fun hide() {
        hideMenu()
        view?.dispose()
        root?.let { runCatching { wm.removeViewImmediate(it) } }
        root = null
        view = null
        lp = null
    }

    fun dispose() {
        hide()
        scope.cancel()
    }

    /** Remove e readiciona a janela para ficar acima dos pinos em modo de edição. */
    fun bringToFront() {
        val r = root ?: return
        val p = lp ?: return
        hideMenu()
        runCatching { wm.removeViewImmediate(r) }
        if (runCatching { wm.addView(r, p) }.isFailure) {
            root = null
            view = null
            lp = null
            return
        }
        render()
    }

    private fun applySize(pill: PanelView) {
        val p = lp ?: return
        val scale = settings.panelScale / 100f
        val longSide = dp((252f * scale).toInt())
        val shortSide = dp((48f * scale).toInt())
        if (pill.collapsed) {
            p.width = shortSide
            p.height = shortSide
        } else if (settings.panelVertical) {
            p.width = shortSide
            p.height = longSide
        } else {
            p.width = longSide
            p.height = shortSide
        }
        root?.let { runCatching { wm.updateViewLayout(it, p) } }
    }

    fun render() {
        val v = view ?: return
        val st = Player.state.value
        v.state = PanelState(
            running = st.running,
            paused = st.paused,
            index = st.index,
            total = st.total,
            pointsVisible = st.pointsVisible,
            scriptName = st.scriptName
        )
        if (st.running && v.collapsed) {
            // durante a execução fica compacto, mas visível
        }
    }

    private fun observe() {
        scope.launch {
            Player.state.collectLatest { render() }
        }
    }

    private fun handle(pill: PanelView, action: PanelView.Action) {
        when (action) {
            PanelView.Action.PLAY_PAUSE -> {
                Player.toggleFromPanel(ctx)
                if (pill.collapsed) {
                    pill.expand()
                    applySize(pill)
                }
            }
            PanelView.Action.RECORD -> {
                startRecord()
            }
            PanelView.Action.STOP -> Player.stop()
            PanelView.Action.EYE -> Player.togglePoints()
            PanelView.Action.CLOSE -> {
                if (br.com.tapflow.playback.Player.state.value.running) br.com.tapflow.playback.Player.stop()
                settings.panelEnabled = false
                hideMenu()
                hide()
                Overlays.toast(ctx, "Painel fechado · reative em TapFlow → Ajustes")
            }
            PanelView.Action.COLLAPSE -> {
                pill.collapsed = true
                settings.panelCollapsed = true
                applySize(pill)
            }
            PanelView.Action.LABEL, PanelView.Action.EXPAND -> {
                if (pill.collapsed) {
                    pill.expand()
                    settings.panelCollapsed = false
                    applySize(pill)
                } else {
                    showMenu()
                }
            }
        }
        // garante que o painel continua visível no estado correto
        view?.postDelayed({ render() }, 60)
    }

    /** Grava direto do painel, sem abrir a interface do TapFlow. */
    private fun startRecord() {
        hideMenu()
        if (!Overlays.isAttached) {
            Overlays.toast(ctx, "Ative a acessibilidade do TapFlow")
            return
        }
        Overlays.startRecording(onSaved = { script ->
            Overlays.toast(ctx, "Gravação salva: ${script.steps.size} passos")
        })
    }

    private var menu: FrameLayout? = null

    private fun hideMenu() {
        menu?.let { runCatching { wm.removeViewImmediate(it) } }
        menu = null
    }

    /**
     * Menu desenhado como janela de overlay (não usa AlertDialog):
     * um diálogo com contexto de serviço pode estourar BadTokenException em Android 8+.
     */
    private fun showMenu() {
        hideMenu()
        val p = lp ?: return
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = br.com.tapflow.ui.Ui.rounded(0xF01B1B22.toInt(), 14f, ctx, 0x33FFFFFF)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add("Abrir TapFlow" to { hideMenu(); Overlays.openApp() })
        items.add("▶ Rodar script…" to { showScriptsMenu() })
        items.add("● Gravar agora" to { startRecord() })
        if (Player.state.value.running) {
            items.add(
                (if (Overlays.isPinEditing) "✓ Concluir ajuste de pinos" else "✥ Ajustar pinos") to {
                    hideMenu()
                    Overlays.setPinEditMode(!Overlays.isPinEditing)
                }
            )
            if (Overlays.isPinEditing) {
                val sel = Overlays.pinSelectedCount
                if (sel < Overlays.pinMovableCount) {
                    items.add("Selecionar todos os pinos" to {
                        hideMenu()
                        Overlays.pinSelectAll()
                    })
                }
                if (sel > 0) {
                    items.add("Limpar seleção ($sel)" to {
                        hideMenu()
                        Overlays.pinClearSelection()
                    })
                }
                items.add("↶ Desfazer ajuste" to {
                    hideMenu()
                    Overlays.pinUndo()
                })
            }
        }
        items.add(repeatLabel() to { cycleRepeat(); hideMenu(); showMenu() })
        items.add(
            (if (Player.state.value.pointsVisible) "Ocultar cliques" else "Mostrar cliques") to {
                hideMenu()
                Player.togglePoints()
            }
        )
        items.add("Velocidade ${settings.speedPct}%" to { cycleSpeed(); hideMenu(); showMenu() })
        items.add("Fechar painel" to {
            if (br.com.tapflow.playback.Player.state.value.running) br.com.tapflow.playback.Player.stop()
            settings.panelEnabled = false
            hideMenu()
            hide()
            Overlays.toast(ctx, "Painel fechado · reative em TapFlow → Ajustes")
        })

        items.forEach { (label, action) ->
            val tv = br.com.tapflow.ui.Ui.tv(ctx, label, 14f, br.com.tapflow.ui.Ui.FG, true).apply {
                setPadding(dp(14), dp(11), dp(18), dp(11))
                isClickable = true
                setOnClickListener { action() }
            }
            col.addView(tv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        // com muitos itens (modo de ajuste de pinos) o menu rola em vez de passar da tela
        val maxMenuH = (screenH() - (p.y + dp(52)) - dp(16)).coerceAtLeast(dp(160))
        val scroll = object : android.widget.ScrollView(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec,
                    MeasureSpec.makeMeasureSpec(maxMenuH, MeasureSpec.AT_MOST))
            }
        }.apply { addView(col) }
        val container = FrameLayout(ctx).apply {
            addView(scroll, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
            setOnTouchListener { _, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_OUTSIDE) {
                    hideMenu(); true
                } else false
            }
        }
        val mp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            Overlays.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = p.x.coerceAtMost((screenW() - dp(190)).coerceAtLeast(0))
            y = (p.y + dp(52)).coerceAtMost((screenH() - dp(240)).coerceAtLeast(0))
        }
        if (runCatching { wm.addView(container, mp) }.isSuccess) menu = container
    }

    private fun showScriptsMenu() {
        hideMenu()
        val p = lp ?: return
        val scripts = br.com.tapflow.data.ScriptRepo(ctx).list()
        if (scripts.isEmpty()) {
            Overlays.toast(ctx, "Nenhum script gravado")
            return
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = br.com.tapflow.ui.Ui.rounded(0xF01B1B22.toInt(), 14f, ctx, 0x33FFFFFF)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val title = br.com.tapflow.ui.Ui.tv(ctx, "Scripts gravados", 14f, br.com.tapflow.ui.Ui.FG, true).apply {
            setPadding(dp(14), dp(8), dp(14), dp(4))
        }
        col.addView(title)
        scripts.forEach { script ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(8), dp(14), dp(8))
                isClickable = true
                setOnClickListener {
                    hideMenu()
                    Player.start(ctx, script)
                    Overlays.toast(ctx, "Executando: ${script.name}")
                }
            }
            row.addView(br.com.tapflow.ui.Ui.tv(ctx, script.name, 13f, br.com.tapflow.ui.Ui.FG, true))
            row.addView(br.com.tapflow.ui.Ui.tv(ctx, script.summaryLine(), 11f, br.com.tapflow.ui.Ui.MUTED))
            col.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        val back = br.com.tapflow.ui.Ui.tv(ctx, "← Voltar", 13f, br.com.tapflow.ui.Ui.MUTED, true).apply {
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isClickable = true
            setOnClickListener { hideMenu(); showMenu() }
        }
        col.addView(back)

        val container = FrameLayout(ctx).apply {
            addView(col, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ))
            setOnTouchListener { _, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_OUTSIDE) {
                    hideMenu(); true
                } else false
            }
        }
        val mp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            Overlays.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = p.x.coerceAtMost((screenW() - dp(220)).coerceAtLeast(0))
            y = (p.y + dp(52)).coerceAtMost((screenH() - dp(300)).coerceAtLeast(0))
        }
        if (runCatching { wm.addView(container, mp) }.isSuccess) menu = container
    }

    private fun repeatValues(): List<Int> = listOf(1, 2, 3, 5, 10, 0)

    private fun repeatLabel(): String {
        val repeat = Player.activeScript()?.repeat
        return when {
            repeat == null -> "Repetições: —"
            repeat <= 0 -> "Repetições: sem limite"
            else -> "Repetições: $repeat×"
        }
    }

    /** Alterna 1× → 2× → 3× → 5× → 10× → sem limite no script atual. */
    private fun cycleRepeat() {
        val repo = ScriptRepo(ctx)
        val script = Player.activeScript() ?: repo.list().firstOrNull()
        if (script == null) {
            Overlays.toast(ctx, "Nenhum script para repetir")
            return
        }
        val values = repeatValues()
        val index = values.indexOf(script.repeat).let { if (it < 0) 0 else it }
        script.repeat = values[(index + 1) % values.size]
        repo.save(script)
        Overlays.toast(
            ctx,
            if (script.repeat <= 0) "Repetir: sem limite" else "Repetir: ${script.repeat}×"
        )
    }

    private fun cycleSpeed() {
        val next = when (settings.speedPct) {
            100 -> 150
            150 -> 200
            200 -> 75
            else -> 100
        }
        settings.speedPct = next
        Overlays.toast(ctx, "Velocidade ${next}%")
    }

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    private fun screenW(): Int = ctx.resources.displayMetrics.widthPixels
    private fun screenH(): Int = ctx.resources.displayMetrics.heightPixels
}

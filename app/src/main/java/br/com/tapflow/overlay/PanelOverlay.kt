package br.com.tapflow.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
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

    private fun applySize(pill: PanelView) {
        val p = lp ?: return
        val scale = settings.panelScale / 100f
        val side = dp(((if (pill.collapsed) 44f else 180f) * scale).toInt())
        val height = dp((44f * scale).toInt())
        p.width = side
        p.height = height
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
            PanelView.Action.STOP -> Player.stop()
            PanelView.Action.EYE -> Player.togglePoints()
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

    private fun showMenu() {
        val items = arrayOf(
            "Abrir TapFlow", "Esconder painel", "Mostrar/ocultar cliques",
            "Velocidade: ${settings.speedPct}%", "Fechar"
        )
        android.app.AlertDialog.Builder(ctx, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("TapFlow")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> Overlays.openApp()
                    1 -> {
                        settings.panelEnabled = false
                        Overlays.hidePanel()
                    }
                    2 -> Player.togglePoints()
                    3 -> cycleSpeed()
                    4 -> {
                        settings.panelEnabled = false
                        Overlays.hidePanel()
                    }
                }
            }
            .show()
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

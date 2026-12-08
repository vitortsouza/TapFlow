package br.com.tapflow.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.TapLog
import br.com.tapflow.record.Recorder
import br.com.tapflow.ui.AppPicker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot

/**
 * Modo gravação.
 *
 * A camada de captura (tela cheia) recebe o gesto do usuário e o REENVIA ao app de
 * baixo com `dispatchGesture`. Para o toque injetado não cair na própria camada, ela
 * fica apenas com `FLAG_NOT_TOUCHABLE` durante o envio — a janela NUNCA é removida.
 *
 * Remover/readicionar a view recriava o input channel e perdia os toques que caíam no
 * intervalo (era a causa do "tenho que tocar 10 vezes"). Como `TYPE_ACCESSIBILITY_OVERLAY`
 * é um *trusted overlay* no sistema, o toque atravessa a camada sem o bloqueio de
 * "untrusted touch" do Android 12+.
 *
 * Cada gesto tem exatamente um callback de conclusão (callback do sistema ou watchdog),
 * garantido pelo token, então a fila nunca trava.
 */
class RecordOverlay(
    private val svc: TapService,
    private val onSaved: (Script) -> Unit,
    /** true = overlay captura o gesto e reenvia; false = grava pelos eventos de acessibilidade. */
    private val captureTouches: Boolean = true
) {

    private val ctx: Context = svc
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = ctx.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val recorder = Recorder(svc.screenW, svc.screenH)

    private sealed class RecJob {
        data class Tap(val px: Float, val py: Float, val holdMs: Long) : RecJob()
        data class Swipe(val points: List<Pair<Float, Float>>, val durationMs: Long) : RecJob()
    }

    private var capture: CaptureView? = null
    private var captureLp: WindowManager.LayoutParams? = null
    private var bar: BarView? = null
    private var finished = false
    private var paused = false
    private var capturing = false
    private var startedOnce = false
    private var busy = false
    private val pending = ArrayDeque<RecJob>()
    private var relayToken = 0

    /** Origem do gesto que está sendo reenviado (para reconhecer o eco). */
    private var relayX = 0f
    private var relayY = 0f
    /** Até quando um toque no mesmo ponto pode ser o eco do gesto reenviado. */
    private var relayEchoUntil = 0L
    /** Último app que veio para a frente durante a gravação (vira o app alvo). */
    private var foregroundPkg = ""

    fun show() {
        TapLog.init(svc)
        if (bar != null) return

        if (captureTouches) {
            val c = CaptureView()
            val cp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                Overlays.overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            if (!runCatching { wm.addView(c, cp) }.isSuccess) {
                Overlays.toast(svc, "Não foi possível iniciar a gravação")
                return
            }
            capture = c
            captureLp = cp
        }

        val b = BarView()
        val bp = WindowManager.LayoutParams(
            dp(300f), dp(54f),
            Overlays.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(60f)
        }
        if (!runCatching { wm.addView(b, bp) }.isSuccess) {
            release()
            Overlays.toast(svc, "Não foi possível iniciar a gravação")
            return
        }
        bar = b
        // Sempre registra: no modo overlay a ponte só serve para saber qual app está
        // na frente (vínculo automático do app alvo).
        RecordBridge.set(this)
        TapLog.i(
            "Record",
            "gravação aberta (${if (captureTouches) "overlay" else "eventos"}) · tela ${svc.screenW}x${svc.screenH}"
        )
        countdown()
    }

    fun finish() {
        if (finished) return
        finished = true
        capturing = false
        pending.clear()
        main.removeCallbacksAndMessages(null)
        RecordBridge.clear(this)
        release()
        val steps = recorder.snapshot()
        TapLog.i("Record", "gravação finalizada · ${steps.size} passos")
        if (steps.isEmpty()) {
            Overlays.toast(svc, "Nada gravado")
            return
        }
        val stamp = SimpleDateFormat("dd/MM HH:mm", Locale.forLanguageTag("pt-BR")).format(Date())
        val script = Script(
            name = "Gravação $stamp",
            recW = svc.screenW,
            recH = svc.screenH
        )
        script.steps.addAll(steps)
        if (foregroundPkg.isNotBlank()) {
            script.targetPackage = foregroundPkg
            TapLog.i("Record", "app alvo vinculado: $foregroundPkg")
        }
        ScriptRepo(svc).save(script)
        onSaved(script)
        Overlays.toast(
            svc,
            if (script.targetPackage.isBlank()) "${steps.size} passos salvos"
            else "${steps.size} passos · abre ${AppPicker.labelFor(svc, script.targetPackage)}"
        )
    }

    /** Descarta a gravação em andamento sem salvar (serviço caiu ou usuário cancelou). */
    fun cancel() {
        if (finished) return
        finished = true
        capturing = false
        pending.clear()
        main.removeCallbacksAndMessages(null)
        RecordBridge.clear(this)
        release()
        TapLog.i("Record", "gravação cancelada sem salvar")
    }

    /**
     * Modo "por eventos": sem camada de captura, o toque do usuário chega ao app de
     * baixo nativamente e a posição vem dos limites do nó clicado.
     */
    fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        // Vale nos dois modos: guarda o app que está na frente para vincular ao script.
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotBlank() && pkg != svc.packageName) foregroundPkg = pkg
        }
        if (captureTouches || finished || !capturing || paused) return
        if (type != AccessibilityEvent.TYPE_VIEW_CLICKED &&
            type != AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        ) return
        if (event.packageName?.toString() == svc.packageName) return
        val node = event.source ?: return
        val rect = android.graphics.Rect()
        runCatching { node.getBoundsInScreen(rect) }
        runCatching { node.recycle() }
        if (rect.width() <= 0 || rect.height() <= 0) return
        val long = type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        val hold = if (long) 600L else 40L
        val at = event.eventTime
        recorder.tap(rect.centerX().toFloat(), rect.centerY().toFloat(), hold, at, at + hold)
        bar?.render(BarState(true, recorder.count, "●", "Gravando (eventos)", false))
        TapLog.d("Record", "toque por evento em ${rect.centerX()},${rect.centerY()}")
    }

    private fun countdown() {
        var n = 3
        bar?.render(BarState(false, 0, "$n", "Abra o app que quer automatizar…", false))
        val tick = object : Runnable {
            override fun run() {
                n--
                if (n > 0) {
                    bar?.render(BarState(false, 0, "$n", "Abra o app que quer automatizar…", false))
                    main.postDelayed(this, 600)
                } else {
                    startCapture()
                }
            }
        }
        main.postDelayed(tick, 600)
    }

    private fun startCapture() {
        if (finished) return
        if (!startedOnce) {
            recorder.start()
            startedOnce = true
        } else {
            recorder.markBreak()
        }
        paused = false
        capturing = true
        setTouchable(true)
        processQueue()
        bar?.render(BarState(true, recorder.count, "●", "Gravando", false))
        TapLog.i("Record", "captura iniciada")
    }

    private fun togglePause() {
        if (!capturing && !paused) {
            Overlays.toast(svc, "Aguarde a contagem")
            return
        }
        paused = !paused
        if (paused) {
            capturing = false
            recorder.markBreak()
            pending.clear()
            setTouchable(false)
            bar?.render(BarState(true, recorder.count, "| |", "Pausado · toque livre", true))
            TapLog.i("Record", "gravação pausada em ${recorder.count} passos")
        } else {
            recorder.markBreak()
            capturing = true
            setTouchable(true)
            processQueue()
            bar?.render(BarState(true, recorder.count, "●", "Gravando", false))
            TapLog.i("Record", "gravação retomada")
        }
    }

    private fun release() {
        capture?.let { runCatching { wm.removeViewImmediate(it) } }
        bar?.let { runCatching { wm.removeViewImmediate(it) } }
        capture = null
        captureLp = null
        bar = null
    }

    /** Liga/desliga o consumo de toque sem recriar a janela. */
    private fun setTouchable(on: Boolean) {
        val c = capture ?: return
        val p = captureLp ?: return
        val want = if (on) {
            p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (p.flags == want) return
        p.flags = want
        runCatching { wm.updateViewLayout(c, p) }
    }

    private fun dp(v: Float): Int = (v * density).toInt()

    /**
     * Reenvia o gesto mantendo a camada **tocável**.
     *
     * É isso que faz o toque injetado atravessar para o app de baixo: o overlay de
     * acessibilidade é *trusted* e o gesto chega aos dois. Quando a camada virava
     * `FLAG_NOT_TOUCHABLE` antes de injetar, o app de baixo parava de receber o toque
     * (regressão da 1.1.1). O gesto que volta para cá é descartado pelo filtro de eco,
     * então ele não vira um segundo passo.
     *
     * O callback passa por um token: só o primeiro disparo (sistema ou watchdog)
     * libera a fila.
     */
    private fun processQueue() {
        if (finished || paused || !capturing || busy) return
        val job = pending.removeFirstOrNull() ?: return
        busy = true
        val dur = when (job) {
            is RecJob.Tap -> job.holdMs.coerceIn(30L, 5000L)
            is RecJob.Swipe -> job.durationMs.coerceIn(40L, 5000L)
        }
        val start = when (job) {
            is RecJob.Tap -> job.px to job.py
            is RecJob.Swipe -> job.points.first().first to job.points.first().second
        }
        relayX = start.first
        relayY = start.second
        val token = ++relayToken
        var delivered = false
        val done: (Boolean) -> Unit = { ok ->
            if (!delivered && token == relayToken) {
                delivered = true
                busy = false
                TapLog.d("Record", "gesto reenviado ok=$ok · fila=${pending.size}")
                processQueue()
            }
        }
        main.postDelayed({ done(false) }, dur + RELAY_TIMEOUT_MS)
        // Um ciclo de entrada depois do ACTION_UP: o gesto do usuário já terminou e o
        // injetado não se mistura com ele.
        main.postDelayed({
            if (finished || token != relayToken) return@postDelayed
            relayEchoUntil = SystemClock.uptimeMillis() + ECHO_WINDOW_MS
            replay(job, dur, done)
        }, RELAY_GAP_MS)
    }

    private fun replay(job: RecJob, durationMs: Long, onDone: (Boolean) -> Unit) {
        if (finished) {
            onDone(false)
            return
        }
        when (job) {
            is RecJob.Tap -> svc.tap(job.px, job.py, durationMs) { onDone(it) }
            is RecJob.Swipe -> svc.swipe(job.points, durationMs) { onDone(it) }
        }
    }

    // ---------- camada de captura ----------

    @SuppressLint("ViewConstructor")
    private inner class CaptureView : View(svc) {

        private var downX = 0f
        private var downY = 0f
        private var downAt = 0L
        private var isSwipe = false
        private val points = mutableListOf<Pair<Float, Float>>()
        private val slop = 10f * density
        private val sampleSlop = 6f * density
        private var swallowingEcho = false

        /** Toque que chega no ponto de origem do gesto reenviado logo após injetá-lo. */
        private fun isOwnInjection(event: MotionEvent): Boolean {
            if (SystemClock.uptimeMillis() > relayEchoUntil) return false
            return hypot(event.rawX - relayX, event.rawY - relayY) <= ECHO_SLOP_DP * density
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            // gesto injetado não chega aqui: a camada está NOT_TOUCHABLE durante o envio.
            // Se ainda assim chegar (corrida com o window manager), ele é descartado.
            if (swallowingEcho) {
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) swallowingEcho = false
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_DOWN && isOwnInjection(event)) {
                swallowingEcho = true
                TapLog.d("Record", "eco do gesto reenviado descartado")
                return true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downAt = SystemClock.uptimeMillis()
                    isSwipe = false
                    points.clear()
                    points.add(downX to downY)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!isSwipe && hypot(dx, dy) > slop) isSwipe = true
                    if (isSwipe) {
                        val last = points.last()
                        if (hypot(event.rawX - last.first, event.rawY - last.second) >= sampleSlop) {
                            points.add(event.rawX to event.rawY)
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val hold = (SystemClock.uptimeMillis() - downAt).coerceAtLeast(1L)
                    val px = event.rawX
                    val py = event.rawY
                    if (isSwipe) {
                        if (points.size < 2) points.add(px to py)
                        val path = points.toList()
                        val dur = hold.coerceIn(40L, 5000L)
                        recorder.swipe(path, hold, downAt, downAt + hold)
                        pending.addLast(RecJob.Swipe(path, dur))
                    } else {
                        val dur = hold.coerceIn(30L, 5000L)
                        recorder.tap(px, py, hold, downAt, downAt + hold)
                        pending.addLast(RecJob.Tap(px, py, dur))
                    }
                    processQueue()
                    bar?.render(BarState(true, recorder.count, "●", "Gravando", false))
                    return true
                }
                MotionEvent.ACTION_CANCEL -> return true
            }
            return true
        }
    }

    // ---------- barra de gravação ----------

    data class BarState(
        val active: Boolean,
        val count: Int,
        val badge: String,
        val label: String,
        val paused: Boolean
    )

    @SuppressLint("ViewConstructor")
    private inner class BarView : View(svc) {

        private var state = BarState(false, 0, "3", "Abra o app que quer automatizar…", false)
        private fun dpf(v: Float): Float = v * density

        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF01A1014.toInt() }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dpf(1f); color = 0x44FF6B6B
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF5C5C.toInt() }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEDEDF2.toInt(); textSize = dpf(13f); isAntiAlias = true
        }
        private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB9B9C4.toInt(); textSize = dpf(10.5f)
        }
        private val stopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF5C5C.toInt() }
        private val holdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF26262E.toInt() }
        private val btnText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF101014.toInt(); textSize = dpf(12f)
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }
        private val holdText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEDEDF2.toInt(); textSize = dpf(12f)
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }

        fun render(s: BarState) {
            state = s
            invalidate()
        }

        private val stopW get() = dpf(56f)
        private val pauseW get() = dpf(84f)
        private val stopLeft get() = width - dpf(10f) - stopW
        private val pauseLeft get() = stopLeft - dpf(8f) - pauseW

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val r = h / 2f
            canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, bg)
            canvas.drawRoundRect(RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f), r, r, border)

            val cy = h / 2f
            if (state.active) canvas.drawCircle(dpf(18f), cy, dpf(5f), dot)
            canvas.drawText(
                if (state.active) "${state.count}" else state.badge,
                dpf(30f), cy + dpf(4.5f),
                text.apply { textSize = if (state.active) dpf(13f) else dpf(15f) }
            )
            canvas.drawText(state.label, dpf(48f), cy + dpf(4f), sub)

            val ph = dpf(32f)
            val pTop = cy - ph / 2f
            canvas.drawRoundRect(RectF(pauseLeft, pTop, pauseLeft + pauseW, pTop + ph), dpf(16f), dpf(16f), holdPaint)
            val pauseLabel = if (state.paused) "Continuar" else "Pausar"
            val pw = holdText.measureText(pauseLabel)
            canvas.drawText(pauseLabel, pauseLeft + (pauseW - pw) / 2f, cy + dpf(4f), holdText)

            val sh = dpf(32f)
            val sTop = cy - sh / 2f
            canvas.drawRoundRect(RectF(stopLeft, sTop, stopLeft + stopW, sTop + sh), dpf(16f), dpf(16f), stopPaint)
            val sw = btnText.measureText("Parar")
            canvas.drawText("Parar", stopLeft + (stopW - sw) / 2f, cy + dpf(4f), btnText)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                if (event.x >= stopLeft) {
                    TapLog.i("Record", "parar pela barra")
                    finish()
                    return true
                }
                if (event.x >= pauseLeft && event.x < pauseLeft + pauseW) {
                    togglePause()
                    return true
                }
            }
            return true
        }
    }

    companion object {
        /** Intervalo entre o fim do toque do usuário e a injeção do gesto. */
        private const val RELAY_GAP_MS = 16L
        /** Janela (a partir da injeção) em que um toque no mesmo ponto é eco. */
        private const val ECHO_WINDOW_MS = 150L
        /** Tolerância (dp) para reconhecer o eco do próprio gesto. */
        private const val ECHO_SLOP_DP = 3f
        /** Se o sistema não chamar o callback do gesto, a fila é liberada. */
        private const val RELAY_TIMEOUT_MS = 1500L
    }
}

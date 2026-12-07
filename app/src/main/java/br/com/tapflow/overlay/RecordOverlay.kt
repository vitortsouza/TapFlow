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
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.TapLog
import br.com.tapflow.record.Recorder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot

/**
 * Modo gravação.
 *
 * A camada em tela cheia recebe o gesto do usuário e o REENVIA ao app de baixo
 * (dispatchGesture). Para o reenvio não voltar para a própria camada (o que travava a tela),
 * a camada fica FLAG_NOT_TOUCHABLE no instante do disparo e volta a capturar no callback do gesto.
 * Gestos gerados por acessibilidade são ignorados, o que evita qualquer laço.
 *
 * A barra no topo mostra o contador e os botões Pausar/Continuar e Parar.
 */
class RecordOverlay(private val svc: TapService, private val onSaved: (Script) -> Unit) {

    private val ctx: Context = svc
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = ctx.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val recorder = Recorder(svc.screenW, svc.screenH)

    private var capture: CaptureView? = null
    private var captureLp: WindowManager.LayoutParams? = null
    private var bar: BarView? = null
    private var finished = false
    private var paused = false
    private var capturing = false
    private var startedOnce = false
    private var dispatching = false

    fun show() {
        TapLog.init(svc)
        if (capture != null) return
        val c = CaptureView()
        val cp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            Overlays.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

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

        val ok = runCatching {
            wm.addView(c, cp)
            wm.addView(b, bp)
        }.isSuccess
        if (!ok) {
            Overlays.toast(svc, "Não foi possível iniciar a gravação")
            return
        }
        capture = c
        captureLp = cp
        bar = b
        TapLog.i("Record", "gravação aberta · tela ${svc.screenW}x${svc.screenH}")
        countdown()
    }

    fun finish() {
        if (finished) return
        finished = true
        main.removeCallbacksAndMessages(null)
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
        ScriptRepo(svc).save(script)
        onSaved(script)
        Overlays.toast(svc, "${steps.size} passos salvos")
    }

    private fun countdown() {
        var n = 2
        bar?.render(BarState(false, 0, "$n", "Toque para abrir o app…", false))
        val tick = object : Runnable {
            override fun run() {
                n--
                if (n > 0) {
                    bar?.render(BarState(false, 0, "$n", "Toque para abrir o app…", false))
                    main.postDelayed(this, 800)
                } else {
                    startCapture()
                }
            }
        }
        main.postDelayed(tick, 800)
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
        setCaptureTouchable(true)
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
            setCaptureTouchable(false)
            bar?.render(BarState(true, recorder.count, "| |", "Pausado · toque livre", true))
            TapLog.i("Record", "gravação pausada em ${recorder.count} passos")
        } else {
            recorder.markBreak()
            capturing = true
            setCaptureTouchable(true)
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

    /** Liga/desliga o consumo de toque sem remover a janela (troca de flag é imediata). */
    private fun setCaptureTouchable(touchable: Boolean) {
        val c = capture ?: return
        val p = captureLp ?: return
        val currentlyTouchable = (p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0
        if (currentlyTouchable == touchable) return
        p.flags = if (touchable) {
            p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        } else {
            p.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        runCatching { wm.updateViewLayout(c, p) }
    }

    /**
     * Deixa o app de baixo receber o gesto: desliga o toque da camada, espera um frame
     * para o WindowManager aplicar e só então dispara. Religar no callback (ou no timeout).
     */
    private fun replay(durationMs: Long, dispatch: ((Boolean) -> Unit) -> Unit) {
        if (finished) return
        dispatching = true
        setCaptureTouchable(false)
        main.postDelayed({
            if (finished) return@postDelayed
            var done = false
            val finishOnce: (Boolean) -> Unit = { ok ->
                if (!done) {
                    done = true
                    dispatching = false
                    if (!finished && !paused && capturing) setCaptureTouchable(true)
                    TapLog.d("Record", "gesto reenviado ok=$ok")
                }
            }
            dispatch(finishOnce)
            main.postDelayed({ if (!done) finishOnce(false) }, durationMs + 900L)
        }, 32L)
    }

    private fun dp(v: Float): Int = (v * density).toInt()

    // ---------- camada de captura ----------

    @SuppressLint("ViewConstructor")
    private inner class CaptureView : View(svc) {

        private var downX = 0f
        private var downY = 0f
        private var downAt = 0L
        private var lastSampleAt = 0L
        private var isSwipe = false
        private val points = mutableListOf<Pair<Float, Float>>()
        private val slop = 10f * density

        override fun onTouchEvent(event: MotionEvent): Boolean {
            // gesto injetado pela acessibilidade (o nosso próprio reenvio): nunca regravar
            // gestos injetados pela acessibilidade (o nosso próprio reenvio) carregam o bit 0x8
            if ((event.flags and 0x8) != 0) return true
            if (dispatching) return true

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downAt = SystemClock.uptimeMillis()
                    lastSampleAt = downAt
                    isSwipe = false
                    points.clear()
                    points.add(downX to downY)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!isSwipe && hypot(dx, dy) > slop) isSwipe = true
                    val now = SystemClock.uptimeMillis()
                    val last = points.last()
                    if (isSwipe && now - lastSampleAt >= 16 &&
                        hypot(event.rawX - last.first, event.rawY - last.second) >= 3f * density
                    ) {
                        points.add(event.rawX to event.rawY)
                        lastSampleAt = now
                    }
                    bar?.render(BarState(true, recorder.count, "●", if (isSwipe) "Deslizando" else "Gravando", false))
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val upAt = SystemClock.uptimeMillis()
                    val hold = (upAt - downAt).coerceAtLeast(1L)
                    val px = event.rawX
                    val py = event.rawY
                    if (isSwipe) {
                        if (points.size < 2) points.add(px to py)
                        val path = points.toList()
                        val dur = hold.coerceIn(40L, 5000L)
                        recorder.swipe(path, hold, downAt, upAt)
                        TapLog.d("Record", "swipe ${path.size} pts dur=$dur")
                        replay(dur) { done -> svc.swipe(path, dur) { ok -> done(ok) } }
                    } else {
                        val dur = hold.coerceIn(30L, 5000L)
                        recorder.tap(px, py, hold, downAt, upAt)
                        TapLog.d("Record", "tap (${px.toInt()},${py.toInt()}) hold=$hold")
                        replay(dur) { done -> svc.tap(px, py, dur) { ok -> done(ok) } }
                    }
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

        private var state = BarState(false, 0, "2", "Toque para abrir o app…", false)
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

            // botão pausar/continuar
            val ph = dpf(32f)
            val pTop = cy - ph / 2f
            canvas.drawRoundRect(RectF(pauseLeft, pTop, pauseLeft + pauseW, pTop + ph), dpf(16f), dpf(16f), holdPaint)
            val pauseLabel = if (state.paused) "Continuar" else "Pausar"
            val pw = holdText.measureText(pauseLabel)
            canvas.drawText(pauseLabel, pauseLeft + (pauseW - pw) / 2f, cy + dpf(4f), holdText)

            // botão parar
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
        // TAG removed (TapLog handles tags)
    }
}

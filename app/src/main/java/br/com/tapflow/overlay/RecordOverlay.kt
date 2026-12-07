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
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.record.Recorder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Modo gravação: uma camada em tela cheia recebe os toques e os reenvia ao app de baixo
 * (dispatchGesture), enquanto a barra vermelha no topo mostra o contador e o botão Parar.
 */
class RecordOverlay(private val svc: TapService, private val onSaved: (Script) -> Unit) {

    private val ctx: Context = svc
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = ctx.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val recorder = Recorder(svc.screenW, svc.screenH)

    private var capture: CaptureView? = null
    private var bar: BarView? = null
    private var finished = false

    fun show() {
        if (capture != null) return
        val c = CaptureView()
        val cp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            Overlays.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        val b = BarView()
        val bp = WindowManager.LayoutParams(
            dp(210f), dp(52f),
            Overlays.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(72f)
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
        bar = b
        countdown()
    }

    fun finish() {
        if (finished) return
        finished = true
        main.removeCallbacksAndMessages(null)
        release()
        val steps = recorder.snapshot()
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
        var n = 3
        bar?.render(BarState(false, 0, n.toString(), "Prepare o app…"))
        val tick = object : Runnable {
            override fun run() {
                n--
                if (n > 0) {
                    bar?.render(BarState(false, 0, n.toString(), "Prepare o app…"))
                    main.postDelayed(this, 800)
                } else {
                    startCapture()
                }
            }
        }
        main.postDelayed(tick, 800)
    }

    private fun startCapture() {
        recorder.start()
        bar?.render(BarState(true, 0, "●", "Gravando"))
    }

    private fun release() {
        capture?.let { runCatching { wm.removeViewImmediate(it) } }
        bar?.let { runCatching { wm.removeViewImmediate(it) } }
        capture = null
        bar = null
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
        private val slop = 14f * density

        override fun onTouchEvent(event: MotionEvent): Boolean {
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
                        hypot(event.rawX - last.first, event.rawY - last.second) >= 4f * density
                    ) {
                        points.add(event.rawX to event.rawY)
                        lastSampleAt = now
                    }
                    bar?.render(BarState(true, recorder.count, "●", if (isSwipe) "Deslizando" else "Gravando"))
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val upAt = SystemClock.uptimeMillis()
                    val hold = upAt - downAt
                    if (isSwipe) {
                        if (points.size < 2) points.add(event.rawX to event.rawY)
                        recorder.swipe(points.toList(), hold, downAt, upAt)
                        svc.swipe(points.toList(), hold.coerceIn(40L, 5000L))
                    } else {
                        recorder.tap(event.rawX, event.rawY, hold, downAt, upAt)
                        svc.tap(event.rawX, event.rawY, hold.coerceAtLeast(30L))
                    }
                    bar?.render(BarState(true, recorder.count, "●", "Gravando"))
                    return true
                }
                MotionEvent.ACTION_CANCEL -> return true
            }
            return true
        }
    }

    // ---------- barra de gravação ----------

    data class BarState(val active: Boolean, val count: Int, val badge: String, val label: String)

    @SuppressLint("ViewConstructor")
    private inner class BarView : View(svc) {

        private var state = BarState(false, 0, "3", "Prepare o app…")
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
        private val stopText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF101014.toInt(); textSize = dpf(12f)
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }

        fun render(s: BarState) {
            state = s
            invalidate()
        }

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
                text.apply { if (!state.active) textSize = dpf(15f) else textSize = dpf(13f) }
            )
            canvas.drawText(state.label, dpf(48f), cy + dpf(4f), sub)

            // botão parar
            val bw = dpf(58f)
            val bh = dpf(30f)
            val left = w - bw - dpf(10f)
            val top = cy - bh / 2f
            canvas.drawRoundRect(RectF(left, top, left + bw, top + bh), dpf(15f), dpf(15f), stopPaint)
            val tw = stopText.measureText("Parar")
            canvas.drawText("Parar", left + (bw - tw) / 2f, cy + dpf(4f), stopText)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val bw = dpf(58f) + dpf(14f)
                if (event.x > width - bw) {
                    finish()
                    return true
                }
            }
            return true
        }
    }
}

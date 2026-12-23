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
import br.com.tapflow.data.DraftStore
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.Settings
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
 * fica com `FLAG_NOT_TOUCHABLE` durante o envio — a janela NUNCA é removida (remover
 * recriava o input channel e perdia os toques que caíam no intervalo).
 *
 * O `updateViewLayout` que tira o toque da camada NÃO vale na hora: o window manager
 * aplica o novo flag alguns milissegundos depois. Nesse meio-tempo o gesto injetado
 * volta para esta camada (é o eco que já apareceu como passo duplicado) e o app de
 * baixo não recebe nada — era a causa do "app por trás não reconhece os toques".
 * Por isso o reenvio é adaptativo: se o eco chega, o gesto é injetado de novo depois
 * de uma espera maior, até [RELAY_MAX_ATTEMPTS] tentativas. Quando a camada já está
 * `NOT_TOUCHABLE`, não há eco e o gesto seguiu para o app.
 *
 * Pinos: um overlay próprio ([RecordingPinsOverlay]) desenha os passos já gravados.
 * Ele é NOT_TOUCHABLE durante a captura; na pausa, o botão "Ajustar" libera o arrasto
 * dos pinos para corrigir a posição de um passo.
 *
 * Rascunho: a cada passo novo o estado é salvo em [DraftStore]. Se o processo cair,
 * o app oferece recuperar a gravação na próxima abertura.
 *
 * Cada gesto tem exatamente um callback de conclusão (callback do sistema ou watchdog),
 * garantido pelo token, então a fila nunca trava.
 */
class RecordOverlay(
    private val svc: TapService,
    private val onSaved: (Script) -> Unit,
    /** true = overlay captura o gesto e reenvia; false = grava pelos eventos de acessibilidade. */
    private val captureTouches: Boolean = true,
    /** Script existente a atualizar ("Regravar a partir de um passo"); null = gravação nova. */
    private val baseScript: Script? = null,
    /** Passos do script existente que ficam antes do trecho regravado. */
    private val keepSteps: List<br.com.tapflow.core.Step> = emptyList()
) {

    private val ctx: Context = svc
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = ctx.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val recorder = Recorder(screenSize = { svc.screenW to svc.screenH })

    private sealed class RecJob {
        data class Tap(val px: Float, val py: Float, val holdMs: Long) : RecJob()
        data class Swipe(val points: List<Pair<Float, Float>>, val durationMs: Long) : RecJob()
    }

    private var capture: CaptureView? = null
    private var captureLp: WindowManager.LayoutParams? = null
    private var pins: RecordingPinsOverlay? = null
    private var bar: BarView? = null
    private var barLp: WindowManager.LayoutParams? = null
    private var finished = false
    private var paused = false
    private var capturing = false
    private var recordingActive = false
    private var startedOnce = false
    private var busy = false
    private val pending = ArrayDeque<RecJob>()
    private var relayToken = 0

    /** Pinos visíveis agora (persistido em Settings.showPointsRecording). */
    private var pinsVisible = true
    /** Modo de arrastar pinos (só na pausa). */
    private var editPins = false

    /** Origem do gesto que está sendo reenviado (para reconhecer o eco). */
    private var relayX = 0f
    private var relayY = 0f
    /** Até quando um toque no mesmo ponto pode ser o eco do gesto reenviado. */
    private var relayEchoUntil = 0L
    /** Tentativa atual de reenvio do gesto (0 = a primeira). */
    private var relayAttempt = 0
    /** O último gesto injetado voltou para esta camada em vez de ir ao app de baixo. */
    private var relayAbsorbed = false
    /** Último app que veio para a frente durante a gravação (vira o app alvo). */
    private var foregroundPkg = ""

    fun show() {
        TapLog.init(svc)
        if (bar != null) return

        pinsVisible = Settings(svc).showPointsRecording
        editPins = false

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

        // pinos ficam abaixo da barra (adicionados antes) para a barra sempre receber toque
        pins = RecordingPinsOverlay(svc, recorder) { saveDraft() }.also {
            it.show(pinsVisible)
            it.setEditable(false)
        }

        val b = BarView()
        val sw = svc.resources.displayMetrics.widthPixels
        val barW = minOf(dp(400f), (sw - dp(8f)).coerceAtLeast(dp(240f)))
        val barH = dp(108f)
        val bp = WindowManager.LayoutParams(
            barW, barH,
            Overlays.overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (sw - barW) / 2
            y = dp(48f)
        }
        if (!runCatching { wm.addView(b, bp) }.isSuccess) {
            release()
            Overlays.toast(svc, "Não foi possível iniciar a gravação")
            return
        }
        bar = b
        barLp = bp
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
        recordingActive = false
        pending.clear()
        main.removeCallbacksAndMessages(null)
        RecordBridge.clear(this)
        release()
        val steps = recorder.snapshot()
        TapLog.i("Record", "gravação finalizada · ${steps.size} passos")
        if (steps.isEmpty()) {
            DraftStore.clear(svc)
            Overlays.toast(svc, "Nada gravado")
            return
        }
        if (baseScript != null) {
            if (steps.size <= keepSteps.size) {
                DraftStore.clear(svc)
                Overlays.toast(svc, "Nada novo gravado")
                return
            }
            baseScript.steps.clear()
            baseScript.steps.addAll(steps)
            if (baseScript.targetPackage.isBlank() && foregroundPkg.isNotBlank()) {
                baseScript.targetPackage = foregroundPkg
            }
            baseScript.recW = svc.screenW
            baseScript.recH = svc.screenH
            if (!ScriptRepo(svc).save(baseScript)) {
                Overlays.toast(svc, "Falha ao salvar a gravação. Rascunho mantido.")
                return
            }
            DraftStore.clear(svc)
            onSaved(baseScript)
            Overlays.toast(svc, "${steps.size - keepSteps.size} passos regravados · total ${steps.size}")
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
        val saved = ScriptRepo(svc).save(script)
        if (!saved) {
            Overlays.toast(svc, "Falha ao salvar a gravação. Rascunho mantido.")
            return
        }
        DraftStore.clear(svc)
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
        recordingActive = false
        pending.clear()
        main.removeCallbacksAndMessages(null)
        RecordBridge.clear(this)
        release()
        TapLog.i("Record", "gravação cancelada; rascunho mantido se houver passos")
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
        onStepsChanged()
        renderBar()
        TapLog.d("Record", "toque por evento em ${rect.centerX()},${rect.centerY()}")
    }

    private fun countdown() {
        var n = 3
        bar?.render(BarState(false, 0, "$n", "Abra o app que quer automatizar…", false, pinsVisible, false))
        val tick = object : Runnable {
            override fun run() {
                n--
                if (n > 0) {
                    bar?.render(BarState(false, 0, "$n", "Abra o app que quer automatizar…", false, pinsVisible, false))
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
            recorder.start(keepSteps)
            startedOnce = true
        } else {
            recorder.markBreak()
        }
        paused = false
        editPins = false
        recordingActive = true
        capturing = true
        pins?.setEditable(false)
        setTouchable(true)
        processQueue()
        renderBar()
        pins?.refresh()
        TapLog.i("Record", "captura iniciada")
    }

    private fun renderBar() {
        if (!recordingActive || bar == null) return
        val label = when {
            editPins -> "Ajuste os pinos"
            paused -> "Pausado · toque livre"
            else -> "Gravando"
        }
        bar?.render(BarState(true, recorder.count, "●", label, paused, pinsVisible, editPins))
    }

    private fun togglePause() {
        if (!capturing && !paused) {
            Overlays.toast(svc, "Aguarde a contagem")
            return
        }
        paused = !paused
        editPins = false
        pins?.setEditable(false)
        if (paused) {
            capturing = false
            recorder.markBreak()
            pending.clear()
            setTouchable(false)
            TapLog.i("Record", "gravação pausada em ${recorder.count} passos")
        } else {
            recorder.markBreak()
            capturing = true
            setTouchable(true)
            processQueue()
            TapLog.i("Record", "gravação retomada")
        }
        renderBar()
    }

    /** Liga/desliga o arrasto dos pinos. Só vale com a gravação pausada. */
    private fun setEditPins(on: Boolean) {
        if (!paused) {
            Overlays.toast(svc, "Pause a gravação para ajustar os pinos")
            return
        }
        if (on && !pinsVisible) {
            pinsVisible = true
            Settings(svc).showPointsRecording = true
            pins?.setVisible(true)
        }
        editPins = on
        pins?.setEditable(on)
        renderBar()
    }

    /** Chamado pela tela de Ajustes: aplica a visibilidade dos pinos na gravação atual. */
    fun setPinsVisible(visible: Boolean) {
        if (pinsVisible == visible) return
        togglePinsVisible()
    }

    private fun togglePinsVisible() {
        pinsVisible = !pinsVisible
        Settings(svc).showPointsRecording = pinsVisible
        if (!pinsVisible && editPins) {
            editPins = false
            pins?.setEditable(false)
        }
        pins?.setVisible(pinsVisible)
        pins?.refresh()
        renderBar()
        TapLog.d("Record", "pinos na gravação: ${if (pinsVisible) "visíveis" else "ocultos"}")
    }

    private fun onStepsChanged() {
        pins?.refresh()
        saveDraft()
    }

    private fun saveDraft() {
        if (!startedOnce) return
        val steps = recorder.snapshot()
        if (steps.isEmpty()) return
        val draft = Script(
            name = "Gravação não finalizada",
            recW = svc.screenW,
            recH = svc.screenH
        )
        draft.steps.addAll(steps)
        if (foregroundPkg.isNotBlank()) draft.targetPackage = foregroundPkg
        DraftStore.save(svc, draft)
    }

    private fun release() {
        pins?.hide()
        pins = null
        capture?.let { runCatching { wm.removeViewImmediate(it) } }
        bar?.let { runCatching { wm.removeViewImmediate(it) } }
        capture = null
        captureLp = null
        bar = null
        barLp = null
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

    private fun moveBar(dx: Float, dy: Float) {
        val p = barLp ?: return
        val sw = svc.resources.displayMetrics.widthPixels
        val sh = svc.resources.displayMetrics.heightPixels
        p.x = (p.x + dx.toInt()).coerceIn(0, (sw - dp(60f)).coerceAtLeast(0))
        p.y = (p.y + dy.toInt()).coerceIn(0, (sh - dp(60f)).coerceAtLeast(0))
        runCatching { wm.updateViewLayout(bar, p) }
    }

    private fun undoLast() {
        if (recorder.undo()) {
            onStepsChanged()
            renderBar()
            Overlays.toast(svc, "Último passo desfeito")
        } else {
            Overlays.toast(svc, "Nada para desfazer")
        }
    }

    private fun dp(v: Float): Int = (v * density).toInt()

    /**
     * Reenvia o gesto ao app de baixo.
     *
     * A camada vira `FLAG_NOT_TOUCHABLE` antes da injeção para o gesto não cair nela, mas
     * o sistema aplica o flag com atraso. Se o gesto voltar para cá (eco), ele não chegou
     * no app: o mesmo gesto é injetado de novo depois de uma espera maior. O eco nunca é
     * gravado como passo e, como um toque só é entregue a uma janela, repetir a injeção
     * não duplica a ação no app.
     *
     * O callback passa por token + tentativa: só o disparo atual (sistema ou watchdog)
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
        relayAttempt = 0
        relayAbsorbed = false
        setTouchable(false)

        var delivered = false
        lateinit var done: (Boolean, Int) -> Unit
        done = { ok, attempt ->
            if (!delivered && !finished && token == relayToken && attempt == relayAttempt) {
                if (relayAbsorbed && relayAttempt < RELAY_MAX_ATTEMPTS) {
                    relayAbsorbed = false
                    relayAttempt++
                    TapLog.d("Record", "gesto voltou para a camada · reenviando (${relayAttempt + 1}ª tentativa)")
                    scheduleInject(job, dur, done)
                } else {
                    delivered = true
                    busy = false
                    setTouchable(!paused && capturing)
                    val verdict = if (relayAbsorbed) "não chegou no app" else "entregue"
                    TapLog.d(
                        "Record",
                        "gesto reenviado ok=$ok · $verdict · tentativas=${relayAttempt + 1} · fila=${pending.size}"
                    )
                    processQueue()
                }
            }
        }
        scheduleInject(job, dur, done)
    }

    /**
     * Injeta o gesto depois do intervalo desta tentativa e arma o watchdog dela.
     * A primeira tentativa sai um ciclo de entrada depois do `ACTION_UP`; as seguintes
     * esperam mais, porque o eco significa que o window manager ainda não havia aplicado
     * o `FLAG_NOT_TOUCHABLE`.
     */
    private fun scheduleInject(job: RecJob, durationMs: Long, done: (Boolean, Int) -> Unit) {
        val token = relayToken
        val attempt = relayAttempt
        main.postDelayed({ done(false, attempt) }, durationMs + RELAY_TIMEOUT_MS)
        val wait = if (attempt == 0) RELAY_GAP_MS else RELAY_RETRY_MS
        main.postDelayed({
            if (finished || token != relayToken || attempt != relayAttempt) return@postDelayed
            relayAbsorbed = false
            relayEchoUntil = SystemClock.uptimeMillis() + durationMs + ECHO_WINDOW_MS
            replay(job, durationMs) { ok -> done(ok, attempt) }
        }, wait)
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
                // O gesto injetado caiu aqui: a camada ainda estava tocável quando o
                // sistema o entregou, então ele NÃO chegou ao app de baixo.
                relayAbsorbed = true
                TapLog.d("Record", "eco do gesto reenviado descartado (camada ainda tocável)")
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
                    val upX = event.rawX
                    val upY = event.rawY
                    if (isSwipe) {
                        if (points.size < 2) points.add(upX to upY)
                        val path = points.toList()
                        val dur = hold.coerceIn(40L, 5000L)
                        recorder.swipe(path, hold, downAt, downAt + hold)
                        pending.addLast(RecJob.Swipe(path, dur))
                    } else {
                        // o ponto salvo é onde o dedo ENCOSTOU (DOWN), não onde levantou:
                        // um pequeno deslize no fim do toque não pode mudar o alvo
                        val dur = hold.coerceIn(30L, 5000L)
                        recorder.tap(downX, downY, hold, downAt, downAt + hold)
                        pending.addLast(RecJob.Tap(downX, downY, dur))
                    }
                    onStepsChanged()
                    processQueue()
                    renderBar()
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
        val paused: Boolean,
        val pinsVisible: Boolean = true,
        val editPins: Boolean = false
    )

    @SuppressLint("ViewConstructor")
    private inner class BarView : View(svc) {

        private var state = BarState(false, 0, "3", "Abra o app que quer automatizar…", false)
        private var lastX = 0f
        private var lastY = 0f
        private var dragging = false
        private fun dpf(v: Float): Float = v * density

        private val pad = dpf(8f)
        private val gap = dpf(4f)
        private val btnH = dpf(46f)
        private val btnTop = dpf(48f)
        private val a11y = CanvasActionsHelper(this) { a11yActions() }

        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF01A1014.toInt() }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = dpf(1f); color = 0x44FF6B6B
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF5C5C.toInt() }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEDEDF2.toInt(); textSize = dpf(13f)
        }
        private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB9B9C4.toInt(); textSize = dpf(11f)
        }
        private val stopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF5C5C.toInt() }
        private val activeBtn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5BD1A6.toInt() }
        private val holdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF26262E.toInt() }
        private val btnText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF101014.toInt(); textSize = dpf(11f); textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }
        private val holdText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEDEDF2.toInt(); textSize = dpf(11f); textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }

        init {
            accessibilityDelegate = a11y
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        fun render(s: BarState) {
            state = s
            invalidate()
            a11y.notifyChanged()
        }

        private fun a11yActions(): List<CanvasAction> = buttonRects().map { (rect, key) ->
            val label = when (key) {
                "undo" -> "Desfazer último passo"
                "pins" -> if (state.pinsVisible) "Ocultar pinos" else "Mostrar pinos"
                "edit" -> if (state.editPins) "Soltar pinos" else "Ajustar pinos"
                "pause" -> if (state.paused) "Continuar gravação" else "Pausar gravação"
                "stop" -> "Parar gravação"
                else -> key
            }
            CanvasAction(
                label,
                RectF(rect.left, rect.top, rect.right, rect.bottom).let {
                    android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
                }
            ) { performBarAction(key) }
        }

        private fun performBarAction(key: String) {
            when (key) {
                "undo" -> undoLast()
                "pins" -> togglePinsVisible()
                "edit" -> setEditPins(!editPins)
                "pause" -> togglePause()
                "stop" -> {
                    TapLog.i("Record", "parar pela barra")
                    finish()
                }
            }
        }

        private fun buttons(): List<Pair<String, String>> {
            val list = ArrayList<Pair<String, String>>(5)
            list.add("undo" to "Desfazer")
            list.add("pins" to if (state.pinsVisible) "Pinos ✓" else "Pinos")
            if (state.paused) {
                list.add("edit" to if (state.editPins) "Soltar" else "Ajustar")
                list.add("pause" to "Continuar")
            } else {
                list.add("pause" to "Pausar")
            }
            list.add("stop" to "Parar")
            return list
        }

        private fun buttonRects(): List<Pair<RectF, String>> {
            val list = buttons()
            val w = width.toFloat()
            if (w <= 0f) return emptyList()
            val bw = (w - pad * 2 - gap * (list.size - 1)) / list.size
            val out = ArrayList<Pair<RectF, String>>(list.size)
            var x = pad
            list.forEach { (key, _) ->
                out.add(RectF(x, btnTop, x + bw, btnTop + btnH) to key)
                x += bw + gap
            }
            return out
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val r = dpf(18f)
            canvas.drawRoundRect(RectF(0f, 0f, w, h), r, r, bg)
            canvas.drawRoundRect(RectF(0.5f, 0.5f, w - 0.5f, h - 0.5f), r, r, border)

            val row1Y = dpf(24f)
            if (state.active) canvas.drawCircle(dpf(18f), row1Y, dpf(5f), dot)
            canvas.drawText(
                if (state.active) "${state.count}" else state.badge,
                dpf(30f), row1Y + dpf(4.5f),
                text.apply { textSize = if (state.active) dpf(13f) else dpf(14f) }
            )
            canvas.save()
            canvas.clipRect(dpf(52f), 0f, w - pad, dpf(40f))
            canvas.drawText(state.label, dpf(52f), row1Y + dpf(4f), sub)
            canvas.restore()

            val rects = buttonRects()
            val labels = buttons()
            rects.forEachIndexed { i, (rect, key) ->
                val paint = when (key) {
                    "stop" -> stopPaint
                    "edit" -> if (state.editPins) activeBtn else holdPaint
                    "pins" -> if (state.pinsVisible) activeBtn else holdPaint
                    else -> holdPaint
                }
                canvas.drawRoundRect(rect, dpf(15f), dpf(15f), paint)
                val textPaint = if (key == "stop" || ((key == "edit" && state.editPins) ||
                        (key == "pins" && state.pinsVisible))) btnText else holdText
                val label = labels[i].second
                val ty = rect.centerY() + dpf(4f)
                canvas.drawText(label, rect.centerX(), ty, textPaint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.rawX
                    lastY = event.rawY
                    dragging = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - lastX
                    val dy = event.rawY - lastY
                    if (!dragging && (kotlin.math.abs(dx) > 10f * density || kotlin.math.abs(dy) > 10f * density)) {
                        dragging = true
                    }
                    if (dragging) {
                        moveBar(dx, dy)
                        lastX = event.rawX
                        lastY = event.rawY
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        dragging = false
                        return true
                    }
                    val hit = buttonRects().firstOrNull { it.first.contains(event.x, event.y) }?.second
                    if (hit != null) performBarAction(hit)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    return true
                }
            }
            return true
        }
    }

    companion object {
        /** Intervalo entre o fim do toque do usuário e a injeção do gesto. */
        private const val RELAY_GAP_MS = 16L
        /** Espera antes de reinjetar um gesto que voltou para a camada. */
        private const val RELAY_RETRY_MS = 200L
        /** Reenvios extras depois do primeiro (total de injeções = este valor + 1). */
        private const val RELAY_MAX_ATTEMPTS = 3
        /** Janela (a partir da injeção) em que um toque no mesmo ponto é eco. */
        private const val ECHO_WINDOW_MS = 150L
        /** Tolerância (dp) para reconhecer o eco do próprio gesto. */
        private const val ECHO_SLOP_DP = 3f
        /** Se o sistema não chamar o callback do gesto, a fila é liberada. */
        private const val RELAY_TIMEOUT_MS = 1500L
    }
}

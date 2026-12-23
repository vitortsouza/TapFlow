package br.com.tapflow.playback

import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.SystemClock
import br.com.tapflow.access.AppWatcher
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.core.Step
import br.com.tapflow.core.StepType
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.Settings
import br.com.tapflow.data.TapLog
import br.com.tapflow.overlay.Overlays
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.random.Random

data class PlayState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val index: Int = 0,
    val total: Int = 0,
    val cycles: Int = 0,
    val scriptId: String = "",
    val scriptName: String = "",
    val pointsVisible: Boolean = true
) {
    val progress: Float get() = if (total <= 0) 0f else index.toFloat() / total
}

/**
 * Executa um script: espera o atraso, dispara o gesto e só então segue para o próximo
 * (encadeado pelo callback do gesto, nunca por sleep fixo).
 *
 * Cada execução tem um identificador (runId). Só a execução atual pode alterar o
 * estado compartilhado: iniciar um script enquanto outro roda cancela o antigo sem que
 * o `finally` dele apague o estado do novo.
 */
object Player {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var service: TapService? = null
    private var appCtx: Context? = null

    private val _state = MutableStateFlow(PlayState())
    val state: StateFlow<PlayState> = _state

    private var current: Script? = null

    /** Identificador da execução atual. Execuções antigas não mexem mais no estado. */
    private var runId = 0

    /** Pré-visualização dos pinos (sem disparar gestos). */
    private var previewJob: Job? = null
    private var previewId = 0

    fun attach(svc: TapService) {
        service = svc
        appCtx = svc.applicationContext
    }

    fun detach() {
        stop()
        service = null
    }

    fun isRunning(): Boolean = _state.value.running

    /** Script em execução ou o último usado — o painel usa para ajustar repetições. */
    fun activeScript(): Script? {
        current?.let { return it }
        val ctx = appCtx ?: return null
        val repo = ScriptRepo(ctx)
        return repo.lastPlayedId()?.let { repo.get(it) } ?: repo.list().firstOrNull()
    }

    /** Chamado pelo painel: alterna play/pause, usando o último script executado. */
    fun toggleFromPanel(ctx: Context) {
        appCtx = ctx.applicationContext
        val st = _state.value
        when {
            st.running && st.paused -> resume()
            st.running -> pause()
            else -> {
                val repo = ScriptRepo(ctx)
                val script = current
                    ?: repo.lastPlayedId()?.let { repo.get(it) }
                    ?: repo.list().firstOrNull()
                if (script == null) {
                    Overlays.toast(ctx, "Nenhum script. Toque em + para gravar.")
                    return
                }
                start(ctx, script)
            }
        }
    }

    fun start(ctx: Context, script: Script) {
        appCtx = ctx.applicationContext
        val svc = service
        if (svc == null) {
            Overlays.toast(ctx, "Ative o serviço de acessibilidade do TapFlow")
            return
        }
        if (script.steps.isEmpty()) {
            Overlays.toast(ctx, "Script sem passos")
            return
        }
        Overlays.endPinEdit()
        previewId++
        previewJob?.cancel()
        previewJob = null
        val previous = job
        job = null
        if (previous != null && previous.isActive) {
            scope.launch { previous.cancelAndJoin() }
        }
        val myRun = ++runId
        current = script
        ScriptRepo(ctx).rememberLastPlayed(script.id)

        val settings = Settings(ctx)
        val startPoints = settings.showPoints
        _state.value = PlayState(
            running = true, paused = false, index = 0, total = script.steps.size,
            cycles = 0, scriptId = script.id, scriptName = script.name, pointsVisible = startPoints
        )

        TapLog.i("Player", "play \"${script.name}\" passos=${script.steps.size} repeat=${script.repeat}")
        if (settings.showNotification) Overlays.showNotification(ctx, script.name)
        Overlays.showPoints(script)

        val target = script.targetPackage

        job = scope.launch {
            var cycle = 0
            var failures = 0
            try {
                if (target.isNotBlank()) openTargetAndWait(ctx, target)
                while (true) {
                    if (!isCurrent(myRun) || !_state.value.running) break
                    cycle++
                    _state.value = _state.value.copy(cycles = cycle)
                    val completed = runSteps(
                        svc = svc,
                        script = script,
                        steps = script.steps,
                        settings = settings,
                        depth = 0,
                        chain = setOf(script.id),
                        onIndex = { i ->
                            if (isCurrent(myRun)) {
                                _state.value = _state.value.copy(index = i)
                                Overlays.highlightPin(i)
                            }
                        },
                        onFailure = { failures++ }
                    )
                    if (!completed) break
                    if (!isCurrent(myRun) || !_state.value.running) break
                    if (script.repeat > 0 && cycle >= script.repeat) break
                    _state.value = _state.value.copy(index = 0)
                    delay(script.delayMs.coerceAtLeast(0L).scaled(settings.speedPct))
                }
            } finally {
                if (runId == myRun) {
                    val finishedScript = script.name
                    val doneCycles = _state.value.cycles
                    _state.value = PlayState()
                    Overlays.hidePoints()
                    Overlays.hideNotification(ctx)
                    Overlays.refreshPanel()
                    TapLog.i("Player", "fim \"$finishedScript\" ciclos=$doneCycles falhas=$failures")
                    Overlays.toast(appCtx ?: ctx, "Fim: $finishedScript")
                    if (failures > 0) {
                        Overlays.toast(appCtx ?: ctx, "$failures passo(s) não executado(s)")
                    }
                    if (job === coroutineContext[Job]) job = null
                }
            }
        }
    }

    fun pause() {
        if (!_state.value.running) return
        _state.value = _state.value.copy(paused = true)
        Overlays.refreshPanel()
    }

    fun resume() {
        if (!_state.value.running) return
        Overlays.endPinEdit()
        _state.value = _state.value.copy(paused = false)
        Overlays.refreshPanel()
    }

    fun togglePoints() {
        val visible = !_state.value.pointsVisible
        _state.value = _state.value.copy(pointsVisible = visible)
        appCtx?.let { Settings(it).showPoints = visible }
        Overlays.setPointsVisible(visible)
    }

    /**
     * Mostra os pinos do script e percorre os passos em sequência, sem tocar na tela.
     * Serve para conferir o caminho antes de executar.
     */
    fun preview(ctx: Context, script: Script) {
        appCtx = ctx.applicationContext
        if (service == null) {
            Overlays.toast(ctx, "Ative o serviço de acessibilidade do TapFlow")
            return
        }
        if (_state.value.running) {
            Overlays.toast(ctx, "Pare a execução atual antes de pré-visualizar")
            return
        }
        if (script.steps.isEmpty()) return
        previewJob?.cancel()
        val id = ++previewId
        Overlays.showPoints(script)
        val seq = script.steps.indices.filter { i ->
            val t = script.steps[i].type
            t != StepType.WAIT && t != StepType.LOOP_END
        }
        previewJob = scope.launch {
            try {
                if (seq.isEmpty()) {
                    delay(1200)
                } else {
                    for (i in seq) {
                        if (previewId != id) return@launch
                        Overlays.highlightPin(i)
                        val ms = script.steps[i].totalMs().coerceIn(350L, 1100L)
                        delay(ms)
                    }
                    delay(300)
                }
            } finally {
                if (previewId == id && !_state.value.running) Overlays.hidePoints()
            }
        }
    }

    fun stop() {
        Overlays.endPinEdit()
        runId++
        previewId++
        previewJob?.cancel()
        previewJob = null
        val j = job
        job = null
        if (j != null && j.isActive) {
            scope.launch { j.cancelAndJoin() }
        }
        _state.value = PlayState()
        Overlays.hidePoints()
        appCtx?.let {
            Overlays.hideNotification(it)
            Overlays.refreshPanel()
        }
    }

    private fun isCurrent(id: Int): Boolean = runId == id

    private suspend fun waitWhilePaused() {
        while (_state.value.running && _state.value.paused) delay(60)
    }

    private fun jitterDelay(base: Long, pct: Int, settings: Settings): Long {
        val totalPct = (pct + settings.jitterTimePct).coerceIn(0, 40)
        val jittered = if (totalPct <= 0) base else {
            val delta = (base * totalPct / 100.0).toLong()
            base + if (delta > 0) Random.nextLong(-delta, delta + 1) else 0
        }
        return jittered.coerceAtLeast(0L).scaled(settings.speedPct)
    }

    private fun Long.scaled(speedPct: Int): Long =
        if (speedPct == 100 || this <= 0) this else (this * 100.0 / speedPct).toLong()

    /**
     * Executa uma lista de passos em ordem, aplicando atraso, jitter, pausa e loops.
     * É o mesmo caminho para o script principal e para subscripts: assim um subscript
     * respeita os atrasos e WAIT de cada passo filho.
     * Devolve false quando a execução foi interrompida (stop ou troca de execução).
     */
    private suspend fun runSteps(
        svc: TapService,
        script: Script,
        steps: List<Step>,
        settings: Settings,
        depth: Int,
        chain: Set<String>,
        onIndex: ((Int) -> Unit)?,
        onFailure: () -> Unit
    ): Boolean {
        var i = 0
        while (i < steps.size) {
            if (!_state.value.running) return false
            val step = steps[i]
            if (step.type == StepType.LOOP_END) {
                i++
                continue
            }
            if (step.type == StepType.LOOP_START) {
                val end = findLoopEnd(steps, i)
                if (end < 0) {
                    TapLog.d("Player", "loop sem fim no passo $i")
                    onFailure()
                    i++
                    continue
                }
                val times = step.repeat.coerceIn(1, MAX_LOOP_REPEAT)
                val body = steps.subList(i + 1, end)
                for (rep in 0 until times) {
                    if (!_state.value.running) return false
                    if (body.isNotEmpty() && !runSteps(svc, script, body, settings, depth, chain, null, onFailure)) {
                        return false
                    }
                }
                i = end + 1
                continue
            }
            onIndex?.invoke(i)
            waitWhilePaused()
            if (!_state.value.running) return false
            delay(jitterDelay(step.delayMs, script.jitterTimePct, settings))
            waitWhilePaused()
            if (!_state.value.running) return false

            // espera inteligente: aguarda texto/ID aparecer antes do gesto
            if (step.type == StepType.TAP || step.type == StepType.LONG_PRESS ||
                step.type == StepType.SWIPE
            ) {
                if (!waitForUi(svc, step)) {
                    if (!_state.value.running) return false
                    TapLog.d("Player", "espera inteligente expirou: ${step.waitKind} '${step.waitText}'")
                    Overlays.toast(appCtx ?: svc, "Espera “${step.waitText}” expirou (${step.waitTimeoutMs} ms)")
                }
            }

            when (step.type) {
                StepType.WAIT -> Unit
                StepType.RUN_SCRIPT -> {
                    if (depth >= MAX_DEPTH) {
                        TapLog.d("Player", "aninhamento maximo atingido")
                        onFailure()
                    } else {
                        val ctx = appCtx
                        if (ctx == null) {
                            onFailure()
                        } else {
                            val sub = ScriptRepo(ctx).get(step.scriptId)
                            if (sub == null || sub.steps.isEmpty()) {
                                Overlays.toast(ctx, "Script aninhado nao encontrado")
                                onFailure()
                            } else if (sub.id in chain) {
                                TapLog.d("Player", "ciclo de scripts detectado: ${sub.id}")
                                Overlays.toast(ctx, "Ciclo de scripts: ${sub.name}")
                                onFailure()
                            } else {
                                val times = step.repeat.coerceIn(1, MAX_LOOP_REPEAT)
                                for (rep in 0 until times) {
                                    if (!_state.value.running) return false
                                    val ok = runSteps(
                                        svc, sub, sub.steps, settings, depth + 1,
                                        chain + sub.id, null, onFailure
                                    )
                                    if (!ok) return false
                                }
                            }
                        }
                    }
                }
                else -> {
                    if (!performGesture(svc, step, script, settings)) onFailure()
                }
            }
            i++
        }
        return true
    }

    /**
     * Espera o texto/ID configurado no passo aparecer na tela ativa, até waitTimeoutMs.
     * Pausa congela a contagem; pare encerra na hora. Sem espera configurada devolve true.
     */
    private suspend fun waitForUi(svc: TapService, step: Step): Boolean {
        val value = step.waitText.trim()
        val timeout = step.waitTimeoutMs
        if (value.isEmpty() || timeout <= 0L) return true
        val limit = timeout.coerceIn(100L, 60000L)
        var elapsed = 0L
        while (_state.value.running) {
            if (_state.value.paused) {
                delay(100)
                continue
            }
            if (uiContains(svc, step.waitKind, value)) return true
            if (elapsed >= limit) return false
            delay(POLL_MS)
            elapsed += POLL_MS
        }
        return false
    }

    private fun uiContains(svc: TapService, kind: String, value: String): Boolean = runCatching {
        val root = svc.rootInActiveWindow ?: return@runCatching false
        val found = if (kind == "viewId") {
            root.findAccessibilityNodeInfosByViewId(value)
        } else {
            root.findAccessibilityNodeInfosByText(value)
        }
        val hit = !found.isNullOrEmpty()
        found?.forEach { runCatching { it.recycle() } }
        hit
    }.getOrDefault(false)

    private fun findLoopEnd(steps: List<Step>, start: Int): Int {
        var depth = 0
        for (j in start + 1 until steps.size) {
            when (steps[j].type) {
                StepType.LOOP_START -> depth++
                StepType.LOOP_END -> {
                    if (depth == 0) return j
                    depth--
                }
                else -> Unit
            }
        }
        return -1
    }

    private suspend fun performGesture(
        svc: TapService,
        step: Step,
        script: Script,
        settings: Settings
    ): Boolean {
        when (step.type) {
            StepType.SWIPE -> {
                val pts = swipePoints(step, svc, script, settings)
                val dur = step.durationMs.coerceIn(30L, 5000L)
                if (step.fingers >= 2) {
                    val second = if (step.path2.size >= 4) step.path2
                    else listOf((step.x + 0.2f).coerceAtMost(1f), step.y, (step.x2 + 0.2f).coerceAtMost(1f), step.y2)
                    val pair = br.com.tapflow.core.MultiFinger.toPaths(
                        br.com.tapflow.core.MultiFinger.FingerPath(step.path.ifEmpty { listOf(step.x, step.y, step.x2, step.y2) }.toPairs()),
                        br.com.tapflow.core.MultiFinger.FingerPath(second.toPairs()),
                        svc.screenW, svc.screenH
                    )
                    if (pair != null) {
                        val ok = awaitTwoFingers(svc, pair.first, pair.second, dur)
                        if (!ok) TapLog.d("Player", "gesto 2 dedos falhou/cancelado")
                        return ok
                    }
                }
                val ok = awaitGesture(svc, pointsPath(pts), dur)
                if (!ok) TapLog.d("Player", "swipe falhou/cancelado")
                return ok
            }
            else -> {
                val px = step.x * svc.screenW + posJitter(script, settings, svc)
                val py = step.y * svc.screenH + posJitter(script, settings, svc)
                val hold = if (step.type == StepType.LONG_PRESS) step.holdMs.coerceAtLeast(200L)
                else step.holdMs.coerceIn(1L, 200L)
                val ok = awaitGesture(svc, pointsPath(listOf(px to py)), hold)
                if (!ok) TapLog.d("Player", "toque falhou/cancelado em (${px.toInt()},${py.toInt()})")
                return ok
            }
        }
    }

    private fun posJitter(script: Script, settings: Settings, svc: TapService): Float {
        val px = (script.jitterPosPx + settings.jitterPosPx).coerceIn(0, 40)
        if (px <= 0) return 0f
        return Random.nextInt(-px, px + 1).toFloat()
    }

    private fun swipePoints(step: Step, svc: TapService, script: Script, settings: Settings): List<Pair<Float, Float>> {
        val w = svc.screenW.toFloat()
        val h = svc.screenH.toFloat()
        val jx = posJitter(script, settings, svc)
        val jy = posJitter(script, settings, svc)
        if (step.path.size >= 4) {
            val out = ArrayList<Pair<Float, Float>>(step.path.size / 2)
            var i = 0
            while (i + 1 < step.path.size) {
                out.add(step.path[i] * w + jx to step.path[i + 1] * h + jy)
                i += 2
            }
            return out
        }
        return listOf(step.x * w + jx to step.y * h + jy, step.x2 * w + jx to step.y2 * h + jy)
    }

    private fun List<Float>.toPairs(): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>(size / 2)
        var i = 0
        while (i + 1 < size) {
            out.add(this[i] to this[i + 1])
            i += 2
        }
        return out
    }

    private fun pointsPath(pts: List<Pair<Float, Float>>): Path = Path().apply {
        if (pts.isEmpty()) return@apply
        moveTo(pts[0].first, pts[0].second)
        for (i in 1 until pts.size) lineTo(pts[i].first, pts[i].second)
    }

    /**
     * Espera o gesto terminar, com timeout: se o sistema não chamar o callback, a
     * execução segue em vez de congelar para sempre.
     */
    private suspend fun awaitTwoFingers(svc: TapService, a: Path, b: Path, durationMs: Long): Boolean =
        withTimeoutOrNull(durationMs + GESTURE_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                svc.dispatchTwoFingers(a, b, durationMs) { ok ->
                    if (cont.isActive) cont.resume(ok)
                }
            }
        } ?: false

    private suspend fun awaitGesture(svc: TapService, path: Path, durationMs: Long): Boolean =
        withTimeoutOrNull(durationMs + GESTURE_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                service?.dispatchPath(path, durationMs) { ok ->
                    if (cont.isActive) cont.resume(ok)
                } ?: cont.resume(false)
            }
        } ?: false

    /**
     * Abre o app vinculado ao script e só começa os passos quando ele está na frente.
     * Se já está (ex.: script disparado por "rodar ao abrir"), apenas espera a tela
     * assentar. Sem app vinculado nada disso roda.
     */
    private suspend fun openTargetAndWait(ctx: Context, pkg: String) {
        if (AppWatcher.currentPackage == pkg) {
            TapLog.d("Player", "app alvo já na frente: $pkg")
            delay(TARGET_SETTLE_MS)
            return
        }
        val launched = runCatching {
            val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return@runCatching false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!launched) {
            TapLog.d("Player", "app alvo não encontrado: $pkg")
            Overlays.toast(appCtx ?: ctx, "O app vinculado não está instalado")
            return
        }
        TapLog.i("Player", "abrindo app alvo $pkg")
        val deadline = SystemClock.uptimeMillis() + TARGET_OPEN_TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            if (!_state.value.running) return
            if (AppWatcher.currentPackage == pkg) {
                delay(TARGET_SETTLE_MS)
                TapLog.i("Player", "app alvo na frente · iniciando passos")
                return
            }
            delay(100)
        }
        TapLog.d("Player", "app alvo não confirmou abertura em ${TARGET_OPEN_TIMEOUT_MS}ms")
        delay(TARGET_SETTLE_MS)
    }

    /** Mede o tempo real de um ciclo (usado pela UI de testes). */
    fun startMeasure(): Long = SystemClock.uptimeMillis()

    /** Tempo máximo esperando o app vinculado aparecer na frente. */
    private const val TARGET_OPEN_TIMEOUT_MS = 10_000L

    /** Folga depois de o app alvo aparecer, para a tela terminar de carregar. */
    private const val TARGET_SETTLE_MS = 700L

    /** Folga extra antes de considerar um gesto perdido. */
    private const val GESTURE_TIMEOUT_MS = 2000L

    /** Intervalo entre verificações da espera inteligente. */
    private const val POLL_MS = 120L

    /** Profundidade máxima de subscripts aninhados. */
    private const val MAX_DEPTH = 5

    /** Teto de repetições de loop/subscript (evita loop acidental gigante). */
    private const val MAX_LOOP_REPEAT = 100_000
}

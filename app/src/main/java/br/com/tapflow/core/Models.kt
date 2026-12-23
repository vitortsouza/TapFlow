package br.com.tapflow.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class StepType { TAP, LONG_PRESS, SWIPE, WAIT, RUN_SCRIPT, LOOP_START, LOOP_END }

/** Um passo de um script. Coordenadas normalizadas (0..1) em relação à tela. */
data class Step(
    var type: StepType = StepType.TAP,
    var x: Float = 0.5f,
    var y: Float = 0.5f,
    var x2: Float = 0.5f,
    var y2: Float = 0.5f,
    var holdMs: Long = 40L,
    var durationMs: Long = 240L,
    var delayMs: Long = 300L,
    /** Caminho do swipe em pares [x0,y0,x1,y1,...] normalizados. Vazio = linha reta (x,y)->(x2,y2). */
    var path: MutableList<Float> = mutableListOf(),
    /** Quantidade de dedos do gesto (1 ou 2). */
    var fingers: Int = 1,
    /** Segundo dedo (P2), mesmo formato de [path]. */
    var path2: MutableList<Float> = mutableListOf(),
    /** Id do script a executar quando type == RUN_SCRIPT. */
    var scriptId: String = "",
    /** Quantas vezes repetir o script aninhado (1 = uma vez). */
    var repeat: Int = 1,
    /** Espera inteligente: tipo do alvo ("text" ou "viewId"). Vazio em waitText = desligada. */
    var waitKind: String = "text",
    /** Texto ou ID que precisa aparecer antes do gesto. */
    var waitText: String = "",
    /** Tempo máximo da espera inteligente em ms (0 = desligada). */
    var waitTimeoutMs: Long = 0L
) {
    val isSwipe: Boolean get() = type == StepType.SWIPE

    fun summary(): String = when (type) {
        StepType.TAP -> "Toque"
        StepType.LONG_PRESS -> "Toque longo"
        StepType.SWIPE -> "Deslizar"
        StepType.WAIT -> "Espera"
        StepType.RUN_SCRIPT -> "Executar script"
        StepType.LOOP_START -> "Início do loop"
        StepType.LOOP_END -> "Fim do loop"
    }

    fun totalMs(): Long = delayMs + when (type) {
        StepType.SWIPE -> durationMs
        StepType.WAIT, StepType.LOOP_START, StepType.LOOP_END -> 0L
        else -> holdMs
    }

    fun copyDeep(): Step = copy(path = path.toMutableList(), path2 = path2.toMutableList())

    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.name)
        put("x", x.toDouble())
        put("y", y.toDouble())
        put("x2", x2.toDouble())
        put("y2", y2.toDouble())
        put("holdMs", holdMs)
        put("durationMs", durationMs)
        put("delayMs", delayMs)
        if (type == StepType.SWIPE && path.isNotEmpty()) {
            put("path", JSONArray(path.map { it.toDouble() }))
        }
        if (fingers > 1) {
            put("fingers", fingers)
            if (path2.isNotEmpty()) put("path2", JSONArray(path2.map { it.toDouble() }))
        }
        put("scriptId", scriptId)
        put("repeat", repeat)
        if (waitText.isNotEmpty() && waitTimeoutMs > 0L) {
            put("waitKind", waitKind)
            put("waitText", waitText)
            put("waitTimeoutMs", waitTimeoutMs)
        }
    }

    companion object {
        fun fromJson(o: JSONObject): Step {
            val step = Step()
            step.type = runCatching { StepType.valueOf(o.optString("type", "TAP")) }.getOrDefault(StepType.TAP)
            step.x = o.optDouble("x", 0.5).toFloat()
            step.y = o.optDouble("y", 0.5).toFloat()
            step.x2 = o.optDouble("x2", step.x.toDouble()).toFloat()
            step.y2 = o.optDouble("y2", step.y.toDouble()).toFloat()
            step.holdMs = o.optLong("holdMs", 40L)
            step.durationMs = o.optLong("durationMs", 240L)
            step.delayMs = o.optLong("delayMs", 300L)
            o.optJSONArray("path")?.let { arr ->
                for (i in 0 until arr.length()) step.path.add(arr.optDouble(i, 0.0).toFloat())
            }
            step.fingers = o.optInt("fingers", 1).coerceIn(1, 2)
            o.optJSONArray("path2")?.let { arr ->
                for (i in 0 until arr.length()) step.path2.add(arr.optDouble(i, 0.0).toFloat())
            }
            step.scriptId = o.optString("scriptId", "")
            step.repeat = o.optInt("repeat", 1).coerceAtLeast(1)
            step.waitKind = if (o.optString("waitKind", "text") == "viewId") "viewId" else "text"
            step.waitText = o.optString("waitText", "")
            step.waitTimeoutMs = o.optLong("waitTimeoutMs", 0L).coerceIn(0L, 60000L)
            return step
        }
    }
}

/** Gatilho por texto/ID de botão (P2). type = "none" | "text" | "viewId" | "notification". */
data class Trigger(
    var type: String = "none",
    var value: String = "",
    var packageName: String = "",
    var once: Boolean = false,
    var lastFiredAt: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type); put("value", value); put("packageName", packageName)
        put("once", once); put("lastFiredAt", lastFiredAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = Trigger(
            type = o.optString("type", "none"),
            value = o.optString("value", ""),
            packageName = o.optString("packageName", ""),
            once = o.optBoolean("once", false),
            lastFiredAt = o.optLong("lastFiredAt", 0L)
        )
    }
}

/** Agendamento diário (P2). */
data class Schedule(var hour: Int = 8, var minute: Int = 0, var enabled: Boolean = false) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("hour", hour); put("minute", minute); put("enabled", enabled)
    }

    companion object {
        fun fromJson(o: JSONObject) = Schedule(
            o.optInt("hour", 8), o.optInt("minute", 0), o.optBoolean("enabled", false)
        )
    }
}

data class Script(
    var id: String = UUID.randomUUID().toString(),
    var name: String = "Novo script",
    var targetPackage: String = "",
    var delayMs: Long = 1000L,
    /** Quantas vezes o ciclo roda. 1 = uma vez (padrão), 0 = sem limite. */
    var repeat: Int = 1,
    var jitterTimePct: Int = 0,
    var jitterPosPx: Int = 0,
    /** Roda sozinho quando o app alvo (targetPackage) vem para a frente. */
    var autoRun: Boolean = false,
    var recW: Int = 1080,
    var recH: Int = 2340,
    var steps: MutableList<Step> = mutableListOf(),
    var trigger: Trigger? = null,
    var schedule: Schedule? = null,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
    /** Ordem manual na tela inicial (menor = mais acima). 0 = não definida (usa recência). */
    var order: Long = 0L
) {
    fun estimatedMs(): Long {
        if (steps.isEmpty()) return 0L
        val one = steps.sumOf { it.totalMs() }
        return one + delayMs
    }

    /** Cópia profunda via JSON (mesmo caminho usado pelo repositório). */
    fun copyDeep(): Script = Script.fromJson(toJson())

    fun summaryLine(): String {
        val secs = estimatedMs() / 1000.0
        val n = steps.size
        val passo = if (n == 1) "1 passo" else "$n passos"
        val rep = when {
            repeat <= 0 -> "sem limite"
            repeat == 1 -> "1 vez"
            else -> "$repeat vezes"
        }
        return "$passo · ${"%.1f".format(secs)} s por ciclo · $rep"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("version", 3)
        put("id", id)
        put("name", name)
        put("targetPackage", targetPackage)
        put("delayMs", delayMs)
        put("repeat", repeat)
        put("jitterTimePct", jitterTimePct)
        put("jitterPosPx", jitterPosPx)
        put("autoRun", autoRun)
        put("recW", recW)
        put("recH", recH)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
        put("order", order)
        trigger?.let { put("trigger", it.toJson()) }
        schedule?.let { put("schedule", it.toJson()) }
        val arr = JSONArray()
        steps.forEach { arr.put(it.toJson()) }
        put("steps", arr)
    }

    companion object {
        fun fromJson(o: JSONObject): Script {
            val s = Script()
            s.id = o.optString("id", UUID.randomUUID().toString())
            s.name = o.optString("name", "Script")
            s.targetPackage = o.optString("targetPackage", "")
            s.delayMs = o.optLong("delayMs", 1000L)
            s.repeat = o.optInt("repeat", 1)
            // scripts antigos (version 1) tinham 0 como padrão = laço infinito; passa a 1 vez
            if (o.optInt("version", 1) < 2 && s.repeat == 0) s.repeat = 1
            s.jitterTimePct = o.optInt("jitterTimePct", 0)
            s.jitterPosPx = o.optInt("jitterPosPx", 0)
            s.autoRun = o.optBoolean("autoRun", false)
            s.recW = o.optInt("recW", 1080)
            s.recH = o.optInt("recH", 2340)
            s.createdAt = o.optLong("createdAt", System.currentTimeMillis())
            s.updatedAt = o.optLong("updatedAt", s.createdAt)
            s.order = o.optLong("order", 0L)
            o.optJSONObject("trigger")?.let { s.trigger = Trigger.fromJson(it) }
            o.optJSONObject("schedule")?.let { s.schedule = Schedule.fromJson(it) }
            val arr = o.optJSONArray("steps") ?: JSONArray()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { s.steps.add(Step.fromJson(it)) }
            }
            return s
        }
    }
}

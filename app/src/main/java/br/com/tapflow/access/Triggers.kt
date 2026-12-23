package br.com.tapflow.access

import android.view.accessibility.AccessibilityEvent
import br.com.tapflow.core.Script
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.playback.Player

/**
 * P2: dispara um script quando um texto de botão, um ID de view ou uma notificação
 * com a palavra-chave aparece na tela. Barato: só varre a árvore quando existe gatilho
 * configurado e no máximo a cada 400 ms.
 */
object Triggers {

    private var service: TapService? = null
    private var repo: ScriptRepo? = null
    private var lastScan = 0L
    private val lastFire = HashMap<String, Long>()

    fun attach(svc: TapService) {
        service = svc
        repo = ScriptRepo(svc)
    }

    fun detach() {
        service = null
        repo = null
        lastFire.clear()
    }

    fun onEvent(event: AccessibilityEvent?) {
        val svc = service ?: return
        if (Player.isRunning()) return
        // rate-limit primeiro: eventos de conteudo chegam dezenas por segundo
        val now = System.currentTimeMillis()
        if (now - lastScan < 400) return
        val scripts = repo?.list()?.filter { it.trigger?.type.orEmpty() !in listOf("", "none") } ?: return
        if (scripts.isEmpty()) return
        lastScan = now

        val pkg = event?.packageName?.toString().orEmpty()
        val eventType = event?.eventType ?: 0
        val eventText = event?.text?.joinToString(" ").orEmpty()

        for (script in scripts) {
            val trigger = script.trigger ?: continue
            if (trigger.value.isBlank()) continue
            if (trigger.packageName.isNotBlank() && pkg != trigger.packageName) continue
            if (trigger.once && trigger.lastFiredAt > 0L) continue
            val last = lastFire[script.id] ?: 0L
            if (now - last < 2500) continue

            val matched = when (trigger.type) {
                "text" -> eventText.contains(trigger.value, ignoreCase = true) ||
                    hasText(svc, trigger.value) ||
                    (eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED &&
                        eventText.contains(trigger.value, ignoreCase = true))
                // a restrição por pacote já foi aplicada acima; não misturar && e ||
                "viewId" -> hasViewId(svc, trigger.value)
                "notification" -> eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED &&
                    eventText.contains(trigger.value, ignoreCase = true)
                else -> false
            }
            if (matched) fire(script, trigger.value)
        }
    }

    private fun fire(script: Script, matched: String) {
        val svc = service ?: return
        lastFire[script.id] = System.currentTimeMillis()
        script.trigger?.lastFiredAt = System.currentTimeMillis()
        repo?.save(script)
        Player.start(svc, script)
        br.com.tapflow.overlay.Overlays.toast(svc, "Gatilho “$matched” → ${script.name}")
    }

    private fun hasText(svc: TapService, value: String): Boolean = runCatching {
        val root = svc.rootInActiveWindow ?: return@runCatching false
        val found = root.findAccessibilityNodeInfosByText(value)
        !found.isNullOrEmpty()
    }.getOrDefault(false)

    private fun hasViewId(svc: TapService, value: String): Boolean = runCatching {
        val root = svc.rootInActiveWindow ?: return@runCatching false
        val id = if (value.contains(":")) value else "$value"
        val found = root.findAccessibilityNodeInfosByViewId(id)
        !found.isNullOrEmpty()
    }.getOrDefault(false)
}

package br.com.tapflow.access

import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.TapLog
import br.com.tapflow.playback.Player

/**
 * Perfil por app: um script marcado com "rodar ao abrir" (autoRun) começa sozinho
 * quando o pacote alvo dele passa a ser a janela ativa.
 *
 * Só reage a TYPE_WINDOW_STATE_CHANGED, ignora o próprio TapFlow, não dispara com
 * execução em andamento e tem cooldown para não repetir em cada mudança de tela.
 */
object AppWatcher {

    private var service: TapService? = null
    private var lastPkg = ""
    private var lastRun = 0L
    private const val COOLDOWN_MS = 15_000L

    /**
     * Pacote da última janela que veio para a frente. O Player usa para saber quando o
     * app vinculado ao script realmente abriu antes de disparar o primeiro passo.
     */
    @Volatile
    var currentPackage: String = ""
        private set

    fun attach(svc: TapService) {
        service = svc
        lastPkg = ""
    }

    fun detach() {
        service = null
        lastPkg = ""
        currentPackage = ""
    }

    fun onEvent(event: AccessibilityEvent?) {
        val svc = service ?: return
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotBlank()) currentPackage = pkg
        if (pkg.isBlank() || pkg == svc.packageName || pkg == lastPkg) return
        lastPkg = pkg
        if (Player.isRunning()) return
        val now = SystemClock.uptimeMillis()
        if (now - lastRun < COOLDOWN_MS) return
        val script = ScriptRepo(svc).list()
            .firstOrNull { it.autoRun && it.targetPackage == pkg && it.steps.isNotEmpty() }
            ?: return
        lastRun = now
        TapLog.i("AppWatcher", "auto: \"${script.name}\" ao abrir $pkg")
        Player.start(svc, script)
    }
}

package br.com.tapflow.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.com.tapflow.access.TapService
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.overlay.Overlays
import br.com.tapflow.playback.Player

/** Ações da notificação (parar/pausar/pinos) e execução agendada. */
class ControlReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_STOP -> Player.stop()
            ACTION_PAUSE -> {
                if (Player.state.value.paused) Player.resume() else Player.pause()
            }
            ACTION_POINTS -> Player.togglePoints()
            ACTION_EDIT_PINS -> Overlays.setPinEditMode(!Overlays.isPinEditing)
            ACTION_OPEN -> Overlays.openApp()
            ACTION_RUN_SCHEDULED -> {
                val id = intent.getStringExtra("scriptId") ?: return
                val script = ScriptRepo(context).get(id) ?: return
                if (TapService.isConnected) {
                    Player.start(context, script)
                } else {
                    Overlays.toast(context, "Ative a acessibilidade para o script agendado rodar")
                }
                Scheduler.scheduleNext(context, script)
            }
        }
    }

    companion object {
        const val ACTION_STOP = "br.com.tapflow.STOP"
        const val ACTION_PAUSE = "br.com.tapflow.PAUSE"
        const val ACTION_POINTS = "br.com.tapflow.POINTS"
        const val ACTION_EDIT_PINS = "br.com.tapflow.EDIT_PINS"
        const val ACTION_OPEN = "br.com.tapflow.OPEN"
        const val ACTION_RUN_SCHEDULED = "br.com.tapflow.RUN_SCHEDULED"
    }
}

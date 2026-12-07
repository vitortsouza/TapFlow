package br.com.tapflow.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.com.tapflow.data.ScriptRepo

/** Reagenda os scripts diários depois de reiniciar o aparelho. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        ScriptRepo(context).list().forEach { script ->
            if (script.schedule?.enabled == true) Scheduler.scheduleNext(context, script)
        }
    }
}

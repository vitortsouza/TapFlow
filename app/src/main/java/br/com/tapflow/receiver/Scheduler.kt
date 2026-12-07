package br.com.tapflow.receiver

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import br.com.tapflow.core.Script
import java.util.Calendar

/** Agenda execuções diárias de um script (P2). */
object Scheduler {

    fun scheduleNext(ctx: Context, script: Script) {
        val sched = script.schedule ?: return
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pendingIntent(ctx, script.id)
        if (!sched.enabled) {
            am.cancel(pi)
            return
        }
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, sched.hour)
            set(Calendar.MINUTE, sched.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                !am.canScheduleExactAlarms()
            ) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            }
        }
    }

    fun cancel(ctx: Context, scriptId: String) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntent(ctx, scriptId))
    }

    private fun pendingIntent(ctx: Context, scriptId: String): PendingIntent {
        val intent = Intent(ctx, ControlReceiver::class.java).apply {
            action = ControlReceiver.ACTION_RUN_SCHEDULED
            putExtra("scriptId", scriptId)
        }
        return PendingIntent.getBroadcast(
            ctx, scriptId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

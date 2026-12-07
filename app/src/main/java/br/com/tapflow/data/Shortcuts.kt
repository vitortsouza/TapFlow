package br.com.tapflow.data

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import br.com.tapflow.core.Script
import br.com.tapflow.ui.RunActivity

/** Atalhos na tela inicial: um por script (até 4) + "Gravar novo". */
object Shortcuts {

    fun publish(ctx: Context, scripts: List<Script>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return
        val icon = Icon.createWithResource(ctx, android.R.drawable.ic_menu_mylocation)
        val list = ArrayList<ShortcutInfo>()
        list.add(
            ShortcutInfo.Builder(ctx, "record")
                .setShortLabel("Gravar")
                .setLongLabel("Gravar novo script")
                .setIcon(icon)
                .setIntent(
                    Intent(ctx, br.com.tapflow.ui.MainActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra("action", "record")
                )
                .setRank(0)
                .build()
        )
        scripts.take(4).forEachIndexed { i, s ->
            list.add(
                ShortcutInfo.Builder(ctx, "script_${s.id}")
                    .setShortLabel(s.name.take(12))
                    .setLongLabel("Rodar ${s.name}")
                    .setIcon(icon)
                    .setIntent(
                        Intent(ctx, RunActivity::class.java)
                            .setAction(Intent.ACTION_VIEW)
                            .putExtra("scriptId", s.id)
                    )
                    .setRank(i + 1)
                    .build()
            )
        }
        runCatching { sm.setDynamicShortcuts(list) }
    }
}

package br.com.tapflow.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo

/** Escolha do app alvo (aberto automaticamente quando o script inicia). */
object AppPicker {

    data class AppInfo(val packageName: String, val label: String)

    fun installed(ctx: Context): List<AppInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pm = ctx.packageManager
        val list: List<ResolveInfo> = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        return list.mapNotNull { ri ->
            val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
            val label = ri.loadLabel(pm)?.toString() ?: pkg
            AppInfo(pkg, label)
        }.filter { it.packageName != ctx.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun show(activity: android.app.Activity, current: String, onPick: (AppInfo?) -> Unit) {
        val apps = installed(activity)
        val labels = ArrayList<String>()
        labels.add("Nenhum")
        apps.forEach { labels.add(it.label) }
        val checked = apps.indexOfFirst { it.packageName == current }
        AlertDialog.Builder(activity, Ui.dialogTheme())
            .setTitle("App alvo")
            .setItems(labels.toTypedArray()) { _, which ->
                onPick(if (which == 0) null else apps[which - 1])
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** Rótulo legível do pacote vinculado; cai no próprio pacote se ele não existir mais. */
    fun labelFor(ctx: Context, packageName: String): String {
        if (packageName.isBlank()) return "nenhum"
        return runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault(packageName)
    }
}

package br.com.tapflow.data

import android.content.Context

/**
 * Marca quais scripts locais foram alterados e ainda não foram enviados à nuvem.
 * Fica em SharedPreferences (fora do JSON do script) para não sujar o formato.
 */
object SyncState {

    private const val PREFS = "tapflow_sync_state"
    private const val KEY = "pendingIds"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun markDirty(ctx: Context, id: String) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY, emptySet()) ?: emptySet()).toMutableSet()
        if (set.add(id)) {
            p.edit().putStringSet(KEY, set).apply()
            TapLog.d("SyncState", "script pendente de envio: $id")
        }
    }

    fun clearDirty(ctx: Context, id: String) {
        val p = prefs(ctx)
        val set = (p.getStringSet(KEY, emptySet()) ?: emptySet()).toMutableSet()
        if (set.remove(id)) p.edit().putStringSet(KEY, set).apply()
    }

    fun clearAll(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    fun pendingIds(ctx: Context): Set<String> =
        (prefs(ctx).getStringSet(KEY, emptySet()) ?: emptySet()).toSet()

    fun pendingCount(ctx: Context): Int = pendingIds(ctx).size
}

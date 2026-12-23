package br.com.tapflow.data

import android.content.Context
import android.content.SharedPreferences

/** Preferências do app (painel, pinos, jitter padrão). */
class Settings(ctx: Context) {

    private val p: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("tapflow_settings", Context.MODE_PRIVATE)

    var showPoints: Boolean
        get() = p.getBoolean("showPoints", true)
        set(v) = p.edit().putBoolean("showPoints", v).apply()

    /** Mostrar os pinos dos passos também durante a gravação. */
    var showPointsRecording: Boolean
        get() = p.getBoolean("showPointsRecording", true)
        set(v) = p.edit().putBoolean("showPointsRecording", v).apply()

    var pointOpacity: Int
        get() = p.getInt("pointOpacity", 70)
        set(v) = p.edit().putInt("pointOpacity", v.coerceIn(20, 100)).apply()

    var panelX: Int
        get() = p.getInt("panelX", 24)
        set(v) = p.edit().putInt("panelX", v).apply()

    var panelY: Int
        get() = p.getInt("panelY", 220)
        set(v) = p.edit().putInt("panelY", v).apply()

    var panelCollapsed: Boolean
        get() = p.getBoolean("panelCollapsed", false)
        set(v) = p.edit().putBoolean("panelCollapsed", v).apply()

    var panelVertical: Boolean
        get() = p.getBoolean("panelVertical", false)
        set(v) = p.edit().putBoolean("panelVertical", v).apply()

    var panelScale: Int
        get() = p.getInt("panelScale", 100)
        set(v) = p.edit().putInt("panelScale", v.coerceIn(80, 130)).apply()

    var autoCollapseMs: Long
        get() = p.getLong("autoCollapseMs", 5000L)
        set(v) = p.edit().putLong("autoCollapseMs", v).apply()

    var jitterTimePct: Int
        get() = p.getInt("jitterTimePct", 0)
        set(v) = p.edit().putInt("jitterTimePct", v.coerceIn(0, 40)).apply()

    var jitterPosPx: Int
        get() = p.getInt("jitterPosPx", 0)
        set(v) = p.edit().putInt("jitterPosPx", v.coerceIn(0, 40)).apply()

    var silentMode: Boolean
        get() = p.getBoolean("silentMode", false)
        set(v) = p.edit().putBoolean("silentMode", v).apply()

    var showNotification: Boolean
        get() = p.getBoolean("showNotification", true)
        set(v) = p.edit().putBoolean("showNotification", v).apply()

    var panelEnabled: Boolean
        get() = p.getBoolean("panelEnabled", true)
        set(v) = p.edit().putBoolean("panelEnabled", v).apply()

    var speedPct: Int
        get() = p.getInt("speedPct", 100)
        set(v) = p.edit().putInt("speedPct", v.coerceIn(25, 300)).apply()

    /**
     * Gravação sem camada de captura: o app de baixo recebe o toque nativamente e a
     * posição vem do evento de acessibilidade (só enxerga Views clicáveis).
     */
    var eventRecording: Boolean
        get() = p.getBoolean("eventRecording", false)
        set(v) = p.edit().putBoolean("eventRecording", v).apply()

    // ---- Sync (cloud) ----
    var syncServerUrl: String
        get() = p.getString("syncServerUrl", "") ?: ""
        set(v) = p.edit().putString("syncServerUrl", v).apply()

    var syncEmail: String
        get() = p.getString("syncEmail", "") ?: ""
        set(v) = p.edit().putString("syncEmail", v).apply()

    var syncToken: String?
        get() = p.getString("syncToken", null)
        set(v) = p.edit().putString("syncToken", v).apply()

    var syncEnabled: Boolean
        get() = p.getBoolean("syncEnabled", false)
        set(v) = p.edit().putBoolean("syncEnabled", v).apply()

    /** Sincroniza automaticamente ao abrir o app, no máximo uma vez por dia. */
    var autoSyncDaily: Boolean
        get() = p.getBoolean("autoSyncDaily", true)
        set(v) = p.edit().putBoolean("autoSyncDaily", v).apply()

    /** Dia (yyyy-MM-dd) da última sincronização automática concluída. */
    var lastAutoSyncDay: String
        get() = p.getString("lastAutoSyncDay", "") ?: ""
        set(v) = p.edit().putString("lastAutoSyncDay", v).apply()
}

package br.com.tapflow.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import br.com.tapflow.access.TapService
import br.com.tapflow.data.Settings
import br.com.tapflow.data.TapLog
import br.com.tapflow.overlay.Overlays

/** Ajustes: permissões, painel, pinos e tempo. */
class SettingsActivity : Activity() {

    private lateinit var settings: Settings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        build()
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG) }
        val root = Ui.column(this).apply {
            setPadding(Ui.dp(this@SettingsActivity, 18f), Ui.dp(this@SettingsActivity, 24f),
                Ui.dp(this@SettingsActivity, 18f), Ui.dp(this@SettingsActivity, 40f))
        }
        scroll.addView(root)
        setContentView(scroll)

        val header = Ui.row(this)
        val back = Ui.tv(this, "‹", 28f, Ui.FG, true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Voltar"
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(Ui.dp(this@SettingsActivity, 48f), Ui.dp(this@SettingsActivity, 48f)))
        header.addView(Ui.tv(this, "Ajustes", 24f, Ui.FG, true))
        root.addView(header)
        root.addView(Ui.spacer(this, 14f))

        // permissões
        val connected = TapService.isConnected
        val permCard = Ui.card(this,
            Ui.tv(this, "Permissões", 15f, Ui.FG, true),
            Ui.spacer(this, 8f),
            statusLine("Serviço de acessibilidade", connected),
            statusLine("Sobrepor outros apps", Overlays.hasOverlayPermission(this)),
            statusLine("Notificações", notificationsEnabled())
        )
        permCard.addView(Ui.spacer(this, 12f))
        permCard.addView(Ui.btn(this, if (connected) "Abrir acessibilidade" else "Ativar acessibilidade", primary = !connected) {
            startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        permCard.addView(Ui.spacer(this, 8f))
        permCard.addView(Ui.btn(this, "Sobrepor outros apps") {
            startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        permCard.addView(Ui.spacer(this, 8f))
        permCard.addView(Ui.btn(this, "Bateria: sem restrições") {
            runCatching { startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        })
        root.addView(permCard, Ui.matchWrap())
        root.addView(Ui.spacer(this, 12f))

        // painel
        val panelCard = Ui.card(this, Ui.tv(this, "Painel flutuante", 15f, Ui.FG, true))
        panelCard.addView(Ui.spacer(this, 8f))
        panelCard.addView(checkBox("Mostrar painel", settings.panelEnabled) { on ->
            settings.panelEnabled = on
            if (on) Overlays.showPanel() else Overlays.hidePanel()
        })
        panelCard.addView(Ui.spacer(this, 6f))
        panelCard.addView(slider("Tamanho do painel", "${settings.panelScale}%", 80, 130, settings.panelScale - 80) { v ->
            settings.panelScale = v
            Overlays.hidePanel()
            Overlays.showPanel()
        })
        panelCard.addView(Ui.spacer(this, 6f))
        panelCard.addView(checkBox("Painel vertical", settings.panelVertical) { on ->
            settings.panelVertical = on
            Overlays.hidePanel()
            Overlays.showPanel()
        })
        panelCard.addView(slider("Recolher após", "${settings.autoCollapseMs / 1000} s", 2, 20,
            ((settings.autoCollapseMs / 1000).toInt() - 2).coerceIn(0, 18)) { v ->
            settings.autoCollapseMs = v * 1000L
        })
        root.addView(panelCard, Ui.matchWrap())
        root.addView(Ui.spacer(this, 12f))

        // pinos
        val pinCard = Ui.card(this, Ui.tv(this, "Cliques visíveis", 15f, Ui.FG, true))
        pinCard.addView(Ui.spacer(this, 8f))
        pinCard.addView(checkBox("Mostrar os cliques na tela", settings.showPoints) { on ->
            settings.showPoints = on
            if (!on) Overlays.setPointsVisible(false)
        })
        pinCard.addView(Ui.spacer(this, 6f))
        pinCard.addView(slider("Opacidade dos pinos", "${settings.pointOpacity}%", 20, 100, settings.pointOpacity - 20) { v ->
            settings.pointOpacity = v
        })
        pinCard.addView(Ui.spacer(this, 6f))
        pinCard.addView(checkBox("Mostrar pinos durante a gravação", settings.showPointsRecording) { on ->
            settings.showPointsRecording = on
            Overlays.setRecordingPinsVisible(on)
        })
        root.addView(pinCard, Ui.matchWrap())
        root.addView(Ui.spacer(this, 12f))

        // execução
        val execCard = Ui.card(this, Ui.tv(this, "Execução", 15f, Ui.FG, true))
        execCard.addView(Ui.spacer(this, 8f))
        execCard.addView(slider("Variação de tempo", "${settings.jitterTimePct}%", 0, 40, settings.jitterTimePct) { v ->
            settings.jitterTimePct = v
        })
        execCard.addView(slider("Variação de posição", "${settings.jitterPosPx} px", 0, 40, settings.jitterPosPx) { v ->
            settings.jitterPosPx = v
        })
        execCard.addView(slider("Velocidade", "${settings.speedPct}%", 50, 300, (settings.speedPct - 50).coerceIn(0, 250)) { v ->
            settings.speedPct = v
        })
        execCard.addView(Ui.spacer(this, 6f))
        execCard.addView(checkBox("Modo silencioso (sem avisos)", settings.silentMode) { on ->
            settings.silentMode = on
        })
        execCard.addView(checkBox("Mostrar notificação durante execução", settings.showNotification) { on ->
            settings.showNotification = on
        })
        execCard.addView(Ui.spacer(this, 6f))
        execCard.addView(checkBox("Gravar sem overlay (por eventos)", settings.eventRecording) { on ->
            settings.eventRecording = on
        })
        execCard.addView(Ui.tv(this,
            "Sem overlay o app de baixo responde nativamente, mas só toques em botões/views clicáveis são gravados (não serve para jogos/canvas).",
            11f, Ui.MUTED))
        root.addView(execCard, Ui.matchWrap())
        root.addView(Ui.spacer(this, 12f))

        // diagnóstico / log
        val diagCard = Ui.card(this, Ui.tv(this, "Diagnóstico", 15f, Ui.FG, true))
        diagCard.addView(Ui.spacer(this, 8f))
        val svc = TapService.instance
        diagCard.addView(statusLine("Serviço", svc != null))
        if (svc != null) {
            diagCard.addView(Ui.tv(this, "Tela: ${svc.screenW} × ${svc.screenH} px", 12f, Ui.MUTED))
            diagCard.addView(Ui.tv(this,
                "Gestos: ${svc.gestureCount} · último ${if (svc.lastGestureOk) "ok" else "falhou"} em ${svc.lastGestureMs} ms",
                12f, Ui.MUTED))
            diagCard.addView(Ui.spacer(this, 8f))
            diagCard.addView(Ui.btn(this, "Testar toque no centro") {
                svc.readScreenSize()
                svc.tap(svc.screenW / 2f, svc.screenH / 2f, 40) { ok ->
                    Overlays.toast(svc, if (ok) "Toque enviado" else "Toque recusado")
                }
            })
        }
        diagCard.addView(Ui.spacer(this, 8f))
        diagCard.addView(Ui.btn(this, "Exportar backup (.zip)") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/zip"
                putExtra(Intent.EXTRA_TITLE, "tapflow-backup.zip")
            }
            runCatching { startActivityForResult(intent, 901) }
        })
        diagCard.addView(Ui.spacer(this, 8f))
        diagCard.addView(Ui.tv(this, "Log salvo em: ${TapLog.path(this)}", 11f, Ui.MUTED))
        diagCard.addView(Ui.spacer(this, 8f))
        diagCard.addView(Ui.btn(this, "Exportar log (.txt)") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, "tapflow-log.txt")
            }
            runCatching { startActivityForResult(intent, 900) }
        })
        root.addView(diagCard, Ui.matchWrap())
        root.addView(Ui.spacer(this, 12f))

        // sincronização online
        val syncCard = Ui.card(this, Ui.tv(this, "Sincronização online", 15f, Ui.FG, true))
        syncCard.addView(Ui.spacer(this, 8f))
        syncCard.addView(Ui.tv(this, "Backup e sincronização de scripts na nuvem (Cloudflare).", 12f, Ui.MUTED))
        val pendingSync = br.com.tapflow.data.SyncState.pendingCount(this)
        if (pendingSync > 0) {
            syncCard.addView(Ui.spacer(this, 6f))
            syncCard.addView(Ui.tv(this, "$pendingSync script(s) com alterações ainda não enviadas.", 12f, Ui.ACCENT))
        }
        syncCard.addView(Ui.spacer(this, 8f))
        syncCard.addView(Ui.btn(this, "Abrir sincronização") {
            startActivity(Intent(this@SettingsActivity, SyncActivity::class.java))
        })
        root.addView(syncCard, Ui.matchWrap())
        root.addView(Ui.spacer(this, 18f))

        root.addView(Ui.tv(this, "TapFlow ${br.com.tapflow.BuildConfig.VERSION_NAME} · offline, sem anúncios, sem coleta de dados.", 12f, Ui.MUTED))
    }

    private fun statusLine(label: String, ok: Boolean): LinearLayout = Ui.row(this).apply {
        addView(Ui.tv(this@SettingsActivity, label, 14f, Ui.FG))
        addView(Ui.tv(this@SettingsActivity, if (ok) "  ✓ ativo" else "  — inativo", 13f,
            if (ok) Ui.ACCENT else Ui.MUTED, true))
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 901 && resultCode == RESULT_OK && data?.data != null) {
            runCatching {
                val bytes = br.com.tapflow.data.Backup.exportZip(this, br.com.tapflow.data.ScriptRepo(this).list())
                contentResolver.openOutputStream(data.data!!)?.use { it.write(bytes) }
                Overlays.toast(this, "Backup com ${br.com.tapflow.data.ScriptRepo(this).list().size} script(s)")
            }.onFailure { Overlays.toast(this, "Falha ao exportar backup") }
        }
        if (requestCode == 900 && resultCode == RESULT_OK && data?.data != null) {
            runCatching {
                contentResolver.openOutputStream(data.data!!)?.use { out ->
                    out.write(TapLog.readAll(this).toByteArray())
                }
                Overlays.toast(this, "Log exportado")
            }.onFailure { Overlays.toast(this, "Falha ao exportar log") }
        }
    }

    private fun notificationsEnabled(): Boolean {
        val nm = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) nm.areNotificationsEnabled() else true
    }

    private fun checkBox(label: String, checked: Boolean, onChange: (Boolean) -> Unit): CheckBox =
        CheckBox(this).apply {
            text = label
            isChecked = checked
            setTextColor(Ui.FG)
            buttonTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, Ui.dp(this@SettingsActivity, 4f), 0, Ui.dp(this@SettingsActivity, 4f))
            setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        }

    private fun slider(
        label: String,
        valueLabel: String,
        min: Int,
        max: Int,
        progress: Int,
        onChanged: (Int) -> Unit
    ): LinearLayout {
        val col = Ui.column(this)
        val top = Ui.row(this)
        top.addView(Ui.tv(this, label, 13f, Ui.FG), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val value = Ui.tv(this, valueLabel, 13f, Ui.ACCENT, true)
        top.addView(value)
        col.addView(top, Ui.matchWrap())
        val bar = SeekBar(this).apply {
            this.max = max - min
            this.progress = progress.coerceIn(0, max - min)
            progressTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
            thumbTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                // só grava ao soltar: evita uma escrita em disco por pixel e
                // recriar o painel dezenas de vezes durante o arrasto
                private var pending = min + progress.coerceIn(0, max - min)

                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    val actual = min + p
                    pending = actual
                    value.text = when {
                        label.startsWith("Variação de posição") -> "$actual px"
                        label.startsWith("Recolher") -> "$actual s"
                        else -> "$actual%"
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    onChanged(pending)
                }
            })
        }
        col.addView(bar, Ui.matchWrap())
        return col
    }
}

package br.com.tapflow.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.core.Step
import br.com.tapflow.data.DraftStore
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.Settings
import br.com.tapflow.data.TapLog
import br.com.tapflow.overlay.Overlays
import br.com.tapflow.playback.Player
import br.com.tapflow.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tela inicial: gravar, listar scripts e rodar. */
class MainActivity : Activity() {

    private lateinit var root: LinearLayout
    private val repo by lazy { ScriptRepo(this) }

    private companion object {
        @Volatile
        private var autoSyncRunning = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        br.com.tapflow.data.TapLog.init(this)
        br.com.tapflow.data.TapLog.installCrashHandler(this)
        br.com.tapflow.data.TapLog.i("App", "MainActivity onCreate")
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 10)
        }
    }

    override fun onResume() {
        super.onResume()
        build()
        br.com.tapflow.data.Shortcuts.publish(this, repo.list())
        // o painel volta quando o app vem para o primeiro plano, mas respeita quem o fechou
        if (TapService.isConnected && Settings(this).panelEnabled) Overlays.showPanel()
        maybeAutoSync()
        if (intent?.getStringExtra("action") == "record") {
            intent.removeExtra("action")
            root.post { startRecording() }
        }
        // atalho da tela inicial: roda o script e volta para segundo plano
        intent?.getStringExtra("runScriptId")?.let { id ->
            intent.removeExtra("runScriptId")
            root.post { runById(id) }
        }
    }

    private fun runById(id: String) {
        val script = repo.get(id)
        if (script == null) {
            Overlays.toast(this, "Script não encontrado")
            return
        }
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade primeiro")
            build()
            return
        }
        if (!validateScript(script)) return
        Player.start(this, script)
        moveTaskToBack(true)
    }

    private fun validateScript(script: Script): Boolean {
        val error = br.com.tapflow.core.ScriptValidator.validate(script) { repo.get(it) }
        if (error != null) {
            Overlays.toast(this, "Corrija: $error")
            openEditor(script)
            return false
        }
        return true
    }

    private fun importFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        runCatching { startActivityForResult(intent, 800) }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 800 && resultCode == RESULT_OK && data?.data != null) {
            val bytes = runCatching {
                contentResolver.openInputStream(data.data!!)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes == null) {
                Overlays.toast(this, "Não foi possível ler o arquivo")
                return
            }
            // .zip = backup de todos os scripts; .json = um script só
            if (br.com.tapflow.data.Backup.isZip(bytes)) {
                val n = br.com.tapflow.data.Backup.importZip(this, bytes)
                Overlays.toast(this, if (n > 0) "Backup restaurado: $n script(s)" else "Backup sem scripts")
            } else {
                val script = repo.importText(bytes.toString(Charsets.UTF_8))
                Overlays.toast(this, if (script != null) "Importado: ${script.name}" else "Arquivo inválido")
            }
            build()
        }
    }

    private fun build() {
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            clipToPadding = false
        }
        root = Ui.column(this).apply {
            setPadding(Ui.dp(this@MainActivity, 18f), Ui.dp(this@MainActivity, 26f),
                Ui.dp(this@MainActivity, 18f), Ui.dp(this@MainActivity, 44f))
        }
        scroll.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)

        val head = Ui.row(this)
        val headCol = Ui.column(this)
        headCol.addView(Ui.tv(this, "TapFlow", 30f, Ui.FG, true))
        headCol.addView(Ui.tv(this, "Grave seus toques uma vez. Repita quando quiser.", 13f, Ui.MUTED))
        head.addView(headCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val importBtn = Ui.tv(this, "⤓", 20f, Ui.FG, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = "Importar backup"
            setOnClickListener { importFile() }
        }
        head.addView(importBtn, LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 48f), Ui.dp(this@MainActivity, 48f)))
        val settingsBtn = Ui.tv(this, "⚙", 20f, Ui.FG, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = "Ajustes"
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        head.addView(settingsBtn, LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 48f), Ui.dp(this@MainActivity, 48f)))
        root.addView(head, Ui.matchWrap())
        root.addView(Ui.spacer(this, 16f))

        if (!TapService.isConnected) root.addView(permissionCard())
        if (!TapService.isConnected) root.addView(Ui.spacer(this, 12f))

        if (!Overlays.isRecording) {
            DraftStore.load(this)?.let { draft ->
                root.addView(draftCard(draft))
                root.addView(Ui.spacer(this, 12f))
            }
        }

        root.addView(recordButton())
        root.addView(Ui.spacer(this, 10f))

        if (Player.state.value.running) {
            root.addView(runningCard())
            root.addView(Ui.spacer(this, 12f))
        }

        val scripts = repo.list()
        root.addView(Ui.row(this).apply {
            addView(Ui.tv(this@MainActivity, "Scripts", 18f, Ui.FG, true))
            addView(Ui.tv(this@MainActivity, "  ${scripts.size}", 14f, Ui.MUTED))
        })
        root.addView(Ui.spacer(this, 8f))

        if (scripts.isEmpty()) {
            root.addView(Ui.card(this,
                Ui.tv(this, "Nenhum script ainda", 15f, Ui.FG, true),
                Ui.spacer(this, 4f),
                Ui.tv(this, "Toque em “Gravar novo”, abra o app que quer automatizar e faça seus toques. Depois pare e o script aparece aqui.", 13f, Ui.MUTED)
            ))
        } else {
            scripts.forEach { script ->
                root.addView(scriptCard(script))
                root.addView(Ui.spacer(this, 8f))
            }
        }

        root.addView(Ui.spacer(this, 20f))
        root.addView(Ui.tv(this, "Versão ${br.com.tapflow.BuildConfig.VERSION_NAME} · offline, sem anúncios", 12f, Ui.MUTED))
    }

    private fun permissionCard(): LinearLayout {
        val card = Ui.card(
            this,
            Ui.tv(this, "Falta ativar a acessibilidade", 15f, Ui.FG, true),
            Ui.spacer(this, 4f),
            Ui.tv(this, "É o que permite ao TapFlow tocar na tela por você. Nenhum dado sai do aparelho.", 13f, Ui.MUTED)
        )
        card.addView(Ui.spacer(this, 12f))
        card.addView(Ui.btn(this, "Ativar acessibilidade", primary = true) {
            startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        if (!Overlays.hasOverlayPermission(this)) {
            card.addView(Ui.spacer(this, 8f))
            card.addView(Ui.btn(this, "Permitir sobrepor outros apps") {
                startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            })
        }
        return card
    }

    private fun draftCard(draft: Script): LinearLayout {
        val card = Ui.card(
            this,
            Ui.tv(this, "Gravação não finalizada", 15f, Ui.ACCENT, true),
            Ui.spacer(this, 4f),
            Ui.tv(this, "${draft.steps.size} passo(s) gravado(s) antes de o serviço parar.", 13f, Ui.MUTED)
        )
        card.addView(Ui.spacer(this, 10f))
        val row = Ui.row(this)
        row.addView(Ui.btn(this, "Recuperar", primary = true) {
            val stamp = SimpleDateFormat("dd/MM HH:mm", Locale.forLanguageTag("pt-BR")).format(Date())
            draft.name = "Gravação recuperada $stamp"
            draft.updatedAt = System.currentTimeMillis()
            if (!repo.save(draft)) {
                Overlays.toast(this, "Falha ao salvar a gravação recuperada")
                return@btn
            }
            DraftStore.clear(this)
            startActivity(Intent(this, EditorActivity::class.java).putExtra(EditorActivity.EXTRA_ID, draft.id))
            build()
        })
        row.addView(Ui.btn(this, "Descartar", danger = true) {
            DraftStore.clear(this)
            build()
        })
        card.addView(row)
        return card
    }

    /** Sincronização automática: no máximo uma vez por dia, ao abrir o app. */
    private fun maybeAutoSync() {
        val settings = Settings(this)
        if (!settings.autoSyncDaily) return
        val sync = SyncManager(this)
        if (!sync.isConfigured) return
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (settings.lastAutoSyncDay == today) return
        if (autoSyncRunning) return
        autoSyncRunning = true
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val result = sync.sync()
                result.onSuccess { (pushed, pulled) ->
                    settings.lastAutoSyncDay = today
                    TapLog.i("Sync", "sync automático: $pushed enviados, $pulled recebidos")
                    if (pushed > 0 || pulled > 0) {
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            if (!isFinishing && !isDestroyed) build()
                        }
                    }
                }.onFailure { e ->
                    // nao marca o dia: tenta de novo na proxima abertura do app
                    TapLog.e("Sync", "sync automático falhou: ${e.message}", e)
                }
            } finally {
                autoSyncRunning = false
            }
        }
    }

    private fun recordButton(): LinearLayout {
        val btn = Ui.tv(this, "●  Gravar novo", 17f, Ui.BG, true).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.ACCENT, 16f, this@MainActivity)
            setPadding(0, Ui.dp(this@MainActivity, 18f), 0, Ui.dp(this@MainActivity, 18f))
            isClickable = true
            setOnClickListener { startRecording() }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(btn, Ui.matchWrap())
        }
    }

    private fun runningCard(): LinearLayout {
        val st = Player.state.value
        val card = Ui.card(this,
            Ui.tv(this, "Executando: ${st.scriptName}", 15f, Ui.ACCENT, true),
            Ui.spacer(this, 4f),
            Ui.tv(this, "Passo ${st.index + 1} de ${st.total}", 13f, Ui.MUTED)
        )
        card.addView(Ui.spacer(this, 10f))
        val row = Ui.row(this)
        row.addView(Ui.btn(this, if (st.paused) "▶ Continuar" else "⏸ Pausar", primary = true) {
            if (Player.state.value.paused) Player.resume() else Player.pause()
            build()
        })
        row.addView(Ui.btn(this, "⏹ Parar", danger = true) {
            Player.stop()
            build()
        })
        card.addView(row)
        if (st.paused) {
            card.addView(Ui.spacer(this, 8f))
            card.addView(Ui.btn(this,
                if (Overlays.isPinEditing) "✓ Concluir ajuste de pinos" else "✥ Ajustar pinos"
            ) {
                Overlays.setPinEditMode(!Overlays.isPinEditing)
                build()
            })
        }
        return card
    }

    private fun scriptCard(script: Script): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(Ui.CARD, 16f, this@MainActivity, 0x1AFFFFFF)
            setPadding(Ui.dp(this@MainActivity, 14f), Ui.dp(this@MainActivity, 12f),
                Ui.dp(this@MainActivity, 10f), Ui.dp(this@MainActivity, 12f))
        }
        val col = Ui.column(this)
        col.addView(Ui.tv(this, script.name, 15f, Ui.FG, true))
        col.addView(Ui.spacer(this, 3f))
        val target = if (script.targetPackage.isNotBlank()) {
            " · abre ${AppPicker.labelFor(this, script.targetPackage)}"
        } else ""
        col.addView(Ui.tv(this, script.summaryLine() + target, 12f, Ui.MUTED))
        card.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val play = Ui.tv(this, "▶", 18f, Ui.BG, true).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.ACCENT, 20f, this@MainActivity)
            isClickable = true
            contentDescription = "Executar ${script.name}"
            setOnClickListener { run(script) }
        }
        card.addView(play, LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 48f), Ui.dp(this@MainActivity, 48f)).apply {
            marginEnd = Ui.dp(this@MainActivity, 4f)
        })

        val more = Ui.tv(this, "⋮", 20f, Ui.FG, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = "Opções de ${script.name}"
            setOnClickListener { showMenu(script) }
        }
        card.addView(more, LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 48f), Ui.dp(this@MainActivity, 48f)))

        card.setOnClickListener { openEditor(script) }
        return card
    }

    private fun startRecording() {
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade primeiro")
            build()
            return
        }
        Overlays.startRecording(onSaved = { script ->
            runOnUiThread {
                build()
                Overlays.toast(this, "Salvo: ${script.name}")
            }
        })
        Overlays.toast(this, "Abra o app que quer automatizar…")
        moveTaskToBack(true)
    }

    private fun openEditor(script: Script) {
        startActivity(Intent(this, EditorActivity::class.java).putExtra(EditorActivity.EXTRA_ID, script.id))
    }

    private fun share(script: Script) {
        val text = repo.exportText(script)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, "TapFlow · ${script.name}")
        }
        runCatching { startActivity(Intent.createChooser(intent, "Compartilhar script")) }
    }

    private fun run(script: Script) {
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade primeiro")
            build()
            return
        }
        if (!validateScript(script)) return
        Player.start(this, script)
        moveTaskToBack(true)
    }

    private fun showMenu(script: Script) {
        val items = arrayOf(
            "▶ Rodar", "Pré-visualizar pinos", "Repetições (${if (script.repeat <= 0) "∞" else script.repeat}×)",
            "Editar passos", "Renomear", "Duplicar", "Compartilhar",
            "▲ Subir", "▼ Descer", "⤒ Topo", "⤓ Final", "Excluir"
        )
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle(script.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> run(script)
                    1 -> previewPins(script)
                    2 -> editRepeat(script)
                    3 -> openEditor(script)
                    4 -> rename(script)
                    5 -> {
                        repo.duplicate(script)
                        build()
                    }
                    6 -> share(script)
                    7 -> { repo.moveUp(script); build() }
                    8 -> { repo.moveDown(script); build() }
                    9 -> { repo.moveToTop(script); build() }
                    10 -> { repo.moveToBottom(script); build() }
                    11 -> confirmDelete(script)
                }
            }
            .show()
    }

    private fun previewPins(script: Script) {
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade primeiro")
            return
        }
        if (!validateScript(script)) return
        Player.preview(this, script)
    }

    private fun editRepeat(script: Script) {
        val input = android.widget.EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(script.repeat.toString())
            setTextColor(Ui.FG)
            setHint("0 = sem limite")
            setPadding(Ui.dp(this@MainActivity, 12f), Ui.dp(this@MainActivity, 10f),
                Ui.dp(this@MainActivity, 12f), Ui.dp(this@MainActivity, 10f))
        }
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Quantas vezes repetir")
            .setMessage("1 = uma vez (padrão). 0 = sem limite.")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                script.repeat = (input.text.toString().toIntOrNull() ?: 1).coerceIn(0, 100000)
                if (!repo.save(script)) {
                    Overlays.toast(this, "Falha ao salvar")
                    return@setPositiveButton
                }
                Overlays.toast(this, if (script.repeat <= 0) "Repetir: sem limite" else "Repetir: ${script.repeat}×")
                build()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun rename(script: Script) {
        val input = EditText(this).apply {
            setText(script.name)
            setTextColor(Ui.FG)
            setHint("Nome do script")
            setPadding(Ui.dp(this@MainActivity, 12f), Ui.dp(this@MainActivity, 10f),
                Ui.dp(this@MainActivity, 12f), Ui.dp(this@MainActivity, 10f))
        }
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Renomear")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    script.name = name
                    if (!repo.save(script)) {
                        Overlays.toast(this, "Falha ao salvar")
                        return@setPositiveButton
                    }
                    build()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmDelete(script: Script) {
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Excluir “${script.name}”?")
            .setPositiveButton("Excluir") { _, _ ->
                repo.delete(script.id)
                if (Settings(this).showPoints) Overlays.hidePoints()
                build()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}

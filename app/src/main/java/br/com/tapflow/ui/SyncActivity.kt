package br.com.tapflow.ui

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import br.com.tapflow.data.Settings
import br.com.tapflow.overlay.Overlays
import br.com.tapflow.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Tela de sincronização online (Cloudflare). */
class SyncActivity : Activity() {

    private lateinit var settings: Settings
    private lateinit var sync: SyncManager
    private lateinit var status: TextView
    private lateinit var urlInput: EditText
    private lateinit var emailInput: EditText
    private lateinit var passInput: EditText
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        sync = SyncManager(this)
        sync.serverUrl = settings.syncServerUrl
        sync.email = settings.syncEmail
        sync.token = settings.syncToken
        build()
    }

    private fun build() {
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG) }
        val root = Ui.column(this).apply {
            setPadding(Ui.dp(this@SyncActivity, 18f), Ui.dp(this@SyncActivity, 24f),
                Ui.dp(this@SyncActivity, 18f), Ui.dp(this@SyncActivity, 40f))
        }
        scroll.addView(root)
        setContentView(scroll)

        val header = Ui.row(this)
        val back = Ui.tv(this, "‹", 28f, Ui.FG, true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Voltar"
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(Ui.dp(this, 48f), Ui.dp(this, 48f)))
        header.addView(Ui.tv(this, "Sincronização online", 24f, Ui.FG, true))
        root.addView(header)
        root.addView(Ui.spacer(this, 14f))

        // Configuração do servidor
        val cfgCard = Ui.card(this, Ui.tv(this, "Servidor", 15f, Ui.FG, true))
        cfgCard.addView(Ui.spacer(this, 8f))
        urlInput = EditText(this).apply {
            hint = "https://tapflow-sync-api.sky-rel-9ae.workers.dev"
            setText(settings.syncServerUrl)
            setTextColor(Ui.FG)
            setHintTextColor(Ui.MUTED)
            background = Ui.rounded(Ui.CARD2, 10f, this@SyncActivity, 0x22FFFFFF)
            setPadding(Ui.dp(this@SyncActivity, 12f), Ui.dp(this@SyncActivity, 10f),
                Ui.dp(this@SyncActivity, 12f), Ui.dp(this@SyncActivity, 10f))
        }
        cfgCard.addView(Ui.tv(this, "URL do servidor", 12f, Ui.MUTED))
        cfgCard.addView(urlInput, Ui.matchWrap())
        root.addView(cfgCard, Ui.matchWrap())
        root.addView(Ui.spacer(this, 12f))

        // Conta
        val accCard = Ui.card(this, Ui.tv(this, "Conta", 15f, Ui.FG, true))
        accCard.addView(Ui.spacer(this, 8f))
        emailInput = EditText(this).apply {
            hint = "email@exemplo.com"
            setText(settings.syncEmail)
            setTextColor(Ui.FG)
            setHintTextColor(Ui.MUTED)
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            background = Ui.rounded(Ui.CARD2, 10f, this@SyncActivity, 0x22FFFFFF)
            setPadding(Ui.dp(this@SyncActivity, 12f), Ui.dp(this@SyncActivity, 10f),
                Ui.dp(this@SyncActivity, 12f), Ui.dp(this@SyncActivity, 10f))
        }
        accCard.addView(Ui.tv(this, "Email", 12f, Ui.MUTED))
        accCard.addView(emailInput, Ui.matchWrap())
        accCard.addView(Ui.spacer(this, 6f))
        passInput = EditText(this).apply {
            hint = "senha (mín. 6 caracteres)"
            setTextColor(Ui.FG)
            setHintTextColor(Ui.MUTED)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = Ui.rounded(Ui.CARD2, 10f, this@SyncActivity, 0x22FFFFFF)
            setPadding(Ui.dp(this@SyncActivity, 12f), Ui.dp(this@SyncActivity, 10f),
                Ui.dp(this@SyncActivity, 12f), Ui.dp(this@SyncActivity, 10f))
        }
        accCard.addView(Ui.tv(this, "Senha", 12f, Ui.MUTED))
        accCard.addView(passInput, Ui.matchWrap())
        accCard.addView(Ui.spacer(this, 8f))

        val btnRow = Ui.row(this)
        btnRow.addView(Ui.btn(this, "Entrar") {
            doLogin()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(Ui.spacer(this, 8f))
        btnRow.addView(Ui.btn(this, "Criar conta") {
            doRegister()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        accCard.addView(btnRow, Ui.matchWrap())
        accCard.addView(Ui.spacer(this, 6f))
        accCard.addView(android.widget.CheckBox(this).apply {
            text = "Sincronizar automaticamente ao abrir o app (1× por dia)"
            isChecked = settings.autoSyncDaily
            setTextColor(Ui.FG)
            buttonTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
            setOnCheckedChangeListener { _, on -> settings.autoSyncDaily = on }
        })
        root.addView(accCard, Ui.matchWrap())
        root.addView(Ui.spacer(this, 12f))

        // Sync
        val syncCard = Ui.card(this, Ui.tv(this, "Sincronizar", 15f, Ui.FG, true))
        syncCard.addView(Ui.spacer(this, 8f))
        syncCard.addView(Ui.btn(this, "Sincronizar (mesclar ↑↓)", primary = true) {
            doSync()
        })
        syncCard.addView(Ui.spacer(this, 6f))
        syncCard.addView(Ui.btn(this, "Enviar (substituir nuvem) ↑") {
            doPushReplace()
        })
        syncCard.addView(Ui.spacer(this, 6f))
        syncCard.addView(Ui.btn(this, "Restaurar (baixar da nuvem) ↓") {
            doPullReplace()
        })
        syncCard.addView(Ui.spacer(this, 8f))
        syncCard.addView(Ui.btn(this, "Sair da conta", danger = true) {
            sync.logout()
            settings.syncToken = null
            settings.syncEmail = ""
            status.text = "Desconectado"
        })
        root.addView(syncCard, Ui.matchWrap())
        root.addView(Ui.spacer(this, 12f))

        // Status
        status = Ui.tv(this, syncStatusText(), 13f, Ui.MUTED)
        root.addView(status, Ui.matchWrap())
        root.addView(Ui.spacer(this, 18f))

        root.addView(Ui.tv(this, "TapFlow Sync · offline-first, conflitos resolvidos por updatedAt.", 12f, Ui.MUTED))
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun syncStatusText(): String {
        val email = settings.syncEmail
        val configured = sync.isConfigured
        if (!configured) return "Não conectado"
        val pending = br.com.tapflow.data.SyncState.pendingCount(this)
        return if (pending > 0) "Conectado como $email · $pending pendente(s)"
        else "Conectado como $email · tudo sincronizado"
    }

    private fun refreshStatus() {
        status.text = syncStatusText()
    }

    private fun saveConfig() {
        settings.syncServerUrl = urlInput.text.toString().trim()
        sync.serverUrl = settings.syncServerUrl
    }

    private fun doLogin() {
        saveConfig()
        val email = emailInput.text.toString().trim()
        val pass = passInput.text.toString()
        if (email.isBlank() || pass.isBlank()) {
            status.text = "Preencha email e senha"
            return
        }
        status.text = "Entrando..."
        scope.launch {
            val result = withContext(Dispatchers.IO) { sync.login(email, pass) }
            result.onSuccess {
                settings.syncEmail = email
                settings.syncToken = sync.token
                sync.email = email
                passInput.setText("")
                status.text = "Conectado como $email"
                Overlays.toast(this@SyncActivity, "Login OK")
            }.onFailure {
                status.text = "Falha: ${it.message}"
            }
        }
    }

    private fun doRegister() {
        saveConfig()
        val email = emailInput.text.toString().trim()
        val pass = passInput.text.toString()
        if (email.isBlank() || pass.length < 6) {
            status.text = "Email e senha (≥6) obrigatórios"
            return
        }
        status.text = "Criando conta..."
        scope.launch {
            val result = withContext(Dispatchers.IO) { sync.register(email, pass) }
            result.onSuccess {
                settings.syncEmail = email
                settings.syncToken = sync.token
                sync.email = email
                passInput.setText("")
                status.text = "Conta criada: $email"
                Overlays.toast(this@SyncActivity, "Conta criada")
            }.onFailure {
                status.text = "Falha: ${it.message}"
            }
        }
    }

    private fun doSync() {
        saveConfig()
        if (!sync.isConfigured) {
            status.text = "Configure servidor e faça login primeiro"
            return
        }
        status.text = "Sincronizando..."
        scope.launch {
            val result = withContext(Dispatchers.IO) { sync.sync() }
            result.onSuccess { (pushed, pulled) ->
                refreshStatus()
                Overlays.toast(this@SyncActivity, "Sync: $pushed↑ $pulled↓")
            }.onFailure {
                status.text = "Falha: ${it.message}"
            }
        }
    }

    private fun doPushReplace() {
        saveConfig()
        if (!sync.isConfigured) {
            status.text = "Configure servidor e faça login primeiro"
            return
        }
        status.text = "Enviando (substituindo nuvem)..."
        scope.launch {
            val result = withContext(Dispatchers.IO) { sync.pushReplace() }
            result.onSuccess { (pushed, deleted) ->
                status.text = "Envio OK: $pushed enviados, $deleted removidos na nuvem"
                Overlays.toast(this@SyncActivity, "Enviado: $pushed↑ $deleted✗")
            }.onFailure {
                status.text = "Falha: ${it.message}"
            }
        }
    }

    private fun doPullReplace() {
        saveConfig()
        if (!sync.isConfigured) {
            status.text = "Configure servidor e faça login primeiro"
            return
        }
        android.app.AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Restaurar da nuvem?")
            .setMessage("Isso substitui todos os scripts locais pelos salvos na nuvem.")
            .setPositiveButton("Restaurar") { _, _ ->
                status.text = "Baixando (substituindo local)..."
                scope.launch {
                    val result = withContext(Dispatchers.IO) { sync.pullReplace() }
                    result.onSuccess { pulled ->
                        status.text = "Restauração OK: $pulled recebidos"
                        Overlays.toast(this@SyncActivity, "Restaurado: $pulled↓")
                    }.onFailure {
                        status.text = "Falha: ${it.message}"
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}

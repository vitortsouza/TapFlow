package br.com.tapflow.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.core.Step
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.Settings
import br.com.tapflow.overlay.Overlays
import br.com.tapflow.playback.Player

/** Tela inicial (M1): permissões, teste de toque e acesso ao painel. */
class MainActivity : Activity() {

    private lateinit var root: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        build()
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 10)
        }
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG) }
        root = Ui.column(this).apply {
            setPadding(Ui.dp(this@MainActivity, 18f), Ui.dp(this@MainActivity, 26f),
                Ui.dp(this@MainActivity, 18f), Ui.dp(this@MainActivity, 40f))
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        scroll.addView(root)
        setContentView(scroll)

        // Cabeçalho
        root.addView(Ui.tv(this, "TapFlow", 30f, Ui.FG, true))
        root.addView(Ui.tv(this, "Grave, edite e repita toques — sem root, offline.", 13f, Ui.MUTED))
        root.addView(Ui.spacer(this, 18f))

        // Status de permissões
        root.addView(permissionCard())
        root.addView(Ui.spacer(this, 12f))

        // Teste
        root.addView(testCard())
        root.addView(Ui.spacer(this, 12f))

        root.addView(Ui.tv(this, "Versão 1.0.0 · M1 (base)", 12f, Ui.MUTED))
    }

    private fun permissionCard(): LinearLayout {
        val connected = TapService.isConnected
        val overlayOk = Overlays.hasOverlayPermission(this)
        val card = Ui.card(
            this,
            Ui.tv(this, "Permissões", 15f, Ui.FG, true),
            Ui.spacer(this, 8f),
            statusLine("Acessibilidade", connected),
            statusLine("Sobrepor outros apps", overlayOk)
        )
        card.addView(Ui.spacer(this, 12f))
        card.addView(
            Ui.btn(this, if (connected) "Acessibilidade ativa" else "Ativar acessibilidade", primary = !connected) {
                if (connected) openAccessibility() else openAccessibility()
            }
        )
        if (!overlayOk) {
            card.addView(Ui.spacer(this, 8f))
            card.addView(Ui.btn(this, "Permitir sobrepor") {
                startActivity(
                    Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
            })
        }
        return card
    }

    private fun statusLine(label: String, ok: Boolean): LinearLayout {
        val row = Ui.row(this)
        row.addView(Ui.tv(this, label, 14f, Ui.FG))
        row.addView(Ui.tv(this, if (ok) "  ✓" else "  —", 14f, if (ok) Ui.ACCENT else Ui.MUTED, true))
        return row
    }

    private fun testCard(): LinearLayout {
        val card = Ui.card(
            this,
            Ui.tv(this, "Teste rápido", 15f, Ui.FG, true),
            Ui.spacer(this, 6f),
            Ui.tv(this, "Cria um script com 1 toque no centro da tela depois de 3 s.", 13f, Ui.MUTED)
        )
        card.addView(Ui.spacer(this, 12f))
        val row = Ui.row(this, Gravity.START)
        row.addView(Ui.btn(this, "▶ Testar toque", primary = true) {
            testTap()
        })
        row.addView(Ui.spacer(this, 0f))
        card.addView(row)
        card.addView(Ui.spacer(this, 8f))
        card.addView(Ui.btn(this, if (Overlays.panelShown) "Esconder painel" else "Mostrar painel") {
            val svc = TapService.instance
            if (svc == null) {
                Overlays.toast(this, "Ative a acessibilidade primeiro")
            } else {
                Settings(this).panelEnabled = !Overlays.panelShown
                Overlays.togglePanel()
                build()
            }
        })
        return card
    }

    private fun testTap() {
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade primeiro")
            openAccessibility()
            return
        }
        val script = Script(
            name = "Teste de toque",
            delayMs = 500,
            repeat = 1
        )
        script.steps.add(Step(delayMs = 3000))
        val tap = Step(delayMs = 0)
        tap.x = 0.5f
        tap.y = 0.5f
        script.steps.add(tap)
        ScriptRepo(this).save(script)
        Player.start(this, script)
        Overlays.toast(this, "Vai tocar no centro em 3 s…")
    }

    private fun openAccessibility() {
        startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))
    }
}

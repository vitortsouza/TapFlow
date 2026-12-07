package br.com.tapflow.ui

import android.app.Activity
import android.os.Bundle
import br.com.tapflow.access.TapService
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.overlay.Overlays
import br.com.tapflow.playback.Player

/** Executa um script direto do atalho da tela inicial, sem abrir a interface. */
class RunActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("scriptId")
        val script = id?.let { ScriptRepo(this).get(it) }
        if (script == null) {
            Overlays.toast(this, "Script não encontrado")
            finish()
            return
        }
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade do TapFlow")
            finish()
            return
        }
        Player.start(this, script)
        finish()
    }
}

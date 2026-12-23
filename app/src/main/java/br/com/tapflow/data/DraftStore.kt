package br.com.tapflow.data

import android.content.Context
import br.com.tapflow.core.Script
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Rascunho da gravação em andamento. Salvo fora da main thread a cada passo novo.
 * Se o processo/serviço cair no meio de uma gravação, o próximo início do app
 * oferece recuperar os passos já gravados.
 */
object DraftStore {

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tapflow-draft").apply { isDaemon = true }
    }

    private fun file(ctx: Context): File =
        File(ctx.applicationContext.filesDir, "recording-draft.json")

    fun save(ctx: Context, draft: Script) {
        val app = ctx.applicationContext
        val json = runCatching { draft.toJson().toString() }.getOrNull() ?: return
        io.execute {
            runCatching {
                val target = file(app)
                val tmp = File(target.parentFile, "${target.name}.tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(target)) {
                    target.writeText(json)
                    tmp.delete()
                }
            }.onFailure { TapLog.e("Draft", "falha ao salvar rascunho", it) }
        }
    }

    fun load(ctx: Context): Script? {
        flush()
        val f = file(ctx)
        if (!f.exists()) return null
        return runCatching {
            val s = Script.fromJson(JSONObject(f.readText()))
            if (s.steps.isEmpty()) null else s
        }.onFailure { TapLog.e("Draft", "rascunho inválido", it) }.getOrNull()
    }

    fun clear(ctx: Context) {
        val app = ctx.applicationContext
        io.execute { runCatching { file(app).delete() } }
    }

    private fun flush() {
        runCatching { io.submit { }.get(2, TimeUnit.SECONDS) }
    }
}

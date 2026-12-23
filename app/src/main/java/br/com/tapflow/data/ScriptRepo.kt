package br.com.tapflow.data

import android.content.Context
import br.com.tapflow.core.Script
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Armazenamento simples: um arquivo JSON por script em filesDir/scripts.
 *
 * Gravação em duas etapas (`.tmp` e depois rename atômico com Files.move) para uma
 * queda no meio da escrita não destruir o script, e arquivos ilegíveis são isolados
 * em `.bad` em vez de desaparecerem em silêncio. A lista fica em memória e é
 * invalidada a cada escrita.
 */
class ScriptRepo(private val ctx: Context) {

    private val dir: File
        get() = File(ctx.applicationContext.filesDir, "scripts").apply { if (!exists()) mkdirs() }

    fun list(): List<Script> {
        cache?.let { return it }
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        val loaded = files.mapNotNull { f -> readFile(f) }
        // migração: scripts sem ordem explícita recebem uma ordem derivada da recência,
        // preservando updatedAt (não conta como edição para a sincronização).
        if (loaded.any { it.order <= 0L }) {
            val maxExplicit = loaded.filter { it.order > 0L }.maxOfOrNull { it.order } ?: 0L
            loaded.sortedByDescending { it.updatedAt }.forEachIndexed { i, s ->
                if (s.order <= 0L) {
                    s.order = maxExplicit + 1L + i
                    saveOrder(s)
                }
            }
        }
        val sorted = loaded.sortedBy { it.order }
        cache = sorted
        return sorted
    }

    fun get(id: String): Script? {
        cache?.firstOrNull { it.id == id }?.let { return it }
        val f = File(dir, "$id.json")
        return if (f.exists()) readFile(f) else null
    }

    /**
     * Salva o script. Devolve false se a escrita em disco falhar (o arquivo
     * anterior fica intacto). Scripts alterados localmente viram "pendentes"
     * para a sincronização quando [markDirty] é true.
     */
    fun save(script: Script, markDirty: Boolean = true): Boolean {
        script.updatedAt = System.currentTimeMillis()
        val target = File(dir, "${script.id}.json")
        // novo script: coloca no fim da lista
        if (!target.exists() && script.order <= 0L) {
            val maxOrder = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                ?.mapNotNull { readFile(it) }?.maxOfOrNull { it.order } ?: 0L
            script.order = maxOrder + 1L
        }
        val ok = writeAtomic(target, script.toJson().toString())
        if (!ok) {
            TapLog.e("Repo", "falha ao salvar ${script.id}")
            invalidate(script.id)
            return false
        }
        if (markDirty) SyncState.markDirty(ctx, script.id)
        invalidate(script.id)
        return true
    }

    fun delete(id: String, markDirty: Boolean = true) {
        val ok = File(dir, "$id.json").delete()
        if (!ok) TapLog.d("Repo", "arquivo não removido: $id")
        if (markDirty) SyncState.markDirty(ctx, id)
        invalidate(id)
    }

    fun duplicate(script: Script): Script {
        val copy = Script.fromJson(JSONObject(script.toJson().toString()))
        copy.id = java.util.UUID.randomUUID().toString()
        copy.name = script.name + " (cópia)"
        copy.createdAt = System.currentTimeMillis()
        copy.order = 0L // recebe ordem nova ao salvar
        save(copy)
        return copy
    }

    fun exportText(script: Script): String = script.toJson().toString(2)

    fun importText(text: String): Script? = runCatching {
        val s = Script.fromJson(JSONObject(text))
        s.id = java.util.UUID.randomUUID().toString()
        s.createdAt = System.currentTimeMillis()
        if (save(s)) s else null
    }.onFailure { TapLog.e("Repo", "import inválido", it) }.getOrNull()

    fun toFile(script: Script, target: File): File {
        target.writeText(exportText(script))
        return target
    }

    fun lastPlayedId(): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lastScriptId", null)

    fun rememberLastPlayed(id: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("lastScriptId", id).apply()
    }

    /** Reescreve só a ordem, preservando updatedAt (usado na migração). */
    fun saveOrder(script: Script) {
        val target = File(dir, "${script.id}.json")
        if (!target.exists()) return
        if (!writeAtomic(target, script.toJson().toString())) {
            TapLog.e("Repo", "falha ao salvar ordem ${script.id}")
        }
        SyncState.markDirty(ctx, script.id)
        invalidate(script.id)
    }

    /**
     * Grava o texto em `.tmp` e troca pelo arquivo final de forma atômica
     * (Files.move com ATOMIC_MOVE + REPLACE_EXISTING). Se algo falhar, o arquivo
     * antigo continua inteiro.
     */
    private fun writeAtomic(target: File, text: String): Boolean {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        return runCatching {
            tmp.writeText(text)
            try {
                Files.move(
                    tmp.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
                )
            } catch (e: Exception) {
                // alguns sistemas de arquivos não suportam ATOMIC_MOVE
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        }.onFailure { t ->
            TapLog.e("Repo", "falha de escrita em ${target.name}", t)
            runCatching { tmp.delete() }
        }.getOrDefault(false)
    }

    /** Move o script uma posição para cima (ordem menor). */
    fun moveUp(script: Script) {
        val list = list().toMutableList()
        val idx = list.indexOfFirst { it.id == script.id }
        if (idx <= 0) return
        val other = list[idx - 1]
        val tmp = script.order
        script.order = other.order
        other.order = tmp
        if (script.order == other.order) script.order = other.order - 1
        save(script)
        save(other)
        invalidateAll()
    }

    /** Move o script para o topo da lista. */
    fun moveToTop(script: Script) {
        val list = list().toMutableList()
        val idx = list.indexOfFirst { it.id == script.id }
        if (idx <= 0) return
        list.removeAt(idx)
        list.add(0, script)
        list.forEachIndexed { i, s -> s.order = i + 1L }
        list.forEach { save(it) }
        invalidateAll()
    }

    /** Move o script para o final da lista. */
    fun moveToBottom(script: Script) {
        val list = list().toMutableList()
        val idx = list.indexOfFirst { it.id == script.id }
        if (idx < 0 || idx == list.size - 1) return
        list.removeAt(idx)
        list.add(script)
        list.forEachIndexed { i, s -> s.order = i + 1L }
        list.forEach { save(it) }
        invalidateAll()
    }

    /** Move o script uma posição para baixo (ordem maior). */
    fun moveDown(script: Script) {
        val list = list().toMutableList()
        val idx = list.indexOfFirst { it.id == script.id }
        if (idx < 0 || idx >= list.size - 1) return
        val other = list[idx + 1]
        val tmp = script.order
        script.order = other.order
        other.order = tmp
        if (script.order == other.order) script.order = other.order + 1
        save(script)
        save(other)
        invalidateAll()
    }

    /** Força a releitura do disco (usado pelo diagnóstico e depois de restaurar backup). */
    fun invalidateAll() {
        cache = null
    }

    private fun invalidate(id: String) {
        cache = null
        lastPlayedId()?.let { last ->
            if (last == id && !File(dir, "$id.json").exists()) {
                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .remove("lastScriptId").apply()
            }
        }
    }

    /** Lê um script; arquivo corrompido vai para `.bad` com log em vez de sumir. */
    private fun readFile(f: File): Script? = runCatching {
        Script.fromJson(JSONObject(f.readText()))
    }.onFailure { t ->
        TapLog.e("Repo", "JSON inválido isolado: ${f.name}", t)
        runCatching {
            val bad = File(f.parentFile, "${f.nameWithoutExtension}.bad")
            if (bad.exists()) bad.delete()
            f.renameTo(bad)
        }
    }.getOrNull()

    companion object {
        private const val PREFS = "tapflow_state"

        @Volatile
        private var cache: List<Script>? = null
    }
}

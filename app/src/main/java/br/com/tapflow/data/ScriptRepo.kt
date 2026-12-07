package br.com.tapflow.data

import android.content.Context
import br.com.tapflow.core.Script
import org.json.JSONObject
import java.io.File

/**
 * Armazenamento simples: um arquivo JSON por script em filesDir/scripts.
 * Sem banco de dados, sem rede, sem permissões extras.
 */
class ScriptRepo(private val ctx: Context) {

    private val dir: File
        get() = File(ctx.filesDir, "scripts").apply { if (!exists()) mkdirs() }

    fun list(): List<Script> {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { f ->
            runCatching { Script.fromJson(JSONObject(f.readText())) }.getOrNull()
        }.sortedByDescending { it.updatedAt }
    }

    fun get(id: String): Script? = runCatching {
        val f = File(dir, "$id.json")
        if (f.exists()) Script.fromJson(JSONObject(f.readText())) else null
    }.getOrNull()

    fun save(script: Script): Script {
        script.updatedAt = System.currentTimeMillis()
        File(dir, "${script.id}.json").writeText(script.toJson().toString())
        return script
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
    }

    fun duplicate(script: Script): Script {
        val copy = Script.fromJson(JSONObject(script.toJson().toString()))
        copy.id = java.util.UUID.randomUUID().toString()
        copy.name = script.name + " (cópia)"
        copy.createdAt = System.currentTimeMillis()
        save(copy)
        return copy
    }

    fun exportText(script: Script): String = script.toJson().toString(2)

    fun importText(text: String): Script? = runCatching {
        val s = Script.fromJson(JSONObject(text))
        s.id = java.util.UUID.randomUUID().toString()
        s.createdAt = System.currentTimeMillis()
        save(s)
    }.getOrNull()

    fun toFile(script: Script, target: File): File {
        target.writeText(exportText(script))
        return target
    }

    fun lastPlayedId(): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lastScriptId", null)

    fun rememberLastPlayed(id: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("lastScriptId", id).apply()
    }

    companion object {
        private const val PREFS = "tapflow_state"
    }
}

package br.com.tapflow.sync

import android.content.Context
import br.com.tapflow.core.Script
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sincronização online com o TapFlow Sync API (Cloudflare Worker).
 *
 * Offline-first: scripts locais são a fonte de verdade. O sync empurra
 * scripts locais para a nuvem e puxa scripts da nuvem que não existem
 * localmente. Conflitos são resolvidos por updatedAt (last-write-wins).
 */
class SyncManager(private val ctx: Context) {

    private val settings = Settings(ctx)
    private val repo = ScriptRepo(ctx)

    var serverUrl: String
        get() = settings.syncServerUrl
        set(v) = settings::syncServerUrl.set(v)

    var email: String
        get() = settings.syncEmail
        set(v) = settings::syncEmail.set(v)

    var token: String?
        get() = settings.syncToken
        set(v) = settings::syncToken.set(v)

    val isConfigured: Boolean get() = serverUrl.isNotBlank() && token != null

    /**
     * Faz login e armazena o token.
     */
    fun login(email: String, password: String): Result<String> {
        return try {
            val body = JSONObject().put("email", email).put("password", password).toString()
            val resp = post("/auth/login", body, null)
            val json = JSONObject(resp)
            val t = json.getString("token")
            this.email = email
            this.token = t
            Result.success(t)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun register(email: String, password: String): Result<String> {
        return try {
            val body = JSONObject().put("email", email).put("password", password).toString()
            val resp = post("/auth/register", body, null)
            val json = JSONObject(resp)
            val t = json.getString("token")
            this.email = email
            this.token = t
            Result.success(t)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Push: envia todos os scripts locais para a nuvem.
     * Retorna quantos foram enviados.
     */
    fun pushAll(): Result<Int> {
        if (!isConfigured) return Result.failure(IllegalStateException("not configured"))
        return try {
            val scripts = repo.list()
            var count = 0
            for (s in scripts) {
                put("/scripts/${s.id}", s.toJson().toString(), token)
                count++
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Pull: busca scripts da nuvem e mescla com os locais.
     * Scripts novos são salvos localmente; scripts existentes são atualizados
     * se a versão da nuvem for mais recente (updatedAt).
     * Retorna quantos foram atualizados/criados.
     */
    fun pullAll(): Result<Int> {
        if (!isConfigured) return Result.failure(IllegalStateException("not configured"))
        return try {
            val resp = get("/scripts", token)
            val json = JSONObject(resp)
            val arr = json.getJSONArray("scripts")
            var count = 0
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val id = item.getString("id")
                val data = item.getJSONObject("data")
                val remoteUpdated = item.getLong("updatedAt")
                val remoteScript = Script.fromJson(data)
                remoteScript.id = id
                remoteScript.updatedAt = remoteUpdated

                val local = repo.get(id)
                if (local == null || remoteUpdated > local.updatedAt) {
                    repo.save(remoteScript)
                    count++
                }
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Sync completo: push local → pull remoto (mescla).
     */
    fun sync(): Result<Pair<Int, Int>> {
        if (!isConfigured) return Result.failure(IllegalStateException("not configured"))
        val pushResult = pushAll()
        val pullResult = pullAll()
        if (pushResult.isFailure) return Result.failure(pushResult.exceptionOrNull()!!)
        if (pullResult.isFailure) return Result.failure(pullResult.exceptionOrNull()!!)
        return Result.success(Pair(pushResult.getOrNull()!!, pullResult.getOrNull()!!))
    }

    /**
     * Envia todos os scripts locais e remove na nuvem os que não existem mais localmente.
     * Resultado: nuvem = local.
     */
    fun pushReplace(): Result<Pair<Int, Int>> {
        if (!isConfigured) return Result.failure(IllegalStateException("not configured"))
        return try {
            val locals = repo.list()
            val localIds = locals.map { it.id }.toSet()
            val resp = get("/scripts", token)
            val arr = JSONObject(resp).getJSONArray("scripts")
            var deleted = 0
            for (i in 0 until arr.length()) {
                val id = arr.getJSONObject(i).getString("id")
                if (id !in localIds) {
                    delete("/scripts/$id", token)
                    deleted++
                }
            }
            val pushed = pushAll().getOrNull() ?: 0
            Result.success(Pair(pushed, deleted))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Baixa todos os scripts da nuvem e substitui a lista local por eles.
     * Resultado: local = nuvem.
     */
    fun pullReplace(): Result<Int> {
        if (!isConfigured) return Result.failure(IllegalStateException("not configured"))
        return try {
            val resp = get("/scripts", token)
            val arr = JSONObject(resp).getJSONArray("scripts")
            // remove todos os scripts locais
            repo.list().forEach { repo.delete(it.id) }
            var count = 0
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val id = item.getString("id")
                val data = item.getJSONObject("data")
                val remoteUpdated = item.getLong("updatedAt")
                val remoteScript = Script.fromJson(data)
                remoteScript.id = id
                remoteScript.updatedAt = remoteUpdated
                repo.save(remoteScript)
                count++
            }
            Result.success(count)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun logout() {
        token = null
        email = ""
    }

    // ---- HTTP helpers ----

    private fun baseUrl(): String = serverUrl.trimEnd('/')

    private fun get(path: String, token: String?): String {
        val conn = URL(baseUrl() + path).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Accept", "application/json")
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = BufferedReader(InputStreamReader(stream)).readText()
        if (code !in 200..299) throw Exception("HTTP $code: $text")
        return text
    }

    private fun post(path: String, body: String, token: String?): String {
        val conn = URL(baseUrl() + path).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
        conn.outputStream.write(body.toByteArray(Charsets.UTF_8))
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = BufferedReader(InputStreamReader(stream)).readText()
        if (code !in 200..299) throw Exception("HTTP $code: $text")
        return text
    }

    private fun delete(path: String, token: String?): String {
        val conn = URL(baseUrl() + path).openConnection() as HttpURLConnection
        conn.requestMethod = "DELETE"
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = BufferedReader(InputStreamReader(stream)).readText()
        if (code !in 200..299) throw Exception("HTTP $code: $text")
        return text
    }

    private fun put(path: String, body: String, token: String?): String {
        val conn = URL(baseUrl() + path).openConnection() as HttpURLConnection
        conn.requestMethod = "PUT"
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
        conn.outputStream.write(body.toByteArray(Charsets.UTF_8))
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = BufferedReader(InputStreamReader(stream)).readText()
        if (code !in 200..299) throw Exception("HTTP $code: $text")
        return text
    }
}

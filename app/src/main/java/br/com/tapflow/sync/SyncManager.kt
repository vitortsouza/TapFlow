package br.com.tapflow.sync

import android.content.Context
import br.com.tapflow.core.Script
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.data.Settings
import br.com.tapflow.data.SyncState
import br.com.tapflow.data.TapLog
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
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

    val isConfigured: Boolean get() = serverUrl.isNotBlank() && !token.isNullOrBlank()

    /** Faz login e armazena o token. */
    fun login(email: String, password: String): Result<String> = runCatching {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val resp = request("POST", "/auth/login", body, null)
        val t = JSONObject(resp).getString("token")
        this.email = email.trim().lowercase()
        this.token = t
        t
    }.onFailure { TapLog.e("Sync", "falha no login", it) }

    fun register(email: String, password: String): Result<String> = runCatching {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val resp = request("POST", "/auth/register", body, null)
        val t = JSONObject(resp).getString("token")
        this.email = email.trim().lowercase()
        this.token = t
        t
    }.onFailure { TapLog.e("Sync", "falha no registro", it) }

    /**
     * Push: envia todos os scripts locais para a nuvem.
     * Retorna quantos foram enviados.
     */
    fun pushAll(): Result<Int> {
        if (!isConfigured) return Result.failure(IllegalStateException("Configure servidor e faça login primeiro"))
        return runCatching {
            val scripts = repo.list()
            var count = 0
            for (s in scripts) {
                try {
                    request("PUT", "/scripts/${s.id}", s.toJson().toString(), token)
                    SyncState.clearDirty(ctx, s.id)
                    count++
                } catch (e: Exception) {
                    TapLog.e("Sync", "falha ao enviar ${s.id}; $count script(s) já enviados", e)
                    throw e
                }
            }
            count
        }.onFailure { TapLog.e("Sync", "falha no push", it) }
    }

    /**
     * Pull: busca scripts da nuvem e mescla com os locais.
     * Scripts novos são salvos localmente; scripts existentes são atualizados
     * se a versão da nuvem for mais recente (updatedAt).
     * Retorna quantos foram atualizados/criados.
     */
    fun pullAll(): Result<Int> {
        if (!isConfigured) return Result.failure(IllegalStateException("Configure servidor e faça login primeiro"))
        return runCatching {
            val resp = request("GET", "/scripts", null, token)
            val arr = JSONObject(resp).getJSONArray("scripts")
            var count = 0
            for (i in 0 until arr.length()) {
                val remote = parseRemote(arr.getJSONObject(i)) ?: continue
                val local = repo.get(remote.id)
                if (local == null || remote.updatedAt > local.updatedAt) {
                    repo.save(remote, markDirty = false)
                    count++
                }
            }
            count
        }.onFailure { TapLog.e("Sync", "falha no pull", it) }
    }

    /**
     * Sync completo: push local → pull remoto (mescla).
     */
    fun sync(): Result<Pair<Int, Int>> {
        if (!isConfigured) return Result.failure(IllegalStateException("Configure servidor e faça login primeiro"))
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
        if (!isConfigured) return Result.failure(IllegalStateException("Configure servidor e faça login primeiro"))
        return runCatching {
            val locals = repo.list()
            val localIds = locals.map { it.id }.toSet()
            val resp = request("GET", "/scripts", null, token)
            val arr = JSONObject(resp).getJSONArray("scripts")
            var deleted = 0
            for (i in 0 until arr.length()) {
                val id = arr.getJSONObject(i).getString("id")
                if (id !in localIds) {
                    request("DELETE", "/scripts/$id", null, token)
                    deleted++
                }
            }
            val pushed = pushAll().getOrElse { throw it }
            SyncState.clearAll(ctx)
            Pair(pushed, deleted)
        }.onFailure { TapLog.e("Sync", "falha no pushReplace", it) }
    }

    /**
     * Baixa todos os scripts da nuvem e substitui a lista local por eles.
     * Valida tudo antes de apagar o que está no aparelho; se a gravação local falhar,
     * restaura os scripts anteriores.
     */
    fun pullReplace(): Result<Int> {
        if (!isConfigured) return Result.failure(IllegalStateException("Configure servidor e faça login primeiro"))
        return runCatching {
            val resp = request("GET", "/scripts", null, token)
            val arr = JSONObject(resp).getJSONArray("scripts")
            val remote = ArrayList<Script>(arr.length())
            for (i in 0 until arr.length()) {
                parseRemote(arr.getJSONObject(i))?.let { remote.add(it) }
            }
            val previous = repo.list().map { Script.fromJson(JSONObject(it.toJson().toString())) }
            try {
                previous.forEach { repo.delete(it.id, markDirty = false) }
                remote.forEach { repo.save(it, markDirty = false) }
                SyncState.clearAll(ctx)
            } catch (e: Exception) {
                // restaura o estado local anterior para nao perder dados
                runCatching { repo.invalidateAll() }
                previous.forEach { runCatching { repo.save(it, markDirty = false) } }
                throw e
            }
            remote.size
        }.onFailure { TapLog.e("Sync", "falha no pullReplace", it) }
    }

    fun logout() {
        token = null
        email = ""
    }

    private fun parseRemote(item: JSONObject): Script? {
        return runCatching {
            val id = item.getString("id")
            val data = item.getJSONObject("data")
            val remoteUpdated = item.getLong("updatedAt")
            val s = Script.fromJson(data)
            s.id = id
            s.updatedAt = remoteUpdated
            s
        }.onFailure { TapLog.e("Sync", "script remoto inválido ignorado", it) }.getOrNull()
    }

    // ---- HTTP ----

    private fun baseUrl(): String {
        val url = serverUrl.trim().trimEnd('/')
        val okScheme = url.startsWith("https://") ||
            url.startsWith("http://localhost") ||
            url.startsWith("http://10.0.2.2")
        if (!okScheme) throw IllegalArgumentException("A URL do servidor precisa começar com https://")
        return url
    }

    /**
     * Requisição única com retry para falhas transitórias (rede e HTTP 5xx).
     * Mensagens de erro são curtas e legíveis para a tela de sincronização.
     */
    private fun request(method: String, path: String, body: String?, token: String?): String {
        val maxAttempts = if (method == "POST") 1 else 3
        var lastError: Exception? = null
        for (attempt in 1..maxAttempts) {
            try {
                return requestOnce(method, path, body, token)
            } catch (e: HttpStatusException) {
                if (e.code < 500 || attempt == maxAttempts) throw e
                lastError = e
            } catch (e: IOException) {
                if (attempt == maxAttempts) {
                    throw IOException("Sem conexão com o servidor. Verifique a internet.", e)
                }
                lastError = e
            }
            Thread.sleep(500L * attempt)
        }
        throw lastError ?: IOException("Falha de rede")
    }

    private fun requestOnce(method: String, path: String, body: String?, token: String?): String {
        val versioned = if (path.startsWith("/v1")) path else "/v1$path"
        val conn = URL(baseUrl() + versioned).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream == null) "" else
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(text).optString("error") }.getOrNull()
                    ?.takeIf { it.isNotBlank() } ?: text.take(160).trim()
                when (code) {
                    401 -> throw HttpStatusException(code, "Sessão expirada ou credenciais inválidas. Entre novamente.")
                    429 -> throw HttpStatusException(code, "Muitas tentativas. Aguarde um minuto e tente de novo.")
                    in 500..599 -> throw HttpStatusException(code, "Servidor indisponível (HTTP $code). Tente mais tarde.")
                    else -> throw HttpStatusException(code, detail.ifBlank { "Erro HTTP $code" })
                }
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private class HttpStatusException(val code: Int, message: String) : Exception(message)
}

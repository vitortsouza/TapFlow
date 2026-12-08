package br.com.tapflow.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Log simples em arquivo, escrito fora da main thread.
 * Arquivo: filesDir/logs/tapflow.log — pode ser exportado pelo app ou puxado por adb:
 *   adb pull /sdcard/Android/data/br.com.tapflow/files/logs/tapflow.log ./tapflow-log.txt
 */
object TapLog {

    private var dir: File? = null
    private const val MAX_BYTES = 400_000
    private const val KEEP_FILES = 2

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "tapflow-log").apply { isDaemon = true }
    }

    fun init(ctx: Context) {
        if (dir == null) {
            dir = File(ctx.applicationContext.filesDir, "logs").apply { mkdirs() }
        }
    }

    /**
     * Grava o stack trace do crash antes do processo morrer e devolve para o handler
     * anterior (o do sistema), que mostra o diálogo de "app parou".
     */
    fun installCrashHandler(ctx: Context) {
        init(ctx)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            writeNow("E", "Crash", "${thread.name}: ${error.javaClass.name}: ${error.message}")
            writeNow("E", "Crash", error.stackTraceToString())
            previous?.uncaughtException(thread, error)
        }
    }

    private fun file(): File? {
        val d = dir ?: return null
        d.mkdirs()
        return File(d, "tapflow.log")
    }

    fun i(tag: String, msg: String) = write("I", tag, msg)

    fun d(tag: String, msg: String) = write("D", tag, msg)

    fun e(tag: String, msg: String, t: Throwable? = null) {
        write("E", tag, msg)
        t?.let { write("E", tag, it.stackTraceToString()) }
    }

    private fun write(level: String, tag: String, msg: String) {
        if (dir == null) return
        val line = "$level/$tag: $msg"
        io.execute { writeNow(level, tag, msg) }
    }

    @Synchronized
    private fun writeNow(level: String, tag: String, msg: String) {
        val f = file() ?: return
        val now = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        rotateIfNeeded(f)
        runCatching { f.appendText("$now $level/$tag: $msg\n") }
    }

    /** Rotação: mantém dois arquivos (atual + anterior) em vez de apagar o histórico. */
    private fun rotateIfNeeded(f: File) {
        if (!f.exists() || f.length() <= MAX_BYTES) return
        val base = f.nameWithoutExtension
        // descarta o mais antigo e empurra os demais
        runCatching { File(f.parentFile, "$base.${KEEP_FILES - 1}.log").delete() }
        for (i in KEEP_FILES - 1 downTo 1) {
            val from = if (i == 1) f else File(f.parentFile, "$base.${i - 1}.log")
            if (from.exists()) runCatching { from.renameTo(File(f.parentFile, "$base.$i.log")) }
        }
    }

    /** Garante que tudo que foi enfileirado já está no disco. */
    fun flush() {
        runCatching { io.submit { }.get(2, java.util.concurrent.TimeUnit.SECONDS) }
    }

    /** Texto do log (atual + anterior) para exportação. */
    fun readAll(ctx: Context): String {
        init(ctx)
        flush()
        val current = file() ?: return ""
        val previous = File(current.parentFile, "tapflow.1.log")
        val sb = StringBuilder()
        if (previous.exists()) {
            runCatching { sb.append("--- log anterior ---\n").append(previous.readText()).append("\n") }
        }
        runCatching { sb.append(current.readText()) }
        return sb.toString()
    }

    fun path(ctx: Context): String {
        init(ctx)
        return file()?.absolutePath ?: ""
    }
}

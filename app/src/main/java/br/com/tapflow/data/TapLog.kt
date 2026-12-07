package br.com.tapflow.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Log simples em arquivo (sem dependências, sem logcat).
 * Arquivo: filesDir/logs/tapflow.log — pode ser exportado pelo app ou puxado por adb:
 *   adb pull /sdcard/Android/data/br.com.tapflow/files/logs/tapflow.log ./tapflow-log.txt
 */
object TapLog {

    private var dir: File? = null
    private const val MAX_BYTES = 400_000

    fun init(ctx: Context) {
        if (dir == null) {
            dir = File(ctx.applicationContext.filesDir, "logs").apply { mkdirs() }
        }
    }

    private fun file(): File? {
        val d = dir ?: return null
        d.mkdirs()
        return File(d, "tapflow.log")
    }

    @Synchronized
    fun i(tag: String, msg: String) = write("I", tag, msg)

    @Synchronized
    fun d(tag: String, msg: String) = write("D", tag, msg)

    @Synchronized
    fun e(tag: String, msg: String, t: Throwable? = null) {
        write("E", tag, msg)
        t?.let { write("E", tag, it.stackTraceToString()) }
    }

    @Synchronized
    private fun write(level: String, tag: String, msg: String) {
        val f = file() ?: return
        val now = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "$now $level/$tag: $msg\n"
        // rotação simples
        if (f.exists() && f.length() > MAX_BYTES) {
            val old = File(f.parentFile, "tapflow.old.log")
            runCatching { if (old.exists()) old.delete() }
            runCatching { f.renameTo(old) }
        }
        runCatching { f.appendText(line) }
    }

    /** Texto do log para exportação. */
    fun readAll(ctx: Context): String {
        init(ctx)
        val f = file() ?: return ""
        return runCatching { f.readText() }.getOrDefault("")
    }

    fun path(ctx: Context): String {
        init(ctx)
        return file()?.absolutePath ?: ""
    }
}

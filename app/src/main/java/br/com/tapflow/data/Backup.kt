package br.com.tapflow.data

import android.content.Context
import br.com.tapflow.core.Script
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Backup de todos os scripts em um único arquivo .zip (um JSON por entrada). */
object Backup {

    fun exportZip(ctx: Context, scripts: List<Script>): ByteArray {
        val repo = ScriptRepo(ctx)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            scripts.forEach { s ->
                val name = s.name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "script" }
                zip.putNextEntry(ZipEntry("$name-${s.id.take(6)}.json"))
                zip.write(repo.exportText(s).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** Importa todas as entradas .json do zip; devolve quantos scripts foram criados. */
    fun importZip(ctx: Context, bytes: ByteArray): Int {
        val repo = ScriptRepo(ctx)
        var count = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name.endsWith(".json", ignoreCase = true)) {
                    val text = zip.readEntryText()
                    if (text.isNotBlank() && repo.importText(text) != null) count++
                }
                zip.closeEntry()
            }
        }
        return count
    }

    fun isZip(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    fun readText(input: InputStream): String = input.readBytes().toString(Charsets.UTF_8)

    /** Lê a entrada atual até o fim (ZipInputStream retorna -1 ao terminar a entrada). */
    private fun ZipInputStream.readEntryText(): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val read = read(buf)
            if (read < 0) break
            out.write(buf, 0, read)
        }
        return out.toString("UTF-8")
    }
}

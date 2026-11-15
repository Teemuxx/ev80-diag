package io.github.ev80diag.export

import android.content.Context
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The Experimental screen's "record all CAN traffic" files (Pipeline.startManualRecording): list, share, delete. */
object ManualRecordings {
    fun dir(ctx: Context) = File(File(ctx.filesDir, "sessions"), "manual")

    /** The raw logs, newest first (names carry the start time). */
    fun list(dir: File): List<File> =
        dir.listFiles()?.filter { it.name.endsWith(".log.gz") }?.sortedByDescending { it.name }.orEmpty()

    private fun marksOf(log: File) = File(log.parentFile, log.name.removeSuffix(".log.gz") + ".marks")

    /** One file to share: can.log.gz as it is, plus session.marks if marks were made (same names as in a .ev80 bundle). */
    fun zip(log: File, out: File): File {
        out.parentFile?.mkdirs()
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            z.setLevel(Deflater.NO_COMPRESSION)          // already gzip
            z.putNextEntry(ZipEntry("can.log.gz")); log.inputStream().use { it.copyTo(z) }; z.closeEntry()
            z.setLevel(Deflater.DEFAULT_COMPRESSION)
            marksOf(log).takeIf { it.exists() }?.let { m -> z.putNextEntry(ZipEntry("session.marks")); m.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
        return out
    }

    fun delete(log: File) { log.delete(); marksOf(log).delete() }
}

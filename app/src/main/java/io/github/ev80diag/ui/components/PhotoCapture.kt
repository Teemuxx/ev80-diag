package io.github.ev80diag.ui.components

import android.content.Context
import java.io.File

/** Mark photos: where the files live and when a camera result counts. */
object PhotoCapture {
    fun dir(ctx: Context) = File(ctx.filesDir, "photos").apply { mkdirs() }

    /** The camera app writes into this; it is shrunk into [finalFile] and then deleted. */
    fun tempFile(ctx: Context, tsMs: Long) = File(dir(ctx), "tmp_$tsMs.jpg")
    fun finalFile(ctx: Context, tsMs: Long) = File(dir(ctx), "m_$tsMs.jpg")

    /** The captured [file], or null when the camera was cancelled or left nothing (no empty photo ever gets attached to a mark). */
    fun decide(captureOk: Boolean, file: File): File? = file.takeIf { captureOk && it.isFile && it.length() > 0 }
}

/**
 * The photo of a mark being written: at most one kept file. While a shot is being shrunk ([busy]) the dialog can't be
 * saved or cancelled, so a mark never points at a file that is replaced or deleted a moment later.
 */
data class MarkPhoto(val path: String? = null, val busy: Boolean = false) {
    val canFinish: Boolean get() = !busy
    fun shrinking() = copy(busy = true)
    /** The shot is done ([newPath], or null if it failed); returns the new state and a file to delete (the replaced photo). */
    fun shrunk(newPath: String?): Pair<MarkPhoto, String?> = if (newPath == null) copy(busy = false) to null else MarkPhoto(newPath) to path
    fun removed(): Pair<MarkPhoto, String?> = copy(path = null) to path
}

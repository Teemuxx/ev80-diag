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

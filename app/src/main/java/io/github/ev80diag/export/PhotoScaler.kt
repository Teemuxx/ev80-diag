package io.github.ev80diag.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File

/** Dash photos are shrunk before they are stored: a phone camera's 4000×3000 would make every backup huge. */
object PhotoScaler {
    const val MAX_SIDE = 1600

    /** [w]×[h] scaled down so the longer side is at most [maxSide]; never enlarged. */
    fun targetSize(w: Int, h: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int> {
        val longer = maxOf(w, h)
        if (longer <= maxSide) return w to h
        val f = maxSide.toDouble() / longer
        return Math.round(w * f).toInt() to Math.round(h * f).toInt()
    }

    /** Writes a shrunk, upright JPEG (quality 85) of [src] to [dst]; false if [src] can't be decoded. */
    fun shrink(src: File, dst: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        val (tw, _) = targetSize(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= tw) sample *= 2
        val bmp = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
        val degrees = when (runCatching { ExifInterface(src.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
        }
        val scale = tw.toFloat() / bmp.width
        val m = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        dst.parentFile?.mkdirs()
        dst.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (out !== bmp) bmp.recycle()
        out.recycle()
        return true
    }
}

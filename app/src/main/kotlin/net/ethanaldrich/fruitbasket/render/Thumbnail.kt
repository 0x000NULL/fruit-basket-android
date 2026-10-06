package net.ethanaldrich.fruitbasket.render

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/** Save-state thumbnails and covers from a core frame (iOS `Thumbnail`). */
object Thumbnail {
    /**
     * A bitmap of `width x height` RGBA8888 pixels (`ARGB_8888` is R,G,B,A in memory, so the
     * core's bytes copy straight in), optionally resized to `scaledTo` (nearest neighbour).
     */
    fun bitmap(rgba: ByteBuffer, width: Int, height: Int, scaledTo: Pair<Int, Int>? = null): Bitmap? {
        if (width <= 0 || height <= 0 || rgba.remaining() < width * height * 4) return null
        val bmp = createBitmap(width, height)
        bmp.copyPixelsFromBuffer(rgba.duplicate())
        val (w, h) = scaledTo ?: return bmp
        if (w == width && h == height) return bmp
        return bmp.scale(w, h, filter = false).also { if (it !== bmp) bmp.recycle() }
    }

    fun png(bitmap: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

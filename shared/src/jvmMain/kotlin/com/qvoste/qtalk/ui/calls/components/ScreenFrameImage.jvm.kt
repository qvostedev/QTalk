package com.qvoste.qtalk.ui.calls.components

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.qvoste.qtalk.voip.ScreenFrame
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import javax.swing.SwingUtilities

private const val MAX_LIVE_SCREEN_BITMAPS = 4
private val screenBitmapLock = Any()
private val liveScreenBitmaps = ArrayDeque<Bitmap>()

internal actual fun decodeScreenFrame(frame: ScreenFrame): ImageBitmap? {
    (frame.decodedBitmap as? ImageBitmap)?.let { return it }
    return runCatching {
        if (frame.isRawBgra && frame.width > 0 && frame.height > 0) {
            buildRawBgraBitmap(frame.bytes, frame.width, frame.height)
        } else {
            Image.makeFromEncoded(frame.bytes).use { it.toComposeImageBitmap() }
        }
    }.getOrNull()
}

internal fun buildRawBgraBitmap(bytes: ByteArray, width: Int, height: Int): ImageBitmap? = runCatching {
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
    val bitmap = Bitmap()
    bitmap.allocPixels(info)
    bitmap.installPixels(info, bytes, width * 4)
    bitmap.setImmutable()

    val stale = mutableListOf<Bitmap>()
    synchronized(screenBitmapLock) {
        liveScreenBitmaps.addLast(bitmap)
        while (liveScreenBitmaps.size > MAX_LIVE_SCREEN_BITMAPS) {
            stale += liveScreenBitmaps.removeFirst()
        }
    }
    if (stale.isNotEmpty()) {
        SwingUtilities.invokeLater {
            stale.forEach { runCatching { if (!it.isClosed) it.close() } }
        }
    }
    bitmap.asComposeImageBitmap()
}.getOrNull()

internal fun releaseScreenFrameBitmaps() {
    val toClose = synchronized(screenBitmapLock) {
        liveScreenBitmaps.toList().also { liveScreenBitmaps.clear() }
    }
    if (toClose.isNotEmpty()) {
        SwingUtilities.invokeLater {
            toClose.forEach { runCatching { if (!it.isClosed) it.close() } }
        }
    }
}

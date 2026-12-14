package com.qvoste.qtalk.ui.calls.components

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.qvoste.qtalk.voip.ScreenFrame
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

internal actual fun decodeScreenFrame(frame: ScreenFrame): ImageBitmap? {
    (frame.decodedBitmap as? ImageBitmap)?.let { return it }
    return runCatching {
        if (frame.isRawBgra && frame.width > 0 && frame.height > 0) {
            buildRawBgraBitmap(frame.bytes, frame.width, frame.height)
        } else {
            Image.makeFromEncoded(frame.bytes).toComposeImageBitmap()
        }
    }.getOrNull()
}

internal fun buildRawBgraBitmap(bytes: ByteArray, width: Int, height: Int): ImageBitmap? = runCatching {
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
    Image.makeRaster(info, bytes, width * 4).toComposeImageBitmap()
}.getOrNull()

package com.qvoste.qtalk.ui.calls.components

import com.qvoste.qtalk.voip.RingtoneInfo
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javazoom.jl.decoder.Bitstream
import javazoom.jl.decoder.Decoder
import javazoom.jl.decoder.SampleBuffer
import java.io.BufferedInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import javax.imageio.ImageIO
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val MAX_AVATAR_BYTES = 20_000_000L
private const val MAX_RINGTONE_FILE_BYTES = 50_000_000L
private const val MAX_IMAGE_DIMENSION = 8192
private const val MAX_IMAGE_PIXELS = 32_000_000L
private const val AVATAR_SIZE = 512
private const val RINGTONE_SAMPLE_RATE = 16000
private const val MAX_RINGTONE_SECONDS = 60
private const val MAX_RINGTONE_SAMPLES = RINGTONE_SAMPLE_RATE * MAX_RINGTONE_SECONDS

internal fun localMediaDirectory(): Path = Path.of(System.getProperty("user.home"), ".qtalk", "media")

internal actual suspend fun importLocalMedia(avatar: Boolean): String? {
    val source = suspendCancellableCoroutine<Path?> { continuation ->
        EventQueue.invokeLater {
            val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow as? Frame
            val title = if (avatar) "Выберите аватар (PNG, JPEG)" else "Выберите рингтон (WAV, MP3)"
            val dialog = FileDialog(owner, title, FileDialog.LOAD)
            continuation.invokeOnCancellation { EventQueue.invokeLater { dialog.dispose() } }
            try {
                if (continuation.isActive) dialog.isVisible = true
                if (continuation.isActive) {
                    continuation.resume(dialog.file?.let { Path.of(dialog.directory, it) })
                }
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
            } finally {
                dialog.dispose()
            }
        }
    } ?: return null
    return importLocalMediaFile(source, avatar)
}

internal suspend fun importLocalMediaFile(
    source: Path,
    avatar: Boolean,
    storage: Path = localMediaDirectory()
): String = withContext(Dispatchers.IO) {
    require(Files.isRegularFile(source)) { "Выберите файл" }
    val maxBytes = if (avatar) MAX_AVATAR_BYTES else MAX_RINGTONE_FILE_BYTES
    require(Files.size(source) in 1..maxBytes) {
        if (avatar) "Размер файла должен быть не больше 20 МБ" else "Размер файла должен быть не больше 50 МБ"
    }

    val directory = Files.createDirectories(storage.resolve(if (avatar) "avatars" else "ringtones"))
    val filename = UUID.randomUUID().toString() + if (avatar) ".png" else ".wav"
    val destination = directory.resolve(filename)
    val labelFile = destination.resolveSibling("$filename.name")
    try {
        if (avatar) {
            writeAvatar(source, destination)
            kotlin.coroutines.coroutineContext.ensureActive()
            destination.toUri().toString()
        } else {
            writeRingtone(source, destination)
            val label = source.fileName.toString().substringBeforeLast('.').take(100)
            Files.writeString(labelFile, label)
            kotlin.coroutines.coroutineContext.ensureActive()
            "custom-" + filename.removeSuffix(".wav")
        }
    } catch (error: Exception) {
        runCatching { Files.deleteIfExists(destination) }
        runCatching { Files.deleteIfExists(labelFile) }
        throw error
    }
}

private fun writeAvatar(source: Path, destination: Path) {
    ImageIO.createImageInputStream(source.toFile()).use { stream ->
        val reader = ImageIO.getImageReaders(stream).asSequence().firstOrNull()
            ?: error("Неподдерживаемый формат изображения")
        try {
            reader.input = stream
            val width = reader.getWidth(0)
            val height = reader.getHeight(0)
            require(width in 1..MAX_IMAGE_DIMENSION && height in 1..MAX_IMAGE_DIMENSION &&
                width.toLong() * height <= MAX_IMAGE_PIXELS) { "Слишком большое изображение" }

            val image = reader.read(0)
            val side = minOf(width, height)
            val left = (width - side) / 2
            val top = (height - side) / 2
            val result = BufferedImage(AVATAR_SIZE, AVATAR_SIZE, BufferedImage.TYPE_INT_ARGB)
            val graphics = result.createGraphics()
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                graphics.drawImage(image, 0, 0, AVATAR_SIZE, AVATAR_SIZE, left, top, left + side, top + side, null)
            } finally {
                graphics.dispose()
            }
            check(ImageIO.write(result, "png", destination.toFile()))
        } finally {
            reader.dispose()
        }
    }
}

private fun writeRingtone(source: Path, destination: Path) {
    val isMp3 = source.fileName.toString().endsWith(".mp3", ignoreCase = true)
    val mono16k = if (isMp3) {
        decodeMp3ToMono16k(source)
    } else {
        runCatching { decodeAudioSystemToMono16k(source) }
            .getOrElse { decodeMp3ToMono16k(source) }
    }
    require(mono16k.isNotEmpty()) { "Не удалось декодировать аудиофайл" }

    val pcmBytes = ByteArray(mono16k.size * 2)
    for (i in mono16k.indices) {
        val sample = mono16k[i].toInt()
        pcmBytes[i * 2] = (sample and 0xFF).toByte()
        pcmBytes[i * 2 + 1] = ((sample ushr 8) and 0xFF).toByte()
    }
    val format = AudioFormat(RINGTONE_SAMPLE_RATE.toFloat(), 16, 1, true, false)
    AudioInputStream(pcmBytes.inputStream(), format, mono16k.size.toLong()).use {
        AudioSystem.write(it, AudioFileFormat.Type.WAVE, destination.toFile())
    }
}

private fun decodeMp3ToMono16k(source: Path): ShortArray {
    BufferedInputStream(Files.newInputStream(source), 64 * 1024).use { input ->
        val bitstream = Bitstream(input)
        val decoder = Decoder()
        val out = ShortArray(MAX_RINGTONE_SAMPLES)
        var outPos = 0
        var srcRate = 0
        var resamplerPhase = 0.0
        var prevSample = 0f
        var hasPrev = false

        try {
            while (outPos < MAX_RINGTONE_SAMPLES) {
                val header = bitstream.readFrame() ?: break
                try {
                    val sampleBuffer = decoder.decodeFrame(header, bitstream) as? SampleBuffer ?: continue
                    val channels = sampleBuffer.channelCount.coerceAtLeast(1)
                    val rate = sampleBuffer.sampleFrequency
                    if (rate <= 0) continue
                    if (srcRate == 0) srcRate = rate
                    val raw = sampleBuffer.buffer
                    val rawLen = sampleBuffer.bufferLength
                    val frameCount = rawLen / channels
                    if (frameCount <= 0) continue

                    val step = srcRate.toDouble() / RINGTONE_SAMPLE_RATE.toDouble()
                    var f = 0
                    while (f < frameCount && outPos < MAX_RINGTONE_SAMPLES) {
                        var sum = 0
                        for (c in 0 until channels) {
                            sum += raw[f * channels + c].toInt()
                        }
                        val curr = (sum / channels).toFloat()
                        if (!hasPrev) {
                            prevSample = curr
                            hasPrev = true
                        }
                        while (resamplerPhase < 1.0 && outPos < MAX_RINGTONE_SAMPLES) {
                            val interp = prevSample + (curr - prevSample) * resamplerPhase.toFloat()
                            out[outPos++] = interp.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                            resamplerPhase += step
                        }
                        resamplerPhase -= 1.0
                        prevSample = curr
                        f++
                    }
                } finally {
                    bitstream.closeFrame()
                }
            }
        } finally {
            runCatching { bitstream.close() }
        }
        return if (outPos == out.size) out else out.copyOf(outPos)
    }
}

private fun decodeAudioSystemToMono16k(source: Path): ShortArray {
    AudioSystem.getAudioInputStream(source.toFile()).use { audio ->
        val sourceFormat = audio.format
        val srcRate = sourceFormat.sampleRate.takeIf { it > 0f } ?: RINGTONE_SAMPLE_RATE.toFloat()
        val channels = sourceFormat.channels.takeIf { it > 0 } ?: 1
        val decodedFormat = AudioFormat(
            AudioFormat.Encoding.PCM_SIGNED,
            srcRate,
            16,
            channels,
            channels * 2,
            srcRate,
            false
        )
        AudioSystem.getAudioInputStream(decodedFormat, audio).use { decoded ->
            val maxSourceFrames = ((MAX_RINGTONE_SECONDS.toDouble() * srcRate.toDouble()) + 1024).toLong()
            val frameBytes = channels * 2
            val chunk = ByteArray(frameBytes * 2048)
            val out = ShortArray(MAX_RINGTONE_SAMPLES)
            var outPos = 0
            var totalSrcFrames = 0L
            val step = srcRate.toDouble() / RINGTONE_SAMPLE_RATE.toDouble()
            var resamplerPhase = 0.0
            var prevSample = 0f
            var hasPrev = false

            while (outPos < MAX_RINGTONE_SAMPLES && totalSrcFrames < maxSourceFrames) {
                val read = decoded.read(chunk, 0, chunk.size)
                if (read <= 0) break
                val frames = read / frameBytes
                for (f in 0 until frames) {
                    if (outPos >= MAX_RINGTONE_SAMPLES) break
                    var sum = 0
                    val base = f * frameBytes
                    for (c in 0 until channels) {
                        val lo = chunk[base + c * 2].toInt() and 0xFF
                        val hi = chunk[base + c * 2 + 1].toInt()
                        val sample = (hi shl 8) or lo
                        sum += sample
                    }
                    val curr = (sum / channels).toFloat()
                    if (!hasPrev) {
                        prevSample = curr
                        hasPrev = true
                    }
                    while (resamplerPhase < 1.0 && outPos < MAX_RINGTONE_SAMPLES) {
                        val interp = prevSample + (curr - prevSample) * resamplerPhase.toFloat()
                        out[outPos++] = interp.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        resamplerPhase += step
                    }
                    resamplerPhase -= 1.0
                    prevSample = curr
                    totalSrcFrames++
                }
            }
            return if (outPos == out.size) out else out.copyOf(outPos)
        }
    }
}

internal actual fun customRingtones(): List<RingtoneInfo> {
    val directory = localMediaDirectory().resolve("ringtones")
    if (!Files.isDirectory(directory)) return emptyList()
    return Files.list(directory).use { paths ->
        paths.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".wav") }
            .sorted()
            .map { path ->
                val filename = path.fileName.toString()
                val label = runCatching {
                    Files.readString(path.resolveSibling("$filename.name")).take(100)
                }.getOrDefault("Свой рингтон")
                RingtoneInfo("custom-" + filename.removeSuffix(".wav"), label)
            }.toList()
    }
}

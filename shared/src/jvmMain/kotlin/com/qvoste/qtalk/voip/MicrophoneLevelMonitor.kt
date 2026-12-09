package com.qvoste.qtalk.voip

import java.util.logging.Logger
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.TargetDataLine
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Уровень с устройства захвата по умолчанию, независимо от Linphone.
 */
internal class MicrophoneLevelMonitor(private val scope: CoroutineScope) {
    private val logger = Logger.getLogger(MicrophoneLevelMonitor::class.java.name)
    private val format = AudioFormat(16_000f, 16, 1, true, false)
    val level = MutableStateFlow(0f)
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            var line: TargetDataLine? = null
            try {
                val info = DataLine.Info(TargetDataLine::class.java, format)
                line = (AudioSystem.getLine(info) as TargetDataLine).also {
                    it.open(format)
                    it.start()
                }
                val buffer = ByteArray(3200)
                while (isActive) {
                    val read = line.read(buffer, 0, buffer.size)
                    if (read <= 0) continue
                    var sum = 0.0
                    var count = 0
                    var index = 0
                    while (index + 1 < read) {
                        val sample = ((buffer[index].toInt() and 0xFF) or
                            (buffer[index + 1].toInt() shl 8)).toShort().toInt()
                        sum += sample.toDouble() * sample.toDouble()
                        count++
                        index += 2
                    }
                    if (count == 0) continue
                    val mapped = (sqrt(sum / count) / 32768.0 * 4.0).toFloat().coerceIn(0f, 1f)
                    val previous = level.value
                    level.value = if (mapped > previous) mapped else max(0f, previous - 0.08f)
                }
            } catch (error: Exception) {
                logger.warning("Microphone test unavailable: ${error.message}")
                level.value = 0f
            } finally {
                runCatching { line?.stop() }
                runCatching { line?.close() }
                level.value = 0f
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        level.value = 0f
    }
}

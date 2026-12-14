package com.qvoste.qtalk.voip

import com.qvoste.qtalk.support.AppLog
import com.qvoste.qtalk.ui.calls.components.buildRawBgraBitmap
import java.awt.GraphicsEnvironment
import java.io.BufferedReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal object FfmpegScreenShare {
    val MAGIC_TS = byteArrayOf('Q'.code.toByte(), 'T'.code.toByte(), 'S'.code.toByte(), '2'.code.toByte())
    const val TARGET_FPS = 60
    const val MAX_WIDTH = 1600
    private const val PREVIEW_MAX_WIDTH = 640
    private const val PREVIEW_FPS = 15
    private val frameCounter = AtomicLong(1L)

    internal data class StreamDimensions(val width: Int, val height: Int)

    internal fun computeTargetDimensions(screenWidth: Int, screenHeight: Int, maxWidth: Int = MAX_WIDTH): StreamDimensions {
        val scale = min(1.0, maxWidth.toDouble() / screenWidth.coerceAtLeast(2))
        val w = ((screenWidth * scale).toInt() / 2 * 2).coerceAtLeast(320)
        val h = ((screenHeight * scale).toInt() / 2 * 2).coerceAtLeast(180)
        return StreamDimensions(w, h)
    }

    internal fun buildCaptureCommand(
        ffmpegPath: String,
        useDdaGrab: Boolean,
        width: Int,
        height: Int,
        fps: Int,
        encoder: String
    ): List<String> {
        val cmd = mutableListOf(ffmpegPath, "-hide_banner", "-loglevel", "warning")
        if (useDdaGrab) {
            cmd += listOf(
                "-filter_complex",
                "ddagrab=framerate=$fps:draw_mouse=1:dup_frames=1,hwdownload,format=bgra,scale=$width:$height:flags=fast_bilinear,format=nv12"
            )
        } else {
            cmd += listOf(
                "-f", "gdigrab",
                "-framerate", fps.toString(),
                "-draw_mouse", "1",
                "-i", "desktop",
                "-vf", "scale=$width:$height:flags=fast_bilinear,format=nv12"
            )
        }
        cmd += encoderArgs(encoder, fps)
        cmd += listOf(
            "-f", "mpegts",
            "-mpegts_flags", "+resend_headers",
            "-flush_packets", "1",
            "pipe:1"
        )
        return cmd
    }

    internal fun encoderArgs(encoder: String, fps: Int): List<String> {
        val gop = (fps / 2).coerceAtLeast(15).toString()
        return when (encoder) {
            "h264_nvenc" -> listOf(
                "-c:v", "h264_nvenc",
                "-preset", "p1",
                "-tune", "ull",
                "-rc", "cbr",
                "-b:v", "6M",
                "-maxrate", "8M",
                "-bufsize", "1500k",
                "-g", gop,
                "-bf", "0"
            )
            "h264_qsv" -> listOf(
                "-c:v", "h264_qsv",
                "-preset", "veryfast",
                "-b:v", "6M",
                "-maxrate", "8M",
                "-bufsize", "1500k",
                "-g", gop,
                "-bf", "0"
            )
            "h264_mf" -> listOf(
                "-c:v", "h264_mf",
                "-rate_control", "cbr",
                "-b:v", "6M",
                "-g", gop,
                "-bf", "0",
                "-scenario", "live_streaming"
            )
            "libx264" -> listOf(
                "-c:v", "libx264",
                "-preset", "ultrafast",
                "-tune", "zerolatency",
                "-b:v", "5M",
                "-maxrate", "6M",
                "-bufsize", "1500k",
                "-g", gop,
                "-bf", "0"
            )
            else -> listOf(
                "-c:v", "libopenh264",
                "-b:v", "5M",
                "-g", gop,
                "-allow_skip_frames", "1"
            )
        }
    }

    internal fun buildLinuxWaylandCaptureCommand(
        wfRecorderPath: String,
        width: Int,
        height: Int,
        fps: Int
    ): List<String> {
        val gop = (fps / 2).coerceAtLeast(15).toString()
        return listOf(
            wfRecorderPath,
            "-D",
            "-r", fps.toString(),
            "-c", "libx264",
            "-p", "preset=ultrafast",
            "-p", "tune=zerolatency",
            "-p", "crf=24",
            "-p", "x264-params=vbv-maxrate=4500:vbv-bufsize=1000:keyint=$gop:min-keyint=$gop:scenecut=0:repeat-headers=1",
            "-b", "0",
            "-x", "yuv420p",
            "-F", "scale=$width:$height:flags=fast_bilinear",
            "-m", "mpegts",
            "-f", "pipe:1"
        )
    }

    internal fun buildLinuxX11CaptureCommand(
        ffmpegPath: String,
        display: String,
        width: Int,
        height: Int,
        fps: Int,
        encoder: String
    ): List<String> {
        val cmd = mutableListOf(
            ffmpegPath, "-hide_banner", "-loglevel", "warning",
            "-f", "x11grab",
            "-framerate", fps.toString(),
            "-draw_mouse", "1",
            "-i", display.ifBlank { ":0.0" },
            "-vf", "scale=$width:$height:flags=fast_bilinear,format=yuv420p"
        )
        cmd += encoderArgs(encoder, fps)
        cmd += listOf(
            "-f", "mpegts",
            "-mpegts_flags", "+resend_headers",
            "-flush_packets", "1",
            "pipe:1"
        )
        return cmd
    }

    private fun findExecutableOnPath(fileName: String): String? {
        val pathEnv = System.getenv("PATH") ?: return null
        for (entry in pathEnv.split(java.io.File.pathSeparatorChar)) {
            if (entry.isBlank()) continue
            val file = java.io.File(entry, fileName)
            if (file.isFile && file.canExecute()) return file.absolutePath
        }
        return null
    }

    internal fun buildDecodeCommand(
        ffmpegPath: String,
        outputWidth: Int? = null,
        outputHeight: Int? = null,
        maxFps: Int? = null
    ): List<String> {
        val cmd = mutableListOf(
            ffmpegPath,
            "-hide_banner", "-loglevel", "warning",
            "-threads", "2",
            "-thread_type", "slice",
            "-fflags", "+discardcorrupt",
            "-flags", "low_delay",
            "-flags2", "fast",
            "-probesize", "524288",
            "-analyzeduration", "500000",
            "-f", "mpegts",
            "-i", "pipe:0"
        )
        val filters = buildList {
            if (maxFps != null) add("fps=$maxFps")
            if (outputWidth != null && outputHeight != null) {
                add("scale=$outputWidth:$outputHeight:flags=fast_bilinear")
            }
        }
        if (filters.isNotEmpty()) {
            cmd += listOf("-vf", filters.joinToString(","))
        }
        if (maxFps == null) {
            cmd += listOf("-fps_mode", "passthrough")
        }
        cmd += listOf(
            "-f", "rawvideo",
            "-pix_fmt", "bgra",
            "-flush_packets", "1",
            "pipe:1"
        )
        return cmd
    }

    /**
     * Tracks 188-byte MPEG-TS packets so every newly connected viewer starts cleanly on a
     * PAT + PMT + keyframe (IDR/SPS) boundary instead of mid-GOP garbage.
     */
    internal class MpegTsGopBuffer(private val maxGopBytes: Int = 1_500_000) {
        private val carry = ByteArray(TS_PACKET_SIZE)
        private var carryLen = 0
        private var lastPat: ByteArray? = null
        private var lastPmt: ByteArray? = null
        private var pmtPid: Int = 0x1000
        private val gop = java.io.ByteArrayOutputStream(256 * 1024)
        private var hasKeyframe = false

        @Synchronized
        fun feed(data: ByteArray, length: Int = data.size) {
            var offset = 0
            while (offset < length) {
                if (carryLen > 0) {
                    val need = TS_PACKET_SIZE - carryLen
                    val copy = min(need, length - offset)
                    System.arraycopy(data, offset, carry, carryLen, copy)
                    carryLen += copy
                    offset += copy
                    if (carryLen == TS_PACKET_SIZE) {
                        carryLen = 0
                        if (carry[0] == TS_SYNC_BYTE) {
                            processPacket(carry, 0)
                        } else {
                            // Resync inside carry buffer if alignment drifted.
                            val sync = findSyncByte(carry, 1, TS_PACKET_SIZE)
                            if (sync >= 0) {
                                val rem = TS_PACKET_SIZE - sync
                                System.arraycopy(carry, sync, carry, 0, rem)
                                carryLen = rem
                            }
                        }
                    }
                    continue
                }

                if (data[offset] != TS_SYNC_BYTE) {
                    val sync = findSyncByte(data, offset + 1, length)
                    if (sync < 0) return
                    offset = sync
                }

                if (length - offset >= TS_PACKET_SIZE) {
                    processPacket(data, offset)
                    offset += TS_PACKET_SIZE
                } else {
                    carryLen = length - offset
                    System.arraycopy(data, offset, carry, 0, carryLen)
                    return
                }
            }
        }

        private fun processPacket(buf: ByteArray, off: Int) {
            val pid = ((buf[off + 1].toInt() and 0x1F) shl 8) or (buf[off + 2].toInt() and 0xFF)
            val pusi = (buf[off + 1].toInt() and 0x40) != 0
            val afc = (buf[off + 3].toInt() ushr 4) and 0x03

            if (pid == 0x0000) {
                lastPat = buf.copyOfRange(off, off + TS_PACKET_SIZE)
                extractPmtPidFromPat(buf, off, pusi, afc)?.let { pmtPid = it }
                if (hasKeyframe && gop.size() + TS_PACKET_SIZE <= maxGopBytes) {
                    gop.write(buf, off, TS_PACKET_SIZE)
                }
                return
            }

            if (pid == pmtPid) {
                lastPmt = buf.copyOfRange(off, off + TS_PACKET_SIZE)
                if (hasKeyframe && gop.size() + TS_PACKET_SIZE <= maxGopBytes) {
                    gop.write(buf, off, TS_PACKET_SIZE)
                }
                return
            }

            if (isKeyframeStart(buf, off, pusi, afc)) {
                gop.reset()
                lastPat?.let { gop.write(it) }
                lastPmt?.let { gop.write(it) }
                gop.write(buf, off, TS_PACKET_SIZE)
                hasKeyframe = true
            } else if (hasKeyframe && gop.size() + TS_PACKET_SIZE <= maxGopBytes) {
                gop.write(buf, off, TS_PACKET_SIZE)
            }
        }

        @Synchronized
        fun snapshotForNewViewer(): ByteArray? {
            if (!hasKeyframe || gop.size() == 0) return null
            return gop.toByteArray()
        }

        @Synchronized
        fun reset() {
            carryLen = 0
            lastPat = null
            lastPmt = null
            pmtPid = 0x1000
            gop.reset()
            hasKeyframe = false
        }

        private fun findSyncByte(buf: ByteArray, start: Int, end: Int): Int {
            for (i in start until end) {
                if (buf[i] == TS_SYNC_BYTE) return i
            }
            return -1
        }

        private fun extractPmtPidFromPat(buf: ByteArray, off: Int, pusi: Boolean, afc: Int): Int? {
            if (!pusi || (afc and 0x01) == 0) return null
            var pos = off + 4
            if ((afc and 0x02) != 0) {
                val adaptLen = buf[pos].toInt() and 0xFF
                pos += 1 + adaptLen
            }
            if (pos >= off + TS_PACKET_SIZE) return null
            val pointerField = buf[pos].toInt() and 0xFF
            pos += 1 + pointerField
            // PAT header is 8 bytes before the program loop; table_id must be 0x00.
            if (pos + 12 > off + TS_PACKET_SIZE) return null
            if (buf[pos].toInt() != 0x00) return null
            val sectionLen = ((buf[pos + 1].toInt() and 0x0F) shl 8) or (buf[pos + 2].toInt() and 0xFF)
            val loopEnd = min(off + TS_PACKET_SIZE, pos + 3 + sectionLen - 4)
            var entry = pos + 8
            while (entry + 4 <= loopEnd) {
                val programNum = ((buf[entry].toInt() and 0xFF) shl 8) or (buf[entry + 1].toInt() and 0xFF)
                val pid = ((buf[entry + 2].toInt() and 0x1F) shl 8) or (buf[entry + 3].toInt() and 0xFF)
                if (programNum != 0 && pid != 0) return pid
                entry += 4
            }
            return null
        }

        private fun isKeyframeStart(buf: ByteArray, off: Int, pusi: Boolean, afc: Int): Boolean {
            if ((afc and 0x02) != 0) {
                val adaptLen = buf[off + 4].toInt() and 0xFF
                if (adaptLen > 0 && (buf[off + 5].toInt() and 0x40) != 0) {
                    return true
                }
            }
            if (!pusi || (afc and 0x01) == 0) return false
            var pos = off + 4
            if ((afc and 0x02) != 0) {
                pos += 1 + (buf[pos].toInt() and 0xFF)
            }
            val end = off + TS_PACKET_SIZE - 4
            while (pos < end) {
                if (buf[pos].toInt() == 0 && buf[pos + 1].toInt() == 0) {
                    val nalPos = when {
                        buf[pos + 2].toInt() == 1 -> pos + 3
                        buf[pos + 2].toInt() == 0 && buf[pos + 3].toInt() == 1 -> pos + 4
                        else -> -1
                    }
                    if (nalPos in (pos + 3) until (off + TS_PACKET_SIZE)) {
                        val nalType = buf[nalPos].toInt() and 0x1F
                        // SPS (7) or IDR slice (5)
                        if (nalType == 7 || nalType == 5) return true
                    }
                }
                pos++
            }
            return false
        }

        companion object {
            const val TS_PACKET_SIZE = 188
            private const val TS_SYNC_BYTE: Byte = 0x47
        }
    }

    private fun drainStderrToLog(scope: CoroutineScope, tag: String, stream: InputStream) {
        scope.launch(Dispatchers.IO) {
            var loggedLines = 0
            runCatching {
                BufferedReader(InputStreamReader(stream)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isBlank()) continue
                        if (loggedLines < 12) {
                            AppLog.warn("event=$tag msg=${line.take(240)}")
                            loggedLines++
                        }
                    }
                }
            }
        }
    }

    private class ViewerSink(
        val socket: Socket,
        val queue: ArrayBlockingQueue<ByteArray> = ArrayBlockingQueue(512)
    ) {
        @Volatile var closed = false
        val drops = AtomicInteger(0)

        fun offer(chunk: ByteArray) {
            if (closed) return
            if (!queue.offer(chunk)) {
                drops.incrementAndGet()
                AppLog.warn("event=screen_share_viewer_stalled_dropped remote=${socket.inetAddress.hostAddress}")
                // Close stalled viewer so it reconnects cleanly at the next keyframe
                // instead of corrupting MPEG-TS packet alignment mid-stream.
                close()
            }
        }

        fun close() {
            closed = true
            queue.clear()
            runCatching { socket.close() }
        }
    }

    internal class HostSession(
        private val scope: CoroutineScope,
        private val ffmpegPath: String,
        private val encoder: String,
        private val ownNumber: String,
        private val onLocalPreviewFrame: (ScreenFrame) -> Unit
    ) : AutoCloseable {
        val server = ServerSocket(0)
        val port: Int get() = server.localPort

        private val dims = resolveScreenDimensions()
        private val previewDims = computeTargetDimensions(dims.width, dims.height, PREVIEW_MAX_WIDTH)
        private val broadcastLock = Any()
        private val gopBuffer = MpegTsGopBuffer()
        private val viewers = CopyOnWriteArrayList<ViewerSink>()
        private val previewQueue = ArrayBlockingQueue<ByteArray>(128)
        private val encodedBytes = AtomicLong(0L)
        private val previewFrames = AtomicInteger(0)
        private val previewDrops = AtomicInteger(0)
        @Volatile private var closed = false
        @Volatile private var encodeProcess: Process? = null
        @Volatile private var previewProcess: Process? = null
        private var acceptJob: Job? = null
        private var captureJob: Job? = null
        private var statsJob: Job? = null
        private var previewPumpJob: Job? = null
        private var previewReadJob: Job? = null

        private fun resolveScreenDimensions(): StreamDimensions {
            val gc = runCatching {
                GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
            }.getOrNull()
            val logicalW = gc?.bounds?.width ?: 1920
            val logicalH = gc?.bounds?.height ?: 1080
            val scaleX = gc?.defaultTransform?.scaleX ?: 1.0
            val scaleY = gc?.defaultTransform?.scaleY ?: 1.0
            val physW = (logicalW * scaleX).toInt()
            val physH = (logicalH * scaleY).toInt()
            return computeTargetDimensions(physW, physH, MAX_WIDTH)
        }

        fun start() {
            AppLog.info(
                "event=screen_share_host_start encoder=$encoder dims=${dims.width}x${dims.height} " +
                    "previewDims=${previewDims.width}x${previewDims.height} fps=$TARGET_FPS port=$port"
            )
            acceptJob = scope.launch(Dispatchers.IO) { acceptLoop() }
            captureJob = scope.launch(Dispatchers.IO) { captureAndBroadcastLoop() }
            statsJob = scope.launch(Dispatchers.IO) { hostStatsLoop() }
        }

        private suspend fun hostStatsLoop() {
            while (scope.isActive && !closed) {
                delay(2_000)
                if (closed) break
                val kbps = encodedBytes.getAndSet(0L) * 8 / 2_000
                val pFps = previewFrames.getAndSet(0) / 2
                val pDrops = previewDrops.getAndSet(0)
                val vDrops = viewers.sumOf { it.drops.getAndSet(0) }
                AppLog.info(
                    "event=screen_share_host_stats encoder=$encoder kbps=$kbps viewers=${viewers.size} " +
                        "viewerDrops=$vDrops previewFps=$pFps previewDrops=$pDrops"
                )
            }
        }

        private suspend fun acceptLoop() {
            while (scope.isActive && !closed && !server.isClosed) {
                try {
                    val client = server.accept()
                    client.tcpNoDelay = true
                    client.sendBufferSize = 256 * 1024
                    client.soTimeout = 5_000
                    val out = DataOutputStream(client.getOutputStream())
                    out.write(MAGIC_TS)
                    out.writeInt(dims.width)
                    out.writeInt(dims.height)
                    out.writeInt(TARGET_FPS)
                    out.flush()
                    val sink = ViewerSink(client)
                    val bootstrapBytes = synchronized(broadcastLock) {
                        val snapshot = gopBuffer.snapshotForNewViewer()
                        if (snapshot != null) {
                            // Queue the latest PAT + PMT + IDR GOP first so the viewer probes
                            // and decodes cleanly from byte 0 with no mid-GOP packet loss.
                            var pos = 0
                            while (pos < snapshot.size) {
                                val end = min(pos + 16_384, snapshot.size)
                                sink.offer(snapshot.copyOfRange(pos, end))
                                pos = end
                            }
                        }
                        if (!sink.closed) {
                            viewers.add(sink)
                        }
                        snapshot?.size ?: 0
                    }
                    if (sink.closed) continue
                    AppLog.info(
                        "event=screen_share_viewer_connected remote=${client.inetAddress.hostAddress} " +
                            "viewers=${viewers.size} bootstrapBytes=$bootstrapBytes"
                    )
                    scope.launch(Dispatchers.IO) {
                        try {
                            while (isActive && !closed && !sink.closed) {
                                val chunk = sink.queue.take()
                                out.write(chunk)
                                out.flush()
                            }
                        } catch (error: Exception) {
                            AppLog.info("event=screen_share_viewer_disconnected reason=${error.javaClass.simpleName}")
                        } finally {
                            viewers.remove(sink)
                            sink.close()
                        }
                    }
                } catch (_: Exception) {
                    if (closed || server.isClosed) break
                }
            }
        }

        private suspend fun captureAndBroadcastLoop() {
            val isWindows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
            val attempts: List<Pair<String, List<String>>> = if (isWindows) {
                listOf(
                    "ddagrab" to buildCaptureCommand(ffmpegPath, true, dims.width, dims.height, TARGET_FPS, encoder),
                    "gdigrab" to buildCaptureCommand(ffmpegPath, false, dims.width, dims.height, TARGET_FPS, encoder)
                )
            } else {
                buildList {
                    val isWayland = !System.getenv("WAYLAND_DISPLAY").isNullOrBlank()
                    val wfRecorder = if (isWayland) findExecutableOnPath("wf-recorder") else null
                    if (wfRecorder != null) {
                        add("wf-recorder" to buildLinuxWaylandCaptureCommand(wfRecorder, dims.width, dims.height, TARGET_FPS))
                    }
                    val display = System.getenv("DISPLAY").orEmpty().ifBlank { ":0.0" }
                    add("x11grab" to buildLinuxX11CaptureCommand(ffmpegPath, display, dims.width, dims.height, TARGET_FPS, encoder))
                }
            }
            for ((mode, cmd) in attempts) {
                if (closed || !scope.isActive) return
                AppLog.info("event=screen_share_capture_try mode=$mode encoder=$encoder dims=${dims.width}x${dims.height}")
                val producedData = runCaptureAttempt(mode, cmd)
                if (producedData || closed) return
                AppLog.warn("event=screen_share_capture_fallback failedMode=$mode")
            }
            AppLog.warn("event=screen_share_capture_failed reason=all_modes_failed")
        }

        private fun runCaptureAttempt(mode: String, cmd: List<String>): Boolean {
            val process = runCatching { ProcessBuilder(cmd).start() }.getOrNull() ?: return false
            encodeProcess = process
            drainStderrToLog(scope, "ffmpeg_enc_$mode", process.errorStream)

            startLocalPreviewDecoder()

            // 188 * 24 = 4512 bytes: exact multiple of MPEG-TS packet size for low-latency flush.
            val buffer = ByteArray(4_512)
            var gotAnyBytes = false
            synchronized(broadcastLock) { gopBuffer.reset() }
            try {
                val input = process.inputStream
                while (!closed) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    gotAnyBytes = true
                    encodedBytes.addAndGet(read.toLong())
                    val chunk = buffer.copyOf(read)
                    if (!previewQueue.offer(chunk)) {
                        previewDrops.incrementAndGet()
                        previewQueue.clear()
                        previewQueue.offer(chunk)
                    }
                    synchronized(broadcastLock) {
                        gopBuffer.feed(chunk, chunk.size)
                        for (sink in viewers) {
                            sink.offer(chunk)
                        }
                    }
                }
            } catch (error: Exception) {
                AppLog.warn("event=screen_share_capture_error type=${error.javaClass.simpleName}")
            } finally {
                stopLocalPreviewDecoder()
                runCatching { process.destroyForcibly() }
            }
            return gotAnyBytes
        }

        private fun startLocalPreviewDecoder() {
            stopLocalPreviewDecoder()
            previewQueue.clear()
            val cmd = buildDecodeCommand(
                ffmpegPath = ffmpegPath,
                outputWidth = previewDims.width,
                outputHeight = previewDims.height,
                maxFps = PREVIEW_FPS
            )
            val process = runCatching { ProcessBuilder(cmd).start() }.getOrNull() ?: return
            previewProcess = process
            drainStderrToLog(scope, "ffmpeg_preview_dec", process.errorStream)
            previewPumpJob = scope.launch(Dispatchers.IO) {
                val stdin = process.outputStream
                try {
                    while (isActive && !closed) {
                        val chunk = previewQueue.take()
                        stdin.write(chunk)
                        stdin.flush()
                    }
                } catch (_: Exception) {
                    // Preview stopped.
                } finally {
                    runCatching { stdin.close() }
                }
            }
            previewReadJob = scope.launch(Dispatchers.IO) {
                readRawBgraFrames(
                    input = process.inputStream,
                    width = previewDims.width,
                    height = previewDims.height,
                    sharerNumber = ownNumber,
                    codecLabel = "HD ${TARGET_FPS} FPS · $encoder",
                    isRunning = { !closed && isActive },
                    onFrame = { frame ->
                        previewFrames.incrementAndGet()
                        onLocalPreviewFrame(frame)
                    }
                )
            }
        }

        private fun stopLocalPreviewDecoder() {
            previewPumpJob?.cancel()
            previewPumpJob = null
            previewReadJob?.cancel()
            previewReadJob = null
            previewQueue.clear()
            runCatching { previewProcess?.destroyForcibly() }
            previewProcess = null
        }

        override fun close() {
            closed = true
            AppLog.info("event=screen_share_host_stop")
            statsJob?.cancel()
            acceptJob?.cancel()
            captureJob?.cancel()
            stopLocalPreviewDecoder()
            runCatching { encodeProcess?.destroyForcibly() }
            for (sink in viewers) sink.close()
            viewers.clear()
            runCatching { server.close() }
        }
    }

    internal suspend fun receiveStream(
        scope: CoroutineScope,
        ip: InetAddress,
        port: Int,
        sharerNumber: String,
        ffmpegPath: String?,
        isStillWatching: () -> Boolean,
        onFrame: (ScreenFrame) -> Unit
    ) {
        while (scope.isActive && isStillWatching()) {
            var socket: Socket? = null
            var decoder: Process? = null
            var pumpJob: Job? = null
            var statsJob: Job? = null
            try {
                AppLog.info("event=screen_share_recv_connect ip=${ip.hostAddress} port=$port sharer=$sharerNumber")
                socket = Socket().apply {
                    tcpNoDelay = true
                    receiveBufferSize = 256 * 1024
                    connect(InetSocketAddress(ip, port), 3_000)
                    soTimeout = 5_000
                }
                val input = DataInputStream(socket.getInputStream())
                val firstFour = ByteArray(4)
                input.readFully(firstFour)
                if (firstFour.contentEquals(MAGIC_TS)) {
                    val width = input.readInt()
                    val height = input.readInt()
                    val fps = input.readInt()
                    AppLog.info("event=screen_share_recv_header mode=mpegts dims=${width}x${height} fps=$fps hasFfmpeg=${!ffmpegPath.isNullOrBlank()}")
                    if (width !in 160..3840 || height !in 90..2160 || ffmpegPath.isNullOrBlank()) {
                        delay(500)
                        continue
                    }
                    val recvBytes = AtomicLong(0L)
                    val decodedFrames = AtomicInteger(0)
                    val droppedRenderFrames = AtomicInteger(0)
                    val lastFrameNanos = AtomicLong(System.nanoTime())
                    val streamEnded = AtomicBoolean(false)
                    decoder = ProcessBuilder(
                        buildDecodeCommand(
                            ffmpegPath = ffmpegPath,
                            outputWidth = width,
                            outputHeight = height
                        )
                    ).start()
                    val activeDecoder = decoder
                    val activeSocket = socket
                    drainStderrToLog(scope, "ffmpeg_viewer_dec", activeDecoder.errorStream)
                    val decoderStdin: OutputStream = activeDecoder.outputStream
                    statsJob = scope.launch(Dispatchers.IO) {
                        while (isActive && isStillWatching() && !streamEnded.get()) {
                            delay(2_000)
                            if (streamEnded.get()) break
                            val kbps = recvBytes.getAndSet(0L) * 8 / 2_000
                            val dFps = decodedFrames.getAndSet(0) / 2
                            val rDrops = droppedRenderFrames.getAndSet(0)
                            val stalledMs = (System.nanoTime() - lastFrameNanos.get()) / 1_000_000L
                            AppLog.info(
                                "event=screen_share_viewer_stats sharer=$sharerNumber kbps=$kbps " +
                                    "decodedFps=$dFps renderDrops=$rDrops stalledMs=$stalledMs dims=${width}x${height}"
                            )
                            if (stalledMs >= VIEWER_STALL_TIMEOUT_MS) {
                                AppLog.warn(
                                    "event=screen_share_viewer_stall_timeout sharer=$sharerNumber " +
                                        "stalledMs=$stalledMs kbps=$kbps"
                                )
                                streamEnded.set(true)
                                runCatching { activeDecoder.destroyForcibly() }
                                runCatching { activeSocket.close() }
                                break
                            }
                        }
                    }
                    pumpJob = scope.launch(Dispatchers.IO) {
                        val buf = ByteArray(4_512)
                        try {
                            while (isActive && isStillWatching() && !streamEnded.get()) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                recvBytes.addAndGet(read.toLong())
                                decoderStdin.write(buf, 0, read)
                                decoderStdin.flush()
                            }
                        } catch (_: Exception) {
                            // Stream ended.
                        } finally {
                            streamEnded.set(true)
                            runCatching { decoderStdin.close() }
                            runCatching { activeDecoder.destroyForcibly() }
                        }
                    }
                    readRawBgraFrames(
                        input = activeDecoder.inputStream,
                        width = width,
                        height = height,
                        sharerNumber = sharerNumber,
                        codecLabel = "HD $fps FPS",
                        isRunning = { scope.isActive && isStillWatching() && !streamEnded.get() },
                        renderScope = scope,
                        onFrameDropped = { droppedRenderFrames.incrementAndGet() },
                        onFrame = { frame ->
                            lastFrameNanos.set(System.nanoTime())
                            decodedFrames.incrementAndGet()
                            onFrame(frame)
                        }
                    )
                } else {
                    AppLog.info("event=screen_share_recv_header mode=jpeg_legacy sharer=$sharerNumber")
                    var nextSize = ((firstFour[0].toInt() and 0xFF) shl 24) or
                        ((firstFour[1].toInt() and 0xFF) shl 16) or
                        ((firstFour[2].toInt() and 0xFF) shl 8) or
                        (firstFour[3].toInt() and 0xFF)
                    while (scope.isActive && isStillWatching()) {
                        if (nextSize <= 0 || nextSize > 4 * 1024 * 1024) break
                        val bytes = ByteArray(nextSize)
                        input.readFully(bytes)
                        onFrame(
                            ScreenFrame(
                                sharerNumber = sharerNumber,
                                bytes = bytes,
                                codecLabel = "Базовый",
                                frameId = frameCounter.getAndIncrement()
                            )
                        )
                        nextSize = input.readInt()
                    }
                }
            } catch (error: Exception) {
                AppLog.warn("event=screen_share_recv_error type=${error.javaClass.simpleName} msg=${error.message.orEmpty().take(120)}")
                delay(400)
            } finally {
                statsJob?.cancel()
                pumpJob?.cancel()
                runCatching { decoder?.destroyForcibly() }
                runCatching { socket?.close() }
            }
        }
    }

    private const val VIEWER_STALL_TIMEOUT_MS = 4_000L

    internal fun readRawBgraFrames(
        input: InputStream,
        width: Int,
        height: Int,
        sharerNumber: String,
        codecLabel: String,
        isRunning: () -> Boolean,
        renderScope: CoroutineScope? = null,
        onFrameDropped: (() -> Unit)? = null,
        onFrame: (ScreenFrame) -> Unit
    ) {
        val frameSize = width * height * 4
        val dataIn = DataInputStream(input)
        val emptyPayload = ByteArray(0)

        if (renderScope == null) {
            // Reuse a single read buffer across frames to avoid ~300-500 MB/s GC churn;
            // buildRawBgraBitmap copies into Skia off the UI thread.
            val reusableBuffer = ByteArray(frameSize)
            try {
                while (isRunning()) {
                    dataIn.readFully(reusableBuffer)
                    val bitmap = buildRawBgraBitmap(reusableBuffer, width, height)
                    onFrame(
                        ScreenFrame(
                            sharerNumber = sharerNumber,
                            bytes = if (bitmap != null) emptyPayload else reusableBuffer.copyOf(),
                            width = width,
                            height = height,
                            isRawBgra = true,
                            codecLabel = codecLabel,
                            frameId = frameCounter.getAndIncrement(),
                            decodedBitmap = bitmap
                        )
                    )
                }
            } catch (_: EOFException) {
                // Normal end of stream.
            } catch (_: Exception) {
                // Decoder stopped.
            }
            return
        }

        // Decoupled latest-frame pipeline: the pipe reader drains ffmpeg stdout at full speed
        // so a slower Skia/Compose renderer never backpressures ffmpeg or stalls the TCP stream.
        val freePool = ArrayBlockingQueue<ByteArray>(3).apply {
            repeat(3) { offer(ByteArray(frameSize)) }
        }
        val latestPending = AtomicReference<ByteArray?>(null)
        val signalLock = Object()
        val readerDone = AtomicBoolean(false)

        val renderJob = renderScope.launch(Dispatchers.Default) {
            try {
                while (isRunning() || latestPending.get() != null) {
                    var buf = latestPending.getAndSet(null)
                    if (buf == null) {
                        if (readerDone.get()) break
                        synchronized(signalLock) {
                            buf = latestPending.getAndSet(null)
                            if (buf == null && !readerDone.get() && isRunning()) {
                                runCatching { signalLock.wait(50) }
                            }
                        }
                        if (buf == null) continue
                    }
                    try {
                        val bitmap = buildRawBgraBitmap(buf, width, height)
                        onFrame(
                            ScreenFrame(
                                sharerNumber = sharerNumber,
                                bytes = if (bitmap != null) emptyPayload else buf.copyOf(),
                                width = width,
                                height = height,
                                isRawBgra = true,
                                codecLabel = codecLabel,
                                frameId = frameCounter.getAndIncrement(),
                                decodedBitmap = bitmap
                            )
                        )
                    } finally {
                        freePool.offer(buf)
                    }
                }
            } catch (_: Exception) {
                // Renderer stopped.
            }
        }

        try {
            while (isRunning()) {
                val target = freePool.poll()
                    ?: latestPending.getAndSet(null)?.also { onFrameDropped?.invoke() }
                    ?: ByteArray(frameSize)
                dataIn.readFully(target)
                val displaced = latestPending.getAndSet(target)
                if (displaced != null) {
                    onFrameDropped?.invoke()
                    freePool.offer(displaced)
                }
                synchronized(signalLock) { signalLock.notify() }
            }
        } catch (_: EOFException) {
            // Normal end of stream.
        } catch (_: Exception) {
            // Decoder stopped.
        } finally {
            readerDone.set(true)
            synchronized(signalLock) { signalLock.notifyAll() }
            renderJob.cancel()
        }
    }
}

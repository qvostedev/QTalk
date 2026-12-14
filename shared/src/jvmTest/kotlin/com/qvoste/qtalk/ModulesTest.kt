package com.qvoste.qtalk

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.qvoste.qtalk.modules.*
import com.qvoste.qtalk.ui.calls.theme.CallsTheme
import com.qvoste.qtalk.ui.calls.theme.ThemeMode
import com.qvoste.qtalk.voip.FfmpegScreenShare
import com.qvoste.qtalk.voip.ScreenFrame
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class ModulesTest {
    @Test
    fun moduleManagerLifecycleWorks() = runBlocking {
        val manager = InMemoryModuleManager()
        assertTrue(manager.isModuleActive(SCREEN_SHARE_HD_MODULE_ID))

        manager.setEnabled(SCREEN_SHARE_HD_MODULE_ID, false)
        assertFalse(manager.isModuleActive(SCREEN_SHARE_HD_MODULE_ID))
        assertEquals(ModuleStatus.DISABLED, manager.modules.value.single().status)

        manager.uninstall(SCREEN_SHARE_HD_MODULE_ID)
        assertEquals(ModuleStatus.NOT_INSTALLED, manager.modules.value.single().status)

        manager.install(SCREEN_SHARE_HD_MODULE_ID)
        assertTrue(manager.isModuleActive(SCREEN_SHARE_HD_MODULE_ID))
        assertEquals(ModuleStatus.INSTALLED, manager.modules.value.single().status)
    }

    @Test
    fun ffmpegScreenShareDimensionsAndCommandsAreValid() {
        val from4k = FfmpegScreenShare.computeTargetDimensions(3840, 2160)
        assertEquals(1600, from4k.width)
        assertEquals(900, from4k.height)

        val odd = FfmpegScreenShare.computeTargetDimensions(1365, 767)
        assertEquals(0, odd.width % 2)
        assertEquals(0, odd.height % 2)

        val ddaCmd = FfmpegScreenShare.buildCaptureCommand("ffmpeg.exe", true, 1920, 1080, 60, "h264_mf")
        assertTrue(ddaCmd.any { it.contains("ddagrab=framerate=60") })
        assertTrue("h264_mf" in ddaCmd)
        assertTrue("mpegts" in ddaCmd)
        assertTrue("+resend_headers" in ddaCmd)

        val gdiCmd = FfmpegScreenShare.buildCaptureCommand("ffmpeg.exe", false, 1280, 720, 60, "h264_nvenc")
        assertTrue("gdigrab" in gdiCmd)
        assertTrue("h264_nvenc" in gdiCmd)

        val decodeCmd = FfmpegScreenShare.buildDecodeCommand("ffmpeg.exe", outputWidth = 1600, outputHeight = 900)
        assertTrue("mpegts" in decodeCmd)
        assertTrue("rawvideo" in decodeCmd)
        assertTrue("bgra" in decodeCmd)
        assertTrue("-fps_mode" in decodeCmd)
        assertTrue(decodeCmd.any { it.contains("scale=1600:900") })

        val waylandCmd = FfmpegScreenShare.buildLinuxWaylandCaptureCommand("/usr/bin/wf-recorder", 1600, 900, 60)
        assertEquals("/usr/bin/wf-recorder", waylandCmd.first())
        assertTrue("mpegts" in waylandCmd)
        assertTrue("pipe:1" in waylandCmd)

        val x11Cmd = FfmpegScreenShare.buildLinuxX11CaptureCommand("/usr/bin/ffmpeg", ":0", 1280, 720, 60, "libx264")
        assertTrue("x11grab" in x11Cmd)
        assertTrue("libx264" in x11Cmd)
        assertTrue("mpegts" in x11Cmd)
    }

    @Test
    fun ffmpegMpegTsEncodeDecodeProducesContinuousLiveFrames() = runBlocking {
        val bundledFfmpeg = Path.of("..", "desktopApp", "build", "bundled-modules", "screen-share-hd", "ffmpeg.exe")
        if (!Files.isRegularFile(bundledFfmpeg)) return@runBlocking
        val ffmpeg = bundledFfmpeg.toAbsolutePath().toString()
        val width = 320
        val height = 180
        val encoder = DesktopModuleManager.probeBestH264Encoder(bundledFfmpeg)
        val encCmd = listOf(
            ffmpeg, "-hide_banner", "-loglevel", "error",
            "-f", "lavfi", "-i", "testsrc=size=${width}x${height}:rate=60",
            "-t", "0.5"
        ) + FfmpegScreenShare.encoderArgs(encoder, 60) + listOf(
            "-f", "mpegts", "-mpegts_flags", "+resend_headers", "-flush_packets", "1", "pipe:1"
        )
        val enc = ProcessBuilder(encCmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val dec = ProcessBuilder(FfmpegScreenShare.buildDecodeCommand(ffmpeg))
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val frames = mutableListOf<ScreenFrame>()
        val pump = launch(Dispatchers.IO) {
            enc.inputStream.use { src ->
                dec.outputStream.use { dst ->
                    src.copyTo(dst)
                }
            }
        }
        try {
            FfmpegScreenShare.readRawBgraFrames(
                input = dec.inputStream,
                width = width,
                height = height,
                sharerNumber = "101",
                codecLabel = "HD 60 FPS",
                isRunning = { frames.size < 25 },
                onFrame = { frames += it }
            )
            assertTrue(frames.size >= 20, "Expected >= 20 decoded live frames, got ${frames.size}")
            assertTrue(frames.first().frameId < frames.last().frameId)
            assertNotNull(frames.first().decodedBitmap, "Decoded bitmap should be prepared off UI thread")
            assertNotNull(frames.last().decodedBitmap)
        } finally {
            pump.cancel()
            enc.destroyForcibly()
            dec.destroyForcibly()
        }
    }

    @Test
    fun mpegTsGopBufferBootstrapsMidStreamViewerCleanly() = runBlocking {
        val bundledFfmpeg = Path.of("..", "desktopApp", "build", "bundled-modules", "screen-share-hd", "ffmpeg.exe")
        val ffmpeg = when {
            Files.isRegularFile(bundledFfmpeg) -> bundledFfmpeg.toAbsolutePath().toString()
            else -> System.getenv("PATH")?.split(java.io.File.pathSeparatorChar)
                ?.map { Path.of(it, "ffmpeg") }
                ?.firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }
                ?.toAbsolutePath()
                ?.toString()
        } ?: return@runBlocking

        val width = 320
        val height = 180
        val encoder = DesktopModuleManager.probeBestH264Encoder(Path.of(ffmpeg))
        val encCmd = listOf(
            ffmpeg, "-nostdin", "-hide_banner", "-loglevel", "error",
            "-f", "lavfi", "-i", "testsrc=size=${width}x${height}:rate=60",
            "-t", "1.2",
            "-pix_fmt", "yuv420p"
        ) + FfmpegScreenShare.encoderArgs(encoder, 60) + listOf(
            "-f", "mpegts", "-mpegts_flags", "+resend_headers", "-flush_packets", "1", "pipe:1"
        )
        val enc = ProcessBuilder(encCmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val gopBuffer = FfmpegScreenShare.MpegTsGopBuffer()
        val allBytes = enc.inputStream.readBytes()
        enc.waitFor()
        assertTrue(allBytes.size > 10_000, "Expected encoded MPEG-TS bytes")

        // Feed the first 60% of the stream before the viewer joins (mid-stream).
        val splitPoint = (allBytes.size * 6) / 10
        gopBuffer.feed(allBytes.copyOfRange(0, splitPoint))
        val bootstrap = gopBuffer.snapshotForNewViewer()
        assertNotNull(bootstrap, "GOP buffer must capture PAT+PMT+keyframe for mid-stream join")
        assertEquals(0, bootstrap.size % FfmpegScreenShare.MpegTsGopBuffer.TS_PACKET_SIZE)
        assertEquals(0x47.toByte(), bootstrap[0])

        val dec = ProcessBuilder(FfmpegScreenShare.buildDecodeCommand(ffmpeg, width, height))
            .redirectError(ProcessBuilder.Redirect.PIPE)
            .start()
        val stderrLines = mutableListOf<String>()
        val errJob = launch(Dispatchers.IO) {
            dec.errorStream.bufferedReader().forEachLine { stderrLines += it }
        }
        val pump = launch(Dispatchers.IO) {
            dec.outputStream.use { dst ->
                dst.write(bootstrap)
                dst.write(allBytes, splitPoint, allBytes.size - splitPoint)
                dst.flush()
            }
        }
        val frames = mutableListOf<ScreenFrame>()
        try {
            FfmpegScreenShare.readRawBgraFrames(
                input = dec.inputStream,
                width = width,
                height = height,
                sharerNumber = "101",
                codecLabel = "HD 60 FPS",
                isRunning = { true },
                renderScope = null,
                onFrame = { synchronized(frames) { frames += it } }
            )
            pump.join()
            errJob.join()
            assertTrue(frames.size >= 20, "Mid-stream viewer should decode >= 20 frames, got ${frames.size}")
            assertTrue(
                stderrLines.none { it.contains("unspecified size", ignoreCase = true) },
                "Decoder should never fail probe with unspecified size; stderr=$stderrLines"
            )
            assertTrue(
                stderrLines.none { it.contains("non-existing PPS", ignoreCase = true) },
                "Mid-stream bootstrap should eliminate non-existing PPS errors; stderr=$stderrLines"
            )
        } finally {
            pump.cancel()
            errJob.cancel()
            dec.destroyForcibly()
        }
    }

    @Test
    fun decoupledReaderDrainsPipeWithoutStallingSlowConsumer() = runBlocking {
        val width = 64
        val height = 36
        val frameSize = width * height * 4
        val totalFrames = 30
        val rawStream = ByteArray(frameSize * totalFrames) { (it % 251).toByte() }
        val rendered = mutableListOf<Long>()
        val dropped = java.util.concurrent.atomic.AtomicInteger(0)

        val startMs = System.currentTimeMillis()
        FfmpegScreenShare.readRawBgraFrames(
            input = java.io.ByteArrayInputStream(rawStream),
            width = width,
            height = height,
            sharerNumber = "101",
            codecLabel = "HD 60 FPS",
            isRunning = { true },
            renderScope = this,
            onFrameDropped = { dropped.incrementAndGet() },
            onFrame = {
                Thread.sleep(25)
                synchronized(rendered) { rendered += it.frameId }
            }
        )
        val elapsedMs = System.currentTimeMillis() - startMs
        // 30 frames * 25ms would take >=750ms synchronously; decoupled reader drains in <250ms.
        assertTrue(elapsedMs < 350, "Pipe reader must not block on slow renderer (took ${elapsedMs}ms)")
        assertTrue(dropped.get() > 0, "Slow consumer should drop intermediate frames instead of stalling")
    }

    @Test
    fun modulesScreenRendersPreinstalledModuleAndActions() = runComposeUiTest {
        val module = defaultModuleCatalog().single().copy(
            status = ModuleStatus.INSTALLED,
            enabled = true,
            activeBackend = "h264_mf"
        )
        var uninstalledId = ""
        setContent {
            CallsTheme(ThemeMode.DARK) {
                ModulesScreen(
                    modules = listOf(module),
                    onInstall = {},
                    onToggleEnabled = { _, _ -> },
                    onUninstall = { uninstalledId = it },
                    onBack = {}
                )
            }
        }
        onNodeWithText("Модули").assertExists()
        onNodeWithText("Демонстрация экрана HD (60 FPS)").assertExists()
        onNodeWithText("Активен").assertExists()
        onNodeWithText("Удалить").performClick()
        runOnIdle { assertEquals(SCREEN_SHARE_HD_MODULE_ID, uninstalledId) }
    }
}

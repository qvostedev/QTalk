package com.qvoste.qtalk.voip

import com.qvoste.qtalk.support.AppLog
import java.awt.Canvas
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path

internal object NativeScreenBridge {
    @Volatile
    private var loaded: Boolean = false

    @Volatile
    private var loadAttempted: Boolean = false

    fun isAvailable(): Boolean {
        if (!loadAttempted) {
            synchronized(this) {
                if (!loadAttempted) {
                    loadAttempted = true
                    loaded = tryLoadLibrary()
                }
            }
        }
        return loaded
    }

    private fun tryLoadLibrary(): Boolean {
        val isWindows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
        val libFileName = if (isWindows) "qtalk_screen.dll" else "libqtalk_screen.so"

        // Pre-load AWT and jawt native library from the bundled JRE before loading qtalk_screen,
        // because Windows DLL loader otherwise won't search jpackage's runtime/bin for jawt.dll.
        runCatching { java.awt.Toolkit.getDefaultToolkit() }
        runCatching { System.loadLibrary("jawt") }

        val candidates = linkedSetOf<Path>()
        System.getProperty("qtalk.nativeScreenLib")
            ?.takeIf(String::isNotBlank)
            ?.let { candidates.add(Path.of(it)) }

        System.getProperty("jpackage.app-path")
            ?.takeIf(String::isNotBlank)
            ?.let { appExe ->
                val appDir = Path.of(appExe).parent
                if (appDir != null) {
                    candidates.add(appDir.resolve(libFileName))
                    candidates.add(appDir.resolve("app").resolve(libFileName))
                    candidates.add(appDir.resolve("native").resolve(libFileName))
                    candidates.add(appDir.resolve("lib").resolve("app").resolve(libFileName))
                }
            }

        runCatching {
            val codeLoc = NativeScreenBridge::class.java.protectionDomain.codeSource?.location?.toURI()
            if (codeLoc != null) {
                var dir: Path? = Path.of(codeLoc).parent
                repeat(4) {
                    if (dir != null) {
                        candidates.add(dir.resolve(libFileName))
                        candidates.add(dir.resolve("native").resolve(libFileName))
                        dir = dir.parent
                    }
                }
            }
        }

        candidates.add(Path.of("native-screen", "build", libFileName))
        candidates.add(Path.of("native-screen", "build", "Release", libFileName))
        candidates.add(Path.of("..", "native-screen", "build", libFileName))
        candidates.add(Path.of("..", "native-screen", "build", "Release", libFileName))
        candidates.add(Path.of("desktopApp", "build", "native-screen", libFileName))

        for (candidate in candidates) {
            if (Files.isRegularFile(candidate)) {
                val ok = runCatching {
                    System.load(candidate.toAbsolutePath().toString())
                    true
                }.onFailure { err ->
                    AppLog.warn("event=native_screen_load_failed path=$candidate msg=${err.message.orEmpty().take(120)}")
                }.getOrDefault(false)
                if (ok) {
                    AppLog.info("event=native_screen_loaded path=$candidate")
                    return true
                }
            }
        }

        return runCatching {
            System.loadLibrary("qtalk_screen")
            AppLog.info("event=native_screen_loaded path=java.library.path")
            true
        }.onFailure { err ->
            AppLog.warn("event=native_screen_unavailable msg=${err.message.orEmpty().take(120)}")
        }.getOrDefault(false)
    }

    @JvmStatic external fun nativeStartHost(maxWidth: Int, targetFps: Int, bitrateKbps: Int): Long
    @JvmStatic external fun nativeHostPort(handle: Long): Int
    @JvmStatic external fun nativeHostStop(handle: Long)
    @JvmStatic external fun nativeHostCopyPreview(handle: Long, lastSeq: Long, directBuffer: ByteBuffer, outDims: IntArray): Long
    @JvmStatic external fun nativeHostStats(handle: Long): String

    @JvmStatic external fun nativeStartViewer(hostIp: String, hostPort: Int): Long
    @JvmStatic external fun nativeViewerStop(handle: Long)
    @JvmStatic external fun nativeViewerAttachCanvas(handle: Long, canvas: Canvas): Boolean
    @JvmStatic external fun nativeViewerDetachSurface(handle: Long)
    @JvmStatic external fun nativeViewerCopyFrame(handle: Long, lastSeq: Long, directBuffer: ByteBuffer, outDims: IntArray): Long
    @JvmStatic external fun nativeViewerStats(handle: Long): String
}

package com.qvoste.qtalk.modules

import com.qvoste.qtalk.support.AppLog
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DesktopModuleManager(
    private val preferences: Preferences = Preferences.userRoot().node("com/qvoste/qtalk/modules"),
    private val extraSearchRoots: List<Path> = emptyList()
) : ModuleManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _modules = MutableStateFlow(loadInitialState())
    override val modules: StateFlow<List<QTalkModuleInfo>> = _modules.asStateFlow()

    init {
        scope.launch { probeInstalledBackends() }
    }

    private fun loadInitialState(): List<QTalkModuleInfo> = defaultModuleCatalog().map { entry ->
        val binary = findModuleBinary(entry.id, primaryBinaryName(entry.id))
        val explicitlyUninstalled = preferences.getBoolean("${entry.id}.uninstalled", false)
        val enabled = preferences.getBoolean("${entry.id}.enabled", true)
        when {
            binary != null && !explicitlyUninstalled -> entry.copy(
                status = if (enabled) ModuleStatus.INSTALLED else ModuleStatus.DISABLED,
                enabled = enabled
            )
            else -> entry.copy(
                status = ModuleStatus.NOT_INSTALLED,
                enabled = false
            )
        }
    }

    override fun isModuleActive(id: String): Boolean =
        _modules.value.firstOrNull { it.id == id }?.isActive == true

    override fun resolveModuleBinary(id: String, fileName: String): String? {
        if (!isModuleActive(id)) return null
        return findModuleBinary(id, fileName)?.toAbsolutePath()?.toString()
    }

    override fun activeBackendFor(id: String): String =
        _modules.value.firstOrNull { it.id == id }?.activeBackend.orEmpty()

    override suspend fun install(id: String) = withContext(Dispatchers.IO) {
        val binary = findModuleBinary(id, primaryBinaryName(id))
        if (binary != null) {
            preferences.putBoolean("$id.uninstalled", false)
            preferences.putBoolean("$id.enabled", true)
            preferences.flush()
            val backend = if (id == SCREEN_SHARE_HD_MODULE_ID) probeBestH264Encoder(binary) else ""
            _modules.update { list ->
                list.map {
                    if (it.id == id) {
                        it.copy(
                            status = ModuleStatus.INSTALLED,
                            enabled = true,
                            progress = null,
                            activeBackend = backend,
                            error = null
                        )
                    } else it
                }
            }
        } else {
            _modules.update { list ->
                list.map {
                    if (it.id == id) {
                        it.copy(
                            status = ModuleStatus.ERROR,
                            enabled = false,
                            progress = null,
                            error = "Файлы предустановленного модуля не найдены"
                        )
                    } else it
                }
            }
        }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val current = _modules.value.firstOrNull { it.id == id } ?: return@withContext
        if (current.status == ModuleStatus.NOT_INSTALLED || current.status == ModuleStatus.INSTALLING) return@withContext
        preferences.putBoolean("$id.enabled", enabled)
        preferences.flush()
        _modules.update { list ->
            list.map {
                if (it.id == id) {
                    it.copy(
                        enabled = enabled,
                        status = if (enabled) ModuleStatus.INSTALLED else ModuleStatus.DISABLED,
                        error = null
                    )
                } else it
            }
        }
    }

    override suspend fun uninstall(id: String) = withContext(Dispatchers.IO) {
        preferences.putBoolean("$id.uninstalled", true)
        preferences.putBoolean("$id.enabled", false)
        preferences.flush()
        _modules.update { list ->
            list.map {
                if (it.id == id) {
                    it.copy(
                        status = ModuleStatus.NOT_INSTALLED,
                        enabled = false,
                        progress = null,
                        error = null
                    )
                } else it
            }
        }
    }

    private fun probeInstalledBackends() {
        val ffmpeg = findModuleBinary(SCREEN_SHARE_HD_MODULE_ID, primaryBinaryName(SCREEN_SHARE_HD_MODULE_ID))
        if (ffmpeg == null) {
            AppLog.warn("event=module_probe id=$SCREEN_SHARE_HD_MODULE_ID status=binary_not_found")
            return
        }
        val backend = probeBestH264Encoder(ffmpeg)
        AppLog.info("event=module_probe id=$SCREEN_SHARE_HD_MODULE_ID backend=$backend binary=$ffmpeg")
        _modules.update { list ->
            list.map {
                if (it.id == SCREEN_SHARE_HD_MODULE_ID) it.copy(activeBackend = backend) else it
            }
        }
    }

    private fun primaryBinaryName(id: String): String = when (id) {
        SCREEN_SHARE_HD_MODULE_ID -> if (isWindows()) "ffmpeg.exe" else "ffmpeg"
        else -> ""
    }

    private fun findModuleBinary(id: String, fileName: String): Path? {
        if (fileName.isBlank()) return null
        for (root in candidateModuleRoots()) {
            val candidate = root.resolve(id).resolve(fileName)
            if (Files.isRegularFile(candidate)) return candidate
        }
        if (!isWindows() && id == SCREEN_SHARE_HD_MODULE_ID) {
            findExecutableOnPath(fileName)?.let { return it }
        }
        return null
    }

    private fun findExecutableOnPath(fileName: String): Path? {
        val pathEnv = System.getenv("PATH") ?: return null
        for (entry in pathEnv.split(java.io.File.pathSeparatorChar)) {
            if (entry.isBlank()) continue
            val candidate = runCatching { Path.of(entry, fileName) }.getOrNull() ?: continue
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                return candidate
            }
        }
        return null
    }

    private fun candidateModuleRoots(): List<Path> {
        val roots = linkedSetOf<Path>()
        roots.addAll(extraSearchRoots)
        System.getProperty("qtalk.bundledModulesDir")
            ?.takeIf(String::isNotBlank)
            ?.let { roots.add(Path.of(it)) }
        System.getProperty("jpackage.app-path")
            ?.takeIf(String::isNotBlank)
            ?.let { appExe ->
                val appDir = Path.of(appExe).parent
                if (appDir != null) {
                    roots.add(appDir.resolve("modules"))
                    roots.add(appDir.resolve("app").resolve("modules"))
                }
            }
        runCatching {
            val codeLocation = DesktopModuleManager::class.java.protectionDomain.codeSource?.location?.toURI()
            if (codeLocation != null) {
                var dir: Path? = Path.of(codeLocation).parent
                repeat(3) {
                    if (dir != null) {
                        roots.add(dir!!.resolve("modules"))
                        dir = dir!!.parent
                    }
                }
            }
        }
        val localAppData = System.getenv("LOCALAPPDATA")
        if (!localAppData.isNullOrBlank()) {
            roots.add(Path.of(localAppData, "QTalk", "modules"))
        } else {
            roots.add(Path.of(System.getProperty("user.home"), ".local", "share", "qtalk", "modules"))
        }
        roots.add(Path.of("desktopApp", "build", "bundled-modules"))
        roots.add(Path.of("build", "bundled-modules"))
        return roots.toList()
    }

    companion object {
        internal fun isWindows(): Boolean =
            System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

        internal fun probeBestH264Encoder(ffmpegPath: Path): String {
            val candidates = if (isWindows()) {
                listOf("h264_nvenc", "h264_qsv", "h264_mf", "libopenh264")
            } else {
                listOf("h264_nvenc", "h264_vaapi", "h264_qsv", "libx264", "libopenh264")
            }
            for (encoder in candidates) {
                val ok = runCatching {
                    val process = ProcessBuilder(
                        ffmpegPath.toAbsolutePath().toString(),
                        "-y", "-nostdin",
                        "-hide_banner", "-loglevel", "error",
                        "-f", "lavfi", "-i", "testsrc=size=320x180:rate=30",
                        "-t", "0.1",
                        "-pix_fmt", "yuv420p",
                        "-c:v", encoder,
                        "-f", "null",
                        "-"
                    )
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start()
                    val finished = process.waitFor(4, TimeUnit.SECONDS)
                    if (!finished) {
                        process.destroyForcibly()
                        false
                    } else {
                        process.exitValue() == 0
                    }
                }.getOrDefault(false)
                if (ok) return encoder
            }
            return "libopenh264"
        }
    }
}

package com.qvoste.qtalk.modules

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

const val SCREEN_SHARE_HD_MODULE_ID = "screen-share-hd"

enum class ModuleStatus {
    NOT_INSTALLED,
    INSTALLING,
    INSTALLED,
    DISABLED,
    ERROR
}

data class QTalkModuleInfo(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val sizeLabel: String,
    val bundled: Boolean = true,
    val githubReleaseAsset: String = "",
    val status: ModuleStatus = ModuleStatus.NOT_INSTALLED,
    val enabled: Boolean = false,
    val progress: Float? = null,
    val activeBackend: String = "",
    val error: String? = null
) {
    val isActive: Boolean get() = status == ModuleStatus.INSTALLED && enabled
}

interface ModuleManager {
    val modules: StateFlow<List<QTalkModuleInfo>>
    fun isModuleActive(id: String): Boolean
    fun resolveModuleBinary(id: String, fileName: String): String?
    fun activeBackendFor(id: String): String
    suspend fun install(id: String)
    suspend fun setEnabled(id: String, enabled: Boolean)
    suspend fun uninstall(id: String)
}

internal fun defaultModuleCatalog(): List<QTalkModuleInfo> = listOf(
    QTalkModuleInfo(
        id = SCREEN_SHARE_HD_MODULE_ID,
        name = "Демонстрация экрана HD (60 FPS)",
        description = "Потоковый захват экрана через Desktop Duplication API (DXGI) и аппаратное H.264 кодирование до 60 FPS.",
        version = "1.0.0",
        sizeLabel = "~30 МБ",
        bundled = true,
        githubReleaseAsset = "qtalk-module-screen-share-hd-windows-x64.zip",
        status = ModuleStatus.NOT_INSTALLED,
        enabled = false
    )
)

class InMemoryModuleManager(
    initial: List<QTalkModuleInfo> = defaultModuleCatalog().map {
        it.copy(status = ModuleStatus.INSTALLED, enabled = true, activeBackend = "h264_mf")
    }
) : ModuleManager {
    private val _modules = MutableStateFlow(initial)
    override val modules: StateFlow<List<QTalkModuleInfo>> = _modules.asStateFlow()

    override fun isModuleActive(id: String): Boolean =
        _modules.value.firstOrNull { it.id == id }?.isActive == true

    override fun resolveModuleBinary(id: String, fileName: String): String? = null

    override fun activeBackendFor(id: String): String =
        _modules.value.firstOrNull { it.id == id }?.activeBackend.orEmpty()

    override suspend fun install(id: String) {
        _modules.update { list ->
            list.map {
                if (it.id == id) it.copy(status = ModuleStatus.INSTALLED, enabled = true, error = null)
                else it
            }
        }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        _modules.update { list ->
            list.map {
                if (it.id == id && it.status in setOf(ModuleStatus.INSTALLED, ModuleStatus.DISABLED)) {
                    it.copy(
                        enabled = enabled,
                        status = if (enabled) ModuleStatus.INSTALLED else ModuleStatus.DISABLED
                    )
                } else it
            }
        }
    }

    override suspend fun uninstall(id: String) {
        _modules.update { list ->
            list.map {
                if (it.id == id) it.copy(status = ModuleStatus.NOT_INSTALLED, enabled = false, error = null)
                else it
            }
        }
    }
}

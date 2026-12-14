package com.qvoste.qtalk.app

import com.qvoste.qtalk.QTalkBuildInfo

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.qvoste.qtalk.domain.calls.ConnectSipUseCase
import com.qvoste.qtalk.ui.calls.CallsScreen
import com.qvoste.qtalk.ui.calls.CallsViewModel
import com.qvoste.qtalk.ui.calls.ExternalDialRequest
import com.qvoste.qtalk.ui.calls.theme.CircularThemeReveal
import com.qvoste.qtalk.ui.calls.theme.CallsTheme
import com.qvoste.qtalk.ui.calls.theme.ThemeMode
import com.qvoste.qtalk.ui.calls.model.ContactStore
import com.qvoste.qtalk.ui.calls.model.ContactDatabaseService
import com.qvoste.qtalk.ui.calls.model.DisabledContactDatabaseService
import com.qvoste.qtalk.ui.calls.model.InMemoryContactStore
import com.qvoste.qtalk.ui.calls.model.ContactNoteStore
import com.qvoste.qtalk.ui.calls.model.InMemoryContactNoteStore
import com.qvoste.qtalk.ui.calls.model.CallHistoryStore
import com.qvoste.qtalk.ui.calls.model.InMemoryCallHistoryStore
import com.qvoste.qtalk.ui.calls.model.EmployeePresenceService
import com.qvoste.qtalk.ui.calls.model.DisabledEmployeePresenceService
import com.qvoste.qtalk.ui.calls.model.InMemoryPresenceStatusStore
import com.qvoste.qtalk.ui.calls.model.PresenceStatusStore
import com.qvoste.qtalk.ui.calls.model.InMemoryUiPreferencesStore
import com.qvoste.qtalk.ui.calls.model.UiPreferencesStore
import com.qvoste.qtalk.ui.calls.model.InMemoryRoomStore
import com.qvoste.qtalk.ui.calls.model.RoomStore
import com.qvoste.qtalk.modules.InMemoryModuleManager
import com.qvoste.qtalk.modules.ModuleManager
import com.qvoste.qtalk.voip.VoipEngine
import com.qvoste.qtalk.voip.VoiceRoomEngine
import com.qvoste.qtalk.voip.NoOpVoiceRoomEngine
import com.qvoste.qtalk.voip.InMemorySipAccountStore
import com.qvoste.qtalk.voip.SipAccountStore

@Composable
fun App(
    voipEngine: VoipEngine,
    accountStore: SipAccountStore = InMemorySipAccountStore(),
    contactStore: ContactStore = InMemoryContactStore(),
    contactDatabaseService: ContactDatabaseService = DisabledContactDatabaseService,
    contactNoteStore: ContactNoteStore = InMemoryContactNoteStore(),
    callHistoryStore: CallHistoryStore = InMemoryCallHistoryStore(),
    employeePresenceService: EmployeePresenceService = DisabledEmployeePresenceService,
    presenceStatusStore: PresenceStatusStore = InMemoryPresenceStatusStore(),
    uiPreferencesStore: UiPreferencesStore = InMemoryUiPreferencesStore(),
    roomStore: RoomStore = InMemoryRoomStore(),
    voiceRoomEngine: VoiceRoomEngine = NoOpVoiceRoomEngine,
    moduleManager: ModuleManager = InMemoryModuleManager(),
    themeMode: ThemeMode = ThemeMode.DARK,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    appVersion: String = QTalkBuildInfo.VERSION,
    availableUpdateVersion: String? = null,
    availableUpdateDescription: String? = null,
    onCheckForUpdates: suspend ((String, Float?) -> Unit) -> Unit = {
        it("Проверка обновлений недоступна", null)
    },
    callOverlayCollapsed: Boolean = false,
    onCollapseCall: () -> Unit = {},
    externalDialRequest: ExternalDialRequest? = null,
    onExternalDialRequestConsumed: (Long) -> Unit = {}
) {
    LaunchedEffect(voipEngine) {
        voipEngine.start()
    }

    val connectSipUseCase = remember(voipEngine) {
        ConnectSipUseCase(voipEngine)
    }

    val callsViewModel = remember(
        voipEngine,
        accountStore,
        contactStore,
        contactDatabaseService,
        contactNoteStore,
        callHistoryStore,
        employeePresenceService,
        presenceStatusStore,
        uiPreferencesStore,
        roomStore,
        voiceRoomEngine,
        moduleManager
    ) {
        CallsViewModel(
            voipEngine,
            connectSipUseCase,
            accountStore,
            contactStore,
            contactDatabaseService,
            contactNoteStore,
            callHistoryStore,
            employeePresenceService,
            presenceStatusStore,
            uiPreferencesStore,
            roomStore,
            voiceRoomEngine,
            moduleManager
        )
    }

    DisposableEffect(callsViewModel) {
        onDispose { callsViewModel.close() }
    }

    CircularThemeReveal(themeMode, onThemeModeChange) { changeTheme ->
        CallsTheme(themeMode) {
            MaterialTheme(colorScheme = if (themeMode == ThemeMode.LIGHT) {
                lightColorScheme()
            } else darkColorScheme()) {
                CallsScreen(
                    callsViewModel, themeMode, changeTheme,
                    appVersion, availableUpdateVersion, availableUpdateDescription, onCheckForUpdates,
                    callOverlayCollapsed, onCollapseCall,
                    externalDialRequest, onExternalDialRequestConsumed
                )
            }
        }
    }
}

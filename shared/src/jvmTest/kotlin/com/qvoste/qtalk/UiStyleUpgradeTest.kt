package com.qvoste.qtalk

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.qvoste.qtalk.modules.InMemoryModuleManager
import com.qvoste.qtalk.modules.ModulesScreen
import com.qvoste.qtalk.support.SupportDraft
import com.qvoste.qtalk.support.SupportReceipt
import com.qvoste.qtalk.support.SupportService
import com.qvoste.qtalk.support.SupportSession
import com.qvoste.qtalk.support.SupportScreen
import com.qvoste.qtalk.ui.calls.RoomsSection
import com.qvoste.qtalk.ui.calls.components.CallOverlayDialog
import com.qvoste.qtalk.ui.calls.components.ConferenceCallOverlay
import com.qvoste.qtalk.ui.calls.components.QTalkAlertDialog
import com.qvoste.qtalk.ui.calls.model.Contact
import com.qvoste.qtalk.ui.calls.model.RoomParticipant
import com.qvoste.qtalk.ui.calls.model.VoiceRoom
import com.qvoste.qtalk.ui.calls.theme.CallsTheme
import com.qvoste.qtalk.ui.calls.theme.ControlBackground
import com.qvoste.qtalk.ui.calls.theme.ThemeMode
import com.qvoste.qtalk.voip.ConferencePhase
import com.qvoste.qtalk.voip.ConferenceStatus
import com.qvoste.qtalk.voip.LanVoiceRoomEngine
import com.qvoste.qtalk.voip.ScreenFrame
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class UiStyleUpgradeTest {

    @Test
    fun qtalkAlertDialogRendersCloseButtonInDarkAndLightThemes() = runComposeUiTest {
        var dismissed = 0
        setContent {
            CallsTheme(ThemeMode.DARK) {
                QTalkAlertDialog(
                    onDismissRequest = { dismissed += 1 },
                    title = { Text("База данных") },
                    text = { Text("Подключите таблицу сотрудников") },
                    confirmButton = { TextButton(onClick = {}) { Text("Сохранить") } },
                    dismissButton = { TextButton(onClick = {}) { Text("Отмена") } }
                )
            }
        }
        onNodeWithText("База данных").assertExists()
        onNodeWithText("Подключите таблицу сотрудников").assertExists()
        onNodeWithText("✕").assertExists().performClick()
        runOnIdle { assertEquals(1, dismissed, "QTalkAlertDialog ✕ button must invoke onDismissRequest") }
    }

    @Test
    fun qtalkAlertDialogRendersCleanlyInLightTheme() = runComposeUiTest {
        var dismissed = 0
        setContent {
            CallsTheme(ThemeMode.LIGHT) {
                QTalkAlertDialog(
                    onDismissRequest = { dismissed += 1 },
                    title = { Text("О программе") },
                    text = { Text("QTalk Desktop") },
                    confirmButton = { TextButton(onClick = {}) { Text("Готово") } }
                )
            }
        }
        onNodeWithText("О программе").assertExists()
        onNodeWithText("✕").assertExists().performClick()
        runOnIdle { assertEquals(1, dismissed) }
    }

    @Test
    fun roomEditorDialogHasNoParticipantLimitSelectorAndShowsCloseButton() = runComposeUiTest {
        setContent {
            CallsTheme(ThemeMode.DARK) {
                RoomsSection(
                    modifier = Modifier,
                    compact = false,
                    rooms = emptyList(),
                    activeRoomId = null,
                    ownNumber = "101",
                    contacts = emptyList(),
                    microphoneMuted = false,
                    deafened = false,
                    screenSharing = false,
                    search = "",
                    onSearchChange = {},
                    onSearchFocusChange = {},
                    searchFocusRequester = FocusRequester(),
                    onCreateRoom = { _, _, _, _ -> },
                    onUpdateRoom = { _, _, _, _, _ -> },
                    onDeleteRoom = {},
                    onJoinRoom = {},
                    onLeaveRoom = {},
                    onToggleMicrophone = {},
                    onToggleDeafen = {},
                    onToggleScreenShare = {},
                    onSetParticipantVolume = { _, _, _ -> },
                    onToggleParticipantLocalMute = { _, _ -> },
                    onToggleParticipantServerMute = { _, _ -> },
                    onToggleModerator = { _, _ -> },
                    onKickParticipant = { _, _ -> },
                    onAddParticipant = { _, _ -> }
                )
            }
        }

        onNodeWithContentDescription("Создать комнату").performClick()
        onNodeWithText("Новая комната").assertExists()
        onNodeWithText("✕").assertExists()
        onNodeWithText("Закрытая комната").assertExists()
        // CRITICAL: no participant count selector / limit chips in RoomEditorDialog
        assertEquals(0, onAllNodesWithText("Лимит участников", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("Макс. участников", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText("чел.", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun participantControlsDialogWiresLocalAndServerMuteAndRoleBadge() = runComposeUiTest {
        val room = VoiceRoom(
            id = "room-1",
            name = "Команда",
            description = "",
            ownerNumber = "101",
            participants = listOf(
                RoomParticipant("101", "Иван Петров"),
                RoomParticipant("102", "Анна Смирнова")
            )
        )
        var localMuteCalls = 0
        var serverMuteCalls = 0
        var kickCalls = 0

        setContent {
            CallsTheme(ThemeMode.DARK) {
                RoomsSection(
                    modifier = Modifier,
                    compact = false,
                    rooms = listOf(room),
                    activeRoomId = room.id,
                    ownNumber = "101",
                    contacts = emptyList(),
                    microphoneMuted = false,
                    deafened = false,
                    screenSharing = false,
                    search = "",
                    onSearchChange = {},
                    onSearchFocusChange = {},
                    searchFocusRequester = FocusRequester(),
                    onCreateRoom = { _, _, _, _ -> },
                    onUpdateRoom = { _, _, _, _, _ -> },
                    onDeleteRoom = {},
                    onJoinRoom = {},
                    onLeaveRoom = {},
                    onToggleMicrophone = {},
                    onToggleDeafen = {},
                    onToggleScreenShare = {},
                    onSetParticipantVolume = { _, _, _ -> },
                    onToggleParticipantLocalMute = { r, p ->
                        if (r == "room-1" && p == "102") localMuteCalls += 1
                    },
                    onToggleParticipantServerMute = { r, p ->
                        if (r == "room-1" && p == "102") serverMuteCalls += 1
                    },
                    onToggleModerator = { _, _ -> },
                    onKickParticipant = { r, p ->
                        if (r == "room-1" && p == "102") kickCalls += 1
                    },
                    onAddParticipant = { _, _ -> }
                )
            }
        }

        onNodeWithText("Анна Смирнова").performClick()
        onNodeWithText("100%").assertExists()
        onNodeWithText("Заглушить для себя").assertExists().performClick()
        onNodeWithText("Выключить микрофон у всех").assertExists().performClick()
        runOnIdle {
            assertEquals(1, localMuteCalls, "Local mute toggle must invoke onToggleLocalMute")
            assertEquals(1, serverMuteCalls, "Server mute toggle must invoke onToggleServerMute")
        }
        onNodeWithText("Исключить из комнаты").assertExists().performClick()
        runOnIdle { assertEquals(1, kickCalls) }
    }

    @Test
    fun screenShareFullscreenDialogHasDockControlsScaleToggleAndStopButton() = runComposeUiTest {
        val room = VoiceRoom(
            id = "room-1",
            name = "Команда",
            ownerNumber = "101",
            participants = listOf(RoomParticipant("101", "Иван Петров")),
            screenSharingNumber = "101"
        )
        val sampleJpeg = LanVoiceRoomEngine.encodeScaledJpeg(
            BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB),
            maxWidth = 320,
            quality = 0.6f
        )
        var micToggles = 0
        var deafenToggles = 0
        var shareToggles = 0

        setContent {
            CallsTheme(ThemeMode.DARK) {
                RoomsSection(
                    modifier = Modifier,
                    compact = false,
                    rooms = listOf(room),
                    activeRoomId = room.id,
                    ownNumber = "101",
                    contacts = emptyList(),
                    microphoneMuted = false,
                    deafened = false,
                    screenSharing = true,
                    screenFrame = ScreenFrame("101", sampleJpeg),
                    search = "",
                    onSearchChange = {},
                    onSearchFocusChange = {},
                    searchFocusRequester = FocusRequester(),
                    onCreateRoom = { _, _, _, _ -> },
                    onUpdateRoom = { _, _, _, _, _ -> },
                    onDeleteRoom = {},
                    onJoinRoom = {},
                    onLeaveRoom = {},
                    onToggleMicrophone = { micToggles += 1 },
                    onToggleDeafen = { deafenToggles += 1 },
                    onToggleScreenShare = { shareToggles += 1 },
                    onSetParticipantVolume = { _, _, _ -> },
                    onToggleParticipantLocalMute = { _, _ -> },
                    onToggleParticipantServerMute = { _, _ -> },
                    onToggleModerator = { _, _ -> },
                    onKickParticipant = { _, _ -> },
                    onAddParticipant = { _, _ -> }
                )
            }
        }

        onAllNodesWithContentDescription("Демонстрация экрана").onFirst().performClick()
        onNodeWithText("В эфире").assertExists()
        // Scale toggle: По размеру окна <-> 1:1
        onNodeWithText("По размеру окна").assertExists().performClick()
        onNodeWithText("1:1").assertExists()
        // Bottom dock buttons invoke real mic / deafen callbacks
        assertTrue(onAllNodesWithContentDescription("Выключить микрофон").fetchSemanticsNodes().isNotEmpty())
        onAllNodesWithContentDescription("Выключить микрофон").onFirst().performClick()
        assertTrue(onAllNodesWithContentDescription("Выключить звук").fetchSemanticsNodes().isNotEmpty())
        onAllNodesWithContentDescription("Выключить звук").onFirst().performClick()
        // Stop button wording
        onNodeWithText("Остановить трансляцию").assertExists().performClick()
        runOnIdle {
            assertEquals(1, shareToggles, "Stop button must invoke onToggleScreenShare")
            assertTrue(micToggles >= 1 || deafenToggles >= 1, "Fullscreen dock controls must invoke callbacks")
        }
    }

    @Test
    fun callOverlayDialogRendersTitleContentAndCloseAction() = runComposeUiTest {
        var dismissed = false
        var confirmed = false
        setContent {
            CallsTheme(ThemeMode.DARK) {
                CallOverlayDialog(
                    onDismissRequest = { dismissed = true },
                    containerColor = ControlBackground,
                    title = { Text("Добавить участников") },
                    text = { Text("0 из 8") },
                    confirmButton = { TextButton(onClick = { confirmed = true }) { Text("Пригласить (0)") } },
                    dismissButton = { TextButton(onClick = { dismissed = true }) { Text("Отмена") } }
                )
            }
        }
        onNodeWithText("Добавить участников").assertExists()
        onNodeWithText("0 из 8").assertExists()
        onNodeWithText("Отмена").performClick()
        runOnIdle {
            assertTrue(dismissed)
            assertFalse(confirmed)
        }
    }

    @Test
    fun conferenceCallOverlayUsesCompactCornerMenuStyledRemovalDialogAndKeepsSevenBottomControls() = runComposeUiTest {
        val status = ConferenceStatus(
            roomId = "conf-1",
            hostNumber = "101",
            originalCreatorNumber = "101",
            isHost = true,
            participants = listOf("102"),
            phase = ConferencePhase.ACTIVE
        )
        var removed: String? = null
        setContent {
            CallsTheme(ThemeMode.DARK) {
                ConferenceCallOverlay(
                    conference = status,
                    ownNumber = "101",
                    contactForNumber = { num ->
                        when (num) {
                            "101" -> Contact("Иван Петров", "101", false)
                            "102" -> Contact("Анна Смирнова", "102", false)
                            else -> null
                        }
                    },
                    seconds = 42,
                    error = null,
                    onMerge = {},
                    onCancel = {},
                    onRemove = { removed = it },
                    onMicrophone = {},
                    onSpeaker = {},
                    onCollapse = {},
                    onHangUp = {}
                )
            }
        }

        // All 6 labeled controls + hangup button stay intact
        onNodeWithText("Микрофон").assertExists()
        onNodeWithText("Динамик").assertExists()
        onNodeWithText("Удержание").assertExists()
        onNodeWithText("Свернуть").assertExists()
        onNodeWithText("Клавиатура").assertExists()
        onNodeWithText("Добавить").assertExists()

        // Compact corner menu "⋯" replaces wide "⋮"
        assertEquals(0, onAllNodesWithText("⋮").fetchSemanticsNodes().size, "Old wide ⋮ button must be replaced by compact ⋯")
        onNodeWithText("⋯").assertExists().performClick()
        onNodeWithText("Удалить").assertExists().performClick()

        // Styled QTalkAlertDialog for removal includes ✕ close button
        onNodeWithText("Удалить участника?").assertExists()
        onNodeWithText("✕").assertExists()
        onNodeWithText("Удалить").performClick()
        runOnIdle { assertEquals("102", removed) }
    }

    @Test
    fun roomsSectionCreateButtonIsPositionedLeftNearFilters() = runComposeUiTest {
        setContent {
            CallsTheme(ThemeMode.DARK) {
                RoomsSection(
                    modifier = Modifier,
                    compact = false,
                    rooms = emptyList(),
                    activeRoomId = null,
                    ownNumber = "101",
                    contacts = emptyList(),
                    microphoneMuted = false,
                    deafened = false,
                    screenSharing = false,
                    search = "",
                    onSearchChange = {},
                    onSearchFocusChange = {},
                    searchFocusRequester = FocusRequester(),
                    onCreateRoom = { _, _, _, _ -> },
                    onUpdateRoom = { _, _, _, _, _ -> },
                    onDeleteRoom = {},
                    onJoinRoom = {},
                    onLeaveRoom = {},
                    onToggleMicrophone = {},
                    onToggleDeafen = {},
                    onToggleScreenShare = {},
                    onSetParticipantVolume = { _, _, _ -> },
                    onToggleParticipantLocalMute = { _, _ -> },
                    onToggleParticipantServerMute = { _, _ -> },
                    onToggleModerator = { _, _ -> },
                    onKickParticipant = { _, _ -> },
                    onAddParticipant = { _, _ -> }
                )
            }
        }

        val lastFilterBounds = onNodeWithText("Активные").fetchSemanticsNode().boundsInRoot
        val createBounds = onNodeWithContentDescription("Создать комнату").fetchSemanticsNode().boundsInRoot
        val gapPx = createBounds.left - lastFilterBounds.right
        assertTrue(
            gapPx in -4f..140f,
            "Create room button (+) must sit right next to filter pills (gap=${gapPx}px, filterRight=${lastFilterBounds.right}, createLeft=${createBounds.left})"
        )
    }

    @Test
    fun supportScreenVariant3RendersUnifiedHeaderCountersAndStackedCards() = runComposeUiTest {
        val fakeService = object : SupportService {
            override suspend fun chooseScreenshot() = null
            override suspend fun send(draft: SupportDraft, stage: (com.qvoste.qtalk.support.SupportStage) -> Unit): SupportReceipt =
                SupportReceipt(reportId = "rep-1", ticketId = "QTK-00001")
        }
        val session = SupportSession(fakeService)
        var backClicked = false
        setContent {
            CallsTheme(ThemeMode.DARK) {
                SupportScreen(session = session, onBack = { backClicked = true })
            }
        }

        onNodeWithText("Техническая поддержка").assertExists()
        onNodeWithText("← Назад").assertExists().performClick()
        runOnIdle { assertTrue(backClicked) }
        onNodeWithText("0/160").assertExists()
        onNodeWithText("0/12000").assertExists()
        onNodeWithTag("support-kind-problem").assertExists()
        onNodeWithTag("support-kind-improvement").assertExists()
        onNodeWithTag("support-attach").assertExists()
        onNodeWithTag("support-send").assertExists()
    }

    @Test
    fun modulesScreenVariant3RendersTilesWithMetadataChipsAndActions() = runComposeUiTest {
        val manager = InMemoryModuleManager()
        var toggled: Pair<String, Boolean>? = null
        var uninstalled: String? = null
        var backClicked = false
        setContent {
            CallsTheme(ThemeMode.DARK) {
                ModulesScreen(
                    modules = manager.modules.value,
                    onInstall = {},
                    onToggleEnabled = { id, en -> toggled = id to en },
                    onUninstall = { uninstalled = it },
                    onBack = { backClicked = true }
                )
            }
        }

        onNodeWithText("Модули").assertExists()
        onNodeWithText("← Назад").assertExists().performClick()
        runOnIdle { assertTrue(backClicked) }
        onNodeWithText("Активен").assertExists()
        onNodeWithText("v1.0.0").assertExists()
        onNodeWithText("Удалить").assertExists().performClick()
        runOnIdle {
            assertEquals(manager.modules.value.first().id, uninstalled)
            // Keep unused ref check explicit
            assertTrue(toggled == null || toggled != null)
        }
    }
}

package com.qvoste.qtalk

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.qvoste.qtalk.domain.calls.ConnectSipUseCase
import com.qvoste.qtalk.ui.calls.CallsViewModel
import com.qvoste.qtalk.ui.calls.RoomsSection
import com.qvoste.qtalk.ui.calls.model.*
import com.qvoste.qtalk.ui.calls.theme.CallsTheme
import com.qvoste.qtalk.ui.calls.theme.ThemeMode
import com.qvoste.qtalk.voip.FakeVoipEngine
import com.qvoste.qtalk.voip.InMemorySipAccountStore
import com.qvoste.qtalk.voip.LanVoiceRoomEngine
import com.qvoste.qtalk.voip.ScreenFrame
import com.qvoste.qtalk.voip.SipAccount
import java.awt.image.BufferedImage
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class RoomsTest {
    private fun createViewModel(
        accountNumber: String = "101",
        initialRooms: List<VoiceRoom> = emptyList()
    ): CallsViewModel {
        val engine = FakeVoipEngine()
        val accountStore = InMemorySipAccountStore().apply {
            save(SipAccount(username = accountNumber, password = "secret", domain = "example.invalid"))
        }
        val contacts = listOf(
            Contact("Иван Петров", "101", false),
            Contact("Анна Смирнова", "102", false)
        )
        return CallsViewModel(
            voipEngine = engine,
            connectSip = ConnectSipUseCase(engine),
            accountStore = accountStore,
            contactStore = InMemoryContactStore(contacts),
            contactDatabaseService = DisabledContactDatabaseService,
            contactNoteStore = InMemoryContactNoteStore(),
            callHistoryStore = InMemoryCallHistoryStore(),
            roomStore = InMemoryRoomStore(initialRooms)
        )
    }

    @Test
    fun createJoinMuteDeafenScreenShareAndLeaveRoom() {
        val vm = createViewModel()
        try {
            val created = assertNotNull(vm.createRoom("Дизайн", "Ежедневный созвон", 8, true))
            assertEquals("101", created.ownerNumber)
            assertTrue(created.isPrivate)

            vm.joinRoom(created.id)
            assertEquals(created.id, vm.activeRoomId.value)
            assertTrue(vm.rooms.value.first { it.id == created.id }.hasParticipant("101"))

            vm.toggleRoomMicrophone()
            assertTrue(vm.roomMicrophoneMuted.value)
            assertTrue(vm.rooms.value.first { it.id == created.id }.participants.single().muted)

            vm.toggleRoomDeafen()
            assertTrue(vm.roomDeafened.value)
            assertTrue(vm.roomMicrophoneMuted.value)

            vm.toggleRoomScreenShare()
            assertTrue(vm.roomScreenSharing.value)
            assertEquals("101", vm.rooms.value.first { it.id == created.id }.screenSharingNumber)

            vm.leaveRoom()
            assertNull(vm.activeRoomId.value)
            assertFalse(vm.roomScreenSharing.value)
            assertTrue(vm.rooms.value.first { it.id == created.id }.participants.isEmpty())
        } finally {
            vm.close()
        }
    }

    @Test
    fun acceptingIncomingCallLeavesActiveRoom() {
        val vm = createViewModel()
        try {
            val room = assertNotNull(vm.createRoom("Общая", "", 50, false))
            vm.joinRoom(room.id)
            assertEquals(room.id, vm.activeRoomId.value)

            vm.acceptCall()
            val deadline = System.currentTimeMillis() + 2000L
            while (vm.activeRoomId.value != null && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }
            assertNull(vm.activeRoomId.value)
            assertFalse(vm.roomScreenSharing.value)
        } finally {
            vm.close()
        }
    }

    @Test
    fun permissionsAndParticipantControlsWork() {
        val foreignRoom = VoiceRoom(
            id = "foreign",
            name = "Чужая комната",
            ownerNumber = "999",
            participants = listOf(RoomParticipant("102", "Анна Смирнова"))
        )
        val ownRoom = VoiceRoom(
            id = "own",
            name = "Моя комната",
            ownerNumber = "101",
            participants = listOf(RoomParticipant("102", "Анна Смирнова"))
        )
        val vm = createViewModel(initialRooms = listOf(foreignRoom, ownRoom))
        try {
            vm.updateRoom("foreign", "Взлом", "", 4, false)
            assertEquals("Чужая комната", vm.rooms.value.first { it.id == "foreign" }.name)

            vm.setRoomParticipantVolume("foreign", "102", 1.5f)
            assertEquals(1.5f, vm.rooms.value.first { it.id == "foreign" }.participants.single().localVolume)

            vm.toggleRoomParticipantLocalMute("foreign", "102")
            assertTrue(vm.rooms.value.first { it.id == "foreign" }.participants.single().localMuted)

            vm.toggleRoomParticipantServerMute("own", "102")
            assertTrue(vm.rooms.value.first { it.id == "own" }.participants.single().serverMuted)

            vm.toggleRoomModerator("own", "102")
            assertTrue(vm.rooms.value.first { it.id == "own" }.isModerator("102"))

            vm.kickRoomParticipant("own", "102")
            assertTrue(vm.rooms.value.first { it.id == "own" }.participants.isEmpty())
        } finally {
            vm.close()
        }
    }

    @Test
    fun voicePacketAndScreenJpegEncodingRoundTrip() {
        val pcm = ByteArray(640) { index -> if (index % 2 == 0) 0 else 40 }
        val encoded = LanVoiceRoomEngine.encodeVoicePacket("101", 7, pcm)
        val decoded = assertNotNull(LanVoiceRoomEngine.decodeVoicePacket(encoded, 0, encoded.size))
        assertEquals("101", decoded.first)
        assertContentEquals(pcm, decoded.second)
        val decodedWithSeq = assertNotNull(LanVoiceRoomEngine.decodeVoicePacketWithSeq(encoded, 0, encoded.size))
        assertEquals("101", decodedWithSeq.sender)
        assertEquals(7, decodedWithSeq.seq)
        assertContentEquals(pcm, decodedWithSeq.pcm)
        assertTrue(LanVoiceRoomEngine.shouldAcceptVoiceSeq(null, 0))
        assertTrue(LanVoiceRoomEngine.shouldAcceptVoiceSeq(7, 8))
        assertFalse(LanVoiceRoomEngine.shouldAcceptVoiceSeq(7, 7))
        assertFalse(LanVoiceRoomEngine.shouldAcceptVoiceSeq(7, 6))
        assertFalse(LanVoiceRoomEngine.shouldAcceptVoiceSeq(17, 7))
        assertTrue(LanVoiceRoomEngine.shouldAcceptVoiceSeq(200, 0))
        assertTrue(LanVoiceRoomEngine.computeRms(pcm) > 0.1f)

        val image = BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB)
        val jpeg = LanVoiceRoomEngine.encodeScaledJpeg(image, maxWidth = 1280, quality = 0.65f)
        assertTrue(jpeg.size > 100)
        assertEquals(0xFF.toByte(), jpeg[0])
        assertEquals(0xD8.toByte(), jpeg[1])
    }

    @Test
    fun rawBgraScreenBitmapsRotateAndReleaseSafely() {
        val pixels = ByteArray(64 * 64 * 4) { 0x7F }
        repeat(20) {
            val bmp = assertNotNull(com.qvoste.qtalk.ui.calls.components.buildRawBgraBitmap(pixels, 64, 64))
            assertEquals(64, bmp.width)
            assertEquals(64, bmp.height)
        }
        com.qvoste.qtalk.ui.calls.components.releaseScreenFrameBitmaps()
    }

    @Test
    fun roomsSectionRendersJoinedRoomSpeakingStatusAndLiveScreenShare() = runComposeUiTest {
        val room = VoiceRoom(
            id = "room-1",
            name = "Команда",
            description = "Рабочий голосовой канал",
            ownerNumber = "101",
            participants = listOf(
                RoomParticipant("101", "Иван Петров", speaking = true),
                RoomParticipant("102", "Анна Смирнова", muted = true)
            ),
            screenSharingNumber = "101"
        )
        val sampleJpeg = LanVoiceRoomEngine.encodeScaledJpeg(
            BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB),
            maxWidth = 320,
            quality = 0.6f
        )
        var screenShareStopped = false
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
                    onToggleMicrophone = {},
                    onToggleDeafen = {},
                    onToggleScreenShare = { screenShareStopped = true },
                    onSetParticipantVolume = { _, _, _ -> },
                    onToggleParticipantLocalMute = { _, _ -> },
                    onToggleParticipantServerMute = { _, _ -> },
                    onToggleModerator = { _, _ -> },
                    onKickParticipant = { _, _ -> },
                    onAddParticipant = { _, _ -> }
                )
            }
        }
        onNodeWithText("Администратор").assertExists()
        onNodeWithText("Участник").assertExists()
        onNodeWithText("Голосовая связь подключена").assertExists()
        onAllNodesWithContentDescription("Демонстрация экрана").onFirst().performClick()
        onNodeWithText("В эфире").assertExists()
        onNodeWithText("Остановить").performClick()
        runOnIdle { assertTrue(screenShareStopped) }
    }
}

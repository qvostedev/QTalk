package com.qvoste.qtalk.voip

import com.qvoste.qtalk.ui.calls.model.VoiceRoom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class ScreenFrame(
    val sharerNumber: String,
    val bytes: ByteArray,
    val width: Int = 0,
    val height: Int = 0,
    val isRawBgra: Boolean = false,
    val codecLabel: String = "",
    val frameId: Long = 0L,
    val decodedBitmap: Any? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ScreenFrame) return false
        if (frameId != 0L || other.frameId != 0L) {
            return frameId == other.frameId && sharerNumber == other.sharerNumber
        }
        return sharerNumber == other.sharerNumber &&
            width == other.width &&
            height == other.height &&
            isRawBgra == other.isRawBgra &&
            codecLabel == other.codecLabel &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        if (frameId != 0L) return 31 * sharerNumber.hashCode() + frameId.hashCode()
        var result = sharerNumber.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + isRawBgra.hashCode()
        result = 31 * result + codecLabel.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

interface VoiceRoomEngine {
    val remoteRooms: StateFlow<List<VoiceRoom>>
    val localSpeaking: StateFlow<Boolean>
    val screenFrame: StateFlow<ScreenFrame?>
    val activeNativeViewerHandle: StateFlow<Long>
    val kickedFromRoomId: StateFlow<String?>

    fun start(ownNumber: String, ownName: String, ownAvatarUrl: String, ownTelegram: String)
    fun updateIdentity(ownNumber: String, ownName: String, ownAvatarUrl: String, ownTelegram: String)
    fun publishOwnedRooms(rooms: List<VoiceRoom>, deletedRoomIds: Set<String>)
    fun setJoinedRoom(roomId: String?, muted: Boolean, deafened: Boolean, screenSharing: Boolean)
    fun setParticipantAudio(participantNumber: String, localVolume: Float, localMuted: Boolean)
    fun setAudioDevices(inputDeviceName: String?, outputDeviceName: String?) = Unit
    fun setAudioGain(micSensitivity: Float, speakerVolume: Float, noiseSuppression: Boolean, agc: Boolean) = Unit
    fun setDiscoverySubnetHint(hostOrIp: String?) = Unit
    fun setAudioSuspended(suspended: Boolean)
    fun clearKickedNotice()
    fun stop()
}

object NoOpVoiceRoomEngine : VoiceRoomEngine {
    override val remoteRooms: StateFlow<List<VoiceRoom>> = MutableStateFlow(emptyList())
    override val localSpeaking: StateFlow<Boolean> = MutableStateFlow(false)
    override val screenFrame: StateFlow<ScreenFrame?> = MutableStateFlow(null)
    override val activeNativeViewerHandle: StateFlow<Long> = MutableStateFlow(0L)
    override val kickedFromRoomId: StateFlow<String?> = MutableStateFlow(null)

    override fun start(ownNumber: String, ownName: String, ownAvatarUrl: String, ownTelegram: String) = Unit
    override fun updateIdentity(ownNumber: String, ownName: String, ownAvatarUrl: String, ownTelegram: String) = Unit
    override fun publishOwnedRooms(rooms: List<VoiceRoom>, deletedRoomIds: Set<String>) = Unit
    override fun setJoinedRoom(roomId: String?, muted: Boolean, deafened: Boolean, screenSharing: Boolean) = Unit
    override fun setParticipantAudio(participantNumber: String, localVolume: Float, localMuted: Boolean) = Unit
    override fun setAudioSuspended(suspended: Boolean) = Unit
    override fun clearKickedNotice() = Unit
    override fun stop() = Unit
}

package com.qvoste.qtalk.ui.calls.model

data class RoomParticipant(
    val number: String,
    val name: String,
    val avatarUrl: String = "",
    val telegram: String = "",
    val muted: Boolean = false,
    val serverMuted: Boolean = false,
    val deafened: Boolean = false,
    val speaking: Boolean = false,
    val localMuted: Boolean = false,
    val localVolume: Float = 1f
) {
    val effectiveMuted: Boolean get() = muted || serverMuted || deafened
}

data class VoiceRoom(
    val id: String,
    val name: String,
    val description: String = "",
    val ownerNumber: String = "",
    val moderatorNumbers: Set<String> = emptySet(),
    val serverMutedNumbers: Set<String> = emptySet(),
    val kickedNumbers: Set<String> = emptySet(),
    val maxParticipants: Int = 12,
    val isPrivate: Boolean = false,
    val participants: List<RoomParticipant> = emptyList(),
    val screenSharingNumber: String? = null
) {
    fun isOwner(userNumber: String): Boolean {
        val own = userNumber.normalizedContactNumber()
        return own.isNotBlank() && ownerNumber.normalizedContactNumber() == own
    }

    fun isModerator(userNumber: String): Boolean {
        val own = userNumber.normalizedContactNumber()
        return own.isNotBlank() && moderatorNumbers.any { it.normalizedContactNumber() == own }
    }

    fun canManage(userNumber: String): Boolean =
        ownerNumber.isBlank() || ownerNumber == "local" || isOwner(userNumber) || isModerator(userNumber)

    fun hasParticipant(userNumber: String): Boolean {
        val own = userNumber.normalizedContactNumber()
        return own.isNotBlank() && participants.any { it.number.normalizedContactNumber() == own }
    }
}

interface RoomStore {
    fun load(): List<VoiceRoom>
    fun save(rooms: List<VoiceRoom>)
}

class InMemoryRoomStore(initial: List<VoiceRoom> = emptyList()) : RoomStore {
    private var rooms: List<VoiceRoom> = initial
    override fun load(): List<VoiceRoom> = rooms
    override fun save(rooms: List<VoiceRoom>) {
        this.rooms = rooms
    }
}

internal fun defaultVoiceRooms(@Suppress("UNUSED_PARAMETER") ownNumber: String): List<VoiceRoom> = listOf(
    VoiceRoom(
        id = "room-general",
        name = "Общая комната",
        description = "Голосовой канал для команды",
        ownerNumber = "",
        maxParticipants = 50
    )
)

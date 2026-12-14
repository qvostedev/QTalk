package com.qvoste.qtalk.ui.calls.model

import java.util.prefs.Preferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class PreferencesRoomStore(
    private val preferences: Preferences = Preferences.userRoot().node("com/qvoste/qtalk/rooms")
) : RoomStore {
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<VoiceRoom> {
        val raw = preferences.get("roomsJson", "").trim()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.parseToJsonElement(raw).jsonArray.mapNotNull { element ->
                val obj = element.jsonObject
                val id = obj["id"]?.jsonPrimitive?.content?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val name = obj["name"]?.jsonPrimitive?.content?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val description = obj["description"]?.jsonPrimitive?.content.orEmpty()
                val ownerNumber = obj["ownerNumber"]?.jsonPrimitive?.content.orEmpty()
                val moderators = obj["moderatorNumbers"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }
                    ?.toSet()
                    .orEmpty()
                val maxParticipants = (obj["maxParticipants"]?.jsonPrimitive?.intOrNull ?: 12).coerceIn(2, 50)
                val isPrivate = obj["isPrivate"]?.jsonPrimitive?.booleanOrNull ?: false
                val participants = obj["participants"]?.jsonArray?.mapNotNull { entry ->
                    val p = entry.jsonObject
                    val number = p["number"]?.jsonPrimitive?.content?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    RoomParticipant(
                        number = number,
                        name = p["name"]?.jsonPrimitive?.content.orEmpty().ifBlank { number },
                        avatarUrl = p["avatarUrl"]?.jsonPrimitive?.content.orEmpty(),
                        telegram = p["telegram"]?.jsonPrimitive?.content.orEmpty(),
                        muted = p["muted"]?.jsonPrimitive?.booleanOrNull ?: false,
                        serverMuted = p["serverMuted"]?.jsonPrimitive?.booleanOrNull ?: false,
                        deafened = p["deafened"]?.jsonPrimitive?.booleanOrNull ?: false,
                        localMuted = p["localMuted"]?.jsonPrimitive?.booleanOrNull ?: false,
                        localVolume = (p["localVolume"]?.jsonPrimitive?.floatOrNull ?: 1f).coerceIn(0f, 2f)
                    )
                }.orEmpty()
                VoiceRoom(
                    id = id,
                    name = name,
                    description = description,
                    ownerNumber = ownerNumber,
                    moderatorNumbers = moderators,
                    maxParticipants = maxParticipants,
                    isPrivate = isPrivate,
                    participants = participants
                )
            }
        }.getOrDefault(emptyList())
    }

    override fun save(rooms: List<VoiceRoom>) {
        val payload = JsonArray(
            rooms.map { room ->
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive(room.id),
                        "name" to JsonPrimitive(room.name),
                        "description" to JsonPrimitive(room.description),
                        "ownerNumber" to JsonPrimitive(room.ownerNumber),
                        "moderatorNumbers" to JsonArray(room.moderatorNumbers.map(::JsonPrimitive)),
                        "maxParticipants" to JsonPrimitive(room.maxParticipants),
                        "isPrivate" to JsonPrimitive(room.isPrivate),
                        "participants" to JsonArray(
                            room.participants.map { p ->
                                JsonObject(
                                    mapOf(
                                        "number" to JsonPrimitive(p.number),
                                        "name" to JsonPrimitive(p.name),
                                        "avatarUrl" to JsonPrimitive(p.avatarUrl),
                                        "telegram" to JsonPrimitive(p.telegram),
                                        "muted" to JsonPrimitive(p.muted),
                                        "serverMuted" to JsonPrimitive(p.serverMuted),
                                        "deafened" to JsonPrimitive(p.deafened),
                                        "localMuted" to JsonPrimitive(p.localMuted),
                                        "localVolume" to JsonPrimitive(p.localVolume)
                                    )
                                )
                            }
                        )
                    )
                )
            }
        )
        preferences.put("roomsJson", payload.toString())
        preferences.flush()
    }
}

package com.qvoste.qtalk.voip

import com.qvoste.qtalk.modules.DesktopModuleManager
import com.qvoste.qtalk.modules.InMemoryModuleManager
import com.qvoste.qtalk.modules.ModuleManager
import com.qvoste.qtalk.modules.SCREEN_SHARE_HD_MODULE_ID
import com.qvoste.qtalk.support.AppLog
import com.qvoste.qtalk.ui.calls.components.buildRawBgraBitmap
import com.qvoste.qtalk.ui.calls.components.releaseScreenFrameBitmaps
import com.qvoste.qtalk.ui.calls.model.RoomParticipant
import com.qvoste.qtalk.ui.calls.model.VoiceRoom
import com.qvoste.qtalk.ui.calls.model.normalizedContactNumber
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.Robot
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Logger
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class LanVoiceRoomEngine(
    private val discoveryPort: Int = DEFAULT_DISCOVERY_PORT,
    private val enableAudioHardware: Boolean = true,
    private val enableScreenCapture: Boolean = true,
    private val moduleManager: ModuleManager = InMemoryModuleManager()
) : VoiceRoomEngine {
    private val logger = Logger.getLogger(LanVoiceRoomEngine::class.java.name)
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val instanceId = UUID.randomUUID().toString()

    private val _remoteRooms = MutableStateFlow<List<VoiceRoom>>(emptyList())
    override val remoteRooms = _remoteRooms.asStateFlow()
    private val _localSpeaking = MutableStateFlow(false)
    override val localSpeaking = _localSpeaking.asStateFlow()
    private val _screenFrame = MutableStateFlow<ScreenFrame?>(null)
    override val screenFrame = _screenFrame.asStateFlow()
    private val _activeNativeViewerHandle = MutableStateFlow(0L)
    override val activeNativeViewerHandle = _activeNativeViewerHandle.asStateFlow()
    private val _kickedFromRoomId = MutableStateFlow<String?>(null)
    override val kickedFromRoomId = _kickedFromRoomId.asStateFlow()

    @Volatile private var started = false
    @Volatile private var ownNumber = ""
    @Volatile private var ownName = ""
    @Volatile private var ownAvatarUrl = ""
    @Volatile private var ownTelegram = ""
    @Volatile private var joinedRoomId: String? = null
    @Volatile private var muted = false
    @Volatile private var deafened = false
    @Volatile private var screenSharing = false
    @Volatile private var serverMutedByRoom = false
    @Volatile private var audioSuspended = false
    @Volatile private var ownedRooms: List<VoiceRoom> = emptyList()
    @Volatile private var deletedRoomIds: Set<String> = emptySet()
    @Volatile private var preferredInputDeviceName: String? = null
    @Volatile private var preferredOutputDeviceName: String? = null
    @Volatile private var roomMicSensitivity: Float = 0.5f
    @Volatile private var roomSpeakerVolume: Float = 0.8f
    @Volatile private var roomNoiseSuppression: Boolean = true
    @Volatile private var roomAgc: Boolean = true
    @Volatile private var subnetHintPrefix: String? = null
    @Volatile private var lastSubnetSweepNanos: Long = 0L
    @Volatile private var loggedDiscoveryTargets = false
    private val unicastPeerIps = ConcurrentHashMap.newKeySet<String>()

    private data class LocalAudioPref(val volume: Float = 1f, val muted: Boolean = false)
    private val audioPrefs = ConcurrentHashMap<String, LocalAudioPref>()

    private data class PeerBeacon(
        val instanceId: String,
        val ip: InetAddress,
        val number: String,
        val name: String,
        val avatarUrl: String,
        val telegram: String,
        val roomId: String,
        val muted: Boolean,
        val deafened: Boolean,
        val speaking: Boolean,
        val screenSharing: Boolean,
        val voicePort: Int,
        val screenPort: Int,
        val screenProto: Int,
        val rooms: List<VoiceRoom>,
        val deletedRooms: Set<String>,
        val lastSeenNanos: Long
    )

    private val peers = ConcurrentHashMap<String, PeerBeacon>()
    private val incomingQueues = ConcurrentHashMap<String, ArrayDeque<ByteArray>>()
    private val lastAcceptedVoiceSeq = ConcurrentHashMap<String, Int>()
    private val incomingSpeechNanos = ConcurrentHashMap<String, Long>()

    @Volatile private var discoverySocket: DatagramSocket? = null
    @Volatile private var voiceSocket: DatagramSocket? = null
    @Volatile private var voicePort: Int = 0
    @Volatile private var screenServer: ServerSocket? = null
    @Volatile private var hdScreenHost: FfmpegScreenShare.HostSession? = null
    @Volatile private var nativeHostHandle: Long = 0L
    @Volatile private var nativeViewerHandle: Long = 0L
    @Volatile private var screenPort: Int = 0
    @Volatile private var screenProto: Int = 0
    @Volatile private var latestScreenJpeg: ByteArray? = null
    private val screenViewers = CopyOnWriteArrayList<DataOutputStream>()

    private var discoveryListenJob: Job? = null
    private var discoveryBroadcastJob: Job? = null
    private var voiceReceiveJob: Job? = null
    private var voiceCaptureJob: Job? = null
    private var voicePlaybackJob: Job? = null
    private var screenCaptureJob: Job? = null
    private var screenAcceptJob: Job? = null
    private var screenReceiveJob: Job? = null
    @Volatile private var watchingTarget: String? = null

    override fun start(ownNumber: String, ownName: String, ownAvatarUrl: String, ownTelegram: String) {
        updateIdentity(ownNumber, ownName, ownAvatarUrl, ownTelegram)
        if (started) return
        started = true
        runCatching {
            val vSocket = DatagramSocket(0).apply { soTimeout = 120 }
            voiceSocket = vSocket
            voicePort = vSocket.localPort
        }.onFailure { logger.warning("Voice room UDP socket failed: ${it.message}") }

        runCatching {
            val dSocket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                soTimeout = 400
                bind(InetSocketAddress(discoveryPort))
            }
            discoverySocket = dSocket
        }.onFailure { logger.warning("Room discovery listener unavailable on $discoveryPort: ${it.message}") }

        discoveryListenJob = scope.launch { listenDiscoveryLoop() }
        discoveryBroadcastJob = scope.launch { broadcastDiscoveryLoop() }
        voiceReceiveJob = scope.launch { receiveVoiceLoop() }
        loadPersistedPeerIps()
    }

    override fun updateIdentity(ownNumber: String, ownName: String, ownAvatarUrl: String, ownTelegram: String) {
        this.ownNumber = ownNumber.normalizedContactNumber().ifBlank { ownNumber.ifBlank { "local" } }
        this.ownName = ownName.ifBlank { this.ownNumber }
        this.ownAvatarUrl = ownAvatarUrl
        this.ownTelegram = ownTelegram
    }

    override fun publishOwnedRooms(rooms: List<VoiceRoom>, deletedRoomIds: Set<String>) {
        this.ownedRooms = rooms
        this.deletedRoomIds = deletedRoomIds
        scope.launch { sendBeaconOnce() }
    }

    override fun setJoinedRoom(roomId: String?, muted: Boolean, deafened: Boolean, screenSharing: Boolean) {
        val roomChanged = joinedRoomId != roomId
        val shareChanged = this.screenSharing != screenSharing
        joinedRoomId = roomId
        this.muted = muted
        this.deafened = deafened
        this.screenSharing = screenSharing && roomId != null

        if (roomId == null) {
            serverMutedByRoom = false
            _localSpeaking.value = false
            incomingQueues.clear()
            lastAcceptedVoiceSeq.clear()
            stopVoiceStreams()
            stopScreenCapture()
            stopScreenReceiver()
            _screenFrame.value = null
            releaseScreenFrameBitmaps()
        } else {
            if (roomChanged) {
                incomingQueues.clear()
                lastAcceptedVoiceSeq.clear()
                stopScreenReceiver()
                _screenFrame.value = null
            }
            if (!audioSuspended) ensureVoiceStreams()
            if (this.screenSharing) {
                if (shareChanged || screenCaptureJob?.isActive != true) {
                    stopScreenReceiver()
                    startScreenCapture()
                }
            } else {
                stopScreenCapture()
                if (shareChanged && _screenFrame.value?.sharerNumber == ownNumber) {
                    _screenFrame.value = null
                }
            }
        }
        rebuildRemoteRooms()
        scope.launch { sendBeaconOnce() }
    }

    override fun setParticipantAudio(participantNumber: String, localVolume: Float, localMuted: Boolean) {
        val key = participantNumber.normalizedContactNumber().ifBlank { participantNumber }
        audioPrefs[key] = LocalAudioPref(localVolume.coerceIn(0f, 2f), localMuted)
    }

    override fun setAudioDevices(inputDeviceName: String?, outputDeviceName: String?) {
        val changed = preferredInputDeviceName != inputDeviceName || preferredOutputDeviceName != outputDeviceName
        preferredInputDeviceName = inputDeviceName
        preferredOutputDeviceName = outputDeviceName
        if (changed && joinedRoomId != null && !audioSuspended) {
            stopVoiceStreams()
            ensureVoiceStreams()
        }
    }

    override fun setAudioGain(micSensitivity: Float, speakerVolume: Float, noiseSuppression: Boolean, agc: Boolean) {
        roomMicSensitivity = micSensitivity.coerceIn(0f, 1f)
        roomSpeakerVolume = speakerVolume.coerceIn(0f, 1f)
        roomNoiseSuppression = noiseSuppression
        roomAgc = agc
    }

    override fun setDiscoverySubnetHint(hostOrIp: String?) {
        val raw = hostOrIp?.trim()?.takeIf(String::isNotBlank) ?: return
        scope.launch {
            runCatching {
                val addr = InetAddress.getByName(raw)
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    val parts = addr.hostAddress.split('.')
                    if (parts.size == 4) {
                        val prefix = "${parts[0]}.${parts[1]}.${parts[2]}."
                        if (subnetHintPrefix != prefix) {
                            subnetHintPrefix = prefix
                            AppLog.info("event=room_vpn_subnet_hint prefix=${prefix}0/24")
                            sweepSubnetHint(prefix)
                        }
                    }
                }
            }
        }
    }

    override fun setAudioSuspended(suspended: Boolean) {
        if (audioSuspended == suspended) return
        audioSuspended = suspended
        if (suspended) {
            _localSpeaking.value = false
            lastAcceptedVoiceSeq.clear()
            stopVoiceStreams()
        } else if (joinedRoomId != null) {
            ensureVoiceStreams()
        }
    }

    override fun clearKickedNotice() {
        _kickedFromRoomId.value = null
    }

    override fun stop() {
        started = false
        joinedRoomId = null
        screenSharing = false
        lastAcceptedVoiceSeq.clear()
        stopVoiceStreams()
        stopScreenCapture()
        stopScreenReceiver()
        discoveryListenJob?.cancel()
        discoveryBroadcastJob?.cancel()
        voiceReceiveJob?.cancel()
        runCatching { discoverySocket?.close() }
        runCatching { voiceSocket?.close() }
        discoverySocket = null
        voiceSocket = null
        scope.cancel()
    }

    private suspend fun broadcastDiscoveryLoop() {
        while (scope.isActive && started) {
            sendBeaconOnce()
            rebuildRemoteRooms()
            val prefix = subnetHintPrefix
            if (prefix != null && peers.isEmpty()) {
                val now = System.nanoTime()
                if (now - lastSubnetSweepNanos >= SUBNET_SWEEP_INTERVAL_NANOS) {
                    sweepSubnetHint(prefix)
                }
            }
            delay(BEACON_INTERVAL_MS)
        }
    }

    private fun loadPersistedPeerIps() {
        val rawList = mutableListOf<String>()
        System.getProperty("qtalk.roomPeers")?.split(',', ';', ' ')?.forEach { rawList.add(it) }
        System.getenv("QTALK_ROOM_PEERS")?.split(',', ';', ' ')?.forEach { rawList.add(it) }
        runCatching {
            val file = peerCacheFile()
            if (Files.isRegularFile(file)) {
                Files.readAllLines(file).forEach { rawList.add(it) }
            }
        }
        val ownIps = localIpv4Addresses()
        for (item in rawList) {
            val ip = item.trim()
            if (isValidUnicastIpv4(ip) && ip !in ownIps) {
                unicastPeerIps.add(ip)
            }
        }
    }

    private fun rememberUnicastPeer(ip: String) {
        if (!isValidUnicastIpv4(ip)) return
        if (ip in localIpv4Addresses()) return
        if (unicastPeerIps.add(ip)) {
            runCatching {
                val file = peerCacheFile()
                Files.createDirectories(file.parent)
                Files.writeString(file, unicastPeerIps.sorted().joinToString("\n") + "\n")
            }
        }
    }

    private fun peerCacheFile(): Path =
        Path.of(System.getProperty("user.home"), ".qtalk", "room-peers.txt")

    private fun localIpv4Addresses(): Set<String> {
        val result = hashSetOf("127.0.0.1")
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                for (ia in nif.interfaceAddresses) {
                    val addr = ia.address as? Inet4Address ?: continue
                    result.add(addr.hostAddress)
                }
            }
        }
        return result
    }

    private suspend fun sweepSubnetHint(prefix: String) {
        lastSubnetSweepNanos = System.nanoTime()
        val payload = encodeBeacon().toByteArray(StandardCharsets.UTF_8)
        if (payload.size > MAX_BEACON_BYTES) return
        val socket = voiceSocket ?: return
        val ownIps = localIpv4Addresses()
        for (host in 1..254) {
            if (!scope.isActive || !started) return
            val ip = "$prefix$host"
            if (ip in ownIps) continue
            runCatching {
                val target = InetAddress.getByName(ip)
                socket.send(DatagramPacket(payload, payload.size, target, discoveryPort))
            }
            if (host % 32 == 0) delay(12)
        }
    }

    private fun sendBeaconTo(target: InetAddress) {
        val payload = encodeBeacon().toByteArray(StandardCharsets.UTF_8)
        if (payload.size > MAX_BEACON_BYTES) return
        val senderSocket = voiceSocket ?: return
        runCatching {
            senderSocket.send(DatagramPacket(payload, payload.size, target, discoveryPort))
        }
    }

    private fun sendBeaconOnce() {
        val payload = encodeBeacon().toByteArray(StandardCharsets.UTF_8)
        if (payload.size > MAX_BEACON_BYTES) return
        val senderSocket = voiceSocket ?: return
        // Send from each active IPv4 NIC to its subnet broadcast so Windows 11 with WSL/VPN
        // doesn't route 255.255.255.255 out the wrong virtual adapter.
        var sentPerNic = false
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) {
                    val localAddr = ia.address as? Inet4Address ?: continue
                    val broadcast = ia.broadcast as? Inet4Address ?: continue
                    runCatching {
                        DatagramSocket(0, localAddr).use { nicSock ->
                            nicSock.broadcast = true
                            nicSock.send(DatagramPacket(payload, payload.size, broadcast, discoveryPort))
                            sentPerNic = true
                        }
                    }
                }
            }
        }
        val targets = broadcastTargets()
        for (target in targets) {
            runCatching {
                val packet = DatagramPacket(payload, payload.size, target, discoveryPort)
                senderSocket.send(packet)
            }
        }
        // Also send unicast beacons to known cross-subnet / VPN peers
        for (peerIp in unicastPeerIps) {
            runCatching {
                val target = InetAddress.getByName(peerIp)
                senderSocket.send(DatagramPacket(payload, payload.size, target, discoveryPort))
            }
        }
        if (!loggedDiscoveryTargets) {
            loggedDiscoveryTargets = true
            AppLog.info("event=room_discovery_started port=$discoveryPort voicePort=$voicePort perNic=$sentPerNic unicast=${unicastPeerIps.size} targets=${targets.joinToString(",") { it.hostAddress }}")
        }
    }

    private fun broadcastTargets(): List<InetAddress> {
        val targets = linkedSetOf<InetAddress>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in nif.interfaceAddresses) {
                    val broadcast = addr.broadcast
                    if (broadcast is Inet4Address) targets.add(broadcast)
                }
            }
        }
        runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
        return targets.toList()
    }

    private suspend fun listenDiscoveryLoop() {
        val buffer = ByteArray(MAX_BEACON_BYTES)
        while (scope.isActive && started) {
            val socket = discoverySocket ?: run {
                delay(1_000)
                return
            }
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                val text = String(packet.data, packet.offset, packet.length, StandardCharsets.UTF_8)
                val beacon = decodeBeacon(text, packet.address) ?: continue
                if (beacon.instanceId == instanceId) continue
                val isNew = !peers.containsKey(beacon.instanceId)
                peers[beacon.instanceId] = beacon
                rememberUnicastPeer(packet.address.hostAddress)
                if (isNew) {
                    AppLog.info("event=room_peer_discovered number=${beacon.number} room=${beacon.roomId} voicePort=${beacon.voicePort} rooms=${beacon.rooms.size}")
                    // Immediately reply unicast so cross-subnet / VPN peers discover us without waiting
                    sendBeaconTo(packet.address)
                }
                rebuildRemoteRooms()
            } catch (_: SocketTimeoutException) {
                rebuildRemoteRooms()
            } catch (_: Exception) {
                if (!started) break
                delay(200)
            }
        }
    }

    private fun rebuildRemoteRooms() {
        val now = System.nanoTime()
        peers.entries.removeIf { now - it.value.lastSeenNanos > PEER_TTL_NANOS }

        val activePeers = peers.values.toList()
        val deletedByPeers = activePeers.flatMapTo(mutableSetOf()) { it.deletedRooms } + deletedRoomIds

        val roomDefinitions = linkedMapOf<String, VoiceRoom>()
        for (peer in activePeers) {
            for (room in peer.rooms) {
                if (room.id in deletedByPeers) continue
                roomDefinitions[room.id] = room
            }
        }

        val currentJoined = joinedRoomId
        var amServerMuted = false
        if (currentJoined != null) {
            val roomDef = roomDefinitions[currentJoined]
            if (roomDef != null) {
                if (ownNumber in roomDef.kickedNumbers) {
                    _kickedFromRoomId.value = currentJoined
                    setJoinedRoom(null, muted = muted, deafened = deafened, screenSharing = false)
                    return
                }
                amServerMuted = ownNumber in roomDef.serverMutedNumbers
            }
        }
        serverMutedByRoom = amServerMuted

        // Keep only the single newest beacon per normalized user number so one person
        // can NEVER appear in two rooms simultaneously (even across app restarts / multiple NICs).
        val latestPeerByNumber = linkedMapOf<String, PeerBeacon>()
        for (peer in activePeers) {
            val key = peer.number.normalizedContactNumber().ifBlank { peer.number }
            if (key.isBlank() || key == ownNumber) continue
            val prev = latestPeerByNumber[key]
            if (prev == null || peer.lastSeenNanos >= prev.lastSeenNanos) {
                latestPeerByNumber[key] = peer
            }
        }

        val participantsByRoom = mutableMapOf<String, MutableList<RoomParticipant>>()
        val sharerByRoom = mutableMapOf<String, PeerBeacon>()
        for (peer in latestPeerByNumber.values) {
            if (peer.roomId.isBlank() || peer.roomId in deletedByPeers) continue
            val roomDef = roomDefinitions[peer.roomId]
            val pref = audioPrefs[peer.number] ?: LocalAudioPref()
            val recentAudio = incomingSpeechNanos[peer.number]?.let { now - it < SPEECH_HOLD_NANOS } ?: false
            val isServerMuted = roomDef?.serverMutedNumbers?.contains(peer.number) == true
            val participant = RoomParticipant(
                number = peer.number,
                name = peer.name,
                avatarUrl = peer.avatarUrl,
                telegram = peer.telegram,
                muted = peer.muted,
                serverMuted = isServerMuted,
                deafened = peer.deafened,
                speaking = (peer.speaking || recentAudio) && !peer.muted && !peer.deafened && !isServerMuted,
                localMuted = pref.muted,
                localVolume = pref.volume
            )
            participantsByRoom.getOrPut(peer.roomId) { mutableListOf() }.add(participant)
            if (peer.screenSharing && peer.screenPort > 0) {
                sharerByRoom[peer.roomId] = peer
            }
        }

        val merged = roomDefinitions.values.map { room ->
            val remoteList = participantsByRoom[room.id].orEmpty().distinctBy { it.number }
            room.copy(
                participants = remoteList,
                screenSharingNumber = sharerByRoom[room.id]?.number
            )
        }
        _remoteRooms.value = merged

        if (currentJoined != null && !screenSharing) {
            val sharer = sharerByRoom[currentJoined]
            if (sharer != null) {
                ensureScreenReceiver(sharer.ip, sharer.screenPort, sharer.number, sharer.screenProto)
            } else {
                stopScreenReceiver()
                if (_screenFrame.value?.sharerNumber != ownNumber) {
                    _screenFrame.value = null
                }
            }
        }
    }

    private fun ensureVoiceStreams() {
        if (!enableAudioHardware) return
        if (voiceCaptureJob?.isActive != true) {
            voiceCaptureJob = scope.launch { captureVoiceLoop() }
        }
        if (voicePlaybackJob?.isActive != true) {
            voicePlaybackJob = scope.launch { playbackVoiceLoop() }
        }
    }

    private fun stopVoiceStreams() {
        voiceCaptureJob?.cancel()
        voiceCaptureJob = null
        voicePlaybackJob?.cancel()
        voicePlaybackJob = null
    }

    private fun openTargetLine(): Pair<TargetDataLine, AudioFormat>? {
        val mixers = orderedMixers(preferredInputDeviceName)
        for (format in CANDIDATE_FORMATS) {
            val info = DataLine.Info(TargetDataLine::class.java, format)
            for (mixer in mixers) {
                runCatching {
                    val m = AudioSystem.getMixer(mixer)
                    if (m.isLineSupported(info)) {
                        val line = m.getLine(info) as TargetDataLine
                        val frameBytes = ((format.sampleRate.toInt() / 50) * format.channels * 2).coerceAtLeast(640)
                        line.open(format, frameBytes * 4)
                        line.start()
                        AppLog.info("event=room_audio_capture_open device=${mixer.name} rate=${format.sampleRate.toInt()} ch=${format.channels}")
                        return line to format
                    }
                }
            }
            runCatching {
                if (AudioSystem.isLineSupported(info)) {
                    val line = AudioSystem.getLine(info) as TargetDataLine
                    val frameBytes = ((format.sampleRate.toInt() / 50) * format.channels * 2).coerceAtLeast(640)
                    line.open(format, frameBytes * 4)
                    line.start()
                    AppLog.info("event=room_audio_capture_open device=default rate=${format.sampleRate.toInt()} ch=${format.channels}")
                    return line to format
                }
            }
        }
        return null
    }

    private fun openSourceLine(): Pair<SourceDataLine, AudioFormat>? {
        val mixers = orderedMixers(preferredOutputDeviceName)
        for (format in CANDIDATE_FORMATS) {
            val info = DataLine.Info(SourceDataLine::class.java, format)
            for (mixer in mixers) {
                runCatching {
                    val m = AudioSystem.getMixer(mixer)
                    if (m.isLineSupported(info)) {
                        val line = m.getLine(info) as SourceDataLine
                        val frameBytes = ((format.sampleRate.toInt() / 50) * format.channels * 2).coerceAtLeast(640)
                        line.open(format, frameBytes * 10)
                        line.start()
                        AppLog.info("event=room_audio_playback_open device=${mixer.name} rate=${format.sampleRate.toInt()} ch=${format.channels}")
                        return line to format
                    }
                }
            }
            runCatching {
                if (AudioSystem.isLineSupported(info)) {
                    val line = AudioSystem.getLine(info) as SourceDataLine
                    val frameBytes = ((format.sampleRate.toInt() / 50) * format.channels * 2).coerceAtLeast(640)
                    line.open(format, frameBytes * 10)
                    line.start()
                    AppLog.info("event=room_audio_playback_open device=default rate=${format.sampleRate.toInt()} ch=${format.channels}")
                    return line to format
                }
            }
        }
        return null
    }

    private fun orderedMixers(preferredName: String?): List<javax.sound.sampled.Mixer.Info> {
        val all = AudioSystem.getMixerInfo().toList()
        val wanted = preferredName?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return all
        // Windows JavaSound truncates mixer names to 31 chars; match both full and 26-char prefix.
        val wantedPrefix = wanted.take(26)
        val matched = all.filter {
            val n = it.name.lowercase()
            n.contains(wanted) || wanted.contains(n) || (wantedPrefix.length >= 8 && n.startsWith(wantedPrefix))
        }
        return matched + all.filterNot { it in matched }
    }

    private suspend fun captureVoiceLoop() {
        var line: TargetDataLine? = null
        var seq = 0
        var lastSpokeNanos = 0L
        var loggedTx = false
        try {
            val opened = openTargetLine()
            if (opened == null) {
                AppLog.warn("event=room_audio_capture_failed reason=no_supported_line")
                return
            }
            line = opened.first
            val fmt = opened.second
            val hwRate = fmt.sampleRate.toInt()
            val hwChannels = fmt.channels
            val hwFrameBytes = (hwRate / 50) * hwChannels * 2
            val rawBuf = ByteArray(hwFrameBytes)
            val downsampler = RoomResampler(hwRate, 16_000)
            val captureDsp = RoomCaptureDsp()

            while (scope.isActive && joinedRoomId != null && !audioSuspended) {
                val read = line.read(rawBuf, 0, rawBuf.size)
                if (read != rawBuf.size) continue
                val monoHw = extractMonoSamples(rawBuf, hwChannels)
                val wireSamples = downsampler.process(monoHw, PCM_FRAME_BYTES / 2)
                captureDsp.process(
                    samples = wireSamples,
                    micSensitivity = roomMicSensitivity,
                    noiseSuppression = roomNoiseSuppression,
                    agc = roomAgc
                )
                val pcm = encodePcmLe(wireSamples)
                val rms = computeRms(pcm)
                val now = System.nanoTime()
                val canSpeak = !muted && !deafened && !serverMutedByRoom
                if (canSpeak && rms > SPEAKING_RMS_THRESHOLD) {
                    lastSpokeNanos = now
                }
                val speakingNow = canSpeak && (now - lastSpokeNanos < SPEECH_HOLD_NANOS)
                if (_localSpeaking.value != speakingNow) {
                    _localSpeaking.value = speakingNow
                }
                if (!canSpeak) continue
                val roomId = joinedRoomId ?: continue
                // Send to the single newest beacon per peer number in this room
                val targets = peers.values
                    .filter { it.roomId == roomId && it.voicePort > 0 && it.number != ownNumber }
                    .groupBy { it.number.normalizedContactNumber().ifBlank { it.number } }
                    .values
                    .mapNotNull { list -> list.maxByOrNull { it.lastSeenNanos } }
                if (targets.isEmpty()) continue
                val packetBytes = encodeVoicePacket(ownNumber, seq++, pcm)
                val socket = voiceSocket ?: continue
                for (peer in targets) {
                    runCatching {
                        socket.send(DatagramPacket(packetBytes, packetBytes.size, peer.ip, peer.voicePort))
                        if (!loggedTx) {
                            loggedTx = true
                            AppLog.info("event=room_voice_tx_started room=$roomId target=${peer.number} port=${peer.voicePort}")
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Exception) {
            AppLog.warn("event=room_audio_capture_error msg=${error.message}")
            logger.warning("Voice room capture unavailable: ${error.message}")
        } finally {
            _localSpeaking.value = false
            runCatching { line?.stop() }
            runCatching { line?.close() }
        }
    }

    private suspend fun receiveVoiceLoop() {
        val buffer = ByteArray(1024)
        while (scope.isActive && started) {
            val socket = voiceSocket ?: run {
                delay(200)
                return
            }
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                if (joinedRoomId == null || audioSuspended) continue
                val decoded = decodeVoicePacketWithSeq(packet.data, packet.offset, packet.length) ?: continue
                val sender = decoded.sender
                if (sender == ownNumber) continue
                if (!shouldAcceptVoiceSeq(lastAcceptedVoiceSeq[sender], decoded.seq)) continue
                lastAcceptedVoiceSeq[sender] = decoded.seq
                val pcm = decoded.pcm
                if (computeRms(pcm) > SPEAKING_RMS_THRESHOLD) {
                    incomingSpeechNanos[sender] = System.nanoTime()
                }
                val queue = incomingQueues.computeIfAbsent(sender) { ArrayDeque() }
                synchronized(queue) {
                    while (queue.size >= MAX_JITTER_FRAMES) queue.removeFirst()
                    queue.addLast(pcm)
                }
            } catch (_: SocketTimeoutException) {
                // Normal poll wakeup.
            } catch (_: Exception) {
                if (!started) break
                delay(50)
            }
        }
    }

    private suspend fun playbackVoiceLoop() {
        var line: SourceDataLine? = null
        val prevPriority = Thread.currentThread().priority
        try {
            runCatching { Thread.currentThread().priority = Thread.MAX_PRIORITY }
            val opened = openSourceLine()
            if (opened == null) {
                AppLog.warn("event=room_audio_playback_failed reason=no_supported_line")
                return
            }
            line = opened.first
            val fmt = opened.second
            val hwRate = fmt.sampleRate.toInt()
            val hwChannels = fmt.channels
            val frameSamples = PCM_FRAME_BYTES / 2
            val mixedSamples = IntArray(frameSamples)
            val upsampler = RoomResampler(16_000, hwRate)
            val hwFrameSamples = (hwRate / 50).coerceAtLeast(1)
            val prefilled = hashMapOf<String, Boolean>()
            val lastSenderSample = hashMapOf<String, Int>()
            // Pre-cushion DirectSound ring buffer with 40ms of silence to avoid initial underrun loop.
            val silenceFrame = ByteArray(hwFrameSamples * hwChannels * 2)
            repeat(2) { line.write(silenceFrame, 0, silenceFrame.size) }

            while (scope.isActive && joinedRoomId != null && !audioSuspended) {
                mixedSamples.fill(0)
                val masterVol = (roomSpeakerVolume * 1.4f).coerceIn(0f, 1.5f)
                if (!deafened) {
                    for ((sender, queue) in incomingQueues) {
                        val isPrefilled = prefilled[sender] == true
                        val frame = synchronized(queue) {
                            if (!isPrefilled) {
                                if (queue.size >= JITTER_PREFILL_FRAMES) {
                                    prefilled[sender] = true
                                    queue.removeFirst()
                                } else {
                                    null
                                }
                            } else if (queue.isNotEmpty()) {
                                queue.removeFirst()
                            } else {
                                prefilled[sender] = false
                                null
                            }
                        }
                        val pref = audioPrefs[sender] ?: LocalAudioPref()
                        if (pref.muted || pref.volume <= 0f) continue
                        val gain = pref.volume * masterVol
                        if (frame != null) {
                            var i = 0
                            var s = 0
                            var lastS = 0
                            while (i + 1 < frame.size && s < frameSamples) {
                                val sample = ((frame[i].toInt() and 0xFF) or (frame[i + 1].toInt() shl 8)).toShort().toInt()
                                lastS = (sample * gain).toInt()
                                mixedSamples[s] += lastS
                                i += 2
                                s++
                            }
                            lastSenderSample[sender] = lastS
                        } else {
                            // Smooth 20ms fade-out on single packet loss to avoid clicks/stuttering
                            val prev = lastSenderSample[sender] ?: 0
                            if (prev != 0) {
                                for (s in 0 until frameSamples) {
                                    val fade = 1f - (s.toFloat() / frameSamples.toFloat())
                                    mixedSamples[s] += (prev * fade).toInt()
                                }
                                lastSenderSample[sender] = 0
                            }
                        }
                    }
                } else {
                    for ((_, queue) in incomingQueues) {
                        synchronized(queue) { queue.clear() }
                    }
                    prefilled.clear()
                    lastSenderSample.clear()
                }
                // Soft-clip mixed output and upsample continuously so SourceDataLine never starves
                for (s in 0 until frameSamples) {
                    mixedSamples[s] = softLimitSample(mixedSamples[s].toFloat())
                }
                val upsampled = upsampler.process(mixedSamples, hwFrameSamples)
                val outBytes = encodePcmChannelsLe(upsampled, hwChannels)
                line.write(outBytes, 0, outBytes.size)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (error: Exception) {
            AppLog.warn("event=room_audio_playback_error msg=${error.message}")
            logger.warning("Voice room playback unavailable: ${error.message}")
        } finally {
            runCatching { line?.stop() }
            runCatching { line?.close() }
            runCatching { Thread.currentThread().priority = prevPriority }
        }
    }

    private fun resolveFfmpegPath(): String? {
        val binaryName = if (DesktopModuleManager.isWindows()) "ffmpeg.exe" else "ffmpeg"
        return moduleManager.resolveModuleBinary(SCREEN_SHARE_HD_MODULE_ID, binaryName)
    }

    private fun startScreenCapture() {
        stopScreenCapture()
        if (!enableScreenCapture) return

        // Prefer the in-process native GPU/UDP engine (QVS1) whenever available.
        if (NativeScreenBridge.isAvailable()) {
            val handle = runCatching {
                NativeScreenBridge.nativeStartHost(1920, 60, 14000)
            }.getOrDefault(0L)
            if (handle != 0L) {
                val udpPort = NativeScreenBridge.nativeHostPort(handle)
                if (udpPort > 0) {
                    nativeHostHandle = handle
                    screenPort = udpPort
                    screenProto = SCREEN_PROTO_NATIVE_UDP
                    AppLog.info("event=screen_share_mode engine=native_qvs1 port=$udpPort stats=${NativeScreenBridge.nativeHostStats(handle)}")
                    screenCaptureJob = scope.launch {
                        val directBuf = ByteBuffer.allocateDirect(640 * 360 * 4)
                        val byteCopy = ByteArray(640 * 360 * 4)
                        val dims = IntArray(2)
                        var seq = 0L
                        var frameId = 1L
                        var lastStatsNanos = System.nanoTime()
                        while (scope.isActive && screenSharing && joinedRoomId != null && nativeHostHandle == handle) {
                            val nextSeq = NativeScreenBridge.nativeHostCopyPreview(handle, seq, directBuf, dims)
                            if (nextSeq != 0L) {
                                seq = nextSeq
                                val w = dims[0]
                                val h = dims[1]
                                val bytesLen = w * h * 4
                                if (w > 0 && h > 0 && bytesLen <= byteCopy.size) {
                                    directBuf.clear()
                                    directBuf.get(byteCopy, 0, bytesLen)
                                    val bmp = buildRawBgraBitmap(byteCopy, w, h)
                                    _screenFrame.value = ScreenFrame(
                                        sharerNumber = ownNumber,
                                        bytes = if (bmp != null) ByteArray(0) else byteCopy.copyOf(bytesLen),
                                        width = w,
                                        height = h,
                                        isRawBgra = true,
                                        codecLabel = "Native 60 FPS",
                                        frameId = frameId++,
                                        decodedBitmap = bmp
                                    )
                                }
                            }
                            val now = System.nanoTime()
                            if (now - lastStatsNanos >= 2_000_000_000L) {
                                lastStatsNanos = now
                                AppLog.info("event=native_screen_host_stats ${NativeScreenBridge.nativeHostStats(handle)}")
                            }
                            delay(66)
                        }
                    }
                    return
                }
                runCatching { NativeScreenBridge.nativeHostStop(handle) }
            }
        }

        val ffmpeg = resolveFfmpegPath()
        AppLog.info("event=screen_share_mode hdAvailable=${ffmpeg != null} activeBackend=${moduleManager.activeBackendFor(SCREEN_SHARE_HD_MODULE_ID)}")
        if (ffmpeg != null) {
            val defaultEncoder = if (DesktopModuleManager.isWindows()) "h264_mf" else "libx264"
            val encoder = moduleManager.activeBackendFor(SCREEN_SHARE_HD_MODULE_ID).ifBlank { defaultEncoder }
            val session = runCatching {
                FfmpegScreenShare.HostSession(
                    scope = scope,
                    ffmpegPath = ffmpeg,
                    encoder = encoder,
                    ownNumber = ownNumber,
                    onLocalPreviewFrame = { frame -> _screenFrame.value = frame }
                ).also { it.start() }
            }.getOrNull()
            if (session != null) {
                hdScreenHost = session
                screenPort = session.port
                screenProto = 2
                return
            }
        }
        runCatching {
            val server = ServerSocket(0)
            screenServer = server
            screenPort = server.localPort
            screenAcceptJob = scope.launch { acceptScreenViewersLoop(server) }
        }.onFailure { logger.warning("Screen share server failed: ${it.message}") }

        screenCaptureJob = scope.launch {
            val robot = runCatching { Robot() }.getOrNull() ?: return@launch
            val bounds = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .defaultScreenDevice.defaultConfiguration.bounds
            while (scope.isActive && screenSharing && joinedRoomId != null) {
                val frame = runCatching {
                    val raw = robot.createScreenCapture(bounds)
                    encodeScaledJpeg(raw, maxWidth = 1280, quality = 0.65f)
                }.getOrNull()
                if (frame != null) {
                    latestScreenJpeg = frame
                    _screenFrame.value = ScreenFrame(ownNumber, frame, codecLabel = "Базовый")
                    pushFrameToViewers(frame)
                }
                delay(SCREEN_CAPTURE_INTERVAL_MS)
            }
        }
    }

    private suspend fun acceptScreenViewersLoop(server: ServerSocket) {
        while (scope.isActive && !server.isClosed && screenSharing) {
            try {
                val client = server.accept()
                client.tcpNoDelay = true
                client.soTimeout = 5_000
                val out = DataOutputStream(client.getOutputStream())
                screenViewers.add(out)
                latestScreenJpeg?.let { initial ->
                    runCatching {
                        synchronized(out) {
                            out.writeInt(initial.size)
                            out.write(initial)
                            out.flush()
                        }
                    }.onFailure {
                        screenViewers.remove(out)
                        runCatching { client.close() }
                    }
                }
            } catch (_: Exception) {
                if (server.isClosed || !screenSharing) break
            }
        }
    }

    private fun pushFrameToViewers(jpeg: ByteArray) {
        val iterator = screenViewers.iterator()
        while (iterator.hasNext()) {
            val out = iterator.next()
            try {
                synchronized(out) {
                    out.writeInt(jpeg.size)
                    out.write(jpeg)
                    out.flush()
                }
            } catch (_: Exception) {
                screenViewers.remove(out)
                runCatching { out.close() }
            }
        }
    }

    private fun stopScreenCapture() {
        val nh = nativeHostHandle
        nativeHostHandle = 0L
        if (nh != 0L) {
            runCatching { NativeScreenBridge.nativeHostStop(nh) }
        }
        runCatching { hdScreenHost?.close() }
        hdScreenHost = null
        screenCaptureJob?.cancel()
        screenCaptureJob = null
        screenAcceptJob?.cancel()
        screenAcceptJob = null
        latestScreenJpeg = null
        for (out in screenViewers) runCatching { out.close() }
        screenViewers.clear()
        runCatching { screenServer?.close() }
        screenServer = null
        screenPort = 0
        screenProto = 0
        releaseScreenFrameBitmaps()
    }

    private fun ensureScreenReceiver(ip: InetAddress, port: Int, sharerNumber: String, remoteProto: Int) {
        val key = "${ip.hostAddress}:$port:$sharerNumber:$remoteProto"
        if (watchingTarget == key && screenReceiveJob?.isActive == true) return
        stopScreenReceiver()
        watchingTarget = key

        if (remoteProto == SCREEN_PROTO_NATIVE_UDP && NativeScreenBridge.isAvailable()) {
            val handle = runCatching {
                NativeScreenBridge.nativeStartViewer(ip.hostAddress, port)
            }.getOrDefault(0L)
            if (handle != 0L) {
                nativeViewerHandle = handle
                _activeNativeViewerHandle.value = handle
                AppLog.info("event=native_screen_viewer_start ip=${ip.hostAddress} port=$port sharer=$sharerNumber")
                screenReceiveJob = scope.launch {
                    val directBuf = ByteBuffer.allocateDirect(1920 * 1080 * 4)
                    val byteCopy = ByteArray(1920 * 1080 * 4)
                    val dims = IntArray(2)
                    var seq = 0L
                    var frameId = 1L
                    var lastStatsNanos = System.nanoTime()
                    while (scope.isActive && watchingTarget == key && joinedRoomId != null && !screenSharing && nativeViewerHandle == handle) {
                        val nextSeq = NativeScreenBridge.nativeViewerCopyFrame(handle, seq, directBuf, dims)
                        if (nextSeq != 0L) {
                            seq = nextSeq
                            val w = dims[0]
                            val h = dims[1]
                            val bytesLen = w * h * 4
                            if (w > 0 && h > 0 && bytesLen <= byteCopy.size) {
                                directBuf.clear()
                                directBuf.get(byteCopy, 0, bytesLen)
                                val bmp = buildRawBgraBitmap(byteCopy, w, h)
                                _screenFrame.value = ScreenFrame(
                                    sharerNumber = sharerNumber,
                                    bytes = if (bmp != null) ByteArray(0) else byteCopy.copyOf(bytesLen),
                                    width = w,
                                    height = h,
                                    isRawBgra = true,
                                    codecLabel = "Native 60 FPS",
                                    frameId = frameId++,
                                    decodedBitmap = bmp
                                )
                            }
                        }
                        val now = System.nanoTime()
                        if (now - lastStatsNanos >= 2_000_000_000L) {
                            lastStatsNanos = now
                            AppLog.info("event=native_screen_viewer_stats sharer=$sharerNumber ${NativeScreenBridge.nativeViewerStats(handle)}")
                        }
                        delay(8)
                    }
                }
                return
            }
        }

        screenReceiveJob = scope.launch {
            FfmpegScreenShare.receiveStream(
                scope = scope,
                ip = ip,
                port = port,
                sharerNumber = sharerNumber,
                ffmpegPath = resolveFfmpegPath(),
                isStillWatching = { watchingTarget == key && joinedRoomId != null && !screenSharing },
                onFrame = { frame -> _screenFrame.value = frame }
            )
        }
    }

    private fun stopScreenReceiver() {
        watchingTarget = null
        screenReceiveJob?.cancel()
        screenReceiveJob = null
        val nv = nativeViewerHandle
        nativeViewerHandle = 0L
        _activeNativeViewerHandle.value = 0L
        if (nv != 0L) {
            runCatching { NativeScreenBridge.nativeViewerStop(nv) }
        }
        releaseScreenFrameBitmaps()
    }

    private fun encodeBeacon(): String {
        val obj = JsonObject(
            mapOf(
                "v" to JsonPrimitive(1),
                "instanceId" to JsonPrimitive(instanceId),
                "number" to JsonPrimitive(ownNumber),
                "name" to JsonPrimitive(ownName),
                "avatarUrl" to JsonPrimitive(ownAvatarUrl),
                "telegram" to JsonPrimitive(ownTelegram),
                "roomId" to JsonPrimitive(joinedRoomId.orEmpty()),
                "muted" to JsonPrimitive(muted),
                "deafened" to JsonPrimitive(deafened),
                "speaking" to JsonPrimitive(_localSpeaking.value),
                "screenSharing" to JsonPrimitive(screenSharing),
                "voicePort" to JsonPrimitive(voicePort),
                "screenPort" to JsonPrimitive(if (screenSharing) screenPort else 0),
                "screenProto" to JsonPrimitive(if (screenSharing) screenProto else 0),
                "peerIps" to JsonArray(peers.values.map { it.ip.hostAddress }.distinct().take(16).map(::JsonPrimitive)),
                "deletedRooms" to JsonArray(deletedRoomIds.map(::JsonPrimitive)),
                "rooms" to JsonArray(
                    ownedRooms.map { room ->
                        JsonObject(
                            mapOf(
                                "id" to JsonPrimitive(room.id),
                                "name" to JsonPrimitive(room.name),
                                "description" to JsonPrimitive(room.description),
                                "ownerNumber" to JsonPrimitive(room.ownerNumber),
                                "moderatorNumbers" to JsonArray(room.moderatorNumbers.map(::JsonPrimitive)),
                                "serverMutedNumbers" to JsonArray(room.serverMutedNumbers.map(::JsonPrimitive)),
                                "kickedNumbers" to JsonArray(room.kickedNumbers.map(::JsonPrimitive)),
                                "maxParticipants" to JsonPrimitive(room.maxParticipants),
                                "isPrivate" to JsonPrimitive(room.isPrivate)
                            )
                        )
                    }
                )
            )
        )
        return obj.toString()
    }

    private fun decodeBeacon(raw: String, sourceIp: InetAddress): PeerBeacon? = runCatching {
        val obj = json.parseToJsonElement(raw).jsonObject
        if (obj["v"]?.jsonPrimitive?.intOrNull != 1) return null
        val id = obj["instanceId"]?.jsonPrimitive?.content?.takeIf(String::isNotBlank) ?: return null
        val number = obj["number"]?.jsonPrimitive?.content?.takeIf(String::isNotBlank) ?: return null
        val rooms = obj["rooms"]?.jsonArray?.mapNotNull { elem ->
            val r = elem.jsonObject
            val roomId = r["id"]?.jsonPrimitive?.content?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val roomName = r["name"]?.jsonPrimitive?.content?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            VoiceRoom(
                id = roomId,
                name = roomName,
                description = r["description"]?.jsonPrimitive?.content.orEmpty(),
                ownerNumber = r["ownerNumber"]?.jsonPrimitive?.content.orEmpty(),
                moderatorNumbers = r["moderatorNumbers"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }?.toSet().orEmpty(),
                serverMutedNumbers = r["serverMutedNumbers"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }?.toSet().orEmpty(),
                kickedNumbers = r["kickedNumbers"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }?.toSet().orEmpty(),
                maxParticipants = (r["maxParticipants"]?.jsonPrimitive?.intOrNull ?: 12).coerceIn(2, 50),
                isPrivate = r["isPrivate"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }.orEmpty()
        val deleted = obj["deletedRooms"]?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.content.takeIf(String::isNotBlank) }
            ?.toSet()
            .orEmpty()
        // Learn gossipped peer IPs so VPN and LAN peers discover each other transitively
        obj["peerIps"]?.jsonArray?.forEach { elem ->
            val ip = elem.jsonPrimitive.content.trim()
            if (ip.isNotBlank()) rememberUnicastPeer(ip)
        }
        PeerBeacon(
            instanceId = id,
            ip = sourceIp,
            number = number,
            name = obj["name"]?.jsonPrimitive?.content.orEmpty().ifBlank { number },
            avatarUrl = obj["avatarUrl"]?.jsonPrimitive?.content.orEmpty(),
            telegram = obj["telegram"]?.jsonPrimitive?.content.orEmpty(),
            roomId = obj["roomId"]?.jsonPrimitive?.content.orEmpty(),
            muted = obj["muted"]?.jsonPrimitive?.booleanOrNull ?: false,
            deafened = obj["deafened"]?.jsonPrimitive?.booleanOrNull ?: false,
            speaking = obj["speaking"]?.jsonPrimitive?.booleanOrNull ?: false,
            screenSharing = obj["screenSharing"]?.jsonPrimitive?.booleanOrNull ?: false,
            voicePort = obj["voicePort"]?.jsonPrimitive?.intOrNull ?: 0,
            screenPort = obj["screenPort"]?.jsonPrimitive?.intOrNull ?: 0,
            screenProto = obj["screenProto"]?.jsonPrimitive?.intOrNull ?: 0,
            rooms = rooms,
            deletedRooms = deleted,
            lastSeenNanos = System.nanoTime()
        )
    }.getOrNull()

    companion object {
        const val DEFAULT_DISCOVERY_PORT = 47921
        const val SCREEN_PROTO_NATIVE_UDP = 3
        private const val BEACON_INTERVAL_MS = 1_000L
        private const val SUBNET_SWEEP_INTERVAL_NANOS = 25_000_000_000L
        private const val SCREEN_CAPTURE_INTERVAL_MS = 95L
        private const val PEER_TTL_NANOS = 6_000_000_000L
        private const val SPEECH_HOLD_NANOS = 350_000_000L
        private const val SPEAKING_RMS_THRESHOLD = 0.025f
        private const val MAX_BEACON_BYTES = 32_768
        private const val MAX_SCREEN_FRAME_BYTES = 4 * 1024 * 1024
        private const val MAX_JITTER_FRAMES = 12
        private const val JITTER_PREFILL_FRAMES = 3
        private const val PCM_FRAME_BYTES = 640 // 20ms at 16 kHz, 16-bit mono
        private val AUDIO_FORMAT = AudioFormat(16_000f, 16, 1, true, false)
        private val CANDIDATE_FORMATS = listOf(
            AudioFormat(48_000f, 16, 1, true, false),
            AudioFormat(48_000f, 16, 2, true, false),
            AudioFormat(44_100f, 16, 1, true, false),
            AudioFormat(44_100f, 16, 2, true, false),
            AUDIO_FORMAT
        )
        private val VOICE_MAGIC = byteArrayOf('Q'.code.toByte(), 'T'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte())

        internal fun convertToWire16kMono(raw: ByteArray, srcRate: Int, channels: Int): ByteArray {
            if (srcRate == 16_000 && channels == 1 && raw.size == PCM_FRAME_BYTES) return raw
            val srcFrames = raw.size / (channels * 2)
            if (srcFrames <= 0) return ByteArray(PCM_FRAME_BYTES)
            val mono = IntArray(srcFrames)
            var idx = 0
            for (f in 0 until srcFrames) {
                var sum = 0
                for (c in 0 until channels) {
                    val s = ((raw[idx].toInt() and 0xFF) or (raw[idx + 1].toInt() shl 8)).toShort().toInt()
                    sum += s
                    idx += 2
                }
                mono[f] = sum / channels
            }
            val dstFrames = PCM_FRAME_BYTES / 2
            val out = ByteArray(PCM_FRAME_BYTES)
            val ratio = srcFrames.toDouble() / dstFrames.toDouble()
            for (i in 0 until dstFrames) {
                val pos = i * ratio
                val i0 = pos.toInt().coerceIn(0, srcFrames - 1)
                val i1 = (i0 + 1).coerceIn(0, srcFrames - 1)
                val frac = pos - i0
                val sample = (mono[i0] + (mono[i1] - mono[i0]) * frac).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[i * 2] = (sample and 0xFF).toByte()
                out[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
            }
            return out
        }

        internal fun convertFromWire16kMono(wireSamples: IntArray, dstRate: Int, channels: Int): ByteArray {
            val srcFrames = wireSamples.size
            val dstFrames = (dstRate / 50).coerceAtLeast(1)
            val out = ByteArray(dstFrames * channels * 2)
            val ratio = srcFrames.toDouble() / dstFrames.toDouble()
            var offset = 0
            for (i in 0 until dstFrames) {
                val pos = i * ratio
                val i0 = pos.toInt().coerceIn(0, srcFrames - 1)
                val i1 = (i0 + 1).coerceIn(0, srcFrames - 1)
                val frac = pos - i0
                val sample = (wireSamples[i0] + (wireSamples[i1] - wireSamples[i0]) * frac).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                val lo = (sample and 0xFF).toByte()
                val hi = ((sample shr 8) and 0xFF).toByte()
                for (c in 0 until channels) {
                    out[offset++] = lo
                    out[offset++] = hi
                }
            }
            return out
        }

        internal fun encodeVoicePacket(senderNumber: String, seq: Int, pcm: ByteArray): ByteArray {
            val senderBytes = senderNumber.toByteArray(StandardCharsets.UTF_8).take(40).toByteArray()
            val buf = ByteBuffer.allocate(4 + 1 + senderBytes.size + 4 + pcm.size).order(ByteOrder.BIG_ENDIAN)
            buf.put(VOICE_MAGIC)
            buf.put(senderBytes.size.toByte())
            buf.put(senderBytes)
            buf.putInt(seq)
            buf.put(pcm)
            return buf.array()
        }

        internal data class DecodedVoicePacket(val sender: String, val seq: Int, val pcm: ByteArray)

        internal fun shouldAcceptVoiceSeq(prevSeq: Int?, seq: Int): Boolean {
            if (prevSeq == null) return true
            val delta = seq - prevSeq
            return delta > 0 || delta <= -50
        }

        internal fun decodeVoicePacketWithSeq(data: ByteArray, offset: Int, length: Int): DecodedVoicePacket? {
            if (length < 9 + PCM_FRAME_BYTES) return null
            for (i in 0..3) if (data[offset + i] != VOICE_MAGIC[i]) return null
            val senderLen = data[offset + 4].toInt() and 0xFF
            if (senderLen <= 0 || 5 + senderLen + 4 + PCM_FRAME_BYTES > length) return null
            val sender = String(data, offset + 5, senderLen, StandardCharsets.UTF_8)
            val seqOffset = offset + 5 + senderLen
            val seq = ((data[seqOffset].toInt() and 0xFF) shl 24) or
                ((data[seqOffset + 1].toInt() and 0xFF) shl 16) or
                ((data[seqOffset + 2].toInt() and 0xFF) shl 8) or
                (data[seqOffset + 3].toInt() and 0xFF)
            val pcmStart = seqOffset + 4
            val pcm = data.copyOfRange(pcmStart, pcmStart + PCM_FRAME_BYTES)
            return DecodedVoicePacket(sender, seq, pcm)
        }

        internal fun decodeVoicePacket(data: ByteArray, offset: Int, length: Int): Pair<String, ByteArray>? =
            decodeVoicePacketWithSeq(data, offset, length)?.let { it.sender to it.pcm }

        internal fun computeRms(pcm: ByteArray): Float {
            var sum = 0.0
            var count = 0
            var i = 0
            while (i + 1 < pcm.size) {
                val sample = ((pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)).toShort().toInt()
                sum += sample.toDouble() * sample.toDouble()
                count++
                i += 2
            }
            return if (count == 0) 0f else (sqrt(sum / count) / 32768.0).toFloat()
        }

        internal fun encodeScaledJpeg(source: BufferedImage, maxWidth: Int, quality: Float): ByteArray {
            val scale = min(1.0, maxWidth.toDouble() / source.width.coerceAtLeast(1))
            val targetW = (source.width * scale).toInt().coerceAtLeast(1)
            val targetH = (source.height * scale).toInt().coerceAtLeast(1)
            val rgbImage = BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB)
            val g = rgbImage.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                g.drawImage(source, 0, 0, targetW, targetH, null)
            } finally {
                g.dispose()
            }
            val output = ByteArrayOutputStream()
            val writer = ImageIO.getImageWritersByFormatName("jpg").next()
            try {
                val param = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = quality.coerceIn(0.2f, 0.95f)
                }
                ImageIO.createImageOutputStream(output).use { ios ->
                    writer.output = ios
                    writer.write(null, IIOImage(rgbImage, null, null), param)
                }
            } finally {
                writer.dispose()
            }
            return output.toByteArray()
        }

        private fun isValidUnicastIpv4(ip: String): Boolean {
            val parts = ip.split('.')
            if (parts.size != 4) return false
            val nums = parts.map { it.toIntOrNull() ?: return false }
            if (nums.any { it !in 0..255 }) return false
            if (nums[0] == 0 || nums[0] == 127 || nums[0] >= 224) return false
            if (nums[3] == 0 || nums[3] == 255) return false
            return true
        }

        private fun extractMonoSamples(raw: ByteArray, channels: Int): IntArray {
            val frames = raw.size / (channels * 2)
            val mono = IntArray(frames)
            var idx = 0
            for (f in 0 until frames) {
                var sum = 0
                for (c in 0 until channels) {
                    val s = ((raw[idx].toInt() and 0xFF) or (raw[idx + 1].toInt() shl 8)).toShort().toInt()
                    sum += s
                    idx += 2
                }
                mono[f] = sum / channels
            }
            return mono
        }

        private fun encodePcmLe(samples: IntArray): ByteArray {
            val out = ByteArray(samples.size * 2)
            for (i in samples.indices) {
                val s = samples[i].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[i * 2] = (s and 0xFF).toByte()
                out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
            }
            return out
        }

        private fun encodePcmChannelsLe(samples: IntArray, channels: Int): ByteArray {
            val out = ByteArray(samples.size * channels * 2)
            var offset = 0
            for (i in samples.indices) {
                val s = samples[i].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                val lo = (s and 0xFF).toByte()
                val hi = ((s shr 8) and 0xFF).toByte()
                for (c in 0 until channels) {
                    out[offset++] = lo
                    out[offset++] = hi
                }
            }
            return out
        }

        private fun softLimitSample(v: Float): Int {
            val norm = v / 32768f
            val limited = if (abs(norm) <= 0.85f) norm else (0.85f * (if (norm >= 0f) 1f else -1f)) + 0.15f * tanh((norm - (if (norm >= 0f) 0.85f else -0.85f)) / 0.15f)
            return (limited * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        }
    }
}

/**
 * Phase-continuous resampler with a 2nd-order Butterworth low-pass anti-aliasing / anti-imaging
 * filter so 48 kHz <-> 16 kHz room voice has no metallic aliasing or 20 ms boundary clicks.
 */
private class RoomResampler(private val srcRate: Int, private val dstRate: Int) {
    private val filterBefore = srcRate > dstRate
    private val filterRate = if (filterBefore) srcRate else dstRate
    private val cutoff = 0.44 * min(srcRate, dstRate).toDouble()
    private val needsFilter = srcRate != dstRate

    // 2nd-order Butterworth LPF coefficients
    private val b0: Double
    private val b1: Double
    private val b2: Double
    private val a1: Double
    private val a2: Double
    private var z1 = 0.0
    private var z2 = 0.0
    private var prevSample = 0.0

    init {
        val omega = 2.0 * PI * cutoff / filterRate.toDouble()
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / sqrt(2.0)
        val a0 = 1.0 + alpha
        b0 = ((1.0 - cs) * 0.5) / a0
        b1 = (1.0 - cs) / a0
        b2 = ((1.0 - cs) * 0.5) / a0
        a1 = (-2.0 * cs) / a0
        a2 = (1.0 - alpha) / a0
    }

    private fun lpf(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }

    fun process(input: IntArray, dstFrames: Int): IntArray {
        if (input.isEmpty() || dstFrames <= 0) return IntArray(dstFrames.coerceAtLeast(0))
        if (srcRate == dstRate && input.size == dstFrames) return input.copyOf()

        val filteredIn = DoubleArray(input.size)
        if (needsFilter && filterBefore) {
            for (i in input.indices) filteredIn[i] = lpf(input[i].toDouble())
        } else {
            for (i in input.indices) filteredIn[i] = input[i].toDouble()
        }

        val out = IntArray(dstFrames)
        val ratio = input.size.toDouble() / dstFrames.toDouble()
        for (i in 0 until dstFrames) {
            val pos = i * ratio
            val idx = pos.toInt()
            val frac = pos - idx
            val s0 = if (idx == 0) prevSample else filteredIn[(idx - 1).coerceIn(0, filteredIn.size - 1)]
            val s1 = filteredIn[idx.coerceIn(0, filteredIn.size - 1)]
            val interp = s0 + (s1 - s0) * frac
            val finalVal = if (needsFilter && !filterBefore) lpf(interp) else interp
            out[i] = finalVal.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        }
        prevSample = filteredIn.last()
        return out
    }
}

/**
 * Lightweight 16 kHz voice room capture DSP: 80 Hz high-pass filter, mic sensitivity scaling,
 * adaptive noise-floor gate (noise suppression), gentle speech-gated AGC, and soft limiter.
 */
private class RoomCaptureDsp {
    private var hpPrevIn = 0f
    private var hpPrevOut = 0f
    private var noiseFloor = 0.008f
    private var gateGain = 1f
    private var agcGain = 1f

    fun process(samples: IntArray, micSensitivity: Float, noiseSuppression: Boolean, agc: Boolean) {
        if (samples.isEmpty()) return
        val sensGain = (micSensitivity.coerceIn(0f, 1f) * 2.0f).coerceAtLeast(0f)

        // 1. High-pass filter (~80 Hz @ 16 kHz) + mic sensitivity
        var sumSq = 0.0
        var peak = 0f
        val work = FloatArray(samples.size)
        for (i in samples.indices) {
            val x = samples[i].toFloat() / 32768f
            val y = 0.969f * (hpPrevOut + x - hpPrevIn)
            hpPrevIn = x
            hpPrevOut = y
            val scaled = y * sensGain
            work[i] = scaled
            sumSq += scaled * scaled
            val a = abs(scaled)
            if (a > peak) peak = a
        }
        val rms = sqrt(sumSq / samples.size).toFloat()

        // 2. Adaptive noise floor tracker & smooth gate
        if (noiseSuppression) {
            if (rms < noiseFloor) {
                noiseFloor = noiseFloor * 0.92f + rms * 0.08f
            } else if (rms < noiseFloor * 2.2f) {
                noiseFloor = noiseFloor * 0.992f + rms * 0.008f
            }
            noiseFloor = noiseFloor.coerceIn(0.002f, 0.035f)
            val threshold = (noiseFloor * 2.1f).coerceAtLeast(0.009f)
            val targetGate = if (rms >= threshold) 1f else 0.08f
            val alpha = if (targetGate > gateGain) 0.45f else 0.08f
            gateGain += (targetGate - gateGain) * alpha
        } else {
            gateGain = 1f
        }

        // 3. Gentle speech-gated AGC
        if (agc) {
            if (peak * agcGain > 0.85f) {
                val safe = (0.80f / peak.coerceAtLeast(1e-4f)).coerceIn(0.25f, 4.0f)
                agcGain += (safe - agcGain) * 0.4f
            } else if (gateGain > 0.7f && rms > 0.005f) {
                val desired = (0.16f / rms).coerceIn(0.4f, 4.0f)
                val alpha = if (desired < agcGain) 0.22f else 0.05f
                agcGain += (desired - agcGain) * alpha
            }
        } else {
            agcGain = 1f
        }

        val totalGain = gateGain * agcGain
        for (i in samples.indices) {
            val v = work[i] * totalGain
            val limited = if (abs(v) <= 0.85f) v else (0.85f * (if (v >= 0f) 1f else -1f)) + 0.15f * tanh((v - (if (v >= 0f) 0.85f else -0.85f)) / 0.15f)
            samples[i] = (limited * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        }
    }
}

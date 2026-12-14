package com.qvoste.qtalk.voip

import com.qvoste.qtalk.modules.DesktopModuleManager
import com.qvoste.qtalk.modules.InMemoryModuleManager
import com.qvoste.qtalk.modules.ModuleManager
import com.qvoste.qtalk.modules.SCREEN_SHARE_HD_MODULE_ID
import com.qvoste.qtalk.support.AppLog
import com.qvoste.qtalk.ui.calls.components.buildRawBgraBitmap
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
import kotlin.math.min
import kotlin.math.sqrt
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
            stopVoiceStreams()
            stopScreenCapture()
            stopScreenReceiver()
            _screenFrame.value = null
        } else {
            if (roomChanged) {
                incomingQueues.clear()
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

    override fun setAudioSuspended(suspended: Boolean) {
        if (audioSuspended == suspended) return
        audioSuspended = suspended
        if (suspended) {
            _localSpeaking.value = false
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
            delay(BEACON_INTERVAL_MS)
        }
    }

    private fun sendBeaconOnce() {
        val payload = encodeBeacon().toByteArray(StandardCharsets.UTF_8)
        if (payload.size > MAX_BEACON_BYTES) return
        val senderSocket = voiceSocket ?: return
        val targets = broadcastTargets()
        for (target in targets) {
            runCatching {
                val packet = DatagramPacket(payload, payload.size, target, discoveryPort)
                senderSocket.send(packet)
            }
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
                peers[beacon.instanceId] = beacon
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

        val participantsByRoom = mutableMapOf<String, MutableList<RoomParticipant>>()
        val sharerByRoom = mutableMapOf<String, PeerBeacon>()
        for (peer in activePeers) {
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

    private suspend fun captureVoiceLoop() {
        var line: TargetDataLine? = null
        var seq = 0
        var lastSpokeNanos = 0L
        try {
            val info = DataLine.Info(TargetDataLine::class.java, AUDIO_FORMAT)
            line = (AudioSystem.getLine(info) as TargetDataLine).also {
                it.open(AUDIO_FORMAT, PCM_FRAME_BYTES * 4)
                it.start()
            }
            val pcm = ByteArray(PCM_FRAME_BYTES)
            while (scope.isActive && joinedRoomId != null && !audioSuspended) {
                val read = line.read(pcm, 0, pcm.size)
                if (read != pcm.size) continue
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
                val targets = peers.values.filter { it.roomId == roomId && it.voicePort > 0 }
                if (targets.isEmpty()) continue
                val packetBytes = encodeVoicePacket(ownNumber, seq++, pcm)
                val socket = voiceSocket ?: continue
                for (peer in targets) {
                    runCatching {
                        socket.send(DatagramPacket(packetBytes, packetBytes.size, peer.ip, peer.voicePort))
                    }
                }
            }
        } catch (error: Exception) {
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
                val decoded = decodeVoicePacket(packet.data, packet.offset, packet.length) ?: continue
                val (sender, pcm) = decoded
                if (sender == ownNumber) continue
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
        try {
            val info = DataLine.Info(SourceDataLine::class.java, AUDIO_FORMAT)
            line = (AudioSystem.getLine(info) as SourceDataLine).also {
                it.open(AUDIO_FORMAT, PCM_FRAME_BYTES * 5)
                it.start()
            }
            val mixedSamples = IntArray(PCM_FRAME_BYTES / 2)
            val outBytes = ByteArray(PCM_FRAME_BYTES)
            while (scope.isActive && joinedRoomId != null && !audioSuspended) {
                mixedSamples.fill(0)
                var hasAudio = false
                if (!deafened) {
                    for ((sender, queue) in incomingQueues) {
                        val frame = synchronized(queue) {
                            if (queue.isEmpty()) null else queue.removeFirst()
                        } ?: continue
                        val pref = audioPrefs[sender] ?: LocalAudioPref()
                        if (pref.muted || pref.volume <= 0f) continue
                        hasAudio = true
                        var i = 0
                        var s = 0
                        while (i + 1 < frame.size) {
                            val sample = ((frame[i].toInt() and 0xFF) or (frame[i + 1].toInt() shl 8)).toShort().toInt()
                            mixedSamples[s] += (sample * pref.volume).toInt()
                            i += 2
                            s++
                        }
                    }
                } else {
                    for ((_, queue) in incomingQueues) {
                        synchronized(queue) { queue.clear() }
                    }
                }
                if (hasAudio) {
                    var i = 0
                    for (s in mixedSamples.indices) {
                        val clamped = mixedSamples[s].coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        outBytes[i] = (clamped and 0xFF).toByte()
                        outBytes[i + 1] = ((clamped shr 8) and 0xFF).toByte()
                        i += 2
                    }
                    line.write(outBytes, 0, outBytes.size)
                } else {
                    delay(20)
                }
            }
        } catch (error: Exception) {
            logger.warning("Voice room playback unavailable: ${error.message}")
        } finally {
            runCatching { line?.stop() }
            runCatching { line?.close() }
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
                NativeScreenBridge.nativeStartHost(1600, 60, 6000)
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
        private const val SCREEN_CAPTURE_INTERVAL_MS = 95L
        private const val PEER_TTL_NANOS = 6_000_000_000L
        private const val SPEECH_HOLD_NANOS = 350_000_000L
        private const val SPEAKING_RMS_THRESHOLD = 0.025f
        private const val MAX_BEACON_BYTES = 32_768
        private const val MAX_SCREEN_FRAME_BYTES = 4 * 1024 * 1024
        private const val MAX_JITTER_FRAMES = 4
        private const val PCM_FRAME_BYTES = 640 // 20ms at 16 kHz, 16-bit mono
        private val AUDIO_FORMAT = AudioFormat(16_000f, 16, 1, true, false)
        private val VOICE_MAGIC = byteArrayOf('Q'.code.toByte(), 'T'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte())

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

        internal fun decodeVoicePacket(data: ByteArray, offset: Int, length: Int): Pair<String, ByteArray>? {
            if (length < 9 + PCM_FRAME_BYTES) return null
            for (i in 0..3) if (data[offset + i] != VOICE_MAGIC[i]) return null
            val senderLen = data[offset + 4].toInt() and 0xFF
            if (senderLen <= 0 || 5 + senderLen + 4 + PCM_FRAME_BYTES > length) return null
            val sender = String(data, offset + 5, senderLen, StandardCharsets.UTF_8)
            val pcmStart = offset + 5 + senderLen + 4
            val pcm = data.copyOfRange(pcmStart, pcmStart + PCM_FRAME_BYTES)
            return sender to pcm
        }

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
    }
}

package com.qvoste.qtalk.ui.calls

import com.qvoste.qtalk.domain.calls.ConnectSipUseCase
import com.qvoste.qtalk.ui.calls.model.Contact
import com.qvoste.qtalk.ui.calls.model.ContactSource
import com.qvoste.qtalk.ui.calls.model.ContactDatabaseService
import com.qvoste.qtalk.ui.calls.model.ContactDatabaseState
import com.qvoste.qtalk.ui.calls.model.ContactStore
import com.qvoste.qtalk.ui.calls.model.ContactNote
import com.qvoste.qtalk.ui.calls.model.ContactNoteStore
import com.qvoste.qtalk.ui.calls.model.CallHistoryStore
import com.qvoste.qtalk.ui.calls.model.HistoryItem
import com.qvoste.qtalk.ui.calls.model.belongsTo
import com.qvoste.qtalk.ui.calls.model.normalizedContactNumber
import com.qvoste.qtalk.ui.calls.model.dialablePhoneNumber
import com.qvoste.qtalk.ui.calls.model.formatPhoneNumber
import com.qvoste.qtalk.ui.calls.model.mergeDownloadedContacts
import com.qvoste.qtalk.ui.calls.model.transferCodeFor
import com.qvoste.qtalk.ui.calls.model.EmployeePresenceService
import com.qvoste.qtalk.ui.calls.model.DisabledEmployeePresenceService
import com.qvoste.qtalk.ui.calls.model.EmployeeStatus
import com.qvoste.qtalk.ui.calls.model.InMemoryPresenceStatusStore
import com.qvoste.qtalk.ui.calls.model.PresenceStatusStore
import com.qvoste.qtalk.ui.calls.model.InMemoryUiPreferencesStore
import com.qvoste.qtalk.ui.calls.model.UiPreferencesStore
import com.qvoste.qtalk.ui.calls.model.InMemoryRoomStore
import com.qvoste.qtalk.ui.calls.model.RoomParticipant
import com.qvoste.qtalk.ui.calls.model.RoomStore
import com.qvoste.qtalk.ui.calls.model.VoiceRoom
import com.qvoste.qtalk.ui.calls.model.defaultVoiceRooms
import com.qvoste.qtalk.modules.InMemoryModuleManager
import com.qvoste.qtalk.modules.ModuleManager
import com.qvoste.qtalk.support.AppLog
import com.qvoste.qtalk.ui.calls.model.latestFrom
import com.qvoste.qtalk.ui.calls.model.classifyForAccount
import com.qvoste.qtalk.voip.SipAccount
import com.qvoste.qtalk.voip.SipAccountStore
import com.qvoste.qtalk.voip.VoipEngine
import com.qvoste.qtalk.voip.VoiceRoomEngine
import com.qvoste.qtalk.voip.NoOpVoiceRoomEngine
import com.qvoste.qtalk.voip.RegistrationState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

class CallsViewModel(
    private val voipEngine: VoipEngine,
    private val connectSip: ConnectSipUseCase,
    private val accountStore: SipAccountStore,
    private val contactStore: ContactStore,
    private val contactDatabaseService: ContactDatabaseService,
    private val contactNoteStore: ContactNoteStore,
    private val callHistoryStore: CallHistoryStore,
    private val employeePresenceService: EmployeePresenceService = DisabledEmployeePresenceService,
    private val presenceStatusStore: PresenceStatusStore = InMemoryPresenceStatusStore(),
    private val uiPreferencesStore: UiPreferencesStore = InMemoryUiPreferencesStore(),
    private val roomStore: RoomStore = InMemoryRoomStore(),
    private val voiceRoomEngine: VoiceRoomEngine = NoOpVoiceRoomEngine,
    private val moduleManager: ModuleManager = InMemoryModuleManager()
) {
    val registrationState = voipEngine.registrationState
    val registrationMessage = voipEngine.registrationMessage
    val connectionStatus = voipEngine.connectionStatus
    val callStatus = voipEngine.callStatus
    val conferenceStatus = voipEngine.conferenceStatus
    val audioSettings = voipEngine.audioSettings
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commandMutex = Mutex()
    private val contactSyncMutex = Mutex()
    private val presencePublishMutex = Mutex()
    private val knownEmployeeStatuses = MutableStateFlow<Map<String, EmployeeStatus>>(emptyMap())
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private val _ownStatus = MutableStateFlow(
        presenceStatusStore.load()?.takeIf(EmployeeStatus::manualChoice) ?: EmployeeStatus.AVAILABLE
    )
    val ownStatus = _ownStatus.asStateFlow()
    private val _autoPinOwnDepartment = MutableStateFlow(uiPreferencesStore.autoPinOwnDepartment())
    val autoPinOwnDepartment = _autoPinOwnDepartment.asStateFlow()
    private val savedAccount = accountStore.load()
    private val _accountNumber = MutableStateFlow(savedAccount?.username?.trim().orEmpty())
    val accountNumber = _accountNumber.asStateFlow()
    private val _authenticationRequired = MutableStateFlow(savedAccount == null)
    val authenticationRequired = _authenticationRequired.asStateFlow()
    private val _accountDraft = MutableStateFlow(savedAccount)
    val accountDraft = _accountDraft.asStateFlow()
    private val _contacts = MutableStateFlow(contactStore.load().classifyForAccount(_accountNumber.value))
    val contacts = _contacts.asStateFlow()
    private val _contactNotes = MutableStateFlow(contactNoteStore.load())
    val contactNotes = _contactNotes.asStateFlow()
    private val _callHistory = MutableStateFlow(
        callHistoryStore.load().sortedByDescending(HistoryItem::startedAtEpochMillis)
    )
    val callHistory = _callHistory.asStateFlow()
    private val _localRooms = MutableStateFlow(
        roomStore.load().ifEmpty { defaultVoiceRooms(_accountNumber.value) }
    )
    private val _deletedRoomIds = MutableStateFlow<Set<String>>(emptySet())
    private val _rooms = MutableStateFlow(_localRooms.value)
    val rooms = _rooms.asStateFlow()
    private val _activeRoomId = MutableStateFlow<String?>(null)
    val activeRoomId = _activeRoomId.asStateFlow()
    private val _roomMicrophoneMuted = MutableStateFlow(false)
    val roomMicrophoneMuted = _roomMicrophoneMuted.asStateFlow()
    private val _roomDeafened = MutableStateFlow(false)
    val roomDeafened = _roomDeafened.asStateFlow()
    private val _roomScreenSharing = MutableStateFlow(false)
    val roomScreenSharing = _roomScreenSharing.asStateFlow()
    val roomScreenFrame = voiceRoomEngine.screenFrame
    val activeNativeViewerHandle = voiceRoomEngine.activeNativeViewerHandle
    val modules = moduleManager.modules
    private val savedContactDatabaseUrl = contactDatabaseService.loadSourceUrl()
    private val _contactDatabaseState = MutableStateFlow(
        ContactDatabaseState(
            sourceUrl = savedContactDatabaseUrl,
            message = if (savedContactDatabaseUrl.isBlank()) {
                "Google Таблица не подключена"
            } else {
                "Ожидает синхронизации"
            }
        )
    )
    val contactDatabaseState = _contactDatabaseState.asStateFlow()
    private var pendingAccount: SipAccount? = null
    private var lastRecordedIncomingId: String? = null
    private var activeHistoryId: String? = null
    private var activeCallSeen = false
    private var connectedAtMillis = 0L
    private var lastPublishedStatus: EmployeeStatus? = null

    init {
        scope.launch { voipEngine.configureConferenceService(employeePresenceService.loadEndpoint()) }
        scope.launch {
            registrationState.collectLatest { state ->
                when (state) {
                    RegistrationState.REGISTERED -> {
                        pendingAccount?.let { account ->
                            accountStore.save(account)
                            _accountDraft.value = account.copy(password = null)
                            _authenticationRequired.value = false
                            pendingAccount = null
                        }
                        publishPresence(currentPresenceStatus())
                    }
                    RegistrationState.FAILED -> {
                        publishPresence(EmployeeStatus.OFFLINE)
                    }
                    else -> Unit
                }
            }
        }

        scope.launch {
            callStatus.collectLatest { status ->
                voiceRoomEngine.setAudioSuspended(status.state.isInProgress)
                if (registrationState.value == RegistrationState.REGISTERED) {
                    publishPresence(if (status.state.isInProgress) EmployeeStatus.BUSY else _ownStatus.value)
                }
                if (status.state == com.qvoste.qtalk.voip.CallState.ACTIVE && _activeRoomId.value != null) {
                    leaveRoom()
                }
                if (status.state == com.qvoste.qtalk.voip.CallState.INCOMING) {
                    val startedAt = status.startedAtEpochMillis.takeIf { it > 0L }
                        ?: Clock.System.now().toEpochMilliseconds()
                    val incomingId = "incoming:${status.number}:$startedAt"
                    if (lastRecordedIncomingId != incomingId) {
                        lastRecordedIncomingId = incomingId
                        recordCall(status.number, "Входящий", startedAt, incomingId)
                    }
                }
                if (status.state.isInProgress) activeCallSeen = true
                if (status.connectedAtEpochMillis > 0L) connectedAtMillis = status.connectedAtEpochMillis
                if (activeCallSeen && status.state in setOf(
                        com.qvoste.qtalk.voip.CallState.ENDED,
                        com.qvoste.qtalk.voip.CallState.FAILED
                    )
                ) {
                    completeRecordedCall(status)
                }
            }
        }

        savedAccount?.let(::connect)

        scope.launch {
            while (true) {
                val url = _contactDatabaseState.value.sourceUrl
                if (url.isNotBlank()) performContactSync(url)
                delay(CONTACT_SYNC_INTERVAL_MS)
            }
        }

        scope.launch {
            while (true) {
                if (employeePresenceService.enabled) {
                    if (registrationState.value == RegistrationState.REGISTERED) {
                        publishPresence(currentPresenceStatus(), force = true)
                    }
                }
                delay(PRESENCE_HEARTBEAT_INTERVAL_MS)
            }
        }
        scope.launch {
            while (true) {
                if (employeePresenceService.enabled) refreshEmployeeStatuses()
                delay(PRESENCE_SYNC_INTERVAL_MS)
            }
        }
        val initialMe = ownRoomParticipant()
        voiceRoomEngine.start(initialMe.number, initialMe.name, initialMe.avatarUrl, initialMe.telegram)
        _accountDraft.value?.domain?.takeIf(String::isNotBlank)?.let {
            voiceRoomEngine.setDiscoverySubnetHint(it)
        }
        publishManagedRooms()
        scope.launch {
            voipEngine.audioSettings.collectLatest { settings ->
                val inName = settings.inputDevices.firstOrNull { it.id == settings.selectedInputDeviceId }?.name
                val outName = settings.outputDevices.firstOrNull { it.id == settings.selectedOutputDeviceId }?.name
                voiceRoomEngine.setAudioDevices(inName, outName)
                voiceRoomEngine.setAudioGain(
                    micSensitivity = settings.microphoneSensitivity,
                    speakerVolume = settings.speakerVolume,
                    noiseSuppression = settings.processing.noiseSuppression,
                    agc = settings.processing.agc
                )
            }
        }
        scope.launch {
            voiceRoomEngine.remoteRooms.collectLatest { rebuildMergedRooms() }
        }
        scope.launch {
            voiceRoomEngine.localSpeaking.collectLatest { rebuildMergedRooms() }
        }
        scope.launch {
            voiceRoomEngine.kickedFromRoomId.collectLatest { kickedId ->
                if (kickedId != null && kickedId == _activeRoomId.value) {
                    _activeRoomId.value = null
                    _roomScreenSharing.value = false
                    _error.value = "Вас исключили из комнаты"
                    voiceRoomEngine.clearKickedNotice()
                    rebuildMergedRooms()
                }
            }
        }
        scope.launch {
            _contacts.collectLatest {
                val me = ownRoomParticipant()
                voiceRoomEngine.updateIdentity(me.number, me.name, me.avatarUrl, me.telegram)
            }
        }
        scope.launch {
            _accountNumber.collectLatest {
                val me = ownRoomParticipant()
                voiceRoomEngine.updateIdentity(me.number, me.name, me.avatarUrl, me.telegram)
            }
        }
    }

    private fun execute(action: suspend () -> Unit) {
        scope.launch {
            if (!commandMutex.tryLock()) return@launch
            try {
                _error.value = null
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message ?: "Не удалось выполнить действие"
            } finally {
                commandMutex.unlock()
            }
        }
    }

    fun connect(username: String, password: String, domain: String) = connect(
        SipAccount(
            username = username.trim(), password = password, domain = domain.trim()
        )
    )

    fun connect(account: SipAccount) = execute {
        _accountNumber.value = account.username.trim()
        _contacts.value = _contacts.value.classifyForAccount(_accountNumber.value)
        _accountDraft.value = account
        pendingAccount = account
        account.domain.takeIf(String::isNotBlank)?.let { voiceRoomEngine.setDiscoverySubnetHint(it) }
        connectSip(account)
    }

    fun logout() = execute {
        publishPresence(EmployeeStatus.OFFLINE, force = true)
        voipEngine.unregister()
        accountStore.clear()
        pendingAccount = null
        _accountDraft.value = null
        _accountNumber.value = ""
        _contacts.value = _contacts.value.classifyForAccount("")
        _authenticationRequired.value = true
    }

    fun call(number: String) = execute {
        val dialableNumber = dialablePhoneNumber(number)
        val startedAt = Clock.System.now().toEpochMilliseconds()
        recordCall(dialableNumber, "Исходящий", startedAt, "outgoing:$dialableNumber:$startedAt")
        voipEngine.call(dialableNumber)
    }
    fun acceptCall() {
        if (_activeRoomId.value != null) leaveRoom()
        execute { voipEngine.acceptCall() }
    }
    fun retryRegistration() = execute { voipEngine.retryRegistration() }
    fun editSipAccount() { _authenticationRequired.value = true }
    fun declineCall() = execute { voipEngine.declineCall() }
    fun hangUp() {
        scope.launch {
            try {
                voipEngine.hangUp()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLog.warn("Hang up failed, forcing: ${error.message ?: error::class.simpleName}")
                runCatching { voipEngine.forceHangUp() }
                    .onFailure { failure -> AppLog.warn("Force hang up failed: ${failure.message}") }
            }
        }
    }
    fun inviteConferenceParticipant(number: String) = execute {
        voipEngine.inviteConferenceParticipant(dialablePhoneNumber(number))
    }
    fun mergeConference() = execute { voipEngine.mergeConference() }
    fun cancelConferenceInvite() = execute { voipEngine.cancelConferenceInvite() }
    fun removeConferenceParticipant(number: String) = execute { voipEngine.removeConferenceParticipant(number) }
    fun inviteConferenceParticipants(numbers: List<String>) = execute {
        voipEngine.inviteConferenceParticipants(numbers.map(::dialablePhoneNumber))
    }
    fun startConference(numbers: List<String>) = execute {
        voipEngine.startConference(numbers.map(::dialablePhoneNumber))
    }
    fun sendDtmf(digit: Char) {
        scope.launch {
            try {
                voipEngine.sendDtmf(digit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message ?: "Не удалось отправить DTMF"
            }
        }
    }
    fun transferToEmployee(contact: Contact) = execute {
        check(conferenceStatus.value.phase == com.qvoste.qtalk.voip.ConferencePhase.NONE) {
            "Перевод недоступен во время конференции"
        }
        val classifiedContact = contact.latestFrom(_contacts.value.classifyForAccount(_accountNumber.value))
            ?: error("Контакт больше не найден в справочнике")
        val code = transferCodeFor(classifiedContact)
            ?: error("Перевод доступен только на внутренний номер сотрудника")
        val activeCall = voipEngine.callStatus.value
        check(activeCall.state == com.qvoste.qtalk.voip.CallState.ACTIVE) {
            "Перевод доступен только во время разговора"
        }
        code.forEachIndexed { index, digit ->
            check(voipEngine.callStatus.value.state == com.qvoste.qtalk.voip.CallState.ACTIVE &&
                voipEngine.callStatus.value.connectedAtEpochMillis == activeCall.connectedAtEpochMillis) {
                "Звонок завершился до перевода"
            }
            voipEngine.sendDtmf(digit)
            if (index != code.lastIndex) delay(120)
        }
    }
    fun setConferenceHeld(held: Boolean) = execute { voipEngine.setConferenceHeld(held) }

    fun setMicrophoneMuted(muted: Boolean) = execute {
        voipEngine.setMicrophoneMuted(muted)
    }
    fun setSpeakerMuted(muted: Boolean) = execute {
        voipEngine.setSpeakerMuted(muted)
    }
    fun refreshAudioDevices() = execute { voipEngine.refreshAudioDevices() }
    fun selectInputAudioDevice(deviceId: String) = execute {
        voipEngine.selectInputAudioDevice(deviceId)
    }
    fun selectOutputAudioDevice(deviceId: String) = execute {
        voipEngine.selectOutputAudioDevice(deviceId)
    }
    fun setMicrophoneSensitivity(value: Float) = scope.launch {
        voipEngine.setMicrophoneSensitivity(value)
    }
    fun setSpeakerVolume(value: Float) = scope.launch {
        voipEngine.setSpeakerVolume(value)
    }

    fun setAudioProcessing(processing: com.qvoste.qtalk.voip.AudioProcessing) = execute {
        voipEngine.setAudioProcessing(processing)
    }
    fun startMicrophoneTest() = execute { voipEngine.startMicrophoneTest() }
    fun stopMicrophoneTest() = execute { voipEngine.stopMicrophoneTest() }

    fun setRingtoneVolume(value: Float) = execute {
        voipEngine.setRingtoneVolume(value)
    }
    fun previewRingtone(ringtoneId: String) = voipEngine.previewRingtone(ringtoneId)
    fun stopRingtonePreview() = voipEngine.stopRingtonePreview()
    fun selectRingtone(ringtoneId: String) = execute {
        voipEngine.selectRingtone(ringtoneId)
    }
    fun addContact(contact: Contact) {
        val normalized = contact.number.normalizedContactNumber()
        if (normalized.isNotBlank() && _contacts.value.any { it.number.normalizedContactNumber() == normalized }) return
        val updated = _contacts.value + contact.copy(source = ContactSource.LOCAL)
        contactStore.save(updated)
        _contacts.value = updated.classifyForAccount(_accountNumber.value)
    }
    fun updateContact(previous: Contact, updated: Contact) {
        val contacts = _contacts.value.toMutableList()
        val index = contacts.indexOf(previous.latestFrom(contacts))
        if (index < 0) return
        contacts[index] = updated.copy(status = contacts[index].status)
        contactStore.save(contacts)
        _contacts.value = contacts.classifyForAccount(_accountNumber.value)
        if (previous.name != updated.name || previous.number != updated.number) {
            val notes = _contactNotes.value.map { note ->
                if (note.belongsTo(previous)) note.copy(
                    contactName = updated.name,
                    contactNumber = updated.number
                ) else note
            }
            contactNoteStore.save(notes)
            _contactNotes.value = notes
            val history = _callHistory.value.map { item ->
                if (item.name == previous.name &&
                    item.number.normalizedContactNumber() == previous.number.normalizedContactNumber()
                ) item.copy(name = updated.name) else item
            }
            callHistoryStore.save(history)
            _callHistory.value = history
        }
    }
    fun deleteContact(contact: Contact) {
        val updated = _contacts.value.toMutableList().apply { remove(contact.latestFrom(this)) }
        contactStore.save(updated)
        _contacts.value = updated.classifyForAccount(_accountNumber.value)
    }
    fun markMissedCallsSeen() {
        val current = _callHistory.value
        val updated = current.map { item ->
            if (item.missed && !item.missedAcknowledged) {
                item.copy(missedAcknowledged = true)
            } else {
                item
            }
        }
        if (updated == current) return
        callHistoryStore.save(updated)
        _callHistory.value = updated
    }
    fun addContactNote(contact: Contact, text: String) {
        val normalizedText = text.trim()
        if (normalizedText.isBlank()) return
        val nextId = ((_contactNotes.value.mapNotNull { it.id.toLongOrNull() }.maxOrNull() ?: 0L) + 1L).toString()
        val updated = _contactNotes.value + ContactNote(
            id = nextId,
            contactName = contact.name,
            contactNumber = contact.number,
            text = normalizedText
        )
        contactNoteStore.save(updated)
        _contactNotes.value = updated
    }
    fun updateContactNote(note: ContactNote, text: String) {
        val normalizedText = text.trim()
        if (normalizedText.isBlank()) return
        updateNotes { notes -> notes.map { if (it.id == note.id) it.copy(text = normalizedText) else it } }
    }
    fun deleteContactNote(note: ContactNote) {
        updateNotes { notes -> notes.filterNot { it.id == note.id } }
    }
    private fun updateNotes(transform: (List<ContactNote>) -> List<ContactNote>) {
        val updated = transform(_contactNotes.value)
        contactNoteStore.save(updated)
        _contactNotes.value = updated
    }

    private fun recordCall(number: String, direction: String, startedAt: Long, id: String) {
        activeHistoryId = id
        activeCallSeen = direction == "Входящий"
        connectedAtMillis = 0L
        val normalizedNumber = number.normalizedContactNumber()
        val contact = _contacts.value.firstOrNull {
            it.number.normalizedContactNumber() == normalizedNumber
        }
        val item = HistoryItem(
            id = id,
            name = contact?.name ?: formatPhoneNumber(number).ifBlank { "Неизвестный номер" },
            number = number,
            direction = direction,
            startedAtEpochMillis = startedAt,
            telegram = contact?.telegram.orEmpty(),
            avatarUrl = contact?.avatarUrl.orEmpty()
        )
        val updated = (listOf(item) + _callHistory.value.filterNot { it.id == id }).take(MAX_HISTORY_ITEMS)
        callHistoryStore.save(updated)
        _callHistory.value = updated
    }

    private fun completeRecordedCall(status: com.qvoste.qtalk.voip.CallStatus) {
        val id = activeHistoryId ?: return
        val connectedAt = status.connectedAtEpochMillis.takeIf { it > 0L }
            ?: connectedAtMillis.takeIf { it > 0L }
        val seconds = if (connectedAt == null) 0L else
            ((Clock.System.now().toEpochMilliseconds() - connectedAt) / 1_000L).coerceAtLeast(1L)
        val updated = _callHistory.value.map { item ->
            if (item.id == id) item.copy(
                missed = item.direction == "Входящий" && connectedAt == null,
                durationSeconds = seconds
            ) else item
        }
        callHistoryStore.save(updated)
        _callHistory.value = updated
        activeHistoryId = null
        activeCallSeen = false
        connectedAtMillis = 0L
    }
    fun saveContactDatabaseUrl(url: String) = execute {
        val normalized = url.trim()
        employeePresenceService.saveEndpoint("")
        voipEngine.configureConferenceService("")
        lastPublishedStatus = null
        knownEmployeeStatuses.value = emptyMap()
        contactDatabaseService.saveSourceUrl(normalized)
        _contactDatabaseState.value = ContactDatabaseState(
            sourceUrl = normalized,
            message = if (normalized.isBlank()) "Google Таблица не подключена" else "Ожидает синхронизации"
        )
        if (normalized.isNotBlank()) syncContactDatabase()
    }
    fun syncContactDatabase() {
        val url = _contactDatabaseState.value.sourceUrl
        if (url.isBlank()) return
        scope.launch { performContactSync(url) }
    }
    fun disconnectContactDatabase() = saveContactDatabaseUrl("")

    private suspend fun performContactSync(url: String) {
        if (!contactSyncMutex.tryLock()) return
        try {
            _contactDatabaseState.value = _contactDatabaseState.value.copy(
                sourceUrl = url,
                syncing = true,
                message = "Загрузка контактов…",
                lastSyncSuccessful = null
            )
            val downloaded = contactDatabaseService.downloadContacts(url)
            val presenceEndpoint = contactDatabaseService.downloadPresenceEndpoint(url)
            if (_contactDatabaseState.value.sourceUrl != url) return
            voipEngine.configureConferenceService(presenceEndpoint)
            if (employeePresenceService.loadEndpoint() != presenceEndpoint) {
                employeePresenceService.saveEndpoint(presenceEndpoint)
                lastPublishedStatus = null
                if (registrationState.value == RegistrationState.REGISTERED) {
                    publishPresence(currentPresenceStatus(), force = true)
                }
            }
            val merged = mergeDownloadedContacts(_contacts.value, downloaded).map { contact ->
                knownEmployeeStatuses.value[contact.number.filter(Char::isDigit)]
                    ?.let { contact.copy(status = it) } ?: contact
            }
            contactStore.save(merged)
            _contacts.value = merged.classifyForAccount(_accountNumber.value)
            _contactDatabaseState.value = _contactDatabaseState.value.copy(
                syncing = false,
                message = "Загружено контактов: ${merged.size}",
                lastSyncSuccessful = true
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _contactDatabaseState.value = _contactDatabaseState.value.copy(
                syncing = false,
                message = e.message ?: "Не удалось загрузить контакты",
                lastSyncSuccessful = false
            )
        } finally {
            contactSyncMutex.unlock()
        }
    }

    private fun currentPresenceStatus(): EmployeeStatus =
        if (callStatus.value.state.isInProgress) EmployeeStatus.BUSY else _ownStatus.value

    fun setOwnStatus(status: EmployeeStatus) {
        if (!status.manualChoice) return
        _ownStatus.value = status
        presenceStatusStore.save(status)
        val extension = _accountNumber.value.filter(Char::isDigit)
        if (extension.isNotBlank()) applyPresence(mapOf(extension to status))
        scope.launch {
            if (registrationState.value == RegistrationState.REGISTERED) publishPresence(currentPresenceStatus(), force = true)
        }
    }

    fun setAutoPinOwnDepartment(enabled: Boolean) {
        _autoPinOwnDepartment.value = enabled
        uiPreferencesStore.saveAutoPinOwnDepartment(enabled)
    }

    fun installModule(id: String) = execute { moduleManager.install(id) }
    fun setModuleEnabled(id: String, enabled: Boolean) = execute { moduleManager.setEnabled(id, enabled) }
    fun uninstallModule(id: String) = execute { moduleManager.uninstall(id) }

    private fun ownRoomIdentityNumber(): String =
        _accountNumber.value.normalizedContactNumber().ifBlank { "local" }

    private fun ownRoomParticipant(): RoomParticipant {
        val ownNumber = ownRoomIdentityNumber()
        val contact = _contacts.value.firstOrNull {
            ownNumber != "local" && it.number.normalizedContactNumber() == ownNumber
        }
        return RoomParticipant(
            number = ownNumber,
            name = contact?.name?.takeIf(String::isNotBlank) ?: _accountNumber.value.ifBlank { "Вы" },
            avatarUrl = contact?.avatarUrl.orEmpty(),
            telegram = contact?.telegram.orEmpty(),
            muted = _roomMicrophoneMuted.value,
            deafened = _roomDeafened.value
        )
    }

    private fun saveRooms(updated: List<VoiceRoom>) {
        _localRooms.value = updated
        roomStore.save(updated)
        publishManagedRooms()
        rebuildMergedRooms()
    }

    private fun publishManagedRooms() {
        val own = ownRoomIdentityNumber()
        val managed = _localRooms.value.filter { it.canManage(own) }
        voiceRoomEngine.publishOwnedRooms(managed, _deletedRoomIds.value)
    }

    private fun rebuildMergedRooms() {
        val own = ownRoomIdentityNumber()
        val deleted = _deletedRoomIds.value
        val byId = linkedMapOf<String, VoiceRoom>()
        for (room in _localRooms.value) {
            if (room.id !in deleted) byId[room.id] = room
        }
        for (remote in voiceRoomEngine.remoteRooms.value) {
            if (remote.id in deleted) continue
            val existing = byId[remote.id]
            byId[remote.id] = if (existing == null) {
                remote
            } else {
                val preferRemoteMeta = !existing.isOwner(own) && remote.ownerNumber.isNotBlank()
                val base = if (preferRemoteMeta) remote else existing
                val remoteByNum = remote.participants.associateBy { it.number.normalizedContactNumber().ifBlank { it.number } }
                val localPrefsByNum = existing.participants.associateBy {
                    it.number.normalizedContactNumber().ifBlank { it.number }
                }
                val mergedParticipants = buildList {
                    for ((key, live) in remoteByNum) {
                        if (key == own) continue
                        val pref = localPrefsByNum[key]
                        add(
                            live.copy(
                                localMuted = (pref?.localMuted == true) || live.localMuted,
                                localVolume = if (pref != null && pref.localVolume != 1f) pref.localVolume else live.localVolume,
                                serverMuted = key in base.serverMutedNumbers || live.serverMuted
                            )
                        )
                    }
                }
                base.copy(
                    participants = mergedParticipants,
                    screenSharingNumber = remote.screenSharingNumber ?: existing.screenSharingNumber
                )
            }
        }

        // Enforce global invariant when live remote rooms exist: each remote participant number
        // can appear in at most one room (the live room reported by remoteRooms).
        val liveRoomByParticipant = mutableMapOf<String, String>()
        for (remote in voiceRoomEngine.remoteRooms.value) {
            if (remote.id in deleted) continue
            for (p in remote.participants) {
                val key = p.number.normalizedContactNumber().ifBlank { p.number }
                if (key.isNotBlank() && key != own) {
                    liveRoomByParticipant[key] = remote.id
                }
            }
        }

        val activeId = _activeRoomId.value
        val meSpeaking = voiceRoomEngine.localSpeaking.value && !_roomMicrophoneMuted.value && !_roomDeafened.value
        _rooms.value = byId.values.map { room ->
            val withoutMe = room.participants.filterNot { p ->
                val key = p.number.normalizedContactNumber().ifBlank { p.number }
                key == own || (liveRoomByParticipant[key] != null && liveRoomByParticipant[key] != room.id)
            }
            if (room.id == activeId) {
                val serverMuted = own in room.serverMutedNumbers
                val me = ownRoomParticipant().copy(
                    serverMuted = serverMuted,
                    speaking = meSpeaking && !serverMuted
                )
                room.copy(
                    participants = withoutMe + me,
                    screenSharingNumber = if (_roomScreenSharing.value) own else room.screenSharingNumber?.takeUnless { it == own }
                )
            } else {
                room.copy(
                    participants = withoutMe,
                    screenSharingNumber = room.screenSharingNumber?.takeUnless { it == own }
                )
            }
        }
    }

    private fun updateRoomParticipant(
        roomId: String,
        participantNumber: String,
        persist: Boolean = true,
        transform: (RoomParticipant) -> RoomParticipant
    ) {
        val normalizedTarget = participantNumber.normalizedContactNumber().ifBlank { participantNumber }
        val baseList = _localRooms.value.toMutableList()
        val idx = baseList.indexOfFirst { it.id == roomId }
        if (idx < 0) {
            val discovered = _rooms.value.firstOrNull { it.id == roomId } ?: return
            baseList.add(discovered)
        }
        var changed = false
        val updated = baseList.map { room ->
            if (room.id != roomId) room
            else {
                val exists = room.participants.any {
                    it.number.normalizedContactNumber().ifBlank { it.number } == normalizedTarget
                }
                val participants = if (exists) {
                    room.participants.map { participant ->
                        val normalized = participant.number.normalizedContactNumber().ifBlank { participant.number }
                        if (normalized == normalizedTarget) {
                            val next = transform(participant)
                            if (next != participant) changed = true
                            next
                        } else participant
                    }
                } else {
                    val live = _rooms.value.firstOrNull { it.id == roomId }?.participants?.firstOrNull {
                        it.number.normalizedContactNumber().ifBlank { it.number } == normalizedTarget
                    }
                    if (live != null) {
                        changed = true
                        room.participants + transform(live)
                    } else room.participants
                }
                room.copy(participants = participants)
            }
        }
        if (!changed) return
        _localRooms.value = updated
        if (persist) roomStore.save(updated)
        rebuildMergedRooms()
    }

    fun createRoom(
        name: String,
        description: String,
        maxParticipants: Int,
        isPrivate: Boolean
    ): VoiceRoom? {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _error.value = "Введите название комнаты"
            return null
        }
        val own = ownRoomIdentityNumber()
        val room = VoiceRoom(
            id = "room-${Clock.System.now().toEpochMilliseconds()}-${_localRooms.value.size}",
            name = cleanName,
            description = description.trim(),
            ownerNumber = own,
            maxParticipants = maxParticipants.coerceIn(2, 50),
            isPrivate = isPrivate
        )
        saveRooms(_localRooms.value + room)
        return room
    }

    fun updateRoom(
        roomId: String,
        name: String,
        description: String,
        maxParticipants: Int,
        isPrivate: Boolean
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _error.value = "Введите название комнаты"
            return
        }
        val own = ownRoomIdentityNumber()
        val current = _rooms.value.firstOrNull { it.id == roomId } ?: return
        if (!current.canManage(own)) {
            _error.value = "Недостаточно прав для настройки комнаты"
            return
        }
        saveRooms(
            _localRooms.value.map { room ->
                if (room.id == roomId) {
                    room.copy(
                        name = cleanName,
                        description = description.trim(),
                        maxParticipants = maxParticipants.coerceIn(2, 50),
                        isPrivate = isPrivate
                    )
                } else room
            }
        )
    }

    fun deleteRoom(roomId: String) {
        val own = ownRoomIdentityNumber()
        val current = _rooms.value.firstOrNull { it.id == roomId } ?: return
        if (!current.canManage(own)) {
            _error.value = "Недостаточно прав для удаления комнаты"
            return
        }
        if (_activeRoomId.value == roomId) leaveRoom()
        _deletedRoomIds.value = _deletedRoomIds.value + roomId
        saveRooms(_localRooms.value.filterNot { it.id == roomId })
    }

    fun joinRoom(roomId: String) {
        _rooms.value.firstOrNull { it.id == roomId } ?: return
        val previousId = _activeRoomId.value
        if (previousId != roomId) _roomScreenSharing.value = false
        _activeRoomId.value = roomId
        voiceRoomEngine.setJoinedRoom(roomId, _roomMicrophoneMuted.value, _roomDeafened.value, _roomScreenSharing.value)
        rebuildMergedRooms()
    }

    fun leaveRoom() {
        if (_activeRoomId.value == null) return
        _activeRoomId.value = null
        _roomScreenSharing.value = false
        voiceRoomEngine.setJoinedRoom(null, _roomMicrophoneMuted.value, _roomDeafened.value, false)
        rebuildMergedRooms()
    }

    fun toggleRoomMicrophone() {
        val nextMuted = !_roomMicrophoneMuted.value
        _roomMicrophoneMuted.value = nextMuted
        if (!nextMuted && _roomDeafened.value) _roomDeafened.value = false
        voiceRoomEngine.setJoinedRoom(_activeRoomId.value, nextMuted, _roomDeafened.value, _roomScreenSharing.value)
        rebuildMergedRooms()
    }

    fun toggleRoomDeafen() {
        val nextDeafened = !_roomDeafened.value
        _roomDeafened.value = nextDeafened
        if (nextDeafened) _roomMicrophoneMuted.value = true
        voiceRoomEngine.setJoinedRoom(_activeRoomId.value, _roomMicrophoneMuted.value, nextDeafened, _roomScreenSharing.value)
        rebuildMergedRooms()
    }

    fun toggleRoomScreenShare() {
        val roomId = _activeRoomId.value ?: return
        val nextSharing = !_roomScreenSharing.value
        _roomScreenSharing.value = nextSharing
        voiceRoomEngine.setJoinedRoom(roomId, _roomMicrophoneMuted.value, _roomDeafened.value, nextSharing)
        rebuildMergedRooms()
    }

    fun setRoomParticipantVolume(roomId: String, participantNumber: String, volume: Float) {
        val clamped = volume.coerceIn(0f, 2f)
        voiceRoomEngine.setParticipantAudio(participantNumber, clamped, clamped == 0f)
        updateRoomParticipant(roomId, participantNumber) {
            it.copy(localVolume = clamped, localMuted = clamped == 0f)
        }
    }

    fun toggleRoomParticipantLocalMute(roomId: String, participantNumber: String) {
        val normalized = participantNumber.normalizedContactNumber().ifBlank { participantNumber }
        val current = _rooms.value.firstOrNull { it.id == roomId }?.participants?.firstOrNull {
            it.number.normalizedContactNumber().ifBlank { it.number } == normalized
        }
        val nextMuted = !(current?.localMuted ?: false)
        voiceRoomEngine.setParticipantAudio(participantNumber, current?.localVolume ?: 1f, nextMuted)
        updateRoomParticipant(roomId, participantNumber) {
            it.copy(localMuted = nextMuted)
        }
    }

    fun toggleRoomParticipantServerMute(roomId: String, participantNumber: String) {
        val own = ownRoomIdentityNumber()
        val room = _rooms.value.firstOrNull { it.id == roomId } ?: return
        if (!room.canManage(own)) {
            _error.value = "Недостаточно прав для управления участниками"
            return
        }
        val normalized = participantNumber.normalizedContactNumber().ifBlank { participantNumber }
        val nextMuted = normalized !in room.serverMutedNumbers
        val nextSet = if (nextMuted) room.serverMutedNumbers + normalized else room.serverMutedNumbers - normalized
        val base = _localRooms.value.let { list -> if (list.any { it.id == roomId }) list else list + room }
        saveRooms(
            base.map { r ->
                if (r.id != roomId) r
                else r.copy(
                    serverMutedNumbers = nextSet,
                    participants = r.participants.map { p ->
                        val pKey = p.number.normalizedContactNumber().ifBlank { p.number }
                        if (pKey == normalized) p.copy(serverMuted = nextMuted, speaking = if (nextMuted) false else p.speaking) else p
                    }
                )
            }
        )
    }

    fun toggleRoomModerator(roomId: String, participantNumber: String) {
        val own = ownRoomIdentityNumber()
        val room = _rooms.value.firstOrNull { it.id == roomId } ?: return
        if (!room.isOwner(own) && room.ownerNumber.isNotBlank()) {
            _error.value = "Назначать модераторов может только создатель комнаты"
            return
        }
        val normalized = participantNumber.normalizedContactNumber().ifBlank { participantNumber }
        val updatedMods = if (room.moderatorNumbers.any { it.normalizedContactNumber().ifBlank { it } == normalized }) {
            room.moderatorNumbers.filterNot { it.normalizedContactNumber().ifBlank { it } == normalized }.toSet()
        } else {
            room.moderatorNumbers + normalized
        }
        val base = _localRooms.value.let { list -> if (list.any { it.id == roomId }) list else list + room }
        saveRooms(base.map { if (it.id == roomId) it.copy(moderatorNumbers = updatedMods) else it })
    }

    fun kickRoomParticipant(roomId: String, participantNumber: String) {
        val own = ownRoomIdentityNumber()
        val room = _rooms.value.firstOrNull { it.id == roomId } ?: return
        if (!room.canManage(own)) {
            _error.value = "Недостаточно прав для исключения участника"
            return
        }
        val normalized = participantNumber.normalizedContactNumber().ifBlank { participantNumber }
        if (normalized == own) return
        val base = _localRooms.value.let { list -> if (list.any { it.id == roomId }) list else list + room }
        saveRooms(
            base.map { current ->
                if (current.id != roomId) current
                else current.copy(
                    participants = current.participants.filterNot {
                        it.number.normalizedContactNumber().ifBlank { it.number } == normalized
                    },
                    moderatorNumbers = current.moderatorNumbers.filterNot {
                        it.normalizedContactNumber().ifBlank { it } == normalized
                    }.toSet(),
                    kickedNumbers = current.kickedNumbers + normalized,
                    screenSharingNumber = if (current.screenSharingNumber == normalized) null else current.screenSharingNumber
                )
            }
        )
    }

    fun addRoomParticipant(roomId: String, contact: Contact) {
        val room = _rooms.value.firstOrNull { it.id == roomId } ?: return
        val normalized = contact.number.normalizedContactNumber().ifBlank { contact.number }
        if (room.hasParticipant(normalized)) return
        val participant = RoomParticipant(
            number = normalized,
            name = contact.name.ifBlank { contact.number },
            avatarUrl = contact.avatarUrl,
            telegram = contact.telegram
        )
        val base = _localRooms.value.let { list -> if (list.any { it.id == roomId }) list else list + room }
        saveRooms(
            base.map { current ->
                if (current.id == roomId) current.copy(
                    participants = current.participants + participant,
                    kickedNumbers = current.kickedNumbers - normalized
                )
                else current
            }
        )
    }

    private suspend fun publishPresence(status: EmployeeStatus, force: Boolean = false) {
        val extension = _accountNumber.value.filter(Char::isDigit)
            .ifBlank { _accountDraft.value?.username.orEmpty().filter(Char::isDigit) }
        if (extension.isBlank()) return
        applyPresence(mapOf(extension to status))
        if (!employeePresenceService.enabled) return
        presencePublishMutex.withLock {
            if (!force && lastPublishedStatus == status) return
            try {
                employeePresenceService.publish(extension, status)
                lastPublishedStatus = status
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.warn("Presence publish failed: ${sanitizePresenceLogError(error)}")
            }
        }
    }

    private suspend fun refreshEmployeeStatuses() {
        try {
            val statuses = employeePresenceService.load().toMutableMap()
            val ownExtension = _accountNumber.value.filter(Char::isDigit)
            // A read started before our publication must not roll back our own status.
            if (ownExtension.isNotBlank()) {
                statuses[ownExtension] = if (registrationState.value == RegistrationState.REGISTERED)
                    currentPresenceStatus() else EmployeeStatus.OFFLINE
            }
            applyPresence(statuses)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLog.warn("Presence refresh failed: ${sanitizePresenceLogError(error)}")
        }
    }

    private fun sanitizePresenceLogError(error: Exception): String {
        val raw = error.message?.trim().orEmpty()
        if (raw.isEmpty()) return error::class.simpleName ?: "Exception"
        val lower = raw.lowercase()
        if (lower.contains("<!doctype") || lower.contains("<html")) {
            val prefix = raw.substringBefore("<!").substringBefore("<html").substringBefore("<HTML").trim()
            val exception = Regex("(Exception:[^<\\r\\n]+)", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.get(1)
                ?.replace(Regex("\\s+"), " ")
                ?.trim()
                .orEmpty()
            val detail = when {
                exception.isNotBlank() && prefix.isNotBlank() -> "$prefix $exception"
                exception.isNotBlank() -> "HTML error: $exception"
                prefix.isNotBlank() -> "$prefix [HTML response, ${raw.length} chars]"
                else -> "HTML response (${raw.length} chars)"
            }
            return detail.take(200)
        }
        return raw.lineSequence()
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
            .take(200)
    }

    private fun applyPresence(statuses: Map<String, EmployeeStatus>) {
        if (statuses.isEmpty()) return
        knownEmployeeStatuses.update { it + statuses }
        _contacts.update { contacts -> contacts.map { contact ->
            val extension = contact.number.filter(Char::isDigit)
            statuses[extension]?.let { contact.copy(status = it) } ?: contact
        }.classifyForAccount(_accountNumber.value) }
    }

    fun close() {
        voiceRoomEngine.stop()
        scope.cancel()
    }

    private companion object {
        const val CONTACT_SYNC_INTERVAL_MS = 15 * 60 * 1000L
        const val PRESENCE_SYNC_INTERVAL_MS = 5 * 1000L
        const val PRESENCE_HEARTBEAT_INTERVAL_MS = 30 * 1000L
        const val MAX_HISTORY_ITEMS = 1000
    }
}

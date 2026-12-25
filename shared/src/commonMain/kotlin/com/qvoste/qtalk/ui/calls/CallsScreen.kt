package com.qvoste.qtalk.ui.calls

import com.qvoste.qtalk.QTalkBuildInfo
import com.qvoste.qtalk.ui.calls.components.customRingtones
import com.qvoste.qtalk.ui.calls.components.importLocalMedia

import com.qvoste.qtalk.ui.calls.i18n.AppLanguage
import com.qvoste.qtalk.ui.calls.i18n.LocalAppLanguage
import com.qvoste.qtalk.ui.calls.i18n.uiText
import qtalk.shared.generated.resources.icon_settings_language
import qtalk.shared.generated.resources.icon_settings_support
import qtalk.shared.generated.resources.icon_github
import com.qvoste.qtalk.ui.calls.components.QTALK_REPOSITORY_URL
import com.qvoste.qtalk.ui.calls.components.openExternalUrl
import com.qvoste.qtalk.support.SupportScreen
import com.qvoste.qtalk.support.AppLog

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import com.qvoste.qtalk.ui.calls.components.QTalkAlertDialog as AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Clock
import com.qvoste.qtalk.modules.ModulesScreen
import com.qvoste.qtalk.modules.QTalkModuleInfo
import com.qvoste.qtalk.ui.calls.model.formatPhoneNumber
import com.qvoste.qtalk.ui.calls.model.VoiceRoom
import com.qvoste.qtalk.voip.CallState
import com.qvoste.qtalk.voip.TelephonyConnection
import com.qvoste.qtalk.voip.ConferenceStatus
import com.qvoste.qtalk.voip.ConferencePhase
import com.qvoste.qtalk.voip.CallStatus
import com.qvoste.qtalk.voip.AudioDeviceInfo
import com.qvoste.qtalk.voip.AudioSettings
import com.qvoste.qtalk.voip.AudioProcessing
import com.qvoste.qtalk.voip.RingtoneInfo
import com.qvoste.qtalk.voip.RegistrationState
import com.qvoste.qtalk.voip.ScreenFrame
import com.qvoste.qtalk.voip.SipAccount
import com.qvoste.qtalk.voip.SipTransport
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.DrawableResource
import qtalk.shared.generated.resources.Res
import qtalk.shared.generated.resources.icon_calls
import qtalk.shared.generated.resources.icon_rooms
import qtalk.shared.generated.resources.icon_history_missed
import qtalk.shared.generated.resources.icon_history_outgoing
import qtalk.shared.generated.resources.icon_history_incoming
import qtalk.shared.generated.resources.icon_contacts
import qtalk.shared.generated.resources.icon_notifications
import qtalk.shared.generated.resources.icon_backspace
import qtalk.shared.generated.resources.icon_call_hold
import qtalk.shared.generated.resources.icon_call_keypad
import qtalk.shared.generated.resources.icon_call_microphone
import qtalk.shared.generated.resources.icon_call_record
import qtalk.shared.generated.resources.icon_call_speaker
import qtalk.shared.generated.resources.icon_call_transfer
import qtalk.shared.generated.resources.icon_company
import qtalk.shared.generated.resources.icon_department
import qtalk.shared.generated.resources.icon_phone
import qtalk.shared.generated.resources.icon_position
import qtalk.shared.generated.resources.icon_search
import qtalk.shared.generated.resources.icon_settings
import qtalk.shared.generated.resources.icon_settings_about
import qtalk.shared.generated.resources.icon_settings_database
import qtalk.shared.generated.resources.icon_settings_headphones
import qtalk.shared.generated.resources.icon_settings_logout
import qtalk.shared.generated.resources.icon_settings_modules
import qtalk.shared.generated.resources.icon_settings_microphone
import qtalk.shared.generated.resources.icon_settings_ringtone
import qtalk.shared.generated.resources.icon_settings_volume_high
import qtalk.shared.generated.resources.icon_settings_volume_low
import qtalk.shared.generated.resources.icon_settings_theme
import qtalk.shared.generated.resources.icon_settings_scale
import qtalk.shared.generated.resources.icon_telegram
import qtalk.shared.generated.resources.icon_add_contact
import qtalk.shared.generated.resources.icon_pin
import qtalk.shared.generated.resources.icon_plus
import qtalk.shared.generated.resources.logo_white_transparent
import qtalk.shared.generated.resources.logo_light_transparent
import qtalk.shared.generated.resources.logo_black
import com.qvoste.qtalk.ui.calls.model.*
import com.qvoste.qtalk.ui.calls.components.onSecondaryClick
import com.qvoste.qtalk.ui.calls.theme.*
import com.qvoste.qtalk.ui.calls.components.Sidebar
import com.qvoste.qtalk.ui.calls.components.Avatar
import com.qvoste.qtalk.ui.calls.components.AvatarWithStatus
import com.qvoste.qtalk.ui.calls.components.ContactAvatar
import com.qvoste.qtalk.ui.calls.components.ContactAvatarWithStatus
import com.qvoste.qtalk.ui.calls.components.CircleIconAction
import com.qvoste.qtalk.ui.calls.components.CircleResourceAction
import com.qvoste.qtalk.ui.calls.components.EmptyMessage
import com.qvoste.qtalk.ui.calls.components.DialerPanel
import com.qvoste.qtalk.ui.calls.components.IncomingCallOverlay
import com.qvoste.qtalk.ui.calls.components.ActiveCallOverlay
import com.qvoste.qtalk.ui.calls.components.CallOverlayDialog
import com.qvoste.qtalk.ui.calls.components.QTalkButton
import com.qvoste.qtalk.ui.calls.components.QTalkButtonVariant
import androidx.compose.material3.HorizontalDivider
import com.qvoste.qtalk.ui.calls.components.QTalkDialog
import com.qvoste.qtalk.ui.calls.components.QTalkTextField
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import com.qvoste.qtalk.ui.calls.components.CallOverlayBlur


@Composable
fun CallsScreen(
    viewModel: CallsViewModel,
    themeMode: ThemeMode = ThemeMode.DARK,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    appVersion: String = QTalkBuildInfo.VERSION,
    availableUpdateVersion: String? = null,
    availableUpdateDescription: String? = null,
    onCheckForUpdates: suspend ((String, Float?) -> Unit) -> Unit = { it("Проверка обновлений недоступна", null) },
    callOverlayCollapsed: Boolean = false,
    onCollapseCall: () -> Unit = {},
    externalDialRequest: ExternalDialRequest? = null,
    onExternalDialRequestConsumed: (Long) -> Unit = {}
) {
    val registration by viewModel.registrationState.collectAsState()
    val registrationMessage by viewModel.registrationMessage.collectAsState()
    val connection by viewModel.connectionStatus.collectAsState()
    val call by viewModel.callStatus.collectAsState()
    val conference by viewModel.conferenceStatus.collectAsState()
    val error by viewModel.error.collectAsState()
    val ownStatus by viewModel.ownStatus.collectAsState()
    val autoPinOwnDepartment by viewModel.autoPinOwnDepartment.collectAsState()
    val accountNumber by viewModel.accountNumber.collectAsState()
    val authenticationRequired by viewModel.authenticationRequired.collectAsState()
    val accountDraft by viewModel.accountDraft.collectAsState()
    val audioSettings by viewModel.audioSettings.collectAsState()
    val contacts by viewModel.contacts.collectAsState()
    val contactNotes by viewModel.contactNotes.collectAsState()
    val callHistory by viewModel.callHistory.collectAsState()
    val rooms by viewModel.rooms.collectAsState()
    val activeRoomId by viewModel.activeRoomId.collectAsState()
    val roomMicrophoneMuted by viewModel.roomMicrophoneMuted.collectAsState()
    val roomDeafened by viewModel.roomDeafened.collectAsState()
    val roomScreenSharing by viewModel.roomScreenSharing.collectAsState()
    val modules by viewModel.modules.collectAsState()
    val contactDatabaseState by viewModel.contactDatabaseState.collectAsState()

    if (authenticationRequired) {
        SipLoginScreen(
            draft = accountDraft,
            registration = registration,
            registrationMessage = registrationMessage,
            error = error,
            onLogin = viewModel::connect
        )
        return
    }

    CallsContent(
        conference = conference,
        onRemoveParticipant = viewModel::removeConferenceParticipant,
        onInviteConference = viewModel::inviteConferenceParticipants,
        onStartConference = viewModel::startConference,
        onMergeConference = viewModel::mergeConference,
        onCancelConference = viewModel::cancelConferenceInvite,
        connection = connection,
        onRetryConnection = viewModel::retryRegistration,
        onEditSipAccount = viewModel::editSipAccount,
        registration = registration,
        call = call,
        error = error,
        ownStatus = ownStatus,
        onOwnStatusChange = viewModel::setOwnStatus,
        autoPinOwnDepartment = autoPinOwnDepartment,
        onAutoPinOwnDepartmentChange = viewModel::setAutoPinOwnDepartment,
        accountNumber = accountNumber,
        account = accountDraft,
        audioSettings = audioSettings,
        contacts = contacts,
        contactNotes = contactNotes,
        history = callHistory,
        contactDatabaseState = contactDatabaseState,
        themeMode = themeMode,
        onThemeModeChange = onThemeModeChange,
        appVersion = appVersion,
        availableUpdateVersion = availableUpdateVersion,
        availableUpdateDescription = availableUpdateDescription,
        onCheckForUpdates = onCheckForUpdates,
        onCall = viewModel::call,
        onAccept = viewModel::acceptCall,
        onDecline = viewModel::declineCall,
        onHangUp = viewModel::hangUp,
        onDtmf = viewModel::sendDtmf,
        onTransferEmployee = viewModel::transferToEmployee,
        onMicrophoneMutedChange = viewModel::setMicrophoneMuted,
        onConferenceHeldChange = viewModel::setConferenceHeld,
        onSpeakerMutedChange = viewModel::setSpeakerMuted,
        callOverlayCollapsed = callOverlayCollapsed,
        onCollapseCall = onCollapseCall,
        externalDialRequest = externalDialRequest,
        onExternalDialRequestConsumed = onExternalDialRequestConsumed,
        onLogout = viewModel::logout,
        onRefreshAudioDevices = viewModel::refreshAudioDevices,
        onSelectInputAudioDevice = viewModel::selectInputAudioDevice,
        onSelectOutputAudioDevice = viewModel::selectOutputAudioDevice,
        onMicrophoneSensitivityChange = viewModel::setMicrophoneSensitivity,

        onSpeakerVolumeChange = viewModel::setSpeakerVolume,
        onAudioProcessingChange = viewModel::setAudioProcessing,
        onStartMicrophoneTest = viewModel::startMicrophoneTest,
        onStopMicrophoneTest = viewModel::stopMicrophoneTest,
        onRingtoneVolumeChange = viewModel::setRingtoneVolume,
        onPreviewRingtone = viewModel::previewRingtone,
        onStopRingtonePreview = viewModel::stopRingtonePreview,
        onSelectRingtone = viewModel::selectRingtone,
        onAddContact = viewModel::addContact,
        onUpdateContact = viewModel::updateContact,
        onDeleteContact = viewModel::deleteContact,
        onMissedCallsSeen = viewModel::markMissedCallsSeen,
        onAddContactNote = viewModel::addContactNote,
        onUpdateContactNote = viewModel::updateContactNote,
        onDeleteContactNote = viewModel::deleteContactNote,
        onSaveContactDatabaseUrl = viewModel::saveContactDatabaseUrl,
        onSyncContactDatabase = viewModel::syncContactDatabase,
        onDisconnectContactDatabase = viewModel::disconnectContactDatabase,
        rooms = rooms,
        activeRoomId = activeRoomId,
        roomMicrophoneMuted = roomMicrophoneMuted,
        roomDeafened = roomDeafened,
        roomScreenSharing = roomScreenSharing,
        roomScreenFrameFlow = viewModel.roomScreenFrame,
        activeNativeViewerHandleFlow = viewModel.activeNativeViewerHandle,
        onCreateRoom = { name, description, maxParticipants, isPrivate ->
            viewModel.createRoom(name, description, maxParticipants, isPrivate)
        },
        onUpdateRoom = viewModel::updateRoom,
        onDeleteRoom = viewModel::deleteRoom,
        onJoinRoom = viewModel::joinRoom,
        onLeaveRoom = viewModel::leaveRoom,
        onToggleRoomMicrophone = viewModel::toggleRoomMicrophone,
        onToggleRoomDeafen = viewModel::toggleRoomDeafen,
        onToggleRoomScreenShare = viewModel::toggleRoomScreenShare,
        onSetRoomParticipantVolume = viewModel::setRoomParticipantVolume,
        onToggleRoomParticipantLocalMute = viewModel::toggleRoomParticipantLocalMute,
        onToggleRoomParticipantServerMute = viewModel::toggleRoomParticipantServerMute,
        onToggleRoomModerator = viewModel::toggleRoomModerator,
        onKickRoomParticipant = viewModel::kickRoomParticipant,
        onAddRoomParticipant = viewModel::addRoomParticipant,
        modules = modules,
        onInstallModule = viewModel::installModule,
        onToggleModuleEnabled = viewModel::setModuleEnabled,
        onUninstallModule = viewModel::uninstallModule
    )
}

@Composable
private fun SipLoginScreen(
    draft: SipAccount?,
    registration: RegistrationState,
    registrationMessage: String,
    error: String?,
    onLogin: (SipAccount) -> Unit
) {
    var username by rememberSaveable(draft) { mutableStateOf(draft?.username.orEmpty()) }
    var domain by rememberSaveable(draft) { mutableStateOf(draft?.domain.orEmpty()) }
    var port by rememberSaveable(draft) { mutableStateOf((draft?.port ?: 5060).toString()) }
    var realm by rememberSaveable(draft) { mutableStateOf(draft?.realm ?: "asterisk") }
    var expires by rememberSaveable(draft) { mutableStateOf((draft?.registrationExpires ?: 3600).toString()) }
    var transport by rememberSaveable(draft) { mutableStateOf(draft?.transport ?: SipTransport.UDP) }
    var useHa1 by rememberSaveable(draft) { mutableStateOf(!draft?.ha1.isNullOrBlank()) }
    var secret by rememberSaveable(draft) { mutableStateOf(draft?.ha1 ?: draft?.password.orEmpty()) }
    val connecting = registration == RegistrationState.CONNECTING
    val canLogin = username.isNotBlank() && domain.isNotBlank() && secret.isNotBlank() &&
        port.toIntOrNull() in 1..65535 && (expires.toIntOrNull() ?: 0) >= 60

    Box(
        Modifier.fillMaxSize().background(AppBackground).systemBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.fillMaxWidth().widthIn(max = 520.dp).background(ControlBackground, RoundedCornerShape(22.dp)).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(if (IsLightTheme) Res.drawable.logo_light_transparent else Res.drawable.logo_white_transparent),
                contentDescription = "QTalk",
                modifier = Modifier.size(54.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text(uiText("Вход в QTalk"), color = TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(7.dp))
            Text(
                uiText("Введите данные вашей внутренней SIP-линии"),
                color = TextSecondary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))

            LoginField(username, { username = it.filter(Char::isDigit) }, "SIP-логин", connecting)
            Spacer(Modifier.height(12.dp))
            LoginField(domain, { domain = it.trim() }, "SIP-сервер", connecting)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LoginField(port, { port = it.filter(Char::isDigit) }, "Порт", connecting, Modifier.weight(1f))
                LoginField(realm, { realm = it }, "Realm", connecting, Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SipTransport.entries.forEach { option ->
                    Box(
                        Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (transport == option) Primary else PanelBackground)
                            .clickable(enabled = !connecting) { transport = option },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(option.name, color = TextPrimary, fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            LoginField(
                secret,
                { secret = it.trim() },
                if (useHa1) "HA1 (MD5)" else "Пароль",
                connecting,
                password = !useHa1
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !connecting) {
                    useHa1 = !useHa1
                    secret = ""
                }.padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(18.dp).border(1.dp, Primary, RoundedCornerShape(4.dp))
                        .background(if (useHa1) Primary else Color.Transparent, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (useHa1) Text("✓", color = TextPrimary, fontSize = 12.sp)
                }
                Spacer(Modifier.width(9.dp))
                Text(uiText("Использовать готовый HA1 вместо пароля"), color = TextSecondary, fontSize = 11.sp)
            }
            Spacer(Modifier.height(8.dp))
            LoginField(expires, { expires = it.filter(Char::isDigit) }, "Срок регистрации, секунд", connecting)
            Spacer(Modifier.height(22.dp))

            if (registrationMessage.isNotBlank() || error != null) {
                Text(
                    uiText(error ?: registrationMessage),
                    color = if (registration == RegistrationState.FAILED || error != null) Danger else Primary,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
            }

            Button(
                onClick = {
                    onLogin(
                        SipAccount(
                            username = username.trim(),
                            password = secret.takeUnless { useHa1 },
                            ha1 = secret.takeIf { useHa1 },
                            realm = realm.trim().ifBlank { null },
                            domain = domain.trim(),
                            port = port.toInt(),
                            transport = transport,
                            registrationExpires = expires.toInt()
                        )
                    )
                },
                enabled = canLogin && !connecting,
                colors = ButtonDefaults.buttonColors(containerColor = Primary),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Text(uiText(if (connecting) "Подключение..." else "Войти"))
            }
        }
    }
}

@Composable
private fun LoginField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    locked: Boolean,
    modifier: Modifier = Modifier.fillMaxWidth(),
    password: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(uiText(label)) },
        singleLine = true,
        enabled = !locked,
        visualTransformation = if (password) PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = darkTextFieldColors()
    )
}

@Composable
private fun CallsContent(
    conference: ConferenceStatus,
    onRemoveParticipant: (String) -> Unit,
    onInviteConference: (List<String>) -> Unit,
    onStartConference: (List<String>) -> Unit,
    onMergeConference: () -> Unit,
    onCancelConference: () -> Unit,
    connection: TelephonyConnection,
    onRetryConnection: () -> Unit,
    onEditSipAccount: () -> Unit,
    registration: RegistrationState,
    call: CallStatus,
    error: String?,
    ownStatus: EmployeeStatus,
    onOwnStatusChange: (EmployeeStatus) -> Unit,
    autoPinOwnDepartment: Boolean,
    onAutoPinOwnDepartmentChange: (Boolean) -> Unit,
    accountNumber: String,
    account: SipAccount?,
    audioSettings: AudioSettings,
    contacts: List<Contact>,
    contactNotes: List<ContactNote>,
    history: List<HistoryItem>,
    contactDatabaseState: ContactDatabaseState,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    appVersion: String,
    availableUpdateVersion: String?,
    availableUpdateDescription: String?,
    onCheckForUpdates: suspend ((String, Float?) -> Unit) -> Unit,
    onCall: (String) -> Unit,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onHangUp: () -> Unit,
    onDtmf: (Char) -> Unit,
    onTransferEmployee: (Contact) -> Unit,
    onMicrophoneMutedChange: (Boolean) -> Unit,
    onConferenceHeldChange: (Boolean) -> Unit,
    onSpeakerMutedChange: (Boolean) -> Unit,
    callOverlayCollapsed: Boolean,
    onCollapseCall: () -> Unit,
    externalDialRequest: ExternalDialRequest?,
    onExternalDialRequestConsumed: (Long) -> Unit,
    onLogout: () -> Unit,
    onRefreshAudioDevices: () -> Unit,
    onSelectInputAudioDevice: (String) -> Unit,
    onSelectOutputAudioDevice: (String) -> Unit,
    onMicrophoneSensitivityChange: (Float) -> Unit,

    onSpeakerVolumeChange: (Float) -> Unit,
    onAudioProcessingChange: (AudioProcessing) -> Unit,
    onStartMicrophoneTest: () -> Unit,
    onStopMicrophoneTest: () -> Unit,
    onRingtoneVolumeChange: (Float) -> Unit,
    onPreviewRingtone: (String) -> Unit,
    onStopRingtonePreview: () -> Unit,
    onSelectRingtone: (String) -> Unit,
    onAddContact: (Contact) -> Unit,
    onUpdateContact: (Contact, Contact) -> Unit,
    onDeleteContact: (Contact) -> Unit,
    onMissedCallsSeen: () -> Unit,
    onAddContactNote: (Contact, String) -> Unit,
    onUpdateContactNote: (ContactNote, String) -> Unit,
    onDeleteContactNote: (ContactNote) -> Unit,
    onSaveContactDatabaseUrl: (String) -> Unit,
    onSyncContactDatabase: () -> Unit,
    onDisconnectContactDatabase: () -> Unit,
    rooms: List<VoiceRoom> = emptyList(),
    activeRoomId: String? = null,
    roomMicrophoneMuted: Boolean = false,
    roomDeafened: Boolean = false,
    roomScreenSharing: Boolean = false,
    roomScreenFrame: ScreenFrame? = null,
    roomScreenFrameFlow: kotlinx.coroutines.flow.StateFlow<ScreenFrame?>? = null,
    activeNativeViewerHandleFlow: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    onCreateRoom: (String, String, Int, Boolean) -> Unit = { _, _, _, _ -> },
    onUpdateRoom: (String, String, String, Int, Boolean) -> Unit = { _, _, _, _, _ -> },
    onDeleteRoom: (String) -> Unit = {},
    onJoinRoom: (String) -> Unit = {},
    onLeaveRoom: () -> Unit = {},
    onToggleRoomMicrophone: () -> Unit = {},
    onToggleRoomDeafen: () -> Unit = {},
    onToggleRoomScreenShare: () -> Unit = {},
    onSetRoomParticipantVolume: (String, String, Float) -> Unit = { _, _, _ -> },
    onToggleRoomParticipantLocalMute: (String, String) -> Unit = { _, _ -> },
    onToggleRoomParticipantServerMute: (String, String) -> Unit = { _, _ -> },
    onToggleRoomModerator: (String, String) -> Unit = { _, _ -> },
    onKickRoomParticipant: (String, String) -> Unit = { _, _ -> },
    onAddRoomParticipant: (String, Contact) -> Unit = { _, _ -> },
    modules: List<QTalkModuleInfo> = emptyList(),
    onInstallModule: (String) -> Unit = {},
    onToggleModuleEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onUninstallModule: (String) -> Unit = {}
) {
    var section by rememberSaveable { mutableStateOf(AppSection.CALLS) }
    var callsFilter by rememberSaveable { mutableStateOf(CallFilter.ALL) }
    var contactsFilter by rememberSaveable { mutableStateOf(ContactFilter.ALL) }
    var sidebarAccountOpen by remember { mutableStateOf(false) }
    if (sidebarAccountOpen) {
        ProfileStatusDialog(
            contact = contacts.firstOrNull { it.number == accountNumber },
            account = account,
            ownStatus = ownStatus,
            online = registration == RegistrationState.REGISTERED &&
                connection != TelephonyConnection.NETWORK_UNAVAILABLE,
            onSelectStatus = onOwnStatusChange,
            onLogout = onLogout,
            onDismiss = { sidebarAccountOpen = false }
        )
    }
    var number by rememberSaveable { mutableStateOf("") }
    var selectedContact by remember { mutableStateOf<Contact?>(null) }
    var showAddContact by rememberSaveable { mutableStateOf(false) }
    var newContactInitialNumber by remember { mutableStateOf("") }
    var editingContact by remember { mutableStateOf<Contact?>(null) }
    var showConferencePicker by remember { mutableStateOf(false) }
    var creatingRoom by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var dialerTextInputFocused by remember { mutableStateOf(false) }
    val notificationStore = remember { runCatching { notificationHistoryStore() } }
    val loadedNotifications = remember { notificationStore.mapCatching { it.load() } }
    var notifications by remember { mutableStateOf(loadedNotifications.getOrDefault(emptyList())) }
    var notificationStorageError by remember {
        mutableStateOf(null)
    }
    var notificationOutageActive by remember { mutableStateOf(false) }
    val historyListState = rememberLazyListState()
    val roomsListState = rememberLazyListState()
    val contactListState = rememberLazyListState()
    val settingsListState = rememberLazyListState()
    val notificationsListState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    val scrollDensity = LocalDensity.current
    val ownNormalizedNumber = accountNumber.normalizedContactNumber()
    val ownDepartment = contacts.firstOrNull {
        ownNormalizedNumber.isNotBlank() && it.number.normalizedContactNumber() == ownNormalizedNumber
    }?.department.orEmpty()
    val autoPinnedNumbers = if (autoPinOwnDepartment && ownDepartment.isNotBlank()) {
        contacts.filter {
            it.department.equals(ownDepartment, ignoreCase = true) &&
                (ownNormalizedNumber.isBlank() || it.number.normalizedContactNumber() != ownNormalizedNumber)
        }
            .map { it.number.normalizedContactNumber() }
            .toSet()
    } else emptySet()
    LaunchedEffect(error) {
        error?.let { AppLog.warn("Action failed: $it") }
    }
    LaunchedEffect(notifications) {
        if (loadedNotifications.isFailure) return@LaunchedEffect
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                notificationStore.getOrThrow().save(notifications)
            }
            notificationStorageError = null
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AppLog.warn("Notification history could not be saved")
        }
    }
    LaunchedEffect(availableUpdateVersion, availableUpdateDescription) {
        availableUpdateVersion?.let { version ->
            notifications = notifications.withUpdate(
                version, availableUpdateDescription.orEmpty(), Clock.System.now().toEpochMilliseconds()
            )
        }
    }
    LaunchedEffect(connection) {
        if (connection == TelephonyConnection.CONNECTED || connection == TelephonyConnection.DISCONNECTED) {
            notificationOutageActive = false
        }
        if (connection.retryable && !notificationOutageActive) {
            notificationOutageActive = true
            val now = Clock.System.now().toEpochMilliseconds()
            if (notifications.firstOrNull { it.category == NotificationCategory.SYSTEM }?.let { now - it.timestamp > 60_000 } != false) {
                notifications = (listOf(SavedNotification("connection:$now", now, NotificationCategory.SYSTEM,
                    "Нет связи с телефонией", "Проверьте подключение к сети. QTalk автоматически повторит подключение.")) + notifications).take(200)
            }
        }
    }
    val keyboardDialFocus = remember { FocusRequester() }
    val searchFocusRequester = remember { FocusRequester() }
    val hasUnreadUpdate = notifications.any { !it.read && !it.deleted }
    val showCallOverlay = (call.state == CallState.INCOMING && !callOverlayCollapsed) ||
        (call.state == CallState.ACTIVE && !callOverlayCollapsed)
    LaunchedEffect(call.state) {
        if (call.state != CallState.ACTIVE) showConferencePicker = false
    }

    LaunchedEffect(Unit) { keyboardDialFocus.requestFocus() }
    LaunchedEffect(contacts) {
        selectedContact = selectedContact?.latestFrom(contacts)
    }
    LaunchedEffect(section, notifications) {
        if (section == AppSection.NOTIFICATIONS) {
            if (notifications.any { !it.read }) notifications = notifications.map { it.copy(read = true) }
        }
    }
    LaunchedEffect(externalDialRequest?.id) {
        val request = externalDialRequest ?: return@LaunchedEffect
        section = AppSection.CALLS
        number = formatPhoneNumber(request.number)
        selectedContact = contacts.firstOrNull { contact ->
            contact.number.normalizedContactNumber() == request.number.normalizedContactNumber()
        }
        showAddContact = false
        editingContact = null
        onExternalDialRequestConsumed(request.id)
    }
    fun startCall(target: String) {
        val cleanNumber = target.trim()
        if (cleanNumber.isBlank()) return
        onCall(cleanNumber)
    }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .background(AppBackground)
            .focusRequester(keyboardDialFocus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val deltaDp = when (event.key) {
                    Key.DirectionDown -> 64.dp
                    Key.DirectionUp -> (-64).dp
                    Key.PageDown -> 320.dp
                    Key.PageUp -> (-320).dp
                    else -> return@onPreviewKeyEvent false
                }
                if (searchFocused || dialerTextInputFocused || call.state.isInProgress ||
                    showAddContact || editingContact != null || sidebarAccountOpen || showConferencePicker
                ) return@onPreviewKeyEvent false
                val target = when (section) {
                    AppSection.CALLS -> historyListState
                    AppSection.ROOMS -> roomsListState
                    AppSection.CONTACTS -> contactListState
                    AppSection.SETTINGS -> settingsListState
                    AppSection.NOTIFICATIONS -> notificationsListState
                }
                val step = with(scrollDensity) { deltaDp.toPx() }
                scrollScope.launch { target.scrollBy(step) }
                true
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false

                if (event.isCtrlPressed && event.key == Key.F) {
                    searchFocusRequester.requestFocus()
                    return@onKeyEvent true
                }
                if (event.key == Key.Escape && showCallOverlay) {
                    onCollapseCall()
                    return@onKeyEvent true
                }
                if (searchFocused || dialerTextInputFocused || call.state.isInProgress ||
                    showAddContact || editingContact != null
                ) return@onKeyEvent false

                when {
                    event.key == Key.Backspace && number.isNotEmpty() -> {
                        number = number.dropLast(1)
                        selectedContact = contacts.firstOrNull { contact ->
                            contact.number.normalizedContactNumber() == number.normalizedContactNumber()
                        }
                        true
                    }
                    event.utf16CodePoint > 0 -> {
                        val character = event.utf16CodePoint.toChar()
                        if (character.isDigit() || character == '*' || character == '#' || character == '+') {
                            number += character
                            selectedContact = contacts.firstOrNull { contact ->
                                contact.number.normalizedContactNumber() == number.normalizedContactNumber()
                            }
                            true
                        } else false
                    }
                    else -> false
                }
            }
            .focusable()
    ) {
        // На половине экрана освобождаем место центральной колонке.
        // Windows пересчитывает половину экрана с учётом системного DPI.
        val compact = maxWidth < 1100.dp
        val unscaledDensity = LocalUnscaledDensity.current ?: LocalDensity.current
        val scaledDensity = LocalDensity.current
        val appliedScale = scaledDensity.density / unscaledDensity.density
        Row(Modifier.fillMaxSize()
            .then(if (showCallOverlay || showConferencePicker) Modifier.blur(CallOverlayBlur) else Modifier)) {
            CompositionLocalProvider(LocalDensity provides unscaledDensity) {
              Sidebar(
                selected = section,
                registration = registration,
                compact = compact,
                accountContact = contacts.firstOrNull { it.number == accountNumber },
                ownStatus = ownStatus,
                connection = connection,
                hasNotifications = hasUnreadUpdate,
                inActiveRoom = activeRoomId != null,
                onAccountClick = { sidebarAccountOpen = true },
                onSelect = {
                    searchFocused = false
                    section = it
                    keyboardDialFocus.requestFocus()
                }
              )
            }

            when (section) {
                AppSection.CALLS -> CallsHome(
                    onCreateConference = if (registration == RegistrationState.REGISTERED && !call.state.isInProgress)
                        ({ creatingRoom = true; showConferencePicker = true }) else null,
                    modifier = Modifier.weight(1f),
                    compact = compact,
                    contacts = contacts,
                    autoPinOwnDepartment = autoPinOwnDepartment,
                    ownDepartment = ownDepartment,
                    ownNumber = accountNumber,
                    historyListState = historyListState,
                    history = history,
                    selectedFilter = callsFilter,
                    onFilterChange = { callsFilter = it },
                    onAddContact = {
                        editingContact = null
                        newContactInitialNumber = ""
                        showAddContact = true
                    },
                    onShowAllContacts = { section = AppSection.CONTACTS },
                    onSelectContact = {
                        selectedContact = it
                        number = formatPhoneNumber(it.number)
                    },
                    onSelectHistory = { item ->
                        val normalizedNumber = item.number.normalizedContactNumber()
                        selectedContact = contacts.firstOrNull { contact ->
                            normalizedNumber.isNotEmpty() &&
                                contact.number.normalizedContactNumber() == normalizedNumber
                        }
                        number = formatPhoneNumber(item.number)
                        showAddContact = false
                        editingContact = null
                    },
                    onQuickCall = {
                        number = formatPhoneNumber(it)
                        if (registration == RegistrationState.REGISTERED && !call.state.isInProgress) {
                            startCall(it)
                        }
                    },
                    onMissedCallsSeen = onMissedCallsSeen,
                    canTransfer = call.state == CallState.ACTIVE && conference.phase == ConferencePhase.NONE,
                    onTransferEmployee = onTransferEmployee,
                    onSearchFocusChange = { searchFocused = it },
                    search = searchQuery,
                    onSearchChange = { searchQuery = it },
                    searchFocusRequester = searchFocusRequester
                )
                AppSection.ROOMS -> RoomsSection(
                    modifier = Modifier.weight(1f),
                    compact = compact,
                    rooms = rooms,
                    activeRoomId = activeRoomId,
                    ownNumber = accountNumber,
                    contacts = contacts,
                    microphoneMuted = roomMicrophoneMuted,
                    deafened = roomDeafened,
                    screenSharing = roomScreenSharing,
                    screenFrame = roomScreenFrame,
                    screenFrameFlow = roomScreenFrameFlow,
                    activeNativeViewerHandleFlow = activeNativeViewerHandleFlow,
                    autoPinOwnDepartment = autoPinOwnDepartment,
                    ownDepartment = ownDepartment,
                    onShowAllContacts = { section = AppSection.CONTACTS },
                    onSelectContact = {
                        selectedContact = it
                        number = formatPhoneNumber(it.number)
                    },
                    onAddContact = {
                        section = AppSection.CONTACTS
                        editingContact = null
                        newContactInitialNumber = ""
                        showAddContact = true
                    },
                    canTransfer = call.state == CallState.ACTIVE && conference.phase == ConferencePhase.NONE,
                    onTransferEmployee = onTransferEmployee,
                    search = searchQuery,
                    onSearchChange = { searchQuery = it },
                    onSearchFocusChange = { searchFocused = it },
                    searchFocusRequester = searchFocusRequester,
                    listState = roomsListState,
                    onCreateRoom = onCreateRoom,
                    onUpdateRoom = onUpdateRoom,
                    onDeleteRoom = onDeleteRoom,
                    onJoinRoom = onJoinRoom,
                    onLeaveRoom = onLeaveRoom,
                    onToggleMicrophone = onToggleRoomMicrophone,
                    onToggleDeafen = onToggleRoomDeafen,
                    onToggleScreenShare = onToggleRoomScreenShare,
                    onSetParticipantVolume = onSetRoomParticipantVolume,
                    onToggleParticipantLocalMute = onToggleRoomParticipantLocalMute,
                    onToggleParticipantServerMute = onToggleRoomParticipantServerMute,
                    onToggleModerator = onToggleRoomModerator,
                    onKickParticipant = onKickRoomParticipant,
                    onAddParticipant = onAddRoomParticipant
                )
                AppSection.CONTACTS -> ContactsSection(
                    selectedFilter = contactsFilter,
                    onFilterChange = { contactsFilter = it },
                    modifier = Modifier.weight(1f),
                    compact = compact,
                    contacts = contacts,
                    autoPinOwnDepartment = autoPinOwnDepartment,
                    ownDepartment = ownDepartment,
                    ownNumber = accountNumber,
                    contactListState = contactListState,
                    onAddContact = {
                        editingContact = null
                        newContactInitialNumber = ""
                        showAddContact = true
                    },
                    onSelectContact = {
                        selectedContact = it
                        number = formatPhoneNumber(it.number)
                    },
                    onCallContact = {
                        number = formatPhoneNumber(it.number)
                        selectedContact = it
                        if (registration == RegistrationState.REGISTERED && !call.state.isInProgress) {
                            startCall(it.number)
                        }
                    },
                    onEditContact = {
                        showAddContact = false
                        editingContact = it
                    },
                    canTransfer = call.state == CallState.ACTIVE && conference.phase == ConferencePhase.NONE,
                    onTransferEmployee = onTransferEmployee,
                    onSearchFocusChange = { searchFocused = it },
                    search = searchQuery,
                    onSearchChange = { searchQuery = it },
                    searchFocusRequester = searchFocusRequester
                )
                AppSection.SETTINGS -> SipSettings(
                    modifier = Modifier.weight(1f),
                    compact = compact,
                    contacts = contacts,
                    account = account,
                    audioSettings = audioSettings,
                    registration = registration,
                    autoPinOwnDepartment = autoPinOwnDepartment,
                    ownDepartment = ownDepartment,
                    settingsListState = settingsListState,
                    onAutoPinOwnDepartmentChange = onAutoPinOwnDepartmentChange,
                    onLogout = onLogout,
                    onRefreshAudioDevices = onRefreshAudioDevices,
                    onSelectInputAudioDevice = onSelectInputAudioDevice,
                    onSelectOutputAudioDevice = onSelectOutputAudioDevice,
                    onMicrophoneSensitivityChange = onMicrophoneSensitivityChange,

                    onSpeakerVolumeChange = onSpeakerVolumeChange,
                    onAudioProcessingChange = onAudioProcessingChange,
                    onStartMicrophoneTest = onStartMicrophoneTest,
                    onStopMicrophoneTest = onStopMicrophoneTest,
                    onRingtoneVolumeChange = onRingtoneVolumeChange,
                    onPreviewRingtone = onPreviewRingtone,
                    onStopRingtonePreview = onStopRingtonePreview,
                    onSelectRingtone = onSelectRingtone,
                    contactDatabaseState = contactDatabaseState,
                    themeMode = themeMode,
                    onThemeModeChange = onThemeModeChange,
                    appVersion = appVersion,
                    onCheckForUpdates = onCheckForUpdates,
                    onSaveContactDatabaseUrl = onSaveContactDatabaseUrl,
                    onSyncContactDatabase = onSyncContactDatabase,
                    onDisconnectContactDatabase = onDisconnectContactDatabase,
                    onAddContact = {
                        section = AppSection.CONTACTS
                        editingContact = null
                        newContactInitialNumber = ""
                        showAddContact = true
                    },
                    onShowAllContacts = { section = AppSection.CONTACTS },
                    onSelectContact = {
                        selectedContact = it
                        number = formatPhoneNumber(it.number)
                    },
                    canTransfer = call.state == CallState.ACTIVE && conference.phase == ConferencePhase.NONE,
                    onTransferEmployee = onTransferEmployee,
                    onSearchFocusChange = { searchFocused = it },
                    search = searchQuery,
                    onSearchChange = { searchQuery = it },
                    searchFocusRequester = searchFocusRequester,
                    modules = modules,
                    onInstallModule = onInstallModule,
                    onToggleModuleEnabled = onToggleModuleEnabled,
                    onUninstallModule = onUninstallModule
                )
                AppSection.NOTIFICATIONS -> NotificationsSection(
                    notifications = notifications,
                    onDeleteNotifications = { ids ->
                        notifications = notifications.map { notification ->
                            if (notification.id in ids) {
                                notification.copy(deleted = true, read = true, title = "", description = "", version = "")
                            } else {
                                notification
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    compact = compact,
                    contacts = contacts,
                    onAddContact = {
                        section = AppSection.CONTACTS
                        editingContact = null
                        newContactInitialNumber = ""
                        showAddContact = true
                    },
                    onShowAllContacts = { section = AppSection.CONTACTS },
                    onSelectContact = {
                        selectedContact = it
                        number = formatPhoneNumber(it.number)
                    },
                    canTransfer = call.state == CallState.ACTIVE && conference.phase == ConferencePhase.NONE,
                    onTransferEmployee = onTransferEmployee,
                    onSearchFocusChange = { searchFocused = it },
                    search = searchQuery,
                    onSearchChange = { searchQuery = it },
                    searchFocusRequester = searchFocusRequester,
                    availableUpdateVersion = availableUpdateVersion,
                    onOpenUpdate = { section = AppSection.SETTINGS },
                    autoPinOwnDepartment = autoPinOwnDepartment,
                    ownDepartment = ownDepartment,
                    ownNumber = accountNumber,
                    storageError = notificationStorageError,
                    listState = notificationsListState
                )
            }

            CompositionLocalProvider(LocalDensity provides Density(
                unscaledDensity.density * minOf(appliedScale, 1f),
                unscaledDensity.fontScale * maxOf(appliedScale, 1f)
            )) {
                val contactBeingEdited = editingContact
                val deletableContact = if (showAddContact) null else contactBeingEdited ?: selectedContact
                DialerPanel(
                    number = number,
                    contact = selectedContact?.latestFrom(contacts),
                    autoPinnedContact = selectedContact?.let {
                        it.number.normalizedContactNumber() in autoPinnedNumbers
                    } == true,
                    contactBeingEdited = contactBeingEdited,
                    creatingContact = showAddContact,
                    initialContactNumber = newContactInitialNumber,
                    onCreateContact = { initial ->
                        newContactInitialNumber = initial
                        editingContact = null
                        showAddContact = true
                    },
                    accountNumber = accountNumber,
                    registration = registration,
                    call = call,
                    error = error,
                    compact = compact,
                    contactHistory = selectedContact?.let { selected ->
                        history.filter { item ->
                            item.number.normalizedContactNumber() == selected.number.normalizedContactNumber()
                        }
                    } ?: history.filter { it.number.normalizedContactNumber() ==
                        (if (call.state.isInProgress) call.number else number).normalizedContactNumber() },
                    contactNotes = selectedContact?.let { selected ->
                        contactNotes.filter { it.belongsTo(selected) }
                            .sortedByDescending { it.id.toLongOrNull() ?: 0L }
                    }.orEmpty(),
                    onNumberChange = {
                        number = it.filter { char ->
                            char.isDigit() || char == '*' || char == '#' || char == '+' || char == ' '
                        }
                        selectedContact = contacts.firstOrNull { contact ->
                            contact.number.normalizedContactNumber() == number.normalizedContactNumber()
                        }
                    },
                    onEditContact = {
                        showAddContact = false
                        editingContact = it
                    },
                    onToggleFavorite = { original ->
                        val updated = original.copy(favorite = !original.favorite)
                        onUpdateContact(original, updated)
                        selectedContact = updated
                    },
                    onCancelContactEdit = {
                        showAddContact = false
                        editingContact = null
                    },
                    onSaveContact = { updated ->
                        val duplicate = contacts.firstOrNull {
                            it.number.normalizedContactNumber() == updated.number.normalizedContactNumber()
                        }
                        if (contactBeingEdited == null) {
                            if (duplicate == null) onAddContact(updated)
                        } else onUpdateContact(contactBeingEdited, updated)
                        val saved = if (contactBeingEdited == null) duplicate ?: updated.copy(source = ContactSource.LOCAL) else updated
                        val selection = contactSelectionAfterSave(saved, contacts, number, call)
                        selectedContact = selection.contact
                        number = selection.dialNumber
                        showAddContact = false
                        editingContact = null
                    },
                    onDeleteContact = deletableContact?.let { original ->
                        {
                            onDeleteContact(original)
                            if (selectedContact == original) {
                                selectedContact = null
                                number = ""
                            }
                            editingContact = null
                        }
                    },
                    onAddNote = { text -> selectedContact?.let { onAddContactNote(it, text) } },
                    onUpdateNote = onUpdateContactNote,
                    onDeleteNote = onDeleteContactNote,
                    onTextInputFocusChange = { dialerTextInputFocused = it },
                    onCall = { startCall(number) },
                    onHangUp = onHangUp,
                    onTransferEmployee = onTransferEmployee
                )
            }
        }

        if (call.state == CallState.INCOMING && !callOverlayCollapsed && !showConferencePicker) {
            val caller = contacts.firstOrNull { it.matchesCallNumber(call.number) }
            CompositionLocalProvider(LocalCallLightControls provides (themeMode == ThemeMode.LIGHT)) {
            CallsTheme(ThemeMode.DARK) {
                IncomingCallOverlay(
                    roomParticipants = if (conference.roomId.isBlank()) emptyList() else conference.participants.map { participant ->
                        contacts.firstOrNull { it.matchesCallNumber(participant) }?.name ?: formatPhoneNumber(participant) },
                    number = call.number.ifBlank { "Неизвестный номер" },
                    callerName = caller?.name,
                    callerTelegram = caller?.telegram.orEmpty(),
                    callerAvatarUrl = caller?.avatarUrl.orEmpty(),
                    onAccept = onAccept,
                    onDecline = onDecline
                )
            }
            }
        }


        if (call.state == CallState.ACTIVE && !callOverlayCollapsed && !showConferencePicker) {
            val activeContact = contacts.firstOrNull { it.matchesCallNumber(call.number) }
            CompositionLocalProvider(LocalCallLightControls provides (themeMode == ThemeMode.LIGHT)) {
            CallsTheme(ThemeMode.DARK) {
                ActiveCallOverlay(
                    conference = conference,
                    conferenceError = error,
                    ownNumber = accountNumber,
                    contactForNumber = { participant -> contacts.firstOrNull { it.matchesCallNumber(participant) } },
                    onRemoveParticipant = onRemoveParticipant,
                    onAddParticipant = { creatingRoom = false; showConferencePicker = true },
                    onMergeConference = onMergeConference,
                    onCancelConference = onCancelConference,
                    number = call.number,
                    callerName = activeContact?.name,
                    callerTelegram = activeContact?.telegram.orEmpty(),
                    callerAvatarUrl = activeContact?.avatarUrl.orEmpty(),
                    connectedAtEpochMillis = call.connectedAtEpochMillis,
                    onHangUp = onHangUp,
                    onCollapse = onCollapseCall,
                    onDtmf = onDtmf,
                    onMicrophoneMutedChange = onMicrophoneMutedChange,
                    onConferenceHeldChange = onConferenceHeldChange,
                    onSpeakerMutedChange = onSpeakerMutedChange
                )
            }
            }
        }

        if (showConferencePicker) {
            ConferenceParticipantDialog(contacts, accountNumber, if (creatingRoom) "" else call.number,
                existingNumbers = if (creatingRoom) emptyList() else conference.participants + conference.pendingNumbers,
                creatingRoom = creatingRoom,
                onInvite = { targets -> showConferencePicker = false
                    if (creatingRoom) onStartConference(targets) else onInviteConference(targets) },
                onDismiss = { showConferencePicker = false })
        }
        LaunchedEffect(connection, registration) {
            if (connection.showWarning || registration == RegistrationState.FAILED) {
                AppLog.warn("Telephony state: connection=${connection.name} registration=${registration.name}")
            }
        }
    }
}

@Composable
private fun ConferenceParticipantDialog(
    contacts: List<Contact>, ownNumber: String, currentNumber: String,
    existingNumbers: List<String>, creatingRoom: Boolean,
    onInvite: (List<String>) -> Unit, onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    val excluded = (existingNumbers + ownNumber + currentNumber).map { it.normalizedContactNumber() }.filter(String::isNotBlank).toSet()
    val capacity = (com.qvoste.qtalk.voip.MAX_CONFERENCE_PARTICIPANTS - excluded.size).coerceAtLeast(0)
    val contactsByTarget = remember(contacts) {
        contacts.associateBy { it.number.ifBlank { it.phone } }
    }
    CallOverlayDialog(
        onDismissRequest = onDismiss,
        containerColor = ControlBackground,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    uiText(if (creatingRoom) "Создать конференцию" else "Добавить участников"),
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppBackground)
                        .border(1.dp, DividerColor, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        "${selected.size} ${uiText("из")} $capacity",
                        color = if (selected.size >= capacity && capacity > 0) Primary else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        text = {
            Column(Modifier.widthIn(min = 280.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                QTalkTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = uiText("Имя или номер"),
                    leadingIcon = Res.drawable.icon_search,
                    modifier = Modifier.fillMaxWidth()
                )
                if (selected.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        selected.forEach { target ->
                            val label = contactsByTarget[target]?.name?.ifBlank { target } ?: target
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Primary.copy(alpha = 0.14f))
                                    .border(1.dp, Primary.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                    .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    label,
                                    color = TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                                Text(
                                    "×",
                                    color = Primary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { selected = selected - target }
                                        .padding(horizontal = 3.dp)
                                )
                            }
                        }
                    }
                }
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(contacts.filter {
                        val number = it.number.ifBlank { it.phone }.normalizedContactNumber()
                        number.isNotBlank() && number !in excluded && it.matchesSearch(search)
                    }) { contact ->
                        val target = contact.number.ifBlank { contact.phone }
                        val checked = target in selected
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (checked) Primary.copy(alpha = 0.12f) else Color.Transparent)
                                .border(
                                    width = 1.dp,
                                    color = if (checked) Primary.copy(alpha = 0.35f) else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    selected = if (checked) selected - target
                                    else if (selected.size < capacity) selected + target
                                    else selected
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatarWithStatus(contact.name, contact.telegram, 36, contact.status.color, contact.avatarUrl)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(contact.name, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOf(target, contact.position).filter(String::isNotBlank).joinToString(" • "), color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(if (checked) Primary else AppBackground)
                                    .border(
                                        width = if (checked) 0.dp else 1.5.dp,
                                        color = if (checked) Primary else DividerColor,
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (checked) {
                                    val checkColor = OnPrimary
                                    Canvas(Modifier.size(11.dp)) {
                                        val path = Path().apply {
                                            moveTo(size.width * 0.14f, size.height * 0.54f)
                                            lineTo(size.width * 0.40f, size.height * 0.80f)
                                            lineTo(size.width * 0.88f, size.height * 0.24f)
                                        }
                                        drawPath(
                                            path = path,
                                            color = checkColor,
                                            style = Stroke(
                                                width = 1.8.dp.toPx(),
                                                cap = StrokeCap.Round,
                                                join = StrokeJoin.Round
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            QTalkButton(
                text = "${uiText("Пригласить")} (${selected.size})",
                onClick = { onInvite(selected.toList()) },
                variant = QTalkButtonVariant.PRIMARY,
                enabled = selected.size >= if (creatingRoom) 2 else 1
            )
        },
        dismissButton = {
            QTalkButton(
                text = uiText("Отмена"),
                onClick = onDismiss,
                variant = QTalkButtonVariant.SECONDARY
            )
        }
    )
}

@Composable
private fun CallsHome(
    onCreateConference: (() -> Unit)?,
    modifier: Modifier,
    compact: Boolean,
    contacts: List<Contact>,
    autoPinOwnDepartment: Boolean,
    ownDepartment: String,
    ownNumber: String = "",
    history: List<HistoryItem>,
    historyListState: LazyListState,
    onAddContact: () -> Unit,
    onShowAllContacts: () -> Unit,
    onSelectContact: (Contact) -> Unit,
    onSelectHistory: (HistoryItem) -> Unit,
    onQuickCall: (String) -> Unit,
    onMissedCallsSeen: () -> Unit,
    canTransfer: Boolean,
    onTransferEmployee: (Contact) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    search: String,
    onSearchChange: (String) -> Unit,
    selectedFilter: CallFilter,
    onFilterChange: (CallFilter) -> Unit,
    searchFocusRequester: FocusRequester
) {
    val filter = selectedFilter
    val unreadMissedCount = history.count { it.missed && !it.missedAcknowledged }

    LaunchedEffect(filter, unreadMissedCount) {
        if (filter == CallFilter.MISSED && unreadMissedCount > 0) {
            onMissedCallsSeen()
        }
    }
    val visibleHistory = history.filter {
        val matchesSearch = it.matchesSearch(search)
        val matchesFilter = when (filter) {
            CallFilter.ALL -> true
            CallFilter.MISSED -> it.missed
            CallFilter.OUTGOING -> it.direction == "Исходящий"
            CallFilter.INCOMING -> it.direction == "Входящий"
        }
        matchesSearch && matchesFilter
    }

    Column(
        modifier.fillMaxHeight().padding(
            start = if (compact) 40.dp else 38.dp,
            top = 16.dp,
            end = if (compact) 13.dp else 18.dp,
            bottom = 20.dp
        )
    ) {
        SearchAndAddBar(search, onSearchChange, onAddContact, onSearchFocusChange, searchFocusRequester)
        Spacer(Modifier.height(35.dp))
        FavoritesSection(
            contacts = contacts,
            autoPinOwnDepartment = autoPinOwnDepartment,
            ownDepartment = ownDepartment,
            ownNumber = ownNumber,
            compact = compact,
            trailingText = "Все  ›",
            onTrailingClick = onShowAllContacts,
            onSelectContact = onSelectContact,
            onAddContact = onAddContact,
            canTransfer = canTransfer,
            onTransferEmployee = onTransferEmployee
        )

        Spacer(Modifier.height(if (compact) 28.dp else 32.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            FilterBar(filter, false, unreadMissedCount, onFilterChange)
            onCreateConference?.let { create ->
                Box(
                    Modifier.heightIn(min = 40.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClick = create
                        ).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(uiText("Создать конференцию"), color = Primary, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.height(18.dp))

        if (visibleHistory.isEmpty()) {
            EmptyMessage(if (history.isEmpty()) "История звонков пока пуста" else "Ничего не найдено")
        } else {
            val now = Clock.System.now().toEpochMilliseconds()
            val groups = visibleHistory.groupBy { historyDateHeading(it.startedAtEpochMillis, now) }
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                state = historyListState,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                groups.forEach { (heading, calls) ->
                    item {
                        Text(
                            uiText(heading),
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)
                        )
                    }
                    items(calls, key = { it.id }) { item ->
                        val currentAvatarUrl = contacts.firstOrNull {
                            it.telegram.isNotBlank() && it.telegram.equals(item.telegram, ignoreCase = true)
                        }?.avatarUrl?.takeIf(String::isNotBlank) ?: item.avatarUrl
                        HistoryRow(item, onQuickCall, onSelectHistory, currentAvatarUrl)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    focusRequester: FocusRequester
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().height(41.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChange(it.isFocused) }
            .background(ControlBackground, RoundedCornerShape(35.dp)),
        singleLine = true,
        textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
        cursorBrush = SolidColor(Primary),
        decorationBox = { innerTextField ->
            Row(
                Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(Res.drawable.icon_search),
                    contentDescription = "Поиск",
                    modifier = Modifier.size(19.dp),
                    colorFilter = if (IsLightTheme) ColorFilter.tint(TextSecondary) else null
                )
                Spacer(Modifier.width(14.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            uiText("Поиск контакта, номера или компании..."),
                            color = TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            }
        }
    )
}

@Composable
internal fun SearchAndAddBar(
    search: String,
    onSearchChange: (String) -> Unit,
    onAddContact: () -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    searchFocusRequester: FocusRequester
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            SearchField(search, onSearchChange, onSearchFocusChange, searchFocusRequester)
        }
        Spacer(Modifier.width(14.dp))
        CircleResourceAction(Res.drawable.icon_add_contact, 40, 20, 16, ControlBackground, onAddContact)
    }
}

@Composable
private fun FavoriteItem(
    contact: Contact,
    canTransfer: Boolean,
    onTransferEmployee: (Contact) -> Unit,
    onClick: () -> Unit
) {
    val displayName = contact.name.trim().split(Regex("\\s+")).getOrNull(1)
        ?: contact.name.trim().substringBefore(' ')
    Column(
        modifier = Modifier.width(104.dp)
            .clip(RoundedCornerShape(12.dp))
            .onSecondaryClick(canTransfer && transferCodeFor(contact) != null) { onTransferEmployee(contact) }
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ContactAvatarWithStatus(contact.name, contact.telegram, 54, contact.status.color, contact.avatarUrl)
        Spacer(Modifier.height(2.dp))
        Text(
            displayName,
            color = TextPrimary,
            fontSize = 12.sp,
            lineHeight = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            formatPhoneNumber(contact.number),
            color = TextSecondary,
            fontSize = 10.sp,
            lineHeight = 11.sp,
            maxLines = 1
        )
    }
}

private fun pinnedContacts(
    contacts: List<Contact>,
    autoPinOwnDepartment: Boolean,
    ownDepartment: String,
    ownNumber: String = ""
): List<Contact> {
    val normalizedOwn = ownNumber.normalizedContactNumber()
    return contacts.filter {
        it.favorite || (autoPinOwnDepartment && ownDepartment.isNotBlank() &&
            it.department.equals(ownDepartment, ignoreCase = true) &&
            (normalizedOwn.isBlank() || it.number.normalizedContactNumber() != normalizedOwn))
    }
}

@Composable
internal fun FavoritesSection(
    contacts: List<Contact>,
    compact: Boolean,
    trailingText: String,
    onTrailingClick: () -> Unit,
    onSelectContact: (Contact) -> Unit,
    onAddContact: () -> Unit,
    canTransfer: Boolean,
    onTransferEmployee: (Contact) -> Unit,
    autoPinOwnDepartment: Boolean = false,
    ownDepartment: String = "",
    ownNumber: String = ""
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(uiText("Избранное"), color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Text(
            uiText(trailingText),
            color = TextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.clickable(onClick = onTrailingClick)
        )
    }
    Spacer(Modifier.height(12.dp))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = if (compact) 4.dp else 6.dp
        Row(
            // Symmetric overflow places the viewport 25 dp left of the content edge.
            // This cancels the centered avatar's 25 dp inset without a second offset.
            modifier = Modifier.requiredWidth(maxWidth + 50.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(gap)
        ) {
            pinnedContacts(contacts, autoPinOwnDepartment, ownDepartment, ownNumber).forEach { contact ->
                FavoriteItem(contact, canTransfer, onTransferEmployee) { onSelectContact(contact) }
            }
            Column(
                modifier = Modifier.width(104.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircleResourceAction(Res.drawable.icon_plus, 54, 14, 14, ControlBackground, onAddContact)
                Spacer(Modifier.height(2.dp))
                Text(uiText("Добавить"), color = TextSecondary, fontSize = 12.sp, lineHeight = 12.sp)
            }
        }
    }
}

@Composable
private fun FilterBar(selected: CallFilter, compact: Boolean, missedCount: Int, onSelect: (CallFilter) -> Unit) {
    SegmentedBar(
        options = CallFilter.entries.map {
            if (it == CallFilter.MISSED && missedCount > 0) "${it.title}  $missedCount" else it.title
        },
        selectedIndex = CallFilter.entries.indexOf(selected),
        onSelect = { onSelect(CallFilter.entries[it]) },
        fillWidth = compact,
        indicatorIndex = if (missedCount > 0) CallFilter.entries.indexOf(CallFilter.MISSED) else null
    )
}

@Composable
private fun HistoryRow(
    item: HistoryItem,
    onCall: (String) -> Unit,
    onSelect: (HistoryItem) -> Unit,
    avatarUrl: String = item.avatarUrl
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val directionIcon = when {
        item.missed -> Res.drawable.icon_history_missed
        item.direction == "Исходящий" -> Res.drawable.icon_history_outgoing
        else -> Res.drawable.icon_history_incoming
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp)) {
        Row(
            Modifier.requiredWidth(maxWidth + 16.dp).fillMaxHeight()
                .clip(RoundedCornerShape(12.dp)).clickable { onSelect(item) }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ContactAvatar(item.name, item.telegram, 46, avatarUrl)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, color = TextPrimary, fontSize = 13.sp, lineHeight = 13.sp,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(directionIcon), contentDescription = null, modifier = Modifier.size(9.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(uiText(if (item.missed) "Пропущенный" else item.direction),
                        color = if (item.missed) Danger else TextSecondary,
                        fontSize = 11.sp, lineHeight = 13.sp)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatHistoryTimestamp(item.startedAtEpochMillis, Clock.System.now().toEpochMilliseconds()).takeLast(5),
                    color = TextSecondary, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.End)
                Text(uiText(formatCallDuration(item.durationSeconds).ifBlank { "—" }),
                    color = TextSecondary, fontSize = 10.sp, lineHeight = 12.sp,
                    textAlign = TextAlign.End)
            }
            Spacer(Modifier.width(14.dp))
            CircleIconAction(Res.drawable.icon_calls, 34, ControlBackground) { onCall(item.number) }
            Spacer(Modifier.width(10.dp))
            Box {
                Text("⋮", color = TextSecondary, fontSize = 20.sp,
                    modifier = Modifier.clickable { menuExpanded = true }.padding(8.dp))
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text(uiText("Позвонить")) }, onClick = {
                        menuExpanded = false
                        onCall(item.number)
                    })
                    DropdownMenuItem(text = { Text(uiText("Копировать номер")) }, onClick = {
                        menuExpanded = false
                        clipboard.setText(AnnotatedString(item.number))
                    })
                }
            }
        }
    }
}

@Composable
private fun SipSettings(
    modifier: Modifier,
    compact: Boolean,
    contacts: List<Contact>,
    account: SipAccount?,
    audioSettings: AudioSettings,
    registration: RegistrationState,
    autoPinOwnDepartment: Boolean,
    ownDepartment: String,
    settingsListState: LazyListState = rememberLazyListState(),
    onAutoPinOwnDepartmentChange: (Boolean) -> Unit,
    onLogout: () -> Unit,
    onRefreshAudioDevices: () -> Unit,
    onSelectInputAudioDevice: (String) -> Unit,
    onSelectOutputAudioDevice: (String) -> Unit,
    onMicrophoneSensitivityChange: (Float) -> Unit,

    onSpeakerVolumeChange: (Float) -> Unit,
    onAudioProcessingChange: (AudioProcessing) -> Unit,
    onStartMicrophoneTest: () -> Unit,
    onStopMicrophoneTest: () -> Unit,
    onRingtoneVolumeChange: (Float) -> Unit,
    onPreviewRingtone: (String) -> Unit,
    onStopRingtonePreview: () -> Unit,
    onSelectRingtone: (String) -> Unit,
    contactDatabaseState: ContactDatabaseState,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    appVersion: String,
    onCheckForUpdates: suspend ((String, Float?) -> Unit) -> Unit,
    onSaveContactDatabaseUrl: (String) -> Unit,
    onSyncContactDatabase: () -> Unit,
    onDisconnectContactDatabase: () -> Unit,
    onAddContact: () -> Unit,
    onShowAllContacts: () -> Unit,
    onSelectContact: (Contact) -> Unit,
    canTransfer: Boolean,
    onTransferEmployee: (Contact) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    search: String,
    onSearchChange: (String) -> Unit,
    searchFocusRequester: FocusRequester,
    modules: List<QTalkModuleInfo> = emptyList(),
    onInstallModule: (String) -> Unit = {},
    onToggleModuleEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onUninstallModule: (String) -> Unit = {}
) {
    var showAccount by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { onStopMicrophoneTest() }
    }
    var showSupport by remember { mutableStateOf(false) }
    var showModules by remember { mutableStateOf(false) }
    var showInputDevices by remember { mutableStateOf(false) }
    var showOutputDevices by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { onStopRingtonePreview() } }
    var showRingtones by remember { mutableStateOf(false) }
    var showDatabase by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showScale by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }
    val languageSettings = LocalAppLanguage.current
    val interfaceScale = LocalInterfaceScale.current
    var updateMessage by remember { mutableStateOf<String?>(null) }
    var updateProgress by remember { mutableStateOf<Float?>(null) }
    var updating by remember { mutableStateOf(false) }
    val updateScope = rememberCoroutineScope()
    var databaseUrl by remember(contactDatabaseState.sourceUrl) {
        mutableStateOf(contactDatabaseState.sourceUrl)
    }
    var microphoneSensitivity by remember(audioSettings.microphoneSensitivity) {
        mutableStateOf(audioSettings.microphoneSensitivity)
    }
    var speakerVolume by remember(audioSettings.speakerVolume) {
        mutableStateOf(audioSettings.speakerVolume)
    }
    var ringtoneVolume by remember(audioSettings.ringtoneVolume) {
        mutableStateOf(audioSettings.ringtoneVolume)
    }
    val inputName = audioSettings.inputDevices
        .firstOrNull { it.id == audioSettings.selectedInputDeviceId }?.name ?: "Системный"
    val outputName = audioSettings.outputDevices
        .firstOrNull { it.id == audioSettings.selectedOutputDeviceId }?.name ?: "Системный"
    val ringtoneName = audioSettings.ringtones
        .firstOrNull { it.id == audioSettings.selectedRingtoneId }?.name ?: "Вариант - 1"
    val accountNumber = account?.username.orEmpty().trim()
    val accountContact = contacts.firstOrNull { contact ->
        contact.number.normalizedContactNumber() == accountNumber.normalizedContactNumber()
    }
    val accountName = accountContact?.name ?: accountNumber.takeIf(String::isNotBlank)?.let { uiText("Внутренний $it") }
        ?: uiText("SIP-аккаунт")
    val accountPosition = accountContact?.position.orEmpty().ifBlank { uiText("Должность не указана") }
    val accountStatusColor = if (registration == RegistrationState.REGISTERED) {
        accountContact?.status?.color ?: Online
    } else TextSecondary

    LaunchedEffect(Unit) { onRefreshAudioDevices() }

    val settingsView = when {
        showSupport -> "support"
        showModules -> "modules"
        else -> "main"
    }
    val slideOffsetPx = with(LocalDensity.current) { 24.dp.roundToPx() }
    AnimatedContent(
        targetState = settingsView,
        modifier = modifier.fillMaxHeight(),
        transitionSpec = {
            val enteringSub = targetState != "main"
            val enter = fadeIn(tween(180, easing = FastOutSlowInEasing)) + slideInHorizontally(
                animationSpec = tween(180, easing = FastOutSlowInEasing),
                initialOffsetX = { if (enteringSub) slideOffsetPx else -slideOffsetPx }
            )
            val exit = fadeOut(tween(140, easing = FastOutSlowInEasing)) + slideOutHorizontally(
                animationSpec = tween(140, easing = FastOutSlowInEasing),
                targetOffsetX = { if (enteringSub) -slideOffsetPx / 2 else slideOffsetPx / 2 }
            )
            enter togetherWith exit
        },
        label = "settingsSubScreenTransition"
    ) { currentView ->
        when (currentView) {
            "support" -> SupportScreen(onBack = { showSupport = false }, modifier = Modifier.fillMaxSize())
            "modules" -> ModulesScreen(
                modules = modules,
                onInstall = onInstallModule,
                onToggleEnabled = onToggleModuleEnabled,
                onUninstall = onUninstallModule,
                onBack = { showModules = false },
                modifier = Modifier.fillMaxSize()
            )
            else -> Column(
                Modifier.fillMaxSize().padding(
                    start = if (compact) 40.dp else 38.dp,
                    top = 16.dp,
                    end = if (compact) 13.dp else 18.dp,
                    bottom = 20.dp
                )
            ) {
        SearchAndAddBar(search, onSearchChange, onAddContact, onSearchFocusChange, searchFocusRequester)
        Spacer(Modifier.height(35.dp))
        FavoritesSection(
            contacts = contacts,
            compact = compact,
            trailingText = "Все  ›",
            onTrailingClick = onShowAllContacts,
            onSelectContact = onSelectContact,
            onAddContact = onAddContact,
            canTransfer = canTransfer,
            onTransferEmployee = onTransferEmployee,
            autoPinOwnDepartment = autoPinOwnDepartment,
            ownDepartment = ownDepartment,
            ownNumber = accountNumber
        )
        Spacer(Modifier.height(if (compact) 28.dp else 32.dp))
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = settingsListState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp)
        ) {
        item {
            SettingsSectionTitle("Аккаунт", "Профиль и безопасность")
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showAccount = true }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (accountContact == null) {
                    AvatarWithStatus(
                        initials = accountNumber.takeLast(2).ifBlank { "QT" },
                        seed = accountNumber.ifBlank { "QTalk" },
                        size = 44,
                        statusColor = accountStatusColor
                    )
                } else {
                    ContactAvatarWithStatus(
                        name = accountContact.name,
                        telegram = accountContact.telegram,
                        avatarUrl = accountContact.avatarUrl,
                        size = 44,
                        statusColor = accountStatusColor
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(accountName, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    val extensionLabel = uiText("Внутренний")
                    Text(
                        buildString {
                            append(accountPosition)
                            if (accountNumber.isNotBlank()) append("  •  ").append(extensionLabel).append(" ").append(accountNumber)
                        },
                        color = TextSecondary,
                        fontSize = 10.sp
                    )
                }
                Text("›", color = TextSecondary, fontSize = 24.sp)
            }

            Spacer(Modifier.height(30.dp))
            SettingsSectionTitle("Звонки", "Звук и устройства")
            Spacer(Modifier.height(12.dp))
            SettingsActionRow(
                icon = Res.drawable.icon_settings_microphone,
                title = "Микрофон",
                subtitle = "Выбор устройства и настройка",
                value = inputName,
                onClick = { showInputDevices = true }
            )
            SettingsSliderRow(
                label = "Громкость микрофона",
                value = microphoneSensitivity,
                onValueChange = { microphoneSensitivity = it },
                onValueChangeFinished = { onMicrophoneSensitivityChange(microphoneSensitivity) }
            )

            Spacer(Modifier.height(20.dp))
            SettingsActionRow(
                icon = Res.drawable.icon_settings_headphones,
                title = "Наушники",
                subtitle = "Выбор устройства и настройка",
                value = outputName,
                onClick = { showOutputDevices = true }
            )
            SettingsSliderRow(
                label = "Громкость динамика",
                value = speakerVolume,
                onValueChange = { speakerVolume = it },
                onValueChangeFinished = { onSpeakerVolumeChange(speakerVolume) }
            )
            Spacer(Modifier.height(20.dp))
            SettingsActionRow(
                icon = Res.drawable.icon_settings_ringtone,
                title = "Рингтон",
                subtitle = "Мелодия входящего звонка",
                value = ringtoneName,
                onClick = { showRingtones = true }
            )
            SettingsSliderRow(
                label = "Громкость рингтона",
                value = ringtoneVolume,
                onValueChange = { ringtoneVolume = it },
                onValueChangeFinished = { onRingtoneVolumeChange(ringtoneVolume) }
            )
            Spacer(Modifier.height(22.dp))
            SettingsSectionTitle("Обработка звука", "Качество связи в звонках")
            Spacer(Modifier.height(8.dp))
            SettingsSwitchRow(
                title = "Эхоподавление",
                subtitle = "Убирает эхо собеседника из вашего микрофона",
                checked = audioSettings.processing.echoCancellation,
                onCheckedChange = { onAudioProcessingChange(audioSettings.processing.copy(echoCancellation = it)) }
            )
            SettingsSwitchRow(
                title = "Шумоподавление",
                subtitle = "Приглушает фоновый шум вокруг вас",
                checked = audioSettings.processing.noiseSuppression,
                onCheckedChange = { onAudioProcessingChange(audioSettings.processing.copy(noiseSuppression = it)) }
            )
            SettingsSwitchRow(
                title = "Автогромкость",
                subtitle = "Автоматически подстраивает уровень микрофона",
                checked = audioSettings.processing.agc,
                onCheckedChange = { onAudioProcessingChange(audioSettings.processing.copy(agc = it)) }
            )
            MicrophoneTestRow(
                testing = audioSettings.microphoneTesting,
                level = audioSettings.microphoneLevel,
                onStart = onStartMicrophoneTest,
                onStop = onStopMicrophoneTest
            )
            Spacer(Modifier.height(30.dp))
            SettingsSectionTitle("Система", "Параметры приложения")
            Spacer(Modifier.height(10.dp))
            SettingsActionRow(
                icon = Res.drawable.icon_settings_theme,
                title = "Тема оформления",
                subtitle = "Цвет интерфейса",
                value = if (themeMode == ThemeMode.LIGHT) "Светлая" else "Тёмная",
                onClick = { onThemeModeChange(if (themeMode == ThemeMode.LIGHT) ThemeMode.DARK else ThemeMode.LIGHT) }
            )
            SettingsActionRow(
                icon = Res.drawable.icon_settings_scale,
                title = "Масштаб интерфейса",
                subtitle = "Размер текста и элементов приложения",
                value = interfaceScale.label,
                onClick = { showScale = true }
            )
            SettingsActionRow(
                icon = Res.drawable.icon_settings_language,
                title = "Язык интерфейса",
                subtitle = "Русский или английский",
                value = languageSettings.language.displayName,
                onClick = { showLanguage = true }
            )
            SettingsActionRow(
                icon = Res.drawable.icon_settings_database,
                title = "База данных",
                subtitle = contactDatabaseState.message,
                onClick = { showDatabase = true }
            )
            SettingsActionRow(
                icon = Res.drawable.icon_pin,
                title = "Закреплять сотрудников своего отдела",
                subtitle = when {
                    ownDepartment.isBlank() -> "Отдел не найден в справочнике"
                    autoPinOwnDepartment -> "«$ownDepartment» в избранном"
                    else -> "Сотрудники «$ownDepartment» не закрепляются"
                },
                value = if (autoPinOwnDepartment) "Вкл" else "Выкл",
                onClick = { onAutoPinOwnDepartmentChange(!autoPinOwnDepartment) }
            )
            SettingsActionRow(
                icon = Res.drawable.icon_settings_modules,
                title = "Модули",
                subtitle = "Дополнительные возможности и кодеки",
                value = "${modules.count(QTalkModuleInfo::isActive)}/${modules.size}",
                onClick = { showModules = true }
            )
            SettingsActionRow(
                icon = Res.drawable.icon_settings_about,
                title = "О приложении",
                subtitle = "Версия, лицензия, правовая информация",
                onClick = { showAbout = true }
            )
            SettingsActionRow(
                icon = Res.drawable.icon_settings_support,
                title = "Техническая поддержка",
                subtitle = "Сообщить о проблеме и предложить улучшения",
                onClick = { showSupport = true }
            )
            SettingsActionRow(
                icon = Res.drawable.icon_settings_logout,
                title = "Выйти из аккаунта",
                titleColor = Danger,
                onClick = onLogout
            )
        }
    }
    }
        }
    }

    if (showLanguage) {
        AlertDialog(
            onDismissRequest = { showLanguage = false },
            containerColor = ControlBackground,
            title = { Text(uiText("Выберите язык"), color = TextPrimary) },
            text = {
                Column {
                    AppLanguage.entries.forEach { language ->
                        TextButton(onClick = {
                            languageSettings.onChange(language)
                            showLanguage = false
                        }) {
                            Text(language.displayName + if (language == languageSettings.language) "  ✓" else "", color = TextPrimary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLanguage = false }) { Text(uiText("Закрыть"), color = Primary) } }
        )
    }
    if (showScale) {
        AlertDialog(
            onDismissRequest = { showScale = false },
            containerColor = ControlBackground,
            title = { Text(uiText("Масштаб интерфейса"), color = TextPrimary) },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        uiText("Автоматический масштаб подстраивается под размер окна."),
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    listOf(0f, 0.65f, 0.75f, 0.8f, 0.9f, 1f, 1.1f, 1.25f).forEach { scale ->
                        val selected = interfaceScale.value == scale
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Primary.copy(alpha = 0.14f) else AppBackground)
                                .border(
                                    width = 1.dp,
                                    color = if (selected) Primary.copy(alpha = 0.4f) else DividerColor,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { interfaceScale.onChange(scale) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                uiText(InterfaceScale(scale).label),
                                color = if (selected) Primary else TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Text("✓", color = Primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                QTalkButton(
                    text = uiText("Готово"),
                    onClick = { showScale = false },
                    variant = QTalkButtonVariant.PRIMARY
                )
            }
        )
    }
    if (showAccount) {
        SipAccountDetailsDialog(account, onLogout, onDismiss = { showAccount = false })
    }
    if (showInputDevices) {
        AudioDeviceDialog(
            title = "Выберите микрофон",
            devices = audioSettings.inputDevices,
            selectedDeviceId = audioSettings.selectedInputDeviceId,
            onSelect = {
                onSelectInputAudioDevice(it)
                showInputDevices = false
            },
            onDismiss = { showInputDevices = false }
        )
    }
    if (showOutputDevices) {
        AudioDeviceDialog(
            title = "Выберите динамики",
            devices = audioSettings.outputDevices,
            selectedDeviceId = audioSettings.selectedOutputDeviceId,
            onSelect = {
                onSelectOutputAudioDevice(it)
                showOutputDevices = false
            },
            onDismiss = { showOutputDevices = false }
        )
    }
    if (showRingtones) {
        RingtoneDialog(
            ringtones = audioSettings.ringtones,
            selectedRingtoneId = audioSettings.selectedRingtoneId,
            onPreview = onPreviewRingtone,
            playingRingtoneId = audioSettings.previewRingtoneId,
            onStop = onStopRingtonePreview,
            onSave = {
                onSelectRingtone(it)
                showRingtones = false
            },
            onDismiss = { showRingtones = false }
        )
    }
    if (showDatabase) {
        val statusColor = when (contactDatabaseState.lastSyncSuccessful) {
            true -> Online
            false -> Danger
            null -> TextSecondary
        }
        QTalkDialog(
            onDismissRequest = { showDatabase = false },
            title = uiText("База данных"),
            maxWidth = 460.dp
        ) {
            Text(
                uiText("Подключите Google Таблицу с контактами. Таблица должна быть доступна всем, у кого есть ссылка."),
                color = TextSecondary,
                fontSize = 12.sp
            )
            QTalkTextField(
                value = databaseUrl,
                onValueChange = { databaseUrl = it },
                label = uiText("Ссылка на Google Таблицу"),
                placeholder = "https://docs.google.com/spreadsheets/d/…",
                enabled = !contactDatabaseState.syncing,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppBackground)
                    .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        uiText(contactDatabaseState.message),
                        color = statusColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        uiText("Контакты обновляются при запуске и каждые 15 минут. E-mail из таблицы не импортируется."),
                        color = TextSecondary,
                        fontSize = 10.sp
                    )
                }
            }
            if (contactDatabaseState.sourceUrl.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QTalkButton(
                        text = uiText("Обновить сейчас"),
                        onClick = onSyncContactDatabase,
                        variant = QTalkButtonVariant.SECONDARY,
                        enabled = !contactDatabaseState.syncing,
                        modifier = Modifier.weight(1f)
                    )
                    QTalkButton(
                        text = uiText("Отключить"),
                        onClick = {
                            onDisconnectContactDatabase()
                            databaseUrl = ""
                        },
                        variant = QTalkButtonVariant.DANGER,
                        enabled = !contactDatabaseState.syncing,
                        modifier = Modifier.weight(1f)
                    )
                }
                HorizontalDivider(color = DividerColor, thickness = 1.dp)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QTalkButton(
                    text = uiText("Закрыть"),
                    onClick = { showDatabase = false },
                    variant = QTalkButtonVariant.SECONDARY,
                    modifier = Modifier.weight(1f)
                )
                QTalkButton(
                    text = uiText("Сохранить"),
                    onClick = { onSaveContactDatabaseUrl(databaseUrl) },
                    variant = QTalkButtonVariant.PRIMARY,
                    enabled = !contactDatabaseState.syncing,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            containerColor = ControlBackground,
            icon = {
                Image(
                    painterResource(if (IsLightTheme) Res.drawable.logo_light_transparent else Res.drawable.logo_white_transparent),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = { Text("QTalk", color = TextPrimary) },
            text = {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppBackground)
                            .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            uiText("Версия $appVersion\nКорпоративный SIP-клиент для звонков и работы с контактами."),
                            color = TextSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                    updateMessage?.let { message ->
                        Text(uiText(message), color = TextSecondary, fontSize = 11.sp, textAlign = TextAlign.Center)
                    }
                    updateProgress?.let { progress ->
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = Primary,
                            trackColor = DividerColor
                        )
                        Text(uiText("${(progress * 100).toInt()}%"), color = TextSecondary, fontSize = 10.sp)
                    }
                }
            },
            confirmButton = {
                QTalkButton(
                    text = uiText("Готово"),
                    onClick = { showAbout = false },
                    variant = QTalkButtonVariant.PRIMARY
                )
            },
            dismissButton = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QTalkButton(
                        text = "GitHub",
                        onClick = { openExternalUrl(QTALK_REPOSITORY_URL) },
                        variant = QTalkButtonVariant.SECONDARY,
                        leadingIcon = Res.drawable.icon_github
                    )
                    QTalkButton(
                        text = uiText("Обновить"),
                        onClick = {
                            updateScope.launch {
                                updating = true
                                try {
                                    onCheckForUpdates { message, progress ->
                                        updateMessage = message
                                        updateProgress = progress
                                    }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (error: Exception) {
                                    updateMessage = "Ошибка обновления: ${error.message ?: "проверьте подключение"}"
                                    updateProgress = null
                                } finally {
                                    updating = false
                                }
                            }
                        },
                        variant = QTalkButtonVariant.SECONDARY,
                        enabled = !updating
                    )
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionTitle(title: String, subtitle: String) {
    Text(uiText(title), color = TextPrimary, fontSize = 17.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
    Text(uiText(subtitle), color = TextSecondary, fontSize = 11.sp, lineHeight = 11.sp)
}

@Composable
private fun SettingsActionRow(
    icon: DrawableResource,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    titleColor: Color = TextPrimary,
    onClick: () -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxValueWidth = minOf(260.dp, maxWidth * 0.4f)
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp)).clickable(interactionSource = interactions, indication = null, onClick = onClick)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(44.dp).background(ControlBackground, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    colorFilter = ColorFilter.tint(if (titleColor == Danger) Danger else TextPrimary)
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(uiText(title), color = titleColor.onHover(hovered), fontSize = 12.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium)
                subtitle?.let { Text(uiText(it), color = TextSecondary.onHover(hovered), fontSize = 10.sp, lineHeight = 10.sp) }
            }
            value?.let {
                Text(
                    uiText(it),
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = maxValueWidth)
                )
                Spacer(Modifier.width(12.dp))
            }
            if (subtitle != null) Text("›", color = TextSecondary, fontSize = 22.sp)
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = interactions, indication = null) { onCheckedChange(!checked) }
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                uiText(title),
                color = TextPrimary.onHover(hovered),
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium
            )
            subtitle?.let { Text(uiText(it), color = TextSecondary.onHover(hovered), fontSize = 10.sp, lineHeight = 12.sp) }
        }
        Spacer(Modifier.width(16.dp))
        Box(
            Modifier.width(40.dp).height(22.dp).clip(RoundedCornerShape(11.dp))
                .background(if (checked) Primary else ControlBackground).padding(2.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(Modifier.size(18.dp).background(if (checked) Color.White else TextSecondary, CircleShape))
        }
    }
}

@Composable
private fun MicrophoneTestRow(
    testing: Boolean,
    level: Float,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    uiText("Проверка микрофона"),
                    color = TextPrimary,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    uiText(if (testing) "Говорите — полоса покажет уровень" else "Проверьте, что вас слышно"),
                    color = TextSecondary,
                    fontSize = 10.sp,
                    lineHeight = 12.sp
                )
            }
            TextButton(onClick = if (testing) onStop else onStart) {
                Text(uiText(if (testing) "Остановить" else "Проверить"), color = Primary, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(ControlBackground)) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(if (testing) level.coerceIn(0f, 1f) else 0f)
                    .background(if (level > 0.85f) Danger else Primary)
            )
        }
    }
}

@Composable
private fun SettingsSliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    val activeTrackColor = Primary
    val inactiveTrackColor = ControlBackground
    Column(
        Modifier.padding(start = 60.dp)
            .widthIn(max = 410.dp)
            .fillMaxWidth()
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(22.dp), contentAlignment = Alignment.CenterStart) {
                Image(
                    painterResource(
                        if (value < 0.5f) Res.drawable.icon_settings_volume_low
                        else Res.drawable.icon_settings_volume_high
                    ),
                    contentDescription = null,
                    modifier = Modifier.width(if (value < 0.5f) 18.dp else 22.dp).height(17.dp),
                    colorFilter = ColorFilter.tint(TextPrimary)
                )
            }
            Spacer(Modifier.width(9.dp))
            Box(Modifier.weight(1f).height(24.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                    val centerY = size.height / 2f
                    val progress = value.coerceIn(0f, 1f)
                    drawLine(
                        color = inactiveTrackColor,
                        start = Offset(0f, centerY),
                        end = Offset(size.width, centerY),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = activeTrackColor,
                        start = Offset(0f, centerY),
                        end = Offset(size.width * progress, centerY),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = activeTrackColor,
                        radius = 4.dp.toPx(),
                        center = Offset(size.width * progress, centerY)
                    )
                }
                Slider(
                    value = value,
                    onValueChange = onValueChange,
                    onValueChangeFinished = onValueChangeFinished,
                    modifier = Modifier.fillMaxSize().alpha(0f),
                    thumb = { Box(Modifier.size(8.dp)) },
                    track = { Box(Modifier.fillMaxWidth().height(2.dp)) }
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                uiText("${(value * 100).toInt()}%"),
                color = TextSecondary,
                fontSize = 10.sp,
                modifier = Modifier.width(28.dp)
            )
        }
        Text(uiText(label), color = TextSecondary, fontSize = 9.sp, modifier = Modifier.padding(start = 31.dp))
    }
}

@Composable
private fun SipAccountDetailsDialog(account: SipAccount?, onLogout: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiText("Настройка аккаунта"), color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsDetail("SIP-логин", account?.username.orEmpty())
                SettingsDetail("SIP-сервер", account?.domain.orEmpty())
                SettingsDetail("Порт", account?.port?.toString().orEmpty())
                SettingsDetail("Транспорт", account?.transport?.name.orEmpty())
                SettingsDetail("Realm", account?.realm ?: "—")
            }
        },
        confirmButton = { TextButton(onClick = onLogout) { Text(uiText("Сменить аккаунт"), color = Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiText("Закрыть"), color = TextPrimary) } }
    )
}

@Composable
private fun ProfileStatusDialog(
    contact: Contact?,
    account: SipAccount?,
    ownStatus: EmployeeStatus,
    online: Boolean,
    onSelectStatus: (EmployeeStatus) -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiText("Профиль и статус"), color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatarWithStatus(
                        contact?.name ?: account?.username.orEmpty().ifBlank { "QTalk" },
                        contact?.telegram.orEmpty(),
                        46,
                        if (online) ownStatus.color else Danger,
                        contact?.avatarUrl.orEmpty()
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            contact?.name ?: account?.username.orEmpty().ifBlank { "QTalk" },
                            color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium
                        )
                        Text(
                            contact?.position.orEmpty().ifBlank { uiText("Должность не указана") },
                            color = TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            contact?.company.orEmpty().ifBlank { uiText("Компания не указана") },
                            color = TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            contact?.telegram.orEmpty().ifBlank { uiText("Telegram не указан") },
                            color = TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    uiText(if (online) ownStatus.label else "Нет сети"),
                    color = if (online) ownStatus.color else Danger,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
                Column {
                    EmployeeStatus.entries.filter(EmployeeStatus::manualChoice).forEach { status ->
                        val selectedStatus = status == ownStatus
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectStatus(status) }
                                .background(if (selectedStatus) Primary.copy(alpha = .12f) else Color.Transparent)
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(9.dp).background(status.color, CircleShape))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                uiText(status.label),
                                color = if (selectedStatus) TextPrimary else TextSecondary,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.weight(1f))
                            if (selectedStatus) Text("✓", color = Primary, fontSize = 13.sp)
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                var techInfoExpanded by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable { techInfoExpanded = !techInfoExpanded }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        uiText("Техническая информация"),
                        color = TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (techInfoExpanded) "▾" else "▸",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                androidx.compose.animation.AnimatedVisibility(visible = techInfoExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SettingsDetail("SIP-логин", account?.username.orEmpty())
                        SettingsDetail("SIP-сервер", account?.domain.orEmpty())
                        SettingsDetail("Порт", account?.port?.toString().orEmpty())
                        SettingsDetail("Транспорт", account?.transport?.name.orEmpty())
                        SettingsDetail("Realm", account?.realm ?: "—")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onLogout) { Text(uiText("Сменить аккаунт"), color = Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiText("Закрыть"), color = TextPrimary) } }
    )
}

@Composable
private fun SettingsDetail(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(uiText(label), color = TextSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f))
        Text(value.ifBlank { "—" }, color = TextPrimary, fontSize = 11.sp)
    }
}

@Composable
private fun AudioDeviceDialog(
    title: String,
    devices: List<AudioDeviceInfo>,
    selectedDeviceId: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ControlBackground,
        title = { Text(uiText(title), color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (devices.isEmpty()) {
                    Text(uiText("Доступные устройства не найдены"), color = TextSecondary, fontSize = 12.sp)
                } else {
                    devices.forEach { device ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(if (device.id == selectedDeviceId) Primary.copy(alpha = 0.18f) else Color.Transparent)
                                .clickable { onSelect(device.id) }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(uiText(device.name), color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            if (device.id == selectedDeviceId) Text("✓", color = Primary, fontSize = 14.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(uiText("Отмена"), color = TextPrimary) }
        }
    )
}

@Composable
internal fun RingtoneDialog(
    ringtones: List<RingtoneInfo>,
    selectedRingtoneId: String,
    onPreview: (String) -> Unit,
    playingRingtoneId: String?,
    onStop: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    DisposableEffect(Unit) { onDispose { onStop() } }
    var pendingRingtoneId by remember(selectedRingtoneId) { mutableStateOf(selectedRingtoneId) }
    var imported by remember { mutableStateOf(customRingtones()) }
    val importScope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ControlBackground,
        title = { Text(uiText("Выберите рингтон"), color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (ringtones + imported).distinctBy { it.id }.forEach { ringtone ->
                        val selected = ringtone.id == pendingRingtoneId
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Primary.copy(alpha = 0.14f) else AppBackground)
                                .border(
                                    width = 1.dp,
                                    color = if (selected) Primary.copy(alpha = 0.4f) else DividerColor,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    onStop()
                                    pendingRingtoneId = ringtone.id
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                uiText(ringtone.name),
                                color = if (selected) Primary else TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) Text("✓", color = Primary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QTalkButton(
                        text = uiText(if (playingRingtoneId != null) "Остановить" else "Прослушать"),
                        onClick = {
                            if (playingRingtoneId != null) onStop() else onPreview(pendingRingtoneId)
                        },
                        variant = QTalkButtonVariant.SECONDARY
                    )
                    QTalkButton(
                        text = uiText("Загрузить рингтон"),
                        onClick = {
                            onStop()
                            importScope.launch {
                                try {
                                    importLocalMedia(false)?.let { pendingRingtoneId = it; imported = customRingtones() }
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) {
                                    AppLog.warn("Ringtone import failed: ${e.message ?: e::class.simpleName}")
                                }
                            }
                        },
                        variant = QTalkButtonVariant.SECONDARY
                    )
                }
            }
        },
        confirmButton = {
            QTalkButton(
                text = uiText("Сохранить"),
                onClick = { onStop(); onSave(pendingRingtoneId) },
                variant = QTalkButtonVariant.PRIMARY
            )
        },
        dismissButton = {
            QTalkButton(
                text = uiText("Отмена"),
                onClick = onDismiss,
                variant = QTalkButtonVariant.SECONDARY
            )
        }
    )
}

@Composable
private fun DarkField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    password: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.width(430.dp),
        label = { Text(uiText(label)) },
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = darkTextFieldColors()
    )
}

@Composable
private fun ContactsSection(
    modifier: Modifier,
    compact: Boolean,
    contacts: List<Contact>,
    autoPinOwnDepartment: Boolean,
    ownDepartment: String,
    ownNumber: String = "",
    contactListState: LazyListState,
    onAddContact: () -> Unit,
    onSelectContact: (Contact) -> Unit,
    onCallContact: (Contact) -> Unit,
    onEditContact: (Contact) -> Unit,
    canTransfer: Boolean,
    onTransferEmployee: (Contact) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    search: String,
    onSearchChange: (String) -> Unit,
    selectedFilter: ContactFilter,
    onFilterChange: (ContactFilter) -> Unit,
    searchFocusRequester: FocusRequester
) {
    val filter = selectedFilter
    val visibleContacts = contacts.filter {
        val matchesSearch = search.isBlank() || it.matchesSearch(search)
        val matchesType = when (filter) {
            ContactFilter.ALL -> true
            ContactFilter.CLIENTS -> !it.isEmployee
            ContactFilter.EMPLOYEES -> it.isEmployee
        }
        matchesSearch && matchesType
    }.sortedBy { it.name.lowercase() }
    val groups = visibleContacts.groupBy { it.name.trim().firstOrNull()?.uppercase() ?: "#" }

    Column(
        modifier.fillMaxHeight().padding(
            start = if (compact) 40.dp else 38.dp,
            top = 16.dp,
            end = if (compact) 13.dp else 18.dp,
            bottom = 20.dp
        )
    ) {
        SearchAndAddBar(search, onSearchChange, onAddContact, onSearchFocusChange, searchFocusRequester)

        Spacer(Modifier.height(35.dp))
        FavoritesSection(
            contacts = contacts,
            autoPinOwnDepartment = autoPinOwnDepartment,
            ownDepartment = ownDepartment,
            ownNumber = ownNumber,
            compact = compact,
            trailingText = "${pinnedContacts(contacts, autoPinOwnDepartment, ownDepartment, ownNumber).size} контактов",
            onTrailingClick = {},
            onSelectContact = onSelectContact,
            onAddContact = onAddContact,
            canTransfer = canTransfer,
            onTransferEmployee = onTransferEmployee
        )

        Spacer(Modifier.height(32.dp))
        ContactFilterBar(
            selected = filter,
            allCount = contacts.size,
            clientsCount = contacts.count { !it.isEmployee },
            employeesCount = contacts.count { it.isEmployee },
            onSelect = onFilterChange
        )
        Spacer(Modifier.height(18.dp))

        if (visibleContacts.isEmpty()) {
            EmptyMessage(if (contacts.isEmpty()) "Контактов пока нет" else "Ничего не найдено")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                state = contactListState,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                groups.forEach { (letter, group) ->
                    item {
                        Text(
                            letter,
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)
                        )
                    }
                    items(group) { contact ->
                        ContactRow(contact, onSelectContact, onCallContact, onEditContact,
                            canTransfer, onTransferEmployee)
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactFilterBar(
    selected: ContactFilter,
    allCount: Int,
    clientsCount: Int,
    employeesCount: Int,
    onSelect: (ContactFilter) -> Unit
) {
    val options = ContactFilter.entries.map { filter ->
        val count = when (filter) {
            ContactFilter.ALL -> allCount
            ContactFilter.CLIENTS -> clientsCount
            ContactFilter.EMPLOYEES -> employeesCount
        }
        "${uiText(filter.title)}  $count"
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        val filterLineColor = TextSecondary
        val filterBackground = ControlBackground
        SegmentedBar(
            options = options,
            selectedIndex = ContactFilter.entries.indexOf(selected),
            onSelect = { onSelect(ContactFilter.entries[it]) }
        )
        Box(
            Modifier.size(40.dp).background(ControlBackground, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.size(18.dp)) {
                val lineColor = filterLineColor
                val stroke = 1.5.dp.toPx()
                drawLine(lineColor, Offset(1.dp.toPx(), 4.dp.toPx()), Offset(17.dp.toPx(), 4.dp.toPx()), stroke, StrokeCap.Round)
                drawLine(lineColor, Offset(1.dp.toPx(), 9.dp.toPx()), Offset(17.dp.toPx(), 9.dp.toPx()), stroke, StrokeCap.Round)
                drawLine(lineColor, Offset(1.dp.toPx(), 14.dp.toPx()), Offset(17.dp.toPx(), 14.dp.toPx()), stroke, StrokeCap.Round)
                drawCircle(filterBackground, 2.5.dp.toPx(), Offset(6.dp.toPx(), 4.dp.toPx()))
                drawCircle(lineColor, 1.5.dp.toPx(), Offset(6.dp.toPx(), 4.dp.toPx()))
                drawCircle(filterBackground, 2.5.dp.toPx(), Offset(12.dp.toPx(), 9.dp.toPx()))
                drawCircle(lineColor, 1.5.dp.toPx(), Offset(12.dp.toPx(), 9.dp.toPx()))
                drawCircle(filterBackground, 2.5.dp.toPx(), Offset(8.dp.toPx(), 14.dp.toPx()))
                drawCircle(lineColor, 1.5.dp.toPx(), Offset(8.dp.toPx(), 14.dp.toPx()))
            }
        }
    }
}

@Composable
internal fun SegmentedBar(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    fillWidth: Boolean = false,
    indicatorIndex: Int? = null
) {
    if (options.isEmpty()) return
    val animatedIndex by animateFloatAsState(selectedIndex.coerceIn(options.indices).toFloat(), tween(260), label = "filterSelection")
    val primary = Primary
    SubcomposeLayout(
        Modifier.then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .background(ControlBackground, RoundedCornerShape(22.dp)).padding(3.dp)
    ) { constraints ->
        val gap = 2.dp.roundToPx()
        val cellWidth = if (fillWidth && constraints.hasBoundedWidth)
            ((constraints.maxWidth - gap * (options.size - 1)) / options.size).coerceAtLeast(0) else null
        val cells = options.mapIndexed { index, title ->
            subcompose(index) {
                val interactions = remember { MutableInteractionSource() }
                Box(Modifier.clip(RoundedCornerShape(18.dp))
                    .clickable(interactionSource = interactions, indication = null) { onSelect(index) }
                    .padding(horizontal = if (fillWidth) 5.dp else 22.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (indicatorIndex == index) {
                            Box(Modifier.size(5.dp).background(Danger, CircleShape))
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(uiText(title), color = if (selectedIndex == index) OnPrimary else TextSecondary,
                            fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                }
            }.single().measure(if (cellWidth != null) Constraints.fixedWidth(cellWidth)
                else Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight))
        }
        val lefts = cells.runningFold(0) { left, cell -> left + cell.width + gap }.dropLast(1)
        val width = constraints.constrainWidth(cells.sumOf { it.width } + gap * (cells.size - 1))
        val height = constraints.constrainHeight(cells.maxOf { it.height })
        val lower = animatedIndex.toInt().coerceIn(cells.indices)
        val upper = (lower + 1).coerceAtMost(cells.lastIndex)
        val fraction = (animatedIndex - lower).coerceIn(0f, 1f)
        val left = lefts[lower] + (lefts[upper] - lefts[lower]) * fraction
        val pillWidth = cells[lower].width + (cells[upper].width - cells[lower].width) * fraction
        val pill = subcompose("pill") {
            Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(primary, topLeft = Offset(left, 0f), size = Size(pillWidth, size.height),
                    cornerRadius = CornerRadius(18.dp.toPx()))
            }
        }.single().measure(Constraints.fixed(width, height))
        layout(width, height) {
            pill.placeRelative(0, 0)
            cells.forEachIndexed { index, cell -> cell.placeRelative(lefts[index], 0) }
        }
    }
}

@Composable
private fun ContactRow(
    contact: Contact,
    onSelect: (Contact) -> Unit,
    onCall: (Contact) -> Unit,
    onEdit: (Contact) -> Unit,
    canTransfer: Boolean,
    onTransferEmployee: (Contact) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp)) {
        Row(
            Modifier.requiredWidth(maxWidth + 16.dp).fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .onSecondaryClick(canTransfer && transferCodeFor(contact) != null) { onTransferEmployee(contact) }
                .clickable { onSelect(contact) }.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ContactAvatarWithStatus(contact.name, contact.telegram, 46, contact.status.color, contact.avatarUrl)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    contact.name,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "${uiText(if (contact.isEmployee) "Сотрудник" else "Клиент")}  •  " +
                        contact.position.ifBlank { contact.company.ifBlank { formatPhoneNumber(contact.number) } },
                    color = TextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 12.sp
                )
            }
            Spacer(Modifier.width(14.dp))
            CircleIconAction(Res.drawable.icon_calls, 34, ControlBackground) { onCall(contact) }
            Spacer(Modifier.width(10.dp))
            Text(
                "⋮",
                color = TextSecondary,
                fontSize = 20.sp,
                modifier = Modifier.clickable { onEdit(contact) }.padding(8.dp)
            )
        }
    }
}

@Composable
internal fun darkTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary,
    disabledTextColor = TextSecondary,
    focusedBorderColor = Primary,
    unfocusedBorderColor = DividerColor,
    disabledBorderColor = DividerColor,
    focusedContainerColor = ControlBackground,
    unfocusedContainerColor = ControlBackground,
    disabledContainerColor = ControlBackground,
    focusedPlaceholderColor = TextSecondary,
    unfocusedPlaceholderColor = TextSecondary,
    focusedLabelColor = Primary,
    unfocusedLabelColor = TextSecondary
)

internal fun sectionIcon(section: AppSection): DrawableResource = when (section) {
    AppSection.CALLS -> Res.drawable.icon_calls
    AppSection.ROOMS -> Res.drawable.icon_rooms
    AppSection.CONTACTS -> Res.drawable.icon_contacts
    AppSection.SETTINGS -> Res.drawable.icon_settings
    AppSection.NOTIFICATIONS -> Res.drawable.icon_notifications
}

internal fun registrationText(state: RegistrationState) = when (state) {
    RegistrationState.DISCONNECTED -> "Не подключено"
    RegistrationState.CONNECTING -> "Подключение"
    RegistrationState.REGISTERED -> "В сети"
    RegistrationState.FAILED -> "Ошибка подключения"
}

private fun callStateText(call: CallStatus, registration: RegistrationState) = when (call.state) {
    CallState.IDLE -> if (registration == RegistrationState.REGISTERED) "Готов к звонку" else "Подключите SIP в настройках"
    CallState.INCOMING -> "Входящий звонок"
    CallState.DIALING -> "Набор ${formatPhoneNumber(call.number)}..."
    CallState.RINGING -> "Ожидание ответа ${formatPhoneNumber(call.number)}..."
    CallState.ACTIVE -> "Разговор с ${formatPhoneNumber(call.number)}"
    CallState.ENDING -> "Завершение звонка..."
    CallState.ENDED -> "Звонок завершён"
    CallState.FAILED -> "Не удалось позвонить: ${call.message}"
}

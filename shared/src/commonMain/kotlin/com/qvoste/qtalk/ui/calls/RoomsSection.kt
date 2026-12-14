package com.qvoste.qtalk.ui.calls

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qvoste.qtalk.ui.calls.components.*
import com.qvoste.qtalk.ui.calls.i18n.uiText
import com.qvoste.qtalk.ui.calls.model.*
import com.qvoste.qtalk.ui.calls.theme.*
import com.qvoste.qtalk.voip.ScreenFrame
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import qtalk.shared.generated.resources.*

private enum class RoomFilter(val title: String) {
    ALL("Все"),
    MINE("Мои"),
    ACTIVE("Активные")
}

@Composable
internal fun RoomsSection(
    modifier: Modifier,
    compact: Boolean,
    rooms: List<VoiceRoom>,
    activeRoomId: String?,
    ownNumber: String,
    contacts: List<Contact>,
    microphoneMuted: Boolean,
    deafened: Boolean,
    screenSharing: Boolean,
    screenFrame: ScreenFrame? = null,
    screenFrameFlow: kotlinx.coroutines.flow.StateFlow<ScreenFrame?>? = null,
    activeNativeViewerHandleFlow: kotlinx.coroutines.flow.StateFlow<Long>? = null,
    autoPinOwnDepartment: Boolean = false,
    ownDepartment: String = "",
    onShowAllContacts: () -> Unit = {},
    onSelectContact: (Contact) -> Unit = {},
    onAddContact: () -> Unit = {},
    canTransfer: Boolean = false,
    onTransferEmployee: (Contact) -> Unit = {},
    search: String,
    onSearchChange: (String) -> Unit,
    onSearchFocusChange: (Boolean) -> Unit,
    searchFocusRequester: FocusRequester,
    listState: LazyListState = rememberLazyListState(),
    onCreateRoom: (name: String, description: String, maxParticipants: Int, isPrivate: Boolean) -> Unit,
    onUpdateRoom: (roomId: String, name: String, description: String, maxParticipants: Int, isPrivate: Boolean) -> Unit,
    onDeleteRoom: (roomId: String) -> Unit,
    onJoinRoom: (roomId: String) -> Unit,
    onLeaveRoom: () -> Unit,
    onToggleMicrophone: () -> Unit,
    onToggleDeafen: () -> Unit,
    onToggleScreenShare: () -> Unit,
    onSetParticipantVolume: (roomId: String, participantNumber: String, volume: Float) -> Unit,
    onToggleParticipantLocalMute: (roomId: String, participantNumber: String) -> Unit,
    onToggleParticipantServerMute: (roomId: String, participantNumber: String) -> Unit,
    onToggleModerator: (roomId: String, participantNumber: String) -> Unit,
    onKickParticipant: (roomId: String, participantNumber: String) -> Unit,
    onAddParticipant: (roomId: String, contact: Contact) -> Unit
) {
    var selectedFilter by remember { mutableStateOf(RoomFilter.ALL) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingRoom by remember { mutableStateOf<VoiceRoom?>(null) }
    var addingToRoom by remember { mutableStateOf<VoiceRoom?>(null) }
    var managingParticipant by remember { mutableStateOf<Pair<String, String>?>(null) }
    var fullscreenShare by remember { mutableStateOf(false) }
    var expandedRoomIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val normalizedOwn = ownNumber.normalizedContactNumber().ifBlank { "local" }
    val ownContact = contacts.firstOrNull {
        normalizedOwn != "local" && it.number.normalizedContactNumber() == normalizedOwn
    }
    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }
    val liveScreenFrame = screenFrameFlow?.collectAsState()?.value ?: screenFrame
    val activeNativeViewerHandle = activeNativeViewerHandleFlow?.collectAsState()?.value ?: 0L
    val decodedScreenBitmap = remember(liveScreenFrame) {
        liveScreenFrame?.let { decodeScreenFrame(it) }
    }
    LaunchedEffect(activeRoom?.screenSharingNumber) {
        if (activeRoom?.screenSharingNumber == null) fullscreenShare = false
    }

    val visibleRooms = rooms.filter { room ->
        val matchesSearch = search.isBlank() ||
            room.name.contains(search, ignoreCase = true) ||
            room.description.contains(search, ignoreCase = true) ||
            room.participants.any { it.name.contains(search, ignoreCase = true) || it.number.contains(search) }
        val matchesFilter = when (selectedFilter) {
            RoomFilter.ALL -> true
            RoomFilter.MINE -> room.id == activeRoomId || room.isOwner(normalizedOwn) || room.isModerator(normalizedOwn)
            RoomFilter.ACTIVE -> room.participants.isNotEmpty()
        }
        matchesSearch && matchesFilter
    }

    if (showCreateDialog) {
        RoomEditorDialog(
            initial = null,
            onDismiss = { showCreateDialog = false },
            onSave = { name, description, maxParticipants, isPrivate ->
                onCreateRoom(name, description, maxParticipants, isPrivate)
                showCreateDialog = false
            }
        )
    }

    editingRoom?.let { room ->
        RoomEditorDialog(
            initial = room,
            onDismiss = { editingRoom = null },
            onSave = { name, description, maxParticipants, isPrivate ->
                onUpdateRoom(room.id, name, description, maxParticipants, isPrivate)
                editingRoom = null
            },
            onAddParticipant = {
                editingRoom = null
                addingToRoom = room
            },
            onDelete = {
                onDeleteRoom(room.id)
                editingRoom = null
            }
        )
    }

    addingToRoom?.let { room ->
        val liveRoom = rooms.firstOrNull { it.id == room.id } ?: room
        AddRoomParticipantDialog(
            room = liveRoom,
            contacts = contacts,
            ownNumber = normalizedOwn,
            onDismiss = { addingToRoom = null },
            onAdd = { contact ->
                onAddParticipant(liveRoom.id, contact)
            }
        )
    }

    managingParticipant?.let { (roomId, participantNumber) ->
        val room = rooms.firstOrNull { it.id == roomId }
        val participant = room?.participants?.firstOrNull {
            it.number.normalizedContactNumber().ifBlank { it.number } == participantNumber
        }
        if (room != null && participant != null) {
            ParticipantControlsDialog(
                room = room,
                participant = participant,
                canManage = room.canManage(normalizedOwn),
                isOwner = room.isOwner(normalizedOwn) || room.ownerNumber.isBlank(),
                onDismiss = { managingParticipant = null },
                onVolumeChange = { onSetParticipantVolume(room.id, participant.number, it) },
                onToggleLocalMute = { onToggleParticipantLocalMute(room.id, participant.number) },
                onToggleServerMute = { onToggleParticipantServerMute(room.id, participant.number) },
                onToggleModerator = { onToggleModerator(room.id, participant.number) },
                onKick = {
                    onKickParticipant(room.id, participant.number)
                    managingParticipant = null
                }
            )
        } else {
            managingParticipant = null
        }
    }

    if (fullscreenShare && activeRoom != null && activeRoom.screenSharingNumber != null) {
        val sharer = activeRoom.participants.firstOrNull {
            it.number.normalizedContactNumber().ifBlank { it.number } == activeRoom.screenSharingNumber
        }
        ScreenShareFullscreenDialog(
            sharerName = sharer?.name ?: uiText("Вы"),
            bitmap = decodedScreenBitmap,
            nativeViewerHandle = if (activeRoom.screenSharingNumber == normalizedOwn) 0L else activeNativeViewerHandle,
            codecLabel = liveScreenFrame?.codecLabel.orEmpty().ifBlank { if (activeNativeViewerHandle != 0L) "Native 60 FPS" else "" },
            isOwnShare = activeRoom.screenSharingNumber == normalizedOwn,
            onStop = {
                fullscreenShare = false
                onToggleScreenShare()
            },
            onDismiss = { fullscreenShare = false }
        )
    }

    Column(
        modifier.fillMaxHeight().padding(
            start = if (compact) 40.dp else 38.dp,
            top = 16.dp,
            end = if (compact) 13.dp else 18.dp,
            bottom = 20.dp
        )
    ) {
        SearchAndAddBar(
            search = search,
            onSearchChange = onSearchChange,
            onAddContact = onAddContact,
            onSearchFocusChange = onSearchFocusChange,
            searchFocusRequester = searchFocusRequester
        )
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
            ownNumber = ownNumber
        )
        Spacer(Modifier.height(if (compact) 24.dp else 28.dp))

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SegmentedBar(
                options = RoomFilter.entries.map(RoomFilter::title),
                selectedIndex = RoomFilter.entries.indexOf(selectedFilter),
                onSelect = { selectedFilter = RoomFilter.entries[it] }
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(38.dp)
                    .clip(CircleShape)
                    .background(ControlBackground)
                    .border(1.dp, DividerColor.copy(alpha = 0.7f), CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showCreateDialog = true }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(Res.drawable.icon_plus),
                    contentDescription = uiText("Создать комнату"),
                    modifier = Modifier.size(14.dp),
                    colorFilter = ColorFilter.tint(TextPrimary)
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        if (visibleRooms.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyMessage(if (rooms.isEmpty()) "Комнат пока нет" else "Ничего не найдено")
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(22.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(visibleRooms, key = VoiceRoom::id) { room ->
                    val joined = room.id == activeRoomId
                    val expanded = joined || room.id in expandedRoomIds
                    val canManage = room.canManage(normalizedOwn)
                    RoomCard(
                        room = room,
                        joined = joined,
                        expanded = expanded,
                        ownNumber = normalizedOwn,
                        canManage = canManage,
                        microphoneMuted = microphoneMuted,
                        screenBitmap = if (joined && room.screenSharingNumber != null) decodedScreenBitmap else null,
                        screenCodecLabel = if (joined) liveScreenFrame?.codecLabel.orEmpty() else "",
                        onToggleExpand = {
                            if (!joined) {
                                expandedRoomIds = if (room.id in expandedRoomIds) {
                                    expandedRoomIds - room.id
                                } else {
                                    expandedRoomIds + room.id
                                }
                            }
                        },
                        onJoin = { onJoinRoom(room.id) },
                        onToggleMicrophone = onToggleMicrophone,
                        onOpenFullscreenShare = { fullscreenShare = true },
                        onEdit = { editingRoom = room },
                        onAddParticipant = { addingToRoom = room },
                        onSelectParticipant = { participant ->
                            val normalized = participant.number.normalizedContactNumber().ifBlank { participant.number }
                            if (normalized != normalizedOwn) {
                                managingParticipant = room.id to normalized
                            }
                        }
                    )
                }
            }
        }

        if (activeRoom != null) {
            Spacer(Modifier.height(12.dp))
            ActiveRoomVoiceBar(
                room = activeRoom,
                ownContact = ownContact,
                ownNumber = normalizedOwn,
                microphoneMuted = microphoneMuted,
                deafened = deafened,
                screenSharing = screenSharing,
                canManage = activeRoom.canManage(normalizedOwn),
                onToggleMicrophone = onToggleMicrophone,
                onToggleDeafen = onToggleDeafen,
                onToggleScreenShare = onToggleScreenShare,
                onSettings = { editingRoom = activeRoom },
                onLeave = onLeaveRoom
            )
        }
    }
}

@Composable
private fun RoomCard(
    room: VoiceRoom,
    joined: Boolean,
    expanded: Boolean,
    ownNumber: String,
    canManage: Boolean,
    microphoneMuted: Boolean,
    screenBitmap: androidx.compose.ui.graphics.ImageBitmap?,
    @Suppress("UNUSED_PARAMETER") screenCodecLabel: String,
    onToggleExpand: () -> Unit,
    onJoin: () -> Unit,
    onToggleMicrophone: () -> Unit,
    onOpenFullscreenShare: () -> Unit,
    onEdit: () -> Unit,
    onAddParticipant: () -> Unit,
    onSelectParticipant: (RoomParticipant) -> Unit
) {
    val headerAvatar = room.participants.firstOrNull { room.isOwner(it.number) } ?: room.participants.firstOrNull()
    val statusDotColor = when {
        joined -> Online
        room.isPrivate && room.participants.isNotEmpty() -> Busy
        room.participants.isNotEmpty() -> Online
        else -> TextSecondary.copy(alpha = 0.45f)
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column {
                Text(
                    room.name,
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text(
                        "${uiText("Участников")}  ${room.participants.size}",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    if (room.isPrivate) {
                        RoomLockIcon(TextSecondary)
                    }
                    Box(Modifier.size(7.dp).background(statusDotColor, CircleShape))
                }
            }
            if (headerAvatar != null) {
                ContactAvatar(
                    name = headerAvatar.name,
                    telegram = headerAvatar.telegram,
                    size = 38,
                    avatarUrl = headerAvatar.avatarUrl
                )
            }
        }

        val borderColor = if (joined) DividerColor.copy(alpha = 0.9f) else DividerColor.copy(alpha = 0.7f)
        if (!joined) {
            val chevronRotation by animateFloatAsState(
                targetValue = if (expanded) 90f else 0f,
                animationSpec = tween(durationMillis = 220),
                label = "roomChevronRotation"
            )
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(AppBackground)
                    .border(1.dp, borderColor, RoundedCornerShape(24.dp))
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(onClick = onToggleExpand)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (expanded) {
                        Text(
                            if (room.participants.isEmpty()) uiText("В комнате пока никого нет") else uiText("Участники"),
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                    } else if (room.participants.isEmpty()) {
                        Text(
                            uiText("В комнате пока никого нет"),
                            color = TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        OverlappingParticipantAvatars(
                            participants = room.participants,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (canManage) {
                        RoomCardCircleButton(
                            icon = Res.drawable.icon_settings,
                            description = uiText("Настроить комнату"),
                            onClick = onEdit
                        )
                    }
                    Box(
                        Modifier.height(36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Primary)
                            .clickable(onClick = onJoin)
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(uiText("Войти"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        Modifier.size(32.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onToggleExpand),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "›",
                            color = TextSecondary,
                            fontSize = 20.sp,
                            modifier = Modifier.rotate(chevronRotation)
                        )
                    }
                }

                AnimatedVisibility(
                    visible = expanded && room.participants.isNotEmpty(),
                    enter = expandVertically(tween(220)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(200)) + fadeOut(tween(150))
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HorizontalDivider(color = DividerColor.copy(alpha = 0.45f))
                        Spacer(Modifier.height(2.dp))
                        room.participants.forEach { participant ->
                            RoomParticipantRow(
                                room = room,
                                participant = participant,
                                ownNumber = ownNumber,
                                onSelectParticipant = onSelectParticipant
                            )
                        }
                    }
                }
            }
        } else {
            val showInlineShare = room.screenSharingNumber != null
            Box(
                Modifier.fillMaxWidth()
                    .padding(bottom = 28.dp)
            ) {
                Column(
                    Modifier.fillMaxWidth()
                        .background(AppBackground, RoundedCornerShape(26.dp))
                        .border(1.dp, borderColor, RoundedCornerShape(26.dp))
                        .padding(
                            start = 22.dp,
                            top = 20.dp,
                            end = 22.dp,
                            bottom = 32.dp
                        ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (room.participants.isEmpty()) {
                                Text(uiText("В комнате пока никого нет"), color = TextSecondary, fontSize = 12.sp)
                            } else {
                                room.participants.forEach { participant ->
                                    RoomParticipantRow(
                                        room = room,
                                        participant = participant,
                                        ownNumber = ownNumber,
                                        onSelectParticipant = onSelectParticipant
                                    )
                                }
                            }
                        }

                        if (showInlineShare) {
                            Box(
                                Modifier.weight(1f)
                                    .aspectRatio(16f / 9f)
                            ) {
                                Box(
                                    Modifier.fillMaxSize()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(Color(0xFF06080C))
                                        .clickable(onClick = onOpenFullscreenShare),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (screenBitmap != null) {
                                        Image(
                                            bitmap = screenBitmap,
                                            contentDescription = uiText("Демонстрация экрана"),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Text(
                                            uiText("Подключение к трансляции экрана…"),
                                            color = TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                                Box(
                                    Modifier.align(Alignment.BottomStart)
                                        .offset(x = (-14).dp, y = 14.dp)
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(if (IsLightTheme) Color(0xFF1E2430) else Color(0xFF121418))
                                        .border(1.dp, Color.White.copy(alpha = 0.09f), CircleShape)
                                        .clickable(onClick = onOpenFullscreenShare),
                                    contentAlignment = Alignment.Center
                                ) {
                                    FullscreenCornersIcon(Color.White)
                                }
                            }
                        }
                    }
                }

                // Floating circular buttons centered on the bottom border with crisp gaps (— (o) - (o) - (o) —)
                Row(
                    Modifier.align(Alignment.BottomEnd)
                        .offset(x = (-32).dp, y = 27.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RoomFloatingBorderButton(
                        icon = Res.drawable.icon_add_contact,
                        description = uiText("Добавить участника"),
                        onClick = onAddParticipant
                    )
                    RoomFloatingBorderButton(
                        icon = Res.drawable.icon_call_microphone,
                        description = uiText("Микрофон"),
                        danger = microphoneMuted,
                        crossedOut = microphoneMuted,
                        onClick = onToggleMicrophone
                    )
                    if (canManage) {
                        RoomFloatingBorderButton(
                            icon = Res.drawable.icon_settings,
                            description = uiText("Настроить комнату"),
                            onClick = onEdit
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoomParticipantRow(
    room: VoiceRoom,
    participant: RoomParticipant,
    ownNumber: String,
    onSelectParticipant: (RoomParticipant) -> Unit
) {
    val normalized = participant.number.normalizedContactNumber().ifBlank { participant.number }
    val isSelf = normalized == ownNumber
    val isSpeaking = participant.speaking && !participant.effectiveMuted
    val roleText = when {
        room.isOwner(normalized) || room.isModerator(normalized) -> uiText("Администратор")
        else -> uiText("Участник")
    }
    val roleColor = if (room.isOwner(normalized) || room.isModerator(normalized)) Primary else TextSecondary
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = !isSelf) { onSelectParticipant(participant) }
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp)
                .border(
                    width = 2.dp,
                    color = if (isSpeaking) Online else Color.Transparent,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            ContactAvatar(
                name = participant.name,
                telegram = participant.telegram,
                size = 40,
                avatarUrl = participant.avatarUrl
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    participant.name,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isSelf) {
                    Text(
                        "  ( ${uiText("Вы")} )",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                roleText,
                color = roleColor,
                fontSize = 12.sp,
                fontWeight = if (room.isOwner(normalized) || room.isModerator(normalized)) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (participant.localMuted) {
                RoomBadge(uiText("Заглушён"), TextSecondary, DividerColor.copy(alpha = 0.5f))
            } else if (!isSelf && (participant.localVolume * 100f).roundToInt() != 100) {
                Text(
                    "${(participant.localVolume * 100f).roundToInt()}%",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }
            Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                when {
                    participant.effectiveMuted -> CrossedSmallIcon(Res.drawable.icon_call_microphone, Danger)
                    isSpeaking -> SpeakingMicIcon(Online)
                    else -> Image(
                        painter = painterResource(Res.drawable.icon_call_microphone),
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        colorFilter = ColorFilter.tint(TextSecondary.copy(alpha = 0.8f))
                    )
                }
            }
            if (participant.deafened) {
                CrossedSmallIcon(Res.drawable.icon_settings_headphones, Danger)
            }
        }
    }
}

@Composable
private fun RoomFloatingBorderButton(
    icon: DrawableResource,
    description: String,
    danger: Boolean = false,
    crossedOut: Boolean = false,
    onClick: () -> Unit
) {
    val bg = if (danger) Danger.copy(alpha = 0.18f) else ControlBackground
    val borderCol = if (danger) Danger.copy(alpha = 0.45f) else DividerColor.copy(alpha = 0.85f)
    val tint = if (danger) Danger else TextPrimary
    // Outer AppBackground halo creates crisp gaps in the card border line around each button
    Box(
        Modifier.background(AppBackground, CircleShape)
            .padding(5.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(44.dp)
                .clip(CircleShape)
                .background(bg)
                .border(1.dp, borderCol, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(icon),
                contentDescription = description,
                modifier = Modifier.size(18.dp),
                colorFilter = ColorFilter.tint(tint)
            )
            if (crossedOut) {
                Canvas(Modifier.size(20.dp)) {
                    drawLine(
                        color = tint,
                        start = Offset(2.dp.toPx(), 2.dp.toPx()),
                        end = Offset(18.dp.toPx(), 18.dp.toPx()),
                        strokeWidth = 1.8.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeakingMicIcon(tint: Color) {
    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(Res.drawable.icon_call_microphone),
            contentDescription = uiText("Говорит"),
            modifier = Modifier.size(14.dp),
            colorFilter = ColorFilter.tint(tint)
        )
        Canvas(Modifier.size(22.dp)) {
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 1.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            // Left sound wave arc
            drawArc(
                color = tint,
                startAngle = 145f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(1.dp.toPx(), 4.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(7.dp.toPx(), 10.dp.toPx()),
                style = stroke
            )
            // Right sound wave arc
            drawArc(
                color = tint,
                startAngle = -35f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(size.width - 8.dp.toPx(), 4.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(7.dp.toPx(), 10.dp.toPx()),
                style = stroke
            )
        }
    }
}

@Composable
private fun OverlappingParticipantAvatars(
    participants: List<RoomParticipant>,
    modifier: Modifier = Modifier
) {
    val shown = participants.take(5)
    val overflow = (participants.size - shown.size).coerceAtLeast(0)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.height(40.dp).width((38 + (shown.size - 1).coerceAtLeast(0) * 24).dp)) {
            shown.forEachIndexed { index, participant ->
                Box(
                    Modifier.offset(x = (index * 24).dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(AppBackground)
                        .padding(2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ContactAvatar(
                        name = participant.name,
                        telegram = participant.telegram,
                        size = 36,
                        avatarUrl = participant.avatarUrl
                    )
                }
            }
        }
        if (overflow > 0) {
            Spacer(Modifier.width(8.dp))
            Text("+$overflow", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun RoomCardCircleButton(
    icon: DrawableResource,
    description: String,
    danger: Boolean = false,
    crossedOut: Boolean = false,
    onClick: () -> Unit
) {
    val bg = if (danger) Danger.copy(alpha = 0.16f) else AppBackground
    val tint = if (danger) Danger else TextPrimary
    Box(
        Modifier.size(34.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, if (danger) Danger.copy(alpha = 0.4f) else DividerColor.copy(alpha = 0.7f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(icon),
            contentDescription = description,
            modifier = Modifier.size(15.dp),
            colorFilter = ColorFilter.tint(tint)
        )
        if (crossedOut) {
            Canvas(Modifier.size(18.dp)) {
                drawLine(
                    color = tint,
                    start = Offset(2.dp.toPx(), 2.dp.toPx()),
                    end = Offset(16.dp.toPx(), 16.dp.toPx()),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun RoomLockIcon(tint: Color) {
    Canvas(Modifier.size(10.dp, 11.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = tint,
            topLeft = Offset(1.dp.toPx(), h * 0.45f),
            size = androidx.compose.ui.geometry.Size(w - 2.dp.toPx(), h * 0.52f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2.dp.toPx())
        )
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.25f, h * 0.08f),
            size = androidx.compose.ui.geometry.Size(w * 0.5f, h * 0.65f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2.dp.toPx())
        )
    }
}

@Composable
private fun FullscreenCornersIcon(tint: Color) {
    Canvas(Modifier.size(16.dp)) {
        val s = size.width
        val inset = 2.dp.toPx()
        val c = 5.5.dp.toPx()
        val stroke = 2.2.dp.toPx()
        // Top-right corner (┐)
        drawLine(tint, Offset(s - inset - c, inset), Offset(s - inset, inset), strokeWidth = stroke, cap = StrokeCap.Square)
        drawLine(tint, Offset(s - inset, inset), Offset(s - inset, inset + c), strokeWidth = stroke, cap = StrokeCap.Square)
        // Bottom-left corner (└)
        drawLine(tint, Offset(inset, s - inset - c), Offset(inset, s - inset), strokeWidth = stroke, cap = StrokeCap.Square)
        drawLine(tint, Offset(inset, s - inset), Offset(inset + c, s - inset), strokeWidth = stroke, cap = StrokeCap.Square)
    }
}

@Composable
private fun ScreenShareFullscreenDialog(
    sharerName: String,
    bitmap: androidx.compose.ui.graphics.ImageBitmap?,
    nativeViewerHandle: Long = 0L,
    codecLabel: String,
    isOwnShare: Boolean,
    onStop: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.fillMaxSize(0.92f)
                .clip(RoundedCornerShape(16.dp))
                .background(ControlBackground)
                .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(Res.drawable.icon_screen_share),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    colorFilter = ColorFilter.tint(Primary)
                )
                Text(
                    "${uiText("Демонстрация экрана")} · $sharerName",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                RoomBadge(uiText("В эфире"), Online, Online.copy(alpha = 0.14f))
            if (codecLabel.isNotBlank()) {
                RoomBadge(codecLabel, TextSecondary, DividerColor.copy(alpha = 0.5f))
            }
                if (isOwnShare) {
                    TextButton(onClick = onStop) {
                        Text(uiText("Остановить"), color = Danger)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(uiText("Закрыть"), color = TextPrimary)
                }
            }
            Box(
                Modifier.weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppBackground),
                contentAlignment = Alignment.Center
            ) {
                val usingNativeSurface = if (nativeViewerHandle != 0L) {
                    NativeScreenSurface(
                        viewerHandle = nativeViewerHandle,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    false
                }
                if (!usingNativeSurface) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = uiText("Демонстрация экрана"),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(uiText("Подключение к трансляции экрана…"), color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveRoomVoiceBar(
    room: VoiceRoom,
    ownContact: Contact?,
    ownNumber: String,
    microphoneMuted: Boolean,
    deafened: Boolean,
    screenSharing: Boolean,
    canManage: Boolean,
    onToggleMicrophone: () -> Unit,
    onToggleDeafen: () -> Unit,
    onToggleScreenShare: () -> Unit,
    onSettings: () -> Unit,
    onLeave: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(AppBackground)
            .border(1.dp, DividerColor.copy(alpha = 0.8f), RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ContactAvatarWithStatus(
            name = ownContact?.name ?: ownNumber.ifBlank { "QT" },
            telegram = ownContact?.telegram.orEmpty(),
            size = 38,
            statusColor = Online,
            avatarUrl = ownContact?.avatarUrl.orEmpty()
        )
        Column(Modifier.weight(1f)) {
            Text(
                room.name,
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                uiText("Голосовая связь подключена"),
                color = Online,
                fontSize = 10.sp
            )
        }
        VoiceBarIconButton(
            icon = Res.drawable.icon_call_microphone,
            description = uiText("Микрофон"),
            active = !microphoneMuted,
            danger = microphoneMuted,
            crossedOut = microphoneMuted,
            onClick = onToggleMicrophone
        )
        VoiceBarIconButton(
            icon = Res.drawable.icon_settings_headphones,
            description = uiText("Звук"),
            active = !deafened,
            danger = deafened,
            crossedOut = deafened,
            onClick = onToggleDeafen
        )
        VoiceBarIconButton(
            icon = Res.drawable.icon_screen_share,
            description = uiText("Демонстрация экрана"),
            active = screenSharing,
            solidPrimary = screenSharing,
            onClick = onToggleScreenShare
        )
        if (canManage) {
            VoiceBarIconButton(
                icon = Res.drawable.icon_settings,
                description = uiText("Настроить комнату"),
                active = false,
                onClick = onSettings
            )
        }
        Box(
            Modifier.size(38.dp)
                .clip(CircleShape)
                .background(Danger)
                .clickable(onClick = onLeave),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(Res.drawable.icon_phone),
                contentDescription = uiText("Выйти из комнаты"),
                modifier = Modifier.size(16.dp),
                colorFilter = ColorFilter.tint(Color.White)
            )
        }
    }
}

@Composable
private fun VoiceBarIconButton(
    icon: DrawableResource,
    description: String,
    active: Boolean,
    danger: Boolean = false,
    solidPrimary: Boolean = false,
    crossedOut: Boolean = false,
    onClick: () -> Unit
) {
    val background = when {
        danger -> Danger.copy(alpha = 0.16f)
        solidPrimary -> Primary
        else -> AppBackground
    }
    val tint = when {
        danger -> Danger
        solidPrimary -> Color.White
        active -> TextPrimary
        else -> TextSecondary
    }
    Box(
        Modifier.size(38.dp)
            .clip(CircleShape)
            .background(background)
            .border(
                width = 1.dp,
                color = when {
                    danger -> Danger.copy(alpha = 0.4f)
                    solidPrimary -> Primary
                    else -> DividerColor.copy(alpha = 0.7f)
                },
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(icon),
            contentDescription = description,
            modifier = Modifier.size(16.dp),
            colorFilter = ColorFilter.tint(tint)
        )
        if (crossedOut) {
            Canvas(Modifier.size(20.dp)) {
                drawLine(
                    color = tint,
                    start = Offset(3.dp.toPx(), 3.dp.toPx()),
                    end = Offset(17.dp.toPx(), 17.dp.toPx()),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun CrossedSmallIcon(icon: DrawableResource, tint: Color) {
    Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(12.dp),
            colorFilter = ColorFilter.tint(tint)
        )
        Canvas(Modifier.size(14.dp)) {
            drawLine(
                color = tint,
                start = Offset(2.dp.toPx(), 2.dp.toPx()),
                end = Offset(12.dp.toPx(), 12.dp.toPx()),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun RoomBadge(text: String, textColor: Color, background: Color) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(background)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(text, color = textColor, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun RoomEditorDialog(
    initial: VoiceRoom?,
    onDismiss: () -> Unit,
    onSave: (name: String, description: String, maxParticipants: Int, isPrivate: Boolean) -> Unit,
    onAddParticipant: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var description by remember(initial) { mutableStateOf(initial?.description.orEmpty()) }
    var isPrivate by remember(initial) { mutableStateOf(initial?.isPrivate ?: false) }
    val preservedLimit = initial?.maxParticipants ?: 50
    val canSave = name.trim().isNotBlank()

    ModalPresence()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.widthIn(max = 420.dp)
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(24.dp))
                .background(ControlBackground)
                .border(1.dp, DividerColor.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    uiText(if (initial == null) "Новая комната" else "Настройки комнаты"),
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    Modifier.size(30.dp)
                        .clip(CircleShape)
                        .background(AppBackground)
                        .border(1.dp, DividerColor.copy(alpha = 0.6f), CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", color = TextSecondary, fontSize = 12.sp)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(uiText("Название"), color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(40) },
                        placeholder = { Text(uiText("Например: Общая комната"), color = TextSecondary.copy(alpha = 0.6f), fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = darkTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(uiText("Описание"), color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it.take(100) },
                        placeholder = { Text(uiText("Необязательно"), color = TextSecondary.copy(alpha = 0.6f), fontSize = 13.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = darkTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(AppBackground)
                        .border(1.dp, DividerColor.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .clickable { isPrivate = !isPrivate }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(uiText("Закрытая комната"), color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        Text(uiText("Отмечать как приватную"), color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = isPrivate,
                        onCheckedChange = { isPrivate = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Primary,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = DividerColor
                        )
                    )
                }
                if (onAddParticipant != null) {
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(AppBackground)
                            .border(1.dp, DividerColor.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                            .clickable(onClick = onAddParticipant)
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(Res.drawable.icon_add_contact),
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                            colorFilter = ColorFilter.tint(TextPrimary)
                        )
                        Text(
                            uiText("Добавить участника"),
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Text("›", color = TextSecondary, fontSize = 18.sp)
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier.height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(AppBackground)
                        .border(1.dp, DividerColor.copy(alpha = 0.7f), RoundedCornerShape(19.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(uiText("Отмена"), color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.weight(1f))
                if (onDelete != null) {
                    Box(
                        Modifier.height(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(Danger.copy(alpha = 0.14f))
                            .border(1.dp, Danger.copy(alpha = 0.4f), RoundedCornerShape(19.dp))
                            .clickable(onClick = onDelete)
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(uiText("Удалить"), color = Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Box(
                    Modifier.height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(if (canSave) Primary else Primary.copy(alpha = 0.4f))
                        .clickable(enabled = canSave) { onSave(name, description, preservedLimit, isPrivate) }
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        uiText(if (initial == null) "Создать" else "Сохранить"),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParticipantControlsDialog(
    room: VoiceRoom,
    participant: RoomParticipant,
    canManage: Boolean,
    isOwner: Boolean,
    onDismiss: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    @Suppress("UNUSED_PARAMETER") onToggleLocalMute: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onToggleServerMute: () -> Unit,
    onToggleModerator: () -> Unit,
    onKick: () -> Unit
) {
    var volume by remember(participant.number, participant.localVolume) {
        mutableStateOf(participant.localVolume)
    }
    val normalized = participant.number.normalizedContactNumber().ifBlank { participant.number }
    val targetIsAdmin = room.isModerator(normalized)
    val activeTrackColor = Primary
    val inactiveTrackColor = DividerColor

    ModalPresence()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.widthIn(max = 420.dp)
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(24.dp))
                .background(ControlBackground)
                .border(1.dp, DividerColor.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ContactAvatar(participant.name, participant.telegram, 42, participant.avatarUrl)
                Column(Modifier.weight(1f)) {
                    Text(
                        participant.name,
                        color = TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(formatPhoneNumber(participant.number), color = TextSecondary, fontSize = 12.sp)
                }
                Box(
                    Modifier.size(30.dp)
                        .clip(CircleShape)
                        .background(AppBackground)
                        .border(1.dp, DividerColor.copy(alpha = 0.6f), CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", color = TextSecondary, fontSize = 12.sp)
                }
            }

            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(AppBackground)
                    .border(1.dp, DividerColor.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        uiText("Громкость участника"),
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if ((volume * 100f).roundToInt() != 100) {
                        Text(
                            uiText("Сбросить"),
                            color = Primary,
                            fontSize = 11.sp,
                            modifier = Modifier.clickable {
                                volume = 1f
                                onVolumeChange(1f)
                            }
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(22.dp), contentAlignment = Alignment.CenterStart) {
                        Image(
                            painterResource(
                                if (volume < 0.5f) Res.drawable.icon_settings_volume_low
                                else Res.drawable.icon_settings_volume_high
                            ),
                            contentDescription = null,
                            modifier = Modifier.width(if (volume < 0.5f) 18.dp else 22.dp).height(17.dp),
                            colorFilter = ColorFilter.tint(TextPrimary)
                        )
                    }
                    Spacer(Modifier.width(9.dp))
                    Box(Modifier.weight(1f).height(24.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                            val centerY = size.height / 2f
                            val progress = (volume / 2f).coerceIn(0f, 1f)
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
                            value = volume,
                            onValueChange = {
                                volume = it
                                onVolumeChange(it)
                            },
                            valueRange = 0f..2f,
                            modifier = Modifier.fillMaxSize().alpha(0f),
                            thumb = { Box(Modifier.size(8.dp)) },
                            track = { Box(Modifier.fillMaxWidth().height(2.dp)) }
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "${(volume * 100f).roundToInt()}%",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.width(34.dp)
                    )
                }
            }

            if (canManage && isOwner) {
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(AppBackground)
                        .border(1.dp, DividerColor.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .clickable { onToggleModerator() }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        uiText("Администратор"),
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = targetIsAdmin,
                        onCheckedChange = { onToggleModerator() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Primary,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = DividerColor
                        )
                    )
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                if (canManage && room.isPrivate) {
                    Box(
                        Modifier.height(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(Danger.copy(alpha = 0.14f))
                            .border(1.dp, Danger.copy(alpha = 0.4f), RoundedCornerShape(19.dp))
                            .clickable(onClick = onKick)
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(uiText("Удалить"), color = Danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Box(
                    Modifier.height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(Primary)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(uiText("Готово"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun AddRoomParticipantDialog(
    room: VoiceRoom,
    contacts: List<Contact>,
    ownNumber: String,
    onDismiss: () -> Unit,
    onAdd: (Contact) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val candidates = contacts.filter { contact ->
        val normalized = contact.number.normalizedContactNumber().ifBlank { contact.number }
        normalized != ownNumber &&
            !room.hasParticipant(normalized) &&
            (query.isBlank() || contact.matchesSearch(query))
    }.sortedBy { it.name.lowercase() }
    val addedParticipants = room.participants.filter { participant ->
        query.isBlank() ||
            participant.name.contains(query, ignoreCase = true) ||
            participant.number.contains(query, ignoreCase = true)
    }

    ModalPresence()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.widthIn(max = 420.dp)
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(24.dp))
                .background(ControlBackground)
                .border(1.dp, DividerColor.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    uiText("Добавить участника"),
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    Modifier.size(30.dp)
                        .clip(CircleShape)
                        .background(AppBackground)
                        .border(1.dp, DividerColor.copy(alpha = 0.6f), CircleShape)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", color = TextSecondary, fontSize = 12.sp)
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(uiText("Поиск сотрудника"), color = TextSecondary.copy(alpha = 0.6f), fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = darkTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (candidates.isEmpty()) {
                    item(key = "empty-candidates") {
                        Text(
                            uiText("Подходящих контактов не найдено"),
                            color = TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                } else {
                    items(candidates, key = { "cand:${it.source}:${it.number}:${it.name}" }) { contact ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppBackground)
                                .clickable { onAdd(contact) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatarWithStatus(
                                contact.name,
                                contact.telegram,
                                34,
                                contact.status.color,
                                contact.avatarUrl
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    contact.name,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    formatPhoneNumber(contact.number),
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Text("+", color = Primary, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                if (addedParticipants.isNotEmpty()) {
                    item(key = "added-header") {
                        Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp)) {
                            HorizontalDivider(color = DividerColor.copy(alpha = 0.5f))
                            Spacer(Modifier.height(10.dp))
                            Text(
                                uiText("Уже в комнате"),
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    items(addedParticipants, key = { "added:${it.number}" }) { participant ->
                        val normalized = participant.number.normalizedContactNumber().ifBlank { participant.number }
                        val isSelf = normalized == ownNumber
                        val isAdmin = room.isOwner(normalized) || room.isModerator(normalized)
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppBackground.copy(alpha = 0.7f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatar(
                                name = participant.name,
                                telegram = participant.telegram,
                                size = 34,
                                avatarUrl = participant.avatarUrl
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        participant.name,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isSelf) {
                                        Text(
                                            "  ( ${uiText("Вы")} )",
                                            color = TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                                Text(
                                    if (isAdmin) uiText("Администратор") else uiText("Участник"),
                                    color = if (isAdmin) Primary else TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Text(
                                uiText("Добавлен"),
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    Modifier.height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(AppBackground)
                        .border(1.dp, DividerColor.copy(alpha = 0.7f), RoundedCornerShape(19.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(uiText("Закрыть"), color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

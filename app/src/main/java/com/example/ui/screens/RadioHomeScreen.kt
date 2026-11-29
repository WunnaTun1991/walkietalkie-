package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.data.model.Channel
import com.example.data.model.ChannelMessage
import com.example.data.model.MessageType
import com.example.data.model.PresenceStatus
import com.example.data.model.PttMode
import com.example.data.model.UiState
import com.example.data.model.UserAccount
import com.example.data.util.MediaAndQrUtils
import com.example.ui.components.Base64Avatar
import com.example.ui.components.PresenceModeBar
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ShweDagonAmber
import com.example.ui.theme.ShweDagonGold
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.TacticalCardBorder
import com.example.ui.theme.TacticalSurface
import com.example.ui.theme.TacticalSurfaceElevated
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitCrimson
import com.example.ui.theme.TransmitCrimsonDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun RadioHomeScreen(
    currentUserId: String,
    userAccount: UserAccount?,
    channelsState: UiState<List<Channel>>,
    activeChannel: Channel?,
    messagesState: UiState<List<ChannelMessage>>,
    isTransmitting: Boolean,
    serviceTransmitting: Boolean,
    speakingElapsedMs: Long,
    micLevel: Float,
    speakerLevel: Float,
    incomingSpeakerLabel: String?,
    onSelectPresence: (PresenceStatus) -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onStartPtt: () -> Unit,
    onStopPtt: () -> Unit,
    onTogglePtt: () -> Unit,
    onSendText: (String) -> Unit,
    onSendPhoto: (String, String) -> Unit,
    onReplayVoice: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val presence = PresenceStatus.fromRaw(userAccount?.presenceStatus)
    val pttMode = PttMode.fromRaw(userAccount?.pttMode)
    val effectiveTransmitting = isTransmitting || serviceTransmitting

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasMicPermission = granted }
    )

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                scope.launch {
                    val b64 = withContext(Dispatchers.IO) {
                        MediaAndQrUtils.compressImageToBase64(context, uri, maxDimension = 720, quality = 65)
                    }
                    if (b64 != null) {
                        onSendPhoto("Photo", b64)
                    }
                }
            }
        }
    )

    var messageInput by remember { mutableStateOf("") }
    var fullScreenPhoto by remember { mutableStateOf<Bitmap?>(null) }

    val channelList = (channelsState as? UiState.Success)?.data ?: emptyList()
    val messages = (messagesState as? UiState.Success)?.data ?: emptyList()
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val remoteSpeaker = activeChannel?.let { ch ->
        if (ch.activeSpeakerId.isNotBlank() && ch.activeSpeakerId != currentUserId) {
            ch.activeSpeakerName.ifBlank { "Member" }
        } else {
            null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Presence 4-Mode Switcher: Online | Solo | Busy | Offline
        PresenceModeBar(
            current = presence,
            onSelect = onSelectPresence
        )

        // 2. Quick Channel Switcher Strip
        if (channelList.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                items(channelList, key = { it.id }) { ch ->
                    val selected = ch.id == activeChannel?.id
                    val someoneSpeaking = ch.activeSpeakerId.isNotBlank()
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectChannel(ch) }
                            .testTag("channel_pill_${ch.id}"),
                        color = if (selected) ShweDagonGold.copy(alpha = 0.2f) else TacticalSurface,
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            if (selected) ShweDagonGold else TacticalCardBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (someoneSpeaking) Icons.Filled.GraphicEq else Icons.Filled.Radio,
                                contentDescription = ch.name,
                                tint = if (someoneSpeaking) StatusOnline else if (selected) ShweDagonGold else TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${ch.name} (${ch.channelCode})",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) ShweDagonGold else Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 3. Integrated Message & Photo Chat Box (Upper Area with top composer)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            colors = CardDefaults.cardColors(containerColor = TacticalSurface),
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, TacticalCardBorder)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TacticalSurfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "💬 Message & Photo Box",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = ShweDagonGold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = "Background PTT Active",
                            tint = StatusOnline,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Notification Circle PTT Ready",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                }

                // Message Input & Photo Picker Row (placed at top of message box)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TacticalSurfaceElevated.copy(alpha = 0.7f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("send_photo_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhotoLibrary,
                            contentDescription = "Send Photo",
                            tint = ShweDagonGold
                        )
                    }

                    OutlinedTextField(
                        value = messageInput,
                        onValueChange = { messageInput = it },
                        placeholder = { Text("မက်ဆေ့ချ်ရေးပါ...", maxLines = 1) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_message_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ShweDagonGold,
                            unfocusedBorderColor = TacticalCardBorder
                        ),
                        shape = RoundedCornerShape(14.dp)
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    IconButton(
                        onClick = {
                            if (messageInput.isNotBlank()) {
                                onSendText(messageInput)
                                messageInput = ""
                            }
                        },
                        enabled = messageInput.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (messageInput.isNotBlank()) ShweDagonGold else TacticalCardBorder)
                            .testTag("send_message_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send Message",
                            tint = ObsidianBg
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when (messagesState) {
                        is UiState.Loading -> {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.Center),
                                color = ShweDagonGold
                            )
                        }
                        is UiState.Error -> {
                            Text(
                                text = messagesState.message,
                                color = TransmitCrimson,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp)
                            )
                        }
                        is UiState.Success -> {
                            if (messages.isEmpty()) {
                                Text(
                                    text = "အပေါ်မှ ဓာတ်ပုံ/စာ ပေးပို့နိုင်ပြီး အောက်ဘက် PTT ခလုတ်ကိုနှိပ်၍ စကားပြောနိုင်ပါသည်",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .padding(20.dp)
                                )
                            } else {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(messages, key = { it.id }) { msg ->
                                        ChatMessageBubble(
                                            message = msg,
                                            isMine = msg.senderId == currentUserId,
                                            onPhotoClick = { bmp -> fullScreenPhoto = bmp },
                                            onReplayVoice = onReplayVoice
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Tactical PTT Transceiver Deck (Anchored at Bottom for thumb-reach PTT)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = TacticalSurface),
            shape = RoundedCornerShape(20.dp),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                when {
                    effectiveTransmitting -> TransmitCrimson
                    remoteSpeaker != null || incomingSpeakerLabel != null -> StatusOnline
                    else -> TacticalCardBorder
                }
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Speaking Indicator & Duration Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        val indicatorColor = when {
                            effectiveTransmitting -> TransmitCrimson
                            remoteSpeaker != null || incomingSpeakerLabel != null -> StatusOnline
                            else -> TextSecondary
                        }
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(indicatorColor)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        val statusText = when {
                            effectiveTransmitting -> "စကားပြောနေသည် (Transmitting)"
                            remoteSpeaker != null -> "🔊 $remoteSpeaker စကားပြောနေသည်"
                            incomingSpeakerLabel != null -> "🔊 $incomingSpeakerLabel"
                            else -> activeChannel?.let { "${it.name} • Auto-Play Ready" } ?: "No Channel"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (effectiveTransmitting || remoteSpeaker != null) Color.White else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    // Speaking duration timer
                    val secs = speakingElapsedMs / 1000L
                    val tenths = (speakingElapsedMs % 1000L) / 100L
                    Text(
                        text = "%02d:%02d.%d".format(secs / 60, secs % 60, tenths),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (effectiveTransmitting) TransmitCrimson else ShweDagonGold,
                        modifier = Modifier.testTag("speaking_timer_text")
                    )
                }

                // Hero PTT Transceiver Button with Animated Pulse & VU Ring
                val pulseTransition = rememberInfiniteTransition(label = "ptt_pulse")
                val pulseScale by pulseTransition.animateFloat(
                    initialValue = 1.0f,
                    targetValue = if (effectiveTransmitting || speakerLevel > 0.05f) 1.08f else 1.0f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(550),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "pulse_scale"
                )
                val activeLevel = if (effectiveTransmitting) micLevel else speakerLevel
                val ringColor by animateColorAsState(
                    targetValue = when {
                        effectiveTransmitting -> TransmitCrimson
                        remoteSpeaker != null || speakerLevel > 0.04f -> StatusOnline
                        else -> ShweDagonGold
                    },
                    label = "ring_color"
                )

                Box(
                    modifier = Modifier.size(116.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Outer VU halo
                    Box(
                        modifier = Modifier
                            .size((100f + (activeLevel * 16f)).dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(ringColor.copy(alpha = if (effectiveTransmitting) 0.25f else 0.12f))
                    )

                    val pttModifier = Modifier
                        .size(92.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = if (effectiveTransmitting) {
                                    listOf(TransmitCrimson, TransmitCrimsonDark)
                                } else {
                                    listOf(ShweDagonGold, ShweDagonAmber)
                                }
                            )
                        )
                        .border(3.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                        .testTag("ptt_main_button")
                        .let { base ->
                            if (pttMode == PttMode.HOLD) {
                                base.pointerInput(hasMicPermission, pttMode) {
                                    detectTapGestures(
                                        onPress = {
                                            if (!hasMicPermission) {
                                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                return@detectTapGestures
                                            }
                                            onStartPtt()
                                            tryAwaitRelease()
                                            onStopPtt()
                                        }
                                    )
                                }
                            } else {
                                base.clickable {
                                    if (!hasMicPermission) {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        onTogglePtt()
                                    }
                                }
                            }
                        }

                    Box(
                        modifier = pttModifier,
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (effectiveTransmitting) Icons.Filled.Stop else Icons.Filled.Mic,
                                contentDescription = "Push To Talk",
                                tint = if (effectiveTransmitting) Color.White else ObsidianBg,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = when {
                                    !hasMicPermission -> "ALLOW MIC"
                                    effectiveTransmitting -> "LIVE TX"
                                    pttMode == PttMode.HOLD -> "HOLD PTT"
                                    else -> "TAP PTT"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (effectiveTransmitting) Color.White else ObsidianBg
                            )
                        }
                    }
                }

                // Audio Amplifier & Mode capability badges
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val pGainText = "%.1f".format(userAccount?.playbackGain ?: 1.5)
                    val rGainText = "%.1f".format(userAccount?.recordingGain ?: 1.5)
                    MiniBadge(
                        text = if (userAccount?.playbackAuto != false) "Play: Auto ${pGainText}x" else "Play: ${pGainText}x"
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    MiniBadge(
                        text = if (userAccount?.recordingAuto != false) "Rec: Auto ${rGainText}x" else "Rec: ${rGainText}x"
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    MiniBadge(
                        text = if (userAccount?.noiseReduction != false) "NR: ON" else "NR: OFF",
                        highlight = userAccount?.noiseReduction != false
                    )
                }
            }
        }
    }

    if (fullScreenPhoto != null) {
        Dialog(onDismissRequest = { fullScreenPhoto = null }) {
            Card(
                colors = CardDefaults.cardColors(containerColor = ObsidianBg),
                shape = RoundedCornerShape(16.dp)
            ) {
                Image(
                    bitmap = fullScreenPhoto!!.asImageBitmap(),
                    contentDescription = "Shared Photo",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .clickable { fullScreenPhoto = null },
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}

@Composable
private fun MiniBadge(text: String, highlight: Boolean = false) {
    Surface(
        color = if (highlight) StatusOnline.copy(alpha = 0.16f) else TacticalSurfaceElevated,
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (highlight) StatusOnline.copy(alpha = 0.5f) else TacticalCardBorder
        )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (highlight) StatusOnline else TextSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ChatMessageBubble(
    message: ChannelMessage,
    isMine: Boolean,
    onPhotoClick: (Bitmap) -> Unit,
    onReplayVoice: (String) -> Unit
) {
    val msgType = MessageType.fromRaw(message.type)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!isMine) {
            Base64Avatar(
                photoBase64 = message.senderPhoto,
                displayName = message.senderName,
                size = 30.dp
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Surface(
            color = if (isMine) ShweDagonGold.copy(alpha = 0.18f) else TacticalSurfaceElevated,
            shape = RoundedCornerShape(14.dp),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (isMine) ShweDagonGold.copy(alpha = 0.45f) else TacticalCardBorder
            ),
            modifier = Modifier.fillMaxWidth(0.78f)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = message.senderName,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isMine) ShweDagonGold else StatusOnline
                )
                Spacer(modifier = Modifier.height(3.dp))
                when (msgType) {
                    MessageType.TEXT -> {
                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White
                        )
                    }
                    MessageType.PHOTO -> {
                        val bmp = remember(message.mediaBase64) {
                            MediaAndQrUtils.decodeBase64Bitmap(message.mediaBase64)
                        }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Shared photo",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(170.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPhotoClick(bmp) },
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Text("Photo unavailable", color = TextSecondary)
                        }
                    }
                    MessageType.VOICE -> {
                        val secs = (message.durationMs / 1000L).coerceAtLeast(1L)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianBg.copy(alpha = 0.5f))
                                .clickable { onReplayVoice(message.mediaBase64) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Voice PTT",
                                    tint = ShweDagonGold,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Voice PTT • %02d:%02d".format(secs / 60, secs % 60),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Replay",
                                tint = ShweDagonGold
                            )
                        }
                    }
                }
            }
        }
    }
}

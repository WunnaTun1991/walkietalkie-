package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.data.model.DirectoryEntry
import com.example.data.model.FriendWithProfile
import com.example.data.model.Friendship
import com.example.data.model.PresenceStatus
import com.example.data.model.UserAccount
import com.example.data.util.MediaAndQrUtils
import com.example.ui.components.Base64Avatar
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.presenceColor
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ShweDagonGold
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.TacticalCardBorder
import com.example.ui.theme.TacticalSurface
import com.example.ui.theme.TacticalSurfaceElevated
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitCrimson

@Composable
fun FriendsScreen(
    currentUserId: String,
    userAccount: UserAccount?,
    allFriends: List<FriendWithProfile>,
    lookedUpProfile: DirectoryEntry?,
    onSearchPhone: (String) -> Unit,
    onLookupQrUid: (String) -> Unit,
    onClearLookup: () -> Unit,
    onSendFriendRequest: (String) -> Unit,
    onRespondFriendRequest: (String, Boolean) -> Unit,
    onToggleFriendMute: (Friendship, String) -> Unit,
    onOpenDirectPtt: (String, String) -> Unit
) {
    var phoneInput by remember { mutableStateOf("") }
    var showMyQrDialog by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }

    val pendingIncoming = allFriends.filter {
        it.friendship.status == "pending" && it.friendship.recipientId == currentUserId
    }
    val pendingOutgoing = allFriends.filter {
        it.friendship.status == "pending" && it.friendship.requesterId == currentUserId
    }
    val acceptedFriends = allFriends.filter { it.friendship.status == "accepted" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Friends & Contacts",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White
                )
                Text(
                    text = "QR စနစ် (သို့) ဖုန်းနံပါတ်ဖြင့် Add ပြီး Online/Mute ထိန်းချုပ်နိုင်သည်",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }

        // QR Add & My QR Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showMyQrDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("show_my_qr_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = TacticalSurfaceElevated, contentColor = ShweDagonGold),
                    border = BorderStroke(1.dp, ShweDagonGold)
                ) {
                    Icon(Icons.Filled.QrCode2, contentDescription = "My QR")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("My QR")
                }
                Button(
                    onClick = { showQrScanner = true },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("scan_qr_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg)
                ) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = "Scan QR")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Scan QR")
                }
            }
        }

        // Add Friend by Phone Number
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = TacticalSurface),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, TacticalCardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it.take(25) },
                        label = { Text("Phone Number (e.g. 09...)") },
                        leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = "Phone") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("search_phone_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { if (phoneInput.isNotBlank()) onSearchPhone(phoneInput) },
                        enabled = phoneInput.trim().length >= 6,
                        colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("search_phone_button")
                    ) {
                        Text("Find")
                    }
                }
            }
        }

        // Lookup Preview Card
        if (lookedUpProfile != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = TacticalSurfaceElevated),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.5.dp, ShweDagonGold)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Base64Avatar(
                                photoBase64 = lookedUpProfile.photoBase64,
                                displayName = lookedUpProfile.displayName,
                                presence = PresenceStatus.fromRaw(lookedUpProfile.presenceStatus)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = lookedUpProfile.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                                Text(
                                    text = lookedUpProfile.bio.ifBlank { "ShweDagon User" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                        }
                        Row {
                            if (lookedUpProfile.userId != currentUserId) {
                                Button(
                                    onClick = { onSendFriendRequest(lookedUpProfile.userId) },
                                    colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg),
                                    modifier = Modifier.testTag("send_friend_request_button")
                                ) {
                                    Icon(Icons.Filled.PersonAdd, contentDescription = "Add Friend", modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Add")
                                }
                            }
                            IconButton(onClick = onClearLookup) {
                                Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = TextSecondary)
                            }
                        }
                    }
                }
            }
        }

        // Incoming Friend Requests
        if (pendingIncoming.isNotEmpty()) {
            item {
                Text(
                    text = "Friend Requests (${pendingIncoming.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = ShweDagonGold
                )
            }
            items(pendingIncoming, key = { it.friendship.id }) { item ->
                val name = item.profile?.displayName ?: "Radio User"
                Card(
                    colors = CardDefaults.cardColors(containerColor = TacticalSurface),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ShweDagonGold.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Base64Avatar(
                                photoBase64 = item.profile?.photoBase64 ?: "",
                                displayName = name
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(text = name, style = MaterialTheme.typography.titleMedium, color = Color.White)
                                Text(text = "Wants to connect on PTT", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                            }
                        }
                        Row {
                            IconButton(onClick = { onRespondFriendRequest(item.friendship.id, true) }) {
                                Icon(Icons.Filled.Check, contentDescription = "Accept", tint = StatusOnline)
                            }
                            IconButton(onClick = { onRespondFriendRequest(item.friendship.id, false) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Reject", tint = TransmitCrimson)
                            }
                        }
                    }
                }
            }
        }

        // Accepted Friends List
        item {
            Text(
                text = "Connected Friends (${acceptedFriends.size})",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White
            )
        }

        if (acceptedFriends.isEmpty() && pendingOutgoing.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = TacticalSurface),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "သူငယ်ချင်းများ မရှိသေးပါ — QR စကန်ဖတ်ခြင်း သို့မဟုတ် ဖုန်းနံပါတ်ဖြင့် ရှာဖွေ၍ Add နိုင်ပါသည်",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        items(acceptedFriends, key = { it.friendship.id }) { friend ->
            val profile = friend.profile
            val name = profile?.displayName?.ifBlank { "Radio Friend" } ?: "Radio Friend"
            val presence = PresenceStatus.fromRaw(profile?.presenceStatus)
            val muted = friend.isMutedByMe

            Card(
                colors = CardDefaults.cardColors(containerColor = TacticalSurface),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    if (profile?.speakingActive == true) StatusOnline else TacticalCardBorder
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Base64Avatar(
                                photoBase64 = profile?.photoBase64 ?: "",
                                displayName = name,
                                size = 48.dp,
                                presence = presence
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                                Text(
                                    text = if (profile?.speakingActive == true) {
                                        "🎙️ Speaking now..."
                                    } else {
                                        "${presence.labelEn} • ${profile?.bio?.ifBlank { "Ready" } ?: "Ready"}"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (profile?.speakingActive == true) StatusOnline else presenceColor(presence)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onToggleFriendMute(friend.friendship, friend.friendUid) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("mute_friend_${friend.friendUid}"),
                            border = BorderStroke(1.dp, if (muted) TransmitCrimson else TacticalCardBorder)
                        ) {
                            Icon(
                                imageVector = if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                contentDescription = "Voice Mute",
                                tint = if (muted) TransmitCrimson else StatusOnline,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (muted) "အသံပိတ်ထား (Unmute)" else "အသံဖွင့်ထား (Mute)",
                                color = if (muted) TransmitCrimson else Color.White,
                                maxLines = 1
                            )
                        }

                        Button(
                            onClick = { onOpenDirectPtt(friend.friendUid, name) },
                            colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg),
                            modifier = Modifier.testTag("talk_friend_${friend.friendUid}")
                        ) {
                            Icon(Icons.Filled.Radio, contentDescription = "Direct PTT", modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("PTT")
                        }
                    }
                }
            }
        }

        if (pendingOutgoing.isNotEmpty()) {
            item {
                Text(
                    text = "Sent Requests (${pendingOutgoing.size})",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary
                )
            }
            items(pendingOutgoing, key = { "out_${it.friendship.id}" }) { sent ->
                Text(
                    text = "⏳ Waiting for ${sent.profile?.displayName ?: sent.friendUid.take(8)}...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    if (showMyQrDialog) {
        val qrContent = "shwedagonptt://user/$currentUserId"
        val qrBitmap = remember(qrContent) { MediaAndQrUtils.generateQrBitmap(qrContent, 512) }
        Dialog(onDismissRequest = { showMyQrDialog = false }) {
            Card(
                colors = CardDefaults.cardColors(containerColor = TacticalSurface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = userAccount?.displayName ?: "My Walkie QR",
                        style = MaterialTheme.typography.titleLarge,
                        color = ShweDagonGold
                    )
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "My Friend QR Code",
                            modifier = Modifier
                                .size(220.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White)
                                .padding(8.dp)
                        )
                    }
                    Text(
                        text = "ID: $currentUserId",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    Button(
                        onClick = { showMyQrDialog = false },
                        colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Close")
                    }
                }
            }
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onDismiss = { showQrScanner = false },
            onQrScanned = { scannedUid ->
                showQrScanner = false
                onLookupQrUid(scannedUid)
            }
        )
    }
}

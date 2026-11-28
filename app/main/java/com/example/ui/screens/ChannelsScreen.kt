package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.Channel
import com.example.data.model.ChannelJoinRequest
import com.example.data.model.UiState
import com.example.ui.components.Base64Avatar
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ShweDagonGold
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.TacticalCardBorder
import com.example.ui.theme.TacticalSurface
import com.example.ui.theme.TacticalSurfaceElevated
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitCrimson

@Composable
fun ChannelsScreen(
    currentUserId: String,
    channelsState: UiState<List<Channel>>,
    activeChannel: Channel?,
    joinRequests: List<ChannelJoinRequest>,
    onSelectChannel: (Channel) -> Unit,
    onOpenRadio: () -> Unit,
    onCreateChannel: (String, String, Boolean) -> Unit,
    onJoinByCode: (String) -> Unit,
    onRespondJoinRequest: (Channel, ChannelJoinRequest, Boolean) -> Unit,
    onToggleApprovalSetting: (String, Boolean) -> Unit,
    onToggleMemberMute: (Channel, String) -> Unit
) {
    var joinCodeInput by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }
    val channels = (channelsState as? UiState.Success)?.data ?: emptyList()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Radio Channels",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White
                    )
                    Text(
                        text = "Channel ဖန်တီးခြင်းနှင့် လက်ခံ/ငြင်းပယ် စိစစ်ခြင်း",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
                Button(
                    onClick = { showCreateDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg),
                    modifier = Modifier.testTag("open_create_channel_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Create Channel")
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New")
                }
            }
        }

        // Join by Code card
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
                        value = joinCodeInput,
                        onValueChange = { joinCodeInput = it.uppercase().take(16) },
                        label = { Text("Channel Code (e.g. SG4829)") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("join_channel_code_input")
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (joinCodeInput.isNotBlank()) {
                                onJoinByCode(joinCodeInput)
                                joinCodeInput = ""
                            }
                        },
                        enabled = joinCodeInput.trim().length >= 4,
                        colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("join_channel_button")
                    ) {
                        Text("Join")
                    }
                }
            }
        }

        // Creator Controls for Active Owned Channel
        if (activeChannel != null && activeChannel.ownerId == currentUserId) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = TacticalSurfaceElevated),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, ShweDagonGold.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Channel Host Controls • ${activeChannel.name}",
                            style = MaterialTheme.typography.titleMedium,
                            color = ShweDagonGold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "လာ add သူတိုင်း လက်ခံ/ငြင်းပယ် စိစစ်မည်",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                                Text(
                                    text = if (activeChannel.requireApproval) "Approval Required (ON)" else "Open Join (OFF)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                            Switch(
                                checked = activeChannel.requireApproval,
                                onCheckedChange = { onToggleApprovalSetting(activeChannel.id, it) },
                                colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ShweDagonGold),
                                modifier = Modifier.testTag("channel_approval_switch")
                            )
                        }

                        if (joinRequests.isNotEmpty()) {
                            Text(
                                text = "Pending Join Requests (${joinRequests.size})",
                                style = MaterialTheme.typography.labelLarge,
                                color = ShweDagonGold
                            )
                            joinRequests.forEach { req ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Base64Avatar(
                                            photoBase64 = req.requesterPhoto,
                                            displayName = req.requesterName,
                                            size = 36.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = req.requesterName,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = Color.White
                                        )
                                    }
                                    Row {
                                        IconButton(
                                            onClick = { onRespondJoinRequest(activeChannel, req, true) },
                                            modifier = Modifier.testTag("accept_join_${req.requesterId}")
                                        ) {
                                            Icon(Icons.Filled.Check, contentDescription = "Accept", tint = StatusOnline)
                                        }
                                        IconButton(
                                            onClick = { onRespondJoinRequest(activeChannel, req, false) },
                                            modifier = Modifier.testTag("reject_join_${req.requesterId}")
                                        ) {
                                            Icon(Icons.Filled.Close, contentDescription = "Reject", tint = TransmitCrimson)
                                        }
                                    }
                                }
                            }
                        }

                        val otherMembers = activeChannel.memberUids.filter { it != currentUserId }
                        if (otherMembers.isNotEmpty()) {
                            Text(
                                text = "Members Voice Control (အသံလှမ်းပိတ်/ဖွင့်)",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                            otherMembers.forEach { memberUid ->
                                val isMuted = memberUid in activeChannel.mutedMemberUids
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Member ${memberUid.take(8)}...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                    OutlinedButton(
                                        onClick = { onToggleMemberMute(activeChannel, memberUid) },
                                        border = BorderStroke(1.dp, if (isMuted) TransmitCrimson else StatusOnline)
                                    ) {
                                        Icon(
                                            imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                            contentDescription = "Mute toggle",
                                            tint = if (isMuted) TransmitCrimson else StatusOnline,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (isMuted) "Muted • ဖွင့်မည်" else "Active • ပိတ်မည်",
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Channel list
        items(channels, key = { it.id }) { ch ->
            val selected = ch.id == activeChannel?.id
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onSelectChannel(ch)
                        onOpenRadio()
                    }
                    .testTag("channel_card_${ch.id}"),
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) ShweDagonGold.copy(alpha = 0.14f) else TacticalSurface
                ),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (selected) ShweDagonGold else TacticalCardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Filled.Radio,
                            contentDescription = ch.name,
                            tint = if (selected) ShweDagonGold else StatusOnline,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = ch.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                            Text(
                                text = "Code: ${ch.channelCode} • ${ch.memberUids.size} members",
                                style = MaterialTheme.typography.labelMedium,
                                color = ShweDagonGold
                            )
                            if (ch.description.isNotBlank()) {
                                Text(
                                    text = ch.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (ch.requireApproval) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            contentDescription = "Approval status",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Filled.Group,
                            contentDescription = "Members",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var chName by remember { mutableStateOf("") }
        var chDesc by remember { mutableStateOf("") }
        var requireApproval by remember { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = TacticalSurface,
            title = { Text("Create Radio Channel", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = chName,
                        onValueChange = { chName = it.take(60) },
                        label = { Text("Channel Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_channel_name_input")
                    )
                    OutlinedTextField(
                        value = chDesc,
                        onValueChange = { chDesc = it.take(200) },
                        label = { Text("Description (Optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Require Creator Approval",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                            Text(
                                text = "လာ add သူတိုင်းကို လက်ခံ/ငြင်းပယ်မည်",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = requireApproval,
                            onCheckedChange = { requireApproval = it }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (chName.isNotBlank()) {
                            onCreateChannel(chName, chDesc, requireApproval)
                            showCreateDialog = false
                        }
                    },
                    enabled = chName.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg),
                    modifier = Modifier.testTag("confirm_create_channel_button")
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

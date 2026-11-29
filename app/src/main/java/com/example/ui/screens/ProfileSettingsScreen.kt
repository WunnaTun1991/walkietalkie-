package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.PresenceStatus
import com.example.data.model.PttMode
import com.example.data.model.UserAccount
import com.example.data.util.MediaAndQrUtils
import com.example.ui.components.Base64Avatar
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ShweDagonGold
import com.example.ui.theme.StatusOnline
import com.example.ui.theme.TacticalCardBorder
import com.example.ui.theme.TacticalSurface
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitCrimson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProfileSettingsScreen(
    userAccount: UserAccount?,
    onSaveProfile: (name: String, phone: String, bio: String, photoBase64: String, oldPhone: String) -> Unit,
    onSaveAudioAndPtt: (
        pttMode: PttMode,
        playbackAuto: Boolean,
        playbackGain: Float,
        recordingAuto: Boolean,
        recordingGain: Float,
        noiseReduction: Boolean
    ) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var displayName by remember { mutableStateOf("") }
    var phoneNumber by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var photoBase64 by remember { mutableStateOf("") }

    var pttMode by remember { mutableStateOf(PttMode.HOLD) }
    var playbackAuto by remember { mutableStateOf(true) }
    var playbackGain by remember { mutableFloatStateOf(1.5f) }
    var recordingAuto by remember { mutableStateOf(true) }
    var recordingGain by remember { mutableFloatStateOf(1.5f) }
    var noiseReduction by remember { mutableStateOf(true) }

    LaunchedEffect(userAccount?.userId, userAccount?.updatedAt) {
        if (userAccount != null) {
            displayName = userAccount.displayName
            phoneNumber = userAccount.phoneNumber
            bio = userAccount.bio
            photoBase64 = userAccount.photoBase64
            pttMode = PttMode.fromRaw(userAccount.pttMode)
            playbackAuto = userAccount.playbackAuto
            playbackGain = userAccount.playbackGain.toFloat().coerceIn(0.5f, 4.0f)
            recordingAuto = userAccount.recordingAuto
            recordingGain = userAccount.recordingGain.toFloat().coerceIn(0.5f, 4.0f)
            noiseReduction = userAccount.noiseReduction
        }
    }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                scope.launch {
                    val compressed = withContext(Dispatchers.IO) {
                        MediaAndQrUtils.compressImageToBase64(context, uri, maxDimension = 360, quality = 65)
                    }
                    if (compressed != null) {
                        photoBase64 = compressed
                    }
                }
            }
        }
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Profile & Audio Amplifier",
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White
            )
        }

        // Profile Details Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = TacticalSurface),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, TacticalCardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            avatarPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    ) {
                        Base64Avatar(
                            photoBase64 = photoBase64,
                            displayName = displayName.ifBlank { "Radio" },
                            size = 68.dp,
                            presence = PresenceStatus.fromRaw(userAccount?.presenceStatus)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.CameraAlt, contentDescription = "Change Photo", tint = ShweDagonGold)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ဓာတ်ပုံပြောင်းရန် နှိပ်ပါ", color = ShweDagonGold, style = MaterialTheme.typography.labelLarge)
                            }
                            Text(
                                text = "အမည်၊ ဖုန်းနံပါတ်နှင့် အကြောင်းအရာထည့်ပါ",
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { displayName = it.take(60) },
                        label = { Text("အမည် (Display Name)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_name_input")
                    )

                    OutlinedTextField(
                        value = phoneNumber,
                        onValueChange = { phoneNumber = it.take(25) },
                        label = { Text("ဖုန်းနံပါတ် (Friend Add ရှာရန်)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_phone_input")
                    )

                    OutlinedTextField(
                        value = bio,
                        onValueChange = { bio = it.take(200) },
                        label = { Text("အကြောင်းအရာ (Bio / Status Note)") },
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_bio_input")
                    )

                    Button(
                        onClick = {
                            onSaveProfile(
                                displayName,
                                phoneNumber,
                                bio,
                                photoBase64,
                                userAccount?.phoneNumber ?: ""
                            )
                        },
                        enabled = displayName.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_profile_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = "Save Profile")
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Profile  •  သိမ်းဆည်းမည်", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // PTT Mode & Audio Amplifier Controls
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = TacticalSurface),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, TacticalCardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "PTT & Audio Settings",
                        style = MaterialTheme.typography.titleMedium,
                        color = ShweDagonGold
                    )

                    // PTT Mode: Hold vs Tap
                    Text(
                        text = "PTT စကားပြောခလုတ် စနစ်",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        PttMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = pttMode == mode,
                                onClick = { pttMode = mode },
                                shape = SegmentedButtonDefaults.itemShape(idx, PttMode.entries.size),
                                modifier = Modifier.testTag("ptt_mode_${mode.value}")
                            ) {
                                Text(mode.labelMm, maxLines = 1)
                            }
                        }
                    }

                    // Playback Amplifier (Automatic + Adjustable Boost Slider & +/- Controls)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Playback Amp", tint = StatusOnline)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("Playback Amplifier (အသံထွက်ချဲ့စနစ်)", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = if (playbackAuto) {
                                        "Automatic • Level: ${"%.1f".format(playbackGain)}x"
                                    } else {
                                        "Manual • Gain: ${"%.1f".format(playbackGain)}x"
                                    },
                                    color = ShweDagonGold,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        Switch(
                            checked = playbackAuto,
                            onCheckedChange = { playbackAuto = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ShweDagonGold),
                            modifier = Modifier.testTag("playback_auto_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = { playbackGain = (playbackGain - 0.2f).coerceIn(0.5f, 4.0f) },
                            modifier = Modifier.testTag("playback_gain_minus")
                        ) {
                            Icon(Icons.Filled.Remove, contentDescription = "Decrease Playback Amplifier")
                        }
                        Slider(
                            value = playbackGain,
                            onValueChange = { playbackGain = it },
                            valueRange = 0.5f..4.0f,
                            colors = SliderDefaults.colors(thumbColor = ShweDagonGold, activeTrackColor = ShweDagonGold),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                                .testTag("playback_gain_slider")
                        )
                        FilledTonalIconButton(
                            onClick = { playbackGain = (playbackGain + 0.2f).coerceIn(0.5f, 4.0f) },
                            modifier = Modifier.testTag("playback_gain_plus")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Increase Playback Amplifier")
                        }
                    }

                    // Recording Amplifier (Automatic + Adjustable Boost Slider & +/- Controls)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Mic, contentDescription = "Recording Amp", tint = ShweDagonGold)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("Recording Amplifier (မိုက်အသံချဲ့စနစ်)", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    text = if (recordingAuto) {
                                        "Automatic • Level: ${"%.1f".format(recordingGain)}x"
                                    } else {
                                        "Manual • Gain: ${"%.1f".format(recordingGain)}x"
                                    },
                                    color = ShweDagonGold,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        Switch(
                            checked = recordingAuto,
                            onCheckedChange = { recordingAuto = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = ShweDagonGold),
                            modifier = Modifier.testTag("recording_auto_switch")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalIconButton(
                            onClick = { recordingGain = (recordingGain - 0.2f).coerceIn(0.5f, 4.0f) },
                            modifier = Modifier.testTag("recording_gain_minus")
                        ) {
                            Icon(Icons.Filled.Remove, contentDescription = "Decrease Recording Amplifier")
                        }
                        Slider(
                            value = recordingGain,
                            onValueChange = { recordingGain = it },
                            valueRange = 0.5f..4.0f,
                            colors = SliderDefaults.colors(thumbColor = ShweDagonGold, activeTrackColor = ShweDagonGold),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                                .testTag("recording_gain_slider")
                        )
                        FilledTonalIconButton(
                            onClick = { recordingGain = (recordingGain + 0.2f).coerceIn(0.5f, 4.0f) },
                            modifier = Modifier.testTag("recording_gain_plus")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Increase Recording Amplifier")
                        }
                    }

                    // Ambient Noise Reduction
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.GraphicEq, contentDescription = "Noise Reduction", tint = StatusOnline)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text("ပတ်ဝန်းကျင်ဆူညံသံ လျှော့ချစနစ်", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                Text("Hardware NS + Wind/Hum Filter", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Switch(
                            checked = noiseReduction,
                            onCheckedChange = { noiseReduction = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = StatusOnline),
                            modifier = Modifier.testTag("noise_reduction_switch")
                        )
                    }

                    Button(
                        onClick = {
                            onSaveAudioAndPtt(
                                pttMode,
                                playbackAuto,
                                playbackGain,
                                recordingAuto,
                                recordingGain,
                                noiseReduction
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ShweDagonGold, contentColor = ObsidianBg),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_audio_settings_button")
                    ) {
                        Text("Apply Audio & PTT Settings", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Sign Out
        item {
            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("sign_out_button"),
                border = BorderStroke(1.dp, TransmitCrimson)
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out", tint = TransmitCrimson)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Sign Out", color = TransmitCrimson, fontWeight = FontWeight.Bold)
            }
        }
    }
}

package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class PresenceStatus(val value: String, val labelMm: String, val labelEn: String) {
    ONLINE("online", "Online (လိုင်းပေါ်)", "Online"),
    SOLO("solo", "Solo (တစ်ဦးတည်း)", "Solo"),
    BUSY("busy", "Busy (မအားသေး)", "Busy"),
    OFFLINE("offline", "Offline (ပိတ်ထား)", "Offline");

    companion object {
        fun fromRaw(raw: String?): PresenceStatus =
            entries.firstOrNull { it.value == raw } ?: ONLINE
    }
}

enum class PttMode(val value: String, val labelMm: String, val labelEn: String) {
    HOLD("hold", "ဖိထားပြီး ပြောမည်", "Hold to Talk"),
    TAP("tap", "တစ်ချက်နှိပ် ပြောမည်", "Tap to Talk");

    companion object {
        fun fromRaw(raw: String?): PttMode =
            entries.firstOrNull { it.value == raw } ?: HOLD
    }
}

enum class MessageType(val value: String) {
    TEXT("text"),
    PHOTO("photo"),
    VOICE("voice");

    companion object {
        fun fromRaw(raw: String?): MessageType =
            entries.firstOrNull { it.value == raw } ?: TEXT
    }
}

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val phoneNumber: String = "",
    val bio: String = "",
    val photoBase64: String = "",
    val presenceStatus: String = PresenceStatus.ONLINE.value,
    val pttMode: String = PttMode.HOLD.value,
    val playbackAuto: Boolean = true,
    val playbackGain: Double = 1.5,
    val recordingAuto: Boolean = true,
    val recordingGain: Double = 1.5,
    val noiseReduction: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DirectoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val bio: String = "",
    val photoBase64: String = "",
    val presenceStatus: String = PresenceStatus.ONLINE.value,
    val speakingActive: Boolean = false,
    val speakingChannelId: String = "",
    val friendUids: List<String> = emptyList(),
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Friendship(
    @DocumentId val id: String = "",
    val memberUids: List<String> = emptyList(),
    val requesterId: String = "",
    val recipientId: String = "",
    val status: String = "pending",
    val mutedUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Channel(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val channelCode: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val requireApproval: Boolean = true,
    val memberUids: List<String> = emptyList(),
    val mutedMemberUids: List<String> = emptyList(),
    val activeSpeakerId: String = "",
    val activeSpeakerName: String = "",
    @ServerTimestamp val speakingStartedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChannelJoinRequest(
    @DocumentId val id: String = "",
    val channelId: String = "",
    val channelOwnerId: String = "",
    val requesterId: String = "",
    val requesterName: String = "",
    val requesterPhoto: String = "",
    val status: String = "pending",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChannelMessage(
    @DocumentId val id: String = "",
    val channelId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderPhoto: String = "",
    val type: String = MessageType.TEXT.value,
    val text: String = "",
    val mediaBase64: String = "",
    val durationMs: Long = 0L,
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VoicePacket(
    @DocumentId val id: String = "",
    val channelId: String = "",
    val channelName: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val sequence: Long = 0L,
    val audioBase64: String = "",
    val finalPacket: Boolean = false,
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
)

data class FriendWithProfile(
    val friendship: Friendship,
    val friendUid: String,
    val profile: DirectoryEntry?
) {
    val isMutedByMe: Boolean get() = friendUid in friendship.mutedUids
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

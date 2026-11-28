package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.Channel
import com.example.data.model.ChannelJoinRequest
import com.example.data.model.ChannelMessage
import com.example.data.model.DirectoryEntry
import com.example.data.model.Friendship
import com.example.data.model.MessageType
import com.example.data.model.PresenceStatus
import com.example.data.model.PttMode
import com.example.data.model.UserAccount
import com.example.data.model.VoicePacket
import com.example.data.util.MediaAndQrUtils
import com.example.data.util.OperationType
import com.example.data.util.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

sealed interface ChannelJoinOutcome {
    data class Joined(val channel: Channel) : ChannelJoinOutcome
    data class AlreadyMember(val channel: Channel) : ChannelJoinOutcome
    data class PendingApproval(val channelName: String) : ChannelJoinOutcome
}

class WalkieRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun ensureUserAccountInitialized(): Result<Unit> {
        val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Unauthenticated"))
        val path = "users/$uid"
        return try {
            val userDoc = db.collection("users").document(uid).get().await()
            val firebaseUser = auth.currentUser
            val defaultName = firebaseUser?.displayName?.takeIf { it.isNotBlank() }?.take(60)
                ?: "ShweDagon Radio"
            if (!userDoc.exists()) {
                val userPayload = mapOf(
                    "userId" to uid,
                    "displayName" to defaultName,
                    "phoneNumber" to "",
                    "bio" to "Ready on ShweDagon Walkie Talkie",
                    "photoBase64" to "",
                    "presenceStatus" to PresenceStatus.ONLINE.value,
                    "pttMode" to PttMode.HOLD.value,
                    "playbackAuto" to true,
                    "playbackGain" to 1.5,
                    "recordingAuto" to true,
                    "recordingGain" to 1.5,
                    "noiseReduction" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection("users").document(uid).set(userPayload).await()
            }

            val dirDoc = db.collection("directory").document(uid).get().await()
            if (!dirDoc.exists()) {
                val existingName = userDoc.getString("displayName")?.takeIf { it.isNotBlank() } ?: defaultName
                val existingBio = userDoc.getString("bio") ?: "Ready on ShweDagon Walkie Talkie"
                val existingPhoto = userDoc.getString("photoBase64") ?: ""
                val existingPresence = userDoc.getString("presenceStatus") ?: PresenceStatus.ONLINE.value
                val dirPayload = mapOf(
                    "userId" to uid,
                    "displayName" to existingName,
                    "bio" to existingBio,
                    "photoBase64" to existingPhoto,
                    "presenceStatus" to existingPresence,
                    "speakingActive" to false,
                    "speakingChannelId" to "",
                    "friendUids" to listOf(uid),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection("directory").document(uid).set(dirPayload).await()
            }

            // Ensure user has at least one personal radio channel so PTT works right away
            val myChannels = db.collection("channels")
                .whereArrayContains("memberUids", uid)
                .limit(1)
                .get()
                .await()
            if (myChannels.isEmpty) {
                createChannel(
                    name = "ShweDagon Main",
                    description = "Primary Walkie-Talkie Radio Channel",
                    requireApproval = true
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserAccount(userId: String): Flow<UserAccount?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snap -> snap.toObject(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    rethrowIfPureCancellation(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    suspend fun updateUserProfile(
        displayName: String,
        phoneNumber: String,
        bio: String,
        photoBase64: String,
        oldPhoneNumber: String
    ): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            val cleanName = displayName.trim().take(60)
            require(cleanName.isNotEmpty()) { "Name cannot be empty" }
            val cleanBio = bio.trim().take(200)
            val cleanPhone = phoneNumber.trim().take(25)
            val cleanPhoto = photoBase64.take(195_000)

            path = "users/$uid"
            db.collection("users").document(uid).update(
                mapOf(
                    "displayName" to cleanName,
                    "phoneNumber" to cleanPhone,
                    "bio" to cleanBio,
                    "photoBase64" to cleanPhoto,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            db.collection("directory").document(uid).update(
                mapOf(
                    "displayName" to cleanName,
                    "bio" to cleanBio,
                    "photoBase64" to cleanPhoto,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val oldNormalized = MediaAndQrUtils.normalizePhoneNumber(oldPhoneNumber)
            val newNormalized = MediaAndQrUtils.normalizePhoneNumber(cleanPhone)
            if (oldNormalized.isNotEmpty() && oldNormalized != newNormalized) {
                val oldHash = MediaAndQrUtils.sha256Hex(oldNormalized)
                runCatching { db.collection("phone_lookup").document(oldHash).delete().await() }
            }
            if (newNormalized.isNotEmpty()) {
                val newHash = MediaAndQrUtils.sha256Hex(newNormalized)
                db.collection("phone_lookup").document(newHash).set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to cleanName,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePresenceStatus(status: PresenceStatus): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            db.collection("users").document(uid).update(
                mapOf(
                    "presenceStatus" to status.value,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            db.collection("directory").document(uid).update(
                mapOf(
                    "presenceStatus" to status.value,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAudioAndPttSettings(
        pttMode: PttMode,
        playbackAuto: Boolean,
        playbackGain: Float,
        recordingAuto: Boolean,
        recordingGain: Float,
        noiseReduction: Boolean
    ): Result<Unit> {
        var path = "users"
        return try {
            val uid = requireUserId()
            path = "users/$uid"
            val pGain = playbackGain.toDouble().coerceIn(0.5, 4.0)
            val rGain = recordingGain.toDouble().coerceIn(0.5, 4.0)
            db.collection("users").document(uid).update(
                mapOf(
                    "pttMode" to pttMode.value,
                    "playbackAuto" to playbackAuto,
                    "playbackGain" to pGain,
                    "recordingAuto" to recordingAuto,
                    "recordingGain" to rGain,
                    "noiseReduction" to noiseReduction,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun findUserByPhone(rawPhone: String): Result<DirectoryEntry?> {
        var path = "phone_lookup"
        return try {
            requireUserId()
            val normalized = MediaAndQrUtils.normalizePhoneNumber(rawPhone)
            if (normalized.length < 6) {
                return Result.failure(IllegalArgumentException("Enter a valid phone number"))
            }
            val hash = MediaAndQrUtils.sha256Hex(normalized)
            path = "phone_lookup/$hash"
            val lookupSnap = db.collection("phone_lookup").document(hash).get().await()
            if (!lookupSnap.exists()) {
                return Result.success(null)
            }
            val targetUid = lookupSnap.getString("userId")?.takeIf { it.isNotBlank() }
                ?: return Result.success(null)
            val dirSnap = db.collection("directory").document(targetUid).get().await()
            Result.success(dirSnap.toObject(DirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun getDirectoryEntry(targetUid: String): Result<DirectoryEntry?> {
        val path = "directory/$targetUid"
        return try {
            requireUserId()
            require(targetUid.isNotBlank()) { "Invalid user ID" }
            val snap = db.collection("directory").document(targetUid).get().await()
            Result.success(snap.toObject(DirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun sendFriendRequest(targetUid: String): Result<Unit> {
        var path = "friendships"
        return try {
            val uid = requireUserId()
            require(targetUid.isNotBlank() && targetUid != uid) { "Cannot add yourself as a friend" }
            val sorted = listOf(uid, targetUid).sorted()
            val fid = "${sorted[0]}_${sorted[1]}"
            path = "friendships/$fid"
            val existing = db.collection("friendships").document(fid).get().await()
            if (existing.exists()) {
                val status = existing.getString("status")
                if (status == "accepted") return Result.success(Unit)
                if (status == "rejected") {
                    db.collection("friendships").document(fid).update(
                        mapOf(
                            "status" to "pending",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                return Result.success(Unit)
            }
            val payload = mapOf(
                "memberUids" to sorted,
                "requesterId" to uid,
                "recipientId" to targetUid,
                "status" to "pending",
                "mutedUids" to emptyList<String>(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("friendships").document(fid).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun respondToFriendRequest(friendshipId: String, accept: Boolean): Result<Unit> {
        val path = "friendships/$friendshipId"
        return try {
            requireUserId()
            db.collection("friendships").document(friendshipId).update(
                mapOf(
                    "status" to if (accept) "accepted" else "rejected",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleFriendVoiceMute(friendship: Friendship, targetFriendUid: String): Result<Unit> {
        val path = "friendships/${friendship.id}"
        return try {
            requireUserId()
            val updatedMuted = if (targetFriendUid in friendship.mutedUids) {
                friendship.mutedUids - targetFriendUid
            } else {
                (friendship.mutedUids + targetFriendUid).distinct().take(2)
            }
            db.collection("friendships").document(friendship.id).update(
                mapOf(
                    "mutedUids" to updatedMuted,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun syncDirectoryFriendUids(friendUids: List<String>): Result<Unit> {
        var path = "directory"
        return try {
            val uid = requireUserId()
            path = "directory/$uid"
            val bounded = (friendUids + uid).distinct().take(100)
            db.collection("directory").document(uid).update(
                mapOf(
                    "friendUids" to bounded,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeFriendships(userId: String): Flow<List<Friendship>> = flow {
        require(userId.isNotBlank())
        val path = "friendships"
        emitAll(
            db.collection("friendships")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snap -> snap.toObjects(Friendship::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    rethrowIfPureCancellation(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeDirectoryFriends(userId: String): Flow<List<DirectoryEntry>> = flow {
        require(userId.isNotBlank())
        val path = "directory"
        emitAll(
            db.collection("directory")
                .whereArrayContains("friendUids", userId)
                .snapshots()
                .map { snap -> snap.toObjects(DirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    rethrowIfPureCancellation(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun createChannel(
        name: String,
        description: String,
        requireApproval: Boolean
    ): Result<Channel> {
        var path = "channels"
        return try {
            val uid = requireUserId()
            val cleanName = name.trim().take(60)
            require(cleanName.isNotEmpty()) { "Channel name required" }
            val userSnap = db.collection("users").document(uid).get().await()
            val ownerName = userSnap.getString("displayName")?.takeIf { it.isNotBlank() } ?: "Owner"

            val channelId = "ch_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val code = generateChannelCode()
            path = "channels/$channelId"

            val payload = mapOf(
                "name" to cleanName,
                "description" to description.trim().take(200),
                "channelCode" to code,
                "ownerId" to uid,
                "ownerName" to ownerName,
                "requireApproval" to requireApproval,
                "memberUids" to listOf(uid),
                "mutedMemberUids" to emptyList<String>(),
                "activeSpeakerId" to "",
                "activeSpeakerName" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("channels").document(channelId).set(payload).await()
            db.collection("channel_codes").document(code).set(
                mapOf(
                    "channelId" to channelId,
                    "ownerId" to uid,
                    "name" to cleanName,
                    "requireApproval" to requireApproval,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val created = db.collection("channels").document(channelId).get().await()
                .toObject(Channel::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: Channel(id = channelId, name = cleanName, channelCode = code, ownerId = uid, ownerName = ownerName, requireApproval = requireApproval, memberUids = listOf(uid))
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun createOrOpenDirectChannel(
        ownerName: String,
        friendUid: String,
        friendName: String
    ): Result<Channel> {
        var path = "channels"
        return try {
            val uid = requireUserId()
            val sorted = listOf(uid, friendUid).sorted()
            val chId = "dm_${sorted[0].take(16)}_${sorted[1].take(16)}"
            path = "channels/$chId"
            val snap = db.collection("channels").document(chId).get().await()
            if (snap.exists()) {
                val ch = snap.toObject(Channel::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                if (ch != null) return Result.success(ch)
            }
            val code = generateChannelCode()
            val title = "Direct: $friendName".take(60)
            val payload = mapOf(
                "name" to title,
                "description" to "Private 1-on-1 Walkie Channel",
                "channelCode" to code,
                "ownerId" to uid,
                "ownerName" to ownerName.take(60).ifBlank { "Radio" },
                "requireApproval" to true,
                "memberUids" to sorted,
                "mutedMemberUids" to emptyList<String>(),
                "activeSpeakerId" to "",
                "activeSpeakerName" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("channels").document(chId).set(payload).await()
            val created = db.collection("channels").document(chId).get().await()
                .toObject(Channel::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: Channel(id = chId, name = title, channelCode = code, ownerId = uid, ownerName = ownerName, requireApproval = true, memberUids = sorted)
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun requestOrJoinChannelByCode(
        requesterName: String,
        requesterPhoto: String,
        rawCode: String
    ): Result<ChannelJoinOutcome> {
        var path = "channel_codes"
        return try {
            val uid = requireUserId()
            val code = rawCode.trim().uppercase()
            require(code.matches(Regex("^[A-Z0-9]{4,16}$"))) { "Invalid channel code" }
            path = "channel_codes/$code"
            val codeSnap = db.collection("channel_codes").document(code).get().await()
            if (!codeSnap.exists()) {
                return Result.failure(IllegalArgumentException("Channel code not found"))
            }
            val channelId = codeSnap.getString("channelId")?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalArgumentException("Channel missing"))
            path = "channels/$channelId"
            val channelSnap = db.collection("channels").document(channelId).get().await()
            val channel = channelSnap.toObject(Channel::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: return Result.failure(IllegalArgumentException("Channel no longer exists"))

            if (uid in channel.memberUids) {
                return Result.success(ChannelJoinOutcome.AlreadyMember(channel))
            }

            if (!channel.requireApproval) {
                val updatedMembers = (channel.memberUids + uid).distinct().take(50)
                db.collection("channels").document(channelId).update(
                    mapOf(
                        "memberUids" to updatedMembers,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                return Result.success(ChannelJoinOutcome.Joined(channel.copy(memberUids = updatedMembers)))
            }

            path = "channels/$channelId/join_requests/$uid"
            db.collection("channels").document(channelId)
                .collection("join_requests").document(uid)
                .set(
                    mapOf(
                        "channelId" to channelId,
                        "channelOwnerId" to channel.ownerId,
                        "requesterId" to uid,
                        "requesterName" to requesterName.take(60).ifBlank { "Radio User" },
                        "requesterPhoto" to requesterPhoto.take(195_000),
                        "status" to "pending",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(ChannelJoinOutcome.PendingApproval(channel.name))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeMyChannels(userId: String): Flow<List<Channel>> = flow {
        require(userId.isNotBlank())
        val path = "channels"
        emitAll(
            db.collection("channels")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snap -> snap.toObjects(Channel::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    rethrowIfPureCancellation(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeChannel(channelId: String): Flow<Channel?> = flow {
        require(channelId.isNotBlank())
        val path = "channels/$channelId"
        val uid = auth.currentUser?.uid ?: ""
        emitAll(
            db.collection("channels").document(channelId)
                .snapshots()
                .map { snap -> snap.toObject(Channel::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    rethrowIfPureCancellation(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    fun observeJoinRequestsForOwner(channelId: String, ownerId: String): Flow<List<ChannelJoinRequest>> = flow {
        require(channelId.isNotBlank() && ownerId.isNotBlank())
        val path = "channels/$channelId/join_requests"
        emitAll(
            db.collection("channels").document(channelId)
                .collection("join_requests")
                .whereEqualTo("channelOwnerId", ownerId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ChannelJoinRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { it.status == "pending" }
                }
                .catch { error ->
                    rethrowIfPureCancellation(error, OperationType.LIST, path, ownerId)
                    throw error
                }
        )
    }

    suspend fun respondToJoinRequest(
        channel: Channel,
        request: ChannelJoinRequest,
        approve: Boolean
    ): Result<Unit> {
        val reqPath = "channels/${channel.id}/join_requests/${request.requesterId}"
        return try {
            val uid = requireUserId()
            check(channel.ownerId == uid) { "Only channel owner can approve or reject requests" }
            db.collection("channels").document(channel.id)
                .collection("join_requests").document(request.requesterId)
                .update(
                    mapOf(
                        "status" to if (approve) "approved" else "rejected",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()

            if (approve) {
                val updatedMembers = (channel.memberUids + request.requesterId).distinct().take(50)
                db.collection("channels").document(channel.id).update(
                    mapOf(
                        "memberUids" to updatedMembers,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, reqPath)
            Result.failure(e)
        }
    }

    suspend fun updateChannelApprovalSetting(channelId: String, requireApproval: Boolean): Result<Unit> {
        val path = "channels/$channelId"
        return try {
            requireUserId()
            db.collection("channels").document(channelId).update(
                mapOf(
                    "requireApproval" to requireApproval,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleChannelMemberMute(channel: Channel, targetUid: String): Result<Unit> {
        val path = "channels/${channel.id}"
        return try {
            val uid = requireUserId()
            check(channel.ownerId == uid) { "Only channel creator can mute members" }
            val updated = if (targetUid in channel.mutedMemberUids) {
                channel.mutedMemberUids - targetUid
            } else {
                (channel.mutedMemberUids + targetUid).distinct().take(50)
            }
            db.collection("channels").document(channel.id).update(
                mapOf(
                    "mutedMemberUids" to updated,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setSpeakingState(
        channelId: String,
        speakerName: String,
        speaking: Boolean
    ): Result<Unit> {
        val path = "channels/$channelId"
        return try {
            val uid = requireUserId()
            val channelUpdate = mutableMapOf<String, Any>(
                "activeSpeakerId" to if (speaking) uid else "",
                "activeSpeakerName" to if (speaking) speakerName.take(60) else "",
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (speaking) {
                channelUpdate["speakingStartedAt"] = FieldValue.serverTimestamp()
            }
            db.collection("channels").document(channelId).update(channelUpdate).await()
            db.collection("directory").document(uid).update(
                mapOf(
                    "speakingActive" to speaking,
                    "speakingChannelId" to if (speaking) channelId else "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observeChannelMessages(channelId: String, userId: String): Flow<List<ChannelMessage>> = flow {
        require(channelId.isNotBlank() && userId.isNotBlank())
        val path = "channels/$channelId/messages"
        emitAll(
            db.collection("channels").document(channelId)
                .collection("messages")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ChannelMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    rethrowIfPureCancellation(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun sendTextMessage(
        channel: Channel,
        senderName: String,
        senderPhoto: String,
        text: String
    ): Result<Unit> {
        val clean = text.trim().take(1000)
        if (clean.isEmpty()) return Result.success(Unit)
        return postMessage(
            channel = channel,
            senderName = senderName,
            senderPhoto = senderPhoto,
            type = MessageType.TEXT,
            text = clean,
            mediaBase64 = "",
            durationMs = 0L
        )
    }

    suspend fun sendPhotoMessage(
        channel: Channel,
        senderName: String,
        senderPhoto: String,
        caption: String,
        photoBase64: String
    ): Result<Unit> {
        return postMessage(
            channel = channel,
            senderName = senderName,
            senderPhoto = senderPhoto,
            type = MessageType.PHOTO,
            text = caption.trim().take(1000),
            mediaBase64 = photoBase64.take(440_000),
            durationMs = 0L
        )
    }

    suspend fun sendVoiceSummaryMessage(
        channel: Channel,
        senderName: String,
        senderPhoto: String,
        audioBase64: String,
        durationMs: Long
    ): Result<Unit> {
        return postMessage(
            channel = channel,
            senderName = senderName,
            senderPhoto = senderPhoto,
            type = MessageType.VOICE,
            text = "Voice PTT",
            mediaBase64 = audioBase64.take(440_000),
            durationMs = durationMs.coerceIn(0L, 120_000L)
        )
    }

    private suspend fun postMessage(
        channel: Channel,
        senderName: String,
        senderPhoto: String,
        type: MessageType,
        text: String,
        mediaBase64: String,
        durationMs: Long
    ): Result<Unit> {
        val msgId = "m_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        val path = "channels/${channel.id}/messages/$msgId"
        return try {
            val uid = requireUserId()
            val members = (channel.memberUids + uid).distinct().take(50)
            val payload = mapOf(
                "channelId" to channel.id,
                "senderId" to uid,
                "senderName" to senderName.take(60).ifBlank { "Radio" },
                "senderPhoto" to senderPhoto.take(195_000),
                "type" to type.value,
                "text" to text,
                "mediaBase64" to mediaBase64,
                "durationMs" to durationMs,
                "memberUids" to members,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("channels").document(channel.id)
                .collection("messages").document(msgId)
                .set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendVoicePacket(
        channel: Channel,
        senderName: String,
        sequence: Long,
        audioBase64: String,
        finalPacket: Boolean
    ): Result<Unit> {
        val pktId = "vp_${UUID.randomUUID().toString().replace("-", "").take(18)}"
        val path = "voice_packets/$pktId"
        return try {
            val uid = requireUserId()
            val members = (channel.memberUids + uid).distinct().take(50)
            val payload = mapOf(
                "channelId" to channel.id,
                "channelName" to channel.name.take(60),
                "senderId" to uid,
                "senderName" to senderName.take(60).ifBlank { "Radio" },
                "sequence" to sequence,
                "audioBase64" to audioBase64.take(115_000),
                "finalPacket" to finalPacket,
                "memberUids" to members,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("voice_packets").document(pktId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Streams ONLY newly added VoicePackets arriving after the listener attaches,
     * enabling instant auto-playback across phones with zero composite index overhead.
     */
    fun observeNewVoicePackets(userId: String): Flow<VoicePacket> = flow {
        require(userId.isNotBlank())
        val path = "voice_packets"
        var initialSnapshotSeen = false
        emitAll(
            db.collection("voice_packets")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    if (!initialSnapshotSeen) {
                        initialSnapshotSeen = true
                        emptyList()
                    } else {
                        snapshot.documentChanges
                            .filter { it.type == DocumentChange.Type.ADDED }
                            .mapNotNull { change ->
                                change.document.toObject(
                                    VoicePacket::class.java,
                                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                                )
                            }
                    }
                }
                .catch { error ->
                    rethrowIfPureCancellation(error, OperationType.LIST, path, userId)
                    throw error
                }
                .let { listFlow ->
                    flow {
                        listFlow.collect { packets ->
                            packets.forEach { emit(it) }
                        }
                    }
                }
        )
    }

    private fun rethrowIfPureCancellation(
        error: Throwable,
        operationType: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }

    private fun generateChannelCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return buildString {
            repeat(6) {
                append(chars.random())
            }
        }
    }
}

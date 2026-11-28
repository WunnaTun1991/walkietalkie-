package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioSettingsSnapshot
import com.example.audio.WalkieAudioEngine
import com.example.data.model.Channel
import com.example.data.model.ChannelJoinRequest
import com.example.data.model.ChannelMessage
import com.example.data.model.DirectoryEntry
import com.example.data.model.FriendWithProfile
import com.example.data.model.Friendship
import com.example.data.model.PresenceStatus
import com.example.data.model.PttMode
import com.example.data.model.UiState
import com.example.data.model.UserAccount
import com.example.data.repository.ChannelJoinOutcome
import com.example.data.repository.SettingsPreferences
import com.example.data.repository.WalkieRepository
import com.example.service.LiveRadioCoordinator
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class WalkieViewModel(
    private val repository: WalkieRepository,
    private val prefs: SettingsPreferences,
    val currentUserId: String
) : ViewModel() {

    private val audioEngine = WalkieAudioEngine()

    private val _selectedChannelId = MutableStateFlow("")
    val selectedChannelId: StateFlow<String> = _selectedChannelId.asStateFlow()

    private val _isTransmitting = MutableStateFlow(false)
    val isTransmitting: StateFlow<Boolean> = _isTransmitting.asStateFlow()

    private val _speakingElapsedMs = MutableStateFlow(0L)
    val speakingElapsedMs: StateFlow<Long> = _speakingElapsedMs.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _lookedUpProfile = MutableStateFlow<DirectoryEntry?>(null)
    val lookedUpProfile: StateFlow<DirectoryEntry?> = _lookedUpProfile.asStateFlow()

    private val _isBusyAction = MutableStateFlow(false)
    val isBusyAction: StateFlow<Boolean> = _isBusyAction.asStateFlow()

    private val _extraDirectoryProfiles = MutableStateFlow<Map<String, DirectoryEntry>>(emptyMap())

    private var timerJob: Job? = null

    val micLevel: StateFlow<Float> = audioEngine.micLevel
    val speakerLevel: StateFlow<Float> = audioEngine.speakerLevel
    val serviceTransmitting: StateFlow<Boolean> = LiveRadioCoordinator.serviceTransmitting
    val incomingSpeakerLabel: StateFlow<String?> = LiveRadioCoordinator.incomingSpeakerLabel

    val userAccountState: StateFlow<UiState<UserAccount?>> = repository.observeUserAccount(currentUserId)
        .map<UserAccount?, UiState<UserAccount?>> { account ->
            if (account != null) {
                audioEngine.currentSettings = AudioSettingsSnapshot(
                    playbackAuto = account.playbackAuto,
                    playbackGain = account.playbackGain.toFloat(),
                    recordingAuto = account.recordingAuto,
                    recordingGain = account.recordingGain.toFloat(),
                    noiseReduction = account.noiseReduction
                )
            }
            UiState.Success(account)
        }
        .catch { error ->
            emit(UiState.Error(unwrapFirestoreError(error, "Failed to load profile")))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val channelsState: StateFlow<UiState<List<Channel>>> = repository.observeMyChannels(currentUserId)
        .map<List<Channel>, UiState<List<Channel>>> { channels ->
            if (_selectedChannelId.value.isBlank() && channels.isNotEmpty()) {
                val first = channels.first()
                _selectedChannelId.value = first.id
                viewModelScope.launch { prefs.saveActiveChannel(first.id, first.name) }
            }
            UiState.Success(channels)
        }
        .catch { error ->
            emit(UiState.Error(unwrapFirestoreError(error, "Failed to load channels")))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val activeChannel: StateFlow<Channel?> = combine(channelsState, _selectedChannelId) { state, selectedId ->
        val list = (state as? UiState.Success)?.data ?: emptyList()
        list.firstOrNull { it.id == selectedId } ?: list.firstOrNull()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = null
    )

    val messagesState: StateFlow<UiState<List<ChannelMessage>>> = activeChannel
        .flatMapLatest { ch ->
            if (ch == null) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeChannelMessages(ch.id, currentUserId)
                    .map<List<ChannelMessage>, UiState<List<ChannelMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        emit(UiState.Error(unwrapFirestoreError(error, "Failed to load chat messages")))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val joinRequests: StateFlow<List<ChannelJoinRequest>> = activeChannel
        .flatMapLatest { ch ->
            if (ch == null || ch.ownerId != currentUserId) {
                flowOf(emptyList())
            } else {
                repository.observeJoinRequestsForOwner(ch.id, currentUserId)
                    .catch { error ->
                        unwrapFirestoreError(error, "Join request error")
                        emit(emptyList())
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    private val friendshipsFlow: StateFlow<List<Friendship>> = repository.observeFriendships(currentUserId)
        .catch { error ->
            unwrapFirestoreError(error, "Failed to observe friends")
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    private val directoryFriendsFlow: StateFlow<List<DirectoryEntry>> = repository.observeDirectoryFriends(currentUserId)
        .catch { error ->
            unwrapFirestoreError(error, "Failed to observe directory")
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val allFriendEntries: StateFlow<List<FriendWithProfile>> = combine(
        friendshipsFlow,
        directoryFriendsFlow,
        _extraDirectoryProfiles
    ) { friendships, dirList, extraMap ->
        val dirById = dirList.associateBy { it.userId } + extraMap
        friendships.mapNotNull { friendship ->
            val friendUid = friendship.memberUids.firstOrNull { it != currentUserId } ?: return@mapNotNull null
            FriendWithProfile(
                friendship = friendship,
                friendUid = friendUid,
                profile = dirById[friendUid]
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = emptyList()
    )

    init {
        viewModelScope.launch {
            repository.ensureUserAccountInitialized()
        }
        // Keep directory friendUids synced and fetch any friend profiles missing from snapshot
        viewModelScope.launch {
            friendshipsFlow.collect { list ->
                val acceptedFriendUids = list
                    .filter { it.status == "accepted" }
                    .mapNotNull { it.memberUids.firstOrNull { uid -> uid != currentUserId } }
                if (acceptedFriendUids.isNotEmpty()) {
                    repository.syncDirectoryFriendUids(acceptedFriendUids)
                }
                val allOtherUids = list.mapNotNull { it.memberUids.firstOrNull { uid -> uid != currentUserId } }
                val fetched = mutableMapOf<String, DirectoryEntry>()
                allOtherUids.forEach { fUid ->
                    if (!_extraDirectoryProfiles.value.containsKey(fUid)) {
                        repository.getDirectoryEntry(fUid).getOrNull()?.let { entry ->
                            fetched[fUid] = entry
                        }
                    }
                }
                if (fetched.isNotEmpty()) {
                    _extraDirectoryProfiles.value = _extraDirectoryProfiles.value + fetched
                }
            }
        }
        // Mirror Firestore UserAccount settings to local DataStore for WalkieTalkieService
        viewModelScope.launch {
            userAccountState.collect { state ->
                val acc = (state as? UiState.Success)?.data ?: return@collect
                prefs.savePresence(PresenceStatus.fromRaw(acc.presenceStatus))
                prefs.saveAudioAndPtt(
                    pttMode = PttMode.fromRaw(acc.pttMode),
                    playbackAuto = acc.playbackAuto,
                    playbackGain = acc.playbackGain.toFloat(),
                    recordingAuto = acc.recordingAuto,
                    recordingGain = acc.recordingGain.toFloat(),
                    noiseReduction = acc.noiseReduction
                )
            }
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun clearLookedUpProfile() {
        _lookedUpProfile.value = null
    }

    fun selectChannel(channel: Channel) {
        _selectedChannelId.value = channel.id
        viewModelScope.launch {
            prefs.saveActiveChannel(channel.id, channel.name)
        }
    }

    fun setPresenceStatus(status: PresenceStatus) {
        viewModelScope.launch {
            prefs.savePresence(status)
            val res = repository.updatePresenceStatus(status)
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to update status"
            }
        }
    }

    fun saveAudioAndPttSettings(
        pttMode: PttMode,
        playbackAuto: Boolean,
        playbackGain: Float,
        recordingAuto: Boolean,
        recordingGain: Float,
        noiseReduction: Boolean
    ) {
        viewModelScope.launch {
            prefs.saveAudioAndPtt(pttMode, playbackAuto, playbackGain, recordingAuto, recordingGain, noiseReduction)
            val res = repository.updateAudioAndPttSettings(
                pttMode, playbackAuto, playbackGain, recordingAuto, recordingGain, noiseReduction
            )
            _statusBanner.value = if (res.isSuccess) {
                "Settings saved"
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Failed to save settings"
            }
        }
    }

    fun saveUserProfile(
        displayName: String,
        phoneNumber: String,
        bio: String,
        photoBase64: String,
        oldPhoneNumber: String
    ) {
        viewModelScope.launch {
            _isBusyAction.value = true
            val res = repository.updateUserProfile(displayName, phoneNumber, bio, photoBase64, oldPhoneNumber)
            _isBusyAction.value = false
            _statusBanner.value = if (res.isSuccess) {
                "Profile updated"
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Failed to update profile"
            }
        }
    }

    fun startPttTransmission() {
        if (_isTransmitting.value) return
        val account = (userAccountState.value as? UiState.Success)?.data
        val presence = PresenceStatus.fromRaw(account?.presenceStatus)
        if (presence == PresenceStatus.OFFLINE) {
            _statusBanner.value = "Switch from Offline to Online/Solo/Busy to talk"
            return
        }
        val channel = activeChannel.value
        if (channel == null) {
            _statusBanner.value = "Select or create a channel first"
            return
        }
        if (currentUserId in channel.mutedMemberUids) {
            _statusBanner.value = "You are muted by the channel creator"
            return
        }

        _isTransmitting.value = true
        _speakingElapsedMs.value = 0L
        val speakerName = account?.displayName?.ifBlank { "Radio" } ?: "Radio"
        val speakerPhoto = account?.photoBase64 ?: ""

        viewModelScope.launch {
            repository.setSpeakingState(channel.id, speakerName, true)
        }

        val startTime = System.currentTimeMillis()
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive && _isTransmitting.value) {
                _speakingElapsedMs.value = System.currentTimeMillis() - startTime
                delay(100L)
            }
        }

        audioEngine.startRecording(
            onChunkReady = { seq, audioB64, isFinal ->
                repository.sendVoicePacket(channel, speakerName, seq, audioB64, isFinal)
            },
            onRecordingComplete = { fullB64, durationMs ->
                repository.sendVoiceSummaryMessage(channel, speakerName, speakerPhoto, fullB64, durationMs)
            },
            onError = { err ->
                _isTransmitting.value = false
                timerJob?.cancel()
                _statusBanner.value = err
            }
        )
    }

    fun stopPttTransmission() {
        if (!_isTransmitting.value) return
        _isTransmitting.value = false
        timerJob?.cancel()
        audioEngine.stopRecording()
        val channel = activeChannel.value ?: return
        val account = (userAccountState.value as? UiState.Success)?.data
        val speakerName = account?.displayName?.ifBlank { "Radio" } ?: "Radio"
        viewModelScope.launch {
            repository.setSpeakingState(channel.id, speakerName, false)
        }
    }

    fun togglePttTransmission() {
        if (_isTransmitting.value) stopPttTransmission() else startPttTransmission()
    }

    fun replayVoiceMessage(mediaBase64: String) {
        if (mediaBase64.isBlank()) return
        audioEngine.playIncomingPacket(mediaBase64, playStartChirp = false, playRogerBeep = true)
    }

    fun sendTextMessage(text: String) {
        val channel = activeChannel.value ?: return
        val account = (userAccountState.value as? UiState.Success)?.data
        viewModelScope.launch {
            val res = repository.sendTextMessage(
                channel = channel,
                senderName = account?.displayName ?: "Radio",
                senderPhoto = account?.photoBase64 ?: "",
                text = text
            )
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to send message"
            }
        }
    }

    fun sendPhotoMessage(caption: String, photoBase64: String) {
        val channel = activeChannel.value ?: return
        val account = (userAccountState.value as? UiState.Success)?.data
        viewModelScope.launch {
            _isBusyAction.value = true
            val res = repository.sendPhotoMessage(
                channel = channel,
                senderName = account?.displayName ?: "Radio",
                senderPhoto = account?.photoBase64 ?: "",
                caption = caption,
                photoBase64 = photoBase64
            )
            _isBusyAction.value = false
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to send photo"
            }
        }
    }

    fun searchFriendByPhone(rawPhone: String) {
        viewModelScope.launch {
            _isBusyAction.value = true
            val res = repository.findUserByPhone(rawPhone)
            _isBusyAction.value = false
            res.onSuccess { entry ->
                if (entry == null) {
                    _statusBanner.value = "No account found with that phone number"
                } else {
                    _lookedUpProfile.value = entry
                }
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Phone lookup failed"
            }
        }
    }

    fun lookupFriendByUid(uid: String) {
        viewModelScope.launch {
            _isBusyAction.value = true
            val res = repository.getDirectoryEntry(uid)
            _isBusyAction.value = false
            res.onSuccess { entry ->
                if (entry == null) {
                    _statusBanner.value = "User QR profile not found"
                } else {
                    _lookedUpProfile.value = entry
                }
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "QR lookup failed"
            }
        }
    }

    fun sendFriendRequest(targetUid: String) {
        viewModelScope.launch {
            _isBusyAction.value = true
            val res = repository.sendFriendRequest(targetUid)
            _isBusyAction.value = false
            _statusBanner.value = if (res.isSuccess) {
                _lookedUpProfile.value = null
                "Friend request sent"
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Could not send request"
            }
        }
    }

    fun respondToFriendRequest(friendshipId: String, accept: Boolean) {
        viewModelScope.launch {
            val res = repository.respondToFriendRequest(friendshipId, accept)
            _statusBanner.value = if (res.isSuccess) {
                if (accept) "Friend accepted" else "Request declined"
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Action failed"
            }
        }
    }

    fun toggleFriendVoiceMute(friendship: Friendship, friendUid: String) {
        viewModelScope.launch {
            val res = repository.toggleFriendVoiceMute(friendship, friendUid)
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Mute update failed"
            }
        }
    }

    fun openDirectChannelWithFriend(friendUid: String, friendName: String, onOpened: () -> Unit) {
        val account = (userAccountState.value as? UiState.Success)?.data
        viewModelScope.launch {
            _isBusyAction.value = true
            val res = repository.createOrOpenDirectChannel(
                ownerName = account?.displayName ?: "Radio",
                friendUid = friendUid,
                friendName = friendName
            )
            _isBusyAction.value = false
            res.onSuccess { ch ->
                selectChannel(ch)
                onOpened()
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to open direct channel"
            }
        }
    }

    fun createChannel(name: String, description: String, requireApproval: Boolean) {
        viewModelScope.launch {
            _isBusyAction.value = true
            val res = repository.createChannel(name, description, requireApproval)
            _isBusyAction.value = false
            res.onSuccess { ch ->
                selectChannel(ch)
                _statusBanner.value = "Channel ${ch.name} created (${ch.channelCode})"
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to create channel"
            }
        }
    }

    fun joinChannelByCode(code: String) {
        val account = (userAccountState.value as? UiState.Success)?.data
        viewModelScope.launch {
            _isBusyAction.value = true
            val res = repository.requestOrJoinChannelByCode(
                requesterName = account?.displayName ?: "Radio User",
                requesterPhoto = account?.photoBase64 ?: "",
                rawCode = code
            )
            _isBusyAction.value = false
            res.onSuccess { outcome ->
                when (outcome) {
                    is ChannelJoinOutcome.Joined -> {
                        selectChannel(outcome.channel)
                        _statusBanner.value = "Joined ${outcome.channel.name}"
                    }
                    is ChannelJoinOutcome.AlreadyMember -> {
                        selectChannel(outcome.channel)
                        _statusBanner.value = "Switched to ${outcome.channel.name}"
                    }
                    is ChannelJoinOutcome.PendingApproval -> {
                        _statusBanner.value = "Join request sent to ${outcome.channelName} creator"
                    }
                }
            }.onFailure { err ->
                _statusBanner.value = err.localizedMessage ?: "Failed to join channel"
            }
        }
    }

    fun respondToChannelJoinRequest(channel: Channel, request: ChannelJoinRequest, approve: Boolean) {
        viewModelScope.launch {
            val res = repository.respondToJoinRequest(channel, request, approve)
            _statusBanner.value = if (res.isSuccess) {
                if (approve) "Accepted ${request.requesterName}" else "Rejected ${request.requesterName}"
            } else {
                res.exceptionOrNull()?.localizedMessage ?: "Failed to respond"
            }
        }
    }

    fun setChannelRequireApproval(channelId: String, requireApproval: Boolean) {
        viewModelScope.launch {
            val res = repository.updateChannelApprovalSetting(channelId, requireApproval)
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to update channel"
            }
        }
    }

    fun toggleChannelMemberMute(channel: Channel, targetUid: String) {
        viewModelScope.launch {
            val res = repository.toggleChannelMemberMute(channel, targetUid)
            if (res.isFailure) {
                _statusBanner.value = res.exceptionOrNull()?.localizedMessage ?: "Failed to toggle member mute"
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        audioEngine.release()
    }

    private fun unwrapFirestoreError(error: Throwable, fallback: String): String {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Stream error", rootError)
        return rootError.message ?: fallback
    }

    companion object {
        private const val TAG = "WalkieVM"
        private const val STOP_TIMEOUT_MILLIS = 5000L
    }
}

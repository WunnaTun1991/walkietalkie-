package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.audio.WalkieAudioEngine
import com.example.data.model.Channel
import com.example.data.model.PresenceStatus
import com.example.data.model.UserAccount
import com.example.data.repository.SettingsPreferences
import com.example.data.repository.WalkieRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

object LiveRadioCoordinator {
    private val _serviceTransmitting = MutableStateFlow(false)
    val serviceTransmitting: StateFlow<Boolean> = _serviceTransmitting.asStateFlow()

    private val _incomingSpeakerLabel = MutableStateFlow<String?>(null)
    val incomingSpeakerLabel: StateFlow<String?> = _incomingSpeakerLabel.asStateFlow()

    // Track packets already triggered so UI & Service never duplicate playback
    private val playedPacketIds = ConcurrentHashMap.newKeySet<String>()

    fun markPacketPlayed(packetId: String): Boolean {
        if (playedPacketIds.size > 500) {
            playedPacketIds.clear()
        }
        return playedPacketIds.add(packetId)
    }

    internal fun setServiceTransmitting(active: Boolean) {
        _serviceTransmitting.value = active
    }

    internal fun setIncomingSpeakerLabel(label: String?) {
        _incomingSpeakerLabel.value = label
    }
}

class WalkieTalkieService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var repository: WalkieRepository
    private lateinit var prefs: SettingsPreferences
    private val audioEngine = WalkieAudioEngine()

    private var listenerJob: Job? = null
    private var speakerClearJob: Job? = null
    private var pttTimerJob: Job? = null

    @Volatile private var currentPresence: PresenceStatus = PresenceStatus.ONLINE
    @Volatile private var currentAccount: UserAccount? = null
    @Volatile private var activeChannelId: String = ""
    @Volatile private var channelsById: Map<String, Channel> = emptyMap()
    @Volatile private var mutedFriendUids: Set<String> = emptySet()
    @Volatile private var isNotificationTransmitting: Boolean = false
    @Volatile private var currentNotificationStatus: String = "Standing by for live voice"

    override fun onCreate() {
        super.onCreate()
        repository = WalkieRepository(applicationContext)
        prefs = SettingsPreferences(applicationContext)
        createNotificationChannel()
        observeLocalPrefs()
        startCloudListeners()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> {
                stopNotificationPttIfActive()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PTT -> {
                promoteToForeground(buildNotification())
                toggleNotificationPtt()
                return START_STICKY
            }
            ACTION_REFRESH -> {
                promoteToForeground(buildNotification())
                if (listenerJob == null || listenerJob?.isActive != true) {
                    startCloudListeners()
                }
                return START_STICKY
            }
            else -> {
                promoteToForeground(buildNotification())
                return START_STICKY
            }
        }
    }

    private fun observeLocalPrefs() {
        serviceScope.launch {
            prefs.prefsFlow.collect { local ->
                audioEngine.currentSettings = local.toAudioSettings()
                currentPresence = local.presenceStatus
                if (local.activeChannelId.isNotBlank()) {
                    activeChannelId = local.activeChannelId
                }
                updateNotification()
            }
        }
    }

    private fun startCloudListeners() {
        listenerJob?.cancel()
        val uid = Firebase.auth.currentUser?.uid?.takeIf { it.isNotBlank() } ?: return

        listenerJob = serviceScope.launch {
            launch {
                repository.observeUserAccount(uid)
                    .catch { e -> Log.w(TAG, "Account stream error: ${e.message}") }
                    .collect { account ->
                        if (account != null) {
                            currentAccount = account
                            currentPresence = PresenceStatus.fromRaw(account.presenceStatus)
                            updateNotification()
                        }
                    }
            }

            launch {
                repository.observeMyChannels(uid)
                    .catch { e -> Log.w(TAG, "Channels stream error: ${e.message}") }
                    .collect { list ->
                        channelsById = list.associateBy { it.id }
                        if (activeChannelId.isBlank() && list.isNotEmpty()) {
                            activeChannelId = list.first().id
                        }
                        updateNotification()
                    }
            }

            launch {
                repository.observeFriendships(uid)
                    .catch { e -> Log.w(TAG, "Friendships stream error: ${e.message}") }
                    .collect { friendships ->
                        val muted = mutableSetOf<String>()
                        friendships.filter { it.status == "accepted" }.forEach { f ->
                            val friendId = f.memberUids.firstOrNull { it != uid }
                            if (friendId != null && friendId in f.mutedUids) {
                                muted.add(friendId)
                            }
                        }
                        mutedFriendUids = muted
                    }
            }

            launch {
                repository.observeNewVoicePackets(uid)
                    .catch { e -> Log.w(TAG, "Voice stream error: ${e.message}") }
                    .collect { packet ->
                        if (packet.senderId == uid) return@collect
                        if (!LiveRadioCoordinator.markPacketPlayed(packet.id)) return@collect
                        if (currentPresence != PresenceStatus.ONLINE) return@collect
                        if (packet.senderId in mutedFriendUids) return@collect

                        val ch = channelsById[packet.channelId]
                        if (ch != null && packet.senderId in ch.mutedMemberUids) return@collect

                        // Instant auto-playback on receiving device!
                        audioEngine.playIncomingPacket(
                            audioBase64 = packet.audioBase64,
                            playStartChirp = packet.sequence == 0L,
                            playRogerBeep = packet.finalPacket
                        )

                        val label = "${packet.senderName} • ${packet.channelName}"
                        LiveRadioCoordinator.setIncomingSpeakerLabel(label)
                        currentNotificationStatus = "🔊 $label"
                        updateNotification()

                        speakerClearJob?.cancel()
                        speakerClearJob = serviceScope.launch {
                            delay(if (packet.finalPacket) 1400L else 3000L)
                            LiveRadioCoordinator.setIncomingSpeakerLabel(null)
                            currentNotificationStatus = "Standing by for live voice"
                            updateNotification()
                        }
                    }
            }
        }
    }

    private fun toggleNotificationPtt() {
        val uid = Firebase.auth.currentUser?.uid?.takeIf { it.isNotBlank() } ?: return
        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPermission) {
            currentNotificationStatus = "Mic permission required in app"
            updateNotification()
            return
        }

        if (isNotificationTransmitting) {
            stopNotificationPttIfActive()
            return
        }

        val channel = channelsById[activeChannelId] ?: channelsById.values.firstOrNull() ?: return
        if (uid in channel.mutedMemberUids) {
            currentNotificationStatus = "You are muted in ${channel.name}"
            updateNotification()
            return
        }

        isNotificationTransmitting = true
        LiveRadioCoordinator.setServiceTransmitting(true)
        val senderName = currentAccount?.displayName?.ifBlank { "Radio" } ?: "Radio"
        val senderPhoto = currentAccount?.photoBase64 ?: ""

        serviceScope.launch {
            repository.setSpeakingState(channel.id, senderName, true)
        }

        val startMs = System.currentTimeMillis()
        pttTimerJob?.cancel()
        pttTimerJob = serviceScope.launch {
            while (isNotificationTransmitting) {
                val secs = (System.currentTimeMillis() - startMs) / 1000L
                val mm = secs / 60
                val ss = secs % 60
                currentNotificationStatus = "🎙️ Transmitting %02d:%02d on ${channel.name}".format(mm, ss)
                updateNotification()
                delay(500L)
            }
        }

        audioEngine.startRecording(
            onChunkReady = { seq, audioB64, isFinal ->
                repository.sendVoicePacket(channel, senderName, seq, audioB64, isFinal)
            },
            onRecordingComplete = { fullB64, durationMs ->
                repository.sendVoiceSummaryMessage(channel, senderName, senderPhoto, fullB64, durationMs)
            },
            onError = { msg ->
                isNotificationTransmitting = false
                LiveRadioCoordinator.setServiceTransmitting(false)
                currentNotificationStatus = msg
                updateNotification()
            }
        )
    }

    private fun stopNotificationPttIfActive() {
        if (!isNotificationTransmitting) return
        isNotificationTransmitting = false
        LiveRadioCoordinator.setServiceTransmitting(false)
        pttTimerJob?.cancel()
        audioEngine.stopRecording()
        val channel = channelsById[activeChannelId] ?: channelsById.values.firstOrNull()
        val senderName = currentAccount?.displayName ?: "Radio"
        if (channel != null) {
            serviceScope.launch {
                repository.setSpeakingState(channel.id, senderName, false)
            }
        }
        currentNotificationStatus = "Standing by for live voice"
        updateNotification()
    }

    private fun promoteToForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val hasMic = ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val fgsType = if (hasMic) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Falling back to MEDIA_PLAYBACK foreground type: ${e.message}")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Foreground promotion error: ${e.message}")
        }
    }

    private fun updateNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pttIntent = Intent(this, WalkieTalkieService::class.java).apply {
            action = ACTION_TOGGLE_PTT
        }
        val pttPending = PendingIntent.getService(
            this,
            1,
            pttIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelName = channelsById[activeChannelId]?.name ?: "ShweDagon Radio"
        val pttLabel = if (isNotificationTransmitting) {
            getString(R.string.ptt_action_stop)
        } else {
            getString(R.string.ptt_action_talk)
        }

        val title = "${getString(R.string.app_name)} • ${currentPresence.labelEn.uppercase()}"
        val content = "$channelName • $currentNotificationStatus"

        val customViews = RemoteViews(packageName, R.layout.notification_ptt_widget).apply {
            setTextViewText(R.id.notif_channel_title, "$channelName • ${currentPresence.labelEn.uppercase()}")
            setTextViewText(R.id.notif_status_text, currentNotificationStatus)
            setInt(
                R.id.notif_ptt_circle_btn,
                "setBackgroundResource",
                if (isNotificationTransmitting) R.drawable.bg_notif_ptt_live else R.drawable.bg_notif_ptt_idle
            )
            setImageViewResource(
                R.id.notif_ptt_circle_btn,
                if (isNotificationTransmitting) R.drawable.ic_notif_stop_white else R.drawable.ic_notif_mic_dark
            )
            setContentDescription(R.id.notif_ptt_circle_btn, pttLabel)
            setOnClickPendingIntent(R.id.notif_ptt_circle_btn, pttPending)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_walkie)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(customViews)
            .setCustomBigContentView(customViews)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopNotificationPttIfActive()
        listenerJob?.cancel()
        speakerClearJob?.cancel()
        pttTimerJob?.cancel()
        audioEngine.release()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "WalkieTalkieService"
        private const val CHANNEL_ID = "shwedagon_ptt_channel"
        private const val NOTIFICATION_ID = 4401

        const val ACTION_START = "com.example.action.START_WALKIE"
        const val ACTION_REFRESH = "com.example.action.REFRESH_WALKIE"
        const val ACTION_TOGGLE_PTT = "com.example.action.TOGGLE_PTT"
        const val ACTION_STOP_SERVICE = "com.example.action.STOP_WALKIE"

        fun startOrRefresh(context: Context) {
            val intent = Intent(context, WalkieTalkieService::class.java).apply {
                action = ACTION_REFRESH
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { e ->
                Log.w(TAG, "Could not start foreground service: ${e.message}")
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, WalkieTalkieService::class.java))
            }.onFailure { e ->
                Log.w(TAG, "Could not stop service: ${e.message}")
            }
        }
    }
}

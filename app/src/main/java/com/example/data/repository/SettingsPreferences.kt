package com.example.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.audio.AudioSettingsSnapshot
import com.example.data.model.PresenceStatus
import com.example.data.model.PttMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.walkieDataStore by preferencesDataStore(name = "shwedagon_ptt_prefs")

data class LocalWalkiePrefs(
    val presenceStatus: PresenceStatus = PresenceStatus.ONLINE,
    val pttMode: PttMode = PttMode.HOLD,
    val playbackAuto: Boolean = true,
    val playbackGain: Float = 1.5f,
    val recordingAuto: Boolean = true,
    val recordingGain: Float = 1.5f,
    val noiseReduction: Boolean = true,
    val activeChannelId: String = "",
    val activeChannelName: String = ""
) {
    fun toAudioSettings(): AudioSettingsSnapshot = AudioSettingsSnapshot(
        playbackAuto = playbackAuto,
        playbackGain = playbackGain,
        recordingAuto = recordingAuto,
        recordingGain = recordingGain,
        noiseReduction = noiseReduction
    )
}

class SettingsPreferences(context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val PRESENCE = stringPreferencesKey("presence_status")
        val PTT_MODE = stringPreferencesKey("ptt_mode")
        val PLAYBACK_AUTO = booleanPreferencesKey("playback_auto")
        val PLAYBACK_GAIN = floatPreferencesKey("playback_gain")
        val RECORDING_AUTO = booleanPreferencesKey("recording_auto")
        val RECORDING_GAIN = floatPreferencesKey("recording_gain")
        val NOISE_REDUCTION = booleanPreferencesKey("noise_reduction")
        val ACTIVE_CHANNEL_ID = stringPreferencesKey("active_channel_id")
        val ACTIVE_CHANNEL_NAME = stringPreferencesKey("active_channel_name")
    }

    val prefsFlow: Flow<LocalWalkiePrefs> = appContext.walkieDataStore.data.map { prefs ->
        LocalWalkiePrefs(
            presenceStatus = PresenceStatus.fromRaw(prefs[Keys.PRESENCE]),
            pttMode = PttMode.fromRaw(prefs[Keys.PTT_MODE]),
            playbackAuto = prefs[Keys.PLAYBACK_AUTO] ?: true,
            playbackGain = prefs[Keys.PLAYBACK_GAIN] ?: 1.5f,
            recordingAuto = prefs[Keys.RECORDING_AUTO] ?: true,
            recordingGain = prefs[Keys.RECORDING_GAIN] ?: 1.5f,
            noiseReduction = prefs[Keys.NOISE_REDUCTION] ?: true,
            activeChannelId = prefs[Keys.ACTIVE_CHANNEL_ID] ?: "",
            activeChannelName = prefs[Keys.ACTIVE_CHANNEL_NAME] ?: ""
        )
    }

    suspend fun saveAudioAndPtt(
        pttMode: PttMode,
        playbackAuto: Boolean,
        playbackGain: Float,
        recordingAuto: Boolean,
        recordingGain: Float,
        noiseReduction: Boolean
    ) {
        appContext.walkieDataStore.edit { prefs ->
            prefs[Keys.PTT_MODE] = pttMode.value
            prefs[Keys.PLAYBACK_AUTO] = playbackAuto
            prefs[Keys.PLAYBACK_GAIN] = playbackGain
            prefs[Keys.RECORDING_AUTO] = recordingAuto
            prefs[Keys.RECORDING_GAIN] = recordingGain
            prefs[Keys.NOISE_REDUCTION] = noiseReduction
        }
    }

    suspend fun savePresence(status: PresenceStatus) {
        appContext.walkieDataStore.edit { prefs ->
            prefs[Keys.PRESENCE] = status.value
        }
    }

    suspend fun saveActiveChannel(channelId: String, channelName: String) {
        appContext.walkieDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_CHANNEL_ID] = channelId
            prefs[Keys.ACTIVE_CHANNEL_NAME] = channelName
        }
    }
}

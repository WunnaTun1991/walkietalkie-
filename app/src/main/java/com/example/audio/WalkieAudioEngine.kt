package com.example.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

data class AudioSettingsSnapshot(
    val playbackAuto: Boolean = true,
    val playbackGain: Float = 1.5f,
    val recordingAuto: Boolean = true,
    val recordingGain: Float = 1.5f,
    val noiseReduction: Boolean = true
)

class WalkieAudioEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isRecording = AtomicBoolean(false)
    private var recordJob: Job? = null

    private var audioTrack: AudioTrack? = null
    private val playLock = Any()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    private val _speakerLevel = MutableStateFlow(0f)
    val speakerLevel: StateFlow<Float> = _speakerLevel.asStateFlow()

    @Volatile
    var currentSettings: AudioSettingsSnapshot = AudioSettingsSnapshot()

    @SuppressLint("MissingPermission")
    fun startRecording(
        onChunkReady: suspend (sequence: Long, audioBase64: String, isFinal: Boolean) -> Unit,
        onRecordingComplete: suspend (fullAudioBase64: String, durationMs: Long) -> Unit,
        onError: (String) -> Unit
    ) {
        if (isRecording.getAndSet(true)) return

        recordJob = scope.launch {
            val minBuf = AudioRecord.getMinBufferSize(
                AudioCodec.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            var recorder: AudioRecord? = null
            var noiseSuppressor: NoiseSuppressor? = null
            var echoCanceler: AcousticEchoCanceler? = null
            var agc: AutomaticGainControl? = null

            val allMuLaw = ByteArrayOutputStream()
            val chunkBuffer = ShortArray(4800) // 600ms at 8kHz
            var chunkPos = 0
            var sequence = 0L
            val startTimeMs = System.currentTimeMillis()
            val filterState = FloatArray(2)

            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    AudioCodec.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder.release()
                    recorder = AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        AudioCodec.SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                }
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    onError("Microphone initialization failed")
                    return@launch
                }

                val sessionId = recorder.audioSessionId
                val settingsSnapshot = currentSettings
                if (settingsSnapshot.noiseReduction && NoiseSuppressor.isAvailable()) {
                    noiseSuppressor = runCatching {
                        NoiseSuppressor.create(sessionId)?.apply { enabled = true }
                    }.getOrNull()
                }
                if (AcousticEchoCanceler.isAvailable()) {
                    echoCanceler = runCatching {
                        AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
                    }.getOrNull()
                }
                if (settingsSnapshot.recordingAuto && AutomaticGainControl.isAvailable()) {
                    agc = runCatching {
                        AutomaticGainControl.create(sessionId)?.apply { enabled = true }
                    }.getOrNull()
                }

                // Play subtle TX chirp
                playPcmDirect(AudioCodec.generateBeepPcm(1080.0, 55, 0.16f))

                recorder.startRecording()
                val readBuf = ShortArray(800) // 100ms frames

                while (isActive && isRecording.get()) {
                    val read = recorder.read(readBuf, 0, readBuf.size)
                    if (read > 0) {
                        val settings = currentSettings
                        if (settings.noiseReduction) {
                            AudioCodec.applyNoiseReduction(readBuf, read, filterState)
                        }
                        val vu = AudioCodec.applyGain(
                            readBuf,
                            read,
                            settings.recordingAuto,
                            settings.recordingGain
                        )
                        _micLevel.value = vu

                        var offset = 0
                        while (offset < read) {
                            val space = chunkBuffer.size - chunkPos
                            val copyCount = minOf(space, read - offset)
                            System.arraycopy(readBuf, offset, chunkBuffer, chunkPos, copyCount)
                            chunkPos += copyCount
                            offset += copyCount

                            if (chunkPos >= chunkBuffer.size) {
                                val encoded = AudioCodec.pcm16ToMuLaw(chunkBuffer, chunkPos)
                                allMuLaw.write(encoded)
                                val b64 = Base64.encodeToString(encoded, Base64.NO_WRAP)
                                val seq = sequence++
                                launch { onChunkReady(seq, b64, false) }
                                chunkPos = 0
                            }
                        }
                    }
                }

                // Flush remaining tail audio as final packet
                val tailEncoded = if (chunkPos > 0) {
                    val enc = AudioCodec.pcm16ToMuLaw(chunkBuffer, chunkPos)
                    allMuLaw.write(enc)
                    Base64.encodeToString(enc, Base64.NO_WRAP)
                } else {
                    ""
                }
                onChunkReady(sequence, tailEncoded, true)

                val durationMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(300L)
                val fullBytes = allMuLaw.toByteArray()
                if (fullBytes.isNotEmpty()) {
                    // Cap stored chat voice replay clip cleanly under 240KB
                    val clipped = if (fullBytes.size > 240_000) fullBytes.copyOf(240_000) else fullBytes
                    val fullB64 = Base64.encodeToString(clipped, Base64.NO_WRAP)
                    onRecordingComplete(fullB64, durationMs)
                }
                playPcmDirect(AudioCodec.generateBeepPcm(780.0, 75, 0.16f))
            } catch (e: Exception) {
                Log.e(TAG, "Recording error", e)
                onError(e.localizedMessage ?: "Microphone recording failed")
            } finally {
                _micLevel.value = 0f
                isRecording.set(false)
                runCatching { noiseSuppressor?.release() }
                runCatching { echoCanceler?.release() }
                runCatching { agc?.release() }
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
            }
        }
    }

    fun stopRecording() {
        isRecording.set(false)
    }

    fun playIncomingPacket(audioBase64: String, playStartChirp: Boolean, playRogerBeep: Boolean) {
        scope.launch {
            try {
                if (playStartChirp) {
                    playPcmDirect(AudioCodec.generateBeepPcm(1220.0, 50, 0.20f))
                }
                if (audioBase64.isNotBlank()) {
                    val mulaw = Base64.decode(audioBase64, Base64.DEFAULT)
                    val pcm = AudioCodec.muLawToPcm16(mulaw)
                    val settings = currentSettings
                    val vu = AudioCodec.applyGain(
                        pcm,
                        pcm.size,
                        settings.playbackAuto,
                        settings.playbackGain
                    )
                    _speakerLevel.value = vu
                    playPcmDirect(pcm)
                    _speakerLevel.value = 0f
                }
                if (playRogerBeep) {
                    playPcmDirect(AudioCodec.generateBeepPcm(880.0, 65, 0.18f))
                    playPcmDirect(AudioCodec.generateBeepPcm(660.0, 65, 0.15f))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Playback error: ${e.message}")
                _speakerLevel.value = 0f
            }
        }
    }

    private fun playPcmDirect(pcm: ShortArray) {
        if (pcm.isEmpty()) return
        synchronized(playLock) {
            val track = ensureAudioTrack() ?: return
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                track.play()
            }
            track.write(pcm, 0, pcm.size)
        }
    }

    private fun ensureAudioTrack(): AudioTrack? {
        val existing = audioTrack
        if (existing != null && existing.state == AudioTrack.STATE_INITIALIZED) {
            return existing
        }
        val minBuf = AudioTrack.getMinBufferSize(
            AudioCodec.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(AudioCodec.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 3)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        return if (track.state == AudioTrack.STATE_INITIALIZED) {
            audioTrack = track
            track
        } else {
            runCatching { track.release() }
            null
        }
    }

    fun release() {
        stopRecording()
        recordJob?.cancel()
        synchronized(playLock) {
            runCatching { audioTrack?.stop() }
            runCatching { audioTrack?.release() }
            audioTrack = null
        }
    }

    companion object {
        private const val TAG = "WalkieAudioEngine"
    }
}

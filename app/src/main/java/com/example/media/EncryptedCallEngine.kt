package com.example.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ActiveCallStatus {
    IDLE, WAITING_PEER, INCOMING_RINGING, CONNECTED, SELF_TEST_ACTIVE, ENDED
}

data class ActiveCallSession(
    val peerKeyId: String = "",
    val peerName: String = "",
    val peerAvatarEncPath: String? = null,
    val isVideo: Boolean = false,
    val isSelf: Boolean = false,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isCameraEnabled: Boolean = true,
    val useFrontCamera: Boolean = true,
    val status: ActiveCallStatus = ActiveCallStatus.IDLE,
    val elapsedSeconds: Long = 0L,
    val startedAt: Long = 0L
)

class EncryptedCallEngine(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val _session = MutableStateFlow<ActiveCallSession?>(null)
    val session: StateFlow<ActiveCallSession?> = _session.asStateFlow()

    private var timerJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var audioLoopJob: Job? = null

    fun startOutgoingCall(
        peerKeyId: String,
        peerName: String,
        peerAvatarEncPath: String?,
        isVideo: Boolean,
        isSelf: Boolean
    ) {
        stopAudioPipeline()
        val initialStatus = if (isSelf) ActiveCallStatus.SELF_TEST_ACTIVE else ActiveCallStatus.WAITING_PEER
        _session.value = ActiveCallSession(
            peerKeyId = peerKeyId,
            peerName = peerName,
            peerAvatarEncPath = peerAvatarEncPath,
            isVideo = isVideo,
            isSelf = isSelf,
            isSpeakerOn = isVideo,
            isCameraEnabled = isVideo,
            status = initialStatus,
            elapsedSeconds = 0L,
            startedAt = System.currentTimeMillis()
        )
        applySpeakerRouting(isVideo)
        startTimer()
    }

    fun showIncomingCall(
        peerKeyId: String,
        peerName: String,
        peerAvatarEncPath: String?,
        isVideo: Boolean
    ) {
        _session.value = ActiveCallSession(
            peerKeyId = peerKeyId,
            peerName = peerName,
            peerAvatarEncPath = peerAvatarEncPath,
            isVideo = isVideo,
            status = ActiveCallStatus.INCOMING_RINGING,
            startedAt = System.currentTimeMillis()
        )
    }

    fun markConnected() {
        val current = _session.value ?: return
        _session.value = current.copy(status = ActiveCallStatus.CONNECTED, elapsedSeconds = 0L)
        startTimer()
    }

    fun toggleMute() {
        val current = _session.value ?: return
        _session.value = current.copy(isMuted = !current.isMuted)
    }

    fun toggleSpeaker() {
        val current = _session.value ?: return
        val next = !current.isSpeakerOn
        _session.value = current.copy(isSpeakerOn = next)
        applySpeakerRouting(next)
    }

    fun toggleCamera() {
        val current = _session.value ?: return
        _session.value = current.copy(isCameraEnabled = !current.isCameraEnabled)
    }

    fun flipCamera() {
        val current = _session.value ?: return
        _session.value = current.copy(useFrontCamera = !current.useFrontCamera)
    }

    fun startEncryptedAudioLoop(
        hasMicPermission: Boolean,
        onEncodedFrame: suspend (ByteArray) -> Unit
    ) {
        if (!hasMicPermission || audioLoopJob != null) return
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1024)
        audioLoopJob = scope.launch {
            runCatching {
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
                audioRecord = rec
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .build()
                audioTrack = track
                rec.startRecording()
                track.play()
                val buf = ByteArray(1024)
                while (isActive) {
                    val read = rec.read(buf, 0, buf.size)
                    if (read > 0 && _session.value?.isMuted == false) {
                        onEncodedFrame(buf.copyOf(read))
                    }
                }
            }
        }
    }

    fun playIncomingPcmFrame(pcmBytes: ByteArray) {
        runCatching {
            audioTrack?.write(pcmBytes, 0, pcmBytes.size)
        }
    }

    fun endCall(): ActiveCallSession? {
        val ended = _session.value
        timerJob?.cancel()
        timerJob = null
        stopAudioPipeline()
        applySpeakerRouting(false)
        _session.value = null
        return ended
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val cur = _session.value ?: break
                if (cur.status == ActiveCallStatus.CONNECTED || cur.status == ActiveCallStatus.SELF_TEST_ACTIVE) {
                    _session.value = cur.copy(elapsedSeconds = cur.elapsedSeconds + 1L)
                }
            }
        }
    }

    private fun stopAudioPipeline() {
        audioLoopJob?.cancel()
        audioLoopJob = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
    }

    @Suppress("DEPRECATION")
    private fun applySpeakerRouting(enabled: Boolean) {
        runCatching {
            audioManager?.mode = if (enabled) AudioManager.MODE_IN_COMMUNICATION else AudioManager.MODE_NORMAL
            audioManager?.isSpeakerphoneOn = enabled
        }
    }
}

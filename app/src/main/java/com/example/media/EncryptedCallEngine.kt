package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

    private val _remoteVideoFrame = MutableStateFlow<Bitmap?>(null)
    val remoteVideoFrame: StateFlow<Bitmap?> = _remoteVideoFrame.asStateFlow()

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
        _remoteVideoFrame.value = null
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

    @Synchronized
    private fun ensureAudioTrackStarted(): AudioTrack? {
        audioTrack?.let { existing ->
            if (existing.state == AudioTrack.STATE_INITIALIZED) return existing
        }
        val sampleRate = 16000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)
        return runCatching {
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
                .setBufferSizeInBytes(minBuf * 2)
                .build()
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                runCatching { track.release() }
                null
            } else {
                audioTrack = track
                track.play()
                track
            }
        }.getOrNull()
    }

    fun startEncryptedAudioLoop(
        hasMicPermission: Boolean,
        onEncodedFrame: suspend (ByteArray) -> Unit
    ) {
        ensureAudioTrackStarted()
        if (!hasMicPermission || audioLoopJob?.isActive == true) return
        val sampleRate = 16000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)
        audioLoopJob = scope.launch {
            runCatching {
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
                if (rec.state != AudioRecord.STATE_INITIALIZED) {
                    runCatching { rec.release() }
                    return@launch
                }
                audioRecord = rec
                rec.startRecording()
                val buf = ByteArray(2048)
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
            val track = ensureAudioTrackStarted() ?: return
            track.write(pcmBytes, 0, pcmBytes.size)
        }
    }

    fun updateRemoteVideoFrame(jpegBytes: ByteArray) {
        if (_session.value == null || jpegBytes.isEmpty()) return
        scope.launch {
            val bmp = runCatching {
                BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
            }.getOrNull() ?: return@launch
            if (_session.value != null) {
                _remoteVideoFrame.value = bmp
            } else {
                bmp.recycle()
            }
        }
    }

    fun endCall(): ActiveCallSession? {
        val ended = _session.value
        timerJob?.cancel()
        timerJob = null
        stopAudioPipeline()
        applySpeakerRouting(false)
        _remoteVideoFrame.value = null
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

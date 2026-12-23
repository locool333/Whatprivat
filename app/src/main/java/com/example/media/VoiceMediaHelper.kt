package com.example.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
import com.example.R
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.min

data class VoiceRecordingState(
    val isRecording: Boolean = false,
    val elapsedMs: Long = 0L,
    val amplitudes: List<Float> = emptyList()
)

data class VoicePlaybackState(
    val playingMessageId: String? = null,
    val isPlaying: Boolean = false,
    val progress: Float = 0f,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f
)

data class RecordedVoiceResult(
    val file: File,
    val durationMs: Long,
    val waveform: List<Float>
)

class VoiceMediaHelper(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var recordStartTime = 0L
    private var recordTickerJob: Job? = null
    private val rawSamples = mutableListOf<Float>()

    private var player: MediaPlayer? = null
    private var prepareJob: Job? = null
    private var playTickerJob: Job? = null
    private var playbackSessionId: Long = 0L
    private var audioFocusRequest: AudioFocusRequest? = null

    private val _recordingState = MutableStateFlow(VoiceRecordingState())
    val recordingState: StateFlow<VoiceRecordingState> = _recordingState.asStateFlow()

    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    fun clearVoiceError() {
        _voiceError.value = null
    }

    fun reportError(message: String) {
        _voiceError.value = message
    }

    fun startRecording(outputFile: File): Boolean {
        stopRecording(cancel = true)
        outputFile.parentFile?.mkdirs()

        val profiles = listOf(
            44100 to 96000,
            16000 to 32000
        )

        for ((sampleRate, bitRate) in profiles) {
            var candidate: MediaRecorder? = null
            val started = runCatching {
                val activeRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(context)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                candidate = activeRecorder
                activeRecorder.apply {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    setAudioEncodingBitRate(bitRate)
                    setAudioSamplingRate(sampleRate)
                    setOutputFile(outputFile.absolutePath)
                    prepare()
                    start()
                }
                true
            }.getOrElse {
                runCatching { candidate?.reset() }
                runCatching { candidate?.release() }
                false
            }

            val activeRecorder = candidate
            if (started && activeRecorder != null) {
                recorder = activeRecorder
                recordingFile = outputFile
                recordStartTime = System.currentTimeMillis()
                rawSamples.clear()
                _recordingState.value = VoiceRecordingState(isRecording = true, elapsedMs = 0L, amplitudes = emptyList())
                recordTickerJob = scope.launch {
                    while (isActive) {
                        val amp = runCatching { activeRecorder.maxAmplitude }.getOrDefault(0)
                        val norm = min(1f, (amp / 14000f).coerceAtLeast(0.08f))
                        rawSamples.add(norm)
                        val tail = if (rawSamples.size > 36) rawSamples.takeLast(36) else rawSamples.toList()
                        _recordingState.value = VoiceRecordingState(
                            isRecording = true,
                            elapsedMs = System.currentTimeMillis() - recordStartTime,
                            amplitudes = tail
                        )
                        delay(80L)
                    }
                }
                return true
            }
        }

        outputFile.delete()
        _voiceError.value = context.getString(R.string.voice_record_error)
        return false
    }

    fun stopRecording(cancel: Boolean): RecordedVoiceResult? {
        recordTickerJob?.cancel()
        recordTickerJob = null
        val file = recordingFile
        val duration = (System.currentTimeMillis() - recordStartTime).coerceAtLeast(0L)
        val samplesCopy = downsampleWaveform(rawSamples.toList(), 28)
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        recordingFile = null
        rawSamples.clear()
        _recordingState.value = VoiceRecordingState()

        if (cancel || file == null || !file.exists() || file.length() == 0L || duration < 400L) {
            if (!cancel && file != null) {
                _voiceError.value = context.getString(R.string.voice_too_short)
            }
            file?.delete()
            return null
        }
        return RecordedVoiceResult(
            file = file,
            durationMs = duration,
            waveform = samplesCopy
        )
    }

    fun togglePlay(messageId: String, audioFile: File) {
        val current = _playbackState.value
        val activePlayer = player
        if (current.playingMessageId == messageId && activePlayer != null) {
            if (current.isPlaying) {
                runCatching { activePlayer.pause() }
                playTickerJob?.cancel()
                _playbackState.value = current.copy(isPlaying = false)
            } else {
                val resumed = runCatching {
                    activePlayer.start()
                    if (current.speed != 1f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        runCatching { activePlayer.playbackParams = PlaybackParams().setSpeed(current.speed) }
                    }
                    true
                }.getOrDefault(false)
                if (resumed) {
                    _playbackState.value = current.copy(isPlaying = true)
                    startPlayTicker(messageId, activePlayer)
                } else {
                    stopPlayback()
                    startFreshPlayback(messageId, audioFile)
                }
            }
            return
        }

        startFreshPlayback(messageId, audioFile)
    }

    private fun startFreshPlayback(messageId: String, audioFile: File) {
        if (!audioFile.exists() || audioFile.length() == 0L) {
            _voiceError.value = context.getString(R.string.voice_file_unavailable)
            return
        }

        stopPlayback()
        val sessionId = ++playbackSessionId
        val targetSpeed = _playbackState.value.speed

        prepareJob = scope.launch {
            var mp: MediaPlayer? = null
            try {
                requestAudioFocus()
                mp = MediaPlayer()
                val createdMp = mp
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()

                withContext(Dispatchers.IO) {
                    createdMp.setAudioAttributes(attrs)
                    val fdLoaded = runCatching {
                        FileInputStream(audioFile).use { fis ->
                            createdMp.setDataSource(fis.fd)
                        }
                        true
                    }.getOrDefault(false)
                    if (!fdLoaded) {
                        createdMp.setDataSource(audioFile.absolutePath)
                    }
                    createdMp.prepare()
                }

                if (!isActive || sessionId != playbackSessionId) {
                    runCatching { createdMp.release() }
                    return@launch
                }

                createdMp.setVolume(1.0f, 1.0f)
                createdMp.setOnCompletionListener {
                    if (player === createdMp) {
                        stopPlayback()
                    }
                }
                createdMp.setOnErrorListener { _, _, _ ->
                    if (player === createdMp) {
                        stopPlayback()
                        _voiceError.value = context.getString(R.string.voice_playback_error)
                    }
                    true
                }

                player = createdMp
                createdMp.start()
                if (targetSpeed != 1f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    runCatching {
                        createdMp.playbackParams = PlaybackParams().setSpeed(targetSpeed)
                    }
                }

                val durationMs = runCatching { createdMp.duration.toLong() }.getOrDefault(1L).coerceAtLeast(1L)
                _playbackState.value = VoicePlaybackState(
                    playingMessageId = messageId,
                    isPlaying = true,
                    progress = 0f,
                    positionMs = 0L,
                    durationMs = durationMs,
                    speed = targetSpeed
                )
                startPlayTicker(messageId, createdMp)
            } catch (ce: CancellationException) {
                runCatching { mp?.release() }
                throw ce
            } catch (_: Exception) {
                runCatching { mp?.release() }
                if (sessionId == playbackSessionId) {
                    stopPlayback()
                    _voiceError.value = context.getString(R.string.voice_playback_error)
                }
            }
        }
    }

    fun cycleSpeed() {
        val next = when (_playbackState.value.speed) {
            1f -> 1.5f
            1.5f -> 2f
            else -> 1f
        }
        _playbackState.value = _playbackState.value.copy(speed = next)
        runCatching {
            val mp = player
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && mp != null && mp.isPlaying) {
                mp.playbackParams = PlaybackParams().setSpeed(next)
            }
        }
    }

    fun seekTo(messageId: String, fraction: Float) {
        val mp = player ?: return
        if (_playbackState.value.playingMessageId != messageId) return
        val clamped = fraction.coerceIn(0f, 1f)
        val dur = runCatching { mp.duration }.getOrDefault(0).coerceAtLeast(1)
        val pos = (dur * clamped).toInt()
        runCatching { mp.seekTo(pos) }
        _playbackState.value = _playbackState.value.copy(
            progress = clamped,
            positionMs = pos.toLong()
        )
    }

    fun stopPlayback() {
        playbackSessionId++
        prepareJob?.cancel()
        prepareJob = null
        playTickerJob?.cancel()
        playTickerJob = null
        val oldPlayer = player
        player = null
        runCatching { oldPlayer?.stop() }
        runCatching { oldPlayer?.release() }
        abandonAudioFocus()
        _playbackState.value = VoicePlaybackState(speed = _playbackState.value.speed)
    }

    private fun startPlayTicker(messageId: String, expectedPlayer: MediaPlayer) {
        playTickerJob?.cancel()
        playTickerJob = scope.launch {
            var seenPlaying = false
            var consecutivePaused = 0
            while (isActive && player === expectedPlayer) {
                val dur = runCatching { expectedPlayer.duration.toLong() }.getOrDefault(1L).coerceAtLeast(1L)
                val pos = runCatching { expectedPlayer.currentPosition.toLong() }.getOrDefault(0L).coerceAtLeast(0L)
                val playing = runCatching { expectedPlayer.isPlaying }.getOrDefault(false)
                if (playing) {
                    seenPlaying = true
                    consecutivePaused = 0
                } else if (seenPlaying) {
                    consecutivePaused++
                }
                _playbackState.value = _playbackState.value.copy(
                    playingMessageId = messageId,
                    isPlaying = playing || !seenPlaying,
                    positionMs = pos,
                    durationMs = dur,
                    progress = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                )
                if (seenPlaying && !playing && consecutivePaused >= 4) {
                    if (pos >= dur - 250L) {
                        stopPlayback()
                    } else {
                        _playbackState.value = _playbackState.value.copy(isPlaying = false)
                    }
                    break
                }
                delay(60L)
            }
        }
    }

    private fun requestAudioFocus() {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }
    }

    private fun abandonAudioFocus() {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }

    private fun downsampleWaveform(samples: List<Float>, targetCount: Int): List<Float> {
        if (samples.isEmpty()) return List(targetCount) { 0.25f }
        if (samples.size <= targetCount) {
            return List(targetCount) { i ->
                val idx = (i.toFloat() / targetCount * samples.size).toInt().coerceIn(0, samples.lastIndex)
                samples[idx]
            }
        }
        val chunkSize = samples.size.toFloat() / targetCount
        return List(targetCount) { i ->
            val start = (i * chunkSize).toInt()
            val end = ((i + 1) * chunkSize).toInt().coerceAtMost(samples.size)
            if (start >= end) 0.2f else samples.subList(start, end).maxOrNull() ?: 0.2f
        }
    }
}

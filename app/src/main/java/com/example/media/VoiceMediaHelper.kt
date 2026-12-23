package com.example.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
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
import java.io.File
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var recordStartTime = 0L
    private var recordTickerJob: Job? = null
    private val rawSamples = mutableListOf<Float>()

    private var player: MediaPlayer? = null
    private var playTickerJob: Job? = null

    private val _recordingState = MutableStateFlow(VoiceRecordingState())
    val recordingState: StateFlow<VoiceRecordingState> = _recordingState.asStateFlow()

    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    fun startRecording(outputFile: File): Boolean {
        stopRecording(cancel = true)
        return runCatching {
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(64000)
                setAudioSamplingRate(32000)
                setOutputFile(outputFile.absolutePath)
                prepare()
                start()
            }
            recorder = rec
            recordingFile = outputFile
            recordStartTime = System.currentTimeMillis()
            rawSamples.clear()
            _recordingState.value = VoiceRecordingState(isRecording = true, elapsedMs = 0L, amplitudes = emptyList())
            recordTickerJob = scope.launch {
                while (isActive) {
                    val amp = runCatching { rec.maxAmplitude }.getOrDefault(0)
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
            true
        }.getOrElse {
            stopRecording(cancel = true)
            false
        }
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

        if (cancel || file == null || !file.exists() || duration < 400L) {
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
        if (current.playingMessageId == messageId && player != null) {
            if (current.isPlaying) {
                runCatching { player?.pause() }
                playTickerJob?.cancel()
                _playbackState.value = current.copy(isPlaying = false)
            } else {
                runCatching { player?.start() }
                startPlayTicker(messageId)
            }
            return
        }

        stopPlayback()
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(audioFile.absolutePath)
                prepare()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    playbackParams = PlaybackParams().setSpeed(_playbackState.value.speed)
                }
                setOnCompletionListener {
                    stopPlayback()
                }
                start()
            }
            player = mp
            _playbackState.value = VoicePlaybackState(
                playingMessageId = messageId,
                isPlaying = true,
                progress = 0f,
                positionMs = 0L,
                durationMs = mp.duration.toLong().coerceAtLeast(1L),
                speed = current.speed
            )
            startPlayTicker(messageId)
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && player?.isPlaying == true) {
                player?.playbackParams = PlaybackParams().setSpeed(next)
            }
        }
    }

    fun seekTo(messageId: String, fraction: Float) {
        val mp = player ?: return
        if (_playbackState.value.playingMessageId != messageId) return
        val clamped = fraction.coerceIn(0f, 1f)
        val pos = (mp.duration * clamped).toInt()
        runCatching { mp.seekTo(pos) }
        _playbackState.value = _playbackState.value.copy(
            progress = clamped,
            positionMs = pos.toLong()
        )
    }

    fun stopPlayback() {
        playTickerJob?.cancel()
        playTickerJob = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        _playbackState.value = VoicePlaybackState(speed = _playbackState.value.speed)
    }

    private fun startPlayTicker(messageId: String) {
        playTickerJob?.cancel()
        playTickerJob = scope.launch {
            while (isActive) {
                val mp = player ?: break
                val dur = mp.duration.toLong().coerceAtLeast(1L)
                val pos = mp.currentPosition.toLong().coerceAtLeast(0L)
                _playbackState.value = _playbackState.value.copy(
                    playingMessageId = messageId,
                    isPlaying = mp.isPlaying,
                    positionMs = pos,
                    durationMs = dur,
                    progress = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                )
                if (!mp.isPlaying) break
                delay(60L)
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

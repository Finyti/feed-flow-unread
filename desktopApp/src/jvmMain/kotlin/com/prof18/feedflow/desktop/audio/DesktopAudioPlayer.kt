package com.prof18.feedflow.desktop.audio

import com.prof18.feedflow.core.model.AudioPlaybackSpeedLimits
import com.prof18.feedflow.core.model.ReaderModeData
import com.prof18.feedflow.core.utils.DispatcherProvider
import com.prof18.feedflow.shared.data.SettingsRepository
import com.prof18.feedflow.shared.domain.audio.AudioPlaybackPositionRepository
import com.prof18.feedflow.shared.domain.tts.NeuralTtsTextNormalizer
import com.prof18.feedflow.shared.domain.tts.PcmWavWriter
import com.prof18.feedflow.shared.domain.tts.ReaderSpeechText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.Locale
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import kotlin.math.abs
import kotlin.math.roundToLong

data class DesktopAudioPlaybackState(
    val articleId: String? = null,
    val playbackId: String? = null,
    val title: String? = null,
    val isPlaying: Boolean = false,
    val isPreparingSpeech: Boolean = false,
    val preparedSegments: Int = 0,
    val totalSegments: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = AudioPlaybackSpeedLimits.DEFAULT,
    val failed: Boolean = false,
    val errorMessage: String? = null,
    val needsPackDownload: Boolean = false,
) {
    val isVisible: Boolean
        get() = articleId != null || failed || needsPackDownload

    val canSeek: Boolean
        get() = durationMs > 0L && !failed && !needsPackDownload
}

class DesktopAudioPlayer(
    private val ttsEngine: DesktopPhononTtsEngine,
    private val speechText: ReaderSpeechText,
    private val settingsRepository: SettingsRepository,
    private val positions: AudioPlaybackPositionRepository,
    dispatcherProvider: DispatcherProvider,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)
    private val mutableState = MutableStateFlow(
        DesktopAudioPlaybackState(playbackSpeed = settingsRepository.getAudioPlaybackSpeed()),
    )
    val state: StateFlow<DesktopAudioPlaybackState> = mutableState.asStateFlow()

    private val bufferLock = Any()
    private val segmentBuffers = mutableListOf<FloatArray>()
    private var sampleRate: Int = DEFAULT_SAMPLE_RATE
    private var totalSamples: Long = 0L
    private var synthesisDone: Boolean = false

    @Volatile
    private var currentSampleIndex: Long = 0L

    @Volatile
    private var wantsPlayback: Boolean = false

    @Volatile
    private var currentSpeed: Float = settingsRepository.getAudioPlaybackSpeed()

    private var activeArticle: ReaderModeData? = null
    private var activeUntitledTitle: String = ""
    private var synthesisJob: Job? = null
    private var playbackJob: Job? = null
    private var previewJob: Job? = null

    init {
        scope.launch {
            settingsRepository.audioSettingsFlow.collect { audioSettings ->
                currentSpeed = audioSettings.playbackSpeed
                mutableState.update { it.copy(playbackSpeed = audioSettings.playbackSpeed) }
            }
        }
    }

    fun isSpeechFor(article: ReaderModeData): Boolean {
        val current = activeArticle ?: return false
        return current.id == article.id && current.title == article.title && current.content == article.content
    }

    fun playReaderSpeech(article: ReaderModeData, untitledTitle: String) {
        val title = article.title?.takeIf { it.isNotBlank() } ?: untitledTitle
        val playbackId = buildPlaybackId(article, ttsEngine.activeCacheIdentity())
        val currentState = mutableState.value

        if (currentState.playbackId == playbackId && !currentState.failed && !currentState.needsPackDownload) {
            togglePlayback()
            return
        }

        if (!ttsEngine.hasInstalledPack()) {
            stopJobs()
            activeArticle = article
            activeUntitledTitle = untitledTitle
            mutableState.value = DesktopAudioPlaybackState(
                articleId = article.id.id,
                playbackId = playbackId,
                title = title,
                playbackSpeed = currentSpeed,
                needsPackDownload = true,
            )
            return
        }

        startNewSpeech(article, title, untitledTitle, playbackId)
    }

    fun retry() {
        val article = activeArticle ?: return
        playReaderSpeech(article, activeUntitledTitle)
    }

    fun restartWithCurrentVoice() {
        val article = activeArticle ?: return
        val title = article.title?.takeIf { it.isNotBlank() } ?: activeUntitledTitle
        if (!ttsEngine.hasInstalledPack()) return
        val playbackId = buildPlaybackId(article, ttsEngine.activeCacheIdentity())
        startNewSpeech(article, title, activeUntitledTitle, playbackId)
    }

    fun togglePlayback() {
        val current = mutableState.value
        if (current.failed || current.needsPackDownload) {
            retry()
            return
        }
        wantsPlayback = !wantsPlayback
        mutableState.update { it.copy(isPlaying = wantsPlayback && (totalSamples > 0L || !synthesisDone)) }
        if (wantsPlayback) {
            ensurePlaybackLoopRunning()
        } else {
            saveCurrentPosition()
        }
    }

    fun seek(positionMs: Long) {
        val sr = sampleRate.coerceAtLeast(1)
        val clampedMs = positionMs.coerceIn(0L, mutableState.value.durationMs)
        currentSampleIndex = (clampedMs * sr) / MILLIS_PER_SECOND
        mutableState.update { it.copy(positionMs = clampedMs) }
        saveCurrentPosition()
    }

    fun skipBy(deltaMs: Long) {
        seek(mutableState.value.positionMs + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = AudioPlaybackSpeedLimits.clamp(speed)
        currentSpeed = clamped
        settingsRepository.setAudioPlaybackSpeed(clamped)
        mutableState.update { it.copy(playbackSpeed = clamped) }
    }

    fun playVoicePreview(sampleText: String, packId: String? = null, voiceId: String? = null) {
        previewJob?.cancel()
        previewJob = scope.launch {
            runCatching {
                val chunk = ttsEngine.synthesizeSegment(
                    text = sampleText,
                    packIdOverride = packId,
                    voiceIdOverride = voiceId,
                )
                val polished = polishChunk(
                    samples = chunk.samples,
                    sr = chunk.sampleRate,
                    ensureLeadingSilence = true,
                    appendPause = false,
                )
                val stretched = PcmTimeStretcher.stretch(polished, chunk.sampleRate, currentSpeed)
                playPcmBlocking(stretched, chunk.sampleRate)
            }
        }
    }

    fun close() {
        saveCurrentPosition()
        stopJobs()
        synchronized(bufferLock) {
            segmentBuffers.clear()
            totalSamples = 0L
            synthesisDone = false
        }
        activeArticle = null
        mutableState.value = DesktopAudioPlaybackState(playbackSpeed = currentSpeed)
    }

    private fun startNewSpeech(
        article: ReaderModeData,
        title: String,
        untitledTitle: String,
        playbackId: String,
    ) {
        saveCurrentPosition()
        stopJobs()
        synchronized(bufferLock) {
            segmentBuffers.clear()
            totalSamples = 0L
            synthesisDone = false
        }
        activeArticle = article
        activeUntitledTitle = untitledTitle
        currentSampleIndex = 0L
        wantsPlayback = true

        mutableState.value = DesktopAudioPlaybackState(
            articleId = article.id.id,
            playbackId = playbackId,
            title = title,
            isPlaying = false,
            isPreparingSpeech = true,
            preparedSegments = 0,
            totalSegments = 0,
            positionMs = 0L,
            durationMs = 0L,
            playbackSpeed = currentSpeed,
        )

        synthesisJob = scope.launch {
            try {
                val rawSegments = speechText.segments(article.title, article.content)
                val segments = NeuralTtsTextNormalizer.prepareSegments(
                    rawSegments = rawSegments,
                    maxChars = ttsEngine.recommendedSegmentMaxChars(),
                )
                check(segments.isNotEmpty()) { "No speakable text found in article" }
                mutableState.update { it.copy(totalSegments = segments.size) }

                var producedChunks = 0
                segments.forEachIndexed { index, segment ->
                    val chunk = ttsEngine.synthesizeSegment(
                        text = segment,
                        languageTag = article.languageTag,
                    )
                    if (chunk.samples.isNotEmpty()) {
                        val isFirstChunk = producedChunks == 0
                        val isLastSegment = index == segments.lastIndex
                        val polished = polishChunk(
                            samples = chunk.samples,
                            sr = chunk.sampleRate,
                            ensureLeadingSilence = isFirstChunk,
                            appendPause = !isLastSegment,
                        )
                        val newDurationMs = synchronized(bufferLock) {
                            if (isFirstChunk) {
                                sampleRate = chunk.sampleRate
                            }
                            segmentBuffers.add(polished)
                            totalSamples += polished.size
                            (totalSamples * MILLIS_PER_SECOND) / sampleRate
                        }
                        producedChunks++
                        mutableState.update {
                            it.copy(
                                preparedSegments = index + 1,
                                durationMs = newDurationMs,
                                isPreparingSpeech = index + 1 < segments.size,
                                isPlaying = wantsPlayback,
                            )
                        }
                        if (wantsPlayback) {
                            ensurePlaybackLoopRunning()
                        }
                    } else {
                        mutableState.update {
                            it.copy(
                                preparedSegments = index + 1,
                                isPreparingSpeech = index + 1 < segments.size,
                            )
                        }
                    }
                }
                check(producedChunks > 0) { "Neural TTS produced no audio for this article" }
                synchronized(bufferLock) {
                    synthesisDone = true
                }
                mutableState.update { it.copy(isPreparingSpeech = false, isPlaying = wantsPlayback) }
                if (wantsPlayback) {
                    ensurePlaybackLoopRunning()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                wantsPlayback = false
                mutableState.update {
                    it.copy(
                        isPlaying = false,
                        isPreparingSpeech = false,
                        failed = true,
                        errorMessage = error.message,
                    )
                }
            }
        }
    }

    private fun ensurePlaybackLoopRunning() {
        if (playbackJob?.isActive == true) return
        playbackJob = scope.launch {
            var line: SourceDataLine? = null
            var openedSampleRate = -1
            var prevTail: FloatArray? = null
            try {
                while (isActive) {
                    if (!wantsPlayback) {
                        line?.stop()
                        prevTail = null
                        delay(IDLE_POLL_MS)
                    } else {
                        val sr = sampleRate
                        if (line == null || openedSampleRate != sr) {
                            line?.close()
                            line = openLine(sr)
                            openedSampleRate = sr
                            prevTail = null
                        }
                        if (!line.isRunning) {
                            line.start()
                            val warmupSamples = ((sr.toLong() * SINK_WARMUP_MS) / MILLIS_PER_SECOND).toInt()
                            line.write(ByteArray(warmupSamples * 2), 0, warmupSamples * 2)
                        }

                        val sliceSamples = ((sr.toLong() * SLICE_MS) / MILLIS_PER_SECOND).toInt()
                        val rawSlice = readSlice(currentSampleIndex, sliceSamples)
                        if (rawSlice == null) {
                            prevTail = null
                            handleEmptySlice(line)
                        } else {
                            val speed = currentSpeed
                            val toPlay = if (abs(speed - 1.0f) < SPEED_UNITY_EPSILON) {
                                prevTail = null
                                rawSlice
                            } else {
                                val stretched = PcmTimeStretcher.stretch(rawSlice, sr, speed)
                                val crossfadeSamples = ((sr.toLong() * STRETCH_CROSSFADE_MS) / MILLIS_PER_SECOND)
                                    .toInt()
                                    .coerceAtMost(stretched.size / 4)
                                val blended = blendSliceStart(stretched, prevTail, crossfadeSamples)
                                prevTail = if (crossfadeSamples > 0 && stretched.size >= crossfadeSamples) {
                                    stretched.copyOfRange(stretched.size - crossfadeSamples, stretched.size)
                                } else {
                                    null
                                }
                                blended
                            }
                            val pcmBytes = PcmWavWriter.floatToPcm16(toPlay)
                            line.write(pcmBytes, 0, pcmBytes.size)

                            currentSampleIndex += rawSlice.size
                            val posMs = ((currentSampleIndex.toDouble() / sr) * MILLIS_PER_SECOND).roundToLong()
                            mutableState.update { state ->
                                state.copy(
                                    positionMs = posMs.coerceAtMost(state.durationMs),
                                    isPlaying = wantsPlayback,
                                )
                            }
                        }
                    }
                }
            } finally {
                runCatching {
                    line?.stop()
                    line?.flush()
                    line?.close()
                }
            }
        }
    }

    private fun blendSliceStart(current: FloatArray, prevTail: FloatArray?, fadeLen: Int): FloatArray {
        if (prevTail == null || fadeLen <= 0 || current.size < fadeLen || prevTail.size < fadeLen) {
            return current
        }
        val out = current.copyOf()
        for (i in 0 until fadeLen) {
            val alpha = i.toFloat() / fadeLen.toFloat()
            out[i] = prevTail[i] * (1f - alpha) + current[i] * alpha
        }
        return out
    }

    private suspend fun handleEmptySlice(line: SourceDataLine) {
        val finished = synchronized(bufferLock) {
            synthesisDone && currentSampleIndex >= totalSamples
        }
        if (finished) {
            line.drain()
            wantsPlayback = false
            currentSampleIndex = 0L
            mutableState.value.playbackId?.let { positions.savePosition(it, 0L) }
            mutableState.update { it.copy(isPlaying = false, positionMs = 0L) }
        } else {
            delay(BUFFER_WAIT_MS)
        }
    }

    private fun readSlice(startSample: Long, requestedLength: Int): FloatArray? = synchronized(bufferLock) {
        if (startSample >= totalSamples) return null
        val available = (totalSamples - startSample).coerceAtMost(requestedLength.toLong()).toInt()
        if (available <= 0) return null
        val result = FloatArray(available)
        var remaining = available
        var destPos = 0
        var offset = startSample
        var index = 0
        while (index < segmentBuffers.size && remaining > 0) {
            val segment = segmentBuffers[index]
            if (offset >= segment.size) {
                offset -= segment.size
            } else {
                val copyCount = minOf(remaining, segment.size - offset.toInt())
                System.arraycopy(segment, offset.toInt(), result, destPos, copyCount)
                destPos += copyCount
                remaining -= copyCount
                offset = 0L
            }
            index++
        }
        result
    }

    private fun polishChunk(
        samples: FloatArray,
        sr: Int,
        ensureLeadingSilence: Boolean,
        appendPause: Boolean,
    ): FloatArray {
        val leadingSamples = if (ensureLeadingSilence) {
            val minLeadSamples = ((sr.toLong() * MIN_INITIAL_LEAD_MS) / MILLIS_PER_SECOND).toInt()
            val existingLead = countLeadingSilence(samples)
            (minLeadSamples - existingLead).coerceAtLeast(0)
        } else {
            0
        }
        val fadeSamples = ((sr.toLong() * ANTI_CLICK_FADE_MS) / MILLIS_PER_SECOND)
            .toInt()
            .coerceAtMost(samples.size / 4)
        val pauseSamples = if (appendPause) {
            ((sr.toLong() * PARAGRAPH_PAUSE_MS) / MILLIS_PER_SECOND).toInt()
        } else {
            0
        }
        val output = FloatArray(leadingSamples + samples.size + pauseSamples)
        System.arraycopy(samples, 0, output, leadingSamples, samples.size)
        for (i in 0 until fadeSamples) {
            val gain = i.toFloat() / fadeSamples.toFloat()
            output[leadingSamples + i] *= gain
            output[leadingSamples + samples.size - 1 - i] *= gain
        }
        return output
    }

    private fun countLeadingSilence(samples: FloatArray): Int {
        var i = 0
        while (i < samples.size && abs(samples[i]) < SILENCE_AMPLITUDE_THRESHOLD) {
            i++
        }
        return i
    }

    private fun playPcmBlocking(samples: FloatArray, sr: Int) {
        val line = openLine(sr)
        try {
            line.start()
            val warmupSamples = ((sr.toLong() * SINK_WARMUP_MS) / MILLIS_PER_SECOND).toInt()
            line.write(ByteArray(warmupSamples * 2), 0, warmupSamples * 2)
            val pcm = PcmWavWriter.floatToPcm16(samples)
            line.write(pcm, 0, pcm.size)
            line.drain()
        } finally {
            line.stop()
            line.close()
        }
    }

    private fun openLine(sr: Int): SourceDataLine {
        val format = AudioFormat(sr.toFloat(), BITS_PER_SAMPLE, CHANNELS, true, false)
        val info = DataLine.Info(SourceDataLine::class.java, format)
        val line = AudioSystem.getLine(info) as SourceDataLine
        line.open(format)
        return line
    }

    private fun stopJobs() {
        wantsPlayback = false
        synthesisJob?.cancel()
        synthesisJob = null
        playbackJob?.cancel()
        playbackJob = null
    }

    private fun saveCurrentPosition() {
        val current = mutableState.value
        val playbackId = current.playbackId ?: return
        if (current.durationMs > 0L) {
            positions.savePosition(playbackId, current.positionMs)
        }
    }

    private fun buildPlaybackId(article: ReaderModeData, engineIdentity: String): String {
        val source = "desktop-speech-v1\u0000$engineIdentity\u0000${article.title.orEmpty()}\u0000${article.content}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
        return "speech:${article.id.id}:$digest"
    }

    private companion object {
        const val DEFAULT_SAMPLE_RATE = 24_000
        const val BITS_PER_SAMPLE = 16
        const val CHANNELS = 1
        const val MILLIS_PER_SECOND = 1_000L
        const val SLICE_MS = 600
        const val IDLE_POLL_MS = 50L
        const val BUFFER_WAIT_MS = 40L
        const val SPEED_UNITY_EPSILON = 0.01f
        const val SINK_WARMUP_MS = 400L
        const val MIN_INITIAL_LEAD_MS = 150L
        const val SILENCE_AMPLITUDE_THRESHOLD = 0.01f
        const val ANTI_CLICK_FADE_MS = 3L
        const val PARAGRAPH_PAUSE_MS = 260L
        const val STRETCH_CROSSFADE_MS = 8L
    }
}

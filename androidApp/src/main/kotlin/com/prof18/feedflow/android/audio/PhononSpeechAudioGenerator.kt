package com.prof18.feedflow.android.audio

import android.content.Context
import android.system.Os
import android.util.Log
import com.prof18.feedflow.core.model.TtsModelPack
import com.prof18.feedflow.core.model.TtsVoice
import com.prof18.feedflow.core.utils.DispatcherProvider
import com.prof18.feedflow.shared.data.SettingsRepository
import com.prof18.feedflow.shared.domain.tts.NeuralTtsTextNormalizer
import com.prof18.feedflow.shared.domain.tts.PcmWavWriter
import com.prof18.feedflow.shared.domain.tts.TtsModelCatalog
import com.prof18.feedflow.shared.domain.tts.TtsModelManager
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class PhononSpeechAudioGenerator(
    context: Context,
    private val settingsRepository: SettingsRepository,
    private val modelManager: TtsModelManager,
    private val dispatcherProvider: DispatcherProvider,
) : SpeechAudioGenerating {
    private val appContext = context.applicationContext
    private val engineMutex = Mutex()
    private var loadedPackId: String? = null
    private var loadedTts: PhononTTS? = null

    override suspend fun generate(segments: List<String>, languageTag: String?): File {
        require(segments.isNotEmpty()) { "At least one speech segment is required" }
        val pack = resolveActivePack()
        val voice = TtsModelCatalog.findVoice(pack, settingsRepository.getTtsSelectedVoiceId())
        val ownedDir = createOwnedDirectory()
        val outputFile = File(ownedDir, "speech.wav")
        var handedOff = false

        try {
            withContext(dispatcherProvider.io) {
                val segmentFiles = mutableListOf<File>()
                val inputs = NeuralTtsTextNormalizer.prepareSegments(segments)
                inputs.forEachIndexed { index, segment ->
                    currentCoroutineContext().ensureActive()
                    val segFile = File(ownedDir, "segment-$index.wav")
                    val appendPause = index < inputs.lastIndex
                    if (synthesizeSegmentToFile(pack, voice, segment, languageTag, segFile, appendPause)) {
                        segmentFiles.add(segFile)
                    }
                }
                check(segmentFiles.isNotEmpty()) { "Phonon TTS produced no audio" }
                WavFileCombiner.combine(segmentFiles, outputFile)
                segmentFiles.forEach(File::delete)
            }
            handedOff = true
            return outputFile
        } finally {
            if (!handedOff) {
                withContext(NonCancellable + dispatcherProvider.io) {
                    ownedDir.deleteRecursively()
                }
            }
        }
    }

    suspend fun generateProgressive(
        segments: List<String>,
        languageTag: String? = null,
        onSegmentReady: suspend (index: Int, total: Int, file: File) -> Unit,
    ): File {
        require(segments.isNotEmpty()) { "At least one speech segment is required" }
        val pack = resolveActivePack()
        val voice = TtsModelCatalog.findVoice(pack, settingsRepository.getTtsSelectedVoiceId())
        val ownedDir = createOwnedDirectory()
        var succeeded = false
        try {
            withContext(dispatcherProvider.io) {
                val inputs = NeuralTtsTextNormalizer.prepareSegments(segments)
                inputs.forEachIndexed { index, segment ->
                    currentCoroutineContext().ensureActive()
                    val segFile = File(ownedDir, "segment-$index.wav")
                    val appendPause = index < inputs.lastIndex
                    if (synthesizeSegmentToFile(pack, voice, segment, languageTag, segFile, appendPause)) {
                        onSegmentReady(index, inputs.size, segFile)
                    }
                }
            }
            succeeded = true
            return ownedDir
        } finally {
            if (!succeeded) {
                withContext(NonCancellable + dispatcherProvider.io) {
                    ownedDir.deleteRecursively()
                }
            }
        }
    }

    suspend fun synthesizePreview(sampleText: String, packId: String? = null, voiceId: String? = null): File {
        val pack = TtsModelCatalog.findPack(packId) ?: resolveActivePack()
        val voice = TtsModelCatalog.findVoice(pack, voiceId ?: settingsRepository.getTtsSelectedVoiceId())
        val previewDir = File(appContext.cacheDir, "reader-speech-preview").apply { mkdirs() }
        val previewFile = File(previewDir, "preview-${UUID.randomUUID()}.wav")
        withContext(dispatcherProvider.io) {
            synthesizeSegmentToFile(
                pack = pack,
                voice = voice,
                text = sampleText,
                languageTag = voice.languageTag,
                destination = previewFile,
                appendPause = false,
            )
        }
        return previewFile
    }

    suspend fun releaseEngine() {
        engineMutex.withLock {
            runCatching { loadedTts?.close() }
            loadedTts = null
            loadedPackId = null
        }
    }

    private fun resolveActivePack(): TtsModelPack {
        val selectedId = settingsRepository.getTtsSelectedPackId()
        val selectedPack = TtsModelCatalog.findPack(selectedId)
        if (selectedPack != null && modelManager.getInstalledPackDirectory(selectedPack.id) != null) {
            return selectedPack
        }
        return TtsModelCatalog.packs.firstOrNull { modelManager.getInstalledPackDirectory(it.id) != null }
            ?: error("Gradium Phonon voice pack is not installed. Download it in Audio settings.")
    }

    private suspend fun synthesizeSegmentToFile(
        pack: TtsModelPack,
        voice: TtsVoice,
        text: String,
        languageTag: String?,
        destination: File,
        appendPause: Boolean,
    ): Boolean {
        val coroutineContext = currentCoroutineContext()
        val lang = NeuralTtsTextNormalizer.resolvePhononLang(languageTag)
        val chunks = mutableListOf<FloatArray>()
        var totalSamples = 0

        engineMutex.withLock {
            val tts = getOrCreateEngine(pack, lang)
            tts.setLanguage(lang)
            val targetVoice = resolveVoiceName(tts, voice)
            if (targetVoice != null) {
                tts.setVoice(targetVoice)
            }
            tts.speak(text) { frame ->
                if (!coroutineContext.isActive) return@speak false
                chunks.add(frame)
                totalSamples += frame.size
                true
            }
        }
        coroutineContext.ensureActive()
        if (totalSamples == 0) return false

        val merged = FloatArray(totalSamples)
        var offset = 0
        for (chunk in chunks) {
            System.arraycopy(chunk, 0, merged, offset, chunk.size)
            offset += chunk.size
        }
        val polished = polishChunk(merged, PhononTTS.SAMPLE_RATE, appendPause)
        PcmWavWriter.writeWav(polished, PhononTTS.SAMPLE_RATE, destination)
        return true
    }

    private fun resolveVoiceName(tts: PhononTTS, voice: TtsVoice): String? {
        val available = tts.voices
        if (available.isEmpty()) return null
        return available.firstOrNull { it.equals(voice.name, ignoreCase = true) }
            ?: available.firstOrNull { it.equals(DEFAULT_VOICE_NAME, ignoreCase = true) }
            ?: available.first()
    }

    private fun getOrCreateEngine(pack: TtsModelPack, lang: String): PhononTTS {
        if (loadedPackId == pack.id && loadedTts != null) {
            return checkNotNull(loadedTts)
        }
        runCatching { loadedTts?.close() }
        loadedTts = null
        loadedPackId = null

        val packDir = checkNotNull(modelManager.getInstalledPackDirectory(pack.id)) {
            "Pack ${pack.name} is not installed"
        }
        runCatching { Os.setenv("RAYON_NUM_THREADS", ANDROID_RAYON_THREADS, true) }
        Log.i(TAG, "Loading Gradium Phonon pack ${pack.id} from $packDir")
        val created = PhononTTS(packDir, lang)
        loadedTts = created
        loadedPackId = pack.id
        return created
    }

    private fun polishChunk(
        samples: FloatArray,
        sampleRate: Int,
        appendPause: Boolean,
    ): FloatArray {
        val fadeSamples = ((sampleRate.toLong() * ANTI_CLICK_FADE_MS) / MILLIS_PER_SECOND)
            .toInt()
            .coerceAtMost(samples.size / 4)
        val pauseSamples = if (appendPause) {
            ((sampleRate.toLong() * PARAGRAPH_PAUSE_MS) / MILLIS_PER_SECOND).toInt()
        } else {
            0
        }
        val output = FloatArray(samples.size + pauseSamples)
        System.arraycopy(samples, 0, output, 0, samples.size)
        for (i in 0 until fadeSamples) {
            val gain = i.toFloat() / fadeSamples.toFloat()
            output[i] *= gain
            output[samples.size - 1 - i] *= gain
        }
        return output
    }

    private suspend fun createOwnedDirectory(): File = withContext(dispatcherProvider.io) {
        File(appContext.cacheDir, "reader-speech-${UUID.randomUUID()}").also { dir ->
            check(dir.mkdirs()) { "Could not create temporary neural speech directory" }
        }
    }

    private companion object {
        const val TAG = "PhononSpeech"
        const val ANDROID_RAYON_THREADS = "2"
        const val DEFAULT_VOICE_NAME = "default"
        const val ANTI_CLICK_FADE_MS = 3L
        const val PARAGRAPH_PAUSE_MS = 260L
        const val MILLIS_PER_SECOND = 1_000L
    }
}

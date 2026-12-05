package com.prof18.feedflow.android.audio

import com.prof18.feedflow.core.model.TtsEngineType
import com.prof18.feedflow.shared.data.SettingsRepository
import com.prof18.feedflow.shared.domain.tts.TtsModelCatalog
import com.prof18.feedflow.shared.domain.tts.TtsModelManager
import java.io.File

class DelegatingSpeechAudioGenerator(
    private val systemGenerator: AndroidSpeechAudioGenerator,
    private val neuralGenerator: PhononSpeechAudioGenerator,
    private val settingsRepository: SettingsRepository,
    private val modelManager: TtsModelManager,
) : SpeechAudioGenerating {

    fun shouldUseNeural(): Boolean {
        if (settingsRepository.getTtsEngine() != TtsEngineType.PHONON) return false
        val selectedId = settingsRepository.getTtsSelectedPackId()
        if (selectedId != null && modelManager.getInstalledPackDirectory(selectedId) != null) return true
        return TtsModelCatalog.packs.any { modelManager.getInstalledPackDirectory(it.id) != null }
    }

    fun activeCacheIdentity(): String {
        val settings = settingsRepository.getAudioSettings()
        return if (shouldUseNeural()) {
            val packId = settings.selectedPackId
                ?.takeIf { modelManager.getInstalledPackDirectory(it) != null }
                ?: TtsModelCatalog.packs.firstOrNull { modelManager.getInstalledPackDirectory(it.id) != null }?.id
                ?: "none"
            "phonon:$packId:${settings.selectedVoiceId.orEmpty()}"
        } else {
            "system:${settings.systemEnginePackage.orEmpty()}:${settings.systemVoiceName.orEmpty()}"
        }
    }

    override suspend fun generate(segments: List<String>, languageTag: String?): File =
        if (shouldUseNeural()) {
            neuralGenerator.generate(segments, languageTag)
        } else {
            systemGenerator.generate(segments, languageTag)
        }

    suspend fun generateProgressiveIfSupported(
        segments: List<String>,
        languageTag: String? = null,
        onSegmentReady: suspend (index: Int, total: Int, file: File) -> Unit,
    ): File? = if (shouldUseNeural()) {
        neuralGenerator.generateProgressive(segments, languageTag, onSegmentReady)
    } else {
        null
    }

    suspend fun synthesizeNeuralPreview(sampleText: String, packId: String? = null, voiceId: String? = null): File =
        neuralGenerator.synthesizePreview(sampleText, packId, voiceId)
}

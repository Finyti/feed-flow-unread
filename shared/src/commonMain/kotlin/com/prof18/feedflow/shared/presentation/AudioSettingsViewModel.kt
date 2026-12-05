package com.prof18.feedflow.shared.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.prof18.feedflow.core.model.AudioSettingsState
import com.prof18.feedflow.core.model.TtsEngineType
import com.prof18.feedflow.core.model.TtsModelPack
import com.prof18.feedflow.core.model.TtsPackInstallState
import com.prof18.feedflow.shared.data.SettingsRepository
import com.prof18.feedflow.shared.domain.tts.TtsModelCatalog
import com.prof18.feedflow.shared.domain.tts.TtsModelManager
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AudioSettingsUiState(
    val settings: AudioSettingsState = AudioSettingsState(),
    val packs: ImmutableList<TtsModelPack> = TtsModelCatalog.packs,
    val packStates: ImmutableMap<String, TtsPackInstallState> =
        emptyMap<String, TtsPackInstallState>().toImmutableMap(),
)

class AudioSettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val modelManager: TtsModelManager,
) : ViewModel() {

    val state: StateFlow<AudioSettingsUiState> = combine(
        settingsRepository.audioSettingsFlow,
        modelManager.packStates,
    ) { settings, packStates ->
        AudioSettingsUiState(
            settings = settings,
            packs = TtsModelCatalog.packs,
            packStates = packStates.toImmutableMap(),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = AudioSettingsUiState(
            settings = settingsRepository.getAudioSettings(),
            packs = TtsModelCatalog.packs,
            packStates = modelManager.packStates.value.toImmutableMap(),
        ),
    )

    fun setEngine(engine: TtsEngineType) {
        settingsRepository.setTtsEngine(engine)
    }

    fun selectPack(packId: String) {
        val pack = TtsModelCatalog.findPack(packId) ?: return
        settingsRepository.setTtsSelectedPackId(pack.id)
        val currentVoice = settingsRepository.getTtsSelectedVoiceId()
        if (pack.voices.none { it.id == currentVoice }) {
            settingsRepository.setTtsSelectedVoiceId(pack.voices.first().id)
        }
        settingsRepository.setTtsEngine(TtsEngineType.PHONON)
    }

    fun selectVoice(voiceId: String) {
        settingsRepository.setTtsSelectedVoiceId(voiceId)
    }

    fun setSystemEngine(packageName: String?) {
        settingsRepository.setTtsSystemEnginePackage(packageName)
        settingsRepository.setTtsSystemVoiceName(null)
    }

    fun setSystemVoice(voiceName: String?) {
        settingsRepository.setTtsSystemVoiceName(voiceName)
    }

    fun setPlaybackSpeed(speed: Float) {
        settingsRepository.setAudioPlaybackSpeed(speed)
    }

    fun downloadPack(pack: TtsModelPack) {
        modelManager.downloadPack(pack)
    }

    fun cancelDownload(packId: String) {
        modelManager.cancelDownload(packId)
    }

    fun deletePack(packId: String) {
        viewModelScope.launch {
            modelManager.deletePack(packId)
            if (settingsRepository.getTtsSelectedPackId() == packId) {
                val fallbackPack = TtsModelCatalog.packs.firstOrNull { candidate ->
                    candidate.id != packId &&
                        modelManager.packStates.value[candidate.id] is TtsPackInstallState.Installed
                }
                settingsRepository.setTtsSelectedPackId(fallbackPack?.id)
                settingsRepository.setTtsSelectedVoiceId(fallbackPack?.voices?.firstOrNull()?.id)
            }
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

package com.prof18.feedflow.core.model

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

enum class TtsEngineType {
    SYSTEM,
    PHONON,
}

data class TtsVoice(
    val id: String,
    val name: String,
    val languageTag: String,
    val fileName: String? = null,
)

data class TtsModelFile(
    val relativePath: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

data class TtsModelPack(
    val id: String,
    val name: String,
    val description: String,
    val archiveSizeBytes: Long,
    val languages: ImmutableList<String>,
    val voices: ImmutableList<TtsVoice>,
    val files: ImmutableList<TtsModelFile>,
    val requiredFiles: ImmutableList<String>,
)

sealed interface TtsPackInstallState {
    data object NotInstalled : TtsPackInstallState
    data class Downloading(val progress: Float) : TtsPackInstallState
    data object Extracting : TtsPackInstallState
    data class Installed(val sizeBytes: Long) : TtsPackInstallState
    data class Error(val message: String) : TtsPackInstallState
}

data class SystemTtsEngineInfo(
    val packageName: String,
    val label: String,
)

data class SystemTtsVoiceInfo(
    val name: String,
    val displayName: String,
    val languageTag: String,
)

data class AudioSettingsState(
    val engine: TtsEngineType = TtsEngineType.SYSTEM,
    val selectedPackId: String? = null,
    val selectedVoiceId: String? = null,
    val systemEnginePackage: String? = null,
    val systemVoiceName: String? = null,
    val playbackSpeed: Float = AudioPlaybackSpeedLimits.DEFAULT,
)

object AudioPlaybackSpeedLimits {
    const val MIN: Float = 0.5f
    const val MAX: Float = 3.0f
    const val STEP: Float = 0.1f
    const val DEFAULT: Float = 1.0f
    private const val ROUNDING_SCALE: Float = 20f

    val PRESETS: ImmutableList<Float> = persistentListOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

    fun clamp(speed: Float): Float {
        val clamped = speed.coerceIn(MIN, MAX)
        return (kotlin.math.round(clamped * ROUNDING_SCALE) / ROUNDING_SCALE).coerceIn(MIN, MAX)
    }
}

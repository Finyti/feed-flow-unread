package com.prof18.feedflow.desktop.audio

import com.prof18.feedflow.core.model.TtsModelPack
import com.prof18.feedflow.core.utils.DispatcherProvider
import com.prof18.feedflow.shared.data.SettingsRepository
import com.prof18.feedflow.shared.domain.tts.NeuralTtsTextNormalizer
import com.prof18.feedflow.shared.domain.tts.PcmWavWriter
import com.prof18.feedflow.shared.domain.tts.TtsModelCatalog
import com.prof18.feedflow.shared.domain.tts.TtsModelManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class SynthesizedAudioChunk(
    val samples: FloatArray,
    val sampleRate: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SynthesizedAudioChunk) return false
        return sampleRate == other.sampleRate && samples.contentEquals(other.samples)
    }

    override fun hashCode(): Int = 31 * samples.contentHashCode() + sampleRate
}

class DesktopPhononTtsEngine(
    private val settingsRepository: SettingsRepository,
    private val modelManager: TtsModelManager,
    private val dispatcherProvider: DispatcherProvider,
) {
    fun hasInstalledPack(): Boolean = resolveActivePackOrNull() != null

    fun recommendedSegmentMaxChars(): Int = PHONON_MAX_CHARS

    fun activeCacheIdentity(): String {
        val pack = resolveActivePackOrNull()
        val voiceId = pack?.let { TtsModelCatalog.findVoice(it, settingsRepository.getTtsSelectedVoiceId()).id }
        return "phonon:${pack?.id.orEmpty()}:${voiceId.orEmpty()}"
    }

    suspend fun synthesizeSegment(
        text: String,
        languageTag: String? = null,
        packIdOverride: String? = null,
        voiceIdOverride: String? = null,
    ): SynthesizedAudioChunk = withContext(dispatcherProvider.io) {
        val pack = TtsModelCatalog.findPack(packIdOverride)?.takeIf {
            modelManager.getInstalledPackDirectory(it.id) != null
        } ?: resolveActivePackOrNull()
            ?: error("Gradium Phonon voice pack is not installed. Download it in Settings -> Audio.")
        val modelDir = File(requireNotNull(modelManager.getInstalledPackDirectory(pack.id)))
        val voice = TtsModelCatalog.findVoice(pack, voiceIdOverride ?: settingsRepository.getTtsSelectedVoiceId())
        val executable = resolvePhononExecutable()
        val lang = NeuralTtsTextNormalizer.resolvePhononLang(languageTag)
        val tempWav = File(System.getProperty("java.io.tmpdir"), "feedflow-phonon-${UUID.randomUUID()}.wav")

        val voiceFile = voice.fileName?.let { File(modelDir, it) }?.takeIf { it.isFile }
        val command = buildList {
            add(executable.absolutePath)
            add("--model")
            add(modelDir.absolutePath)
            add("--lang")
            add(lang)
            add("--output")
            add(tempWav.absolutePath)
            if (voiceFile != null) {
                add("--voice")
                add(voiceFile.absolutePath)
            }
            add(text)
        }

        var process: Process? = null
        try {
            process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            val exitCode = process.waitFor()
            check(exitCode == 0 && tempWav.isFile) {
                "Phonon synthesis failed (exit $exitCode): ${output.takeLast(MAX_ERROR_TAIL)}"
            }
            val (samples, sampleRate) = PcmWavWriter.readPcm16Wav(tempWav)
            SynthesizedAudioChunk(samples = samples, sampleRate = sampleRate)
        } catch (interrupted: InterruptedException) {
            process?.destroyForcibly()
            Thread.currentThread().interrupt()
            throw CancellationException("Phonon synthesis interrupted", interrupted)
        } catch (cancelled: CancellationException) {
            process?.destroyForcibly()
            throw cancelled
        } finally {
            process?.destroyForcibly()
            tempWav.delete()
        }
    }

    private fun resolveActivePackOrNull(): TtsModelPack? {
        val selectedId = settingsRepository.getTtsSelectedPackId()
        val selectedPack = TtsModelCatalog.findPack(selectedId)
        if (selectedPack != null && modelManager.getInstalledPackDirectory(selectedPack.id) != null) {
            return selectedPack
        }
        return TtsModelCatalog.packs.firstOrNull { modelManager.getInstalledPackDirectory(it.id) != null }
    }

    private fun resolvePhononExecutable(): File {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val arch = System.getProperty("os.arch").orEmpty().lowercase()
        val binaryName = if (os.contains("win")) "ptts.exe" else "ptts"
        val isArm = arch.contains("aarch64") || arch.contains("arm64")
        val platformDir = when {
            os.contains("mac") || os.contains("darwin") -> if (isArm) "macos-arm64" else "macos-x64"
            os.contains("win") -> "windows-x64"
            isArm -> "linux-arm64"
            else -> "linux-x64"
        }

        val candidates = buildList {
            System.getProperty("compose.application.resources.dir")?.let { resDir ->
                add(File(resDir, binaryName))
            }
            val cwd = File(System.getProperty("user.dir").orEmpty())
            add(File(cwd, "desktopApp/resources/$platformDir/$binaryName"))
            add(File(cwd, "resources/$platformDir/$binaryName"))
            System.getProperty("user.home")?.let { home ->
                add(File(home, ".local/bin/$binaryName"))
            }
            System.getenv("PATH")
                ?.split(File.pathSeparator)
                ?.filter { it.isNotBlank() }
                ?.forEach { dir -> add(File(dir, binaryName)) }
        }

        val found = candidates.firstOrNull { it.isFile }
            ?: error(
                "Phonon runtime '$binaryName' not found. " +
                    "Ensure desktopApp/resources/$platformDir/$binaryName exists.",
            )
        if (!found.canExecute()) {
            found.setExecutable(true)
        }
        return found
    }

    private companion object {
        const val PHONON_MAX_CHARS = 700
        const val MAX_ERROR_TAIL = 300
    }
}

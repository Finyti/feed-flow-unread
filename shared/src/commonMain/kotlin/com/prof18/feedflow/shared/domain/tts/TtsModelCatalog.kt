package com.prof18.feedflow.shared.domain.tts

import com.prof18.feedflow.core.model.TtsModelFile
import com.prof18.feedflow.core.model.TtsModelPack
import com.prof18.feedflow.core.model.TtsVoice
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

object TtsModelCatalog {
    private const val MODEL_BASE =
        "https://huggingface.co/gradium/phonon-31m-en/resolve/92741c5b07d085ff840e26fea8ce43110b87852f"
    private const val VOICES_BASE =
        "https://huggingface.co/gradium/phonon-voices/resolve/da6c9ec0d47be8df5c87c730a3aa97187f3229c3"

    private const val VOICE_SIZE_BYTES = 260_000L

    private val phononFiles: ImmutableList<TtsModelFile> = persistentListOf(
        TtsModelFile("config.json", "$MODEL_BASE/config.json", 4_634L),
        TtsModelFile("tokenizer.json", "$MODEL_BASE/tokenizer.json", 277_967L),
        TtsModelFile("model.safetensors", "$MODEL_BASE/model.safetensors", 102_823_920L),
        TtsModelFile("default-voice.safetensors", "$MODEL_BASE/default-voice.safetensors", 256_136L),
        TtsModelFile("voices/Harper.safetensors", "$VOICES_BASE/voices/4SZHfMpw-p46Ywgs.safetensors", VOICE_SIZE_BYTES),
        TtsModelFile("voices/Hadley.safetensors", "$VOICES_BASE/voices/bXwrkHhURL1VFJdG.safetensors", VOICE_SIZE_BYTES),
        TtsModelFile(
            "voices/Preston.safetensors",
            "$VOICES_BASE/voices/qIxlZ7Ei8KvWlyQH.safetensors",
            VOICE_SIZE_BYTES,
        ),
        TtsModelFile("voices/Miles.safetensors", "$VOICES_BASE/voices/d9XCyhjo4JhkHF1d.safetensors", VOICE_SIZE_BYTES),
        TtsModelFile("voices/Maeve.safetensors", "$VOICES_BASE/voices/6PWnV0Nq4wu7RVBT.safetensors", VOICE_SIZE_BYTES),
        TtsModelFile("voices/Edwin.safetensors", "$VOICES_BASE/voices/zUCxzrOrugTSis03.safetensors", VOICE_SIZE_BYTES),
        TtsModelFile(
            "voices/Spencer.safetensors",
            "$VOICES_BASE/voices/JOW0vchyswkQUMDS.safetensors",
            VOICE_SIZE_BYTES,
        ),
    )

    val packs: ImmutableList<TtsModelPack> = persistentListOf(
        TtsModelPack(
            id = "gradium-phonon-31m-en",
            name = "Gradium Phonon 31M (English)",
            description = "Fast offline neural TTS with 8 US/UK voices and built-in text normalization (Apache 2.0).",
            archiveSizeBytes = phononFiles.sumOf { it.sizeBytes },
            languages = persistentListOf("en"),
            voices = persistentListOf(
                TtsVoice(id = "phonon_default", name = "Default", languageTag = "en-US"),
                TtsVoice(
                    id = "phonon_harper",
                    name = "Harper",
                    languageTag = "en-US",
                    fileName = "voices/Harper.safetensors",
                ),
                TtsVoice(
                    id = "phonon_hadley",
                    name = "Hadley",
                    languageTag = "en-US",
                    fileName = "voices/Hadley.safetensors",
                ),
                TtsVoice(
                    id = "phonon_preston",
                    name = "Preston",
                    languageTag = "en-US",
                    fileName = "voices/Preston.safetensors",
                ),
                TtsVoice(
                    id = "phonon_miles",
                    name = "Miles",
                    languageTag = "en-US",
                    fileName = "voices/Miles.safetensors",
                ),
                TtsVoice(
                    id = "phonon_maeve",
                    name = "Maeve",
                    languageTag = "en-GB",
                    fileName = "voices/Maeve.safetensors",
                ),
                TtsVoice(
                    id = "phonon_edwin",
                    name = "Edwin",
                    languageTag = "en-GB",
                    fileName = "voices/Edwin.safetensors",
                ),
                TtsVoice(
                    id = "phonon_spencer",
                    name = "Spencer",
                    languageTag = "en-GB",
                    fileName = "voices/Spencer.safetensors",
                ),
            ),
            files = phononFiles,
            requiredFiles = persistentListOf(
                "config.json",
                "tokenizer.json",
                "model.safetensors",
                "default-voice.safetensors",
            ),
        ),
    )

    fun findPack(packId: String?): TtsModelPack? = packs.firstOrNull { it.id == packId }

    fun findVoice(pack: TtsModelPack, voiceId: String?): TtsVoice =
        pack.voices.firstOrNull { it.id == voiceId } ?: pack.voices.first()
}

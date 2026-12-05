package com.prof18.feedflow.android.audio

import android.content.Context
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import com.prof18.feedflow.core.model.SystemTtsEngineInfo
import com.prof18.feedflow.core.model.SystemTtsVoiceInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID

object SystemTtsDiscovery {
    private const val INIT_TIMEOUT_MS = 5_000L

    suspend fun loadEnginesAndVoices(
        context: Context,
        enginePackage: String?,
    ): Pair<List<SystemTtsEngineInfo>, List<SystemTtsVoiceInfo>> = withContext(Dispatchers.Main) {
        val ready = CompletableDeferred<Int>()
        var tts: TextToSpeech? = null
        try {
            tts = if (enginePackage.isNullOrBlank()) {
                TextToSpeech(context.applicationContext) { status ->
                    if (!ready.isCompleted) ready.complete(status)
                }
            } else {
                TextToSpeech(context.applicationContext, { status ->
                    if (!ready.isCompleted) ready.complete(status)
                }, enginePackage)
            }
            val status = withTimeoutOrNull(INIT_TIMEOUT_MS) { ready.await() }
            if (status != TextToSpeech.SUCCESS) {
                return@withContext emptyList<SystemTtsEngineInfo>() to emptyList()
            }
            val engines = tts.engines
                .map { SystemTtsEngineInfo(packageName = it.name, label = it.label) }
                .sortedBy { it.label }
            val voices = tts.voices.orEmpty()
                .filterNot { it.isNetworkConnectionRequired }
                .map { voice ->
                    val localeLabel = voice.locale.displayName.ifBlank { voice.locale.toLanguageTag() }
                    SystemTtsVoiceInfo(
                        name = voice.name,
                        displayName = "$localeLabel (${voice.name})",
                        languageTag = voice.locale.toLanguageTag(),
                    )
                }
                .sortedBy { it.displayName }
            engines to voices
        } finally {
            runCatching { tts?.shutdown() }
        }
    }

    suspend fun previewSystemVoice(
        context: Context,
        text: String,
        enginePackage: String?,
        voiceName: String?,
        speed: Float,
    ) = withContext(Dispatchers.Main) {
        val ready = CompletableDeferred<Int>()
        var tts: TextToSpeech? = null
        tts = if (enginePackage.isNullOrBlank()) {
            TextToSpeech(context.applicationContext) { status ->
                if (!ready.isCompleted) ready.complete(status)
            }
        } else {
            TextToSpeech(context.applicationContext, { status ->
                if (!ready.isCompleted) ready.complete(status)
            }, enginePackage)
        }
        val status = withTimeoutOrNull(INIT_TIMEOUT_MS) { ready.await() }
        if (status != TextToSpeech.SUCCESS) {
            runCatching { tts.shutdown() }
            return@withContext
        }
        if (!voiceName.isNullOrBlank()) {
            tts.voices?.firstOrNull { it.name == voiceName }?.let { tts.voice = it }
        }
        tts.setSpeechRate(speed)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), UUID.randomUUID().toString())
    }

    fun playWavFileOnce(file: File) {
        val player = MediaPlayer()
        runCatching {
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener {
                it.release()
                file.delete()
            }
            player.setOnErrorListener { mp, _, _ ->
                mp.release()
                file.delete()
                true
            }
            player.prepare()
            player.start()
        }.onFailure {
            runCatching { player.release() }
            file.delete()
        }
    }
}

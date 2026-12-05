package com.prof18.feedflow.android.audio

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure

/**
 * Kotlin JNA wrapper over Gradium Phonon's `libptts_ffi.so` (`ptts.h`).
 * Every call blocks; invoke off the main thread and from one thread at a time.
 */
@Suppress("TooGenericExceptionCaught")
internal class PhononTTS(modelDir: String, lang: String) : AutoCloseable {
    private var handle: Pointer? =
        lib.ptts_new(modelDir, 0, lang) ?: error(lib.ptts_last_error(null) ?: "Failed to load Phonon model")

    private var onAudio: (FloatArray) -> Boolean = { true }
    private var thrown: Throwable? = null

    private val onFrame = Lib.FrameFn { pcm, n, _ ->
        try {
            onAudio(pcm.getFloatArray(0, n.toInt()))
        } catch (error: Throwable) {
            thrown = error
            false
        }
    }

    val voices: List<String>
        get() = readNames(lib.ptts_voices(open()))

    fun setVoice(name: String) = checkOk(lib.ptts_set_voice(open(), name))

    fun setLanguage(lang: String) = checkOk(lib.ptts_set_language(open(), lang))

    fun speak(text: String, onAudio: (FloatArray) -> Boolean): Result {
        this.onAudio = onAudio
        thrown = null
        val out = Result()
        val ok = lib.ptts_speak(open(), text, onFrame, null, out)
        thrown?.let { error ->
            thrown = null
            throw error
        }
        checkOk(ok)
        return out
    }

    override fun close() {
        handle?.let { lib.ptts_free(it) }
        handle = null
    }

    private fun open(): Pointer = handle ?: error("PhononTTS is closed")

    private fun checkOk(ok: Byte) {
        if (ok.toInt() == 0) {
            error(lib.ptts_last_error(handle) ?: "Phonon native call failed")
        }
    }

    private fun readNames(block: Pointer): List<String> {
        val names = mutableListOf<String>()
        var offset = 0L
        while (true) {
            val name = block.getString(offset, "UTF-8")
            if (name.isEmpty()) return names
            names += name
            offset += name.toByteArray(Charsets.UTF_8).size + 1
        }
    }

    @Structure.FieldOrder("frames", "samples", "ttfaMs", "totalMs")
    class Result : Structure() {
        @JvmField var frames: Int = 0

        @JvmField var samples: Long = 0

        @JvmField var ttfaMs: Double = 0.0

        @JvmField var totalMs: Double = 0.0
    }

    @Suppress("FunctionName", "LongParameterList")
    private interface Lib : Library {
        fun ptts_new(dir: String, unit: Int, lang: String): Pointer?
        fun ptts_speak(h: Pointer, text: String, cb: FrameFn, user: Pointer?, out: Result): Byte
        fun ptts_voices(h: Pointer): Pointer
        fun ptts_set_voice(h: Pointer, name: String): Byte
        fun ptts_set_language(h: Pointer, lang: String): Byte
        fun ptts_last_error(h: Pointer?): String?
        fun ptts_free(h: Pointer)

        fun interface FrameFn : Callback {
            fun invoke(pcm: Pointer, n: Long, user: Pointer?): Boolean
        }
    }

    companion object {
        const val SAMPLE_RATE = 24_000

        private val lib: Lib by lazy { Native.load("ptts_ffi", Lib::class.java) }
    }
}

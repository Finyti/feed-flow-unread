package com.prof18.feedflow.shared.domain.tts

object NeuralTtsTextNormalizer {
    private val urlRegex = Regex("""https?://\S+|www\.\S+""", RegexOption.IGNORE_CASE)
    private val multiSpaceRegex = Regex("""\s+""")
    private val speakableCharRegex = Regex("""[\p{L}\p{N}]""")
    private val sentenceSplitRegex = Regex("""(?<=[.!?。！？])\s+""")

    private const val MAX_SEGMENT_CHARS = 700

    fun normalize(text: String): String? {
        val cleaned = text
            .replace(urlRegex, " ")
            .replace('\u2014', ',')
            .replace('\u2013', '-')
            .replace('\u2018', '\'')
            .replace('\u2019', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace(multiSpaceRegex, " ")
            .trim()
        return cleaned.takeIf { it.isNotEmpty() && speakableCharRegex.containsMatchIn(it) }
    }

    fun ensureTerminalPunctuation(text: String): String {
        val trimmed = text.trimEnd()
        if (trimmed.isEmpty()) return trimmed
        val last = trimmed.last()
        return if (last in TERMINAL_PUNCTUATION) trimmed else "$trimmed."
    }

    /**
     * Normalizes paragraph segments extracted from an article while keeping natural
     * paragraph boundaries intact. Only overly long paragraphs (> [maxChars])
     * are split at sentence boundaries.
     */
    fun prepareSegments(rawSegments: List<String>, maxChars: Int = MAX_SEGMENT_CHARS): List<String> = buildList {
        for (raw in rawSegments) {
            val normalized = normalize(raw) ?: continue
            val punctuated = ensureTerminalPunctuation(normalized)
            addAll(splitIfOversized(punctuated, maxChars))
        }
    }

    fun resolvePhononLang(languageTag: String?): String {
        val code = languageTag
            ?.substringBefore('-')
            ?.substringBefore('_')
            ?.lowercase()
            ?.takeIf { it in PHONON_LANGUAGES }
        return code ?: DEFAULT_LANG
    }

    private fun splitIfOversized(text: String, maxChars: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val sentences = text
            .split(sentenceSplitRegex)
            .map(String::trim)
            .filter { it.isNotEmpty() && speakableCharRegex.containsMatchIn(it) }
        if (sentences.size <= 1) return listOf(text)

        return buildList {
            val current = StringBuilder()
            for (sentence in sentences) {
                if (current.isNotEmpty() && current.length + 1 + sentence.length > maxChars) {
                    add(current.toString())
                    current.clear()
                }
                if (current.isNotEmpty()) current.append(' ')
                current.append(sentence)
            }
            if (current.isNotEmpty()) {
                add(current.toString())
            }
        }
    }

    private const val DEFAULT_LANG = "en"
    private val TERMINAL_PUNCTUATION = setOf('.', '!', '?', ':', ';', '。', '！', '？')
    private val PHONON_LANGUAGES = setOf(
        "en", "fr", "de", "es", "pt", "ar", "hi", "ko", "pl", "sv", "fi", "no", "it", "nl", "ja",
    )
}

package com.prof18.feedflow.shared.domain.tts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NeuralTtsTextNormalizerTest {

    @Test
    fun `normalize strips urls and curly punctuation`() {
        val result = NeuralTtsTextNormalizer.normalize(
            "Check https://example.com/path — it\u2019s \u201Cgreat\u201D!",
        )
        assertEquals("Check , it's \"great\"!", result)
    }

    @Test
    fun `normalize drops non-speakable text`() {
        assertNull(NeuralTtsTextNormalizer.normalize("   ---  https://example.com  "))
    }

    @Test
    fun `prepareSegments keeps normal paragraphs intact without splitting`() {
        val paragraph1 = "First sentence here. Second sentence follows. Third sentence wraps up."
        val paragraph2 = "Another paragraph starts cleanly."

        val result = NeuralTtsTextNormalizer.prepareSegments(listOf("Heading", paragraph1, paragraph2))

        assertEquals(
            listOf(
                "Heading.",
                paragraph1,
                paragraph2,
            ),
            result,
        )
    }

    @Test
    fun `prepareSegments splits only oversized paragraphs at sentence boundaries`() {
        val longParagraph = buildString {
            repeat(8) { index ->
                if (index > 0) append(' ')
                append("Sentence number $index has enough words to push the paragraph over the limit.")
            }
        }

        val result = NeuralTtsTextNormalizer.prepareSegments(listOf(longParagraph), maxChars = 200)

        assertEquals(4, result.size)
        result.forEach { chunk ->
            assertEquals('.', chunk.last())
        }
    }

    @Test
    fun `resolvePhononLang extracts supported base language code`() {
        assertEquals("de", NeuralTtsTextNormalizer.resolvePhononLang("de-DE"))
        assertEquals("fr", NeuralTtsTextNormalizer.resolvePhononLang("fr_CA"))
        assertEquals("en", NeuralTtsTextNormalizer.resolvePhononLang("xx-ZZ"))
        assertEquals("en", NeuralTtsTextNormalizer.resolvePhononLang(null))
    }
}

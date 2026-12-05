package com.prof18.feedflow.desktop.audio

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PcmTimeStretcherTest {
    @Test
    fun unitySpeedReturnsOriginalSamples() {
        val input = FloatArray(1024) { sin(2.0 * PI * 440.0 * it / 24_000.0).toFloat() }
        val output = PcmTimeStretcher.stretch(input, sampleRate = 24_000, speed = 1.0f)
        assertEquals(input.size, output.size)
        assertTrue(input.contentEquals(output))
    }

    @Test
    fun doubleSpeedShortensBufferRoughlyByHalf() {
        val sampleRate = 24_000
        val input = FloatArray(sampleRate) { sin(2.0 * PI * 300.0 * it / sampleRate).toFloat() }
        val output = PcmTimeStretcher.stretch(input, sampleRate = sampleRate, speed = 2.0f)
        assertTrue(output.size in (sampleRate / 3)..((sampleRate * 2) / 3))
        assertTrue(output.all { it in -1f..1f })
    }

    @Test
    fun halfSpeedLengthensBufferRoughlyByDouble() {
        val sampleRate = 24_000
        val input = FloatArray(sampleRate / 2) { sin(2.0 * PI * 300.0 * it / sampleRate).toFloat() }
        val output = PcmTimeStretcher.stretch(input, sampleRate = sampleRate, speed = 0.5f)
        assertTrue(output.size > (input.size * 3) / 2)
        assertTrue(output.all { it in -1f..1f })
    }
}

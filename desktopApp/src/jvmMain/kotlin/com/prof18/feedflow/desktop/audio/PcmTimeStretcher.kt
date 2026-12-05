package com.prof18.feedflow.desktop.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Lightweight WSOLA (Waveform Similarity Overlap-Add) pitch-preserving time-stretcher
 * for mono float PCM speech streams. Supports speeds in [0.5x, 3.0x] with zero native dependencies.
 */
internal object PcmTimeStretcher {
    private const val UNITY_TOLERANCE = 0.01f
    private const val WINDOW_MS = 32
    private const val SEARCH_MS = 8
    private const val MILLIS_PER_SECOND = 1000

    fun stretch(input: FloatArray, sampleRate: Int, speed: Float): FloatArray {
        if (input.isEmpty() || abs(speed - 1.0f) < UNITY_TOLERANCE) {
            return input
        }
        val windowSize = ((sampleRate * WINDOW_MS) / MILLIS_PER_SECOND).coerceAtLeast(MIN_WINDOW_SIZE) and -2
        val synthesisHop = windowSize / 2
        val analysisHop = (synthesisHop * speed).roundToInt().coerceAtLeast(1)
        val searchRadius = ((sampleRate * SEARCH_MS) / MILLIS_PER_SECOND).coerceAtLeast(1)

        if (input.size <= windowSize) {
            return input
        }

        val hann = FloatArray(windowSize) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (windowSize - 1)))).toFloat()
        }

        val estimatedOutputSize = ((input.size / speed).roundToInt() + windowSize).coerceAtLeast(windowSize)
        val output = FloatArray(estimatedOutputSize)
        val weight = FloatArray(estimatedOutputSize)

        var inputPos = 0
        var outputPos = 0
        var prevEndInputPos = 0

        while (inputPos + windowSize <= input.size && outputPos + windowSize <= output.size) {
            val bestOffset = if (outputPos == 0) {
                inputPos
            } else {
                findBestOffset(
                    input = input,
                    expectedPos = inputPos,
                    referencePos = prevEndInputPos,
                    windowSize = synthesisHop,
                    searchRadius = searchRadius,
                )
            }

            for (i in 0 until windowSize) {
                val w = hann[i]
                output[outputPos + i] += input[bestOffset + i] * w
                weight[outputPos + i] += w
            }

            prevEndInputPos = bestOffset + synthesisHop
            inputPos += analysisHop
            outputPos += synthesisHop
        }

        val finalLength = (outputPos + synthesisHop).coerceAtMost(output.size)
        val normalized = FloatArray(finalLength)
        for (i in 0 until finalLength) {
            val w = weight[i]
            normalized[i] = if (w > WEIGHT_EPSILON) (output[i] / w).coerceIn(-1f, 1f) else 0f
        }
        return normalized
    }

    private fun findBestOffset(
        input: FloatArray,
        expectedPos: Int,
        referencePos: Int,
        windowSize: Int,
        searchRadius: Int,
    ): Int {
        val minPos = (expectedPos - searchRadius).coerceAtLeast(0)
        val maxPos = (expectedPos + searchRadius).coerceAtMost(input.size - windowSize * 2)
        if (minPos >= maxPos || referencePos + windowSize > input.size) {
            return expectedPos.coerceIn(0, (input.size - windowSize * 2).coerceAtLeast(0))
        }

        var bestPos = expectedPos.coerceIn(minPos, maxPos)
        var bestScore = Float.NEGATIVE_INFINITY
        val step = 2
        var candidate = minPos
        while (candidate <= maxPos) {
            var corr = 0f
            var i = 0
            while (i < windowSize) {
                corr += input[referencePos + i] * input[candidate + i]
                i += step
            }
            if (corr > bestScore) {
                bestScore = corr
                bestPos = candidate
            }
            candidate += step
        }
        return bestPos
    }

    private const val MIN_WINDOW_SIZE = 256
    private const val WEIGHT_EPSILON = 1e-4f
}

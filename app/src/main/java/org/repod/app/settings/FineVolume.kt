package org.repod.app.settings

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/** Interpolates actual output amplitudes between native volume steps; never boosts above unity. */
internal object FineVolume {
    fun nativeLevel(percent: Float, maximum: Int, limit: Int): Int =
        ceil(percent.coerceAtLeast(0f) * maximum / 100.0 - 0.00001).toInt().coerceIn(0, limit)

    fun gain(percent: Float, maximum: Int, carrier: Int, amplitudes: FloatArray): Float {
        if (percent <= 0f || carrier <= 0 || amplitudes[carrier] <= 0f) return 0f
        val position = (percent * maximum / 100f).coerceIn(0f, carrier.toFloat())
        val lower = floor(position).toInt()
        val upper = ceil(position).toInt().coerceAtMost(carrier)
        val fraction = position - lower
        val amplitude = amplitudes[lower] * (1f - fraction) + amplitudes[upper] * fraction
        return (amplitude / amplitudes[carrier]).coerceIn(0f, 1f)
    }

    /**
     * Fallback for Android 7–8, which cannot report per-step dB values: AOSP's default media
     * curve (1% → -58 dB, 20% → -40 dB, 60% → -17 dB, 100% → 0 dB), linearly interpolated in dB.
     */
    fun defaultAmplitude(index: Int, maximum: Int): Float {
        if (index <= 0 || maximum <= 0) return 0f
        val percent = index.coerceAtMost(maximum) * 100f / maximum
        val points = listOf(1f to -58f, 20f to -40f, 60f to -17f, 100f to 0f)
        val db = if (percent <= 1f) -58f else points.zipWithNext().first { (_, upper) -> percent <= upper.first }.let { (lower, upper) ->
            lower.second + (upper.second - lower.second) * (percent - lower.first) / (upper.first - lower.first)
        }
        return 10.0.pow(db / 20.0).toFloat()
    }
}

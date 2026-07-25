package com.peaks.tracker.data.sensors

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Simple PPG-style BPM estimator from a time series of fingertip red-channel samples.
 * Not medical grade — for outdoor / casual use only.
 */
object HeartRateEstimator {

    data class Result(
        val bpm: Int?,
        val confidence: Float, // 0–1
        val sampleCount: Int,
        val message: String
    )

    /**
     * @param timesMs sample timestamps
     * @param values mean red intensity (or luminance) per frame
     */
    fun estimate(timesMs: List<Long>, values: List<Double>): Result {
        if (timesMs.size < 40 || values.size != timesMs.size) {
            return Result(null, 0f, timesMs.size, "Not enough data — keep your finger still")
        }
        val durationSec = (timesMs.last() - timesMs.first()) / 1000.0
        if (durationSec < 8.0) {
            return Result(null, 0f, timesMs.size, "Need at least 8 seconds of measurement")
        }

        // Detrend with moving average
        val window = (values.size / 12).coerceIn(5, 25)
        val detrended = DoubleArray(values.size)
        for (i in values.indices) {
            var sum = 0.0
            var c = 0
            for (j in (i - window)..(i + window)) {
                if (j in values.indices) {
                    sum += values[j]
                    c++
                }
            }
            detrended[i] = values[i] - sum / c
        }

        // Find peaks with refractory period (~0.3 s)
        val peaks = mutableListOf<Int>()
        val refractory = (0.30 * timesMs.size / durationSec).toInt().coerceAtLeast(3)
        var i = 1
        while (i < detrended.size - 1) {
            if (detrended[i] > detrended[i - 1] && detrended[i] >= detrended[i + 1] && detrended[i] > 0) {
                // Local prominence
                val left = detrended.copyOfRange((i - window).coerceAtLeast(0), i).minOrNull() ?: 0.0
                val right = detrended.copyOfRange(i + 1, (i + window).coerceAtMost(detrended.size - 1) + 1)
                    .minOrNull() ?: 0.0
                val prom = detrended[i] - maxOf(left, right)
                if (prom > 0.15) {
                    if (peaks.isEmpty() || i - peaks.last() >= refractory) {
                        peaks += i
                    } else if (detrended[i] > detrended[peaks.last()]) {
                        peaks[peaks.lastIndex] = i
                    }
                }
            }
            i++
        }

        if (peaks.size < 4) {
            return Result(null, 0.1f, timesMs.size, "No pulse detected — check flash and skin contact")
        }

        // Intervals in seconds
        val intervals = mutableListOf<Double>()
        for (p in 1 until peaks.size) {
            val dt = (timesMs[peaks[p]] - timesMs[peaks[p - 1]]) / 1000.0
            if (dt in 0.33..1.5) intervals += dt // 40–180 BPM
        }
        if (intervals.size < 3) {
            return Result(null, 0.15f, timesMs.size, "Beat intervals were invalid")
        }

        intervals.sort()
        val median = intervals[intervals.size / 2]
        val bpm = (60.0 / median).roundToInt().coerceIn(40, 200)

        // Confidence from interval consistency
        val mean = intervals.average()
        val variance = intervals.map { (it - mean) * (it - mean) }.average()
        val cv = sqrtSafe(variance) / mean
        val conf = (1.0 - cv * 2.5).coerceIn(0.1, 0.95).toFloat()

        val msg = when {
            conf > 0.6f -> "Acceptable reading (not medical)"
            conf > 0.35f -> "Approximate — try again"
            else -> "Low confidence"
        }
        return Result(bpm, conf, timesMs.size, msg)
    }

    private fun sqrtSafe(v: Double): Double =
        if (v <= 0) 0.0 else kotlin.math.sqrt(v)
}

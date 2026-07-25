package com.peaks.tracker.data.sensors

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Ambient sound level meter using [AudioRecord] (approximate dB SPL-like scale).
 * Values are relative / device-dependent — useful for comparing noise, not lab SPL.
 */
class SoundMeter(private val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Emits smoothed dB readings roughly every [intervalMs].
     * Scale: 0 silence-ish → ~90+ loud (not calibrated).
     */
    fun readings(intervalMs: Long = 120L): Flow<SoundLevel> = flow {
        if (!hasPermission()) {
            emit(SoundLevel(db = 0.0, available = false, peakDb = 0.0))
            return@flow
        }
        val sampleRate = 44100
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channel, encoding)
        if (minBuf <= 0) {
            emit(SoundLevel(db = 0.0, available = false, peakDb = 0.0))
            return@flow
        }
        val bufferSize = minBuf * 2
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channel,
                encoding,
                bufferSize
            )
        } catch (_: Exception) {
            emit(SoundLevel(db = 0.0, available = false, peakDb = 0.0))
            return@flow
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            emit(SoundLevel(db = 0.0, available = false, peakDb = 0.0))
            return@flow
        }

        val buf = ShortArray(bufferSize / 2)
        var smooth = 0.0
        var peak = 0.0
        try {
            recorder.startRecording()
            while (coroutineContext.isActive) {
                val n = recorder.read(buf, 0, buf.size)
                if (n > 0) {
                    var sum = 0.0
                    var maxAbs = 0
                    for (i in 0 until n) {
                        val v = buf[i].toInt()
                        sum += v.toDouble() * v
                        val a = kotlin.math.abs(v)
                        if (a > maxAbs) maxAbs = a
                    }
                    val rms = sqrt(sum / n)
                    // Avoid log(0); reference ~1 for 16-bit PCM
                    val db = if (rms > 1.0) 20.0 * log10(rms) else 0.0
                    val peakNow = if (maxAbs > 1) 20.0 * log10(maxAbs.toDouble()) else 0.0
                    smooth = if (smooth <= 0) db else smooth * 0.65 + db * 0.35
                    peak = maxOf(peak * 0.92, peakNow)
                    emit(SoundLevel(db = smooth, available = true, peakDb = peak))
                }
                delay(intervalMs)
            }
        } catch (_: Exception) {
            emit(SoundLevel(db = 0.0, available = false, peakDb = 0.0))
        } finally {
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
        }
    }.flowOn(Dispatchers.IO)
}

data class SoundLevel(
    val db: Double,
    val peakDb: Double,
    val available: Boolean
)

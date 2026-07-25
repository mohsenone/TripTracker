package com.peaks.tracker.data.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs

data class CompassReading(
    /** Azimuth in degrees: 0 = North, 90 = East, clockwise. */
    val azimuthDegrees: Float,
    val accuracy: Int,
    val hasSensor: Boolean
)

/**
 * Emits smoothed compass headings using rotation vector when available,
 * falling back to accelerometer + magnetic field fusion.
 */
class CompassSensor(context: Context) {
    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    val hasCompass: Boolean
        get() = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null ||
                (sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null &&
                        sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null)

    fun readings(sampleDelayUs: Int = SensorManager.SENSOR_DELAY_GAME): Flow<CompassReading> =
        callbackFlow {
            val rotation = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

            if (rotation == null && (accelerometer == null || magnetometer == null)) {
                trySend(CompassReading(0f, SensorManager.SENSOR_STATUS_UNRELIABLE, false))
                close()
                return@callbackFlow
            }

            var lastAzimuth = Float.NaN
            val gravity = FloatArray(3)
            val geomagnetic = FloatArray(3)
            var hasGravity = false
            var hasMag = false
            val rotationMatrix = FloatArray(9)
            val orientation = FloatArray(3)
            var lastAccuracy = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM

            fun emitAzimuth(raw: Float) {
                // Light circular low-pass: responsive (tracks hand turns quickly)
                // while still damping single-sample magnetometer noise.
                val smoothed = if (lastAzimuth.isNaN()) {
                    raw
                } else {
                    var delta = raw - lastAzimuth
                    while (delta > 180f) delta -= 360f
                    while (delta < -180f) delta += 360f
                    // 0.45 ≈ snappy; previous 0.18 felt laggy vs the on-screen rose.
                    ((lastAzimuth + delta * 0.45f) + 360f) % 360f
                }
                if (lastAzimuth.isNaN() || abs(smoothed - lastAzimuth) > 0.25f) {
                    lastAzimuth = smoothed
                    trySend(
                        CompassReading(
                            azimuthDegrees = smoothed,
                            accuracy = lastAccuracy,
                            hasSensor = true
                        )
                    )
                }
            }

            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    when (event.sensor.type) {
                        Sensor.TYPE_ROTATION_VECTOR -> {
                            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                            SensorManager.getOrientation(rotationMatrix, orientation)
                            val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
                            emitAzimuth((azimuth + 360f) % 360f)
                        }
                        Sensor.TYPE_ACCELEROMETER -> {
                            System.arraycopy(event.values, 0, gravity, 0, 3)
                            hasGravity = true
                            if (hasGravity && hasMag) {
                                if (SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) {
                                    SensorManager.getOrientation(rotationMatrix, orientation)
                                    val azimuth = Math.toDegrees(orientation[0].toDouble()).toFloat()
                                    emitAzimuth((azimuth + 360f) % 360f)
                                }
                            }
                        }
                        Sensor.TYPE_MAGNETIC_FIELD -> {
                            System.arraycopy(event.values, 0, geomagnetic, 0, 3)
                            hasMag = true
                        }
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                    lastAccuracy = accuracy
                }
            }

            if (rotation != null) {
                sensorManager.registerListener(listener, rotation, sampleDelayUs)
            } else {
                sensorManager.registerListener(listener, accelerometer, sampleDelayUs)
                sensorManager.registerListener(listener, magnetometer, sampleDelayUs)
            }

            awaitClose { sensorManager.unregisterListener(listener) }
        }.distinctUntilChanged { a, b ->
            abs(a.azimuthDegrees - b.azimuthDegrees) < 0.25f && a.accuracy == b.accuracy
        }
}

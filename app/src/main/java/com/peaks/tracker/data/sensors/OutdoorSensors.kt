package com.peaks.tracker.data.sensors

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlin.math.atan2
import kotlin.math.sqrt

data class LevelReading(
    val pitchDeg: Float,
    val rollDeg: Float,
    /** Absolute tilt from flat (0 = level), degrees. */
    val tiltDeg: Float,
    val available: Boolean
)

data class PressureReading(
    val hPa: Float,
    val atm: Float,
    /** Approximate altitude from pressure (sea-level 1013.25 hPa). */
    val altitudeM: Float,
    val available: Boolean
)

data class MagnetReading(
    val microTesla: Float,
    val x: Float,
    val y: Float,
    val z: Float,
    val available: Boolean
)

data class StepReading(
    val totalSinceBoot: Long,
    val available: Boolean
)

data class SignalReading(
    val wifiRssiDbm: Int?,
    val wifiLinkSpeedMbps: Int?,
    val wifiSsid: String?,
    val cellDbm: Int?,
    val cellLevel: Int?, // 0–4 bars if known
    val networkType: String?
)

/**
 * Shared outdoor tool sensors: level, barometer, magnetometer, step counter, RF signal.
 */
class OutdoorSensors(private val context: Context) {

    private val sensorManager =
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    val hasAccelerometer: Boolean =
        sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    val hasPressure: Boolean =
        sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) != null

    val hasMagnetometer: Boolean =
        sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null

    val hasStepCounter: Boolean =
        sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    fun levelReadings(): Flow<LevelReading> = callbackFlow {
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null) {
            trySend(LevelReading(0f, 0f, 0f, available = false))
            close()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                // Device flat on table: pitch/roll near 0.
                val pitch = Math.toDegrees(
                    atan2(-ax.toDouble(), sqrt((ay * ay + az * az).toDouble()))
                ).toFloat()
                val roll = Math.toDegrees(
                    atan2(ay.toDouble(), az.toDouble())
                ).toFloat()
                val tilt = Math.toDegrees(atan2(sqrt((ax * ax + ay * ay).toDouble()), az.toDouble())).toFloat()
                trySend(
                    LevelReading(
                        pitchDeg = pitch,
                        rollDeg = roll,
                        tiltDeg = kotlin.math.abs(tilt),
                        available = true
                    )
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sensorManager.unregisterListener(listener) }
    }.conflate()

    fun pressureReadings(): Flow<PressureReading> = callbackFlow {
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
        if (sensor == null) {
            trySend(PressureReading(0f, 0f, 0f, available = false))
            close()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val hPa = event.values[0]
                val atm = hPa / 1013.25f
                val alt = 44330f * (1f - Math.pow((hPa / 1013.25).toDouble(), 0.1903).toFloat())
                trySend(PressureReading(hPa, atm, alt, available = true))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        awaitClose { sensorManager.unregisterListener(listener) }
    }.conflate()

    fun magnetReadings(): Flow<MagnetReading> = callbackFlow {
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (sensor == null) {
            trySend(MagnetReading(0f, 0f, 0f, 0f, available = false))
            close()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val mag = sqrt(x * x + y * y + z * z)
                trySend(MagnetReading(mag, x, y, z, available = true))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sensorManager.unregisterListener(listener) }
    }.conflate()

    fun stepReadings(): Flow<StepReading> = callbackFlow {
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (sensor == null) {
            trySend(StepReading(0L, available = false))
            close()
            return@callbackFlow
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val ok = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
            if (!ok) {
                trySend(StepReading(0L, available = false))
                // Still try register — some OEMs allow without runtime grant.
            }
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val steps = event.values[0].toLong()
                trySend(StepReading(steps, available = true))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        awaitClose { sensorManager.unregisterListener(listener) }
    }.conflate()

    @Suppress("DEPRECATION")
    fun pollSignal(): SignalReading {
        var wifiRssi: Int? = null
        var wifiSpeed: Int? = null
        var ssid: String? = null
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val info = wifi.connectionInfo
            if (info != null && info.networkId != -1) {
                wifiRssi = info.rssi
                wifiSpeed = info.linkSpeed
                ssid = info.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
            }
        } catch (_: Exception) {
        }

        var cellDbm: Int? = null
        var cellLevel: Int? = null
        var netType: String? = null
        try {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            netType = networkTypeName(tm)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val ss = tm.signalStrength
                if (ss != null) {
                    cellLevel = ss.level
                    cellDbm = extractCellDbm(ss)
                }
            }
        } catch (_: Exception) {
        }

        return SignalReading(
            wifiRssiDbm = wifiRssi,
            wifiLinkSpeedMbps = wifiSpeed,
            wifiSsid = ssid,
            cellDbm = cellDbm,
            cellLevel = cellLevel,
            networkType = netType
        )
    }

    /**
     * Optional continuous cellular updates (best-effort; may no-op on restricted devices).
     */
    @Suppress("DEPRECATION")
    fun cellSignalFlow(): Flow<Int?> = callbackFlow {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val listener = object : PhoneStateListener() {
            @Deprecated("Deprecated in Java")
            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                trySend(extractCellDbm(signalStrength) ?: signalStrength.level)
            }
        }
        try {
            tm.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
        } catch (_: Exception) {
            trySend(null)
            close()
            return@callbackFlow
        }
        awaitClose {
            try {
                tm.listen(listener, PhoneStateListener.LISTEN_NONE)
            } catch (_: Exception) {
            }
        }
    }.conflate()

    @Suppress("DEPRECATION")
    private fun networkTypeName(tm: TelephonyManager): String {
        return try {
            when (tm.dataNetworkType) {
                TelephonyManager.NETWORK_TYPE_NR -> "5G"
                TelephonyManager.NETWORK_TYPE_LTE -> "4G/LTE"
                TelephonyManager.NETWORK_TYPE_HSPAP,
                TelephonyManager.NETWORK_TYPE_HSPA,
                TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
                TelephonyManager.NETWORK_TYPE_EDGE,
                TelephonyManager.NETWORK_TYPE_GPRS -> "2G"
                TelephonyManager.NETWORK_TYPE_UNKNOWN ->
                    com.peaks.tracker.ui.i18n.AppStrings.get(com.peaks.tracker.R.string.cell_network_unknown)
                else ->
                    com.peaks.tracker.ui.i18n.AppStrings.get(com.peaks.tracker.R.string.cell_network_cellular)
            }
        } catch (_: Exception) {
            com.peaks.tracker.ui.i18n.AppStrings.get(com.peaks.tracker.R.string.cell_network_cellular)
        }
    }

    private fun extractCellDbm(ss: SignalStrength): Int? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cells = ss.cellSignalStrengths
                cells.minOfOrNull { it.dbm }?.takeIf { it != Int.MAX_VALUE && it != Int.MIN_VALUE }
            } else {
                @Suppress("DEPRECATION")
                val gsm = ss.gsmSignalStrength
                if (gsm != 99) -113 + 2 * gsm else null
            }
        } catch (_: Exception) {
            null
        }
    }
}

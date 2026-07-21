package com.peaks.tracker.ui.tools

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.getSystemService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peaks.tracker.PeaksApplication
import com.peaks.tracker.data.sensors.CompassReading
import com.peaks.tracker.data.sensors.FlashMode
import com.peaks.tracker.data.sensors.FlashlightController
import com.peaks.tracker.data.util.GeoUtils
import com.peaks.tracker.data.util.PrefsManager
import com.peaks.tracker.data.util.SunCalculator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ToolsUiState(
    val compass: CompassReading = CompassReading(0f, 0, false),
    val userLat: Double = 35.7219,
    val userLon: Double = 51.3347,
    val userAltitude: Double? = null,
    val gpsHasFix: Boolean = false,
    val gpsAccuracy: Float = 0f,
    val flashMode: FlashMode = FlashMode.OFF,
    val hasFlash: Boolean = false,
    val hasCompass: Boolean = false,
    val sosActive: Boolean = false,
    val emergencyPhone: String = "",
    val emergencyMessage: String = "",
    // Distance estimator
    val pointALat: String = "",
    val pointALon: String = "",
    val pointBLat: String = "",
    val pointBLon: String = "",
    val estimatedDistanceM: Double? = null,
    val estimatedBearing: Double? = null,
    val estimatedMinutes: Int? = null,
    val naismithMinutes: Int? = null,
    val walkingSpeedKmh: Float = 4.0f,
    // Unit converter
    val convertInput: String = "",
    val convertFrom: String = "m",
    val convertResult: String = "",
    // Slope between A and B elevations
    val elevA: String = "",
    val elevB: String = "",
    val slopePercent: Double? = null,
    val slopeDegrees: Double? = null,
    // Sun times
    val sunTimes: SunCalculator.SunTimes? = null,
    // Checklist
    val checklist: Map<String, Boolean> = emptyMap(),
    // Pace calculator inputs
    val paceDistanceKm: String = "5",
    val paceHours: String = "1",
    val paceMinutes: String = "30",
    val paceResult: String = "",
    // DMS display
    val dmsLat: String = "",
    val dmsLon: String = ""
)

class ToolsViewModel(application: Application) : AndroidViewModel(application) {
    private val container = PeaksApplication.from(application).container
    private val compassSensor = container.compassSensor
    private val locationService = container.locationService
    private val prefs = container.prefs
    private val flashlight = FlashlightController(application, viewModelScope)

    private val _uiState = MutableStateFlow(ToolsUiState())
    val uiState: StateFlow<ToolsUiState> = _uiState.asStateFlow()

    private var sosVibrateJob: Job? = null

    init {
        _uiState.update {
            it.copy(
                hasCompass = compassSensor.hasCompass,
                hasFlash = flashlight.hasFlash,
                emergencyPhone = prefs.emergencyPhone,
                emergencyMessage = prefs.emergencyMessage,
                walkingSpeedKmh = prefs.walkingSpeedKmh,
                checklist = prefs.getChecklist()
            )
        }
        startCompass()
        startGps()
        refreshSunTimes()
        recomputePace()
    }

    private fun startCompass() {
        viewModelScope.launch {
            compassSensor.readings().collect { reading ->
                _uiState.update { it.copy(compass = reading) }
            }
        }
    }

    private fun startGps() {
        viewModelScope.launch {
            locationService.getLocationUpdates(4000).collect { status ->
                _uiState.update {
                    it.copy(
                        userLat = status.lat,
                        userLon = status.lon,
                        userAltitude = if (status.altitude > 0) status.altitude else it.userAltitude,
                        gpsHasFix = status.hasFix,
                        gpsAccuracy = status.accuracy,
                        dmsLat = GeoUtils.toDms(status.lat, isLat = true),
                        dmsLon = GeoUtils.toDms(status.lon, isLat = false)
                    )
                }
                refreshSunTimes()
            }
        }
    }

    fun refreshSunTimes() {
        val s = _uiState.value
        val times = SunCalculator.forDate(s.userLat, s.userLon)
        _uiState.update { it.copy(sunTimes = times) }
    }

    fun setFlashMode(mode: FlashMode) {
        flashlight.setMode(mode)
        _uiState.update {
            it.copy(
                flashMode = mode,
                sosActive = if (mode != FlashMode.SOS) false else it.sosActive
            )
        }
        if (mode != FlashMode.SOS) {
            sosVibrateJob?.cancel()
            sosVibrateJob = null
        }
    }

    fun setEmergencyPhone(phone: String) {
        prefs.emergencyPhone = phone
        _uiState.update { it.copy(emergencyPhone = phone) }
    }

    fun setEmergencyMessage(msg: String) {
        prefs.emergencyMessage = msg
        _uiState.update { it.copy(emergencyMessage = msg) }
    }

    fun setWalkingSpeed(speed: Float) {
        val clamped = speed.coerceIn(1f, 12f)
        prefs.walkingSpeedKmh = clamped
        _uiState.update { it.copy(walkingSpeedKmh = clamped) }
        recomputeDistance()
    }

    fun useMyLocationAsA() {
        val s = _uiState.value
        _uiState.update {
            it.copy(
                pointALat = String.format("%.6f", s.userLat),
                pointALon = String.format("%.6f", s.userLon),
                elevA = s.userAltitude?.toInt()?.toString() ?: it.elevA
            )
        }
        recomputeDistance()
    }

    fun useMyLocationAsB() {
        val s = _uiState.value
        _uiState.update {
            it.copy(
                pointBLat = String.format("%.6f", s.userLat),
                pointBLon = String.format("%.6f", s.userLon),
                elevB = s.userAltitude?.toInt()?.toString() ?: it.elevB
            )
        }
        recomputeDistance()
    }

    fun setPointA(lat: String, lon: String) {
        _uiState.update { it.copy(pointALat = lat, pointALon = lon) }
        recomputeDistance()
    }

    fun setPointB(lat: String, lon: String) {
        _uiState.update { it.copy(pointBLat = lat, pointBLon = lon) }
        recomputeDistance()
    }

    fun setElevA(v: String) {
        _uiState.update { it.copy(elevA = v) }
        recomputeSlope()
        recomputeDistance()
    }

    fun setElevB(v: String) {
        _uiState.update { it.copy(elevB = v) }
        recomputeSlope()
        recomputeDistance()
    }

    private fun recomputeDistance() {
        val s = _uiState.value
        val lat1 = s.pointALat.toDoubleOrNull()
        val lon1 = s.pointALon.toDoubleOrNull()
        val lat2 = s.pointBLat.toDoubleOrNull()
        val lon2 = s.pointBLon.toDoubleOrNull()
        if (lat1 == null || lon1 == null || lat2 == null || lon2 == null) {
            _uiState.update {
                it.copy(
                    estimatedDistanceM = null,
                    estimatedBearing = null,
                    estimatedMinutes = null,
                    naismithMinutes = null
                )
            }
            recomputeSlope()
            return
        }
        val dist = GeoUtils.haversineMeters(lat1, lon1, lat2, lon2)
        val bearing = GeoUtils.bearingDegrees(lat1, lon1, lat2, lon2)
        val mins = GeoUtils.walkingMinutes(dist, s.walkingSpeedKmh.toDouble())
        val e1 = s.elevA.toDoubleOrNull() ?: 0.0
        val e2 = s.elevB.toDoubleOrNull() ?: 0.0
        val gain = (e2 - e1).coerceAtLeast(0.0)
        val nais = GeoUtils.naismithMinutes(dist, gain, s.walkingSpeedKmh.toDouble())
        _uiState.update {
            it.copy(
                estimatedDistanceM = dist,
                estimatedBearing = bearing,
                estimatedMinutes = mins,
                naismithMinutes = nais
            )
        }
        recomputeSlope()
    }

    private fun recomputeSlope() {
        val s = _uiState.value
        val e1 = s.elevA.toDoubleOrNull()
        val e2 = s.elevB.toDoubleOrNull()
        val dist = s.estimatedDistanceM
        if (e1 == null || e2 == null || dist == null || dist < 1.0) {
            _uiState.update { it.copy(slopePercent = null, slopeDegrees = null) }
            return
        }
        val rise = e2 - e1
        val percent = (rise / dist) * 100.0
        val degrees = Math.toDegrees(kotlin.math.atan(rise / dist))
        _uiState.update { it.copy(slopePercent = percent, slopeDegrees = degrees) }
    }

    fun convert(value: String, from: String) {
        val v = value.toDoubleOrNull()
        val result = if (v == null) {
            ""
        } else when (from) {
            "m" -> "${String.format("%.1f", GeoUtils.metersToFeet(v))} ft"
            "ft" -> "${String.format("%.1f", GeoUtils.feetToMeters(v))} m"
            "km" -> "${String.format("%.2f", GeoUtils.kmToMiles(v))} mi"
            "mi" -> "${String.format("%.2f", GeoUtils.milesToKm(v))} km"
            else -> ""
        }
        _uiState.update { it.copy(convertInput = value, convertFrom = from, convertResult = result) }
    }

    fun setChecklistItem(id: String, checked: Boolean) {
        prefs.setChecklistItem(id, checked)
        _uiState.update { it.copy(checklist = prefs.getChecklist()) }
    }

    fun resetChecklist() {
        prefs.resetChecklist()
        _uiState.update { it.copy(checklist = prefs.getChecklist()) }
    }

    fun setPaceDistance(km: String) {
        _uiState.update { it.copy(paceDistanceKm = km) }
        recomputePace()
    }

    fun setPaceHours(h: String) {
        _uiState.update { it.copy(paceHours = h) }
        recomputePace()
    }

    fun setPaceMinutes(m: String) {
        _uiState.update { it.copy(paceMinutes = m) }
        recomputePace()
    }

    private fun recomputePace() {
        val s = _uiState.value
        val km = s.paceDistanceKm.toDoubleOrNull()
        val h = s.paceHours.toIntOrNull() ?: 0
        val m = s.paceMinutes.toIntOrNull() ?: 0
        if (km == null || km <= 0 || (h == 0 && m == 0)) {
            _uiState.update { it.copy(paceResult = "") }
            return
        }
        val totalMin = h * 60.0 + m
        val minPerKm = totalMin / km
        val speed = km / (totalMin / 60.0)
        _uiState.update {
            it.copy(
                paceResult = "${GeoUtils.formatPace(minPerKm)}  ·  ${String.format("%.1f", speed)} کم/س"
            )
        }
    }

    /**
     * Activates full SOS: flashlight SOS pattern + vibration Morse + optional call/share.
     */
    fun activateSos() {
        flashlight.setMode(FlashMode.SOS)
        _uiState.update { it.copy(sosActive = true, flashMode = FlashMode.SOS) }
        startSosVibrate()
    }

    fun deactivateSos() {
        sosVibrateJob?.cancel()
        sosVibrateJob = null
        flashlight.setMode(FlashMode.OFF)
        _uiState.update { it.copy(sosActive = false, flashMode = FlashMode.OFF) }
    }

    private fun startSosVibrate() {
        sosVibrateJob?.cancel()
        val vibrator = getVibrator() ?: return
        sosVibrateJob = viewModelScope.launch {
            val dit = 200L
            val dah = 600L
            val gap = 200L
            val letter = 600L
            val word = 1400L
            while (isActive) {
                repeat(3) {
                    vibrate(vibrator, dit)
                    delay(dit + gap)
                }
                delay(letter)
                repeat(3) {
                    vibrate(vibrator, dah)
                    delay(dah + gap)
                }
                delay(letter)
                repeat(3) {
                    vibrate(vibrator, dit)
                    delay(dit + gap)
                }
                delay(word)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrate(vibrator: Vibrator, ms: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            vibrator.vibrate(ms)
        }
    }

    private fun getVibrator(): Vibrator? {
        val ctx = getApplication<Application>()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ctx.getSystemService<VibratorManager>()?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Vibrator::class.java)
        }
    }

    fun buildShareLocationIntent(): Intent {
        val s = _uiState.value
        val mapsUrl = "https://maps.google.com/?q=${s.userLat},${s.userLon}"
        val body = "${s.emergencyMessage}\n$mapsUrl\n" +
                "Lat: ${s.userLat}, Lon: ${s.userLon}" +
                (s.userAltitude?.let { "\nAlt: ${it.toInt()} m" } ?: "") +
                "\n${s.dmsLat} / ${s.dmsLon}"
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, body)
            putExtra(Intent.EXTRA_SUBJECT, "SOS — PeaksTracker")
        }
    }

    fun buildSmsIntent(): Intent? {
        val s = _uiState.value
        val phone = s.emergencyPhone.ifBlank { return null }
        val mapsUrl = "https://maps.google.com/?q=${s.userLat},${s.userLon}"
        val body = "${s.emergencyMessage}\n$mapsUrl"
        return Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:$phone")
            putExtra("sms_body", body)
        }
    }

    fun buildCallIntent(): Intent? {
        val phone = _uiState.value.emergencyPhone.ifBlank { return null }
        return Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
    }

    fun buildGeoIntent(): Intent {
        val s = _uiState.value
        return Intent(
            Intent.ACTION_VIEW,
            Uri.parse("geo:${s.userLat},${s.userLon}?q=${s.userLat},${s.userLon}(PeaksTracker)")
        )
    }

    override fun onCleared() {
        super.onCleared()
        sosVibrateJob?.cancel()
        flashlight.release()
    }
}

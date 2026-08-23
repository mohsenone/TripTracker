package com.peaks.tracker.data.model

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.ui.graphics.vector.ImageVector
import com.peaks.tracker.R
import com.peaks.tracker.data.util.GeoUtils
import com.peaks.tracker.ui.i18n.AppStrings

data class WeatherSnapshot(
    val tempC: Double,
    val feelsLikeC: Double?,
    val humidityPct: Int?,
    val weatherCode: Int,
    val windKmh: Double,
    val windGustKmh: Double?,
    val windDirDeg: Int,
    val precipitationMm: Double?,
    val cloudPct: Int?,
    val pressureHpa: Double?,
    val isDay: Boolean,
    val fetchedAtMs: Long,
    val lat: Double,
    val lon: Double
) {
    fun conditionLabel(): String = AppStrings.get(WeatherCodes.labelRes(weatherCode))

    fun windFromLabel(): String = GeoUtils.cardinalFa(((windDirDeg % 360) + 360) % 360.0)

    fun windStrengthLabel(): String = AppStrings.get(WeatherCodes.windStrengthRes(windKmh))

    /** Meteorological FROM direction — rotate an arrow this many degrees from north. */
    fun windFromDeg(): Float = ((windDirDeg % 360) + 360) % 360f
}

object WeatherCodes {
    fun labelRes(code: Int): Int = when (code) {
        0 -> R.string.wx_clear
        1 -> R.string.wx_mainly_clear
        2 -> R.string.wx_partly_cloudy
        3 -> R.string.wx_overcast
        45, 48 -> R.string.wx_fog
        in 51..57 -> R.string.wx_drizzle
        in 61..67 -> R.string.wx_rain
        in 71..77 -> R.string.wx_snow
        in 80..82 -> R.string.wx_showers
        in 85..86 -> R.string.wx_snow
        in 95..99 -> R.string.wx_thunder
        else -> R.string.wx_unknown
    }

    fun icon(code: Int, isDay: Boolean): ImageVector = when (code) {
        0, 1 -> if (isDay) Icons.Filled.WbSunny else Icons.Filled.WbCloudy
        2 -> Icons.Filled.WbCloudy
        3 -> Icons.Filled.Cloud
        45, 48 -> Icons.Filled.Cloud
        in 51..67, in 80..82 -> Icons.Filled.WaterDrop
        in 71..77, in 85..86 -> Icons.Filled.AcUnit
        in 95..99 -> Icons.Filled.Thunderstorm
        else -> Icons.Filled.Grain
    }

    fun windStrengthRes(kmh: Double): Int = when {
        kmh < 6 -> R.string.wx_wind_calm
        kmh < 20 -> R.string.wx_wind_light
        kmh < 39 -> R.string.wx_wind_moderate
        kmh < 62 -> R.string.wx_wind_strong
        else -> R.string.wx_wind_gale
    }
}

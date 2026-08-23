package com.peaks.tracker.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peaks.tracker.R
import com.peaks.tracker.data.model.WeatherCodes
import com.peaks.tracker.data.model.WeatherSnapshot
import com.peaks.tracker.ui.components.IconBadge
import com.peaks.tracker.ui.i18n.AppStrings

@Composable
fun WeatherPage(
    modifier: Modifier = Modifier,
    weather: WeatherSnapshot?,
    loading: Boolean,
    gpsOk: Boolean,
    onRefresh: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                AppStrings.get(R.string.weather_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            if (loading) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = AppStrings.get(R.string.weather_refresh))
                }
            }
        }
        if (!gpsOk) {
            Text(
                AppStrings.get(R.string.gps_searching),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Spacer(Modifier.height(12.dp))
        if (weather == null) {
            Text(
                AppStrings.get(R.string.weather_offline),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return
        }

        Icon(
            WeatherCodes.icon(weather.weatherCode, weather.isDay),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(72.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            String.format("%.0f°", weather.tempC),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            weather.conditionLabel(),
            style = MaterialTheme.typography.titleMedium
        )
        weather.feelsLikeC?.let {
            Text(
                AppStrings.get(R.string.weather_feels, String.format("%.0f", it)),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(20.dp))

        WeatherStat(
            icon = { IconBadge(Icons.Filled.Air, MaterialTheme.colorScheme.secondary) },
            title = AppStrings.get(R.string.weather_wind),
            value = String.format("%.0f %s", weather.windKmh, AppStrings.get(R.string.drive_unit_kmh)),
            extra = "${weather.windStrengthLabel()} · ${AppStrings.get(R.string.wx_from, weather.windFromLabel())}"
        ) {
            Icon(
                Icons.Filled.Navigation,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier
                    .size(28.dp)
                    .rotate(weather.windFromDeg())
            )
        }
        weather.windGustKmh?.let { gust ->
            WeatherStat(
                icon = { IconBadge(Icons.Filled.Speed, MaterialTheme.colorScheme.tertiary) },
                title = AppStrings.get(R.string.weather_gust),
                value = String.format("%.0f %s", gust, AppStrings.get(R.string.drive_unit_kmh))
            )
        }
        weather.humidityPct?.let {
            WeatherStat(
                icon = { IconBadge(Icons.Filled.WaterDrop, MaterialTheme.colorScheme.primary) },
                title = AppStrings.get(R.string.weather_humidity),
                value = "$it%"
            )
        }
        weather.pressureHpa?.let {
            WeatherStat(
                icon = { IconBadge(Icons.Filled.Thermostat, MaterialTheme.colorScheme.primary) },
                title = AppStrings.get(R.string.weather_pressure),
                value = String.format("%.0f hPa", it)
            )
        }
        weather.cloudPct?.let {
            WeatherStat(
                icon = { IconBadge(WeatherCodes.icon(3, true), MaterialTheme.colorScheme.secondary) },
                title = AppStrings.get(R.string.weather_cloud),
                value = "$it%"
            )
        }
        weather.precipitationMm?.let {
            WeatherStat(
                icon = { IconBadge(Icons.Filled.WaterDrop, MaterialTheme.colorScheme.tertiary) },
                title = AppStrings.get(R.string.weather_precip),
                value = String.format("%.1f mm", it)
            )
        }
    }
}

@Composable
private fun WeatherStat(
    icon: @Composable () -> Unit,
    title: String,
    value: String,
    extra: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            icon()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                extra?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            trailing?.invoke()
        }
    }
}

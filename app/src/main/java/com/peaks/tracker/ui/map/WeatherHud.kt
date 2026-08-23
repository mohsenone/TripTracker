package com.peaks.tracker.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peaks.tracker.R
import com.peaks.tracker.data.model.WeatherCodes
import com.peaks.tracker.data.model.WeatherSnapshot
import com.peaks.tracker.ui.i18n.AppStrings

@Composable
fun MapWeatherChip(
    weather: WeatherSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .shadow(8.dp, shape)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.18f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            WeatherCodes.icon(weather.weatherCode, weather.isDay),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(26.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                String.format("%.0f°", weather.tempC),
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Text(
                weather.conditionLabel(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(12.dp))
        Icon(
            Icons.Filled.Navigation,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.secondary,
            modifier = Modifier
                .size(16.dp)
                .rotate(weather.windFromDeg())
        )
        Spacer(Modifier.width(4.dp))
        Column {
            Text(
                String.format("%.0f %s", weather.windKmh, AppStrings.get(R.string.drive_unit_kmh)),
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
            Text(
                AppStrings.get(R.string.wx_from, weather.windFromLabel()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
fun DriveWindChip(
    weather: WeatherSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .shadow(8.dp, shape)
            .clip(shape)
            .background(Color(0xF2141A18))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            WeatherCodes.icon(weather.weatherCode, weather.isDay),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                String.format("%.0f°  ·  %.0f %s", weather.tempC, weather.windKmh, AppStrings.get(R.string.drive_unit_kmh)),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Text(
                "${weather.conditionLabel()} · ${AppStrings.get(R.string.wx_from, weather.windFromLabel())}",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 11.sp,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            Icons.Filled.Navigation,
            contentDescription = null,
            tint = Color(0xFF80CBC4),
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .rotate(weather.windFromDeg())
        )
    }
}

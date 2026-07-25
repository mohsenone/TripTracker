package com.peaks.tracker.ui.tools
import com.peaks.tracker.ui.i18n.AppStrings
import com.peaks.tracker.R
import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.min

@Composable
fun SpeedometerPage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onResetTrip: () -> Unit,
    onUnit: (SpeedUnit) -> Unit
) {
    val speed = when (state.speedUnit) {
        SpeedUnit.KMH -> state.speedKmh
        SpeedUnit.MPH -> state.speedMph
        SpeedUnit.KNOTS -> state.speedKnots
    }
    val unitLabel = when (state.speedUnit) {
        SpeedUnit.KMH -> "km/h"
        SpeedUnit.MPH -> "mph"
        SpeedUnit.KNOTS -> "kn"
    }
    val dist = when (state.speedUnit) {
        SpeedUnit.KMH -> state.tripDistanceM / 1000.0
        SpeedUnit.MPH -> state.tripDistanceM / 1609.344
        SpeedUnit.KNOTS -> state.tripDistanceM / 1852.0
    }
    val distUnit = when (state.speedUnit) {
        SpeedUnit.KMH -> "km"
        SpeedUnit.MPH -> "mi"
        SpeedUnit.KNOTS -> "nm"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            String.format("%.1f", speed),
            style = MaterialTheme.typography.displayLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(unitLabel, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            if (state.gpsHasFix) {
                val prov = when (state.locationProvider.lowercase()) {
                    "gps" -> AppStrings.get(R.string.loc_provider_gps)
                    "fused" -> AppStrings.get(R.string.loc_provider_fused)
                    "network" -> AppStrings.get(R.string.loc_provider_network)
                    "passive" -> AppStrings.get(R.string.loc_provider_passive)
                    "last" -> AppStrings.get(R.string.loc_provider_last)
                    else -> state.locationProvider
                }
                AppStrings.get(R.string.fmt_location_provider_acc, prov, state.gpsAccuracy.toInt())
            } else {
                AppStrings.get(R.string.t_cccc84d6be15)
            },
            color = when {
                !state.gpsHasFix -> MaterialTheme.colorScheme.error
                state.locationDegraded -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpeedUnit.entries.forEach { u ->
                FilterChip(
                    selected = state.speedUnit == u,
                    onClick = { onUnit(u) },
                    label = {
                        Text(
                            when (u) {
                                SpeedUnit.KMH -> "km/h"
                                SpeedUnit.MPH -> "mph"
                                SpeedUnit.KNOTS -> "knots"
                            }
                        )
                    }
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        StatCard(
            title = AppStrings.get(R.string.t_b64ede159537),
            value = String.format("%.2f %s", dist, distUnit)
        )
        StatCard(
            title = AppStrings.get(R.string.t_8263bc3931c1),
            value = String.format(
                "%.1f %s",
                when (state.speedUnit) {
                    SpeedUnit.KMH -> state.maxSpeedKmh
                    SpeedUnit.MPH -> state.maxSpeedKmh * 0.621371
                    SpeedUnit.KNOTS -> state.maxSpeedKmh * 0.539957
                },
                unitLabel
            )
        )
        StatCard(
            title = AppStrings.get(R.string.t_846ec3122865),
            value = formatDuration(state.tripDurationMs)
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onResetTrip, modifier = Modifier.fillMaxWidth()) {
            Text(AppStrings.get(R.string.t_8e44e5baf6e3))
        }
    }
}

@Composable
fun LevelerPage(modifier: Modifier = Modifier, state: ToolsUiState) {
    val pitch = state.levelPitch
    val roll = state.levelRoll
    val tilt = state.levelTilt
    val levelOk = tilt < 1.5f

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!state.hasLevelSensor) {
            Text(AppStrings.get(R.string.t_1d014fd55a91), color = MaterialTheme.colorScheme.error)
            return
        }
        Text(
            if (levelOk) AppStrings.get(R.string.t_6581d5fb550a) else AppStrings.get(R.string.fmt_tilt_deg, tilt),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = if (levelOk) Color(0xFF2E7D32) else MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(24.dp))
        Box(
            modifier = Modifier
                .size(260.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val cx = size.width / 2
                val cy = size.height / 2
                val r = min(cx, cy) - 12.dp.toPx()
                drawCircle(
                    color = Color.Gray.copy(alpha = 0.35f),
                    radius = r,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.dp.toPx())
                )
                // Crosshair
                drawLine(Color.Gray, Offset(cx - r, cy), Offset(cx + r, cy), 1.5f)
                drawLine(Color.Gray, Offset(cx, cy - r), Offset(cx, cy + r), 1.5f)
                // Bubble offset from roll/pitch (clamp visual)
                val maxOffset = r * 0.75f
                val ox = (roll / 45f).coerceIn(-1f, 1f) * maxOffset
                val oy = (-pitch / 45f).coerceIn(-1f, 1f) * maxOffset
                drawCircle(
                    color = if (levelOk) Color(0xFF43A047) else Color(0xFFE53935),
                    radius = 22.dp.toPx(),
                    center = Offset(cx + ox, cy + oy)
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        StatCard(AppStrings.get(R.string.t_09cfb1f0f7b7), String.format("%.1f°", pitch))
        StatCard(AppStrings.get(R.string.t_65538dfdedc8), String.format("%.1f°", roll))
        Text(
            AppStrings.get(R.string.t_9570bb2fce34),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

@Composable
fun MyPinPage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onRefreshAddress: () -> Unit,
    onShare: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val pinText = buildString {
        appendLine("Lat: ${String.format("%.6f", state.userLat)}")
        appendLine("Lon: ${String.format("%.6f", state.userLon)}")
        state.userAltitude?.let { appendLine("Alt: ${it.toInt()} m") }
        appendLine(state.dmsLat)
        appendLine(state.dmsLon)
        if (state.pinAddress.isNotBlank()) appendLine(state.pinAddress)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Icon(
            Icons.Filled.MyLocation,
            null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(48.dp)
                .align(Alignment.CenterHorizontally)
        )
        Spacer(Modifier.height(12.dp))
        StatCard(AppStrings.get(R.string.t_08d0f791f0f2), String.format("%.6f", state.userLat))
        StatCard(AppStrings.get(R.string.t_9c340ed9c04a), String.format("%.6f", state.userLon))
        StatCard("DMS", "${state.dmsLat}\n${state.dmsLon}")
        StatCard(
            AppStrings.get(R.string.t_ddeb8af81afd),
            state.userAltitude?.let { "${it.toInt()} m" } ?: "—"
        )
        StatCard(
            AppStrings.get(R.string.t_fb4adc112e6d),
            if (state.gpsHasFix) "±${state.gpsAccuracy.toInt()} m" else AppStrings.get(R.string.t_f978174e523a)
        )
        Spacer(Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        AppStrings.get(R.string.t_b1070e2b698e),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onRefreshAddress) {
                        Icon(Icons.Filled.Refresh, AppStrings.get(R.string.t_7802c9034e91))
                    }
                }
                if (state.pinAddressLoading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(AppStrings.get(R.string.t_8e023d5267dc), style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        state.pinAddress.ifBlank { AppStrings.get(R.string.t_0bc03aab024d) },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { clipboard.setText(AnnotatedString(pinText.trim())) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(AppStrings.get(R.string.t_1f5deed28163))
            }
            Button(onClick = onShare, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Share, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(AppStrings.get(R.string.t_2b0e75609877))
            }
        }
    }
}

@Composable
fun AirPressurePage(modifier: Modifier = Modifier, state: ToolsUiState) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!state.hasPressureSensor) {
            Text(
                AppStrings.get(R.string.t_ec902bf343a3),
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
            return
        }
        Text(
            String.format("%.1f", state.pressureHpa),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(AppStrings.get(R.string.t_1944d0ac41ea), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(20.dp))
        StatCard(AppStrings.get(R.string.t_9022285cd3dc), String.format("%.4f atm", state.pressureAtm))
        StatCard(AppStrings.get(R.string.t_3756f1ddbb0b), String.format("%.0f m", state.pressureAltitudeM))
        StatCard(
            AppStrings.get(R.string.t_ddeb8af81afd),
            state.userAltitude?.let { "${it.toInt()} m" } ?: "—"
        )
        Text(
            AppStrings.get(R.string.t_ebd9074a9e58),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp)
        )
    }
}

@Composable
fun SignalStrengthPage(modifier: Modifier = Modifier, state: ToolsUiState) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(AppStrings.get(R.string.t_e1c2504b185b), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        StatCard("SSID", state.wifiSsid ?: AppStrings.get(R.string.t_c5f0b2f0d4e4))
        StatCard(
            AppStrings.get(R.string.t_57056bd56ac5),
            state.wifiRssiDbm?.let { "$it dBm · ${rssiQuality(it)}" } ?: "—"
        )
        StatCard(
            AppStrings.get(R.string.t_e440977e9004),
            state.wifiLinkMbps?.let { "$it Mbps" } ?: "—"
        )
        Spacer(Modifier.height(16.dp))
        Text(AppStrings.get(R.string.t_1c52ffffbc94), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        StatCard(AppStrings.get(R.string.t_81dea32e34cb), state.cellNetworkType ?: "—")
        StatCard(
            AppStrings.get(R.string.t_3b829c79d69f),
            when {
                state.cellDbm != null -> "${state.cellDbm} dBm"
                state.cellLevel != null -> AppStrings.get(R.string.fmt_signal_level, state.cellLevel)
                else -> "—"
            }
        )
        Text(
            AppStrings.get(R.string.t_b53bce3c454f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

@Composable
fun MetalDetectorPage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onCalibrate: () -> Unit
) {
    val delta = state.magnetuT - state.magnetBaselineuT
    val intensity = (kotlin.math.abs(delta) / 80f).coerceIn(0f, 1f)
    val barColor = when {
        intensity > 0.7f -> Color(0xFFC62828)
        intensity > 0.35f -> Color(0xFFEF6C00)
        else -> Color(0xFF2E7D32)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!state.hasMagnetSensor) {
            Text(AppStrings.get(R.string.t_be6b1d66848b), color = MaterialTheme.colorScheme.error)
            return
        }
        Text(
            String.format("%.1f µT", state.magnetuT),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold
        )
        Text(AppStrings.get(R.string.t_a8c49727ef43), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        StatCard(AppStrings.get(R.string.t_300f7933afb6), String.format("%.1f µT", state.magnetBaselineuT))
        StatCard(AppStrings.get(R.string.t_60e3daa65b50), String.format("%+.1f µT", delta))
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = { intensity },
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round
        )
        Text(
            when {
                intensity > 0.7f -> AppStrings.get(R.string.t_7ee5af7e44e2)
                intensity > 0.35f -> AppStrings.get(R.string.t_7a018c69514e)
                else -> AppStrings.get(R.string.t_dc46b9c9b176)
            },
            color = barColor,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp)
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onCalibrate, modifier = Modifier.fillMaxWidth()) {
            Text(AppStrings.get(R.string.t_ce0c136b84c8))
        }
        Text(
            AppStrings.get(R.string.t_10e8b97241d9),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

@Composable
fun StepsPage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onReset: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!state.hasStepSensor) {
            Text(
                AppStrings.get(R.string.t_97d731cc7600),
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
            return
        }
        Text(
            "${state.sessionSteps}",
            style = MaterialTheme.typography.displayLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(AppStrings.get(R.string.t_c968820944a8), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(20.dp))
        StatCard(AppStrings.get(R.string.t_c19c8eea6145), String.format("%.2f km", state.sessionDistanceKm))
        StatCard(AppStrings.get(R.string.t_62a43492e15e), String.format("%.0f kcal", state.sessionCalories))
        StatCard(AppStrings.get(R.string.t_2f36a1dcdba6), "${state.stepsSinceBoot}")
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
            Text(AppStrings.get(R.string.t_fcfdc3b17295))
        }
        Text(
            AppStrings.get(R.string.t_be6248314c5a),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

@Composable
private fun StatCard(title: String, value: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
    else String.format("%02d:%02d", m, s)
}

private fun rssiQuality(dbm: Int): String = when {
    dbm >= -50 -> AppStrings.get(R.string.t_e7bcaee5ccc8)
    dbm >= -60 -> AppStrings.get(R.string.t_aacb48ec6a14)
    dbm >= -70 -> AppStrings.get(R.string.t_1418425392c1)
    dbm >= -80 -> AppStrings.get(R.string.t_76593a0584dc)
    else -> AppStrings.get(R.string.t_42feb496d23c)
}

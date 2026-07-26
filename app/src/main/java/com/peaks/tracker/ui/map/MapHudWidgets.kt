package com.peaks.tracker.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peaks.tracker.R
import kotlin.math.cos
import kotlin.math.sin

/**
 * Optional floating map widgets. Compact, glass-style readouts + redesigned
 * location button and compass rose with north marker.
 */

/** Screen corner for HUD widgets. */
enum class HudCorner(val key: String) {
    TOP_START("top_start"),
    TOP_END("top_end"),
    BOTTOM_START("bottom_start"),
    BOTTOM_END("bottom_end");

    companion object {
        fun fromKey(key: String): HudCorner = values().firstOrNull { it.key == key } ?: BOTTOM_END
    }
}

@Composable
fun MapHudWidgets(
    showCompass: Boolean,
    showAltitude: Boolean,
    showSpeed: Boolean,
    showMyLocation: Boolean,
    compassDeg: Float?,
    altitudeM: Double?,
    speedKmh: Double?,
    gpsOk: Boolean,
    onMyLocation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val anyReadout = showCompass || showAltitude || showSpeed
    if (!anyReadout && !showMyLocation) return

    Column(
        modifier = modifier.wrapContentSize(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showCompass && compassDeg != null) {
            CompassRoseWidget(
                degrees = compassDeg,
                contentDescription = stringResource(R.string.compass_description, 
                    ((compassDeg % 360) + 360).toInt() % 360
                ),
                modifier = Modifier.size(88.dp)
            )
        }

        if (showAltitude || showSpeed) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 4.dp,
                shadowElevation = 3.dp,
                modifier = Modifier.wrapContentSize()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showAltitude) {
                        HudRow(
                            icon = {
                                Icon(
                                    Icons.Filled.Terrain,
                                    contentDescription = null, // decorative, label present
                                    tint = Color(0xFF2E7D32),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            label = stringResource(R.string.elevation),
                            value = altitudeM?.let {
                                "${it.toInt()} ${stringResource(R.string.meters_unit)}"
                            } ?: "—"
                        )
                    }
                    if (showSpeed) {
                        HudRow(
                            icon = {
                                Icon(
                                    Icons.Filled.Speed,
                                    contentDescription = null, // decorative, label present
                                    tint = Color(0xFF1565C0),
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            label = stringResource(R.string.speed),
                            value = speedKmh?.let {
                                String.format("%.1f %s", it, stringResource(R.string.kmh))
                            } ?: "—"
                        )
                    }
                    Text(
                        if (gpsOk) stringResource(R.string.gps_fix)
                        else stringResource(R.string.gps_searching),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (gpsOk) Color(0xFF2E7D32)
                        else MaterialTheme.colorScheme.error,
                        fontSize = 10.sp
                    )
                }
            }
        }

        if (showMyLocation) {
            MyLocationButton(
                gpsOk = gpsOk,
                onClick = onMyLocation,
                contentDescription = stringResource(R.string.my_location)
            )
        }
    }
}

/** Circular glass location control — cleaner than a stock FAB. */
@Composable
private fun MyLocationButton(
    gpsOk: Boolean,
    onClick: () -> Unit,
    contentDescription: String
) {
    val ring = if (gpsOk) Color(0xFF1E88E5) else Color(0xFF90A4AE)
    val fill = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    Box(
        modifier = Modifier
            .size(54.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(fill, fill.copy(alpha = 0.92f))
                )
            )
            .border(2.dp, ring.copy(alpha = 0.85f), CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .semantics { this.contentDescription = contentDescription }
    ) {
        // Soft outer glow ring
        Box(
            Modifier
                .size(40.dp)
                .border(1.dp, ring.copy(alpha = 0.25f), CircleShape)
        )
        Icon(
            imageVector = Icons.Filled.MyLocation,
            contentDescription = stringResource(R.string.my_location), // Keep for TalkBack fallback
            tint = ring,
            modifier = Modifier.size(26.dp)
        )
    }
}

/** 
 * Compass dial: fixed "N" at top of the rose, dial rotates opposite heading
 * so north always points to magnetic/true north relative to the device.
 */
@Composable
private fun CompassRoseWidget(
    degrees: Float,
    contentDescription: String, // Description like "Compass, 45 degrees"
    modifier: Modifier = Modifier
) {
    val surface = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    val onSurface = MaterialTheme.colorScheme.onSurface
    val northRed = Color(0xFFE53935)
    val tick = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)

    Box(
        modifier = modifier
            .semantics { 
                this.contentDescription = contentDescription
            }
            .shadow(5.dp, CircleShape)
            .clip(CircleShape)
            .background(surface)
            .border(1.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val c = size.center
            val r = size.minDimension / 2f

            // Outer ring
            drawCircle(
                color = Color(0x331E88E5),
                radius = r,
                center = c,
                style = Stroke(width = 3f)
            )

            // Rotate dial so that north (0°) of the dial points to world north.
            // Device heading = degrees clockwise from north → rotate dial by -degrees.
            rotate(degrees = -degrees, pivot = c) {
                // Cardinal ticks
                for (i in 0 until 36) {
                    val a = Math.toRadians(i * 10.0)
                    val major = i % 9 == 0
                    val outer = r * 0.92f
                    val inner = if (major) r * 0.72f else r * 0.82f
                    val sx = c.x + cos(a - Math.PI / 2).toFloat() * outer
                    val sy = c.y + sin(a - Math.PI / 2).toFloat() * outer
                    val ex = c.x + cos(a - Math.PI / 2).toFloat() * inner
                    val ey = c.y + sin(a - Math.PI / 2).toFloat() * inner
                    drawLine(
                        color = if (major) onSurface.copy(alpha = 0.55f) else tick,
                        start = Offset(sx, sy),
                        end = Offset(ex, ey),
                        strokeWidth = if (major) 2.4f else 1.2f,
                        cap = StrokeCap.Round
                    )
                }

                // North needle (red triangle pointing up = north on dial)
                val needle = Path().apply {
                    moveTo(c.x, c.y - r * 0.68f)
                    lineTo(c.x - r * 0.12f, c.y + r * 0.08f)
                    lineTo(c.x + r * 0.12f, c.y + r * 0.08f)
                    close()
                }
                drawPath(needle, northRed)

                // South stub
                val south = Path().apply {
                    moveTo(c.x, c.y + r * 0.55f)
                    lineTo(c.x - r * 0.09f, c.y - r * 0.02f)
                    lineTo(c.x + r * 0.09f, c.y - r * 0.02f)
                    close()
                }
                drawPath(south, onSurface.copy(alpha = 0.35f))
            }

            // Fixed hub
            drawCircle(color = onSurface.copy(alpha = 0.9f), radius = 5f, center = c)
            drawCircle(color = surface, radius = 2.5f, center = c)
        }

        // Fixed "N" badge at top of widget (screen-north cue)
        Text(
            text = "N",
            color = northRed,
            fontWeight = FontWeight.Black,
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 4.dp)
        )

        // Degree readout
        Text(
            text = "${((degrees % 360f) + 360f).toInt() % 360}°",
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            color = onSurface,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 6.dp)
        )
    }
}

@Composable
private fun HudRow(
    icon: @Composable () -> Unit,
    label: String,
    value: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.wrapContentSize()
    ) {
        icon()
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp
            )
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
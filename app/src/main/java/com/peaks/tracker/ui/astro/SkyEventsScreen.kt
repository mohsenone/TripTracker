package com.peaks.tracker.ui.astro

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.peaks.tracker.data.astro.SkyCalculator
import com.peaks.tracker.data.astro.SkyEvent
import com.peaks.tracker.data.astro.SkyEventType
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val EVENT_COLOR = mapOf(
    SkyEventType.METEOR to Color(0xFF7E57C2),
    SkyEventType.PLANET to Color(0xFF0097A7),
    SkyEventType.SOLAR_ECLIPSE to Color(0xFFF9A825),
    SkyEventType.LUNAR_ECLIPSE to Color(0xFF3949AB)
)

private val EVENT_LABEL = mapOf(
    SkyEventType.METEOR to "بارش شهابی",
    SkyEventType.PLANET to "سیاره",
    SkyEventType.SOLAR_ECLIPSE to "خورشید‌گرفتگی",
    SkyEventType.LUNAR_ECLIPSE to "ماه‌گرفتگی"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkyEventsScreen(onBack: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val events = remember {
        SkyCalculator.upcoming(
            from = LocalDate.now(zone).toEpochDay(),
            days = 90,
            zone = zone,
            userLat = 35.7,
            userLon = 51.4
        )
    }
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEE d MMM yyyy") }
    val locale = java.util.Locale("fa")

    Box(Modifier.fillMaxSize().background(Color(0xFF0B1C33))) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 72.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "رویدادهای نجومی پیشِ رو",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "شهاب‌باران، سیاره‌ها و کسوف/خسوف در ۹۰ روز آینده",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f)
                )
                Spacer(Modifier.requiredSize(4.dp))
            }
            items(events, key = { "${it.type}-${it.epochDay}-${it.titleFa}" }) { ev ->
                EventCard(ev, dateFmt, locale)
            }
            if (events.isEmpty()) {
                item {
                    Text("در این بازه رویداد خاصی نیست.", color = Color.White)
                }
            }
        }

        FilledIconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(12.dp)
                .size(48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            Icon(Icons.Filled.ArrowBack, contentDescription = "بازگشت")
        }
    }
}

@Composable
private fun EventCard(ev: SkyEvent, dateFmt: DateTimeFormatter, locale: java.util.Locale) {
    val color = EVENT_COLOR[ev.type] ?: Color.Gray
    val dateStr = remember(ev) {
        dateFmt.withLocale(locale).format(
            java.time.ZonedDateTime.of(LocalDate.ofEpochDay(ev.epochDay).atStartOfDay(), java.time.ZoneId.of("UTC"))
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF152A40).copy(alpha = 0.96f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .requiredSize(12.dp)
                        .background(color, CircleShape)
                )
                Spacer(Modifier.requiredSize(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        ev.titleFa,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "$dateStr · ${EVENT_LABEL[ev.type] ?: ""}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.75f)
                    )
                }
                Icon(
                    Icons.Filled.Star,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.requiredSize(18.dp)
                )
            }
            Spacer(Modifier.requiredSize(8.dp))
            Text(ev.detailFa, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
            ev.moonInterference?.let { moon ->
                Spacer(Modifier.requiredSize(6.dp))
                Text(
                    "نور ماه: $moon٪",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (moon <= 30) Color(0xFF81C784) else if (moon <= 60) Color(0xFFFDD835) else Color(0xFFE57373)
                )
            }
            Spacer(Modifier.requiredSize(6.dp))
            Text(
                "📍 ${ev.bestRegionFa}",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF80CBC4)
            )
        }
    }
}
package com.peaks.tracker.ui.tools

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peaks.tracker.BuildConfig
import com.peaks.tracker.data.sensors.FlashMode
import com.peaks.tracker.data.util.GeoUtils
import com.peaks.tracker.data.util.PrefsManager
import com.peaks.tracker.data.util.SunCalculator
import com.peaks.tracker.ui.theme.CompassRose
import com.peaks.tracker.ui.theme.EmergencyRed
import com.peaks.tracker.ui.theme.ThemeMode
import kotlin.math.cos
import kotlin.math.sin
import android.content.Context
import java.io.File

enum class ToolPage {
    HUB, COMPASS, FLASHLIGHT, SOS, DISTANCE, ALTIMETER,
    CONVERTER, SUN, CHECKLIST, PACE, SETTINGS, OFFLINE_MAPS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(
    onBack: () -> Unit,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    viewModel: ToolsViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var page by remember { mutableStateOf(ToolPage.HUB) }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (page) {
                            ToolPage.HUB -> "ابزارهای کوهنوردی"
                            ToolPage.COMPASS -> "قطب‌نما"
                            ToolPage.FLASHLIGHT -> "چراغ‌قوه"
                            ToolPage.SOS -> "اضطراری SOS"
                            ToolPage.DISTANCE -> "تخمین مسافت"
                            ToolPage.ALTIMETER -> "ارتفاع‌سنج"
                            ToolPage.CONVERTER -> "تبدیل واحد"
                            ToolPage.SUN -> "طلوع و غروب"
                            ToolPage.CHECKLIST -> "چک‌لیست سفر"
                            ToolPage.PACE -> "ماشین‌حساب pace"
                            ToolPage.SETTINGS -> "تنظیمات"
                            ToolPage.OFFLINE_MAPS -> "نقشه‌های آفلاین"
                        }
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (page == ToolPage.HUB) onBack() else page = ToolPage.HUB
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (page == ToolPage.SOS) EmergencyRed
                    else MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { padding ->
        when (page) {
            ToolPage.HUB -> ToolsHub(
                modifier = Modifier.padding(padding),
                onOpen = { page = it },
                sosActive = state.sosActive
            )
            ToolPage.COMPASS -> CompassPage(
                modifier = Modifier.padding(padding),
                state = state
            )
            ToolPage.FLASHLIGHT -> FlashlightPage(
                modifier = Modifier.padding(padding),
                state = state,
                onMode = viewModel::setFlashMode
            )
            ToolPage.SOS -> SosPage(
                modifier = Modifier.padding(padding),
                state = state,
                onActivate = viewModel::activateSos,
                onDeactivate = viewModel::deactivateSos,
                onPhoneChange = viewModel::setEmergencyPhone,
                onMessageChange = viewModel::setEmergencyMessage,
                onShare = {
                    context.startActivity(
                        Intent.createChooser(viewModel.buildShareLocationIntent(), "اشتراک موقعیت")
                    )
                },
                onSms = {
                    viewModel.buildSmsIntent()?.let { context.startActivity(it) }
                },
                onCall = {
                    viewModel.buildCallIntent()?.let { context.startActivity(it) }
                },
                onMap = {
                    try {
                        context.startActivity(viewModel.buildGeoIntent())
                    } catch (_: Exception) { }
                }
            )
            ToolPage.DISTANCE -> DistancePage(
                modifier = Modifier.padding(padding),
                state = state,
                onPointA = viewModel::setPointA,
                onPointB = viewModel::setPointB,
                onElevA = viewModel::setElevA,
                onElevB = viewModel::setElevB,
                onMyA = viewModel::useMyLocationAsA,
                onMyB = viewModel::useMyLocationAsB,
                onSpeed = viewModel::setWalkingSpeed
            )
            ToolPage.ALTIMETER -> AltimeterPage(
                modifier = Modifier.padding(padding),
                state = state
            )
            ToolPage.CONVERTER -> ConverterPage(
                modifier = Modifier.padding(padding),
                state = state,
                onConvert = viewModel::convert
            )
            ToolPage.SUN -> SunPage(
                modifier = Modifier.padding(padding),
                state = state
            )
            ToolPage.CHECKLIST -> ChecklistPage(
                modifier = Modifier.padding(padding),
                state = state,
                onToggle = viewModel::setChecklistItem,
                onReset = viewModel::resetChecklist
            )
            ToolPage.PACE -> PacePage(
                modifier = Modifier.padding(padding),
                state = state,
                onDistance = viewModel::setPaceDistance,
                onHours = viewModel::setPaceHours,
                onMinutes = viewModel::setPaceMinutes
            )
            ToolPage.SETTINGS -> SettingsPage(
                modifier = Modifier.padding(padding),
                themeMode = themeMode,
                onThemeChange = onThemeChange,
                walkingSpeed = state.walkingSpeedKmh,
                onSpeed = viewModel::setWalkingSpeed
            )
            ToolPage.OFFLINE_MAPS -> OfflineMapsPage(
                modifier = Modifier.padding(padding),
                context = context,
                userLat = state.userLat,
                userLon = state.userLon
            )
        }
    }
}

@Composable
private fun ToolsHub(
    modifier: Modifier = Modifier,
    onOpen: (ToolPage) -> Unit,
    sosActive: Boolean
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "ابزارهای فضای باز",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ToolTile(
            title = "قطب‌نمای دیجیتال",
            subtitle = "جهت‌یابی با سنسور مغناطیسی",
            icon = Icons.Filled.Explore,
            color = Color(0xFF1565C0),
            onClick = { onOpen(ToolPage.COMPASS) }
        )
        ToolTile(
            title = "چراغ‌قوه چندحالته",
            subtitle = "عادی · SOS · چشمک‌زن · فانوس",
            icon = Icons.Filled.FlashlightOn,
            color = Color(0xFFF9A825),
            onClick = { onOpen(ToolPage.FLASHLIGHT) }
        )
        ToolTile(
            title = if (sosActive) "SOS فعال ⚠" else "دکمه اضطراری SOS",
            subtitle = "چراغ + لرزش + اشتراک موقعیت",
            icon = Icons.Filled.Sos,
            color = EmergencyRed,
            onClick = { onOpen(ToolPage.SOS) }
        )
        ToolTile(
            title = "تخمین‌گر مسافت",
            subtitle = "فاصله، سمت، Naismith و شیب",
            icon = Icons.Filled.Straighten,
            color = Color(0xFF00897B),
            onClick = { onOpen(ToolPage.DISTANCE) }
        )
        ToolTile(
            title = "ارتفاع‌سنج + مختصات",
            subtitle = "GPS، DMS و دقت موقعیت",
            icon = Icons.Filled.Terrain,
            color = Color(0xFF6A1B9A),
            onClick = { onOpen(ToolPage.ALTIMETER) }
        )
        ToolTile(
            title = "طلوع / غروب خورشید",
            subtitle = "ساعات طلایی برای برنامه‌ریزی",
            icon = Icons.Filled.WbTwilight,
            color = Color(0xFFEF6C00),
            onClick = { onOpen(ToolPage.SUN) }
        )
        ToolTile(
            title = "چک‌لیست سفر",
            subtitle = "آماده‌سازی قبل از حرکت",
            icon = Icons.Filled.Checklist,
            color = Color(0xFF2E7D32),
            onClick = { onOpen(ToolPage.CHECKLIST) }
        )
        ToolTile(
            title = "ماشین‌حساب pace",
            subtitle = "سرعت و زمان بر کیلومتر",
            icon = Icons.Filled.Speed,
            color = Color(0xFF00838F),
            onClick = { onOpen(ToolPage.PACE) }
        )
        ToolTile(
            title = "تبدیل واحد",
            subtitle = "متر/فوت · کیلومتر/مایل",
            icon = Icons.Filled.SwapHoriz,
            color = Color(0xFF5D4037),
            onClick = { onOpen(ToolPage.CONVERTER) }
        )
        ToolTile(
            title = "تنظیمات و تم",
            subtitle = "روشن / تاریک / سیستم",
            icon = Icons.Filled.Settings,
            color = MaterialTheme.colorScheme.primary,
            onClick = { onOpen(ToolPage.SETTINGS) }
        )
    }
}

@Composable
private fun ToolTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(color.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = color, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Filled.ChevronLeft, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CompassPage(modifier: Modifier = Modifier, state: ToolsUiState) {
    val azimuth = state.compass.azimuthDegrees
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!state.hasCompass && !state.compass.hasSensor) {
            Text("قطب‌نما در این دستگاه پشتیبانی نمی‌شود", color = MaterialTheme.colorScheme.error)
            return
        }
        Spacer(Modifier.height(16.dp))
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(280.dp)) {
            CompassRoseCanvas(azimuth = azimuth)
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "${azimuth.toInt()}°",
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            GeoUtils.cardinalFa(azimuth.toDouble()),
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(8.dp))
        val accLabel = when (state.compass.accuracy) {
            3 -> "دقت عالی"
            2 -> "دقت متوسط"
            1 -> "دقت پایین — کالیبره کنید"
            else -> "کالیبراسیون لازم"
        }
        Text(accLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        AssistChip(
            onClick = {},
            label = {
                Text(
                    if (state.gpsHasFix) "GPS: ±${state.gpsAccuracy.toInt()}م"
                    else "بدون GPS"
                )
            },
            leadingIcon = {
                Icon(
                    if (state.gpsHasFix) Icons.Filled.GpsFixed else Icons.Filled.GpsNotFixed,
                    null
                )
            }
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "دستگاه را به شکل عدد ۸ حرکت دهید تا قطب‌نما کالیبره شود.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun CompassRoseCanvas(azimuth: Float) {
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier = Modifier.fillMaxSize()) {
        val cx = size.width / 2
        val cy = size.height / 2
        val r = size.minDimension / 2 * 0.92f

        rotate(degrees = -azimuth, pivot = Offset(cx, cy)) {
            drawCircle(color = surfaceVariant, radius = r, center = Offset(cx, cy))
            drawCircle(
                color = primary,
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(width = 4.dp.toPx())
            )
            for (i in 0 until 36) {
                val angle = Math.toRadians((i * 10).toDouble())
                val outer = r - 4.dp.toPx()
                val inner = if (i % 3 == 0) r - 22.dp.toPx() else r - 12.dp.toPx()
                val sx = cx + cos(angle - Math.PI / 2).toFloat() * inner
                val sy = cy + sin(angle - Math.PI / 2).toFloat() * inner
                val ex = cx + cos(angle - Math.PI / 2).toFloat() * outer
                val ey = cy + sin(angle - Math.PI / 2).toFloat() * outer
                drawLine(
                    color = if (i == 0) CompassRose else onSurface.copy(alpha = 0.5f),
                    start = Offset(sx, sy),
                    end = Offset(ex, ey),
                    strokeWidth = if (i % 3 == 0) 4f else 2f,
                    cap = StrokeCap.Round
                )
            }
            val tipY = cy - r + 28.dp.toPx()
            drawLine(
                color = CompassRose,
                start = Offset(cx, cy + 20.dp.toPx()),
                end = Offset(cx, tipY),
                strokeWidth = 8.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = onSurface.copy(alpha = 0.35f),
                start = Offset(cx, cy - 20.dp.toPx()),
                end = Offset(cx, cy + r - 28.dp.toPx()),
                strokeWidth = 6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        drawCircle(color = primary, radius = 10.dp.toPx(), center = Offset(cx, cy))
        drawCircle(color = Color.White, radius = 4.dp.toPx(), center = Offset(cx, cy))
        val triTop = Offset(cx, 8.dp.toPx())
        drawLine(primary, Offset(cx - 10.dp.toPx(), 22.dp.toPx()), triTop, 4.dp.toPx())
        drawLine(primary, Offset(cx + 10.dp.toPx(), 22.dp.toPx()), triTop, 4.dp.toPx())
    }
}

@Composable
private fun FlashlightPage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onMode: (FlashMode) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!state.hasFlash) {
            Text("چراغ‌قوه در این دستگاه موجود نیست", color = MaterialTheme.colorScheme.error)
            return
        }
        Icon(
            Icons.Filled.FlashlightOn,
            null,
            modifier = Modifier.size(72.dp),
            tint = if (state.flashMode != FlashMode.OFF)
                Color(0xFFFFEB3B) else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            when (state.flashMode) {
                FlashMode.OFF -> "خاموش"
                FlashMode.NORMAL -> "روشن (عادی)"
                FlashMode.SOS -> "SOS (مورس)"
                FlashMode.STROBE -> "چشمک‌زن سریع"
                FlashMode.BEACON -> "فانوس (بیکن)"
            },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        FlashMode.entries.forEach { mode ->
            val label = when (mode) {
                FlashMode.OFF -> "خاموش"
                FlashMode.NORMAL -> "عادی — روشن ثابت"
                FlashMode.SOS -> "SOS — ··· ——— ···"
                FlashMode.STROBE -> "Strobe — چشمک سریع"
                FlashMode.BEACON -> "Beacon — سیگنال آهسته"
            }
            FilterChip(
                selected = state.flashMode == mode,
                onClick = { onMode(mode) },
                label = { Text(label) },
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = {
                    if (state.flashMode == mode) Icon(Icons.Filled.Check, null)
                }
            )
        }
        Text(
            "در حالت SOS و Beacon باتری بیشتری مصرف می‌شود. پس از اتمام استفاده خاموش کنید.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SosPage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onActivate: () -> Unit,
    onDeactivate: () -> Unit,
    onPhoneChange: (String) -> Unit,
    onMessageChange: (String) -> Unit,
    onShare: () -> Unit,
    onSms: () -> Unit,
    onCall: () -> Unit,
    onMap: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "در مواقع اضطراری از این بخش استفاده کنید",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Button(
            onClick = { if (state.sosActive) onDeactivate() else onActivate() },
            modifier = Modifier.size(160.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.sosActive) Color(0xFFB71C1C) else EmergencyRed
            )
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Sos, null, modifier = Modifier.size(48.dp))
                Text(
                    if (state.sosActive) "توقف SOS" else "فعال‌سازی SOS",
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        }

        if (state.sosActive) {
            Text(
                "چراغ‌قوه و لرزش در الگوی SOS فعال است",
                color = EmergencyRed,
                fontWeight = FontWeight.Bold
            )
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("موقعیت فعلی", fontWeight = FontWeight.Bold)
                Text(
                    if (state.gpsHasFix)
                        String.format("%.5f, %.5f  (±%dm)", state.userLat, state.userLon, state.gpsAccuracy.toInt())
                    else
                        "GPS در دسترس نیست — آخرین مختصات: ${String.format("%.5f, %.5f", state.userLat, state.userLon)}"
                )
                if (state.dmsLat.isNotBlank()) {
                    Text("${state.dmsLat}  /  ${state.dmsLon}", style = MaterialTheme.typography.bodySmall)
                }
                state.userAltitude?.let {
                    Text("ارتفاع: ${it.toInt()} متر")
                }
            }
        }

        OutlinedTextField(
            value = state.emergencyPhone,
            onValueChange = onPhoneChange,
            label = { Text("شماره اضطراری") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            leadingIcon = { Icon(Icons.Filled.Phone, null) }
        )
        OutlinedTextField(
            value = state.emergencyMessage,
            onValueChange = onMessageChange,
            label = { Text("پیام اضطراری") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2
        )

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onShare, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Share, null)
                Spacer(Modifier.width(4.dp))
                Text("اشتراک")
            }
            OutlinedButton(onClick = onSms, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Sms, null)
                Spacer(Modifier.width(4.dp))
                Text("پیامک")
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCall, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Call, null)
                Spacer(Modifier.width(4.dp))
                Text("تماس")
            }
            OutlinedButton(onClick = onMap, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Map, null)
                Spacer(Modifier.width(4.dp))
                Text("نقشه")
            }
        }

        Text(
            "اورژانس ایران: ۱۱۵ · هلال‌احمر: ۱۱۲ · پلیس: ۱۱۰",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DistancePage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onPointA: (String, String) -> Unit,
    onPointB: (String, String) -> Unit,
    onElevA: (String) -> Unit,
    onElevB: (String) -> Unit,
    onMyA: () -> Unit,
    onMyB: () -> Unit,
    onSpeed: (Float) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("نقطه A (مبدا)", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.pointALat,
                onValueChange = { onPointA(it, state.pointALon) },
                label = { Text("عرض") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            OutlinedTextField(
                value = state.pointALon,
                onValueChange = { onPointA(state.pointALat, it) },
                label = { Text("طول") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.elevA,
                onValueChange = onElevA,
                label = { Text("ارتفاع A (م)") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            TextButton(onClick = onMyA) { Text("موقعیت من") }
        }

        Text("نقطه B (مقصد)", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.pointBLat,
                onValueChange = { onPointB(it, state.pointBLon) },
                label = { Text("عرض") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            OutlinedTextField(
                value = state.pointBLon,
                onValueChange = { onPointB(state.pointBLat, it) },
                label = { Text("طول") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.elevB,
                onValueChange = onElevB,
                label = { Text("ارتفاع B (م)") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            TextButton(onClick = onMyB) { Text("موقعیت من") }
        }

        Text("سرعت پیاده‌روی: ${String.format("%.1f", state.walkingSpeedKmh)} کم/س", fontWeight = FontWeight.Medium)
        Slider(
            value = state.walkingSpeedKmh,
            onValueChange = onSpeed,
            valueRange = 1f..10f,
            steps = 17
        )

        state.estimatedDistanceM?.let { dist ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("نتیجه", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text("مسافت: ${GeoUtils.formatDistance(dist)}")
                    state.estimatedBearing?.let {
                        Text("سمت: ${it.toInt()}° (${GeoUtils.cardinalFa(it)})")
                    }
                    state.estimatedMinutes?.let {
                        Text("زمان تقریبی پیاده: ${GeoUtils.formatDurationMinutes(it)}")
                    }
                    state.naismithMinutes?.let {
                        Text("Naismith (با صعود): ${GeoUtils.formatDurationMinutes(it)}")
                    }
                    state.slopePercent?.let {
                        Text("شیب: ${String.format("%.1f", it)}%  (${String.format("%.1f", state.slopeDegrees)}°)")
                    }
                }
            }
        }
    }
}

@Composable
private fun AltimeterPage(modifier: Modifier = Modifier, state: ToolsUiState) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            Icons.Filled.Terrain,
            null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Text(
            state.userAltitude?.let { "${it.toInt()}" } ?: "—",
            style = MaterialTheme.typography.displayLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text("متر از سطح دریا", style = MaterialTheme.typography.titleMedium)
        state.userAltitude?.let {
            Text("${GeoUtils.metersToFeet(it).toInt()} فوت", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider()
        InfoRow("وضعیت GPS", if (state.gpsHasFix) "فعال" else "بدون سیگنال")
        InfoRow("دقت افقی", if (state.gpsHasFix) "±${state.gpsAccuracy.toInt()} م" else "—")
        InfoRow("عرض", String.format("%.6f", state.userLat))
        InfoRow("طول", String.format("%.6f", state.userLon))
        if (state.dmsLat.isNotBlank()) {
            InfoRow("DMS عرض", state.dmsLat)
            InfoRow("DMS طول", state.dmsLon)
        }
        Text(
            "ارتفاع GPS ممکن است چند ده متر خطا داشته باشد. برای دقت بیشتر از API ارتفاع در نقشه استفاده کنید.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ConverterPage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onConvert: (String, String) -> Unit
) {
    val units = listOf("m", "ft", "km", "mi")
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = state.convertInput,
            onValueChange = { onConvert(it, state.convertFrom) },
            label = { Text("مقدار") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )
        Text("تبدیل از:", fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            units.forEach { u ->
                FilterChip(
                    selected = state.convertFrom == u,
                    onClick = { onConvert(state.convertInput, u) },
                    label = { Text(u) }
                )
            }
        }
        if (state.convertResult.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Text(
                    state.convertResult,
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun SunPage(modifier: Modifier = Modifier, state: ToolsUiState) {
    val sun = state.sunTimes
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.WbTwilight,
            null,
            modifier = Modifier.size(64.dp),
            tint = Color(0xFFEF6C00)
        )
        Text(
            "بر اساس موقعیت فعلی",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            String.format("%.4f, %.4f", state.userLat, state.userLon),
            style = MaterialTheme.typography.bodySmall
        )
        if (sun == null) {
            CircularProgressIndicator()
            return
        }
        if (sun.isPolarDay) {
            Text("روز قطبی — خورشید غروب نمی‌کند", color = MaterialTheme.colorScheme.primary)
        } else if (sun.isPolarNight) {
            Text("شب قطبی — خورشید طلوع نمی‌کند", color = MaterialTheme.colorScheme.error)
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SunRow("طلوع", SunCalculator.formatTime(sun.sunriseMs), Icons.Filled.WbSunny)
                SunRow("ظهر خورشیدی", SunCalculator.formatTime(sun.solarNoonMs), Icons.Filled.LightMode)
                SunRow("غروب", SunCalculator.formatTime(sun.sunsetMs), Icons.Filled.NightsStay)
                HorizontalDivider()
                SunRow("ساعت طلایی صبح", SunCalculator.formatTime(sun.goldenHourMorningMs), Icons.Filled.PhotoCamera)
                SunRow("ساعت طلایی عصر", SunCalculator.formatTime(sun.goldenHourEveningMs), Icons.Filled.PhotoCamera)
                sun.dayLengthMinutes?.let {
                    SunRow("طول روز", GeoUtils.formatDurationMinutes(it), Icons.Filled.Schedule)
                }
            }
        }
        Text(
            "محاسبه تقریبی NOAA — برای برنامه‌ریزی مسیر کافی است (±۱–۲ دقیقه).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SunRow(label: String, value: String, icon: ImageVector) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, modifier = Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ChecklistPage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onToggle: (String, Boolean) -> Unit,
    onReset: () -> Unit
) {
    val items = state.checklist
    val done = items.count { it.value }
    val total = items.size
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LinearProgressIndicator(
            progress = { if (total == 0) 0f else done.toFloat() / total },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "$done از $total آماده",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        items.forEach { (id, checked) ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(id, !checked) },
                colors = CardDefaults.cardColors(
                    containerColor = if (checked)
                        MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = checked, onCheckedChange = { onToggle(id, it) })
                    Text(
                        PrefsManager.checklistLabelFa(id),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal
                    )
                }
            }
        }
        TextButton(onClick = onReset, modifier = Modifier.align(Alignment.End)) {
            Text("بازنشانی")
        }
    }
}

@Composable
private fun PacePage(
    modifier: Modifier = Modifier,
    state: ToolsUiState,
    onDistance: (String) -> Unit,
    onHours: (String) -> Unit,
    onMinutes: (String) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "مسافت و زمان را وارد کنید تا pace محاسبه شود",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = state.paceDistanceKm,
            onValueChange = onDistance,
            label = { Text("مسافت (کیلومتر)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.paceHours,
                onValueChange = onHours,
                label = { Text("ساعت") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            OutlinedTextField(
                value = state.paceMinutes,
                onValueChange = onMinutes,
                label = { Text("دقیقه") },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        }
        if (state.paceResult.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("نتیجه", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.paceResult,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsPage(
    modifier: Modifier = Modifier,
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    walkingSpeed: Float,
    onSpeed: (Float) -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("پوسته ظاهری", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        ThemeMode.entries.forEach { mode ->
            FilterChip(
                selected = themeMode == mode,
                onClick = { onThemeChange(mode) },
                label = { Text(mode.labelFa) },
                leadingIcon = {
                    Icon(
                        when (mode) {
                            ThemeMode.SYSTEM -> Icons.Filled.BrightnessAuto
                            ThemeMode.LIGHT -> Icons.Filled.LightMode
                            ThemeMode.DARK -> Icons.Filled.DarkMode
                        },
                        null
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
        HorizontalDivider()
        Text("سرعت پیش‌فرض پیاده‌روی", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("${String.format("%.1f", walkingSpeed)} کیلومتر بر ساعت")
        Slider(value = walkingSpeed, onValueChange = onSpeed, valueRange = 1f..10f, steps = 17)
        HorizontalDivider()
        Text("درباره", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "PeaksTracker ${BuildConfig.VERSION_NAME} — ابزار بومی کوهنوردی با نقشه OSM، ارتفاع‌سنجی، ترکینگ، SOS و ابزارهای ایمنی فضای باز.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "نسخه کد: ${BuildConfig.VERSION_CODE}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun OfflineMapsPage(
    modifier: Modifier = Modifier,
    context: android.content.Context,
    userLat: Double = 35.6892,
    userLon: Double = 51.3890
) {
    val offlineManager = remember {
        com.peaks.tracker.PeaksApplication.from(context).container.offlineMapManager
    }
    val prefs = remember {
        com.peaks.tracker.PeaksApplication.from(context).container.prefs
    }
    val downloadState by offlineManager.state.collectAsStateWithLifecycle()
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0) }
    var downloadTotal by remember { mutableStateOf(0) }
    var lastMessage by remember { mutableStateOf<String?>(null) }
    var installTick by remember { mutableStateOf(0) }
    var terrain3d by remember { mutableStateOf(prefs.terrain3dEnabled) }
    var preferMbtiles by remember { mutableStateOf(prefs.preferOfflineMbtiles) }

    // Force recompute after install/remove.
    val isMbtilesInstalled = remember(installTick, downloadState) { offlineManager.isMbtilesInstalled() }
    val isInstalled = isMbtilesInstalled || offlineManager.isIranMountainsCached()
    val installedSizeMB = offlineManager.getCachedMapSizeMB()
    val mbtilesSizeMB = offlineManager.getMbtilesSizeMB()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Filled.Terrain, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text(
                    "نقشه آفلاین کوه‌های ایران",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "نصب MBTiles داخلی برای استفاده در حالت هواپیما + زمین سه‌بعدی (چرخش نقشه) و همگام‌سازی تم",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center
                )
            }
        }

        // 3D terrain toggle
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "زمین سه‌بعدی (چرخش نقشه)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "فعال‌سازی ژست چرخش دو انگشتی روی نقشه (osmdroid). برای شیب واقعی به MapLibre نیاز است.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = terrain3d,
                    onCheckedChange = {
                        terrain3d = it
                        prefs.terrain3dEnabled = it
                        val mapView = com.peaks.tracker.PeaksApplication.from(context).container.mapViewRef?.get()
                        if (mapView != null) {
                            com.peaks.tracker.data.map.MapStyleHelper.applyTerrain3d(mapView, it)
                        }
                        lastMessage = if (it) "زمین سه‌بعدی فعال شد — روی نقشه بچرخانید" else "زمین سه‌بعدی غیرفعال شد"
                    }
                )
            }
        }

        // Prefer offline MBTiles toggle
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "اولویت نقشه آفلاین MBTiles",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "پس از نصب، نقشه از فایل MBTiles خوانده می‌شود (حتی در حالت هواپیما). تم روشن/تاریک فایل مربوطه را جابه‌جا می‌کند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = preferMbtiles,
                    onCheckedChange = {
                        preferMbtiles = it
                        prefs.preferOfflineMbtiles = it
                        lastMessage = if (it) "MBTiles اولویت دارد" else "نقشه آنلاین/کش اولویت دارد"
                    }
                )
            }
        }

        // Status card
        if (isInstalled) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2E7D32).copy(alpha = 0.1f))
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFF2E7D32), modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isMbtilesInstalled) "MBTiles نصب شده ✓" else "کش آفلاین موجود ✓",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF2E7D32)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "حجم MBTiles: ${mbtilesSizeMB} MB · مجموع: ${installedSizeMB} MB",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "نقشه کوه‌های ایران روی دستگاه شماست و در حالت هواپیما قابل استفاده است.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                offlineManager.removeMbtiles()
                                val cacheDir = File(context.getExternalFilesDir(null), "osmdroid")
                                if (cacheDir.exists()) cacheDir.deleteRecursively()
                                installTick++
                                lastMessage = "نقشه آفلاین حذف شد"
                            }
                        ) {
                            Icon(Icons.Filled.Delete, null, tint = Color(0xFFE53935))
                            Spacer(Modifier.width(4.dp))
                            Text("حذف نقشه")
                        }
                        OutlinedButton(
                            onClick = {
                                isDownloading = true
                                offlineManager.installBundledMbtiles(
                                    onProgress = { p, t ->
                                        downloadProgress = p
                                        downloadTotal = t
                                    },
                                    onComplete = { _, msg ->
                                        isDownloading = false
                                        installTick++
                                        lastMessage = msg
                                    }
                                )
                            }
                        ) {
                            Icon(Icons.Filled.Download, null)
                            Spacer(Modifier.width(4.dp))
                            Text("نصب مجدد")
                        }
                    }
                }
            }
        } else {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.FileDownload, null, tint = Color(0xFF00897B), modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "نیاز به نصب",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF00897B)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "نقشه داخلی (assets) بدون اینترنت نصب می‌شود. بسته‌های کامل‌تر از GitHub Releases قابل دریافت‌اند.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Install Offline Map — works in airplane mode from bundled assets
        if (!isMbtilesInstalled && !isDownloading) {
            Button(
                onClick = {
                    isDownloading = true
                    downloadProgress = 0
                    downloadTotal = 0
                    // No MapView required — copies assets → filesDir (airplane-mode safe).
                    offlineManager.installBundledMbtiles(
                        onProgress = { progress, total ->
                            downloadProgress = progress
                            downloadTotal = total
                        },
                        onComplete = { success: Boolean, msg: String ->
                            isDownloading = false
                            installTick++
                            lastMessage = msg
                            if (success) {
                                prefs.preferOfflineMbtiles = true
                                preferMbtiles = true
                            }
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B))
            ) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.FileDownload, null)
                    Spacer(Modifier.width(8.dp))
                    Text("نصب نقشه آفلاین (MBTiles)", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Progress indicator
        if (isDownloading) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("در حال نصب...", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = if (downloadTotal > 0) downloadProgress.toFloat() / downloadTotal else 0f,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (downloadTotal > 0) "$downloadProgress / $downloadTotal" else "…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Offline area download (existing CacheManager-based)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "ذخیره منطقه فعلی (CacheManager)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "نقشه منطقه فعلی موقعیت شما را برای استفاده آفلاین ذخیره می‌کند. " +
                        "منطقه ۱۲ کیلومتری، زوم ۱۰–۱۴. نیاز به اینترنت دارد.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                val mapView = com.peaks.tracker.PeaksApplication.from(context).container.mapViewRef?.get()
                Button(
                    onClick = {
                        if (mapView != null) {
                            offlineManager.downloadArea(mapView, userLat, userLon)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = mapView != null
                ) {
                    Text("ذخیره منطقه فعلی")
                }
            }
        }

        // Status messages from downloadState
        when (val ds = downloadState) {
            is com.peaks.tracker.data.map.OfflineMapManager.DownloadState.Starting -> {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF00897B).copy(alpha = 0.1f))) {
                    Text("در حال آماده‌سازی...", modifier = Modifier.padding(16.dp), color = Color(0xFF00897B), fontWeight = FontWeight.Bold)
                }
            }
            is com.peaks.tracker.data.map.OfflineMapManager.DownloadState.Progress -> {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF00897B).copy(alpha = 0.1f))) {
                    Column(Modifier.padding(16.dp)) {
                        LinearProgressIndicator(
                            progress = if (ds.total > 0) ds.downloaded.toFloat() / ds.total else 0f,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("در حال پردازش... (${ds.downloaded})", color = Color(0xFF00897B))
                    }
                }
            }
            is com.peaks.tracker.data.map.OfflineMapManager.DownloadState.Done -> {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF2E7D32).copy(alpha = 0.1f))) {
                    Text(ds.message.ifBlank { "نصب کامل شد ✓" }, modifier = Modifier.padding(16.dp), color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                }
            }
            is com.peaks.tracker.data.map.OfflineMapManager.DownloadState.Failed -> {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFE53935).copy(alpha = 0.1f))) {
                    Text("خطا: ${ds.reason}", modifier = Modifier.padding(16.dp), color = Color(0xFFE53935), fontWeight = FontWeight.Bold)
                }
            }
            else -> {}
        }

        lastMessage?.let { msg ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(msg, modifier = Modifier.padding(16.dp), fontWeight = FontWeight.Medium)
            }
        }

        // Info section
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("مشخصات نقشه ایران", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                InfoRow("منبع", "OpenStreetMap + OpenTopoMap + MBTiles")
                InfoRow("پوشش", "سلسلة البرز، زاگرس، کوه‌های مرکزی و شمال ایران")
                InfoRow("تم", "روشن (iran-mountains) / تاریک (iran-mountains-dark)")
                InfoRow("فرمت", "MBTiles (SQLite، فشرده و سریع)")
                InfoRow("حالت هواپیما", "پس از نصب MBTiles کاملاً آفلاین")
                InfoRow("۳D", "چرخش دو انگشتی (osmdroid RotationGesture)")
                InfoRow("به‌روزرسانی", "بسته‌های کامل: GitHub Releases v2.3-assets")
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            "نکته: بسته دموی داخلی برای تست آفلاین است. برای پوشش کامل زوم بالا، بسته کامل را از GitHub Release v2.3-assets نصب کنید.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}


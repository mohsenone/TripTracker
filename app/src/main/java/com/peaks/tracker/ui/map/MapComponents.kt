package com.peaks.tracker.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.peaks.tracker.data.model.Peak
import com.peaks.tracker.data.model.Trail
import com.peaks.tracker.data.model.Track
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/**
 * کامپوننت‌های گم‌شده از نسخه اصلی MapScreen که در فایل جایگزین شده حذف شده بودند.
 * اینجا بازسازی شدند تا پروژه کامپایل شود.
 */

@Composable
fun OfflineBanner(text: String, color: Color, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = color),
        modifier = modifier
            .fillMaxWidth()
            .padding(8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp
        )
    }
}

@Composable
fun TappedElevationCard(
    lat: Double,
    lon: Double,
    elevation: Double?,
    isLoading: Boolean,
    userLat: Double,
    userLon: Double,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("نقطه انتخابی", fontWeight = FontWeight.Bold)
                Text(
                    "%.5f, %.5f".format(lat, lon),
                    style = MaterialTheme.typography.bodySmall
                )
                if (isLoading) {
                    Text("در حال دریافت ارتفاع…", color = MaterialTheme.colorScheme.primary)
                } else {
                    Text(
                        "ارتفاع: %s متر".format(
                            elevation?.let { "%.0f".format(it) } ?: "نامشخص"
                        )
                    )
                }
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, "بستن")
            }
        }
    }
}

@Composable
fun GpsElevationCard(
    altitude: Double?,
    source: String?,
    hasFix: Boolean,
    accuracy: Float?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                "%.0f متر".format(altitude ?: 0.0),
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
            Text(
                if (hasFix) "GPS: ${source ?: "فیکس شده"}" else "در حال جستجو…",
                style = MaterialTheme.typography.bodySmall
            )
            accuracy?.let {
                Text("دقت: %.0f متر".format(it), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun TargetCard(
    peak: Peak,
    routeDistance: Double?,
    isLoadingRoute: Boolean,
    userAltitude: Double?,
    distanceMeters: Double?,
    bearing: Double?,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(peak.name ?: "قله", fontWeight = FontWeight.Bold)
                distanceMeters?.let {
                    Text("فاصله: %.1f کیلومتر".format(it / 1000.0))
                }
                bearing?.let {
                    Text("زاویه: %.0f درجه".format(it))
                }
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Filled.Close, "حذف هدف")
            }
        }
    }
}

@Composable
fun TrackingInfoCard(track: Track?, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(8.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFE53935)),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        track?.let {
        Text(
            "مسافت طی شده: %.2f کیلومتر".format(it.distance / 1000.0),
            modifier = Modifier.padding(12.dp),
            color = Color.White,
            fontWeight = FontWeight.Bold
        )
        }
    }
}

@Composable
fun PeakInfoPopup(
    peak: Peak,
    isTracking: Boolean,
    routeDistance: Double?,
    isLoadingRoute: Boolean,
    trails: List<Trail>,
    isLoadingTrails: Boolean,
    selectedTrailId: Long?,
    driveDistance: Double?,
    isLoadingDrive: Boolean,
    distanceMeters: Double?,
    bearing: Double?,
    onSelectTrail: (Trail) -> Unit,
    onDismiss: () -> Unit,
    onViewDetails: () -> Unit,
    onTrackToPeak: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(peak.name ?: "قله", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, "بستن")
                }
            }
            Text("ارتفاع: %.0f متر".format(peak.elevation))
            distanceMeters?.let {
                Text("فاصله: %.1f کیلومتر".format(it / 1000.0))
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onViewDetails, modifier = Modifier.fillMaxWidth()) {
                Text("جزئیات بیشتر")
            }
            Button(
                onClick = onTrackToPeak,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(if (isTracking) "ادامه ترکینگ" else "ترکینگ به این قله")
            }
            Spacer(Modifier.height(8.dp))
            if (isLoadingTrails) {
                Text("در حال بارگذاری مسیرها…", style = MaterialTheme.typography.bodySmall)
            } else if (trails.isNotEmpty()) {
                Text("مسیرهای پیمایش:", fontWeight = FontWeight.Bold)
                LazyColumn(modifier = Modifier.heightIn(max = 120.dp)) {
                    items(trails) { trail ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectTrail(trail) }
                                .padding(4.dp)
                        ) {
                            Text(
                                trail.name ?: "مسیر",
                                color = if (trail.id == selectedTrailId)
                                    MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PeaksSidebar(
    peaks: List<Peak>,
    isLoading: Boolean,
    userLat: Double,
    userLon: Double,
    onPeakClick: (Peak) -> Unit,
    onDismiss: () -> Unit,
    error: String?,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(0.6f)
            .padding(8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("قله‌های نزدیک", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, "بستن")
                }
            }
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(peaks) { peak ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPeakClick(peak) }
                            .padding(8.dp)
                    ) {
                        Column {
                            Text(peak.name ?: "قله", fontWeight = FontWeight.Medium)
                            Text(
                                "%.0f متر".format(peak.elevation),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdvancedSearchPanel(
    query: String,
    isSearching: Boolean,
    results: List<Peak>,
    history: List<String>,
    error: String?,
    minElevation: Int,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onResultClick: (Peak) -> Unit,
    onHistoryClick: (String) -> Unit,
    onClearHistory: () -> Unit,
    onMinElev: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("جستجوی پیشرفته", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, "بستن")
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("نام قله یا مکان") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                trailingIcon = {
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, "جستجو")
                    }
                }
            )
            if (isSearching) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (history.isNotEmpty()) {
                Text("تاریخچه:", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                history.take(5).forEach { h ->
                    Text(
                        h,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onHistoryClick(h) }
                            .padding(4.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(onClick = onClearHistory) {
                    Text("پاک کردن تاریخچه")
                }
            }
            LazyColumn(modifier = Modifier.heightIn(max = 200.dp)) {
                items(results) { peak ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onResultClick(peak) }
                            .padding(8.dp)
                    ) {
                        Column {
                            Text(peak.name ?: "قله", fontWeight = FontWeight.Medium)
                            Text(
                                "%.0f متر".format(peak.elevation),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

fun buildPeakMarkerIcon(drawable: Drawable): Bitmap {
    val w = 64
    val h = 64
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, w, h)
    drawable.draw(canvas)
    return bitmap
}

@Composable
fun OsmMapView(
    uiState: com.peaks.tracker.ui.map.MapUiState,
    followUser: Boolean,
    onPeakClicked: (Peak) -> Unit,
    onMapTap: (Double, Double) -> Unit,
    onMapViewReady: (MapView) -> Unit,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            MapView(context).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                onMapViewReady(this)
            }
        },
        update = { mapView ->
            // به‌روزرسانی مارکرها و overlayها بر اساس uiState
            mapView.overlays.removeAll { it is Marker }
            uiState.peaks.forEach { peak ->
                val marker = Marker(mapView)
                marker.position = GeoPoint(peak.lat, peak.lon)
                marker.title = peak.name
                marker.setOnMarkerClickListener { _, _ ->
                    onPeakClicked(peak)
                    true
                }
                mapView.overlays.add(marker)
            }
            // خط مسیر ترکینگ
            uiState.currentTrack?.let { track ->
                val line = Polyline()
                track.waypoints.forEach { wp ->
                    line.addPoint(GeoPoint(wp.lat, wp.lon))
                }
                mapView.overlays.add(line)
            }
            mapView.invalidate()
        }
    )
}

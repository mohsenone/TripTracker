package com.peaks.tracker.ui.map

import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.zIndex
import com.peaks.tracker.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.peaks.tracker.BuildConfig
import com.peaks.tracker.PeaksApplication
import com.peaks.tracker.data.model.Peak
import com.peaks.tracker.data.model.PlaceCategory
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.util.GeoUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource

private val BASE_LAYER_IDS = arrayOf("base-osm", "base-topo", "base-sat", "base-dark")

/** Basemap chips: label + index into [BASE_LAYER_IDS]. */
private val BASE_CHOICES = listOf(
    "نقشه" to 0,
    "توپو" to 1,
    "ماهواره" to 2,
    "تیره" to 3
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Terrain3DScreen(
    lat: Double,
    lon: Double,
    onBack: () -> Unit,
    onNavigateToTracks: () -> Unit = {},
    onNavigateToCommunity: () -> Unit = {},
    onNavigateToTools: () -> Unit = {},
    onNavigateToOfflineMaps: () -> Unit = {},
    mapViewModel: MapViewModel
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapLibre.getInstance(context) // mandatory before MapView ctor (throws MapLibreConfigurationException otherwise)
        MapView(context).also { it.onCreate(null) }
    }
    val mapRef = remember { arrayOfNulls<MapLibreMap>(1) }
    val container = remember { PeaksApplication.from(context).container }
    val trackRepo = remember { container.trackRepository }
    var baseIndex by remember { mutableIntStateOf(1) } // topo default, matches app's OpenTopoMap default
    var peaksJson by remember { mutableStateOf<String?>(null) }
    var selectedPeak by remember { mutableStateOf<Pair<String, String>?>(null) } // name to elevation
    var styleReady by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var tapped by remember { mutableStateOf<TappedPoint?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val activeTrack by trackRepo.activeTrackFlow.collectAsStateWithLifecycle(initialValue = null)
    val gps by mapViewModel.gpsHud.collectAsStateWithLifecycle()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    // Peaks around the opening center (same repository the 2D map uses).
    LaunchedEffect(lat, lon) {
        val peaks = runCatching {
            container.peakRepository.getPlacesNearby(lat, lon, PlaceCategory.PEAK, 20_000.0)
        }.getOrDefault(emptyList())
        peaksJson = buildPeaksGeoJson(peaks)
    }

    // Peaks load async; (re)apply whenever the JSON lands.
    LaunchedEffect(peaksJson) {
        val map = mapRef[0] ?: return@LaunchedEffect
        peaksJson?.let { ensurePeaksLayer(map, it) }
    }

    // Live track polyline (recording is app-wide via the shared MapViewModel writer).
    LaunchedEffect(activeTrack, styleReady) {
        if (!styleReady) return@LaunchedEffect
        val map = mapRef[0] ?: return@LaunchedEffect
        val style = map.getStyle() ?: return@LaunchedEffect
        val source = style.getSourceAs<GeoJsonSource>("track-line") ?: return@LaunchedEffect
        source.setGeoJson(buildTrackGeoJson(activeTrack))
    }

    // My-location marker (blue dot) — driven by the shared VM's GPS HUD.
    LaunchedEffect(gps.gpsHasFix, gps.userLat, gps.userLon, styleReady) {
        if (!styleReady || !gps.gpsHasFix) return@LaunchedEffect
        val map = mapRef[0] ?: return@LaunchedEffect
        val style = map.getStyle() ?: return@LaunchedEffect
        style.getSourceAs<GeoJsonSource>("user-loc")
            ?.setGeoJson(pointFeatureJson(gps.userLat, gps.userLon))
    }

    // Tapped-point marker stays while its elevation card is shown.
    LaunchedEffect(tapped, styleReady) {
        if (!styleReady) return@LaunchedEffect
        val map = mapRef[0] ?: return@LaunchedEffect
        val style = map.getStyle() ?: return@LaunchedEffect
        val json = tapped?.let { pointFeatureJson(it.lat, it.lon) }
            ?: "{\"type\":\"FeatureCollection\",\"features\":[]}"
        style.getSourceAs<GeoJsonSource>("tap-point")?.setGeoJson(json)
    }

    // Elevation of the tapped point, decoded from our own DEM tiles (terrarium) —
    // same data the terrain mesh is built from, served by the reachable API host.
    LaunchedEffect(tapped) {
        val t = tapped ?: return@LaunchedEffect
        // Skip once resolved (elevation present) OR once failed: re-assigning the
        // tapped object must not re-trigger this effect, or a failed fetch would
        // loop forever and leave the "در حال محاسبه…" card stuck.
        if (t.elevation != null || t.failed) return@LaunchedEffect
        val elev = demElevationAt(t.lat, t.lon)
        tapped = t.copy(elevation = elev, failed = elev == null)
    }

    DisposableEffect(lifecycle, mapView) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.onDestroy()
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF0B1C33))) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize()) { mv ->
            mv.getMapAsync { map ->
                mapRef[0] = map
                map.setStyle(Style.Builder().fromJson(TERRAIN_STYLE_JSON)) {
                    map.moveCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(LatLng(lat, lon))
                                .zoom(12.5)
                                .tilt(60.0)
                                .bearing(0.0)
                                .build()
                        )
                    )
                    ensurePeaksLayer(map, peaksJson)
                    ensureTrackLayer(map)
                    ensureUserLocLayer(map)
                    ensureTapPointLayer(map)
                    styleReady = true
                    map.addOnMapClickListener { clickLatLng ->
                        val style = map.getStyle() ?: return@addOnMapClickListener false
                        val pixel = map.getProjection().toScreenLocation(clickLatLng)
                        val hit = map.queryRenderedFeatures(pixel, "peaks-layer").firstOrNull()
                        if (hit != null) {
                            selectedPeak = (hit.getStringProperty("name") ?: "قله") to
                                (hit.getNumberProperty("ele")?.toString() ?: "")
                            tapped = null
                            true
                        } else {
                            selectedPeak = null
                            tapped = TappedPoint(clickLatLng.latitude, clickLatLng.longitude, null)
                            true
                        }
                    }
                }
            }
        }

        // Basemap switcher.
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp, start = 64.dp, end = 64.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            BASE_CHOICES.forEach { (label, idx) ->
                FilterChip(
                    selected = baseIndex == idx,
                    onClick = {
                        baseIndex = idx
                        switchBasemap(mapRef[0], idx)
                    },
                    label = { Text(label) }
                )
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
            Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
        }

        FilledIconButton(
            onClick = {
                val map = mapRef[0] ?: return@FilledIconButton
                val loc = if (gps.gpsHasFix) gps.userLat to gps.userLon
                else currentLocation(context)
                if (loc != null) {
                    map.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder()
                                .target(LatLng(loc.first, loc.second))
                                .zoom(13.5)
                                .tilt(60.0)
                                .build()
                        )
                    )
                }
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(12.dp)
                .size(48.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            Icon(Icons.Filled.MyLocation, contentDescription = stringResource(R.string.widget_my_location))
        }

        // Recording strip sits above the menu / record row.
        if (activeTrack != null) {
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = 132.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.FiberManualRecord,
                        contentDescription = null,
                        tint = Color(0xFFE53935),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.recording_now),
                            color = Color(0xFFE53935),
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            maxLines = 1
                        )
                        activeTrack?.let { t ->
                            Text(
                                buildString {
                                    append(GeoUtils.formatDistance(t.distance))
                                    append(" · ")
                                    append(t.waypoints.size)
                                    append(" نقطه")
                                    if (t.elevationGain > 0) {
                                        append(" · +")
                                        append(t.elevationGain.toInt())
                                        append('m')
                                    }
                                },
                                fontSize = 10.sp,
                                maxLines = 1
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = { mapViewModel.stopTracking() },
                        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0xFFC62828),
                            contentColor = Color.White
                        ),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(
                            Icons.Filled.Stop,
                            contentDescription = "توقف ضبط",
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        selectedPeak?.let { (name, ele) ->
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 200.dp) // clears the recording strip and the menu row
                    .widthIn(max = 320.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                )
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.titleSmall)
                        if (ele.isNotBlank()) {
                            Text("ارتفاع: $ele متر", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    IconButton(onClick = { selectedPeak = null }) {
                        Icon(Icons.Filled.Close, contentDescription = "بستن")
                    }
                }
            }
        }

        // Tapped point → elevation (from our DEM; same data as the terrain mesh).
        tapped?.let { t ->
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 200.dp)
                    .widthIn(max = 320.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                )
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("ارتفاع نقطه", style = MaterialTheme.typography.titleSmall)
                        Text(
                            when {
                                t.elevation != null -> "${t.elevation.toInt()} متر"
                                t.failed -> "خطا در دریافت ارتفاع"
                                else -> "در حال محاسبه…"
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            String.format(java.util.Locale.US, "%.5f, %.5f", t.lat, t.lon),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { tapped = null }) {
                        Icon(Icons.Filled.Close, contentDescription = "بستن")
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .zIndex(2f)
                .navigationBarsPadding()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledIconButton(
                onClick = { showMenu = true },
                modifier = Modifier.size(48.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.nav_menu))
            }
            FilledIconButton(
                onClick = {
                    if (activeTrack == null) {
                        if (ContextCompat.checkSelfPermission(
                                context, Manifest.permission.ACCESS_FINE_LOCATION
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        } else {
                            mapViewModel.startTracking()
                        }
                    } else {
                        mapViewModel.stopTracking()
                    }
                },
                modifier = Modifier.size(48.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (activeTrack == null) Color(0xFFE53935) else Color(0xFFC62828),
                    contentColor = Color.White
                )
            ) {
                Icon(
                    if (activeTrack == null) Icons.Filled.FiberManualRecord else Icons.Filled.Stop,
                    contentDescription = stringResource(
                        if (activeTrack == null) R.string.start_tracking else R.string.stop_tracking
                    )
                )
            }
        }
    }

    if (showMenu) {
        ModalBottomSheet(
            onDismissRequest = { showMenu = false },
            sheetState = sheetState
        ) {
            MenuRow(Icons.Filled.Timeline, stringResource(R.string.saved_tracks)) {
                onNavigateToTracks()
                showMenu = false
            }
            HorizontalDivider()
            MenuRow(Icons.Filled.Group, stringResource(R.string.community_trails)) {
                onNavigateToCommunity()
                showMenu = false
            }
            HorizontalDivider()
            MenuRow(Icons.Filled.Build, stringResource(R.string.tools)) {
                onNavigateToTools()
                showMenu = false
            }
            HorizontalDivider()
            MenuRow(Icons.Filled.Download, stringResource(R.string.offline_maps)) {
                onNavigateToOfflineMaps()
                showMenu = false
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun MenuRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun switchBasemap(map: MapLibreMap?, index: Int) {
    val style = map?.getStyle() ?: return
    BASE_LAYER_IDS.forEachIndexed { i, id ->
        style.getLayerAs<RasterLayer>(id)?.setProperties(
            PropertyValue(
                "visibility",
                if (i == index) Property.VISIBLE else Property.NONE
            )
        )
    }
}

private fun ensurePeaksLayer(map: MapLibreMap, json: String?) {
    if (json == null) return
    val style = map.getStyle() ?: return
    if (style.getLayer("peaks-layer") == null) {
        style.addSource(GeoJsonSource("peaks", json))
        val layer = CircleLayer("peaks-layer", "peaks")
        layer.setProperties(
            PropertyValue("circle-radius", 5f),
            PropertyValue("circle-color", "#C62828"),
            PropertyValue("circle-stroke-width", 1.5f),
            PropertyValue("circle-stroke-color", "#FFFFFF")
        )
        style.addLayer(layer)
    } else {
        style.getSourceAs<GeoJsonSource>("peaks")?.setGeoJson(json)
    }
}

private fun ensureTrackLayer(map: MapLibreMap) {
    val style = map.getStyle() ?: return
    if (style.getLayer("track-line-layer") == null) {
        style.addSource(GeoJsonSource("track-line", buildTrackGeoJson(null)))
        val layer = LineLayer("track-line-layer", "track-line")
        layer.setProperties(
            PropertyValue("line-color", "#1E88E5"),
            PropertyValue("line-width", 4f),
            PropertyValue("line-cap", "round"),
            PropertyValue("line-join", "round")
        )
        style.addLayer(layer)
    }
}

private fun ensureUserLocLayer(map: MapLibreMap) {
    val style = map.getStyle() ?: return
    if (style.getLayer("user-loc-layer") == null) {
        style.addSource(GeoJsonSource("user-loc", "{\"type\":\"FeatureCollection\",\"features\":[]}"))
        val layer = CircleLayer("user-loc-layer", "user-loc")
        layer.setProperties(
            PropertyValue("circle-radius", 7f),
            PropertyValue("circle-color", "#1E88E5"),
            PropertyValue("circle-stroke-width", 2f),
            PropertyValue("circle-stroke-color", "#FFFFFF")
        )
        style.addLayer(layer)
    }
}

private fun ensureTapPointLayer(map: MapLibreMap) {
    val style = map.getStyle() ?: return
    if (style.getLayer("tap-point-layer") == null) {
        style.addSource(GeoJsonSource("tap-point", "{\"type\":\"FeatureCollection\",\"features\":[]}"))
        val layer = CircleLayer("tap-point-layer", "tap-point")
        layer.setProperties(
            PropertyValue("circle-radius", 8f),
            PropertyValue("circle-color", "#FFB300"),
            PropertyValue("circle-stroke-width", 2f),
            PropertyValue("circle-stroke-color", "#FFFFFF")
        )
        style.addLayer(layer)
    }
}

/** Point tapped on the 3D map; elevation filled in async from our DEM tiles. */
private data class TappedPoint(
    val lat: Double,
    val lon: Double,
    val elevation: Double?,
    val failed: Boolean = false
)

private fun pointFeatureJson(lat: Double, lon: Double): String {
    val fc = JsonObject()
    fc.addProperty("type", "FeatureCollection")
    val f = JsonObject()
    f.addProperty("type", "Feature")
    val g = JsonObject()
    g.addProperty("type", "Point")
    val coords = JsonArray()
    coords.add(lon)
    coords.add(lat)
    g.add("coordinates", coords)
    f.add("geometry", g)
    val features = JsonArray()
    features.add(f)
    fc.add("features", features)
    return fc.toString()
}

/**
 * Elevation (metres) at a lat/lon from our terrarium-encoded DEM tile (z=14).
 * Same tiles the 3D terrain mesh is rendered from — so the number matches what
 * the user sees, and the host is reachable from Iran (unlike Open-Elevation).
 */
private suspend fun demElevationAt(lat: Double, lon: Double): Double? = withContext(Dispatchers.IO) {
    try {
        val z = 14
        val n = 1 shl z
        val x = ((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        val mercY =
            (1.0 - Math.log(Math.tan(Math.toRadians(lat)) + 1.0 / Math.cos(Math.toRadians(lat))) / Math.PI) /
                2.0 * n
        val y = mercY.toInt().coerceIn(0, n - 1)
        val url = "${BuildConfig.PEAKS_API_BASE_URL}dem/$z/$x/$y.png"
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "PeaksTracker/2.15")
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: return@withContext null
        val px = ((lon + 180.0) / 360.0 * n - x) * 256.0
        val py = (mercY - y) * 256.0
        val c = bmp.getPixel(
            px.toInt().coerceIn(0, bmp.width - 1),
            py.toInt().coerceIn(0, bmp.height - 1)
        )
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val elev = (r * 256.0 + g + b / 256.0) - 32768.0
        if (elev < -1000.0) null else elev
    } catch (_: Exception) {
        null
    }
}

private fun buildTrackGeoJson(track: Track?): String {
    val fc = JsonObject()
    fc.addProperty("type", "FeatureCollection")
    val features = JsonArray()
    if (track != null && track.waypoints.size >= 2) {
        val f = JsonObject()
        f.addProperty("type", "Feature")
        val g = JsonObject()
        g.addProperty("type", "LineString")
        val coords = JsonArray()
        track.waypoints.forEach { wp ->
            val c = JsonArray()
            c.add(wp.lon)
            c.add(wp.lat)
            coords.add(c)
        }
        g.add("coordinates", coords)
        f.add("geometry", g)
        features.add(f)
    }
    fc.add("features", features)
    return fc.toString()
}

private fun buildPeaksGeoJson(peaks: List<Peak>): String {
    val fc = JsonObject()
    fc.addProperty("type", "FeatureCollection")
    val features = JsonArray()
    peaks.take(80).forEach { p ->
        val feature = JsonObject()
        feature.addProperty("type", "Feature")
        val geometry = JsonObject()
        geometry.addProperty("type", "Point")
        val coords = JsonArray()
        coords.add(p.lon)
        coords.add(p.lat)
        geometry.add("coordinates", coords)
        feature.add("geometry", geometry)
        val props = JsonObject()
        props.addProperty("name", p.name ?: "قله")
        p.elevation?.let { props.addProperty("ele", it) }
        feature.add("properties", props)
        features.add(feature)
    }
    fc.add("features", features)
    return fc.toString()
}

private fun currentLocation(context: android.content.Context): Pair<Double, Double>? {
    val lm = context.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager
    if (ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        return null
    }
    return lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        ?.let { it.latitude to it.longitude }
        ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            ?.let { it.latitude to it.longitude }
}

/**
 * One style, four raster basemaps (visibility-toggled, no reload flicker) +
 * DEM hillshade + real terrain mesh + sky. All tiles come from our own proxy
 * (/tile + /dem) because the original CDN hosts are blocked/slow from Iran.
 */
private val TERRAIN_STYLE_JSON = """
{
  "version": 8,
  "sources": {
    "base-osm": {
      "type": "raster",
      "tiles": [
        "${BuildConfig.PEAKS_API_BASE_URL}tile/OSMFrance/{z}/{x}/{y}"
      ],
      "tileSize": 256,
      "maxzoom": 19,
      "attribution": "© OpenStreetMap contributors"
    },
    "base-topo": {
      "type": "raster",
      "tiles": [
        "${BuildConfig.PEAKS_API_BASE_URL}tile/OpenTopoMap/{z}/{x}/{y}"
      ],
      "tileSize": 256,
      "maxzoom": 17,
      "attribution": "© OpenTopoMap (CC-BY-SA)"
    },
    "base-sat": {
      "type": "raster",
      "tiles": [
        "${BuildConfig.PEAKS_API_BASE_URL}tile/EsriSatellite/{z}/{x}/{y}"
      ],
      "tileSize": 256,
      "maxzoom": 19,
      "attribution": "© Esri — Maxar, Earthstar Geographics"
    },
    "base-dark": {
      "type": "raster",
      "tiles": [
        "${BuildConfig.PEAKS_API_BASE_URL}tile/CartoDark/{z}/{x}/{y}"
      ],
      "tileSize": 256,
      "maxzoom": 20,
      "attribution": "© OpenStreetMap © CARTO"
    },
    "dem": {
      "type": "raster-dem",
      "tiles": ["${BuildConfig.PEAKS_API_BASE_URL}dem/{z}/{x}/{y}.png"],
      "tileSize": 256,
      "maxzoom": 14,
      "encoding": "terrarium",
      "attribution": "© Mapzen terrain"
    }
  },
  "layers": [
    {"id": "bg", "type": "background", "paint": {"background-color": "#dcd6c9"}},
    {"id": "base-osm", "type": "raster", "source": "base-osm", "layout": {"visibility": "none"}},
    {"id": "base-topo", "type": "raster", "source": "base-topo", "layout": {"visibility": "visible"}},
    {"id": "base-sat", "type": "raster", "source": "base-sat", "layout": {"visibility": "none"}},
    {"id": "base-dark", "type": "raster", "source": "base-dark", "layout": {"visibility": "none"}},
    {"id": "hillshade", "type": "hillshade", "source": "dem",
     "paint": {
       "hillshade-exaggeration": 0.5,
       "hillshade-shadow-color": "#4a3a28",
       "hillshade-highlight-color": "#f7f1e2"
     }}
  ],
  "terrain": {"source": "dem", "exaggeration": 1.4},
  "sky": {
    "sky-color": "#7db2e8",
    "sky-horizon-blend": 0.35,
    "horizon-color": "#dcebe8",
    "fog-color": "#dcebe8",
    "fog-ground-blend": 0.5
  }
}
"""
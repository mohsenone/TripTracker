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
import com.peaks.tracker.data.location.TrackingLocationService
import com.peaks.tracker.data.model.Peak
import com.peaks.tracker.data.model.PlaceCategory
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Waypoint
import com.peaks.tracker.data.util.GeoUtils
import kotlinx.coroutines.launch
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    onNavigateToOfflineMaps: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val activeTrack by trackRepo.activeTrackFlow.collectAsStateWithLifecycle(initialValue = null)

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

    // Live track polyline (recording is app-wide via the shared repository + FGS).
    LaunchedEffect(activeTrack, styleReady) {
        if (!styleReady) return@LaunchedEffect
        val map = mapRef[0] ?: return@LaunchedEffect
        val style = map.getStyle() ?: return@LaunchedEffect
        val source = style.getSourceAs<GeoJsonSource>("track-line") ?: return@LaunchedEffect
        source.setGeoJson(buildTrackGeoJson(activeTrack))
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
                    styleReady = true
                    map.addOnMapClickListener { clickLatLng ->
                        val style = map.getStyle() ?: return@addOnMapClickListener false
                        val pixel = map.getProjection().toScreenLocation(clickLatLng)
                        val hit = map.queryRenderedFeatures(pixel, "peaks-layer").firstOrNull()
                        if (hit != null) {
                            selectedPeak = (hit.getStringProperty("name") ?: "قله") to
                                (hit.getNumberProperty("ele")?.toString() ?: "")
                            true
                        } else {
                            selectedPeak = null
                            false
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
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                .padding(12.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
        }

        // My location + app menu (top-end column).
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledIconButton(
                onClick = {
                    val map = mapRef[0] ?: return@FilledIconButton
                    val loc = currentLocation(context)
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
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Icon(Icons.Filled.MyLocation, contentDescription = "My location")
            }
            FilledIconButton(
                onClick = { showMenu = true },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Icon(Icons.Filled.Menu, contentDescription = "منو")
            }
        }

        // Record track button (bottom-end).
        FilledIconButton(
            onClick = {
                if (activeTrack == null) {
                    if (ContextCompat.checkSelfPermission(
                            context, Manifest.permission.ACCESS_FINE_LOCATION
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    } else {
                        startRecording(context, trackRepo, scope)
                    }
                } else {
                    stopRecording(context, trackRepo, container, scope)
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (activeTrack == null) Color(0xFFE53935) else Color(0xFFC62828),
                contentColor = Color.White
            )
        ) {
            Icon(
                if (activeTrack == null) Icons.Filled.FiberManualRecord else Icons.Filled.Stop,
                contentDescription = if (activeTrack == null) "شروع ضبط" else "توقف ضبط"
            )
        }

        // Recording strip (bottom-center) — same data the 2D map shows.
        if (activeTrack != null) {
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp),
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
                            "در حال ضبط مسیر",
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
                        onClick = { stopRecording(context, trackRepo, container, scope) },
                        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0xFFC62828),
                            contentColor = Color.White
                        ),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.height(28.dp)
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
                    .padding(bottom = 72.dp) // clears the recording strip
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
    }

    if (showMenu) {
        ModalBottomSheet(
            onDismissRequest = { showMenu = false },
            sheetState = sheetState
        ) {
            MenuRow(Icons.Filled.Timeline, "مسیرهای من") {
                showMenu = false
                onNavigateToTracks()
            }
            HorizontalDivider()
            MenuRow(Icons.Filled.Group, "انجمن") {
                showMenu = false
                onNavigateToCommunity()
            }
            HorizontalDivider()
            MenuRow(Icons.Filled.Build, "ابزارها") {
                showMenu = false
                onNavigateToTools()
            }
            HorizontalDivider()
            MenuRow(Icons.Filled.Download, "نقشههای آفلاین") {
                showMenu = false
                onNavigateToOfflineMaps()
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
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun startRecording(context: android.content.Context, repo: com.peaks.tracker.data.repository.TrackRepository, scope: kotlinx.coroutines.CoroutineScope) {
    val defaultName = "Track ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}"
    val track = Track(name = defaultName)
    val withStart = currentLocation(context)?.let { loc ->
        track.withWaypoint(Waypoint(lat = loc.first, lon = loc.second, elevation = 0.0, source = "gps"))
    } ?: track
    scope.launch {
        repo.saveActiveTrack(withStart)
    }
    TrackingLocationService.start(context)
}

private fun stopRecording(context: android.content.Context, repo: com.peaks.tracker.data.repository.TrackRepository, container: com.peaks.tracker.di.AppContainer, scope: kotlinx.coroutines.CoroutineScope) {
    scope.launch {
        val active = repo.getActiveTrack() ?: return@launch
        val fallbackName =
            "Track ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(active.startTime))}"
        val completed = active.copy(
            endTime = System.currentTimeMillis(),
            name = active.peakName?.takeIf { it.isNotBlank() }
                ?: active.name.takeIf { it.isNotBlank() }
                ?: fallbackName
        )
        repo.saveTrack(completed)
        repo.saveActiveTrack(null)
        container.notifyTrackingStopped()
        TrackingLocationService.stop(context)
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
 * DEM hillshade + real terrain mesh + sky. DEM tiles from our own proxy
 * because S3/MapTiler DEM hosts are unreachable from Iran.
 */
private val TERRAIN_STYLE_JSON = """
{
  "version": 8,
  "sources": {
    "base-osm": {
      "type": "raster",
      "tiles": [
        "https://a.tile.openstreetmap.fr/osmfr/{z}/{x}/{y}.png",
        "https://b.tile.openstreetmap.fr/osmfr/{z}/{x}/{y}.png",
        "https://c.tile.openstreetmap.fr/osmfr/{z}/{x}/{y}.png"
      ],
      "tileSize": 256,
      "maxzoom": 19,
      "attribution": "© OpenStreetMap contributors"
    },
    "base-topo": {
      "type": "raster",
      "tiles": [
        "https://a.tile.opentopomap.org/{z}/{x}/{y}.png",
        "https://b.tile.opentopomap.org/{z}/{x}/{y}.png",
        "https://c.tile.opentopomap.org/{z}/{x}/{y}.png"
      ],
      "tileSize": 256,
      "maxzoom": 17,
      "attribution": "© OpenTopoMap (CC-BY-SA)"
    },
    "base-sat": {
      "type": "raster",
      "tiles": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
      ],
      "tileSize": 256,
      "maxzoom": 19,
      "attribution": "© Esri — Maxar, Earthstar Geographics"
    },
    "base-dark": {
      "type": "raster",
      "tiles": [
        "https://a.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
        "https://b.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png",
        "https://c.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}.png"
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
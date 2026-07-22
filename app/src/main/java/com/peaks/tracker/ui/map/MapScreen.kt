package com.peaks.tracker.ui.map

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peaks.tracker.data.model.Peak
import com.peaks.tracker.data.model.SearchResult
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Trail
import com.peaks.tracker.data.map.MapStyleHelper
import com.peaks.tracker.data.util.GeoUtils
import com.peaks.tracker.ui.theme.ThemeMode
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.text.DecimalFormat
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.foundation.isSystemInDarkTheme
import com.peaks.tracker.BuildConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    onNavigateToPeakInfo: (Peak) -> Unit,
    onNavigateToTracks: () -> Unit,
    onNavigateToTools: () -> Unit,
    themeMode: ThemeMode,
    onCycleTheme: () -> Unit,
    viewModel: MapViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showPeaksList by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var followUser by remember { mutableStateOf(true) }
    val mapViewRef = remember { mutableStateOf<MapView?>(null) }
    val offlineManager = remember {
        com.peaks.tracker.PeaksApplication.from(context).container.offlineMapManager
    }
    val prefs = remember {
        com.peaks.tracker.PeaksApplication.from(context).container.prefs
    }
    val downloadState by offlineManager.state.collectAsStateWithLifecycle()
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    // Re-read prefs when theme changes / after returning from tools (recomposition).
    val terrain3d = prefs.terrain3dEnabled
    val preferMbtiles = prefs.preferOfflineMbtiles

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { }
    LaunchedEffect(Unit) {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
            needed += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.CAMERA
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("قله‌یاب", fontWeight = FontWeight.Bold)
                        Text(
                            if (uiState.isOnline) {
                                "PeaksTracker ${BuildConfig.VERSION_NAME}"
                            } else {
                                "آفلاین · v${BuildConfig.VERSION_NAME}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) {
                        Icon(Icons.Filled.Search, "جستجو", tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    IconButton(onClick = { showPeaksList = !showPeaksList }) {
                        Icon(Icons.AutoMirrored.Filled.List, "قله‌ها", tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    IconButton(onClick = onNavigateToTools) {
                        Icon(Icons.Filled.Handyman, "ابزارها", tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    IconButton(onClick = onNavigateToTracks) {
                        Icon(Icons.Filled.Timeline, "مسیرها", tint = MaterialTheme.colorScheme.onPrimary)
                    }
                    IconButton(onClick = onCycleTheme) {
                        Icon(
                            when (themeMode) {
                                ThemeMode.LIGHT -> Icons.Filled.LightMode
                                ThemeMode.DARK -> Icons.Filled.DarkMode
                                ThemeMode.SYSTEM -> Icons.Filled.BrightnessAuto
                            },
                            "تم",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            OsmMapView(
                uiState = uiState,
                followUser = followUser,
                darkTheme = darkTheme,
                preferOfflineMbtiles = preferMbtiles,
                terrain3dEnabled = terrain3d,
                offlineManager = offlineManager,
                onPeakClicked = { peak -> viewModel.selectPeak(peak) },
                onMapTap = { lat, lon -> viewModel.onMapTap(lat, lon) },
                onMapViewReady = { mv ->
                    mapViewRef.value = mv
                    com.peaks.tracker.PeaksApplication.from(context).container.setMapView(mv)
                }
            )

            if (showSearch) {
                AdvancedSearchPanel(
                    query = uiState.searchQuery,
                    isSearching = uiState.isSearching,
                    results = uiState.searchResults,
                    history = uiState.searchHistory,
                    error = uiState.searchError,
                    minElevation = uiState.minElevationFilter,
                    onQueryChange = { viewModel.setSearchQuery(it) },
                    onSearch = { viewModel.searchPeaks() },
                    onResultClick = { peak ->
                        viewModel.commitSearchToHistory()
                        viewModel.selectPeak(peak)
                        viewModel.setTargetPeak(peak)
                        showSearch = false
                    },
                    onHistoryClick = { viewModel.applyHistoryQuery(it) },
                    onClearHistory = { viewModel.clearSearchHistory() },
                    onMinElev = { viewModel.setMinElevationFilter(it) },
                    onDismiss = { showSearch = false }
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
            ) {
                if (!uiState.isOnline) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF546E7A)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                    ) {
                        Text(
                            "حالت آفلاین — نقشهٔ کش‌شده در دسترس است",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (uiState.targetPeak != null) {
                    TargetCard(
                        peak = uiState.targetPeak!!,
                        routeDistance = uiState.routeDistance,
                        isLoadingRoute = uiState.isLoadingRoute,
                        userAltitude = uiState.userAltitude,
                        distanceMeters = uiState.distanceToTarget,
                        bearing = uiState.bearingToTarget,
                        onClear = { viewModel.clearTarget() }
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (uiState.isTracking) {
                    TrackingInfoCard(track = uiState.currentTrack)
                }
                Spacer(Modifier.height(8.dp))
                if (uiState.tappedPoint != null) {
                    TappedElevationCard(
                        lat = uiState.tappedPoint!!.lat,
                        lon = uiState.tappedPoint!!.lon,
                        elevation = uiState.tappedElevation,
                        isLoading = uiState.isLoadingTappedElev,
                        userLat = uiState.userLat,
                        userLon = uiState.userLon,
                        onClose = { viewModel.clearTappedPoint() }
                    )
                }
            }

            // Quick SOS FAB (top-end)
            FloatingActionButton(
                onClick = onNavigateToTools,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(12.dp),
                containerColor = Color(0xFFD32F2F),
                contentColor = Color.White
            ) {
                Icon(Icons.Filled.Sos, "SOS")
            }

            GpsElevationCard(
                altitude = uiState.userAltitude,
                source = uiState.userAltitudeSource,
                hasFix = uiState.gpsHasFix,
                accuracy = uiState.gpsAccuracy,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 92.dp)
            )

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                if (uiState.isTracking) {
                    FloatingActionButton(
                        onClick = { viewModel.stopTracking() },
                        containerColor = Color(0xFFE53935)
                    ) {
                        Icon(Icons.Filled.Stop, "توقف")
                    }
                } else {
                    FloatingActionButton(
                        onClick = { viewModel.startTracking() },
                        containerColor = MaterialTheme.colorScheme.primary
                    ) {
                        Icon(Icons.Filled.FiberManualRecord, "شروع ترکینگ")
                    }
                }
                SmallFloatingActionButton(
                    onClick = { viewModel.loadPeaksNearby() },
                    containerColor = MaterialTheme.colorScheme.secondary
                ) {
                    Icon(Icons.Filled.Refresh, "بروزرسانی")
                }
                SmallFloatingActionButton(
                    onClick = { followUser = !followUser },
                    containerColor = if (followUser)
                        MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Icon(
                        if (followUser) Icons.Filled.MyLocation else Icons.Filled.LocationSearching,
                        "دنبال‌کردن موقعیت"
                    )
                }
                SmallFloatingActionButton(
                    onClick = {
                        if (!uiState.isOnline) {
                            Toast.makeText(
                                context,
                                "برای دانلود نقشه آفلاین باید آنلاین باشید",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            mapViewRef.value?.let { mv ->
                                offlineManager.downloadArea(
                                    mv, uiState.userLat, uiState.userLon,
                                    radiusMeters = 12000.0, zoomMin = 10, zoomMax = 14
                                )
                            }
                        }
                    },
                    containerColor = Color(0xFF00897B)
                ) {
                    Icon(Icons.Filled.Download, "دانلود نقشه آفلاین")
                }
            }

            when (val ds = downloadState) {
                is com.peaks.tracker.data.map.OfflineMapManager.DownloadState.Starting -> {
                    OfflineBanner(text = "در حال آماده‌سازی دانلود نقشه…", color = Color(0xFF00897B))
                }
                is com.peaks.tracker.data.map.OfflineMapManager.DownloadState.Progress -> {
                    OfflineBanner(
                        text = "در حال دانلود نقشه آفلاین… (${ds.downloaded} تایل)",
                        color = Color(0xFF00897B)
                    )
                }
                is com.peaks.tracker.data.map.OfflineMapManager.DownloadState.Done -> {
                    OfflineBanner(text = "نقشه آفلاین ذخیره شد ✓", color = Color(0xFF2E7D32))
                }
                is com.peaks.tracker.data.map.OfflineMapManager.DownloadState.Failed -> {
                    OfflineBanner(text = "خطا در دانلود: ${ds.reason}", color = Color(0xFFE53935))
                }
                else -> {}
            }

            uiState.selectedPeak?.let { peak ->
                PeakInfoPopup(
                    peak = peak,
                    isTracking = uiState.isTracking,
                    routeDistance = uiState.routeDistance,
                    isLoadingRoute = uiState.isLoadingRoute,
                    trails = uiState.trails,
                    isLoadingTrails = uiState.isLoadingTrails,
                    selectedTrailId = uiState.selectedTrail?.id,
                    driveDistance = uiState.driveDistance,
                    isLoadingDrive = uiState.isLoadingDrive,
                    distanceMeters = uiState.distanceToSelected,
                    bearing = uiState.bearingToSelected,
                    onSelectTrail = { viewModel.selectTrail(it) },
                    onDismiss = { viewModel.clearSelection() },
                    onViewDetails = { onNavigateToPeakInfo(peak) },
                    onTrackToPeak = {
                        viewModel.setTargetPeak(peak)
                        if (!uiState.isTracking) viewModel.startTracking(peak.name)
                        else viewModel.setTargetPeak(peak)
                        viewModel.clearSelection()
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp)
                )
            }

            if (showPeaksList) {
                PeaksSidebar(
                    peaks = uiState.peaks,
                    isLoading = uiState.isLoadingPeaks,
                    userLat = uiState.userLat,
                    userLon = uiState.userLon,
                    onPeakClick = { viewModel.selectPeak(it); showPeaksList = false },
                    onDismiss = { showPeaksList = false },
                    error = uiState.peaksError
                )
            }
        }
    }
}

@Composable
private fun OsmMapView(
    uiState: MapUiState,
    followUser: Boolean,
    darkTheme: Boolean,
    preferOfflineMbtiles: Boolean,
    terrain3dEnabled: Boolean,
    offlineManager: com.peaks.tracker.data.map.OfflineMapManager,
    onPeakClicked: (Peak) -> Unit,
    onMapTap: (Double, Double) -> Unit,
    onMapViewReady: (MapView) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var mapView by remember { mutableStateOf<MapView?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView?.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView?.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView?.onDetach()
        }
    }

    // Theme / offline / 3D changes must update the live MapView without restart.
    LaunchedEffect(darkTheme, preferOfflineMbtiles, terrain3dEnabled, offlineManager.isMbtilesInstalled()) {
        val mv = mapView ?: return@LaunchedEffect
        val mb = offlineManager.mbtilesFileForTheme(darkTheme)
        MapStyleHelper.applyMapStyle(
            context = context,
            mapView = mv,
            darkTheme = darkTheme,
            preferOfflineMbtiles = preferOfflineMbtiles && offlineManager.isMbtilesInstalled(),
            mbtilesFile = mb
        )
        MapStyleHelper.applyTerrain3d(mv, terrain3dEnabled)
    }

    // Only re-bind heavy overlays when structural map data changes (not every GPS tick).
    val overlayKey = remember(
        uiState.peaks,
        uiState.route,
        uiState.driveRoute,
        uiState.selectedTrail,
        uiState.trails,
        uiState.currentTrack?.waypoints?.size,
        uiState.tappedPoint
    ) {
        listOf(
            uiState.peaks.size,
            uiState.peaks.map { it.id to it.elevation },
            uiState.route.size,
            uiState.driveRoute.size,
            uiState.selectedTrail?.id,
            uiState.trails.size,
            uiState.currentTrack?.waypoints?.size,
            uiState.tappedPoint
        )
    }

    AndroidView(
        // MapView has no intrinsic size — must fill the parent Box or the map is blank.
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            MapView(ctx).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                isTilesScaledToDpi = true
                minZoomLevel = 4.0
                maxZoomLevel = 19.0
                controller.setZoom(13.0)
                controller.setCenter(GeoPoint(uiState.userLat, uiState.userLon))

                val locationOverlay = MyLocationNewOverlay(GpsMyLocationProvider(ctx), this)
                locationOverlay.enableMyLocation()
                locationOverlay.enableFollowLocation()
                overlays.add(locationOverlay)

                val tapOverlay = object : org.osmdroid.views.overlay.Overlay() {
                    override fun onSingleTapUp(e: android.view.MotionEvent?, mapView: MapView?): Boolean {
                        if (e == null || mapView == null) return false
                        val gp = mapView.projection.fromPixels(e.x.toInt(), e.y.toInt()) as? GeoPoint
                            ?: return false
                        onMapTap(gp.latitude, gp.longitude)
                        return true
                    }
                }
                overlays.add(tapOverlay)

                // Initial theme-aware tiles + optional 3D rotation.
                val mb = offlineManager.mbtilesFileForTheme(darkTheme)
                MapStyleHelper.applyMapStyle(
                    context = ctx,
                    mapView = this,
                    darkTheme = darkTheme,
                    preferOfflineMbtiles = preferOfflineMbtiles && offlineManager.isMbtilesInstalled(),
                    mbtilesFile = mb
                )
                MapStyleHelper.applyTerrain3d(this, terrain3dEnabled)

                mapView = this
                onMapViewReady(this)
            }
        },
        update = { mv ->
            // Live theme / offline / 3D sync on every composition path that reaches update.
            val mb = offlineManager.mbtilesFileForTheme(darkTheme)
            MapStyleHelper.applyMapStyle(
                context = context,
                mapView = mv,
                darkTheme = darkTheme,
                preferOfflineMbtiles = preferOfflineMbtiles && offlineManager.isMbtilesInstalled(),
                mbtilesFile = mb
            )
            MapStyleHelper.applyTerrain3d(mv, terrain3dEnabled)

            mv.overlays.filterIsInstance<MyLocationNewOverlay>().firstOrNull()?.apply {
                if (followUser) enableFollowLocation() else disableFollowLocation()
            }

            // Skip full rebuild if only GPS card fields changed
            val keyHash = overlayKey.hashCode()
            val tag = mv.tag as? Int
            if (tag == keyHash) {
                return@AndroidView
            }
            mv.tag = keyHash

            val toRemove = mv.overlays.filter {
                (it is Marker && it.relatedObject != null) || it is Polyline
            }
            mv.overlays.removeAll(toRemove)

            for (peak in uiState.peaks) {
                val marker = Marker(mv).apply {
                    position = GeoPoint(peak.lat, peak.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = buildPeakMarkerIcon(context, peak.name ?: "قله")
                    title = peak.name ?: "قله"
                    snippet = if (peak.elevation != null) "${peak.elevation.toInt()}m" else "ارتفاع؟"
                    relatedObject = peak.id
                    setOnMarkerClickListener { _, _ ->
                        onPeakClicked(peak)
                        true
                    }
                }
                mv.overlays.add(marker)
            }

            if (uiState.driveRoute.isNotEmpty()) {
                val pts = uiState.driveRoute.map { GeoPoint(it.lat, it.lon) }
                val line = Polyline().apply {
                    setPoints(pts)
                    outlinePaint.apply {
                        color = AndroidColor.parseColor("#1565C0")
                        strokeWidth = 6f
                    }
                }
                mv.overlays.add(line)
            }

            uiState.selectedTrail?.let { trail ->
                val pts = trail.points.map { GeoPoint(it.lat, it.lon) }
                val line = Polyline().apply {
                    setPoints(pts)
                    outlinePaint.apply {
                        color = AndroidColor.parseColor("#2E7D32")
                        strokeWidth = 7f
                    }
                }
                mv.overlays.add(line)
            }

            if (uiState.selectedTrail == null) {
                for (trail in uiState.trails) {
                    val pts = trail.points.map { GeoPoint(it.lat, it.lon) }
                    val line = Polyline().apply {
                        setPoints(pts)
                        outlinePaint.apply {
                            color = AndroidColor.parseColor("#66BB6A")
                            strokeWidth = 3f
                            alpha = 120
                        }
                    }
                    mv.overlays.add(line)
                }
            }

            if (uiState.route.isNotEmpty() && uiState.selectedTrail == null) {
                val pts = uiState.route.map { GeoPoint(it.lat, it.lon) }
                val line = Polyline().apply {
                    setPoints(pts)
                    outlinePaint.apply {
                        color = AndroidColor.parseColor("#3F51B5")
                        strokeWidth = 5f
                    }
                }
                mv.overlays.add(line)
            }

            val track = uiState.currentTrack
            if (track != null && track.waypoints.size >= 2) {
                val geoPoints = track.waypoints.map { GeoPoint(it.lat, it.lon, it.elevation) }
                val polyline = Polyline().apply {
                    setPoints(geoPoints)
                    outlinePaint.apply {
                        color = AndroidColor.parseColor("#4CAF50")
                        strokeWidth = 7f
                    }
                }
                mv.overlays.add(polyline)
            }

            uiState.tappedPoint?.let { tp ->
                val marker = Marker(mv).apply {
                    position = GeoPoint(tp.lat, tp.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = buildDotMarker(context)
                    relatedObject = "tap"
                }
                mv.overlays.add(marker)
            }

            mv.invalidate()
        }
    )
}

/** Cache peak marker drawables to avoid reallocating bitmaps on every overlay rebuild. */
private val peakMarkerCache = ConcurrentHashMap<String, Drawable>()

private fun buildPeakMarkerIcon(context: android.content.Context, label: String = "قله"): Drawable {
    val cacheKey = label.take(14)
    peakMarkerCache[cacheKey]?.let { return it }

    val w = 160
    val h = 140
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply { isAntiAlias = true }

    val cx = w / 2f
    val triTop = 18f
    val triBottom = 104f

    paint.color = AndroidColor.argb(50, 0, 0, 0)
    canvas.drawCircle(cx, triBottom - 4f, 20f, paint)

    paint.color = AndroidColor.parseColor("#FF5722")
    paint.style = Paint.Style.FILL
    val path = Path().apply {
        moveTo(cx, triTop)
        lineTo(w - 22f, triBottom)
        lineTo(22f, triBottom)
        close()
    }
    canvas.drawPath(path, paint)

    paint.style = Paint.Style.STROKE
    paint.color = AndroidColor.WHITE
    paint.strokeWidth = 4f
    canvas.drawPath(path, paint)

    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.WHITE
    val snow = Path().apply {
        moveTo(cx, triTop)
        lineTo(cx + 16f, 50f)
        lineTo(cx + 5f, 44f)
        lineTo(cx - 5f, 52f)
        lineTo(cx - 16f, 44f)
        close()
    }
    canvas.drawPath(snow, paint)

    val labelY = triBottom + 20f
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#FFF3E0")
    val tw = if (label.length > 8) w - 16f else w - 40f
    val left = (w - tw) / 2f
    val rect = android.graphics.RectF(left, labelY, left + tw, labelY + 26f)
    canvas.drawRoundRect(rect, 8f, 8f, paint)
    paint.color = AndroidColor.parseColor("#E65100")
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f
    canvas.drawRoundRect(rect, 8f, 8f, paint)

    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.parseColor("#E65100")
    paint.textSize = 22f
    paint.typeface = Typeface.DEFAULT_BOLD
    paint.textAlign = Paint.Align.CENTER
    val display = if (label.length > 14) label.take(13) + "…" else label
    canvas.drawText(display, cx, labelY + 19f, paint)

    val drawable = BitmapDrawable(context.resources, bitmap)
    peakMarkerCache[cacheKey] = drawable
    // Cap cache size for memory safety
    if (peakMarkerCache.size > 80) {
        val first = peakMarkerCache.keys.firstOrNull()
        if (first != null) peakMarkerCache.remove(first)
    }
    return drawable
}

private fun buildDotMarker(context: android.content.Context): Drawable {
    val size = 48
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint().apply { isAntiAlias = true }
    paint.color = AndroidColor.parseColor("#E91E63")
    canvas.drawCircle(size / 2f, size / 2f, 16f, paint)
    paint.color = AndroidColor.WHITE
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 4f
    canvas.drawCircle(size / 2f, size / 2f, 16f, paint)
    return BitmapDrawable(context.resources, bitmap)
}

@Composable
private fun AdvancedSearchPanel(
    query: String,
    isSearching: Boolean,
    results: List<SearchResult>,
    history: List<String>,
    error: String?,
    minElevation: Int?,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onResultClick: (Peak) -> Unit,
    onHistoryClick: (String) -> Unit,
    onClearHistory: () -> Unit,
    onMinElev: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shadowElevation = 10.dp,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("جستجوی زنده قله / مکان…") },
                placeholder = { Text("دماوند، علم‌کوه، سبلان…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    Row {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Filled.Clear, "پاک")
                            }
                        }
                        if (isSearching) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .size(20.dp)
                                    .padding(2.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            IconButton(onClick = onSearch) {
                                Icon(Icons.Filled.TravelExplore, "جستجو")
                            }
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() })
            )

            Spacer(Modifier.height(8.dp))
            Text("فیلتر حداقل ارتفاع", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(null to "همه", 2000 to "+۲۰۰۰م", 3000 to "+۳۰۰۰م", 4000 to "+۴۰۰۰م")
                    .forEach { (value, label) ->
                        FilterChip(
                            selected = minElevation == value,
                            onClick = { onMinElev(value) },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
            }

            if (history.isNotEmpty() && query.length < 2) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تاریخچه", style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = onClearHistory) { Text("پاک کردن") }
                }
                history.take(6).forEach { h ->
                    Text(
                        h,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onHistoryClick(h) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(Modifier.height(4.dp))
            when {
                results.isNotEmpty() -> {
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                        items(results, key = { "${it.peak.id}_${it.peak.name}" }) { result ->
                            val peak = result.peak
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onResultClick(peak) }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Terrain, null, tint = Color(0xFFE65100))
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peak.name ?: "قله", fontWeight = FontWeight.Medium)
                                    Row {
                                        if (peak.elevation != null) {
                                            Text(
                                                "${peak.elevation.toInt()} م",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        result.distanceMeters?.let { d ->
                                            Text(
                                                "  ·  ${GeoUtils.formatDistance(d)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                                Icon(Icons.Filled.ChevronLeft, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider()
                        }
                    }
                }
                error != null && query.length >= 2 && !isSearching -> {
                    Text(error, color = MaterialTheme.colorScheme.error)
                }
                query.length in 1..1 -> {
                    Text(
                        "حداقل ۲ حرف وارد کنید…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text("بستن")
            }
        }
    }
}

@Composable
private fun GpsElevationCard(
    altitude: Double?,
    source: String,
    hasFix: Boolean,
    accuracy: Float,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (hasFix) Icons.Filled.GpsFixed else Icons.Filled.GpsNotFixed,
                null,
                tint = if (hasFix) MaterialTheme.colorScheme.primary else Color(0xFF9E9E9E)
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = if (altitude != null && altitude > 0) "${altitude.toInt()} متر" else "--- متر",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "ارتفاع ${
                            when (source) {
                                "gps" -> "از GPS"
                                "api" -> "از اینترنت"
                                else -> "—"
                            }
                        }",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasFix && accuracy > 0) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "±${accuracy.toInt()}م",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9E9E9E)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetCard(
    peak: Peak,
    routeDistance: Double? = null,
    isLoadingRoute: Boolean = false,
    userAltitude: Double? = null,
    distanceMeters: Double? = null,
    bearing: Double? = null,
    onClear: () -> Unit = {}
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.95f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Flag, null, tint = Color(0xFFE65100))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "مقصد: ${peak.name ?: "قله"}",
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFE65100)
                )
                if (peak.elevation != null) {
                    Text("ارتفاع: ${peak.elevation.toInt()} متر", fontSize = 12.sp)
                    val base = userAltitude ?: 0.0
                    if (base > 0) {
                        val gain = peak.elevation - base
                        Text(
                            "صعود نسبی: ${gain.toInt()} متر",
                            fontSize = 12.sp,
                            color = Color(0xFFE65100)
                        )
                    }
                }
                if (distanceMeters != null) {
                    Text(
                        "فاصله: ${GeoUtils.formatDistance(distanceMeters)}" +
                                (bearing?.let { " · ${it.toInt()}° ${GeoUtils.cardinalFa(it)}" } ?: ""),
                        fontSize = 12.sp,
                        color = Color(0xFFE65100)
                    )
                    Text(
                        "زمان: ${GeoUtils.formatDurationMinutes(GeoUtils.walkingMinutes(distanceMeters))}",
                        fontSize = 12.sp
                    )
                }
                if (isLoadingRoute) {
                    Text("در حال مسیریابی…", fontSize = 12.sp, color = Color(0xFFE65100))
                } else if (routeDistance != null && routeDistance > 0) {
                    Text(
                        "مسیر: ${GeoUtils.formatDistance(routeDistance)}",
                        fontSize = 12.sp,
                        color = Color(0xFFE65100)
                    )
                }
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Filled.Close, "پاک کردن مقصد", tint = Color(0xFFE65100))
            }
        }
    }
}

@Composable
private fun TrackingInfoCard(track: Track?) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("🔴 در حال ضبط", color = Color(0xFFE53935), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            if (track != null) {
                Spacer(Modifier.height(4.dp))
                Text("مسافت: ${GeoUtils.formatDistance(track.distance)}", fontSize = 12.sp)
                Text("نقاط: ${track.waypoints.size}", fontSize = 12.sp)
                if (track.waypoints.isNotEmpty()) {
                    Text("صعود: ${track.elevationGain.toInt()}م", fontSize = 12.sp)
                    val cur = track.currentElevation
                    if (cur > 0) Text("ارتفاع فعلی: ${cur.toInt()} متر", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun TappedElevationCard(
    lat: Double,
    lon: Double,
    elevation: Double?,
    isLoading: Boolean,
    userLat: Double,
    userLon: Double,
    onClose: () -> Unit
) {
    val dist = GeoUtils.haversineMeters(userLat, userLon, lat, lon)
    val bearing = GeoUtils.bearingDegrees(userLat, userLon, lat, lon)
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.95f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Place, null, tint = Color(0xFFC2185B))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("نقطه انتخابی", fontWeight = FontWeight.Bold, color = Color(0xFFC2185B))
                if (isLoading) {
                    Text("در حال دریافت ارتفاع…", fontSize = 12.sp)
                } else {
                    Text(
                        "ارتفاع: ${if (elevation != null && elevation > 0) "${elevation.toInt()} متر" else "نامشخص"}",
                        fontSize = 12.sp
                    )
                }
                Text(
                    "فاصله: ${GeoUtils.formatDistance(dist)} · سمت: ${bearing.toInt()}°",
                    fontSize = 12.sp
                )
                Text(
                    "${DecimalFormat("#.####").format(lat)}, ${DecimalFormat("#.####").format(lon)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "بستن") }
        }
    }
}

@Composable
private fun PeakInfoPopup(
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
        modifier = modifier.padding(16.dp),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = peak.name ?: "قله نامشخص",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, "بستن")
                }
            }
            Spacer(Modifier.height(4.dp))
            if (peak.elevation != null) {
                Text(
                    text = "ارتفاع: ${peak.elevation.toInt()} متر",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Text(
                    "در حال دریافت ارتفاع…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // Live distance estimator on selected peak
            if (distanceMeters != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Straighten, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "فاصله خط مستقیم: ${GeoUtils.formatDistance(distanceMeters)}" +
                                (bearing?.let { " · ${it.toInt()}° ${GeoUtils.cardinalFa(it)}" } ?: ""),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                val mins = GeoUtils.walkingMinutes(distanceMeters)
                Text("زمان تقریبی: ${if (mins >= 60) "${mins / 60}س ${mins % 60}د" else "$mins دقیقه"}", fontSize = 12.sp)
            }
            Text(
                text = "${DecimalFormat("#.####").format(peak.lat)}, ${DecimalFormat("#.####").format(peak.lon)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            if (isLoadingRoute) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("در حال محاسبه مسیر پیمایش…", fontSize = 12.sp)
                }
            } else if (routeDistance != null && routeDistance > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Hiking, null, tint = Color(0xFF3F51B5))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "مسیر پیمایش: ${GeoUtils.formatDistance(routeDistance)}",
                        fontSize = 12.sp,
                        color = Color(0xFF3F51B5)
                    )
                }
            }

            if (isLoadingDrive) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("در حال مسیریابی ماشین…", fontSize = 12.sp, color = Color(0xFF1565C0))
                }
            } else if (driveDistance != null && driveDistance > 0) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.DirectionsCar, null, tint = Color(0xFF1565C0))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "مسیر ماشین تا شروع: ${GeoUtils.formatDistance(driveDistance)}",
                        fontSize = 12.sp,
                        color = Color(0xFF1565C0)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "مسیرهای پیمایش (${trails.size})",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = Color(0xFF2E7D32)
            )
            if (isLoadingTrails) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("در حال بارگذاری مسیرها…", fontSize = 12.sp)
                }
            } else if (trails.isEmpty()) {
                Text(
                    "مسیر پیمایشی در OSM ثبت نشده",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val scroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp)
                        .verticalScroll(scroll)
                ) {
                    trails.forEach { trail ->
                        val isSel = trail.id == selectedTrailId
                        FilterChip(
                            selected = isSel,
                            onClick = { onSelectTrail(trail) },
                            label = {
                                Text(
                                    trail.name ?: "مسیر بدون نام",
                                    fontSize = 12.sp
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Filled.Hiking, null)
                            },
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            Button(
                onClick = onTrackToPeak,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100))
            ) {
                Icon(Icons.Filled.Directions, null)
                Spacer(Modifier.width(8.dp))
                Text(if (isTracking) "مسیریابی به این قله" else "شروع مسیر تا این قله")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onViewDetails, modifier = Modifier.fillMaxWidth()) {
                Text("اطلاعات کامل")
            }
        }
    }
}

@Composable
private fun PeaksSidebar(
    peaks: List<Peak>,
    isLoading: Boolean,
    userLat: Double,
    userLon: Double,
    onPeakClick: (Peak) -> Unit,
    onDismiss: () -> Unit,
    error: String?
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.4f))
            .clickable(onClick = onDismiss)
    ) {
        Surface(
            modifier = Modifier
                .width(320.dp)
                .fillMaxHeight()
                .align(Alignment.CenterStart),
            shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "قله‌های نزدیک",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                if (isLoading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                } else {
                    LazyColumn {
                        items(peaks, key = { it.id }) { peak ->
                            PeakListItem(
                                peak = peak,
                                distanceM = GeoUtils.haversineMeters(userLat, userLon, peak.lat, peak.lon),
                                onClick = { onPeakClick(peak) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeakListItem(peak: Peak, distanceM: Double, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Terrain, null, tint = Color(0xFFE65100))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(text = peak.name ?: "قله", fontWeight = FontWeight.Medium)
                Text(
                    text = buildString {
                        if (peak.elevation != null) append("${peak.elevation.toInt()} م · ")
                        append(GeoUtils.formatDistance(distanceM))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun OfflineBanner(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(color.copy(alpha = 0.92f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

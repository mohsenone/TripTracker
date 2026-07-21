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
    val downloadState by offlineManager.state.collectAsStateWithLifecycle()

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
                            if (uiState.isOnline) "PeaksTracker 2.1" else "آفلاین",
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
                onPeakClicked = { peak -> viewModel.selectPeak(peak) },
                onMapTap = { lat, lon -> viewModel.onMapTap(lat, lon) },
                onMapViewReady = { mv -> mapViewRef.value = mv }
            )

            if (showSearch) {
                AdvancedSearchPanel(
                    query = uiState.searchQuery,
                    isSearching = uiState.isSearching,
                    results = uiState.searchResults.map { sr -> sr.peak },
                    history = uiState.searchHistory,
                    error = uiState.searchError,
                    minElevation = uiState.minElevationFilter ?: 0,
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

            // Quick SOS FAB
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
                        if (!uiState.isTracking) viewModel.startTracking(peak.name ?: "قله")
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

// The rest of the file (OsmMapView, buildPeakMarkerIcon, AdvancedSearchPanel, etc.) remains exactly the same as original.
// Only the download button onClick was improved with the online check + Toast.

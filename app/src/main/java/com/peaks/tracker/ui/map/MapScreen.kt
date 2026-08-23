package com.peaks.tracker.ui.map
import com.peaks.tracker.ui.i18n.AppStrings
import com.peaks.tracker.R
import androidx.compose.ui.res.stringResource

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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import android.app.Activity
import android.view.WindowManager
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
import com.peaks.tracker.data.model.PlaceCategory
import com.peaks.tracker.data.model.SearchResult
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Trail
import com.peaks.tracker.data.map.MapStyleHelper
import com.peaks.tracker.data.map.MapTileSources
import com.peaks.tracker.data.util.GeoUtils
import com.peaks.tracker.ui.theme.ThemeMode
import com.peaks.tracker.ui.map.HudCorner
import com.peaks.tracker.ui.components.BrandHeader
import com.peaks.tracker.ui.components.GlassPanel
import com.peaks.tracker.ui.components.IconBadge
import com.peaks.tracker.ui.components.MapFab
import com.peaks.tracker.ui.components.RecDot
import kotlinx.coroutines.launch
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.text.DecimalFormat
import java.util.concurrent.ConcurrentHashMap
import com.peaks.tracker.BuildConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    onNavigateToPeakInfo: (Peak) -> Unit,
    onNavigateToTracks: () -> Unit,
    onNavigateToCommunity: () -> Unit = {},
    onNavigateToTools: (com.peaks.tracker.ui.tools.ToolPage) -> Unit,
    onNavigateToOfflineMaps: () -> Unit = { onNavigateToTools(com.peaks.tracker.ui.tools.ToolPage.OFFLINE_MAPS) },
    onNavigateToTerrain3D: (Double, Double) -> Unit = { _, _ -> },
    themeMode: ThemeMode,
    onCycleTheme: () -> Unit,
    widgetMyLocation: Boolean = false,
    widgetCompass: Boolean = false,
    widgetAltitude: Boolean = false,
    widgetSpeed: Boolean = false,
    widgetCorner: String = "bottom_end",
    /** Track id to apply when returning from saved-tracks list (v2.9.1). */
    pendingApplyTrackId: String? = null,
    onPendingApplyTrackConsumed: () -> Unit = {},
    viewModel: MapViewModel = viewModel()
) {
    // Stable capture for non-composable map update lambdas (avoids clash with compose.viewModel())
    val mapVm = viewModel
    val context = LocalContext.current
    val uiState by mapVm.uiState.collectAsStateWithLifecycle()
    // High-frequency GPS/nav HUD — separate flow so 1 Hz GPS does not recompose the whole screen tree.
    val gps by mapVm.gpsHud.collectAsStateWithLifecycle()
    val weather by mapVm.weather.collectAsStateWithLifecycle()
    var showPeaksList by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    // Follow / third-person: on at open so the map sits on the user immediately.
    var followUser by remember { mutableStateOf(true) }
    var userPanned by remember { mutableStateOf(false) }
    var didInitialGpsSnap by remember { mutableStateOf(false) }
    val mapViewRef = remember { mutableStateOf<MapView?>(null) }
    // Auto-center on the user's first GPS fix so the map doesn't sit on Tehran
    // until the location button is pressed. One-shot; cancelled by any pan.
    var didAutoCenter by remember { mutableStateOf(false) }
    LaunchedEffect(gps.gpsHasFix, gps.userLat, gps.userLon) {
        if (didAutoCenter || userPanned || !gps.gpsHasFix) return@LaunchedEffect
        val mv = mapViewRef.value ?: return@LaunchedEffect
        didAutoCenter = true
        if (mv.zoomLevelDouble < 13.0) mv.controller.setZoom(14.0)
        mv.controller.setCenter(GeoPoint(gps.userLat, gps.userLon))
    }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // Center of the visible map (falls back to live GPS, then Tehran if map not ready yet).
    fun openTerrain3D() {
        val center = mapViewRef.value?.mapCenter
        onNavigateToTerrain3D(
            center?.latitude ?: if (gps.gpsHasFix) gps.userLat else 35.6892,
            center?.longitude ?: if (gps.gpsHasFix) gps.userLon else 51.3890
        )
    }
    val offlineManager = remember {
        com.peaks.tracker.PeaksApplication.from(context).container.offlineMapManager
    }
    val prefs = remember {
        com.peaks.tracker.PeaksApplication.from(context).container.prefs
    }
    val compassSensor = remember {
        com.peaks.tracker.PeaksApplication.from(context).container.compassSensor
    }
    // Basemap style is user-selectable (topo default); app theme does not force tiles.
    var terrain3d by remember { mutableStateOf(prefs.terrain3dEnabled) }
    // Re-read on every composition so Tools → offline toggle applies when returning to map.
    val preferMbtiles = prefs.preferOfflineMbtiles
    var mapStyleName by remember { mutableStateOf(prefs.mapStyleName) }
    // Re-sync style name when returning from Offline Maps picker
    LaunchedEffect(Unit) {
        mapStyleName = prefs.mapStyleName
        terrain3d = prefs.terrain3dEnabled
    }
    var showMapStylePicker by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val locOk = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (locOk) {
            viewModel.onLocationPermissionGranted()
            mapViewRef.value
                ?.overlays
                ?.filterIsInstance<CompassMyLocationOverlay>()
                ?.firstOrNull()
                ?.enableMyLocation()
        }
    }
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
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.RECORD_AUDIO
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.ACTIVITY_RECOGNITION
        }
        // Tracking FGS notification on API 33+
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    // Apply track chosen from «مسیرهای ذخیره‌شده»
    LaunchedEffect(pendingApplyTrackId) {
        val id = pendingApplyTrackId ?: return@LaunchedEffect
        viewModel.applySavedTrackById(id)
        onPendingApplyTrackConsumed()
    }

    // Community nav / one-shot map errors
    LaunchedEffect(uiState.mapMessage) {
        val msg = uiState.mapMessage ?: return@LaunchedEffect
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
        viewModel.clearMapMessage()
    }

    // One-shot instant jump onto the first real fix (never pan across the country).
    LaunchedEffect(gps.gpsHasFix) {
        if (!gps.gpsHasFix || didInitialGpsSnap) return@LaunchedEffect
        val mv = mapViewRef.value ?: return@LaunchedEffect
        if (followUser) mv.snapToUser(gps.userLat, gps.userLon)
        didInitialGpsSnap = true
    }

    val composeView = LocalView.current
    DisposableEffect(uiState.drivingMode) {
        val window = (composeView.context as? Activity)?.window
        if (uiState.drivingMode) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(uiState.drivingMode) {
        if (uiState.drivingMode) {
            followUser = true
            mapViewRef.value?.snapToUser(gps.userLat, gps.userLon)
        }
    }

    // Auto-enter third-person follow when navigation starts (instant center — no laggy pan)
    LaunchedEffect(uiState.isNavigating) {
        if (uiState.isNavigating) {
            followUser = true
            mapViewRef.value?.let { mv ->
                mv.snapToUser(gps.userLat, gps.userLon)
                mv.overlays.filterIsInstance<MyLocationNewOverlay>()
                    .firstOrNull()?.enableFollowLocation()
            }
        }
    }

    // Single compass subscription for marker + HUD (avoid double SensorEventListener)
    val compassFlow = remember(compassSensor) { compassSensor.readings() }
    val compassReading by compassFlow.collectAsStateWithLifecycle(
        initialValue = com.peaks.tracker.data.sensors.CompassReading(0f, 0, false)
    )
    // Throttle compass → map overlay (sensor is 50Hz+; map only needs ~10Hz)
    var lastCompassPushMs by remember { mutableStateOf(0L) }
    LaunchedEffect(compassReading) {
        if (!compassReading.hasSensor) return@LaunchedEffect
        val now = System.currentTimeMillis()
        if (now - lastCompassPushMs < 80) return@LaunchedEffect
        lastCompassPushMs = now
        mapViewRef.value
            ?.overlays
            ?.filterIsInstance<CompassMyLocationOverlay>()
            ?.firstOrNull()
            ?.setCompassAzimuth(compassReading.azimuthDegrees)
        viewModel.updateCompassBearing(compassReading.azimuthDegrees)
    }

    /**
     * Run [action] immediately (e.g. navigate), and close the drawer in parallel.
     * Waiting for close() then navigating was fragile: the MapScreen coroutine scope
     * can be cancelled mid-close and never reach the navigation call.
     */
    fun closeDrawerThen(action: () -> Unit) {
        try {
            action()
        } finally {
            scope.launch {
                try {
                    drawerState.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(320.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surface,
                drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 20.dp)
                ) {
                    BrandHeader(
                        title = AppStrings.get(R.string.t_491b19fe0541),
                        subtitle = if (uiState.isOnline) {
                            "TripTracker ${BuildConfig.VERSION_NAME}"
                        } else {
                            "Offline · v${BuildConfig.VERSION_NAME}"
                        }
                    )
                    if (!uiState.isOnline) {
                        Text(
                            AppStrings.get(R.string.t_84af78ea3e64),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
                        )
                    }

                    // ── Map & discover ──────────────────────────────────────
                    DrawerSectionLabel(AppStrings.get(R.string.map))

                    data class MapMenuAction(
                        val icon: ImageVector,
                        val color: Color,
                        val label: String,
                        val onClick: () -> Unit
                    )
                    data class MapMenuCategory(
                        val label: String,
                        val icon: ImageVector,
                        val color: Color,
                        val defaultExpanded: Boolean = false,
                        val items: List<MapMenuAction>
                    )

                    val mapCategories = listOf(
                        MapMenuCategory(
                            label = AppStrings.get(R.string.cat_discover),
                            icon = Icons.Filled.Search,
                            color = Color(0xFF1565C0),
                            defaultExpanded = true,
                            items = listOf(
                                MapMenuAction(
                                    Icons.Filled.Search, Color(0xFF1565C0),
                                    AppStrings.get(R.string.t_8f7393ffdea8)
                                ) { closeDrawerThen { showSearch = true } },
                                MapMenuAction(
                                    Icons.AutoMirrored.Filled.List, Color(0xFF6A1B9A),
                                    AppStrings.get(R.string.t_86603e9a9c94)
                                ) {
                                    closeDrawerThen {
                                        showPeaksList = true
                                        viewModel.loadPeaksNearby()
                                    }
                                },
                                MapMenuAction(
                                    Icons.Filled.MyLocation, Color(0xFF0277BD),
                                    AppStrings.get(R.string.t_73d85b67f196)
                                ) {
                                    closeDrawerThen {
                                        followUser = true
                                        mapViewRef.value?.let { mv ->
                                            mv.snapToUser(gps.userLat, gps.userLon)
                                            mv.overlays.filterIsInstance<MyLocationNewOverlay>()
                                                .firstOrNull()?.enableFollowLocation()
                                        }
                                    }
                                },
                                MapMenuAction(
                                    Icons.Filled.Refresh, Color(0xFF00838F),
                                    AppStrings.get(R.string.t_4a1b7a4cb4e7)
                                ) { closeDrawerThen { viewModel.loadPeaksNearby() } }
                            )
                        ),
                        MapMenuCategory(
                            label = AppStrings.get(R.string.cat_tracking),
                            icon = Icons.Filled.FiberManualRecord,
                            color = Color(0xFFC62828),
                            defaultExpanded = uiState.isTracking,
                            items = buildList {
                                if (uiState.isTracking) {
                                    add(
                                        MapMenuAction(
                                            Icons.Filled.Stop, Color(0xFFC62828),
                                            AppStrings.get(R.string.stop_tracking)
                                        ) { closeDrawerThen { viewModel.stopTracking() } }
                                    )
                                } else {
                                    add(
                                        MapMenuAction(
                                            Icons.Filled.FiberManualRecord, Color(0xFFC62828),
                                            AppStrings.get(R.string.start_tracking)
                                        ) { closeDrawerThen { viewModel.startTracking() } }
                                    )
                                }
                                add(
                                    MapMenuAction(
                                        Icons.Filled.Timeline, Color(0xFF5D4037),
                                        AppStrings.get(R.string.t_04adae735272)
                                    ) { closeDrawerThen(onNavigateToTracks) }
                                )
                                add(
                                    MapMenuAction(
                                        Icons.Filled.DirectionsCar,
                                        if (uiState.drivingMode) Color(0xFF1565C0) else Color(0xFF607D8B),
                                        if (uiState.drivingMode) {
                                            AppStrings.get(R.string.drive_mode_on)
                                        } else {
                                            AppStrings.get(R.string.drive_mode_off)
                                        }
                                    ) {
                                        closeDrawerThen {
                                            val next = !uiState.drivingMode
                                            viewModel.setDrivingMode(next)
                                            if (next) {
                                                followUser = true
                                                mapViewRef.value?.snapToUser(gps.userLat, gps.userLon)
                                            }
                                        }
                                    }
                                )
                            }
                        ),
                        MapMenuCategory(
                            label = AppStrings.get(R.string.cat_basemap),
                            icon = Icons.Filled.Layers,
                            color = Color(0xFF455A64),
                            items = listOf(
                                MapMenuAction(
                                    Icons.Filled.Layers, Color(0xFF455A64),
                                    "${AppStrings.get(R.string.t_2fc92ccebbcb)}: ${MapTileSources.displayLabel(MapTileSources.byName(mapStyleName))}"
                                ) { closeDrawerThen { showMapStylePicker = true } },
                                MapMenuAction(
                                    Icons.Filled.CloudDownload, Color(0xFF2E7D32),
                                    AppStrings.get(R.string.offline_maps)
                                ) { closeDrawerThen(onNavigateToOfflineMaps) },
                                MapMenuAction(
                                    Icons.Filled.Explore, Color(0xFF6A1B9A),
                                    AppStrings.get(R.string.nav_3d_view)
                                ) {
                                    closeDrawerThen { openTerrain3D() }
                                }
                            )
                        ),
                        MapMenuCategory(
                            label = AppStrings.get(R.string.community_trails),
                            icon = Icons.Filled.Public,
                            color = Color(0xFF1565C0),
                            items = listOf(
                                MapMenuAction(
                                    Icons.Filled.Public, Color(0xFF1565C0),
                                    AppStrings.get(R.string.community_trails)
                                ) { closeDrawerThen(onNavigateToCommunity) },
                                MapMenuAction(
                                    Icons.Filled.Terrain,
                                    if (uiState.showCommunityOnMap) Color(0xFF00838F) else Color(0xFF90A4AE),
                                    if (uiState.showCommunityOnMap) {
                                        AppStrings.get(R.string.community_map_layer_on)
                                    } else {
                                        AppStrings.get(R.string.community_map_layer_off)
                                    }
                                ) {
                                    closeDrawerThen {
                                        mapVm.setShowCommunityOnMap(!uiState.showCommunityOnMap)
                                    }
                                }
                            )
                        ),
                        MapMenuCategory(
                            label = AppStrings.get(R.string.appearance),
                            icon = Icons.Filled.BrightnessAuto,
                            color = Color(0xFFF9A825),
                            items = listOf(
                                MapMenuAction(
                                    when (themeMode) {
                                        ThemeMode.LIGHT -> Icons.Filled.LightMode
                                        ThemeMode.DARK -> Icons.Filled.DarkMode
                                        ThemeMode.SYSTEM -> Icons.Filled.BrightnessAuto
                                    },
                                    Color(0xFFF9A825),
                                    AppStrings.get(R.string.t_4af20679e368)
                                ) { closeDrawerThen(onCycleTheme) }
                            )
                        )
                    )

                    mapCategories.forEach { cat ->
                        var expanded by remember(cat.label) { mutableStateOf(cat.defaultExpanded) }
                        NavigationDrawerItem(
                            icon = {
                                Box(
                                    Modifier.size(36.dp).background(cat.color.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) { Icon(cat.icon, null, tint = cat.color, modifier = Modifier.size(20.dp)) }
                            },
                            label = {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Text(cat.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Icon(
                                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            selected = false,
                            onClick = { expanded = !expanded },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                        AnimatedVisibility(
                            visible = expanded,
                            enter = expandVertically(),
                            exit = shrinkVertically()
                        ) {
                            Column(modifier = Modifier.padding(start = 12.dp)) {
                                cat.items.forEach { item ->
                                    DrawerMenuItem(
                                        icon = item.icon,
                                        iconTint = item.color,
                                        iconBg = item.color.copy(alpha = 0.12f),
                                        label = item.label,
                                        onClick = item.onClick
                                    )
                                }
                            }
                        }
                    }

                    // ── Field tools ─────────────────────────────────────────
                    DrawerSectionLabel(AppStrings.get(R.string.tools))

                    data class ToolCategory(
                        val label: String,
                        val icon: ImageVector,
                        val color: Color,
                        val tools: List<DrawerTool>
                    )

                    val categories = listOf(
                        ToolCategory(
                            AppStrings.get(R.string.cat_nav), Icons.Filled.Explore, Color(0xFF1565C0),
                            listOf(
                                DrawerTool(Icons.Filled.Explore, Color(0xFFD84315), AppStrings.get(R.string.t_0674b23b4caa), com.peaks.tracker.ui.tools.ToolPage.COMPASS),
                                DrawerTool(Icons.Filled.Terrain, Color(0xFF6A1B9A), AppStrings.get(R.string.t_8ece16e7b34a), com.peaks.tracker.ui.tools.ToolPage.ALTIMETER),
                                DrawerTool(Icons.Filled.MyLocation, Color(0xFF00838F), AppStrings.get(R.string.t_e2562d3458d6), com.peaks.tracker.ui.tools.ToolPage.MY_PIN),
                                DrawerTool(Icons.Filled.Speed, Color(0xFF1565C0), AppStrings.get(R.string.t_8f9fc45814e6), com.peaks.tracker.ui.tools.ToolPage.SPEEDOMETER),
                                DrawerTool(Icons.Filled.Straighten, Color(0xFF00838F), AppStrings.get(R.string.t_3256d3f1d2c4), com.peaks.tracker.ui.tools.ToolPage.DISTANCE),
                                DrawerTool(Icons.Filled.Speed, Color(0xFF00838F), AppStrings.get(R.string.t_73c9092d8aa8), com.peaks.tracker.ui.tools.ToolPage.PACE)
                            )
                        ),
                        ToolCategory(
                            AppStrings.get(R.string.cat_light), Icons.Filled.FlashlightOn, Color(0xFFF9A825),
                            listOf(
                                DrawerTool(Icons.Filled.FlashlightOn, Color(0xFFF9A825), AppStrings.get(R.string.t_affcd9e8e03a), com.peaks.tracker.ui.tools.ToolPage.FLASHLIGHT),
                                DrawerTool(Icons.Filled.Highlight, Color(0xFFF9A825), AppStrings.get(R.string.t_339a32ddfb00), com.peaks.tracker.ui.tools.ToolPage.SCREEN_TORCH),
                                DrawerTool(Icons.Filled.Sos, Color(0xFFC62828), AppStrings.get(R.string.t_a4b63ccd5ca1), com.peaks.tracker.ui.tools.ToolPage.SOS)
                            )
                        ),
                        ToolCategory(
                            AppStrings.get(R.string.cat_sensors), Icons.Filled.Sensors, Color(0xFF5E35B1),
                            listOf(
                                DrawerTool(Icons.Filled.Compress, Color(0xFF5E35B1), AppStrings.get(R.string.t_c60e4c9cd653), com.peaks.tracker.ui.tools.ToolPage.AIR_PRESSURE),
                                DrawerTool(Icons.Filled.SquareFoot, Color(0xFF3949AB), AppStrings.get(R.string.t_5f7faed9ebd6), com.peaks.tracker.ui.tools.ToolPage.LEVELER),
                                DrawerTool(Icons.Filled.Sensors, Color(0xFF6D4C41), AppStrings.get(R.string.t_a6509386fdf4), com.peaks.tracker.ui.tools.ToolPage.METAL_DETECTOR),
                                DrawerTool(Icons.Filled.SignalCellularAlt, Color(0xFF00695C), AppStrings.get(R.string.t_1e1fa4e65a02), com.peaks.tracker.ui.tools.ToolPage.SIGNAL),
                                DrawerTool(Icons.Filled.DirectionsWalk, Color(0xFF2E7D32), AppStrings.get(R.string.t_ff925f345fdd), com.peaks.tracker.ui.tools.ToolPage.STEPS)
                            )
                        ),
                        ToolCategory(
                            AppStrings.get(R.string.cat_camera), Icons.Filled.CameraAlt, Color(0xFF00838F),
                            listOf(
                                DrawerTool(Icons.Filled.ZoomIn, Color(0xFF00838F), AppStrings.get(R.string.t_c6ec80e5881d), com.peaks.tracker.ui.tools.ToolPage.MAGNIFIER),
                                DrawerTool(Icons.Filled.DarkMode, Color(0xFF283593), AppStrings.get(R.string.t_39a342beb641), com.peaks.tracker.ui.tools.ToolPage.NIGHT_CAM),
                                DrawerTool(Icons.Filled.Mic, Color(0xFF6A1B9A), AppStrings.get(R.string.t_cf4db8f1d716), com.peaks.tracker.ui.tools.ToolPage.SOUND_METER),
                                DrawerTool(Icons.Filled.Favorite, Color(0xFFC62828), AppStrings.get(R.string.t_0c6642330c19), com.peaks.tracker.ui.tools.ToolPage.HEART_RATE)
                            )
                        ),
                        ToolCategory(
                            AppStrings.get(R.string.cat_lan), Icons.Filled.Wifi, Color(0xFF00695C),
                            listOf(
                                DrawerTool(Icons.Filled.RecordVoiceOver, Color(0xFF00695C), AppStrings.get(R.string.t_ac2d4f3adf1b), com.peaks.tracker.ui.tools.ToolPage.WALKIE_TALKIE),
                                DrawerTool(Icons.Filled.SwapHoriz, Color(0xFF4527A0), AppStrings.get(R.string.t_bf73826db5f8), com.peaks.tracker.ui.tools.ToolPage.FILE_TRANSFER),
                                DrawerTool(Icons.Filled.Wifi, Color(0xFF0277BD), AppStrings.get(R.string.t_442b0162282f), com.peaks.tracker.ui.tools.ToolPage.LAN_INFO)
                            )
                        ),
                        ToolCategory(
                            AppStrings.get(R.string.cat_utils), Icons.Filled.Build, Color(0xFF5D4037),
                            listOf(
                                DrawerTool(Icons.Filled.WbSunny, Color(0xFFEF6C00), AppStrings.get(R.string.t_a8154349e438), com.peaks.tracker.ui.tools.ToolPage.SUN),
                                DrawerTool(Icons.Filled.Air, Color(0xFF0277BD), AppStrings.get(R.string.weather_title), com.peaks.tracker.ui.tools.ToolPage.WEATHER),
                                DrawerTool(Icons.Filled.Checklist, Color(0xFF2E7D32), AppStrings.get(R.string.t_fdef6a2cdcbd), com.peaks.tracker.ui.tools.ToolPage.CHECKLIST),
                                DrawerTool(Icons.Filled.SwapHoriz, Color(0xFF5D4037), AppStrings.get(R.string.t_65e684a8ae47), com.peaks.tracker.ui.tools.ToolPage.CONVERTER),
                                DrawerTool(Icons.Filled.Settings, Color(0xFF37474F), AppStrings.get(R.string.settings), com.peaks.tracker.ui.tools.ToolPage.SETTINGS)
                            )
                        )
                    )

                    categories.forEach { cat ->
                        var expanded by remember(cat.label) { mutableStateOf(false) }
                        NavigationDrawerItem(
                            icon = {
                                Box(
                                    Modifier.size(36.dp).background(cat.color.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) { Icon(cat.icon, null, tint = cat.color, modifier = Modifier.size(20.dp)) }
                            },
                            label = {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Text(cat.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                    Icon(
                                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            selected = false,
                            onClick = { expanded = !expanded },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                        )
                        AnimatedVisibility(
                            visible = expanded,
                            enter = expandVertically(),
                            exit = shrinkVertically()
                        ) {
                            Column(modifier = Modifier.padding(start = 12.dp)) {
                                cat.tools.forEach { entry ->
                                    DrawerMenuItem(
                                        icon = entry.icon,
                                        iconTint = entry.color,
                                        iconBg = entry.color.copy(alpha = 0.12f),
                                        label = entry.label
                                    ) {
                                        closeDrawerThen { onNavigateToTools(entry.page) }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    AltitudeDrawerCard(
                        altitudeM = if (gps.gpsHasFix) gps.userAltitude else null,
                        gpsOk = gps.gpsHasFix,
                        accuracyM = gps.gpsAccuracy,
                        provider = gps.locationProvider,
                        degraded = gps.locationDegraded,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }
        }
    ) {
        // Full-bleed map — no top app bar, no FABs (only hamburger + contextual cards)
        Box(modifier = Modifier.fillMaxSize()) {
            OsmMapView(
                uiState = uiState,
                gps = gps,
                followUser = followUser,
                navigationMode = uiState.isNavigating,
                drivingMode = uiState.drivingMode,
                preferOfflineMbtiles = preferMbtiles,
                terrain3dEnabled = terrain3d,
                mapStyleName = mapStyleName,
                offlineManager = offlineManager,
                onPeakClicked = { peak -> viewModel.selectPeak(peak) },
                onMapTap = { lat, lon -> viewModel.onMapTap(lat, lon) },
                onCommunityTrailClick = { id -> viewModel.selectCommunityTrail(id) },
                onUserPan = {
                    followUser = false
                    userPanned = true
                },
                onMapViewReady = { mv ->
                    mapViewRef.value = mv
                    mv.snapToUser(gps.userLat, gps.userLon)
                    if (gps.gpsHasFix) didInitialGpsSnap = true
                    com.peaks.tracker.PeaksApplication.from(context).container.setMapView(mv)
                    // Seed direction immediately (don't wait for next sensor delta)
                    val az = if (compassReading.hasSensor) {
                        compassReading.azimuthDegrees
                    } else if (gps.hasCompassHeading) {
                        gps.userBearing
                    } else {
                        null
                    }
                    if (az != null) {
                        mv.overlays
                            .filterIsInstance<CompassMyLocationOverlay>()
                            .firstOrNull()
                            ?.setCompassAzimuth(az)
                    }
                }
            )

            // Hamburger always on top (zIndex) so widgets never steal the menu.
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .zIndex(20f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledIconButton(
                    onClick = { scope.launch { drawerState.open() } },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(Icons.Filled.Menu, contentDescription = "Menu")
                }
                FilledIconButton(
                    onClick = { openTerrain3D() },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Icon(Icons.Filled.Explore, contentDescription = "3D")
                }
            }

            MapFab(
                onClick = {
                    val next = !uiState.drivingMode
                    viewModel.setDrivingMode(next)
                    if (next) {
                        followUser = true
                        mapViewRef.value?.snapToUser(gps.userLat, gps.userLon)
                    }
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .zIndex(20f)
            ) {
                Icon(
                    Icons.Filled.DirectionsCar,
                    contentDescription = AppStrings.get(R.string.drive_mode),
                    tint = if (uiState.drivingMode) Color(0xFF1565C0) else MaterialTheme.colorScheme.onSurface
                )
            }

            // Compass (tap = my location) + optional altitude/speed. Location button removed.
            if (!uiState.drivingMode && (widgetCompass || widgetAltitude || widgetSpeed || widgetMyLocation)) {
                val corner = HudCorner.fromKey(widgetCorner)
                val hudAlign = when (corner) {
                    HudCorner.TOP_START -> Alignment.TopStart
                    HudCorner.TOP_END -> Alignment.TopEnd
                    HudCorner.BOTTOM_START -> Alignment.BottomStart
                    HudCorner.BOTTOM_END -> Alignment.BottomEnd
                }
                MapHudWidgets(
                    // Always show compass when my-location was enabled (merged control)
                    showCompass = widgetCompass || widgetMyLocation,
                    showAltitude = widgetAltitude,
                    showSpeed = widgetSpeed,
                    showMyLocation = false,
                    compassDeg = if (compassReading.hasSensor) {
                        compassReading.azimuthDegrees
                    } else if (gps.hasCompassHeading) {
                        gps.userBearing
                    } else {
                        null
                    },
                    altitudeM = gps.userAltitude,
                    speedKmh = if (gps.gpsHasFix) gps.gpsSpeedMps * 3.6 else null,
                    gpsOk = gps.gpsHasFix,
                    onMyLocation = {
                        followUser = true
                        mapViewRef.value?.let { mv ->
                            mv.snapToUser(gps.userLat, gps.userLon)
                            mv.overlays.filterIsInstance<MyLocationNewOverlay>()
                                .firstOrNull()?.enableFollowLocation()
                        }
                    },
                    modifier = Modifier
                        .align(hudAlign)
                        .then(
                            if (corner == HudCorner.TOP_START || corner == HudCorner.TOP_END) {
                                Modifier.statusBarsPadding()
                            } else {
                                Modifier.navigationBarsPadding()
                            }
                        )
                        .padding(12.dp)
                        .zIndex(5f)
                )
            }

            // Contextual overlays only (active session / selection)
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 12.dp, top = 64.dp, end = 12.dp)
            ) {
                if (uiState.isNavigating && uiState.appliedTrack != null && !uiState.drivingMode) {
                    LiveNavCard(
                        track = uiState.appliedTrack!!,
                        remainingMeters = gps.distanceToNavEnd,
                        bearingToEnd = gps.bearingToNavEnd,
                        progressIndex = gps.navProgressIndex,
                        userBearing = gps.userBearing,
                        speedMps = gps.gpsSpeedMps,
                        onStop = {
                            followUser = false
                            viewModel.stopNavigation()
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (uiState.targetPeak != null && !uiState.isNavigating) {
                    TargetCard(
                        peak = uiState.targetPeak!!,
                        routeDistance = uiState.routeDistance,
                        isLoadingRoute = uiState.isLoadingRoute,
                        userAltitude = gps.userAltitude,
                        distanceMeters = gps.distanceToTarget,
                        bearing = gps.bearingToTarget,
                        onClear = { viewModel.clearTarget() }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (uiState.isTracking) {
                    TrackingInfoCard(
                        track = uiState.currentTrack,
                        onStop = { viewModel.stopTracking() }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                val selectedCommunity = uiState.communityTrails.find {
                    it.id == uiState.selectedCommunityTrailId
                }
                if (selectedCommunity != null && !uiState.isNavigating) {
                    CommunityTrailMapCard(
                        trail = selectedCommunity,
                        onNavigate = {
                            followUser = true
                            viewModel.navigateCommunityTrail(selectedCommunity.id)
                        },
                        onDismiss = { viewModel.selectCommunityTrail(null) }
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (uiState.drivingMode && uiState.isNavigating && uiState.appliedTrack != null) {
                    DriveInstructionBar(
                        turn = gps.navTurn,
                        distanceM = gps.navTurnDistanceM ?: gps.distanceToNavEnd ?: 0.0,
                        etaMinutes = gps.etaMinutes,
                        remainingM = gps.distanceToNavEnd,
                        destName = uiState.appliedTrack?.name.orEmpty(),
                        offRoute = gps.navOffRoute,
                        onStop = {
                            followUser = false
                            viewModel.stopNavigation()
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                } else if (uiState.drivingMode && !uiState.isNavigating) {
                    DriveIdleHint()
                    Spacer(Modifier.height(8.dp))
                }
                if (uiState.tappedPoint != null) {
                    TappedElevationCard(
                        lat = uiState.tappedPoint!!.lat,
                        lon = uiState.tappedPoint!!.lon,
                        elevation = uiState.tappedElevation,
                        isLoading = uiState.isLoadingTappedElev,
                        userLat = gps.userLat,
                        userLon = gps.userLon,
                        onClose = { viewModel.clearTappedPoint() }
                    )
                }
            }

            weather?.let { wx ->
                if (uiState.drivingMode) {
                    DriveWindChip(
                        weather = wx,
                        onClick = { onNavigateToTools(com.peaks.tracker.ui.tools.ToolPage.WEATHER) },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .navigationBarsPadding()
                            .padding(start = 12.dp, bottom = 28.dp)
                            .zIndex(12f)
                    )
                } else {
                    MapWeatherChip(
                        weather = wx,
                        onClick = { onNavigateToTools(com.peaks.tracker.ui.tools.ToolPage.WEATHER) },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .navigationBarsPadding()
                            .padding(12.dp)
                            .zIndex(12f)
                    )
                }
            }

            if (uiState.drivingMode) {
                DriveSpeedometer(
                    speedKmh = if (gps.gpsHasFix) gps.gpsSpeedMps * 3.6 else 0.0,
                    gpsOk = gps.gpsHasFix,
                    degraded = gps.locationDegraded,
                    onClick = {
                        followUser = true
                        mapViewRef.value?.snapToUser(gps.userLat, gps.userLon)
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 20.dp)
                        .zIndex(12f)
                )
            }

            if (showSearch) {
                AdvancedSearchPanel(
                    query = uiState.searchQuery,
                    isSearching = uiState.isSearching,
                    results = uiState.searchResults,
                    history = uiState.searchHistory,
                    error = uiState.searchError,
                    minElevation = uiState.minElevationFilter,
                    placeCategory = uiState.placeCategory,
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
                    onCategory = { viewModel.setPlaceCategory(it) },
                    onDismiss = { showSearch = false }
                )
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
                    distanceMeters = gps.distanceToSelected,
                    bearing = gps.bearingToSelected,
                    onSelectTrail = { viewModel.selectTrail(it) },
                    onDismiss = { viewModel.clearSelection() },
                    onViewDetails = { onNavigateToPeakInfo(peak) },
                    onTrackToPeak = {
                        // Live nav with purple path to the peak (route or straight-line).
                        viewModel.startLiveNavToPeak(peak)
                        if (!uiState.isTracking) viewModel.startTracking(peak.name)
                        viewModel.clearSelection()
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = if (uiState.drivingMode) 148.dp else 16.dp)
                )
            }

            if (showPeaksList) {
                PeaksSidebar(
                    peaks = uiState.peaks,
                    isLoading = uiState.isLoadingPeaks,
                    userLat = gps.userLat,
                    userLon = gps.userLon,
                    onPeakClick = { viewModel.selectPeak(it); showPeaksList = false },
                    onDismiss = { showPeaksList = false },
                    error = uiState.peaksError
                )
            }

            if (showMapStylePicker) {
                MapStylePickerDialog(
                    selectedName = mapStyleName,
                    onSelect = { name ->
                        mapStyleName = name
                        prefs.mapStyleName = name
                        mapViewRef.value?.let { mv ->
                            MapStyleHelper.applyMapStyle(
                                context = context,
                                mapView = mv,
                                preferOfflineMbtiles = preferMbtiles &&
                                    offlineManager.isOfflineRenderableInstalled,
                                mbtilesFile = offlineManager.mbtilesFile,
                                styleName = name,
                                mapFiles = offlineManager.mapsforgeMapFiles
                            )
                        }
                        showMapStylePicker = false
                    },
                    onDismiss = { showMapStylePicker = false }
                )
            }
            // Banner lives permanently in MainActivity (bottom strip) so it is not
            // destroyed when map overlays recompose.
        }
    }
}

@Composable
private fun MapStylePickerDialog(
    selectedName: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(AppStrings.get(R.string.t_2fc92ccebbcb), fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    AppStrings.get(R.string.t_4bda72a7a985),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                MapTileSources.SELECTABLE_STYLES.forEach { source ->
                    val name = source.name()
                    val selected = name == selectedName
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(name) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when (name) {
                                    MapTileSources.OPEN_TOPO_MAP.name(),
                                    MapTileSources.ESRI_WORLD_TOPO.name(),
                                    MapTileSources.ESRI_HILLSHADE.name() -> Icons.Filled.Terrain
                                    MapTileSources.CYCLOSM.name() -> Icons.Filled.DirectionsBike
                                    MapTileSources.ESRI_STREETS.name() -> Icons.Filled.Navigation
                                    MapTileSources.ESRI_SATELLITE.name() -> Icons.Filled.Public
                                    MapTileSources.CARTO_DARK.name() -> Icons.Filled.DarkMode
                                    else -> Icons.Filled.Map
                                },
                                contentDescription = null,
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    MapTileSources.displayLabelFa(source),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                                Text(
                                    MapTileSources.displaySubtitleFa(source),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(AppStrings.get(R.string.t_fa882772c9b6))
            }
        }
    )
}

private data class DrawerTool(
    val icon: ImageVector,
    val color: Color,
    val label: String,
    val page: com.peaks.tracker.ui.tools.ToolPage
)

@Composable
private fun DrawerSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        letterSpacing = 1.1.sp,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun DrawerMenuItem(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    label: String,
    onClick: () -> Unit
) {
    NavigationDrawerItem(
        icon = {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        },
        label = {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
        },
        selected = false,
        onClick = onClick,
        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
    )
}

@Composable
private fun AltitudeDrawerCard(
    altitudeM: Double?,
    gpsOk: Boolean,
    accuracyM: Float,
    provider: String = "none",
    degraded: Boolean = false,
    modifier: Modifier = Modifier
) {
    val statusColor = when {
        !gpsOk -> MaterialTheme.colorScheme.error
        degraded -> Color(0xFFF9A825)
        else -> Color(0xFF2E7D32)
    }
    val statusText = when {
        !gpsOk -> AppStrings.get(R.string.gps_searching)
        else -> AppStrings.get(
            R.string.fmt_location_provider_acc,
            locationProviderLabel(provider),
            accuracyM.toInt()
        )
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(statusColor.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Terrain,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = AppStrings.get(R.string.elevation),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = altitudeM?.let {
                        "${it.toInt()} ${AppStrings.get(R.string.unit_m)}"
                    } ?: "—",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor
                )
            }
        }
    }
}

/** Localized short label for multi-provider location sources. */
@Composable
private fun locationProviderLabel(provider: String): String = when (provider.lowercase()) {
    "gps" -> AppStrings.get(R.string.loc_provider_gps)
    "fused" -> AppStrings.get(R.string.loc_provider_fused)
    "network" -> AppStrings.get(R.string.loc_provider_network)
    "passive" -> AppStrings.get(R.string.loc_provider_passive)
    "last" -> AppStrings.get(R.string.loc_provider_last)
    else -> provider.ifBlank { AppStrings.get(R.string.loc_provider_unknown) }
}

@Composable
private fun OsmMapView(
    uiState: MapUiState,
    gps: MapGpsHudState,
    followUser: Boolean,
    navigationMode: Boolean = false,
    drivingMode: Boolean = false,
    preferOfflineMbtiles: Boolean,
    terrain3dEnabled: Boolean,
    mapStyleName: String,
    offlineManager: com.peaks.tracker.data.map.OfflineMapManager,
    onPeakClicked: (Peak) -> Unit,
    onMapTap: (Double, Double) -> Unit,
    onCommunityTrailClick: (String) -> Unit = {},
    onUserPan: () -> Unit,
    onMapViewReady: (MapView) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var mapView by remember { mutableStateOf<MapView?>(null) }
    val followState = rememberUpdatedState(followUser)
    val onUserPanState = rememberUpdatedState(onUserPan)
    val onCommunityClickState = rememberUpdatedState(onCommunityTrailClick)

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

    // Offline / style / 3D changes update live MapView.
        LaunchedEffect(
            preferOfflineMbtiles,
            terrain3dEnabled,
            mapStyleName,
            offlineManager.isOfflineRenderableInstalled,
            offlineManager.mapsforgeMapFiles.size
        ) {
            val mv = mapView ?: return@LaunchedEffect
            val mb = offlineManager.mbtilesFile
            MapStyleHelper.applyMapStyle(
                context = context,
                mapView = mv,
                preferOfflineMbtiles = preferOfflineMbtiles &&
                    offlineManager.isOfflineRenderableInstalled,
                mbtilesFile = mb,
                styleName = mapStyleName,
                mapFiles = offlineManager.mapsforgeMapFiles
            )
            MapStyleHelper.applyTerrain3d(mv, terrain3dEnabled)
        }

    // Structural overlay rebuild only — keep key CHEAP (ids/sizes). Elev changes must NOT rebuild.
    val overlayKey = remember(
        uiState.peaks.map { it.id },
        uiState.route.size,
        uiState.driveRoute.size,
        uiState.selectedTrail?.id,
        uiState.currentTrack?.waypoints?.size,
        uiState.appliedTrack?.id,
        uiState.appliedTrack?.waypoints?.size,
        uiState.isNavigating,
        uiState.tappedPoint,
        uiState.communityTrails.map { it.id },
        uiState.showCommunityOnMap,
        uiState.selectedCommunityTrailId,
        uiState.drivingMode
    ) {
        listOf(
            uiState.peaks.map { it.id },
            uiState.route.size,
            uiState.driveRoute.size,
            uiState.selectedTrail?.id,
            uiState.currentTrack?.waypoints?.size,
            uiState.appliedTrack?.id,
            uiState.appliedTrack?.waypoints?.size,
            uiState.isNavigating,
            uiState.tappedPoint?.lat,
            uiState.tappedPoint?.lon,
            uiState.communityTrails.map { it.id },
            uiState.showCommunityOnMap,
            uiState.selectedCommunityTrailId,
            uiState.drivingMode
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
                controller.setZoom(16.0)
                controller.setCenter(GeoPoint(gps.userLat, gps.userLon))

                // Compass-driven direction: arrow rotates with magnetometer / rotation vector
                val locationOverlay = CompassMyLocationOverlay(GpsMyLocationProvider(ctx), this)
                locationOverlay.enableMyLocation()
                // Always show the directional chevron (compass supplies bearing continuously)
                val directionIcon = buildThirdPersonDirectionIcon()
                locationOverlay.setPersonIcon(directionIcon)
                locationOverlay.setDirectionIcon(directionIcon)
                locationOverlay.setPersonAnchor(0.5f, 0.5f)
                locationOverlay.setDirectionAnchor(0.5f, 0.5f)
                locationOverlay.isDrawAccuracyEnabled = true
                locationOverlay.enableFollowLocation()
                overlays.add(locationOverlay)

                // Disable follow only on real finger drag (not programmatic animateTo/follow).
                setOnTouchListener { _, event ->
                    if (followState.value &&
                        event.actionMasked == android.view.MotionEvent.ACTION_MOVE &&
                        event.pointerCount >= 1
                    ) {
                        locationOverlay.disableFollowLocation()
                        onUserPanState.value()
                    }
                    false // never consume — map keeps handling gestures
                }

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

                // Selected basemap + disk cache + 3D rotation (default on)
                val mb = offlineManager.mbtilesFile
                MapStyleHelper.applyMapStyle(
                    context = ctx,
                    mapView = this,
                    preferOfflineMbtiles = preferOfflineMbtiles &&
                        offlineManager.isOfflineRenderableInstalled,
                    mbtilesFile = mb,
                    styleName = mapStyleName,
                    mapFiles = offlineManager.mapsforgeMapFiles
                )
                MapStyleHelper.applyTerrain3d(this, terrain3dEnabled)

                mapView = this
                onMapViewReady(this)
            }
        },
        update = { mv ->
            // Style/3D applied only in LaunchedEffect — NOT every GPS tick (was a major lag source)

            val overlay = mv.overlays.filterIsInstance<MyLocationNewOverlay>().firstOrNull()
            if (drivingMode && followUser) {
                overlay?.disableFollowLocation()
                val heading = NavGuidance.headingForDrive(gps)
                MapStyleHelper.applyNavHeading(mv, heading, enabled = true)
                val ahead = NavGuidance.lookAheadPoint(
                    gps.userLat, gps.userLon, heading, gps.gpsSpeedMps
                )
                mv.controller.stopAnimation(false)
                val z = NavGuidance.zoomForSpeedKmh(
                    if (gps.gpsHasFix) gps.gpsSpeedMps * 3.6 else 0.0
                )
                if (kotlin.math.abs(mv.zoomLevelDouble - z) > 0.4) {
                    mv.controller.setZoom(z)
                }
                mv.controller.setCenter(ahead)
            } else {
                overlay?.apply {
                    if (followUser) enableFollowLocation() else disableFollowLocation()
                }
                if (navigationMode && (followUser || terrain3dEnabled)) {
                    if (gps.hasCompassHeading || gps.gpsHasFix) {
                        MapStyleHelper.applyNavHeading(mv, gps.userBearing, enabled = true)
                    }
                } else if (!drivingMode && !navigationMode && !terrain3dEnabled &&
                    kotlin.math.abs(mv.mapOrientation) > 0.01f
                ) {
                    mv.mapOrientation = 0f
                }
            }

            // Skip full rebuild if only GPS card fields changed
            val keyHash = overlayKey.hashCode()
            val tag = mv.tag as? Int
            if (tag == keyHash) {
                if (navigationMode) {
                    updateRemainingNavPolyline(mv, uiState, gps)
                    mv.invalidate()
                }
                return@AndroidView
            }
            mv.tag = keyHash

            val toRemove = mv.overlays.filter {
                (it is Marker && it.relatedObject != null) || it is Polyline
            }
            mv.overlays.removeAll(toRemove)

            // Cap markers hard — each Bitmap marker is expensive
            val peaksToDraw = uiState.peaks.take(if (drivingMode) 12 else 36)
            for (peak in peaksToDraw) {
                val marker = Marker(mv).apply {
                    position = GeoPoint(peak.lat, peak.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    icon = buildPeakMarkerIcon(
                        context,
                        peak.name ?: AppStrings.get(R.string.t_9817d4b7d49a),
                        placeType = peak.type
                    )
                    title = peak.name ?: AppStrings.get(R.string.t_9817d4b7d49a)
                    relatedObject = peak.id
                    setOnMarkerClickListener { _, _ ->
                        onPeakClicked(peak)
                        true
                    }
                }
                mv.overlays.add(marker)
            }

            if (uiState.driveRoute.isNotEmpty()) {
                val pts = uiState.driveRoute
                    .let { if (it.size > 200) it.filterIndexed { i, _ -> i % 3 == 0 || i == it.lastIndex } else it }
                    .map { GeoPoint(it.lat, it.lon) }
                val line = Polyline().apply {
                    setPoints(pts)
                    outlinePaint.apply {
                        color = AndroidColor.parseColor("#1565C0")
                        strokeWidth = 5f
                    }
                }
                mv.overlays.add(line)
            }

            // Overpass پاکوب layer removed — no OSM path/footway polylines on map.

            // Community trails — cap count + downsample geometry for FPS
            if (uiState.showCommunityOnMap) {
                for (ct in uiState.communityTrails.take(12)) {
                    val geom = ct.geometry
                    val selected = ct.id == uiState.selectedCommunityTrailId
                    if (!geom.isNullOrEmpty() && geom.size >= 2) {
                        val sampled = if (geom.size > 120) {
                            geom.filterIndexed { i, _ -> i % 3 == 0 || i == geom.lastIndex }
                        } else geom
                        val pts = sampled.map { GeoPoint(it.lat, it.lon) }
                        val line = Polyline().apply {
                            setPoints(pts)
                            outlinePaint.apply {
                                color = AndroidColor.parseColor(
                                    if (selected) "#E65100" else "#0288D1"
                                )
                                strokeWidth = if (selected) 7f else 4f
                                alpha = if (selected) 220 else 150
                            }
                            title = ct.title
                            setOnClickListener { _, _, _ ->
                                onCommunityClickState.value(ct.id)
                                true
                            }
                        }
                        mv.overlays.add(line)
                    }
                    val startLat = ct.start_lat ?: geom?.firstOrNull()?.lat
                    val startLon = ct.start_lon ?: geom?.firstOrNull()?.lon
                    if (startLat != null && startLon != null) {
                        mv.overlays.add(
                            Marker(mv).apply {
                                position = GeoPoint(startLat, startLon)
                                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                                title = ct.title
                                relatedObject = "community:${ct.id}"
                                icon = buildCommunityTrailIcon(context, selected)
                                setOnMarkerClickListener { _, _ ->
                                    onCommunityClickState.value(ct.id)
                                    true
                                }
                            }
                        )
                    }
                }
            }

            // Preview route (not yet in live nav) — indigo
            if (uiState.route.isNotEmpty() && uiState.selectedTrail == null && !uiState.isNavigating) {
                val pts = uiState.route.map { GeoPoint(it.lat, it.lon) }
                val line = Polyline().apply {
                    setPoints(pts)
                    outlinePaint.apply {
                        color = AndroidColor.parseColor("#5E35B1")
                        strokeWidth = 6f
                        alpha = 180
                    }
                }
                mv.overlays.add(line)
            }

            // Live navigation path — purple (full + remaining highlight)
            val applied = uiState.appliedTrack
            if (applied != null && applied.waypoints.size >= 2) {
                val geoPoints = applied.waypoints.map { GeoPoint(it.lat, it.lon, it.elevation) }
                val progressIdx = gps.navProgressIndex.coerceIn(0, geoPoints.lastIndex)

                val traveledColor = if (uiState.drivingMode) "#90CAF9" else "#7B1FA2"
                val remainColor = if (uiState.drivingMode) "#1A73E8" else "#AB47BC"
                val fullLine = Polyline().apply {
                    setPoints(geoPoints)
                    outlinePaint.apply {
                        color = AndroidColor.parseColor(traveledColor)
                        strokeWidth = if (uiState.drivingMode) 16f else 12f
                        alpha = 140
                    }
                }
                mv.overlays.add(fullLine)

                if (progressIdx < geoPoints.lastIndex) {
                    val remainingPts = buildList {
                        if (gps.gpsHasFix) {
                            add(GeoPoint(gps.userLat, gps.userLon))
                        }
                        addAll(geoPoints.subList(progressIdx, geoPoints.size))
                    }
                    if (remainingPts.size >= 2) {
                        val remainLine = Polyline().apply {
                            setPoints(remainingPts)
                            outlinePaint.apply {
                                color = AndroidColor.parseColor(remainColor)
                                strokeWidth = if (uiState.drivingMode) 18f else 14f
                                alpha = 240
                            }
                            title = NAV_REMAINING_TITLE
                        }
                        mv.overlays.add(remainLine)
                    }
                }

                val start = applied.waypoints.first()
                val end = applied.waypoints.last()
                mv.overlays.add(
                    Marker(mv).apply {
                        position = GeoPoint(start.lat, start.lon)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = buildNavEndpointIcon(context, isStart = true)
                        relatedObject = "nav_start"
                        title = AppStrings.get(R.string.t_db116c8bc01b)
                    }
                )
                mv.overlays.add(
                    Marker(mv).apply {
                        position = GeoPoint(end.lat, end.lon)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = buildNavEndpointIcon(context, isStart = false)
                        relatedObject = "nav_end"
                        title = AppStrings.get(R.string.t_ef12fce28edc)
                    }
                )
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

@Composable
private fun CommunityTrailMapCard(
    trail: com.peaks.tracker.data.model.CommunityTrail,
    onNavigate: () -> Unit,
    onDismiss: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.secondary
    GlassPanel {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Filled.Terrain, accent, size = 40.dp, iconSize = 22.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = trail.title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 2
                    )
                    Text(
                        text = String.format(
                            "%.1f km · +%d m · %s",
                            trail.distance_m / 1000.0,
                            trail.elev_gain_m.toInt(),
                            trail.difficulty
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Filled.Close, contentDescription = null)
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onNavigate,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Filled.Navigation,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(AppStrings.get(R.string.community_navigate))
            }
        }
    }
}

@Composable
private fun LiveNavCard(
    track: Track,
    remainingMeters: Double?,
    bearingToEnd: Double?,
    progressIndex: Int,
    userBearing: Float,
    speedMps: Float,
    onStop: () -> Unit
) {
    val totalPts = track.waypoints.size.coerceAtLeast(1)
    val progressPct = ((progressIndex.toFloat() / (totalPts - 1).coerceAtLeast(1)) * 100f)
        .toInt().coerceIn(0, 100)
    val speedKmh = speedMps * 3.6f
    val relativeTurn = if (bearingToEnd != null) {
        GeoUtils.bearingDelta(userBearing.toDouble(), bearingToEnd)
    } else 0.0
    val accent = MaterialTheme.colorScheme.tertiary

    GlassPanel(radius = 16.dp) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Navigation,
                contentDescription = null,
                tint = accent,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = relativeTurn.toFloat() }
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    remainingMeters?.let { GeoUtils.formatDistance(it) } ?: "—",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1
                )
                Text(
                    buildString {
                        append(track.name.take(22))
                        if (speedKmh >= 0.5f) append(" · ").append(String.format("%.0f km/h", speedKmh))
                        append(" · ").append(progressPct).append('%')
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                    maxLines = 1
                )
            }
            IconButton(
                onClick = onStop,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    Icons.Filled.Close,
                    AppStrings.get(R.string.t_9dfc4602c4be),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun AdvancedSearchPanel(
    query: String,
    isSearching: Boolean,
    results: List<SearchResult>,
    history: List<String>,
    error: String?,
    minElevation: Int?,
    placeCategory: PlaceCategory,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onResultClick: (Peak) -> Unit,
    onHistoryClick: (String) -> Unit,
    onClearHistory: () -> Unit,
    onMinElev: (Int?) -> Unit,
    onCategory: (PlaceCategory) -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shadowElevation = 12.dp,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text(AppStrings.get(R.string.search_places_label)) },
                placeholder = { Text(AppStrings.get(R.string.search_places_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    Row {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Filled.Clear, AppStrings.get(R.string.t_2bb0c09d0e79))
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
                                Icon(Icons.Filled.TravelExplore, AppStrings.get(R.string.t_0da0a4d37d3f))
                            }
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() })
            )

            Spacer(Modifier.height(8.dp))
            Text(AppStrings.get(R.string.search_category), style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    PlaceCategory.ALL to AppStrings.get(R.string.place_all),
                    PlaceCategory.PEAK to AppStrings.get(R.string.place_peak),
                    PlaceCategory.WATERFALL to AppStrings.get(R.string.place_waterfall),
                    PlaceCategory.LAKE to AppStrings.get(R.string.place_lake),
                    PlaceCategory.RECREATION to AppStrings.get(R.string.place_recreation),
                    PlaceCategory.HISTORIC to AppStrings.get(R.string.place_historic)
                ).forEach { (cat, label) ->
                    FilterChip(
                        selected = placeCategory == cat,
                        onClick = { onCategory(cat) },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }

            if (placeCategory == PlaceCategory.PEAK || placeCategory == PlaceCategory.ALL) {
                Spacer(Modifier.height(6.dp))
                Text(AppStrings.get(R.string.t_66cae09f526c), style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        null to AppStrings.get(R.string.t_fe6418550780),
                        2000 to AppStrings.get(R.string.t_68198adf8ba2),
                        3000 to AppStrings.get(R.string.t_3ed6dab50b98),
                        4000 to AppStrings.get(R.string.t_ce280898c65f)
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = minElevation == value,
                            onClick = { onMinElev(value) },
                            label = { Text(label, fontSize = 12.sp) }
                        )
                    }
                }
            }

            if (history.isNotEmpty() && query.length < 2) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(AppStrings.get(R.string.t_9daaca3be21a), style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = onClearHistory) { Text(AppStrings.get(R.string.t_ae6ae38057c1)) }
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
                            val cat = peak.category
                            val iconTint = when (cat) {
                                PlaceCategory.WATERFALL -> Color(0xFF0288D1)
                                PlaceCategory.LAKE -> Color(0xFF00838F)
                                PlaceCategory.RECREATION -> Color(0xFF2E7D32)
                                PlaceCategory.HISTORIC -> Color(0xFF6A1B9A)
                                else -> Color(0xFFE65100)
                            }
                            val icon = when (cat) {
                                PlaceCategory.WATERFALL -> Icons.Filled.WaterDrop
                                PlaceCategory.LAKE -> Icons.Filled.Waves
                                PlaceCategory.RECREATION -> Icons.Filled.Park
                                PlaceCategory.HISTORIC -> Icons.Filled.AccountBalance
                                else -> Icons.Filled.Terrain
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onResultClick(peak) }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(icon, null, tint = iconTint)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        peak.name ?: AppStrings.get(R.string.t_9817d4b7d49a),
                                        fontWeight = FontWeight.Medium
                                    )
                                    Row {
                                        Text(
                                            peak.type ?: cat.key,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = iconTint
                                        )
                                        if (peak.elevation != null) {
                                            Text(
                                                "  ·  ${peak.elevation.toInt()} m",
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
                        AppStrings.get(R.string.t_88968e1fce0a),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text(AppStrings.get(R.string.t_fa882772c9b6))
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
                    text = if (altitude != null && altitude > 0) "${altitude.toInt()} m" else AppStrings.get(R.string.t_293b9845a37a),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = when (source.lowercase()) {
                            "gps" -> AppStrings.get(R.string.elev_source_gps)
                            "fused" -> AppStrings.get(R.string.elev_source_fused)
                            "network" -> AppStrings.get(R.string.elev_source_network)
                            "passive", "last" -> AppStrings.get(R.string.elev_source_fallback)
                            "api" -> AppStrings.get(R.string.elev_source_api)
                            "baro", "barometer" -> AppStrings.get(R.string.elev_source_baro)
                            else -> AppStrings.get(R.string.elev_source_unknown)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasFix && accuracy > 0) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "±${accuracy.toInt()} m",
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
    val accent = MaterialTheme.colorScheme.tertiary
    GlassPanel(radius = 16.dp) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Flag,
                null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    peak.name ?: AppStrings.get(R.string.t_9817d4b7d49a),
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    fontSize = 12.sp,
                    maxLines = 1
                )
                val bits = buildList {
                    distanceMeters?.let { add(GeoUtils.formatDistance(it)) }
                    peak.elevation?.let { add("${it.toInt()} m") }
                    if (isLoadingRoute) add("…")
                    else routeDistance?.takeIf { it > 0 }?.let {
                        add("route ${GeoUtils.formatDistance(it)}")
                    }
                }
                if (bits.isNotEmpty()) {
                    Text(
                        bits.joinToString(" · "),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            IconButton(onClick = onClear, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Filled.Close,
                    AppStrings.get(R.string.t_0acf77ae9d7d),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun TrackingInfoCard(
    track: Track?,
    onStop: () -> Unit = {}
) {
    GlassPanel(radius = 16.dp) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RecDot()
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    AppStrings.get(R.string.t_49caf6a54ec3),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1
                )
                if (track != null) {
                    Text(
                        buildString {
                            append(GeoUtils.formatDistance(track.distance))
                            append(" · ")
                            append(track.waypoints.size)
                            append(" pts")
                            if (track.elevationGain > 0) {
                                append(" · +")
                                append(track.elevationGain.toInt())
                                append('m')
                            }
                        },
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }
            }
            FilledTonalButton(
                onClick = onStop,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(0xFFC62828),
                    contentColor = Color.White
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.height(28.dp)
            ) {
                Icon(
                    Icons.Filled.Stop,
                    contentDescription = AppStrings.get(R.string.stop_tracking),
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    AppStrings.get(R.string.stop_tracking),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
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
    GlassPanel(radius = 16.dp) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Place, null, tint = MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    AppStrings.get(R.string.t_e451da74eff0),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.secondary
                )
                if (isLoading) {
                    Text(AppStrings.get(R.string.t_3670d132e0a0), fontSize = 12.sp)
                } else {
                    Text(
                        "Elevation: ${if (elevation != null && elevation > 0) "${elevation.toInt()} m" else AppStrings.get(R.string.t_264f61d0e11d)}",
                        fontSize = 12.sp
                    )
                }
                Text(
                    "Distance: ${GeoUtils.formatDistance(dist)} · bearing: ${bearing.toInt()}°",
                    fontSize = 12.sp
                )
                Text(
                    "${DecimalFormat("#.####").format(lat)}, ${DecimalFormat("#.####").format(lon)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, AppStrings.get(R.string.t_fa882772c9b6)) }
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
    GlassPanel(modifier = modifier.padding(horizontal = 16.dp), radius = 24.dp) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = peak.name ?: AppStrings.get(R.string.t_4c822d5cd003),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, AppStrings.get(R.string.t_fa882772c9b6))
                }
            }
            Spacer(Modifier.height(4.dp))
            if (peak.elevation != null) {
                Text(
                    text = "Elevation: ${peak.elevation.toInt()} m",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Text(
                    AppStrings.get(R.string.t_3670d132e0a0),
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
                        "Straight-line: ${GeoUtils.formatDistance(distanceMeters)}" +
                                (bearing?.let { " · ${it.toInt()}° ${GeoUtils.cardinalFa(it)}" } ?: ""),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                val mins = GeoUtils.walkingMinutes(distanceMeters)
                Text("ETA: ${if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "$mins min"}", fontSize = 12.sp)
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
                    Text(AppStrings.get(R.string.t_e5e816da6af6), fontSize = 12.sp)
                }
            } else if (routeDistance != null && routeDistance > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Hiking, null, tint = Color(0xFF3F51B5))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Trail: ${GeoUtils.formatDistance(routeDistance)}",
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
                    Text(AppStrings.get(R.string.t_5c7fec61a44f), fontSize = 12.sp, color = Color(0xFF1565C0))
                }
            } else if (driveDistance != null && driveDistance > 0) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.DirectionsCar, null, tint = Color(0xFF1565C0))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Drive to start: ${GeoUtils.formatDistance(driveDistance)}",
                        fontSize = 12.sp,
                        color = Color(0xFF1565C0)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "Trails (${trails.size})",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.primary
            )
            if (isLoadingTrails) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(AppStrings.get(R.string.t_b86a2e1cf91b), fontSize = 12.sp)
                }
            } else if (trails.isEmpty()) {
                Text(
                    AppStrings.get(R.string.t_9ba2524a02f6),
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
                                    trail.name ?: AppStrings.get(R.string.t_c549058bc309),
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
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Filled.Directions, null)
                Spacer(Modifier.width(8.dp))
                Text(if (isTracking) AppStrings.get(R.string.t_3d288a2a59ce) else AppStrings.get(R.string.t_706cd7424c5b))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onViewDetails,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(AppStrings.get(R.string.t_945fcb629e15))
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
            .background(Color.Black.copy(alpha = 0.38f))
            .clickable(onClick = onDismiss)
    ) {
        Surface(
            modifier = Modifier
                .width(320.dp)
                .fillMaxHeight()
                .align(Alignment.CenterStart),
            shape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = AppStrings.get(R.string.t_9d85e3708c98),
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
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBadge(Icons.Filled.Terrain, MaterialTheme.colorScheme.tertiary, size = 36.dp, iconSize = 18.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(text = peak.name ?: AppStrings.get(R.string.t_9817d4b7d49a), fontWeight = FontWeight.Medium)
                Text(
                    text = buildString {
                        if (peak.elevation != null) append("${peak.elevation.toInt()} m · ")
                        append(GeoUtils.formatDistance(distanceM))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Jump the camera onto [lat]/[lon] with no pan animation. */
private fun MapView.snapToUser(lat: Double, lon: Double, minZoom: Double = 16.0) {
    controller.stopAnimation(false)
    if (zoomLevelDouble < minZoom) controller.setZoom(minZoom)
    controller.setCenter(GeoPoint(lat, lon))
}



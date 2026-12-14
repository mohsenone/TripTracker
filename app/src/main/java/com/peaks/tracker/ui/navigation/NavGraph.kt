package com.peaks.tracker.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.currentBackStackEntryAsState
import com.peaks.tracker.R
import com.peaks.tracker.ui.ads.AdConfig
import com.peaks.tracker.ui.ads.AdiveryBanner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.google.gson.Gson
import com.peaks.tracker.data.model.Peak
import com.peaks.tracker.data.util.AppLanguage
import com.peaks.tracker.ui.map.MapViewModel
import com.peaks.tracker.ui.peaks.PeakInfoScreen
import com.peaks.tracker.ui.theme.ColorPalette
import com.peaks.tracker.ui.theme.ThemeMode
import com.peaks.tracker.ui.tools.ToolPage
import com.peaks.tracker.ui.tools.ToolsScreen
import com.peaks.tracker.ui.community.CommunityTrailsScreen
import com.peaks.tracker.ui.tracking.TrackingListScreen
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import com.peaks.tracker.ui.map.MapLibreMapScreen
import com.peaks.tracker.ui.map.MapViewMode

object Routes {
    const val MAP = "map"
    const val PEAK_INFO = "peak_info/{peakJson}"
    const val TRACKS = "tracks"
    const val COMMUNITY = "community"
    const val TOOLS = "tools"
    const val TOOLS_PAGE = "tools/{toolPage}"
    const val TOOLS_OFFLINE = "tools_offline"
    const val TERRAIN_3D = "terrain_3d/{lat}/{lon}"
    const val SKY_EVENTS = "sky_events"

    const val KEY_APPLY_TRACK_ID = "apply_track_id"

    /** Locale-safe double formatting for route args (never "%f" — comma decimal). */
    fun d(v: Double): String = String.format(java.util.Locale.US, "%.5f", v)

    fun terrain3d(lat: Double, lon: Double): String = "terrain_3d/${d(lat)}/${d(lon)}"

    fun peakInfo(peak: Peak): String {
        val json = Gson().toJson(peak)
        return "peak_info/${java.net.URLEncoder.encode(json, "UTF-8")}"
    }

    fun tools(page: ToolPage = ToolPage.HUB): String =
        if (page == ToolPage.HUB) TOOLS else "tools/${page.name}"
}

@Composable
fun PeaksNavHost(
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    onCycleTheme: () -> Unit,
    colorPalette: ColorPalette,
    onColorPaletteChange: (ColorPalette) -> Unit,
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    widgetMyLocation: Boolean,
    widgetCompass: Boolean,
    widgetAltitude: Boolean,
    widgetSpeed: Boolean,
    widgetCorner: String = "bottom_end",
    onWidgetMyLocation: (Boolean) -> Unit,
    onWidgetCompass: (Boolean) -> Unit,
    onWidgetAltitude: (Boolean) -> Unit,
    onWidgetSpeed: (Boolean) -> Unit,
    onWidgetCorner: (String) -> Unit = {},
    onRestartTour: () -> Unit,
    modifier: Modifier = Modifier
) {
    val navController = rememberNavController()
    val currentEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentEntry?.destination?.route
    // Peak detail and sky keep a back button and no bar. Every other screen
    // shows the bar so those features stay one tap away.
    val showBottomBar = currentRoute != null &&
        currentRoute != Routes.SKY_EVENTS &&
        !currentRoute.startsWith("peak_info")

    fun navigateTop(route: String) {
        navController.navigate(route) {
            // Keep the map under every tab so Back returns there, and don't
            // pile up a new copy of a tab the user already opened.
            popUpTo(Routes.MAP) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun goTools(page: ToolPage = ToolPage.HUB) {
        val dest = when (page) {
            ToolPage.OFFLINE_MAPS -> Routes.TOOLS_OFFLINE
            ToolPage.HUB -> Routes.TOOLS
            else -> Routes.tools(page)
        }
        navigateTop(dest)
    }

    fun openSky() {
        navController.navigate(Routes.SKY_EVENTS) { launchSingleTop = true }
    }

    fun tabSelected(tab: String): Boolean {
        val route = currentRoute ?: return false
        return when (tab) {
            Routes.MAP -> route == Routes.MAP || route.startsWith("terrain_3d/")
            Routes.TOOLS -> route == Routes.TOOLS ||
                route == Routes.TOOLS_OFFLINE ||
                route.startsWith("tools/")
            else -> route == tab
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        // The bar below owns the navigation-bar inset. Screens must not add it again.
        contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
        bottomBar = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .navigationBarsPadding()
            ) {
                if (showBottomBar) {
                    NavigationBar(
                        windowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        NavigationBarItem(
                            selected = tabSelected(Routes.MAP),
                            onClick = { navigateTop(Routes.MAP) },
                            icon = { Icon(Icons.Filled.Map, contentDescription = null) },
                            label = { Text(stringResource(R.string.map), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            alwaysShowLabel = true
                        )
                        NavigationBarItem(
                            selected = tabSelected(Routes.TRACKS),
                            onClick = { navigateTop(Routes.TRACKS) },
                            icon = { Icon(Icons.Filled.Timeline, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_tracks), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            alwaysShowLabel = true
                        )
                        NavigationBarItem(
                            selected = tabSelected(Routes.COMMUNITY),
                            onClick = { navigateTop(Routes.COMMUNITY) },
                            icon = { Icon(Icons.Filled.Group, contentDescription = null) },
                            label = { Text(stringResource(R.string.nav_community), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            alwaysShowLabel = true
                        )
                        NavigationBarItem(
                            selected = tabSelected(Routes.TOOLS),
                            onClick = { navigateTop(Routes.TOOLS) },
                            icon = { Icon(Icons.Filled.Build, contentDescription = null) },
                            label = { Text(stringResource(R.string.tools), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            alwaysShowLabel = true
                        )
                    }
                }
                if (AdConfig.isBannerConfigured) {
                    AdiveryBanner(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    ) { shellPadding ->
    NavHost(
        navController = navController,
        startDestination = Routes.MAP,
        modifier = Modifier
            .fillMaxSize()
            .padding(shellPadding)
    ) {
        composable(Routes.MAP) { backStackEntry ->
            val applyTrackId by backStackEntry.savedStateHandle
                .getStateFlow(Routes.KEY_APPLY_TRACK_ID, null as String?)
                .collectAsStateWithLifecycle()

            // Same MapViewModel instance is the single source of recording truth.
            val mapViewModel: MapViewModel = viewModel()

            // Apply a saved track chosen from the tracks list (single-writer rule:
            // only the FGS records; this just loads it for display + nav).
            LaunchedEffect(applyTrackId) {
                if (applyTrackId != null) {
                    mapViewModel.applySavedTrackById(applyTrackId!!)
                    backStackEntry.savedStateHandle.remove<String>(Routes.KEY_APPLY_TRACK_ID)
                }
            }

            MapLibreMapScreen(
                mapViewModel = mapViewModel,
                onBack = null,
                onNavigateToPeakInfo = { peak ->
                    navController.navigate(Routes.peakInfo(peak))
                },
                onNavigateToTracks = { navigateTop(Routes.TRACKS) },
                onNavigateToCommunity = { navigateTop(Routes.COMMUNITY) },
                onNavigateToTools = { page -> goTools(page) },
                onNavigateToOfflineMaps = { goTools(ToolPage.OFFLINE_MAPS) },
                onNavigateToTerrain3D = { lat, lon ->
                    navController.navigate(Routes.terrain3d(lat, lon)) {
                        launchSingleTop = true
                    }
                },
                onNavigateToSkyEvents = { openSky() }
            )
        }

        composable(Routes.SKY_EVENTS) {
            com.peaks.tracker.ui.astro.SkyEventsScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Routes.PEAK_INFO,
            arguments = listOf(navArgument("peakJson") { type = NavType.StringType })
        ) { backStackEntry ->
            val json = backStackEntry.arguments?.getString("peakJson") ?: return@composable
            val peak = remember(json) {
                val decoded = java.net.URLDecoder.decode(json, "UTF-8")
                Gson().fromJson(decoded, Peak::class.java)
            }
            PeakInfoScreen(
                peak = peak,
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.TRACKS) {
            TrackingListScreen(
                onBack = { navController.popBackStack() },
                onApplyTrack = { track ->
                    navController.previousBackStackEntry
                        ?.savedStateHandle
                        ?.set(Routes.KEY_APPLY_TRACK_ID, track.id)
                    navController.popBackStack()
                }
            )
        }

        composable(
            route = Routes.TERRAIN_3D,
            arguments = listOf(
                navArgument("lat") { type = NavType.FloatType },
                navArgument("lon") { type = NavType.FloatType }
            )
        ) { backStackEntry ->
            val lat = backStackEntry.arguments?.getFloat("lat")?.toDouble() ?: 35.6892
            val lon = backStackEntry.arguments?.getFloat("lon")?.toDouble() ?: 51.3890
            // Same MapViewModel instance as the 2D map: recording has ONE writer
            // (single-writer rule — the FGS only keeps the location stream alive).
            val mapViewModel: MapViewModel = viewModel(navController.getBackStackEntry(Routes.MAP))
            MapLibreMapScreen(
                mapViewModel = mapViewModel,
                initialMode = MapViewMode.ORBIT_3D,
                onBack = { navController.popBackStack() },
                onNavigateToPeakInfo = { peak ->
                    navController.navigate(Routes.peakInfo(peak))
                },
                onNavigateToTracks = { navigateTop(Routes.TRACKS) },
                onNavigateToCommunity = { navigateTop(Routes.COMMUNITY) },
                onNavigateToTools = { page -> goTools(page) },
                onNavigateToOfflineMaps = { goTools(ToolPage.OFFLINE_MAPS) },
                onNavigateToSkyEvents = { openSky() }
            )
        }

        composable(Routes.COMMUNITY) {
            CommunityTrailsScreen(
                onBack = { navController.popBackStack() },
                onApplyImportedTrack = { trackId ->
                    navController.previousBackStackEntry
                        ?.savedStateHandle
                        ?.set(Routes.KEY_APPLY_TRACK_ID, trackId)
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.TOOLS) {
            ToolsScreen(
                onBack = { navController.popBackStack() },
                themeMode = themeMode,
                onThemeChange = onThemeChange,
                colorPalette = colorPalette,
                onColorPaletteChange = onColorPaletteChange,
                language = language,
                onLanguageChange = onLanguageChange,
                widgetMyLocation = widgetMyLocation,
                widgetCompass = widgetCompass,
                widgetAltitude = widgetAltitude,
                widgetSpeed = widgetSpeed,
                widgetCorner = widgetCorner,
                onWidgetMyLocation = onWidgetMyLocation,
                onWidgetCompass = onWidgetCompass,
                onWidgetAltitude = onWidgetAltitude,
                onWidgetSpeed = onWidgetSpeed,
                onWidgetCorner = onWidgetCorner,
                onRestartTour = onRestartTour,
                onOpenSky = { openSky() },
                initialPage = ToolPage.HUB
            )
        }

        composable(
            route = Routes.TOOLS_PAGE,
            arguments = listOf(navArgument("toolPage") { type = NavType.StringType })
        ) { backStackEntry ->
            val pageName = backStackEntry.arguments?.getString("toolPage") ?: ToolPage.HUB.name
            val page = remember(pageName) {
                runCatching { ToolPage.valueOf(pageName) }.getOrDefault(ToolPage.HUB)
            }
            ToolsScreen(
                onBack = { navController.popBackStack() },
                themeMode = themeMode,
                onThemeChange = onThemeChange,
                colorPalette = colorPalette,
                onColorPaletteChange = onColorPaletteChange,
                language = language,
                onLanguageChange = onLanguageChange,
                widgetMyLocation = widgetMyLocation,
                widgetCompass = widgetCompass,
                widgetAltitude = widgetAltitude,
                widgetSpeed = widgetSpeed,
                widgetCorner = widgetCorner,
                onWidgetMyLocation = onWidgetMyLocation,
                onWidgetCompass = onWidgetCompass,
                onWidgetAltitude = onWidgetAltitude,
                onWidgetSpeed = onWidgetSpeed,
                onWidgetCorner = onWidgetCorner,
                onRestartTour = onRestartTour,
                onOpenSky = { openSky() },
                initialPage = page
            )
        }

        composable(Routes.TOOLS_OFFLINE) {
            ToolsScreen(
                onBack = { navController.popBackStack() },
                themeMode = themeMode,
                onThemeChange = onThemeChange,
                colorPalette = colorPalette,
                onColorPaletteChange = onColorPaletteChange,
                language = language,
                onLanguageChange = onLanguageChange,
                widgetMyLocation = widgetMyLocation,
                widgetCompass = widgetCompass,
                widgetAltitude = widgetAltitude,
                widgetSpeed = widgetSpeed,
                widgetCorner = widgetCorner,
                onWidgetMyLocation = onWidgetMyLocation,
                onWidgetCompass = onWidgetCompass,
                onWidgetAltitude = onWidgetAltitude,
                onWidgetSpeed = onWidgetSpeed,
                onWidgetCorner = onWidgetCorner,
                onRestartTour = onRestartTour,
                onOpenSky = { openSky() },
                initialPage = ToolPage.OFFLINE_MAPS
            )
        }
    }
    }
}

package com.peaks.tracker.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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

    fun goTools(page: ToolPage = ToolPage.HUB) {
        val dest = when (page) {
            ToolPage.OFFLINE_MAPS -> Routes.TOOLS_OFFLINE
            ToolPage.HUB -> Routes.TOOLS
            else -> Routes.tools(page)
        }
        navController.navigate(dest) {
            launchSingleTop = true
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.MAP,
        modifier = modifier.fillMaxSize()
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
                onNavigateToTracks = {
                    navController.navigate(Routes.TRACKS) {
                        launchSingleTop = true
                    }
                },
                onNavigateToCommunity = {
                    navController.navigate(Routes.COMMUNITY) {
                        launchSingleTop = true
                    }
                },
                onNavigateToTools = { page -> goTools(page) },
                onNavigateToOfflineMaps = { goTools(ToolPage.OFFLINE_MAPS) },
                onNavigateToTerrain3D = { lat, lon ->
                    navController.navigate(Routes.terrain3d(lat, lon)) {
                        launchSingleTop = true
                    }
                },
                onNavigateToSkyEvents = {
                    navController.navigate(Routes.SKY_EVENTS) {
                        launchSingleTop = true
                    }
                }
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
                onNavigateToTracks = {
                    navController.navigate(Routes.TRACKS) { launchSingleTop = true }
                },
                onNavigateToCommunity = {
                    navController.navigate(Routes.COMMUNITY) { launchSingleTop = true }
                },
                onNavigateToTools = { page -> goTools(page) },
                onNavigateToOfflineMaps = { goTools(ToolPage.OFFLINE_MAPS) }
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
                initialPage = ToolPage.OFFLINE_MAPS
            )
        }
    }
}

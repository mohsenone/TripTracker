package com.peaks.tracker.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.google.gson.Gson
import com.peaks.tracker.data.model.Peak
import com.peaks.tracker.ui.map.MapScreen
import com.peaks.tracker.ui.peaks.PeakInfoScreen
import com.peaks.tracker.ui.theme.ThemeMode
import com.peaks.tracker.ui.tools.ToolsScreen
import com.peaks.tracker.ui.tracking.TrackingListScreen

object Routes {
    const val MAP = "map"
    const val PEAK_INFO = "peak_info/{peakJson}"
    const val TRACKS = "tracks"
    const val TOOLS = "tools"

    fun peakInfo(peak: Peak): String {
        val json = Gson().toJson(peak)
        return "peak_info/${java.net.URLEncoder.encode(json, "UTF-8")}"
    }
}

@Composable
fun PeaksNavHost(
    themeMode: ThemeMode,
    onThemeChange: (ThemeMode) -> Unit,
    onCycleTheme: () -> Unit
) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = Routes.MAP
    ) {
        composable(Routes.MAP) {
            MapScreen(
                onNavigateToPeakInfo = { peak ->
                    navController.navigate(Routes.peakInfo(peak))
                },
                onNavigateToTracks = {
                    navController.navigate(Routes.TRACKS)
                },
                onNavigateToTools = {
                    navController.navigate(Routes.TOOLS)
                },
                themeMode = themeMode,
                onCycleTheme = onCycleTheme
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
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.TOOLS) {
            ToolsScreen(
                onBack = { navController.popBackStack() },
                themeMode = themeMode,
                onThemeChange = onThemeChange
            )
        }
    }
}

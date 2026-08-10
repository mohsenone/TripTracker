package com.peaks.tracker.ui.map

import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.peaks.tracker.BuildConfig
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * Real 3D terrain view (MapLibre GL): OSM raster basemap + DEM hillshade + tilted
 * camera with pitch/rotate gestures. DEM tiles come from our own server proxy
 * (peaks.doona.online/dem) because S3/MapTiler DEM hosts are unreachable from Iran.
 */
@Composable
fun Terrain3DScreen(lat: Double, lon: Double, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapLibre.getInstance(context) // mandatory before MapView ctor (throws MapLibreConfigurationException otherwise)
        MapView(context).also { it.onCreate(null) }
    }
    val mapRef = remember { arrayOfNulls<MapLibreMap>(1) }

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
                }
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
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(12.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            Icon(Icons.Filled.MyLocation, contentDescription = "My location")
        }
    }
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

/** Minimal style: OSM raster + DEM hillshade + real terrain + atmosphere sky. */
private val TERRAIN_STYLE_JSON = """
{
  "version": 8,
  "sources": {
    "osm": {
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
    {"id": "background", "type": "background", "paint": {"background-color": "#e8e0d0"}},
    {"id": "osm", "type": "raster", "source": "osm"},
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
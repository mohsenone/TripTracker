package com.peaks.tracker.ui.map

import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap

/**
 * Tiny camera handle shared between the map composable and the UI chrome of the
 * next round (view-mode buttons, "follow me", re-center). It only holds a weak
 * reference to the live [MapLibreMap] and exposes imperative helpers so callers
 * never need to touch raw MapLibre camera APIs.
 *
 * ponytail: kept deliberately tiny — one concrete class, no interface (there is
 * exactly one implementation). If we ever need a headless/preview map the
 * upgrade path is to extract a `MapCamera` interface.
 */
class MapCameraController {
    var map: MapLibreMap? = null
        internal set

    /** Re-center (north-up, flat) on the user at a comfortable zoom. */
    fun recenterOnUser(lat: Double, lon: Double, zoom: Double = 14.0) {
        val m = map ?: return
        m.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(lat, lon))
                    .zoom(zoom)
                    .tilt(0.0)
                    .bearing(0.0)
                    .build()
            )
        )
    }

    /** Smoothly fly to an arbitrary point (used by search results, peaks, etc.). */
    fun flyTo(lat: Double, lon: Double, zoom: Double = 15.0, tilt: Double = 0.0) {
        val m = map ?: return
        m.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder()
                    .target(LatLng(lat, lon))
                    .zoom(zoom)
                    .tilt(tilt)
                    .bearing(m.cameraPosition.bearing)
                    .build()
            )
        )
    }
}

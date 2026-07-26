package com.peaks.tracker.ui.map

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peaks.tracker.PeaksApplication
import com.peaks.tracker.data.location.TrackingLocationService
import com.peaks.tracker.data.model.GeoPoint2
import com.peaks.tracker.data.model.Peak
import com.peaks.tracker.data.model.SearchResult
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.model.Trail
import com.peaks.tracker.data.model.Waypoint
import com.peaks.tracker.data.util.GeoUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * High-frequency GPS / nav HUD fields.
 * Updated every location tick without forcing structural map recomposition.
 */
data class MapGpsHudState(
    val userLat: Double = 35.7219,
    val userLon: Double = 51.3347,
    val userAltitude: Double? = null,
    val userAltitudeSource: String = "—",
    val gpsHasFix: Boolean = false,
    val gpsAccuracy: Float = 0f,
    val gpsSpeedMps: Float = 0f,
    /** Device/GPS heading in degrees (0=N). Valid when [hasCompassHeading] or GPS seeded. */
    val userBearing: Float = 0f,
    /** True once compass (or GPS course seed) has produced a real heading — 0° is valid north. */
    val hasCompassHeading: Boolean = false,
    /** Active fix provider: gps / network / fused / passive / last. */
    val locationProvider: String = "none",
    /** True when using coarse or alternate (non-GNSS) positioning. */
    val locationDegraded: Boolean = false,
    val distanceToSelected: Double? = null,
    val bearingToSelected: Double? = null,
    val distanceToTarget: Double? = null,
    val bearingToTarget: Double? = null,
    val distanceToNavEnd: Double? = null,
    val bearingToNavEnd: Double? = null,
    val navProgressIndex: Int = 0
)

/**
 * Structural map state (peaks, routes, search, tracking flag, etc.).
 * GPS position fields are mirrored here at low frequency for call sites that only
 * read [uiState]; prefer [MapGpsHudState] for HUD widgets.
 */
data class MapUiState(
    val peaks: List<Peak> = emptyList(),
    val isLoadingPeaks: Boolean = false,
    val userLat: Double = 35.7219,
    val userLon: Double = 51.3347,
    val lastKnownLat: Double = 35.7219,
    val lastKnownLon: Double = 51.3347,
    val userAltitude: Double? = null,
    val userAltitudeSource: String = "—",
    val gpsHasFix: Boolean = false,
    val gpsAccuracy: Float = 0f,
    val gpsSpeedMps: Float = 0f,
    val userBearing: Float = 0f,
    val locationProvider: String = "none",
    val locationDegraded: Boolean = false,
    val selectedPeak: Peak? = null,
    val targetPeak: Peak? = null,
    val route: List<GeoPoint2> = emptyList(),
    val routeDistance: Double? = null,
    val isLoadingRoute: Boolean = false,
    val trails: List<Trail> = emptyList(),
    val isLoadingTrails: Boolean = false,
    val selectedTrail: Trail? = null,
    val driveRoute: List<GeoPoint2> = emptyList(),
    val driveDistance: Double? = null,
    val isLoadingDrive: Boolean = false,
    val isTracking: Boolean = false,
    val currentTrack: Track? = null,
    val appliedTrack: Track? = null,
    val isNavigating: Boolean = false,
    val distanceToNavEnd: Double? = null,
    val bearingToNavEnd: Double? = null,
    val navProgressIndex: Int = 0,
    val searchQuery: String = "",
    val searchResults: List<SearchResult> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String? = null,
    val minElevationFilter: Int? = null,
    val tappedPoint: GeoPoint2? = null,
    val tappedElevation: Double? = null,
    val isLoadingTappedElev: Boolean = false,
    val peaksError: String? = null,
    val distanceToSelected: Double? = null,
    val bearingToSelected: Double? = null,
    val isOnline: Boolean = true,
    val bearingToTarget: Double? = null,
    val distanceToTarget: Double? = null,
    /** Nearby community trails (with optional geometry) for map layer. */
    val communityTrails: List<com.peaks.tracker.data.model.CommunityTrail> = emptyList(),
    val showCommunityOnMap: Boolean = true,
    val isLoadingCommunity: Boolean = false,
    val selectedCommunityTrailId: String? = null,
    /** One-shot user-visible error (community nav, etc.). */
    val mapMessage: String? = null
)

class MapViewModel(application: Application) : AndroidViewModel(application) {
    private val container = PeaksApplication.from(application).container
    private val peakRepository = container.peakRepository
    private val trackRepository = container.trackRepository
    private val communityRepository = container.communityRepository
    private val locationService = container.locationService
    private val prefs = container.prefs
    private val networkMonitor = container.networkMonitor

    private val _uiState = MutableStateFlow(MapUiState(isOnline = networkMonitor.isOnline))
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private val _gpsHud = MutableStateFlow(MapGpsHudState())
    val gpsHud: StateFlow<MapGpsHudState> = _gpsHud.asStateFlow()

    private var searchJob: Job? = null
    private var routeJob: Job? = null
    private var communityJob: Job? = null
    private var elevJob: Job? = null
    private var gpsJob: Job? = null
    private var lastActiveSaveMs: Long = 0L
    private var lastUiMirrorMs: Long = 0L

    init {
        viewModelScope.launch {
            val activeTrack = trackRepository.getActiveTrack()
            if (activeTrack != null) {
                _uiState.update {
                    it.copy(isTracking = true, currentTrack = activeTrack)
                }
                // Resume FGS if a recording was mid-flight when the process died.
                TrackingLocationService.start(getApplication())
            }
        }
        _uiState.update {
            it.copy(
                searchHistory = prefs.getSearchHistory(),
                showCommunityOnMap = prefs.showCommunityOnMap
            )
        }
        startGps()
        observeNetwork()
        observeTrackingStopped()
        loadPeaksNearby()
        loadCommunityNearby()
    }

    private fun observeTrackingStopped() {
        viewModelScope.launch {
            container.trackingStopped.collect {
                // Notification "Stop" already finalized the track in DB.
                _uiState.update {
                    it.copy(
                        isTracking = false,
                        currentTrack = null,
                        targetPeak = null,
                        route = emptyList(),
                        distanceToTarget = null,
                        bearingToTarget = null
                    )
                }
            }
        }
    }

    fun clearMapMessage() {
        _uiState.update { it.copy(mapMessage = null) }
    }

    private fun observeNetwork() {
        viewModelScope.launch {
            networkMonitor.connectivityFlow().collect { online ->
                _uiState.update { it.copy(isOnline = online) }
                if (online && _uiState.value.showCommunityOnMap) {
                    loadCommunityNearby()
                }
            }
        }
    }

    fun setShowCommunityOnMap(show: Boolean) {
        prefs.showCommunityOnMap = show
        _uiState.update {
            it.copy(
                showCommunityOnMap = show,
                communityTrails = if (show) it.communityTrails else emptyList(),
                selectedCommunityTrailId = if (show) it.selectedCommunityTrailId else null
            )
        }
        if (show) loadCommunityNearby()
    }

    fun loadCommunityNearby() {
        if (!prefs.showCommunityOnMap) return
        communityJob?.cancel()
        communityJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingCommunity = true) }
            val s = _uiState.value
            val lat = if (s.gpsHasFix) s.userLat else s.lastKnownLat
            val lon = if (s.gpsHasFix) s.userLon else s.lastKnownLon
            communityRepository.listNearby(
                lat = lat,
                lon = lon,
                radiusM = 120_000.0,
                includeGeometry = true,
                limit = 30
            ).fold(
                onSuccess = { list ->
                    _uiState.update {
                        it.copy(communityTrails = list, isLoadingCommunity = false)
                    }
                },
                onFailure = {
                    _uiState.update { it.copy(isLoadingCommunity = false) }
                }
            )
        }
    }

    fun selectCommunityTrail(id: String?) {
        _uiState.update { it.copy(selectedCommunityTrailId = id) }
    }

    /**
     * Download community trail GPX, save locally, and start navigation on map.
     */
    fun navigateCommunityTrail(trailId: String) {
        viewModelScope.launch {
            communityRepository.downloadGpx(trailId).fold(
                onSuccess = { gpx ->
                    val track = com.peaks.tracker.data.util.GpxExporter.fromGpx(gpx)
                    if (track == null || track.waypoints.size < 2) {
                        _uiState.update {
                            it.copy(mapMessage = "Could not open trail (invalid GPX)")
                        }
                        return@fold
                    }
                    val title = _uiState.value.communityTrails.find { it.id == trailId }?.title
                    val named = if (!title.isNullOrBlank()) track.copy(name = title) else track
                    viewModelScope.launch {
                        trackRepository.saveTrack(named)
                    }
                    applySavedTrack(named)
                    _uiState.update { it.copy(selectedCommunityTrailId = null) }
                },
                onFailure = { e ->
                    _uiState.update {
                        it.copy(mapMessage = e.message ?: "Failed to download trail")
                    }
                }
            )
        }
    }

    fun startGps() {
        if (gpsJob?.isActive == true) return
        gpsJob = viewModelScope.launch {
            // Shared LocationService retries after permission grant; 1s multi-provider stream.
            locationService.getLocationUpdates(1000)
                .collect { status ->
                    val prevUi = _uiState.value
                    val prevHud = _gpsHud.value
                    val justGotFix = status.hasFix && !prevHud.gpsHasFix
                    // Use provider altitude whenever present — including 0 / below MSL (Caspian, etc.).
                    val resolvedAlt = if (status.hasFix && status.hasAltitude) {
                        status.altitude
                    } else {
                        prevHud.userAltitude
                    }
                    // Label altitude by active provider (gps / fused / network / …), not always "gps".
                    val resolvedSource = when {
                        status.hasFix && status.hasAltitude -> status.provider
                        else -> prevHud.userAltitudeSource
                    }
                    val locProvider = if (status.hasFix) status.provider else prevHud.locationProvider
                    val locDegraded = if (status.hasFix) status.isDegraded else true

                    // Compass owns facing direction. Seed from GPS course only once,
                    // and never treat 0° (north) as "unset".
                    val (bearing, hasHeading) = when {
                        prevHud.hasCompassHeading ->
                            prevHud.userBearing to true
                        status.hasFix && status.bearing != 0f ->
                            status.bearing to true
                        else ->
                            prevHud.userBearing to prevHud.hasCompassHeading
                    }

                    val selected = prevUi.selectedPeak
                    val dist = selected?.let {
                        GeoUtils.haversineMeters(status.lat, status.lon, it.lat, it.lon)
                    }
                    val bearingSel = selected?.let {
                        GeoUtils.bearingDegrees(status.lat, status.lon, it.lat, it.lon)
                    }
                    val target = prevUi.targetPeak
                    val distTarget = target?.let {
                        GeoUtils.haversineMeters(status.lat, status.lon, it.lat, it.lon)
                    }
                    val bearingTarget = target?.let {
                        GeoUtils.bearingDegrees(status.lat, status.lon, it.lat, it.lon)
                    }

                    val navMetrics = if (prevUi.isNavigating && prevUi.appliedTrack != null) {
                        computeNavMetrics(status.lat, status.lon, prevUi.appliedTrack)
                    } else {
                        null
                    }

                    // High-frequency path: HUD only (avoids recomposing the whole map tree).
                    _gpsHud.value = MapGpsHudState(
                        userLat = status.lat,
                        userLon = status.lon,
                        userAltitude = resolvedAlt,
                        userAltitudeSource = resolvedSource,
                        gpsHasFix = status.hasFix,
                        gpsAccuracy = status.accuracy,
                        gpsSpeedMps = status.speedMps,
                        userBearing = bearing,
                        hasCompassHeading = hasHeading,
                        locationProvider = locProvider,
                        locationDegraded = locDegraded,
                        distanceToSelected = dist,
                        bearingToSelected = bearingSel,
                        distanceToTarget = distTarget,
                        bearingToTarget = bearingTarget,
                        distanceToNavEnd = navMetrics?.remainingM ?: prevHud.distanceToNavEnd,
                        bearingToNavEnd = navMetrics?.bearingToEnd ?: prevHud.bearingToNavEnd,
                        navProgressIndex = navMetrics?.nearestIndex ?: prevHud.navProgressIndex
                    )

                    // Low-frequency mirror into structural state (first fix / every 5s).
                    val now = System.currentTimeMillis()
                    if (justGotFix || now - lastUiMirrorMs > 5_000L) {
                        lastUiMirrorMs = now
                        _uiState.update {
                            it.copy(
                                userLat = status.lat,
                                userLon = status.lon,
                                lastKnownLat = status.lat,
                                lastKnownLon = status.lon,
                                userAltitude = resolvedAlt,
                                userAltitudeSource = resolvedSource,
                                gpsHasFix = status.hasFix,
                                gpsAccuracy = status.accuracy,
                                gpsSpeedMps = status.speedMps,
                                userBearing = bearing,
                                locationProvider = locProvider,
                                locationDegraded = locDegraded,
                                distanceToSelected = dist,
                                bearingToSelected = bearingSel,
                                distanceToTarget = distTarget,
                                bearingToTarget = bearingTarget,
                                distanceToNavEnd = navMetrics?.remainingM ?: it.distanceToNavEnd,
                                bearingToNavEnd = navMetrics?.bearingToEnd ?: it.bearingToNavEnd,
                                navProgressIndex = navMetrics?.nearestIndex ?: it.navProgressIndex
                            )
                        }
                    }

                    // DEM fallback when GNSS altitude missing or coarse network-only fix.
                    val needsElevApi = status.hasFix && (
                        !status.hasAltitude ||
                            (status.isDegraded && prevHud.userAltitudeSource != "api")
                        ) && (prevHud.userAltitude == null || justGotFix)
                    if (needsElevApi && prevHud.userAltitudeSource != "api") {
                        fetchElevationForUser(status.lat, status.lon)
                    }

                    if (justGotFix) {
                        // First real fix: reload nearby data around actual position.
                        loadPeaksNearby()
                        if (prefs.showCommunityOnMap) loadCommunityNearby()
                        prevUi.targetPeak?.let { loadRouteToPeak(it) }
                    }

                    if (prevUi.isTracking && status.hasFix) {
                        addWaypointFromGps(
                            status.lat,
                            status.lon,
                            resolvedAlt ?: 0.0
                        )
                    }
                }
        }
    }

    /** Call after runtime location permission is granted so providers (re)start promptly. */
    fun onLocationPermissionGranted() {
        startGps()
    }

    private data class NavMetrics(
        val remainingM: Double,
        val bearingToEnd: Double,
        val nearestIndex: Int
    )

    private fun computeNavMetrics(lat: Double, lon: Double, track: Track): NavMetrics {
        val wps = track.waypoints
        if (wps.isEmpty()) {
            return NavMetrics(0.0, 0.0, 0)
        }
        var nearest = 0
        var nearestD = Double.MAX_VALUE
        for (i in wps.indices) {
            val d = GeoUtils.haversineMeters(lat, lon, wps[i].lat, wps[i].lon)
            if (d < nearestD) {
                nearestD = d
                nearest = i
            }
        }
        // Remaining distance along polyline from nearest point to end
        var remaining = 0.0
        if (nearest < wps.lastIndex) {
            remaining += GeoUtils.haversineMeters(
                lat, lon, wps[nearest].lat, wps[nearest].lon
            )
            for (i in (nearest + 1) until wps.size) {
                remaining += GeoUtils.haversineMeters(
                    wps[i - 1].lat, wps[i - 1].lon,
                    wps[i].lat, wps[i].lon
                )
            }
        } else {
            remaining = GeoUtils.haversineMeters(
                lat, lon, wps.last().lat, wps.last().lon
            )
        }
        val end = wps.last()
        val bearingEnd = GeoUtils.bearingDegrees(lat, lon, end.lat, end.lon)
        return NavMetrics(remaining, bearingEnd, nearest)
    }

    /** Apply a saved track on the map and enter live third-person navigation. */
    fun applySavedTrack(track: Track) {
        if (track.waypoints.size < 2) return
        val g = _gpsHud.value
        val metrics = computeNavMetrics(g.userLat, g.userLon, track)
        _uiState.update {
            it.copy(
                appliedTrack = track,
                isNavigating = true,
                selectedPeak = null,
                selectedTrail = null,
                distanceToNavEnd = metrics.remainingM,
                bearingToNavEnd = metrics.bearingToEnd,
                navProgressIndex = metrics.nearestIndex
            )
        }
        _gpsHud.update {
            it.copy(
                distanceToNavEnd = metrics.remainingM,
                bearingToNavEnd = metrics.bearingToEnd,
                navProgressIndex = metrics.nearestIndex
            )
        }
    }

    fun applySavedTrackById(trackId: String) {
        viewModelScope.launch {
            val track = trackRepository.getAllTracks().firstOrNull { it.id == trackId } ?: return@launch
            applySavedTrack(track)
        }
    }

    fun stopNavigation() {
        _uiState.update {
            it.copy(
                appliedTrack = null,
                isNavigating = false,
                distanceToNavEnd = null,
                bearingToNavEnd = null,
                navProgressIndex = 0
            )
        }
        _gpsHud.update {
            it.copy(distanceToNavEnd = null, bearingToNavEnd = null, navProgressIndex = 0)
        }
    }

    /**
     * Update heading from the device compass (sensor rate).
     * Used for the my-location marker direction and heading-up map orientation.
     * 0° (north) is a valid heading — tracked via [MapGpsHudState.hasCompassHeading].
     */
    fun updateCompassBearing(azimuth: Float) {
        val normalized = ((azimuth % 360f) + 360f) % 360f
        _gpsHud.update {
            it.copy(userBearing = normalized, hasCompassHeading = true)
        }
    }

    private fun fetchElevationForUser(lat: Double, lon: Double) {
        // Single in-flight DEM fetch — avoid launching one coroutine per GPS tick.
        if (elevJob?.isActive == true) return
        elevJob = viewModelScope.launch {
            val elev = peakRepository.getElevation(lat, lon)
            val source = if (elev != null) "api" else "—"
            _gpsHud.update {
                it.copy(userAltitude = elev ?: it.userAltitude, userAltitudeSource = source)
            }
            _uiState.update {
                it.copy(userAltitude = elev ?: it.userAltitude, userAltitudeSource = source)
            }
        }
    }

    fun loadPeaksNearby() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPeaks = true, peaksError = null) }
            if (!networkMonitor.isOnline) {
                _uiState.update {
                    it.copy(
                        isLoadingPeaks = false,
                        peaksError = "No nearby peaks found"
                    )
                }
                return@launch
            }
            val peaks = peakRepository.getPeaksNearby(state.userLat, state.userLon)
            _uiState.update {
                it.copy(
                    peaks = peaks,
                    isLoadingPeaks = false,
                    peaksError = if (peaks.isEmpty()) "No nearby peaks found" else null
                )
            }
            enrichPeakElevations(peaks)
        }
        // Refresh community layer with the same “nearby” intent
        loadCommunityNearby()
    }

    private fun enrichPeakElevations(peaks: List<Peak>) {
        val missing = peaks.filter { it.elevation == null }
        if (missing.isEmpty()) return
        viewModelScope.launch {
            val points = missing.map { it.lat to it.lon }
            val elevs = peakRepository.getElevations(points)
            val elevMap = missing.mapIndexed { idx, p -> p.id to elevs.getOrNull(idx) }.toMap()
            _uiState.update { state ->
                state.copy(
                    peaks = state.peaks.map { p ->
                        elevMap[p.id]?.let { e -> p.copy(elevation = e) } ?: p
                    }
                )
            }
        }
    }

    fun selectPeak(peak: Peak) {
        val s = _uiState.value
        val dist = GeoUtils.haversineMeters(s.userLat, s.userLon, peak.lat, peak.lon)
        val bearing = GeoUtils.bearingDegrees(s.userLat, s.userLon, peak.lat, peak.lon)
        _uiState.update {
            it.copy(
                selectedPeak = peak,
                trails = emptyList(),
                selectedTrail = null,
                driveRoute = emptyList(),
                driveDistance = null,
                distanceToSelected = dist,
                bearingToSelected = bearing
            )
        }
        loadTrails(peak)
        loadRouteToPeak(peak)
        if (peak.elevation == null) {
            viewModelScope.launch {
                val elev = peakRepository.getElevation(peak.lat, peak.lon)
                _uiState.update { cur ->
                    cur.copy(
                        selectedPeak = cur.selectedPeak?.copy(elevation = elev),
                        peaks = cur.peaks.map { if (it.id == peak.id) it.copy(elevation = elev) else it }
                    )
                }
            }
        }
    }

    fun clearSelection() {
        _uiState.update {
            it.copy(
                selectedPeak = null,
                distanceToSelected = null,
                bearingToSelected = null
            )
        }
    }

    fun setTargetPeak(peak: Peak) {
        val s = _uiState.value
        val dist = GeoUtils.haversineMeters(s.userLat, s.userLon, peak.lat, peak.lon)
        val bearing = GeoUtils.bearingDegrees(s.userLat, s.userLon, peak.lat, peak.lon)
        _uiState.update {
            it.copy(
                targetPeak = peak,
                distanceToTarget = dist,
                bearingToTarget = bearing
            )
        }
        loadRouteToPeak(peak)
    }

    /**
     * Enter live navigation toward a peak: fetch walking route (or straight-line fallback),
     * store it as [MapUiState.appliedTrack], and show the purple path on the map.
     */
    fun startLiveNavToPeak(peak: Peak) {
        val s = _uiState.value
        val startLat = if (s.gpsHasFix) s.userLat else s.lastKnownLat
        val startLon = if (s.gpsHasFix) s.userLon else s.lastKnownLon
        val dist = GeoUtils.haversineMeters(startLat, startLon, peak.lat, peak.lon)
        val bearing = GeoUtils.bearingDegrees(startLat, startLon, peak.lat, peak.lon)
        _uiState.update {
            it.copy(
                targetPeak = peak,
                selectedPeak = null,
                selectedTrail = null,
                distanceToTarget = dist,
                bearingToTarget = bearing,
                isLoadingRoute = true
            )
        }
        viewModelScope.launch {
            val routePts = if (startLat != 0.0 || startLon != 0.0) {
                peakRepository.getWalkingRouteWithOfflineCache(
                    startLat, startLon, peak.lat, peak.lon
                )
            } else null

            val waypoints = if (routePts != null && routePts.size >= 2) {
                routePts.map {
                    com.peaks.tracker.data.model.Waypoint(
                        lat = it.lat,
                        lon = it.lon
                    )
                }
            } else {
                // Straight-line fallback so path is always visible in live nav
                listOf(
                    com.peaks.tracker.data.model.Waypoint(lat = startLat, lon = startLon),
                    com.peaks.tracker.data.model.Waypoint(
                        lat = peak.lat,
                        lon = peak.lon,
                        elevation = peak.elevation ?: 0.0
                    )
                )
            }
            val track = Track(
                name = peak.name ?: "Destination",
                peakName = peak.name,
                waypoints = waypoints
            )
            val metrics = computeNavMetrics(s.userLat, s.userLon, track)
            _uiState.update {
                it.copy(
                    targetPeak = peak,
                    route = routePts ?: emptyList(),
                    routeDistance = routePts?.let { pts -> computeRouteDistance(pts) } ?: dist,
                    appliedTrack = track,
                    isNavigating = true,
                    isLoadingRoute = false,
                    distanceToNavEnd = metrics.remainingM,
                    bearingToNavEnd = metrics.bearingToEnd,
                    navProgressIndex = metrics.nearestIndex
                )
            }
            routePts?.let {
                peakRepository.saveRouteForOffline(
                    "foot", startLat, startLon, peak.lat, peak.lon, it
                )
            }
        }
    }

    fun clearTarget() {
        _uiState.update {
            it.copy(
                targetPeak = null,
                route = emptyList(),
                routeDistance = null,
                distanceToTarget = null,
                bearingToTarget = null
            )
        }
    }

    fun loadRouteToPeak(peak: Peak) {
        val s = _uiState.value
        val g = _gpsHud.value
        // Always use current GPS location if available, fallback to last known
        val startLat = if (g.gpsHasFix) g.userLat else s.lastKnownLat
        val startLon = if (g.gpsHasFix) g.userLon else s.lastKnownLon
        if (startLat == 0.0 && startLon == 0.0) return
        routeJob?.cancel()
        val peakId = peak.id
        routeJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRoute = true) }
            // Use offline-capable route fetching
            val route = peakRepository.getWalkingRouteWithOfflineCache(startLat, startLon, peak.lat, peak.lon)
            // Ignore stale results if the user selected another peak meanwhile
            val stillCurrent = _uiState.value.targetPeak?.id == peakId ||
                _uiState.value.selectedPeak?.id == peakId
            if (!stillCurrent) {
                _uiState.update { it.copy(isLoadingRoute = false) }
                return@launch
            }
            _uiState.update {
                it.copy(
                    route = route ?: emptyList(),
                    routeDistance = route?.let { pts -> computeRouteDistance(pts) },
                    isLoadingRoute = false
                )
            }
            // Save for offline use
            route?.let { peakRepository.saveRouteForOffline("foot", startLat, startLon, peak.lat, peak.lon, it) }
        }
    }

    fun loadTrails(peak: Peak) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingTrails = true) }
            val trails = peakRepository.getTrails(peak.lat, peak.lon, 6000.0)
            _uiState.update { it.copy(trails = trails, isLoadingTrails = false) }
        }
    }

    fun selectTrail(trail: Trail) {
        val s = _uiState.value
        val peak = s.selectedPeak ?: s.targetPeak ?: return
        // Always use GPS location if available
        val startLat = if (s.gpsHasFix) s.userLat else s.lastKnownLat
        val startLon = if (s.gpsHasFix) s.userLon else s.lastKnownLon
        val trailStart = trail.points.firstOrNull() ?: return
        // Enter live nav when a trail path is chosen on the map
        val pseudoTrack = Track(
            name = trail.name ?: "Trail",
            peakName = peak.name,
            waypoints = trail.points.map { Waypoint(lat = it.lat, lon = it.lon) }
        )
        val metrics = computeNavMetrics(s.userLat, s.userLon, pseudoTrack)
        _uiState.update {
            it.copy(
                selectedTrail = trail,
                targetPeak = peak,
                appliedTrack = pseudoTrack,
                isNavigating = true,
                distanceToNavEnd = metrics.remainingM,
                bearingToNavEnd = metrics.bearingToEnd,
                navProgressIndex = metrics.nearestIndex
            )
        }
        if (startLat != 0.0 || startLon != 0.0) {
            viewModelScope.launch {
                _uiState.update { it.copy(isLoadingDrive = true) }
                val drive = peakRepository.getDrivingRouteWithOfflineCache(
                    startLat, startLon, trailStart.lat, trailStart.lon
                )
                _uiState.update {
                    it.copy(
                        driveRoute = drive ?: emptyList(),
                        driveDistance = drive?.let { pts -> computeRouteDistance(pts) },
                        isLoadingDrive = false
                    )
                }
            }
        }
    }

    private fun computeRouteDistance(points: List<GeoPoint2>): Double {
        var total = 0.0
        for (i in 1 until points.size) {
            total += GeoUtils.haversineMeters(
                points[i - 1].lat, points[i - 1].lon,
                points[i].lat, points[i].lon
            )
        }
        return total
    }

    /**
     * Live search with debounce (350 ms). Updates results as the user types.
     */
    fun setSearchQuery(q: String) {
        _uiState.update { it.copy(searchQuery = q, searchError = null) }
        searchJob?.cancel()
        val trimmed = q.trim()
        if (trimmed.length < 2) {
            _uiState.update {
                it.copy(searchResults = emptyList(), isSearching = false)
            }
            return
        }
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true) }
            delay(350)
            val state = _uiState.value
            val results = peakRepository.liveSearch(trimmed, state.userLat, state.userLon)
            val filtered = applyElevationFilter(results, state.minElevationFilter)
            val err = when {
                filtered.isNotEmpty() -> null
                !networkMonitor.isOnline ->
                    getApplication<Application>().getString(com.peaks.tracker.R.string.t_32eae61947b9)
                else ->
                    getApplication<Application>().getString(com.peaks.tracker.R.string.search_no_results)
            }
            _uiState.update {
                it.copy(
                    searchResults = filtered,
                    isSearching = false,
                    searchError = err
                )
            }
        }
    }

    private fun applyElevationFilter(
        results: List<SearchResult>,
        min: Int?
    ): List<SearchResult> {
        if (min == null) return results
        return results.filter { (it.peak.elevation ?: 0.0) >= min }
    }

    fun setMinElevationFilter(meters: Int?) {
        _uiState.update { it.copy(minElevationFilter = meters) }
        val q = _uiState.value.searchQuery
        if (q.trim().length >= 2) {
            // Re-run search so unfiltered remote results are available when clearing filter
            setSearchQuery(q)
        }
    }

    fun commitSearchToHistory() {
        val q = _uiState.value.searchQuery.trim()
        if (q.isNotBlank()) {
            prefs.addSearchHistory(q)
            _uiState.update { it.copy(searchHistory = prefs.getSearchHistory()) }
        }
    }

    fun applyHistoryQuery(q: String) {
        setSearchQuery(q)
    }

    fun clearSearchHistory() {
        prefs.clearSearchHistory()
        _uiState.update { it.copy(searchHistory = emptyList()) }
    }

    fun searchPeaks() {
        searchJob?.cancel()
        val state = _uiState.value
        val q = state.searchQuery.trim()
        if (q.isBlank()) return
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, searchError = null) }
            val results = peakRepository.liveSearch(q, state.userLat, state.userLon)
            val filtered = applyElevationFilter(results, state.minElevationFilter)
            prefs.addSearchHistory(q)
            val err = when {
                filtered.isNotEmpty() -> null
                !networkMonitor.isOnline ->
                    getApplication<Application>().getString(com.peaks.tracker.R.string.t_32eae61947b9)
                else ->
                    getApplication<Application>().getString(com.peaks.tracker.R.string.search_no_results)
            }
            _uiState.update {
                it.copy(
                    searchResults = filtered,
                    isSearching = false,
                    searchHistory = prefs.getSearchHistory(),
                    searchError = err
                )
            }
        }
    }

    fun onMapTap(lat: Double, lon: Double) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    tappedPoint = GeoPoint2(lat, lon),
                    isLoadingTappedElev = true,
                    tappedElevation = null
                )
            }
            val elev = peakRepository.getElevation(lat, lon)
            _uiState.update {
                it.copy(tappedElevation = elev, isLoadingTappedElev = false)
            }
        }
    }

    fun clearTappedPoint() {
        _uiState.update { it.copy(tappedPoint = null, tappedElevation = null) }
    }

    fun startTracking(peakName: String? = null) {
        val s = _uiState.value
        val g = _gpsHud.value
        val defaultName = "Track ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}"
        var track = Track(
            name = peakName?.takeIf { it.isNotBlank() } ?: defaultName,
            peakName = peakName
        )
        if (g.gpsHasFix) {
            track = track.withWaypoint(
                Waypoint(
                    lat = g.userLat,
                    lon = g.userLon,
                    elevation = g.userAltitude ?: 0.0,
                    source = g.userAltitudeSource
                )
            )
        }
        _uiState.update {
            it.copy(
                isTracking = true,
                currentTrack = track,
                targetPeak = peakName?.let { name ->
                    s.peaks.firstOrNull { p -> p.name == name }
                } ?: s.targetPeak
            )
        }
        viewModelScope.launch {
            trackRepository.saveActiveTrack(track)
        }
        TrackingLocationService.start(getApplication())
    }

    private fun addWaypointFromGps(lat: Double, lon: Double, altitude: Double) {
        val track = _uiState.value.currentTrack ?: return
        val last = track.waypoints.lastOrNull()
        if (last != null) {
            val d = GeoUtils.haversineMeters(lat, lon, last.lat, last.lon)
            if (d < 5.0) return
        }
        val updated = track.withWaypoint(
            Waypoint(
                lat = lat,
                lon = lon,
                elevation = altitude,
                source = _uiState.value.userAltitudeSource
            )
        )
        _uiState.update { it.copy(currentTrack = updated) }
        val now = System.currentTimeMillis()
        if (now - lastActiveSaveMs > 5000) {
            lastActiveSaveMs = now
            viewModelScope.launch {
                trackRepository.saveActiveTrack(updated)
            }
        }
    }

    fun stopTracking() {
        val track = _uiState.value.currentTrack ?: return
        val fallbackName =
            "Track ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(track.startTime))}"
        val completed = track.copy(
            endTime = System.currentTimeMillis(),
            name = track.peakName?.takeIf { it.isNotBlank() }
                ?: track.name.takeIf { it.isNotBlank() }
                ?: fallbackName
        )
        viewModelScope.launch {
            trackRepository.saveTrack(completed)
        }
        _uiState.update {
            it.copy(
                isTracking = false,
                currentTrack = null,
                targetPeak = null,
                route = emptyList(),
                distanceToTarget = null,
                bearingToTarget = null
            )
        }
        viewModelScope.launch {
            trackRepository.saveActiveTrack(null)
        }
        TrackingLocationService.stop(getApplication())
    }

    override fun onCleared() {
        super.onCleared()
        searchJob?.cancel()
        routeJob?.cancel()
        communityJob?.cancel()
        elevJob?.cancel()
        gpsJob?.cancel()
        val track = _uiState.value.currentTrack
        if (track != null) {
            viewModelScope.launch {
                trackRepository.saveActiveTrack(track)
            }
            // Keep FGS running if recording continues after ViewModel clear (config change).
        }
    }
}

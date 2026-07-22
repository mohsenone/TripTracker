package com.peaks.tracker.ui.map

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peaks.tracker.PeaksApplication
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
    // Advanced live search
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
    // Distance estimator from map
    val distanceToSelected: Double? = null,
    val bearingToSelected: Double? = null,
    // Connectivity + bearing navigator
    val isOnline: Boolean = true,
    val bearingToTarget: Double? = null,
    val distanceToTarget: Double? = null
)

class MapViewModel(application: Application) : AndroidViewModel(application) {
    private val container = PeaksApplication.from(application).container
    private val peakRepository = container.peakRepository
    private val trackRepository = container.trackRepository
    private val locationService = container.locationService
    private val prefs = container.prefs
    private val networkMonitor = container.networkMonitor

    private val _uiState = MutableStateFlow(MapUiState(isOnline = networkMonitor.isOnline))
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var lastActiveSaveMs: Long = 0L
    private var gpsStarted = false

    init {
        val activeTrack = trackRepository.getActiveTrack()
        if (activeTrack != null) {
            _uiState.update {
                it.copy(isTracking = true, currentTrack = activeTrack)
            }
        }
        _uiState.update { it.copy(searchHistory = prefs.getSearchHistory()) }
        startGps()
        observeNetwork()
        loadPeaksNearby()
    }

    private fun observeNetwork() {
        viewModelScope.launch {
            networkMonitor.connectivityFlow().collect { online ->
                _uiState.update { it.copy(isOnline = online) }
            }
        }
    }

    fun startGps() {
        if (gpsStarted) return
        gpsStarted = true
        viewModelScope.launch {
            locationService.getLocationUpdates(3000)
                .collect { status ->
                    val prev = _uiState.value
                    val justGotFix = status.hasFix && !prev.gpsHasFix
                    val resolvedAlt = if (status.hasFix && status.altitude > 0) {
                        status.altitude
                    } else {
                        prev.userAltitude
                    }
                    val resolvedSource =
                        if (status.hasFix && status.altitude > 0) "gps" else prev.userAltitudeSource

                    val selected = prev.selectedPeak
                    val dist = selected?.let {
                        GeoUtils.haversineMeters(status.lat, status.lon, it.lat, it.lon)
                    }
                    val bearing = selected?.let {
                        GeoUtils.bearingDegrees(status.lat, status.lon, it.lat, it.lon)
                    }
                    val target = prev.targetPeak
                    val distTarget = target?.let {
                        GeoUtils.haversineMeters(status.lat, status.lon, it.lat, it.lon)
                    }
                    val bearingTarget = target?.let {
                        GeoUtils.bearingDegrees(status.lat, status.lon, it.lat, it.lon)
                    }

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
                            distanceToSelected = dist,
                            bearingToSelected = bearing,
                            distanceToTarget = distTarget,
                            bearingToTarget = bearingTarget
                        )
                    }

                    if (status.hasFix && status.altitude <= 0 && prev.userAltitude == null) {
                        fetchElevationForUser(status.lat, status.lon)
                    }

                    val targetAfterFix = prev.targetPeak
                    if (justGotFix && targetAfterFix != null) {
                        loadRouteToPeak(targetAfterFix)
                    }

                    if (_uiState.value.isTracking && status.hasFix) {
                        addWaypointFromGps(
                            status.lat,
                            status.lon,
                            _uiState.value.userAltitude ?: 0.0
                        )
                    }
                }
        }
    }

    private fun fetchElevationForUser(lat: Double, lon: Double) {
        viewModelScope.launch {
            val elev = peakRepository.getElevation(lat, lon)
            _uiState.update {
                it.copy(
                    userAltitude = elev,
                    userAltitudeSource = if (elev != null) "api" else "—"
                )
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
                        peaksError = "آفلاین — قله‌های قبلی روی نقشه باقی می‌مانند"
                    )
                }
                return@launch
            }
            val peaks = peakRepository.getPeaksNearby(state.userLat, state.userLon)
            _uiState.update {
                it.copy(
                    peaks = peaks,
                    isLoadingPeaks = false,
                    peaksError = if (peaks.isEmpty()) "هیچ قله‌ای نزدیک یافت نشد" else null
                )
            }
            enrichPeakElevations(peaks)
        }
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
        // Always use current GPS location if available, fallback to last known
        val startLat = if (s.gpsHasFix) s.userLat else s.lastKnownLat
        val startLon = if (s.gpsHasFix) s.userLon else s.lastKnownLon
        if (startLat == 0.0 && startLon == 0.0) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingRoute = true) }
            // Use offline-capable route fetching
            val route = peakRepository.getWalkingRouteWithOfflineCache(startLat, startLon, peak.lat, peak.lon)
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
        _uiState.update {
            it.copy(selectedTrail = trail, targetPeak = peak)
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
            _uiState.update {
                it.copy(
                    searchResults = filtered,
                    isSearching = false,
                    searchError = if (filtered.isEmpty()) "نتیجه‌ای یافت نشد" else null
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
            _uiState.update {
                it.copy(
                    searchResults = filtered,
                    isSearching = false,
                    searchHistory = prefs.getSearchHistory(),
                    searchError = if (filtered.isEmpty()) "نتیجه‌ای یافت نشد" else null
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
        var track = Track(
            name = if (peakName != null) "مسیر تا $peakName" else "مسیر آزاد",
            peakName = peakName
        )
        if (s.gpsHasFix) {
            track = track.withWaypoint(
                Waypoint(
                    lat = s.userLat,
                    lon = s.userLon,
                    elevation = s.userAltitude ?: 0.0,
                    source = s.userAltitudeSource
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
        trackRepository.saveActiveTrack(track)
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
            trackRepository.saveActiveTrack(updated)
        }
    }

    fun stopTracking() {
        val track = _uiState.value.currentTrack ?: return
        val completed = track.copy(
            endTime = System.currentTimeMillis(),
            name = track.peakName?.let { "مسیر تا $it" }
                ?: "مسیر ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                    .format(Date(track.startTime))}"
        )
        trackRepository.saveTrack(completed)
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
        trackRepository.saveActiveTrack(null)
    }

    override fun onCleared() {
        super.onCleared()
        searchJob?.cancel()
        val track = _uiState.value.currentTrack
        if (track != null) {
            trackRepository.saveActiveTrack(track)
        }
    }
}

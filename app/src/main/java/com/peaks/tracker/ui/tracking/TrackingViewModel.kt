package com.peaks.tracker.ui.tracking

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peaks.tracker.PeaksApplication
import com.peaks.tracker.data.media.TrackMediaStore
import com.peaks.tracker.data.media.TrackRecapVideoRenderer
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.util.GpxExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

data class TrackingListState(
    val tracks: List<Track> = emptyList(),
    val isLoading: Boolean = true,
    /** Track id currently building a recap clip (for progress UI). */
    val buildingRecap: String? = null
)

class TrackingViewModel(application: Application) : AndroidViewModel(application) {
    private val trackRepository = PeaksApplication.from(application).container.trackRepository
    private val _state = MutableStateFlow(TrackingListState())
    val state: StateFlow<TrackingListState> = _state.asStateFlow()

    init {
        loadTracks()
    }

    fun loadTracks() {
        viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true)
            val tracks = trackRepository.getAllTracks()
            _state.value = TrackingListState(
                tracks = tracks.sortedByDescending { it.startTime },
                isLoading = false
            )
        }
    }

    fun deleteTrack(trackId: String) {
        viewModelScope.launch {
            trackRepository.deleteTrack(trackId)
            loadTracks()
        }
    }

    fun buildGpxShareIntent(track: Track): Intent? {
        return try {
            val ctx = getApplication<Application>()
            val dir = File(ctx.cacheDir, "gpx").also { it.mkdirs() }
            val file = File(dir, GpxExporter.fileName(track))
            file.writeText(GpxExporter.toGpx(track), Charsets.UTF_8)
            val uri: Uri = FileProvider.getUriForFile(
                ctx,
                "${ctx.packageName}.fileprovider",
                file
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "application/gpx+xml"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, track.name)
                putExtra(Intent.EXTRA_TEXT, "GPX track from PeaksTracker: ${track.name}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (_: Exception) {
            // Fallback: share as plain text GPX
            Intent(Intent.ACTION_SEND).apply {
                type = "text/xml"
                putExtra(Intent.EXTRA_TEXT, GpxExporter.toGpx(track))
                putExtra(Intent.EXTRA_SUBJECT, track.name)
            }
        }
    }

    /** @return true if import succeeded and track was saved */
    fun importTrackFromGpx(gpxContent: String): Boolean {
        val track = GpxExporter.fromGpx(gpxContent) ?: return false
        viewModelScope.launch {
            trackRepository.saveTrack(track)
            loadTracks()
        }
        return true
    }

    /**
     * Build the "recap" MP4 clip for [track] (native encoder) then produce a shareable
     * FileProvider Uri. onResult(null) means it failed.
     */
    fun buildTrackRecap(track: Track, onResult: (Uri?) -> Unit) {
        if (_state.value.buildingRecap != null) return
        _state.value = _state.value.copy(buildingRecap = track.id)
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val output = TrackMediaStore.createRecapFile(ctx, track.id)
            val ok = try {
                TrackRecapVideoRenderer.render(ctx, track, output)
            } catch (_: Exception) {
                false
            }
            onResult(if (ok && output.exists()) {
                try {
                    FileProvider.getUriForFile(
                        ctx,
                        "${ctx.packageName}.fileprovider",
                        output
                    )
                } catch (_: Exception) { null }
            } else null)
            _state.value = _state.value.copy(buildingRecap = null)
        }
    }
}
package com.peaks.tracker.ui.tracking

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peaks.tracker.data.model.Track
import com.peaks.tracker.data.util.GpxExporter
import java.io.InputStream
import java.nio.charset.Charsets
import java.text.SimpleDateFormat
import java.util.*
import kotlin.text.Charsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackingListScreen(
    onBack: () -> Unit,
    viewModel: TrackingViewModel = viewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Launcher for picking a GPX file
    val pickGpxLauncher: ActivityResultLauncher<String> = remember {
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            uri?.let {
                val input: InputStream? = try {
                    contentResolver.openInputStream(it)
                } catch (e: Exception) {
                    null
                }
                input?.use { stream ->
                    val bytes = stream.readBytes()
                    val gpxString = String(bytes, Charsets.UTF_8)
                    viewModel.importTrackFromGpx(gpxString)
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("مسیرهای ذخیره شده") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت")
                    }
                },
                actions = {
                    IconButton(onClick = { pickGpxLauncher.launch("application/gpx+xml") }) {
                        Icon(Icons.Filled.FolderOpen, "وارد کردن GPX")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { padding ->
        if (state.isLoading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (state.tracks.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.Timeline,
                        null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "هیچ مسیری ذخیره نشده",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "برای شروع ترکینگ، روی دکمه ضبط در نقشه بزنید",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.tracks, key = { it.id }) { track ->
                    TrackCard(
                        track = track,
                        onDelete = { viewModel.deleteTrack(track.id) },
                        onExportGpx = {
                            viewModel.buildGpxShareIntent(track)?.let { intent ->
                                context.startActivity(
                                    Intent.createChooser(intent, "خروجی GPX")
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackCard(
    track: Track,
    onDelete: () -> Unit,
    onExportGpx: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = track.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onExportGpx) {
                    Icon(Icons.Filled.Share, "خروجی GPX", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        "حذف",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                StatItem(label = "تاریخ", value = dateFormat.format(Date(track.startTime)))
            }

            Spacer(Modifier.height(4.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                StatItem(label = "مسافت", value = GeoUtils.formatDistance(track.distance))
                Spacer(Modifier.width(16.dp))
                StatItem(label = "ارتفاع شروع", value = "${track.startElevation.toInt()}م")
                Spacer(Modifier.width(16.dp))
                StatItem(label = "ارتفاع پایان", value = "${track.currentElevation.toInt()}م")
            }

            Spacer(Modifier.height(4.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                StatItem(label = "نقاط", value = "${track.waypoints.size}")
                Spacer(Modifier.width(16.dp))
                val minutes = (track.duration / 1000 / 60).toInt()
                StatItem(label = "مدت", value = GeoUtils.formatDurationMinutes(minutes))
                Spacer(Modifier.width(16.dp))
                StatItem(label = "صعود", value = "${track.elevationGain.toInt()}م")
            }

            GeoUtils.paceMinPerKm(track.distance, track.duration)?.let { pace ->
                Spacer(Modifier.height(4.dp))
                Text(
                    "Pace: ${GeoUtils.formatPace(pace)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composer
private fun StatItem(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}
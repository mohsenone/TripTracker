package com.peaks.tracker.ui.map

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.SwitchCamera
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.peaks.tracker.R
import com.peaks.tracker.data.media.TrackMediaStore
import com.peaks.tracker.ui.i18n.AppStrings
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Full-screen CameraX camera for capturing photos and videos during track recording. */
@Composable
fun TrackCameraScreen(
    trackId: String,
    onPhotoCaptured: (String) -> Unit,
    onVideoCaptured: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember { PreviewView(context) }

    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var useFront by remember { mutableStateOf(false) }
    var flashMode by remember { mutableStateOf(ImageCapture.FLASH_MODE_OFF) }
    var modePhoto by remember { mutableStateOf(true) }
    var lastPhoto by remember { mutableStateOf<String?>(null) }

    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    val recorder = remember {
        Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.HIGHEST))
            .build()
    }
    val videoCapture = remember { VideoCapture.withOutput(recorder) }

    fun bind(provider: ProcessCameraProvider) {
        provider.unbindAll()
        imageCapture.flashMode = flashMode
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        val selector = CameraSelector.Builder()
            .requireLensFacing(if (useFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK)
            .build()
        try {
            provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture, videoCapture)
        } catch (_: Exception) {
        }
    }

    LaunchedEffect(Unit) {
        cameraProvider = try { ProcessCameraProvider.getInstance(context).get() } catch (_: Exception) { null }
    }
    LaunchedEffect(cameraProvider, useFront, flashMode) {
        val p = cameraProvider ?: return@LaunchedEffect
        bind(p)
    }

    fun takePhoto() {
        val file = TrackMediaStore.createPhotoFile(context, trackId)
        try {
            imageCapture.takePicture(
                ImageCapture.OutputFileOptions.Builder(file).build(),
                executor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onError(exc: ImageCaptureException) {}
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        lastPhoto = file.absolutePath
                        onPhotoCaptured(file.absolutePath)
                    }
                }
            )
        } catch (_: Exception) {
        }
    }

    fun startVideo(withAudio: Boolean) {
        if (recording != null) return
        val file = TrackMediaStore.createVideoFile(context, trackId)
        var pending = recorder.prepareRecording(context, FileOutputOptions.Builder(file).build())
        if (withAudio) pending = pending.withAudioEnabled()
        recording = pending.start(executor) { event ->
            if (event is VideoRecordEvent.Finalize) {
                recording = null
                if (event.error == VideoRecordEvent.Finalize.ERROR_NONE) {
                    onVideoCaptured(file.absolutePath)
                }
            }
        }
    }

    val recAudioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        startVideo(granted)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) cameraProvider?.let(::bind)
    }

    fun toggleRecording() {
        val r = recording
        if (r != null) {
            r.stop()
            return
        }
        val hasAudio = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasAudio) {
            startVideo(true)
        } else {
            recAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            cameraLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            recording?.stop()
            try { cameraProvider?.unbindAll() } catch (_: Exception) {}
            executor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        lastPhoto?.let { path ->
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp).size(80.dp)
                    .clip(CircleShape).background(Color.White.copy(alpha = 0.15f))
                    .clickable { lastPhoto = null }
            ) {
                AndroidView(factory = { ctx ->
                    android.widget.ImageView(ctx).apply {
                        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                        setImageURI(android.net.Uri.fromFile(File(path)))
                    }
                }, modifier = Modifier.fillMaxSize())
            }
        }

        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 8.dp, start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(AppStrings.get(R.string.track_camera_title), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
        ) {
            // Photo / Video mode toggle
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.Center) {
                Card(
                    modifier = Modifier.fillMaxWidth(0.45f).padding(end = 4.dp).height(48.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = if (modePhoto) Color.White.copy(alpha = 0.3f) else Color.Transparent),
                    onClick = { if (recording == null) { modePhoto = true } }
                ) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PhotoCamera, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp)); Text(AppStrings.get(R.string.track_camera_photo), color = Color.White, fontSize = 13.sp)
                    }
                }
                Card(
                    modifier = Modifier.fillMaxWidth(0.45f).padding(start = 4.dp).height(48.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = if (!modePhoto) Color.White.copy(alpha = 0.3f) else Color.Transparent),
                    onClick = { if (recording == null) { modePhoto = false } }
                ) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (recording != null) Icons.Filled.Pause else Icons.Filled.Videocam, null, tint = if (recording != null) Color(0xFFE53935) else Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp)); Text(
                            if (recording != null) AppStrings.get(R.string.track_camera_recording) else AppStrings.get(R.string.track_camera_video),
                            color = if (recording != null) Color(0xFFE53935) else Color.White, fontSize = 13.sp
                        )
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {
                    flashMode = if (flashMode == ImageCapture.FLASH_MODE_OFF) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                    imageCapture.flashMode = flashMode
                }) {
                    Icon(if (flashMode == ImageCapture.FLASH_MODE_OFF) Icons.Filled.FlashOff else Icons.Filled.FlashOn, null, tint = Color.White, modifier = Modifier.size(44.dp))
                }

                Box(
                    Modifier.size(if (recording != null) 80.dp else 72.dp)
                        .clip(CircleShape)
                        .background(if (recording != null) Color(0xFFE53935) else Color.White)
                        .clickable { if (modePhoto) takePhoto() else toggleRecording() }
                ) {
                    if (recording != null) Box(Modifier.size(32.dp).align(Alignment.Center).clip(CircleShape).background(Color.White))
                }

                IconButton(onClick = { useFront = !useFront }) {
                    Icon(Icons.Filled.SwitchCamera, null, tint = Color.White, modifier = Modifier.size(44.dp))
                }
            }
        }
    }
}
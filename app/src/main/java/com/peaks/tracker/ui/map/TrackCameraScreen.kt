package com.peaks.tracker.ui.map

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.VideoCapture
import androidx.camera.core.VideoCapture.OutputFileOptions
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwitchCamera
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.peaks.tracker.R
import com.peaks.tracker.ui.i18n.AppStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Full-screen camera screen for capturing photos and videos during track recording.
 *
 * @param trackId ID of the currently recording track (used for media directory)
 * @param onPhotoCaptured Called with file path when a photo is captured
 * @param onVideoCaptured Called with file path when a video is captured
 * @param onClose Called when the user closes the camera screen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackCameraScreen(
    trackId: String,
    onPhotoCaptured: (String) -> Unit,
    onVideoCaptured: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val cameraExecutor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    val lifecycleOwner = LocalLifecycleOwner.current

    var showCamera by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var previewView: PreviewView? by remember { mutableStateOf(null) }
    var cameraProvider: ProcessCameraProvider? by remember { mutableStateOf(null) }
    var imageCapture: ImageCapture? by remember { mutableStateOf(null) }
    var videoCapture: VideoCapture<*>? by remember { mutableStateOf(null) }
    var currentCamera: Int by remember { mutableStateOf(CameraSelector.BACK_CAMERA) }
    var flashMode by remember { mutableStateOf(ImageCapture.FLASH_MODE_OFF) }
    var capturedPhotoPath by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCamera = true
            bindCameraUseCases()
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // Audio permission handled - if granted, video recording will work
    }

    // Request camera permission on first composition
    LaunchedEffect(Unit) {
        val hasCameraPerm = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasCameraPerm) {
            showCamera = true
            bindCameraUseCases()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Bind lifecycle to camera
    DisposableEffect(lifecycleOwner, cameraProvider) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (cameraProvider != null && previewView != null) {
                        bindCameraUseCases()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    cameraProvider?.unbindAll()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            cameraProvider?.unbindAll()
            cameraExecutor.shutdown()
        }
    }

    fun bindCameraUseCases() {
        if (previewView == null || cameraProvider == null) return
        cameraProvider?.unbindAll()

        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(previewView!!.surfaceProvider)
        }

        imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setFlashMode(flashMode)
            .build()

        val recorder = androidx.camera.video.Recorder.Builder()
            .setQualitySelector(androidx.camera.video.QualitySelector.from(
                androidx.camera.video.Quality.HIGHEST
            ))
            .build()
        videoCapture = VideoCapture.Builder(recorder).build()

        val cameraSelector = CameraSelector.Builder()
            .requireLensFacing(currentCamera)
            .build()

        cameraProvider?.bindToLifecycle(
            lifecycleOwner,
            cameraSelector,
            preview,
            imageCapture!!,
            videoCapture!!
        )
    }

    fun switchCamera() {
        currentCamera = if (currentCamera == CameraSelector.BACK_CAMERA) {
            CameraSelector.FRONT_CAMERA
        } else {
            CameraSelector.BACK_CAMERA
        }
        bindCameraUseCases()
    }

    fun toggleFlash() {
        flashMode = when (flashMode) {
            ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_ON
            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_AUTO
            else -> ImageCapture.FLASH_MODE_OFF
        }
        imageCapture?.flashMode = flashMode
    }

    fun takePhoto() {
        imageCapture?.let { ic ->
            val file = File(
                com.peaks.tracker.data.media.TrackMediaStore.getTrackMediaDir(context, trackId),
                "photo_${System.currentTimeMillis()}.jpg"
            )
            val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()
            ic.takePicture(
                outputOptions,
                cameraExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onError(exc: ImageCaptureException) {
                        // Ignore error for now
                    }

                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        capturedPhotoPath = file.absolutePath
                        onPhotoCaptured(file.absolutePath)
                    }
                }
            )
        }
    }

    fun toggleVideoRecording() {
        if (isRecording) {
            // Stop recording
            videoCapture?.stopRecording()
            isRecording = false
        } else {
            // Start recording - check audio permission first
            val hasAudioPerm = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasAudioPerm) {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                return
            }

            val file = File(
                com.peaks.tracker.data.media.TrackMediaStore.getTrackMediaDir(context, trackId),
                "video_${System.currentTimeMillis()}.mp4"
            )
            val outputOptions = OutputFileOptions.Builder(file).build()
            videoCapture?.startRecording(
                outputOptions,
                cameraExecutor,
                object : VideoCapture.OnVideoSavedCallback {
                    override fun onError(error: Int, message: String, cause: Throwable?) {
                        // Ignore error for now
                        isRecording = false
                    }

                    override fun onVideoSaved(output: VideoCapture.OutputFileResults) {
                        onVideoCaptured(file.absolutePath)
                        isRecording = false
                    }
                }
            )
            isRecording = true
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Camera preview
        if (showCamera && previewView != null) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { previewView!! },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.progress.CircularProgressIndicator(
                    color = Color.White
                )
            }
        }

        // Captured photo thumbnail preview
        capturedPhotoPath?.let { path ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.1f))
                    .clickable(onClick = { capturedPhotoPath = null })
            ) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        android.widget.ImageView(ctx).apply {
                            setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP)
                            setImageURI(android.net.Uri.fromFile(File(path)))
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Top bar with close button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 32.dp, start = 16.dp, end = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = AppStrings.get(R.string.track_camera_title),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                )
                IconButton(onClick = onClose) {
                    androidx.compose.material.Icon(
                        Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = Color.White
                    )
                }
            }
        }

        // Bottom controls
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 48.dp, start = 16.dp, end = 16.dp)
        ) {
            // Mode toggle: Photo / Video
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                // Photo mode button
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.5f)
                        .padding(end = 4.dp)
                        .height(48.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (!isRecording) Color.White.copy(alpha = 0.2f) else Color.Transparent
                    ),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                    onClick = { if (isRecording) toggleVideoRecording() }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.PhotoCamera,
                            contentDescription = "Photo",
                            tint = Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = AppStrings.get(R.string.track_camera_photo),
                            color = Color.White,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                        )
                    }
                }

                // Video mode button
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.5f)
                        .padding(start = 4.dp)
                        .height(48.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isRecording) Color(0xFFE53935).copy(alpha = 0.3f) else Color.Transparent
                    ),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                    onClick = { if (!isRecording) toggleVideoRecording() }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            if (isRecording) Icons.Filled.Pause else Icons.Filled.Videocam,
                            contentDescription = if (isRecording) "Stop recording" else "Video",
                            tint = if (isRecording) Color(0xFFE53935) else Color.White
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isRecording) AppStrings.get(R.string.track_camera_recording) else AppStrings.get(R.string.track_camera_video),
                            color = if (isRecording) Color(0xFFE53935) else Color.White,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                        )
                    }
                }
            }

            // Shutter button + controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Flash toggle
                IconButton(onClick = toggleFlash) {
                    Icon(
                        when (flashMode) {
                            ImageCapture.FLASH_MODE_OFF -> Icons.Filled.FlashOff
                            ImageCapture.FLASH_MODE_ON -> Icons.Filled.FlashOn
                            else -> Icons.Filled.FlashOn
                        },
                        contentDescription = "Flash",
                        tint = Color.White,
                        modifier = Modifier.size(48.dp)
                    )
                }

                // Shutter button
                Box(
                    modifier = Modifier
                        .size(if (isRecording) 80.dp else 72.dp)
                        .clip(CircleShape)
                        .background(if (isRecording) Color(0xFFE53935) else Color.White)
                        .clickable(onClick = { if (isRecording) toggleVideoRecording() else takePhoto() })
                ) {
                    if (isRecording) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .align(Alignment.Center)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }
                }

                // Switch camera
                IconButton(onClick = switchCamera) {
                    Icon(
                        Icons.Filled.SwitchCamera,
                        contentDescription = "Switch camera",
                        tint = Color.White,
                        modifier = Modifier.size(48.dp)
                    )
                }
            }
        }
    }
}
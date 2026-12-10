package com.example.hotspot.media

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File

/** CameraX preview surface; invoke only after CAMERA permission is granted. */
@Composable
fun HotspotCameraPreview(modifier: Modifier = Modifier, onPhotoSaved: (File) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(lifecycleOwner, previewView) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        providerFuture.addListener({
            runCatching {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                previewView.tag = capture
            }.onFailure { onError(it.message ?: "Camera unavailable") }
        }, executor)
        onDispose { runCatching { providerFuture.get().unbindAll() } }
    }
    AndroidView(factory = { previewView }, modifier = modifier)
}

fun captureCameraPhoto(context: Context, previewView: PreviewView, onSaved: (File) -> Unit, onError: (String) -> Unit) {
    val capture = previewView.tag as? ImageCapture ?: run { onError("Camera is not ready"); return }
    val file = File(context.cacheDir, "photo-${System.currentTimeMillis()}.jpg")
    val options = ImageCapture.OutputFileOptions.Builder(file).build()
    capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) = onSaved(file)
        override fun onError(exception: ImageCaptureException) { file.delete(); onError(exception.message ?: "Photo capture failed") }
    })
}


/** In-app camera panel with a capture action; caller handles permission and sending the saved file. */
@Composable
fun HotspotCameraPanel(modifier: Modifier = Modifier, onPhotoSaved: (File) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(lifecycleOwner, previewView) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        providerFuture.addListener({
            runCatching {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                previewView.tag = capture
            }.onFailure { onError(it.message ?: "Camera unavailable") }
        }, executor)
        onDispose { runCatching { providerFuture.get().unbindAll() } }
    }
    androidx.compose.foundation.layout.Column(modifier = modifier, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        AndroidView(factory = { previewView }, modifier = Modifier.weight(1f).fillMaxWidth())
        androidx.compose.material3.Button(onClick = { captureCameraPhoto(context, previewView, onPhotoSaved, onError) }, modifier = Modifier.fillMaxWidth()) {
            androidx.compose.material3.Text("Capture and send photo")
        }
    }
}

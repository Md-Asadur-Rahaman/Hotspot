package com.example.hotspot.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.hotspot.networking.WebRtcCallManager
import org.webrtc.SurfaceViewRenderer

@Composable
fun CallVideoSurface(
    manager: WebRtcCallManager,
    local: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val renderer = remember(manager, local) { SurfaceViewRenderer(context) }

    DisposableEffect(manager, renderer, local) {
        manager.attachRenderer(renderer, local)
        onDispose { manager.detachRenderer(renderer, local) }
    }

    AndroidView(factory = { renderer }, modifier = modifier)
}

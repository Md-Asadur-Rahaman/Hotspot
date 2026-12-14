package com.example.hotspot.media

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File

fun isPlayableMedia(file: File): Boolean {
    val ext = file.extension.lowercase()
    return ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "mp4", "m4v", "mkv", "webm", "3gp", "mov", "ts")
}

fun isVideoMedia(file: File): Boolean = file.extension.lowercase() in
    setOf("mp4", "m4v", "mkv", "webm", "3gp", "mov", "ts")

/** In-chat local audio/video player backed by AndroidX Media3. */
@OptIn(UnstableApi::class)
@Composable
fun InlineMediaPlayer(file: File, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val video = isVideoMedia(file)
    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AndroidView(
        factory = { viewContext ->
            PlayerView(viewContext).apply {
                useController = true
                controllerAutoShow = true
                this.player = player
                resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        },
        update = { it.player = player },
        modifier = modifier.fillMaxWidth().height(if (video) 210.dp else 64.dp)
    )
}

package com.example.iptvplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.Text
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.iptvplayer.data.Channel
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(
    channel: Channel,
    channels: List<Channel>,
    onChannel: (Channel) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val player = remember { ExoPlayer.Builder(context).build() }
    var showControls by remember { mutableStateOf(true) }

    val idx = channels.indexOfFirst { it.id == channel.id }
    fun move(delta: Int) {
        if (channels.isNotEmpty() && idx >= 0) {
            onChannel(channels[((idx + delta + channels.size) % channels.size)])
        }
    }

    DisposableEffect(channel) {
        player.setMediaItem(MediaItem.fromUri(channel.url))
        player.prepare()
        player.playWhenReady = true
        onDispose { }
    }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false; player.release() }
    }
    LaunchedEffect(showControls) {
        if (showControls) { delay(4000); showControls = false }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)
        .clickable { showControls = !showControls }) {

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> PlayerView(ctx).apply { useController = false } },
            update = { it.player = player }
        )

        if (showControls) {
            Row(
                Modifier.fillMaxWidth().background(Color(0x99000000)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("✕", color = Color.White, fontSize = 22.sp,
                    modifier = Modifier.clickable { onClose() }.padding(horizontal = 12.dp))
                Text("◀", color = Color.White, fontSize = 22.sp,
                    modifier = Modifier.clickable { move(-1) }.padding(horizontal = 12.dp))
                Text("▶", color = Color.White, fontSize = 22.sp,
                    modifier = Modifier.clickable { move(1) }.padding(horizontal = 12.dp))
                Spacer(Modifier.weight(1f))
                Text(channel.name, color = Color.White, fontSize = 18.sp, maxLines = 1)
            }
        }
    }
}

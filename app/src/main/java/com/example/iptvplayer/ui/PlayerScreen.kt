package com.example.iptvplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.iptvplayer.data.Channel
import com.example.iptvplayer.data.Program
import com.example.iptvplayer.data.fmtRange
import com.example.iptvplayer.data.nextProgram
import com.example.iptvplayer.data.nowProgram
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(
    channel: Channel,
    channels: List<Channel>,
    epg: Map<String, List<Program>>,
    isFav: Boolean,
    onToggleFav: () -> Unit,
    onChannel: (Channel) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val player = remember { ExoPlayer.Builder(context).build() }
    var showControls by remember { mutableStateOf(true) }

    var url by remember(channel) { mutableStateOf(channel.url) }
    var triedAlt by remember(channel) { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableStateOf(0) }

    fun altOf(u: String): String = when {
        u.endsWith(".ts") -> u.dropLast(3) + "m3u8"
        u.endsWith(".m3u8") -> u.dropLast(5) + "ts"
        else -> u
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (!triedAlt) {
                    triedAlt = true
                    url = altOf(url)
                } else {
                    errorMsg = "Stream konnte nicht geladen werden.\n(Fehlercode ${error.errorCode})"
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    DisposableEffect(channel, url, retry) {
        errorMsg = null
        player.setMediaItem(MediaItem.fromUri(url))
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

    val idx = channels.indexOfFirst { it.id == channel.id }
    fun move(delta: Int) {
        if (channels.isNotEmpty() && idx >= 0) {
            onChannel(channels[((idx + delta + channels.size) % channels.size)])
        }
    }

    val now = nowProgram(epg, channel.name)
    val next = nextProgram(epg, channel.name)

    Box(Modifier.fillMaxSize().background(Color.Black)
        .clickable { showControls = !showControls }) {

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> PlayerView(ctx).apply { useController = false } },
            update = { it.player = player }
        )

        if (showControls) {
            Column(Modifier.fillMaxSize()) {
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
                    Text(if (isFav) "★" else "☆", color = if (isFav) Color(0xFFFFC94D) else Color.White,
                        fontSize = 22.sp,
                        modifier = Modifier.clickable { onToggleFav() }.padding(horizontal = 12.dp))
                    Spacer(Modifier.weight(1f))
                    Text(channel.name, color = Color.White, fontSize = 18.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                Column(
                    Modifier.fillMaxWidth().background(Color(0xB3000000)).padding(12.dp)
                ) {
                    Text(if (now != null) "Jetzt: ${now.title}   ${fmtRange(now)}" else "Kein EPG verfügbar",
                        color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (next != null) {
                        Text("Danach: ${next.title}   ${fmtRange(next)}",
                            color = Color(0xFFB9C0C7), fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        if (errorMsg != null) {
            Column(
                Modifier.fillMaxSize().background(Color(0xE6000000)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(errorMsg!!, color = Color.White, fontSize = 16.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { triedAlt = false; url = channel.url; retry++ }) {
                    Text("Erneut versuchen")
                }
            }
        }
    }
}

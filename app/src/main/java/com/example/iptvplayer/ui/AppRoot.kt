package com.example.iptvplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iptvplayer.data.Channel
import com.example.iptvplayer.data.Program
import com.example.iptvplayer.data.Server
import com.example.iptvplayer.data.Store
import com.example.iptvplayer.data.channelKey
import com.example.iptvplayer.data.fmtRange
import com.example.iptvplayer.data.loadChannels
import com.example.iptvplayer.data.loadEpg
import com.example.iptvplayer.data.nowProgram
import kotlinx.coroutines.launch

@Composable
fun AppRoot() {
    val ctx = LocalContext.current
    var servers by remember { mutableStateOf(Store.load(ctx)) }
    var current by remember { mutableStateOf<Server?>(null) }
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var epg by remember { mutableStateOf<Map<String, List<Program>>>(emptyMap()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<Channel?>(null) }
    var favKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var recents by remember { mutableStateOf<List<String>>(emptyList()) }
    val scope = rememberCoroutineScope()

    fun keyFor(ch: Channel): String = Store.channelKey(current?.id ?: 0L, ch)

    fun toggleFav(ch: Channel) {
        Store.toggleFavorite(ctx, keyFor(ch))
        favKeys = Store.getFavorites(ctx)
    }

    fun openServer(s: Server) {
        current = s; loading = true; error = null
        channels = emptyList(); epg = emptyMap()
        scope.launch {
            try {
                val loaded = loadChannels(s)
                channels = loaded.channels
                if (channels.isEmpty()) error = "Keine Kanäle gefunden"
                favKeys = Store.getFavorites(ctx)
                recents = Store.getRecents(ctx)
                loaded.epgUrl?.let { url ->
                    scope.launch {
                        try { epg = loadEpg(url) } catch (e: Exception) { /* EPG optional */ }
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Fehler beim Laden"
            }
            loading = false
        }
    }

    when {
        playing != null -> PlayerScreen(
            channel = playing!!, channels = channels, epg = epg,
            isFav = favKeys.contains(keyFor(playing!!)),
            onToggleFav = { toggleFav(playing!!) },
            onChannel = { playing = it },
            onClose = { playing = null })
        current != null -> ChannelScreen(
            server = current!!, channels = channels, epg = epg,
            favKeys = favKeys, recents = recents,
            loading = loading, error = error,
            onBack = { current = null },
            onPlay = { ch ->
                playing = ch
                current?.let { s ->
                    Store.addRecent(ctx, Store.channelKey(s.id, ch))
                    recents = Store.getRecents(ctx)
                }
            },
            onToggleFav = { ch -> toggleFav(ch) })
        else -> ServerScreen(
            servers = servers,
            onOpen = { openServer(it) },
            onAdd = { s -> servers = servers + s; Store.save(ctx, servers) },
            onDelete = { id -> servers = servers.filterNot { it.id == id }; Store.save(ctx, servers) })
    }
}

@Composable
fun ServerScreen(
    servers: List<Server>,
    onOpen: (Server) -> Unit,
    onAdd: (Server) -> Unit,
    onDelete: (Long) -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Long?>(null) }

    Box(Modifier.fillMaxSize().background(Color(0xFF101216))) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text("Meine Server", fontSize = 28.sp, color = Color.White)
            Spacer(Modifier.height(16.dp))
            if (servers.isEmpty()) Text("Noch kein Server hinzugefügt.", color = Color.Gray)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(servers) { s ->
                    Card(Modifier.fillMaxWidth().clickable { onOpen(s) }) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name, color = Color.White, fontSize = 18.sp)
                                Text(if (s.isXtream) "Xtream Codes" else "M3U", color = Color.Gray, fontSize = 13.sp)
                            }
                            Text("Löschen", color = Color(0xFFFF6B6B),
                                modifier = Modifier.clickable { toDelete = s.id })
                        }
                    }
                }
            }
            Button(onClick = { showAdd = true }, Modifier.padding(top = 12.dp)) {
                Text("+ Server hinzufügen")
            }
        }
        if (showAdd) AddServerDialog(
            onDismiss = { showAdd = false },
            onSave = { onAdd(it); showAdd = false })
        if (toDelete != null) {
            AlertDialog(
                onDismissRequest = { toDelete = null },
                title = { Text("Server löschen?") },
                confirmButton = { TextButton(onClick = { onDelete(toDelete!!); toDelete = null }) { Text("Löschen") } },
                dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Abbrechen") } })
        }
    }
}

@Composable
fun AddServerDialog(onDismiss: () -> Unit, onSave: (Server) -> Unit) {
    var name by remember { mutableStateOf("") }
    var xtream by remember { mutableStateOf(true) }
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Server hinzufügen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !xtream, onClick = { xtream = false }, label = { Text("M3U") })
                    FilterChip(selected = xtream, onClick = { xtream = true }, label = { Text("Xtream") })
                }
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it },
                    label = { Text(if (xtream) "Server (http://host:port)" else "M3U-URL") },
                    modifier = Modifier.fillMaxWidth())
                if (xtream) {
                    OutlinedTextField(user, { user = it }, label = { Text("Benutzername") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(pass, { pass = it }, label = { Text("Passwort") }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && url.isNotBlank() &&
                        (!xtream || (user.isNotBlank() && pass.isNotBlank())),
                onClick = {
                    onSave(Server(System.currentTimeMillis(), name.trim(), xtream, url.trim(), user.trim(), pass.trim()))
                }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}

@Composable
fun ChannelScreen(
    server: Server,
    channels: List<Channel>,
    epg: Map<String, List<Program>>,
    favKeys: Set<String>,
    recents: List<String>,
    loading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onPlay: (Channel) -> Unit,
    onToggleFav: (Channel) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var onlyFavs by remember { mutableStateOf(false) }
    val keyOf: (Channel) -> String = { Store.channelKey(server.id, it) }

    val filtered = channels.filter { it.name.contains(query, ignoreCase = true) }

    Column(Modifier.fillMaxSize().background(Color(0xFF101216))) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("← Zurück", color = Color.White, modifier = Modifier.clickable { onBack() })
            Spacer(Modifier.width(12.dp))
            Text(server.name, color = Color.White, fontSize = 22.sp,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            FilterChip(
                selected = onlyFavs, onClick = { onlyFavs = !onlyFavs },
                label = { Text("★ Favoriten") })
        }
        OutlinedTextField(query, { query = it }, label = { Text("Kanal suchen") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (error != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(error, color = Color.White) }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
                if (onlyFavs) {
                    val favs = filtered
                        .filter { favKeys.contains(keyOf(it)) }
                        .sortedBy { it.name.lowercase() }
                    if (favs.isEmpty()) item {
                        Text("Keine Favoriten – tippe bei einem Sender auf ☆",
                            color = Color.Gray, modifier = Modifier.padding(top = 16.dp))
                    }
                    items(favs) { ch ->
                        ChannelRow(ch, favKeys.contains(keyOf(ch)), epg, onPlay, onToggleFav)
                    }
                } else {
                    val recentChs = recents.mapNotNull { k ->
                        channels.firstOrNull { keyOf(it) == k }
                    }.filter { it.name.contains(query, ignoreCase = true) }
                    if (recentChs.isNotEmpty()) {
                        item { SectionTitle("Zuletzt gesehen") }
                        items(recentChs) { ch ->
                            ChannelRow(ch, favKeys.contains(keyOf(ch)), epg, onPlay, onToggleFav)
                        }
                    }
                    val groups = filtered.groupBy { it.group }
                        .entries.sortedBy { it.key.lowercase() }
                    groups.forEach { (g, list) ->
                        item { SectionTitle(g) }
                        items(list.sortedBy { it.name.lowercase() }) { ch ->
                            ChannelRow(ch, favKeys.contains(keyOf(ch)), epg, onPlay, onToggleFav)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = Color(0xFF7AB8FF), fontSize = 18.sp,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
}

@Composable
fun ChannelRow(
    ch: Channel,
    isFav: Boolean,
    epg: Map<String, List<Program>>,
    onPlay: (Channel) -> Unit,
    onToggleFav: (Channel) -> Unit
) {
    val now = nowProgram(epg, ch.name)
    Row(
        Modifier.fillMaxWidth()
            .clickable { onPlay(ch) }
            .padding(vertical = 10.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(ch.name, color = Color.White, fontSize = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (now != null) {
                Text("Jetzt: ${now.title}   ${fmtRange(now)}",
                    color = Color(0xFF9AA3AD), fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            if (isFav) "★" else "☆",
            color = if (isFav) Color(0xFFFFC94D) else Color(0xFF6B7280),
            fontSize = 20.sp,
            modifier = Modifier.clickable { onToggleFav(ch) }.padding(8.dp)
        )
    }
}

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
import com.example.iptvplayer.data.Server
import com.example.iptvplayer.data.Store
import com.example.iptvplayer.data.loadChannels
import kotlinx.coroutines.launch

@Composable
fun AppRoot() {
    val ctx = LocalContext.current
    var servers by remember { mutableStateOf(Store.load(ctx)) }
    var current by remember { mutableStateOf<Server?>(null) }
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<Channel?>(null) }
    val scope = rememberCoroutineScope()

    fun openServer(s: Server) {
        current = s; loading = true; error = null
        scope.launch {
            try {
                channels = loadChannels(s)
                if (channels.isEmpty()) error = "Keine Kanäle gefunden"
            } catch (e: Exception) {
                error = e.message ?: "Fehler beim Laden"
            }
            loading = false
        }
    }

    when {
        playing != null -> PlayerScreen(
            channel = playing!!, channels = channels,
            onChannel = { playing = it }, onClose = { playing = null })
        current != null -> ChannelScreen(
            server = current!!, channels = channels, loading = loading, error = error,
            onBack = { current = null }, onPlay = { playing = it })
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
    loading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onPlay: (Channel) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = channels.filter { it.name.contains(query, ignoreCase = true) }
    val groups = filtered.groupBy { it.group }.toSortedMap()

    Column(Modifier.fillMaxSize().background(Color(0xFF101216))) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("← Zurück", color = Color.White, modifier = Modifier.clickable { onBack() })
            Spacer(Modifier.width(16.dp))
            Text(server.name, color = Color.White, fontSize = 22.sp,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        OutlinedTextField(query, { query = it }, label = { Text("Kanal suchen") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (error != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(error, color = Color.White) }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
                groups.forEach { (group, list) ->
                    item {
                        Text(group, color = Color(0xFF7AB8FF), fontSize = 18.sp,
                            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                    }
                    items(list) { ch ->
                        Text(ch.name, color = Color.White, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                                .clickable { onPlay(ch) }
                                .padding(vertical = 10.dp, horizontal = 8.dp))
                    }
                }
            }
        }
    }
}

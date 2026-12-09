package com.example.iptvplayer.data

import android.content.Context
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.Reader
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class Channel(
    val id: String,
    val name: String,
    val url: String,
    val logo: String?,
    val group: String
)

data class Program(
    val title: String,
    val desc: String,
    val start: Long,
    val stop: Long
)

data class Server(
    val id: Long,
    val name: String,
    val isXtream: Boolean,
    val url: String,
    val username: String,
    val password: String
)

data class LoadedServer(
    val channels: List<Channel>,
    val epgUrl: String?
)

object Store {
    private const val KEY = "servers"

    fun load(ctx: Context): List<Server> {
        val prefs = ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val arr = JSONArray(prefs.getString(KEY, "[]") ?: "[]")
        val list = mutableListOf<Server>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list += Server(
                o.getLong("id"), o.getString("name"), o.getBoolean("xtream"),
                o.getString("url"), o.optString("username"), o.optString("password")
            )
        }
        return list
    }

    fun save(ctx: Context, servers: List<Server>) {
        val arr = JSONArray()
        servers.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id).put("name", s.name).put("xtream", s.isXtream)
                    .put("url", s.url).put("username", s.username).put("password", s.password)
            )
        }
        ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    fun channelKey(serverId: Long, ch: Channel): String =
        "${serverId}|${ch.id.ifEmpty { ch.url }}"

    fun getFavorites(ctx: Context): Set<String> =
        ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
            .getStringSet("favorites", emptySet()) ?: emptySet()

    fun toggleFavorite(ctx: Context, key: String) {
        val prefs = ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val set = getFavorites(ctx).toMutableSet()
        if (!set.add(key)) set.remove(key)
        prefs.edit().putStringSet("favorites", set).apply()
    }

    fun getRecents(ctx: Context): List<String> =
        (ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
            .getString("recents", "") ?: "")
            .split("|").filter { it.isNotBlank() }

    fun addRecent(ctx: Context, key: String) {
        val prefs = ctx.getSharedPreferences("iptv", Context.MODE_PRIVATE)
        val list = (listOf(key) + getRecents(ctx).filter { it != key }).take(20)
        prefs.edit().putString("recents", list.joinToString("|")).apply()
    }
}

private val http = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(90, TimeUnit.SECONDS)
    .build()

private fun get(url: String): String =
    http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
        if (!resp.isSuccessful) throw Exception("HTTP-Fehler ${resp.code}")
        resp.body?.string() ?: ""
    }

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

private fun dec(s: String): String = try {
    URLDecoder.decode(s, "UTF-8")
} catch (e: Exception) { s }

data class ParsedServer(
    val isXtream: Boolean,
    val base: String,
    val username: String,
    val password: String,
    val m3uUrl: String
)

fun parseServerInput(server: Server): ParsedServer {
    var u = server.url.replace(Regex("\\s"), "")
    if (u.isEmpty()) throw Exception("Keine Server-Adresse eingegeben")
    if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"

    var user = server.username.trim()
    var pass = server.password.trim()

    Regex("[?&]username=([^&]*)").find(u)?.let { user = dec(it.groupValues[1]) }
    Regex("[?&]password=([^&]*)").find(u)?.let { pass = dec(it.groupValues[1]) }

    val base = Regex("^(https?://[^/]+)").find(u)?.groupValues?.get(1) ?: u

    val afterHost = u.substring(base.length)
    val seg = afterHost.trimStart('/').split('/')
    val knownFiles = listOf("player_api.php", "get.php", "xmltv.php", "live", "movie", "series")

    var isXtream = server.isXtream
    if (user.isNotEmpty() && pass.isNotEmpty()) {
        isXtream = true
    } else if (seg.size >= 2 && seg[0].isNotBlank() && seg[1].isNotBlank()) {
        val third = seg.getOrNull(2) ?: ""
        if (third.isBlank() || knownFiles.any { third.lowercase().startsWith(it) }) {
            user = dec(seg[0]); pass = dec(seg[1]); isXtream = true
        }
    }

    if (isXtream && (user.isEmpty() || pass.isEmpty())) {
        throw Exception("Xtream-Server erkannt, aber Benutzername/Passwort fehlen.")
    }
    return ParsedServer(isXtream, base, user, pass, u)
}

private fun friendly(e: Exception, url: String): Exception {
    val msg = e.message ?: e.toString()
    return when {
        msg.contains("Unable to resolve host", true) || msg.contains("UnknownHost", true) ->
            Exception("Server-Adresse konnte nicht aufgelöst werden:\n$url\n\nAdresse prüfen, VPN/Private-DNS ausschalten.")
        msg.contains("timeout", true) ->
            Exception("Zeitüberschreitung bei:\n$url\nServer antwortet nicht.")
        msg.contains("HTTP-Fehler 40", true) ->
            Exception("Zugang verweigert (40x) bei:\n$url\nLogin-Daten prüfen.")
        else -> Exception("Fehler bei:\n$url\n\n$msg")
    }
}

fun parseM3U(text: String): List<Channel> {
    val out = mutableListOf<Channel>()
    var name = ""; var logo: String? = null; var group = "Allgemein"; var tvgId = ""
    var pending = false
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        when {
            line.startsWith("#EXTINF") -> {
                fun attr(k: String): String =
                    Regex("$k=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: ""
                name = line.substringAfterLast(',').trim()
                logo = attr("tvg-logo").ifEmpty { null }
                group = attr("group-title").ifEmpty { "Allgemein" }
                tvgId = attr("tvg-id")
                pending = true
            }
            line.isNotEmpty() && !line.startsWith("#") && pending -> {
                out += Channel(tvgId.ifEmpty { out.size.toString() }, name, line, logo, group)
                pending = false
            }
        }
    }
    return out
}

private fun epgUrlFromM3u(text: String): String? {
    val header = text.lineSequence().firstOrNull { it.startsWith("#EXTM3U") } ?: return null
    return Regex("(?:x-tvg-url|url-tvg)=\"([^\"]+)\"").find(header)?.groupValues?.get(1)
}

fun loadXtream(p: ParsedServer): List<Channel> {
    val base = p.base.trimEnd('/')
    val auth = "username=${enc(p.username)}&password=${enc(p.password)}"

    val login = JSONObject(get("$base/player_api.php?$auth"))
    val authOk = login.optJSONObject("user_info")?.optInt("auth", 0) ?: 0
    if (authOk == 0) throw Exception("Login fehlgeschlagen: Benutzername/Passwort prüfen.")

    val map = mutableMapOf<String, String>()
    runCatching {
        val catArr = JSONArray(get("$base/player_api.php?$auth&action=get_live_categories"))
        for (i in 0 until catArr.length()) {
            val o = catArr.getJSONObject(i)
            map[o.optString("category_id")] = o.optString("category_name")
        }
    }

    val streams = JSONArray(get("$base/player_api.php?$auth&action=get_live_streams"))
    val out = mutableListOf<Channel>()
    for (i in 0 until streams.length()) {
        val o = streams.getJSONObject(i)
        val id = o.optString("stream_id")
        out += Channel(
            id = id,
            name = o.optString("name"),
            url = "$base/${enc(p.username)}/${enc(p.password)}/$id.ts",
            logo = o.optString("stream_icon").ifEmpty { null },
            group = map[o.optString("category_id")] ?: "Allgemein"
        )
    }
    return out
}

fun buildPlaylist(p: ParsedServer): LoadedServer = if (p.isXtream) {
    LoadedServer(
        channels = loadXtream(p),
        epgUrl = "${p.base.trimEnd('/')}/xmltv.php?username=${enc(p.username)}&password=${enc(p.password)}"
    )
} else {
    val text = get(p.m3uUrl)
    if (!text.contains("#EXTM3U") && !text.contains("#EXTINF"))
        throw Exception("Diese Adresse liefert keine M3U-Playlist.")
    LoadedServer(parseM3U(text), epgUrlFromM3u(text))
}

fun normalizeName(s: String): String =
    s.trim().lowercase().replace(Regex("\\s+"), " ")

private fun xmlDate(s: String): Long {
    val clean = s.trim()
    return try {
        SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).parse(clean)?.time ?: 0L
    } catch (e: Exception) {
        try {
            SimpleDateFormat("yyyyMMddHHmmss", Locale.US).parse(clean.take(14))?.time ?: 0L
        } catch (e2: Exception) { 0L }
    }
}

private fun parseXmlTv(reader: Reader): Map<String, List<Program>> {
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
    parser.setInput(reader)

    val channelNames = mutableMapOf<String, String>()
    val result = mutableMapOf<String, MutableList<Program>>()
    var xmlChannelId = ""
    var displayName: String? = null
    var progChannel = ""
    var progStart = 0L; var progStop = 0L
    var progTitle = ""; var progDesc = ""
    val textBuf = StringBuilder()

    fun flushProgram() {
        if (progStart > 0 && progTitle.isNotBlank()) {
            val key = channelNames[progChannel] ?: progChannel
            if (key.isNotBlank()) {
                result.getOrPut(normalizeName(key)) { mutableListOf() }
                    .add(Program(progTitle, progDesc, progStart, progStop))
            }
        }
    }

    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        when (event) {
            XmlPullParser.START_TAG -> when (parser.name) {
                "channel" -> { xmlChannelId = parser.getAttributeValue(null, "id") ?: ""; displayName = null }
                "display-name" -> textBuf.setLength(0)
                "programme" -> {
                    progChannel = parser.getAttributeValue(null, "channel") ?: ""
                    progStart = xmlDate(parser.getAttributeValue(null, "start") ?: "")
                    progStop = xmlDate(parser.getAttributeValue(null, "stop") ?: "")
                    progTitle = ""; progDesc = ""
                }
                "title" -> textBuf.setLength(0)
                "desc" -> textBuf.setLength(0)
            }
            XmlPullParser.TEXT -> textBuf.append(parser.text)
            XmlPullParser.END_TAG -> when (parser.name) {
                "channel" -> if (xmlChannelId.isNotBlank() && displayName != null)
                    channelNames[xmlChannelId] = displayName!!
                "display-name" -> if (displayName == null && textBuf.isNotBlank())
                    displayName = textBuf.toString().trim()
                "title" -> progTitle = textBuf.toString().trim()
                "desc" -> progDesc = textBuf.toString().trim()
                "programme" -> flushProgram()
            }
        }
        event = parser.next()
    }
    result.values.forEach { it.sortBy { p -> p.start } }
    return result
}

suspend fun loadEpg(url: String): Map<String, List<Program>> = withContext(Dispatchers.IO) {
    http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
        if (!resp.isSuccessful) throw Exception("EPG HTTP-Fehler ${resp.code}")
        val body = resp.body ?: throw Exception("EPG leere Antwort")
        parseXmlTv(body.charStream())
    }
}

fun programsFor(epg: Map<String, List<Program>>, channelName: String): List<Program> =
    epg[normalizeName(channelName)] ?: emptyList()

fun nowProgram(epg: Map<String, List<Program>>, channelName: String, now: Long = System.currentTimeMillis()): Program? =
    programsFor(epg, channelName).firstOrNull { it.start <= now && now < it.stop }

fun nextProgram(epg: Map<String, List<Program>>, channelName: String, now: Long = System.currentTimeMillis()): Program? =
    programsFor(epg, channelName).firstOrNull { it.start > now }

private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())

fun fmtRange(p: Program): String =
    "${hm.format(Date(p.start))}–${hm.format(Date(p.stop))}"

suspend fun loadChannels(server: Server): LoadedServer = withContext(Dispatchers.IO) {
    val p = parseServerInput(server)
    try {
        buildPlaylist(p)
    } catch (e: Exception) {
        throw friendly(e, if (p.isXtream) p.base else p.m3uUrl)
    }
}

package com.example.iptvplayer.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class Channel(
    val id: String,
    val name: String,
    val url: String,
    val logo: String?,
    val group: String
)

data class Server(
    val id: Long,
    val name: String,
    val isXtream: Boolean,
    val url: String,        // M3U-URL oder Xtream-Host (http://host:port)
    val username: String,   // nur Xtream
    val password: String    // nur Xtream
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
}

private val http = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .build()

private fun get(url: String): String =
    http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
        if (!resp.isSuccessful) throw Exception("HTTP-Fehler ${resp.code}")
        resp.body?.string() ?: ""
    }

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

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

fun loadM3u(url: String): List<Channel> = parseM3U(get(url))

fun loadXtream(server: Server): List<Channel> {
    val base = server.url.trimEnd('/')
    val auth = "username=${enc(server.username)}&password=${enc(server.password)}"

    val map = mutableMapOf<String, String>()
    val catArr = JSONArray(get("$base/player_api.php?$auth&action=get_live_categories"))
    for (i in 0 until catArr.length()) {
        val o = catArr.getJSONObject(i)
        map[o.optString("category_id")] = o.optString("category_name")
    }

    val streams = JSONArray(get("$base/player_api.php?$auth&action=get_live_streams"))
    val out = mutableListOf<Channel>()
    for (i in 0 until streams.length()) {
        val o = streams.getJSONObject(i)
        val id = o.optString("stream_id")
        out += Channel(
            id = id,
            name = o.optString("name"),
            url = "$base/${enc(server.username)}/${enc(server.password)}/$id.ts",
            logo = o.optString("stream_icon").ifEmpty { null },
            group = map[o.optString("category_id")] ?: "Allgemein"
        )
    }
    return out
}

suspend fun loadChannels(server: Server): List<Channel> = withContext(Dispatchers.IO) {
    if (server.isXtream) loadXtream(server) else loadM3u(server.url)
}

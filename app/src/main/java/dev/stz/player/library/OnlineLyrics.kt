package dev.stz.player.library

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/**
 * Looks a song up on lrclib.net, then on NetEase, and keeps the answer on the phone.
 * Only the title, artist, album and length of the song are sent.
 */
class OnlineLyrics(context: Context) {
    private val folder = File(context.filesDir, "lyrics")

    sealed interface Result {
        data class Found(val text: String, val source: String) : Result
        data object Missing : Result
        data object Offline : Result
    }

    /** Blocking: call off the main thread. */
    fun find(track: Track, again: Boolean = false): Result {
        if (track.artist == "Неизвестный исполнитель" || track.artist == "<unknown>") return Result.Missing
        val key = "${track.artist}\n${track.title}\n${track.durationMs / 1000}".hashCode()
        val saved = File(folder, "$key.lrc")
        val missed = File(folder, "$key.miss")
        if (saved.exists() && saved.length() > 0) {
            val text = saved.readText()
            val source = sourceTag.find(text)?.groupValues?.get(1) ?: "lrclib.net"
            return Result.Found(text, source)
        }
        // A "not found" is remembered for a week, unless asked to look again.
        if (!again && missed.exists() && System.currentTimeMillis() - missed.lastModified() < WEEK) return Result.Missing
        return try {
            var source = "lrclib.net"
            var text = request(track)
            // Plain words from lrclib are kept only when NetEase has no timed ones.
            if (text == null || !synced(text)) {
                runCatching { netease(track) }.getOrNull()?.let {
                    text = it
                    source = "NetEase"
                }
            }
            folder.mkdirs()
            val found = text
            if (found == null) {
                missed.writeText("")
                Result.Missing
            } else {
                missed.delete()
                // The source rides along as an LRC tag, which the lyrics reader skips.
                saved.writeText("[re:$source]\n$found")
                Result.Found(found, source)
            }
        } catch (e: IOException) {
            Result.Offline
        } catch (e: org.json.JSONException) {
            Result.Offline
        }
    }

    private fun request(track: Track): String? {
        val seconds = track.durationMs / 1000
        val names = "track_name=${encode(track.title)}&artist_name=${encode(track.artist)}"
        val exact = get("get?$names&album_name=${encode(track.album)}&duration=$seconds")
            ?.let { JSONObject(it) }
        exact?.text("syncedLyrics")?.let { return it }

        // Another release of the same song may have timed words; the length must agree.
        val found = get("search?$names")?.let { JSONArray(it) } ?: JSONArray()
        val close = (0 until found.length()).map { found.getJSONObject(it) }
            .filter { abs(it.optDouble("duration", -1000.0) - seconds) <= 3 }
        return close.firstNotNullOfOrNull { it.text("syncedLyrics") }
            ?: exact?.text("plainLyrics")
            ?: close.firstNotNullOfOrNull { it.text("plainLyrics") }
    }

    private fun synced(text: String) = Regex("""\[\d{1,3}:\d{2}""").findAll(text).take(2).count() > 1

    /** NetEase Cloud Music: strong on Asian and much Russian music; timed words only. */
    private fun netease(track: Track): String? {
        val seconds = track.durationMs / 1000
        val search = fetch(
            "https://music.163.com/api/search/get/web?s=${encode("${track.title} ${track.artist}")}&type=1&offset=0&limit=10"
        ) ?: return null
        val songs = JSONObject(search).optJSONObject("result")?.optJSONArray("songs") ?: return null
        val title = track.title.lowercase()
        val candidates = (0 until songs.length()).map { songs.getJSONObject(it) }.filter {
            abs(it.optLong("duration") / 1000 - seconds) <= 3 &&
                it.optString("name").lowercase().let { name -> name.contains(title) || title.contains(name) }
        }
        for (song in candidates.take(3)) {
            val body = fetch("https://music.163.com/api/song/lyric?id=${song.optLong("id")}&lv=1&kv=1&tv=-1") ?: continue
            val lrc = JSONObject(body).optJSONObject("lrc")?.optString("lyric").orEmpty()
            if (synced(lrc)) return lrc
        }
        return null
    }

    private fun fetch(url: String): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 Lucen")
            connection.setRequestProperty("Referer", "https://music.163.com/")
            return when (connection.responseCode) {
                200 -> connection.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> throw IOException("HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.text(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    /** The body, or null when the service has no such song. */
    private fun get(path: String): String? {
        val connection = URL("https://lrclib.net/api/$path").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.setRequestProperty("User-Agent", "Lucen")
            return when (connection.responseCode) {
                200 -> connection.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> throw IOException("HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val WEEK = 7L * 24 * 60 * 60 * 1000
        val sourceTag = Regex("""^\[re:([^\]]+)]""")
    }
}

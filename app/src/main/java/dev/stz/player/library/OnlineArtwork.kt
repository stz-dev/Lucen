package dev.stz.player.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Covers for songs whose files have none, looked up on iTunes and Deezer and kept inside the
 * app; the music files are never changed. Only the artist, the album and the title are sent.
 */
class OnlineArtwork(context: Context) {
    private val folder = File(context.filesDir, "covers")

    sealed interface Result {
        data object Found : Result
        data object Missing : Result
        data object Offline : Result
    }

    private fun unknown(value: String) =
        value.isBlank() || value == "<unknown>" || value.startsWith("Неизвестн")

    /** Songs of one album share a cover; a song without an album gets its own. */
    private fun file(track: Track): File {
        val album = if (unknown(track.album)) "song:${track.title}" else track.album
        return File(folder, "${"${track.artist}\n$album".lowercase().hashCode()}.jpg")
    }

    /** The saved cover, scaled down to about [pixels]; null when none was found yet. */
    fun saved(track: Track, pixels: Int): Bitmap? {
        val file = file(track)
        if (!file.exists() || file.length() == 0L) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= pixels) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Whether this song was already looked up: found, or missed less than a week ago. */
    fun tried(track: Track): Boolean {
        val file = file(track)
        return file.exists() && (file.length() > 0 || System.currentTimeMillis() - file.lastModified() < WEEK)
    }

    /** Blocking: call off the main thread. */
    fun find(track: Track): Result {
        if (unknown(track.artist)) return Result.Missing
        val file = file(track)
        if (file.exists() && file.length() > 0) return Result.Found
        return try {
            val url = runCatching { itunes(track) }.getOrNull() ?: deezer(track)
            folder.mkdirs()
            if (url == null) {
                // An empty file remembers "not found" for a week.
                file.writeBytes(ByteArray(0))
                return Result.Missing
            }
            val bytes = download(url) ?: throw IOException("no image")
            val temp = File(folder, "${file.name}.part")
            temp.writeBytes(bytes)
            temp.renameTo(file)
            Result.Found
        } catch (e: IOException) {
            Result.Offline
        } catch (e: org.json.JSONException) {
            Result.Offline
        }
    }

    private fun query(track: Track) =
        if (unknown(track.album)) "${track.artist} ${track.title}" else "${track.artist} ${track.album}"

    private fun itunes(track: Track): String? {
        val entity = if (unknown(track.album)) "song" else "album"
        val body = get("https://itunes.apple.com/search?term=${encode(query(track))}&entity=$entity&limit=5") ?: return null
        val results = JSONObject(body).optJSONArray("results") ?: return null
        val artist = track.artist.lowercase()
        val match = (0 until results.length()).map { results.getJSONObject(it) }
            .firstOrNull { it.optString("artistName").lowercase().let { name -> name.contains(artist) || artist.contains(name) } }
            ?: return null
        return match.optString("artworkUrl100").takeIf { it.isNotBlank() }?.replace("100x100", "1000x1000")
    }

    private fun deezer(track: Track): String? {
        val path = if (unknown(track.album)) "track" else "album"
        val body = get("https://api.deezer.com/search/$path?q=${encode(query(track))}&limit=5") ?: return null
        val data = JSONObject(body).optJSONArray("data") ?: return null
        val artist = track.artist.lowercase()
        val match = (0 until data.length()).map { data.getJSONObject(it) }
            .firstOrNull {
                val name = it.optJSONObject("artist")?.optString("name").orEmpty().lowercase()
                name.isNotEmpty() && (name.contains(artist) || artist.contains(name))
            } ?: return null
        val cover = if (path == "album") match else match.optJSONObject("album") ?: return null
        return cover.optString("cover_xl").takeIf { it.isNotBlank() }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun get(url: String): String? = request(url)?.toString(Charsets.UTF_8)

    private fun download(url: String): ByteArray? = request(url)

    private fun request(url: String): ByteArray? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 12000
            connection.setRequestProperty("User-Agent", "Lucen")
            return when (connection.responseCode) {
                200 -> connection.inputStream.use { it.readBytes() }
                404 -> null
                else -> throw IOException("HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val WEEK = 7L * 24 * 60 * 60 * 1000
    }
}

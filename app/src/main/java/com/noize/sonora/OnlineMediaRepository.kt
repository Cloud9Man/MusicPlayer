package com.noize.sonora

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

object OnlineMediaRepository {
    data class DownloadedLyrics(val track: Track, val text: String)
    data class FolderAbout(val subject: String, val summary: String, val pageUrl: String, val releaseDate: String = "")

    fun fetchFolderAbout(folderName: String, tracks: List<Track>): FolderAbout? {
        val subject = tracks.groupingBy { it.albumArtist.ifBlank { it.artist } }.eachCount().maxByOrNull { it.value }?.key
            ?.takeIf { it.isNotBlank() && it != "Unknown artist" } ?: folderName.substringAfterLast("/").ifBlank { folderName }
        val query = Uri.parse("https://en.wikipedia.org/w/api.php").buildUpon()
            .appendQueryParameter("action", "query").appendQueryParameter("generator", "search")
            .appendQueryParameter("gsrsearch", subject).appendQueryParameter("gsrnamespace", "0")
            .appendQueryParameter("gsrlimit", "1").appendQueryParameter("prop", "extracts|info")
            .appendQueryParameter("exintro", "1").appendQueryParameter("explaintext", "1")
            .appendQueryParameter("inprop", "url").appendQueryParameter("format", "json")
            .build().toString()
        val pages = JSONObject(requestText(query, "Sonora/0.1.0 (Android local music player)"))
            .optJSONObject("query")?.optJSONObject("pages") ?: return null
        val keys = pages.keys()
        val page = (if (keys.hasNext()) pages.optJSONObject(keys.next()) else null) ?: return null
        val summary = page.optString("extract").trim().take(900)
        val url = page.optString("fullurl")
        if (summary.isBlank()) return null
        val commonAlbum = tracks.groupingBy { it.album }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        val artist = tracks.firstOrNull { it.albumArtist == subject }?.albumArtist.orEmpty().ifBlank { subject }
        val releaseDate = runCatching {
            val musicBrainz = Uri.parse("https://musicbrainz.org/ws/2/release/").buildUpon()
                .appendQueryParameter("query", "artist:\"$artist\" AND release:\"$commonAlbum\"")
                .appendQueryParameter("fmt", "json").appendQueryParameter("limit", "3").build().toString()
            JSONObject(requestText(musicBrainz, "Sonora/0.1.0 (Android local music player)"))
                .optJSONArray("releases")?.let { releases -> (0 until releases.length()).map { releases.optJSONObject(it)?.optString("date").orEmpty() }.firstOrNull { it.isNotBlank() } }.orEmpty()
        }.getOrDefault("")
        return FolderAbout(subject, summary, url, releaseDate)
    }

    fun fetchLyrics(context: Context, track: Track, preferSynced: Boolean, force: Boolean = false, download: Boolean = true): DownloadedLyrics {
        if (!force && track.lyricsText.isNotBlank()) return DownloadedLyrics(track, track.lyricsText)
        val url = Uri.parse("https://lrclib.net/api/get").buildUpon()
            .appendQueryParameter("track_name", track.title)
            .appendQueryParameter("artist_name", track.artist)
            .appendQueryParameter("album_name", track.album)
            .apply { if (track.durationMs > 0) appendQueryParameter("duration", (track.durationMs / 1000).toString()) }
            .build().toString()
        val record = JSONObject(requestText(url, "Sonora/0.1.0 (Android local music player)"))
        val synced = record.optString("syncedLyrics").takeIf { it.isNotBlank() }
        val plain = record.optString("plainLyrics").takeIf { it.isNotBlank() }
        val chosen = (if (preferSynced) synced ?: plain else plain ?: synced)
            ?: throw IllegalStateException("No lyrics were available for this track")
        val isSynced = chosen == synced
        val path = if (download) {
            val folder = File(context.filesDir, "lyrics").apply { mkdirs() }
            File(folder, "${id(track.uri)}.${if (isSynced) "lrc" else "txt"}").apply { writeText(chosen, Charsets.UTF_8) }.absolutePath
        } else track.lyricsPath
        return DownloadedLyrics(track.copy(lyricsPath = path, lyricsText = chosen, syncedLyrics = isSynced), chosen)
    }

    fun downloadArtwork(context: Context, track: Track): Track {
        if (track.artworkPath.isNotBlank() && File(track.artworkPath).exists()) return track
        val query = Uri.parse("https://itunes.apple.com/search").buildUpon()
            .appendQueryParameter("term", "${track.artist} ${track.album}")
            .appendQueryParameter("entity", "album")
            .appendQueryParameter("limit", "8")
            .build().toString()
        val results = JSONObject(requestText(query, "Sonora/0.1.0 (Android local music player)")).optJSONArray("results")
            ?: throw IllegalStateException("No album artwork result was found")
        val candidates = (0 until results.length()).map { results.getJSONObject(it) }
        val match = candidates.firstOrNull {
            it.optString("artistName").equals(track.albumArtist, true) && it.optString("collectionName").equals(track.album, true)
        } ?: candidates.firstOrNull() ?: throw IllegalStateException("No album artwork result was found")
        val imageUrl = match.optString("artworkUrl100").replace("100x100bb", "600x600bb")
        val folder = File(context.filesDir, "artwork/albums").apply { mkdirs() }
        val image = File(folder, "${id(track.uri)}.jpg")
        image.writeBytes(requestBytes(imageUrl, "Sonora/0.1.0 (Android local music player)", 12 * 1024 * 1024))
        return track.copy(artworkPath = image.absolutePath)
    }

    fun downloadArtistImage(context: Context, track: Track): Track {
        if (track.artistImagePath.isNotBlank() && File(track.artistImagePath).exists()) return track
        val query = Uri.parse("https://en.wikipedia.org/w/api.php").buildUpon()
            .appendQueryParameter("action", "query")
            .appendQueryParameter("generator", "search")
            .appendQueryParameter("gsrsearch", track.albumArtist.ifBlank { track.artist })
            .appendQueryParameter("gsrnamespace", "0")
            .appendQueryParameter("gsrlimit", "1")
            .appendQueryParameter("prop", "pageimages")
            .appendQueryParameter("piprop", "thumbnail")
            .appendQueryParameter("pithumbsize", "800")
            .appendQueryParameter("format", "json")
            .build().toString()
        val response = JSONObject(requestText(query, "Sonora/0.1.0 (Android local music player)"))
        val pages = response.optJSONObject("query")?.optJSONObject("pages")
            ?: throw IllegalStateException("No artist image result was found")
        val keys = pages.keys()
        val page = if (keys.hasNext()) pages.optJSONObject(keys.next()) else null
        val imageUrl = page?.optJSONObject("thumbnail")?.optString("source")
            ?.takeIf { it.startsWith("https://") }
            ?: throw IllegalStateException("No public artist image was found")
        val folder = File(context.filesDir, "artwork/artists").apply { mkdirs() }
        val image = File(folder, "${id(track.albumArtist.ifBlank { track.artist })}.jpg")
        image.writeBytes(requestBytes(imageUrl, "Sonora/0.1.0 (Android local music player)", 12 * 1024 * 1024))
        return track.copy(artistImagePath = image.absolutePath)
    }

    private fun requestText(url: String, userAgent: String): String = String(requestBytes(url, userAgent), Charsets.UTF_8)

    private fun requestBytes(url: String, userAgent: String, maxBytes: Int = 2 * 1024 * 1024): ByteArray {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 20_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/json,image/*,*/*;q=0.8")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IllegalStateException("Online service returned HTTP $status")
            if (connection.contentLengthLong > maxBytes) throw IllegalStateException("Download is larger than the allowed limit")
            return connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxBytes) throw IllegalStateException("Download is larger than the allowed limit")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } finally { connection.disconnect() }
    }

    private fun id(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        .take(12).joinToString("") { "%02x".format(it) }
}

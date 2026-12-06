package com.noize.sonora

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

object OnlineMediaRepository {
    data class DownloadedLyrics(val track: Track, val text: String)
    data class FolderAbout(val subject: String, val summary: String, val pageUrl: String, val releaseDate: String = "")
    data class AlbumAbout(val title: String, val summary: String, val imagePath: String, val pageUrl: String)
    data class ArtistRelease(val title: String, val type: String, val year: String)
    data class ArtistAbout(val summary: String, val imagePath: String, val pageUrl: String, val releases: List<ArtistRelease>)
    private data class WikiArticle(val title: String, val summary: String, val pageUrl: String, val imageUrl: String)

    private val albumAboutCache = ConcurrentHashMap<String, AlbumAbout>()
    private val artistAboutCache = ConcurrentHashMap<String, ArtistAbout>()

    fun fetchAlbumAbout(context: Context, album: String, artist: String): AlbumAbout? {
        val key = "${artist.trim().lowercase()}|${album.trim().lowercase()}"
        albumAboutCache[key]?.let { return it }
        val article = fetchWikipediaArticle("$album $artist") ?: return null
        val imagePath = article.imageUrl.takeIf { it.startsWith("https://") }?.let { imageUrl ->
            runCatching { downloadEditorialImage(context, imageUrl, "album-$key") }.getOrDefault("")
        }.orEmpty()
        return AlbumAbout(article.title, article.summary, imagePath, article.pageUrl).also { albumAboutCache[key] = it }
    }

    fun fetchArtistAbout(context: Context, artist: String): ArtistAbout? {
        val key = artist.trim().lowercase()
        artistAboutCache[key]?.let { return it }
        val article = fetchWikipediaArticle(artist)
        val imagePath = article?.imageUrl?.takeIf { it.startsWith("https://") }?.let { imageUrl ->
            runCatching { downloadEditorialImage(context, imageUrl, "artist-$key") }.getOrDefault("")
        }.orEmpty()
        val releases = runCatching { fetchArtistReleases(artist) }.getOrDefault(emptyList())
        if (article == null && releases.isEmpty()) return null
        return ArtistAbout(article?.summary.orEmpty(), imagePath, article?.pageUrl.orEmpty(), releases)
            .also { artistAboutCache[key] = it }
    }

    private fun fetchWikipediaArticle(search: String): WikiArticle? {
        val url = Uri.parse("https://en.wikipedia.org/w/api.php").buildUpon()
            .appendQueryParameter("action", "query")
            .appendQueryParameter("generator", "search")
            .appendQueryParameter("gsrsearch", search)
            .appendQueryParameter("gsrnamespace", "0")
            .appendQueryParameter("gsrlimit", "1")
            .appendQueryParameter("prop", "extracts|info|pageimages")
            .appendQueryParameter("exintro", "1")
            .appendQueryParameter("explaintext", "1")
            .appendQueryParameter("inprop", "url")
            .appendQueryParameter("piprop", "thumbnail")
            .appendQueryParameter("pithumbsize", "900")
            .appendQueryParameter("format", "json")
            .build().toString()
        val pages = JSONObject(requestText(url, USER_AGENT)).optJSONObject("query")?.optJSONObject("pages") ?: return null
        val keys = pages.keys()
        val page = if (keys.hasNext()) pages.optJSONObject(keys.next()) else null
        val article = page ?: return null
        val summary = article.optString("extract").trim().take(1400)
        if (summary.isBlank()) return null
        return WikiArticle(
            title = article.optString("title"),
            summary = summary,
            pageUrl = article.optString("fullurl"),
            imageUrl = article.optJSONObject("thumbnail")?.optString("source").orEmpty()
        )
    }

    private fun fetchArtistReleases(artist: String): List<ArtistRelease> {
        val searchUrl = Uri.parse("https://musicbrainz.org/ws/2/artist/").buildUpon()
            .appendQueryParameter("query", "artist:\"$artist\"")
            .appendQueryParameter("fmt", "json")
            .appendQueryParameter("limit", "5")
            .build().toString()
        val matches = JSONObject(requestText(searchUrl, USER_AGENT)).optJSONArray("artists") ?: return emptyList()
        val artistEntry = (0 until matches.length()).mapNotNull(matches::optJSONObject)
            .maxByOrNull { it.optInt("score") } ?: return emptyList()
        val artistId = artistEntry.optString("id").takeIf { it.isNotBlank() } ?: return emptyList()
        val releaseUrl = Uri.parse("https://musicbrainz.org/ws/2/release-group/").buildUpon()
            .appendQueryParameter("artist", artistId)
            .appendQueryParameter("fmt", "json")
            .appendQueryParameter("limit", "100")
            .build().toString()
        val groups = JSONObject(requestText(releaseUrl, USER_AGENT)).optJSONArray("release-groups") ?: return emptyList()
        return (0 until groups.length()).mapNotNull { index ->
            val group = groups.optJSONObject(index) ?: return@mapNotNull null
            val primaryType = group.optString("primary-type")
            val secondaryTypes = group.optJSONArray("secondary-types")
            val isEp = secondaryTypes != null && (0 until secondaryTypes.length()).any { secondaryTypes.optString(it).equals("EP", true) }
            val type = when {
                isEp -> "EP"
                primaryType.equals("single", true) -> "Single"
                primaryType.equals("album", true) -> "Album"
                else -> return@mapNotNull null
            }
            ArtistRelease(group.optString("title"), type, group.optString("first-release-date").take(4))
        }
    }

    private fun downloadEditorialImage(context: Context, imageUrl: String, key: String): String {
        val folder = File(context.filesDir, "artwork/editorial").apply { mkdirs() }
        val file = File(folder, "${id(key)}.img")
        if (!file.exists() || file.length() == 0L) file.writeBytes(requestBytes(imageUrl, USER_AGENT, 12 * 1024 * 1024))
        return file.absolutePath
    }

    private const val USER_AGENT = "Sonora/0.1.0 (Android local music player)"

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

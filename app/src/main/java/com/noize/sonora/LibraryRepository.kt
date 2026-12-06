package com.noize.sonora

import android.content.Context
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.media.MediaFormat
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.io.File
import java.security.MessageDigest

data class Track(
    val uri: String,
    val title: String,
    val artist: String,
    val albumArtist: String,
    val album: String,
    val folder: String,
    val durationMs: Long,
    val year: String = "",
    val rootUri: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val sampleRateHz: Int = 0,
    val channelCount: Int = 0,
    val bitDepth: Int = 0,
    val artworkPath: String = "",
    val artistImagePath: String = "",
    val lyricsPath: String = "",
    val lyricsText: String = "",
    val syncedLyrics: Boolean = false,
    val trackNumber: String = "",
    val discNumber: String = "",
    val genre: String = "",
    val composer: String = "",
    val comment: String = "",
    val fileSizeBytes: Long = 0,
    val tagsEdited: Boolean = false,
    val fileModifiedMs: Long = 0
) {
    fun toJson() = JSONObject().apply {
        put("uri", uri); put("title", title); put("artist", artist); put("albumArtist", albumArtist)
        put("album", album); put("folder", folder); put("durationMs", durationMs); put("year", year)
        put("rootUri", rootUri); put("codec", codec); put("bitrate", bitrate); put("sampleRateHz", sampleRateHz)
        put("channelCount", channelCount); put("bitDepth", bitDepth); put("artworkPath", artworkPath)
        put("artistImagePath", artistImagePath); put("lyricsPath", lyricsPath); put("lyricsText", lyricsText); put("syncedLyrics", syncedLyrics)
        put("trackNumber", trackNumber); put("discNumber", discNumber); put("genre", genre); put("composer", composer); put("comment", comment)
        put("fileSizeBytes", fileSizeBytes); put("tagsEdited", tagsEdited); put("fileModifiedMs", fileModifiedMs)
    }
    companion object {
        fun fromJson(o: JSONObject) = Track(
            o.optString("uri"), o.optString("title", "Unknown title"), o.optString("artist", "Unknown artist"),
            o.optString("albumArtist", o.optString("artist", "Unknown artist")), o.optString("album", "Unknown album"),
            o.optString("folder", "Music"), o.optLong("durationMs"), o.optString("year"),
            o.optString("rootUri"), o.optString("codec"), o.optInt("bitrate"), o.optInt("sampleRateHz"),
            o.optInt("channelCount"), o.optInt("bitDepth"), o.optString("artworkPath"), o.optString("artistImagePath"),
            o.optString("lyricsPath"), o.optString("lyricsText"), o.optBoolean("syncedLyrics", false),
            o.optString("trackNumber"), o.optString("discNumber"), o.optString("genre"), o.optString("composer"), o.optString("comment"),
            o.optLong("fileSizeBytes"), o.optBoolean("tagsEdited", false), o.optLong("fileModifiedMs")
        )
    }
}

private data class FastDocument(
    val uri: Uri, val id: String, val name: String, val mimeType: String,
    val isDirectory: Boolean, val sizeBytes: Long, val modifiedMs: Long
)

object LibraryRepository {
    private const val PREFS = "sonora_library"
    private const val TRACKS = "tracks_json"
    private const val ROOTS = "roots_json"
    private const val PLAYLISTS = "playlists_json"
    private val extensions = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "aiff", "aif", "alac", "ape", "wv", "dsf", "dff")

    fun load(context: Context): List<Track> = runCatching {
        val data = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TRACKS, "[]") ?: "[]"
        val array = JSONArray(data)
        List(array.length()) { Track.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun roots(context: Context): List<String> = runCatching {
        val array = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ROOTS, "[]") ?: "[]")
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())

    fun enrichAudioInfo(context: Context, track: Track): Track {
        val info = readAudioInfo(context, Uri.parse(track.uri))
        return track.copy(
            codec = info.codec.ifBlank { track.codec }, bitrate = info.bitrate.takeIf { it > 0 } ?: track.bitrate,
            sampleRateHz = info.sampleRate.takeIf { it > 0 } ?: track.sampleRateHz,
            channelCount = info.channels.takeIf { it > 0 } ?: track.channelCount,
            bitDepth = info.bitDepth.takeIf { it > 0 } ?: track.bitDepth
        )
    }

    data class ScanProgress(val visited: Int, val discoveredAudio: Int, val folder: String)

    fun scan(
        context: Context, uri: Uri, includeSubfolders: Boolean = true, autoIncludeLrc: Boolean = true,
        applyLocalArtwork: Boolean = true,
        extractArtistFromTitle: Boolean = false, artistDelimiters: String = " — | - | –",
        minimumDurationSeconds: Int = 0, maximumDurationSeconds: Int = 0,
        minimumFileSizeBytes: Long = 0, maximumFileSizeBytes: Long = 0,
        onProgress: (ScanProgress) -> Unit = {}
    ): Pair<List<Track>, Int> {
        val root = DocumentFile.fromTreeUri(context, uri) ?: return load(context) to 0
        val rootDocumentId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return load(context) to 0
        val found = LinkedHashMap<String, Track>()
        val cachedAtStart = load(context)
        val cachedByUri = cachedAtStart.associateBy { it.uri }
        val retriever = MediaMetadataRetriever()
        val albumArtworkCache = mutableMapOf<String, String>()
        val artistArtworkCache = mutableMapOf<String, String>()
        var visited = 0
        var discoveredAudio = 0
        fun walk(folderId: String, crumbs: List<String>, inheritedImages: List<FastDocument>) {
            val children = listDocumentChildren(context, uri, folderId)
            val lyricsByStem = if (autoIncludeLrc) children.filter { it.name.endsWith(".lrc", true) }
                .associateBy { it.name.substringBeforeLast('.', "").lowercase(Locale.ROOT) } else emptyMap()
            val folderImages = children.filter { it.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("jpg", "jpeg", "png", "webp", "avif") }
            val localImages = inheritedImages + folderImages
            children.forEach { file ->
                visited++
                if (visited == 1 || visited % 20 == 0) onProgress(ScanProgress(visited, discoveredAudio, crumbs.joinToString(" / ").ifBlank { "Music" }))
                if (includeSubfolders && file.isDirectory) {
                    walk(file.id, crumbs + file.name, localImages)
                } else {
                    val extension = file.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    val audio = file.mimeType.startsWith("audio/") || extension in extensions
                    if (audio) {
                        discoveredAudio++
                        if (discoveredAudio == 1 || discoveredAudio % 10 == 0) onProgress(ScanProgress(visited, discoveredAudio, crumbs.joinToString(" / ").ifBlank { "Music" }))
                        val fileUri = file.uri.toString()
                        val previous = cachedByUri[fileUri]
                        if (!extractArtistFromTitle && autoIncludeLrc && applyLocalArtwork && previous != null && previous.rootUri == uri.toString() &&
                            file.modifiedMs > 0 && previous.fileModifiedMs == file.modifiedMs && previous.fileSizeBytes == file.sizeBytes &&
                            previous.folder == crumbs.joinToString(" / ").ifBlank { "Music" }) {
                            val withinDuration = previous.durationMs / 1000 >= minimumDurationSeconds && (maximumDurationSeconds <= 0 || previous.durationMs / 1000 <= maximumDurationSeconds)
                            val withinSize = file.sizeBytes >= minimumFileSizeBytes && (maximumFileSizeBytes <= 0 || file.sizeBytes <= maximumFileSizeBytes)
                            if (withinDuration && withinSize) found[fileUri] = previous
                            return@forEach
                        }
                        val titleFallback = file.name.substringBeforeLast('.').takeIf { it.isNotBlank() } ?: "Unknown title"
                        val metadata = runCatching {
                            retriever.setDataSource(context, file.uri)
                            var title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf(String::isNotBlank) ?: titleFallback
                            var artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf(String::isNotBlank) ?: "Unknown artist"
                            var albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.takeIf(String::isNotBlank) ?: artist
                            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf(String::isNotBlank) ?: "Unknown album"
                            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                            val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR).orEmpty()
                            val trackNumber = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER).orEmpty()
                            val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE).orEmpty()
                            val composer = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER).orEmpty()
                            val metadataBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
                            if (extractArtistFromTitle && artist == "Unknown artist") {
                                val parsed = splitArtistFromTitle(title, artistDelimiters)
                                if (parsed != null) { artist = parsed.first; title = parsed.second; if (albumArtist == "Unknown artist") albumArtist = artist }
                            }
                            val fileSize = file.sizeBytes.coerceAtLeast(0L)
                            val minimumBytes = minimumFileSizeBytes
                            val maximumBytes = maximumFileSizeBytes
                            if (duration / 1000 < minimumDurationSeconds || (maximumDurationSeconds > 0 && duration / 1000 > maximumDurationSeconds)) throw FilteredTrackException()
                            if (fileSize < minimumBytes || (maximumBytes > 0 && fileSize > maximumBytes)) throw FilteredTrackException()
                            val lrc = lyricsByStem[titleFallback.lowercase(Locale.ROOT)]
                            val localLyrics = if (lrc != null) runCatching { context.contentResolver.openInputStream(lrc.uri)?.bufferedReader()?.use { it.readText() }.orEmpty() }.getOrDefault("") else ""
                            val albumKey = "${crumbs.joinToString("/")}|${albumArtist.lowercase(Locale.ROOT)}|${album.lowercase(Locale.ROOT)}"
                            val artworkPath = if (applyLocalArtwork) albumArtworkCache.getOrPut(albumKey) {
                                val embedded = runCatching { retriever.embeddedPicture }.getOrNull()
                                if (embedded != null) storeScannedImage(context, embedded, "albums", albumKey)
                                else findAndStoreLocalImage(context, folderImages, album, "albums", albumKey)
                            } else ""
                            val artistKey = "${crumbs.firstOrNull().orEmpty()}|${albumArtist.lowercase(Locale.ROOT)}"
                            val artistImagePath = if (applyLocalArtwork) artistArtworkCache.getOrPut(artistKey) {
                                findAndStoreLocalImage(context, localImages, albumArtist, "artists", artistKey, artistImage = true)
                            } else ""
                            Track(file.uri.toString(), title, artist, albumArtist, album, crumbs.joinToString(" / ").ifBlank { "Music" }, duration, year,
                                rootUri = uri.toString(), codec = file.mimeType.takeIf { it.startsWith("audio/") } ?: extension.uppercase(Locale.ROOT), bitrate = metadataBitrate,
                                artworkPath = artworkPath, artistImagePath = artistImagePath,
                                lyricsPath = lrc?.uri?.toString().orEmpty(), lyricsText = localLyrics,
                                syncedLyrics = lrc != null, trackNumber = trackNumber, genre = genre, composer = composer, fileSizeBytes = fileSize, fileModifiedMs = file.modifiedMs)
                        }.getOrElse {
                            if (it is FilteredTrackException) return@forEach
                            Track(file.uri.toString(), titleFallback, "Unknown artist", "Unknown artist", "Unknown album", crumbs.joinToString(" / ").ifBlank { "Music" }, 0L, rootUri = uri.toString())
                        }
                        found[metadata.uri] = metadata
                    }
                }
            }
        }
        walk(rootDocumentId, listOfNotNull(root.name), emptyList())
        onProgress(ScanProgress(visited, discoveredAudio, "Saving library"))
        runCatching { retriever.release() }

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = cachedAtStart
        val preserved = found.values.map { fresh ->
            val old = existing.firstOrNull { it.uri == fresh.uri }
            if (old == null) fresh else fresh.copy(
                title = if (old.tagsEdited) old.title else fresh.title,
                artist = if (old.tagsEdited) old.artist else fresh.artist,
                albumArtist = if (old.tagsEdited) old.albumArtist else fresh.albumArtist,
                album = if (old.tagsEdited) old.album else fresh.album,
                year = if (old.tagsEdited) old.year else fresh.year,
                trackNumber = if (old.tagsEdited) old.trackNumber else fresh.trackNumber,
                discNumber = if (old.tagsEdited) old.discNumber else fresh.discNumber,
                genre = if (old.tagsEdited) old.genre else fresh.genre,
                composer = if (old.tagsEdited) old.composer else fresh.composer,
                comment = if (old.tagsEdited) old.comment else fresh.comment,
                tagsEdited = old.tagsEdited,
                artworkPath = old.artworkPath.ifBlank { fresh.artworkPath }, artistImagePath = old.artistImagePath.ifBlank { fresh.artistImagePath },
                lyricsPath = old.lyricsPath.ifBlank { fresh.lyricsPath }, lyricsText = old.lyricsText.ifBlank { fresh.lyricsText },
                syncedLyrics = if (old.lyricsText.isNotBlank()) old.syncedLyrics else fresh.syncedLyrics)
        }
        val combined = (existing.filterNot { old -> found.containsKey(old.uri) } + preserved)
            .distinctBy { it.uri }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        val oldRoots = JSONArray(prefs.getString(ROOTS, "[]") ?: "[]")
        val roots = (0 until oldRoots.length()).map { oldRoots.getString(it) }.toMutableSet().apply { add(uri.toString()) }
        prefs.edit()
            .putString(TRACKS, JSONArray(combined.map(Track::toJson)).toString())
            .putString(ROOTS, JSONArray(roots.toList()).toString())
            .apply()
        return combined to found.size
    }

    fun playlists(context: Context): Map<String, List<String>> = runCatching {
        val o = JSONObject(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PLAYLISTS, "{}") ?: "{}")
        buildMap { val keys = o.keys(); while (keys.hasNext()) { val key = keys.next(); val a = o.optJSONArray(key) ?: JSONArray(); put(key, List(a.length()) { a.getString(it) }) } }
    }.getOrDefault(emptyMap())

    fun savePlaylists(context: Context, value: Map<String, List<String>>) {
        val o = JSONObject().apply { value.forEach { (name, ids) -> put(name, JSONArray(ids)) } }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PLAYLISTS, o.toString()).apply()
    }

    fun updateTrack(context: Context, track: Track) {
        val tracks = load(context).map {
            when {
                it.uri == track.uri -> track
                track.artistImagePath.isNotBlank() && it.albumArtist.equals(track.albumArtist, ignoreCase = true) -> it.copy(artistImagePath = track.artistImagePath)
                else -> it
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(TRACKS, JSONArray(tracks.map(Track::toJson)).toString()).apply()
    }

    fun deleteAllPlaylists(context: Context) = savePlaylists(context, emptyMap())

    fun clearTracks(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(TRACKS, "[]").apply()
    }

    fun queueHistory(context: Context): List<String> = runCatching {
        val json = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("queue_history", "[]") ?: "[]")
        List(json.length()) { json.getString(it) }
    }.getOrDefault(emptyList())

    fun recordQueueHistory(context: Context, uri: String) {
        if (uri.isBlank()) return
        val updated = (listOf(uri) + queueHistory(context).filterNot { it == uri }).take(100)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("queue_history", JSONArray(updated).toString()).apply()
    }

    fun clearQueueHistory(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("queue_history", "[]").apply()
    }

    fun forgetRoot(context: Context, rootUri: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val remaining = load(context).filterNot { it.rootUri == rootUri }
        val roots = roots(context).filterNot { it == rootUri }
        prefs.edit().putString(TRACKS, JSONArray(remaining.map(Track::toJson)).toString()).putString(ROOTS, JSONArray(roots).toString()).apply()
    }

    fun favorites(context: Context): Set<String> = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getStringSet("favorites", emptySet())?.toSet() ?: emptySet()

    fun saveFavorites(context: Context, value: Set<String>) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit().putStringSet("favorites", value.toSet()).apply()
}

private class FilteredTrackException : RuntimeException()

private fun listDocumentChildren(context: Context, treeUri: Uri, parentDocumentId: String): List<FastDocument> = runCatching {
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
    val columns = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )
    context.contentResolver.query(childrenUri, columns, null, null, null)?.use { cursor ->
        val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
        val sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
        val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
        buildList {
            while (cursor.moveToNext()) {
                val id = cursor.getString(idIndex)
                val mime = if (mimeIndex >= 0) cursor.getString(mimeIndex).orEmpty() else ""
                add(FastDocument(
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id), id = id,
                    name = if (nameIndex >= 0) cursor.getString(nameIndex).orEmpty() else "",
                    mimeType = mime, isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                    sizeBytes = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else 0L,
                    modifiedMs = if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) cursor.getLong(modifiedIndex) else 0L
                ))
            }
        }
    } ?: emptyList()
}.getOrDefault(emptyList())

private fun findAndStoreLocalImage(context: Context, images: List<FastDocument>, subject: String, kind: String, key: String, artistImage: Boolean = false): String {
    val normalized = subject.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
    if (normalized.isBlank()) return ""
    val named = images.firstOrNull { image ->
        val stem = image.name.substringBeforeLast('.', "").lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
        if (artistImage) stem == normalized || stem.contains(normalized) || stem in setOf("artist", "band", "artist image", "band image")
        else stem == normalized || stem in setOf("cover", "folder", "front", "album art", "cover art")
    }
    val candidate = named ?: images.singleOrNull()
    val bytes = candidate?.let { file -> runCatching { context.contentResolver.openInputStream(file.uri)?.use { it.readBytes() } }.getOrNull() } ?: return ""
    return storeScannedImage(context, bytes, kind, key)
}

private fun storeScannedImage(context: Context, bytes: ByteArray, kind: String, key: String): String {
    if (bytes.isEmpty() || bytes.size > 20 * 1024 * 1024) return ""
    val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    val folder = File(context.filesDir, "artwork/$kind").apply { mkdirs() }
    val file = File(folder, "$digest.img")
    return runCatching { file.writeBytes(bytes); file.absolutePath }.getOrDefault("")
}

private fun splitArtistFromTitle(title: String, rawDelimiters: String): Pair<String, String>? {
    val delimiters = rawDelimiters.split('|').map(String::trim).filter(String::isNotEmpty).sortedByDescending(String::length)
    val match = delimiters.mapNotNull { delimiter ->
        val index = title.indexOf(delimiter)
        if (index > 0 && index + delimiter.length < title.length) Triple(index, delimiter, title) else null
    }.minByOrNull { it.first } ?: return null
    return title.substring(0, match.first).trim() to title.substring(match.first + match.second.length).trim()
}

private fun removeLeadingArticle(value: String): String = value.replace(Regex("(?i)^(the|a|an)\\s+"), "").trim()

private data class AudioInfo(val codec: String = "", val bitrate: Int = 0, val sampleRate: Int = 0, val channels: Int = 0, val bitDepth: Int = 0)

private fun readAudioInfo(context: Context, uri: Uri): AudioInfo = runCatching {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
        val format = (0 until extractor.trackCount).map(extractor::getTrackFormat)
            .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ?: return@runCatching AudioInfo()
        val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) format.getInteger(MediaFormat.KEY_PCM_ENCODING) else 0
        AudioInfo(
            codec = format.getString(MediaFormat.KEY_MIME).orEmpty(),
            bitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) format.getInteger(MediaFormat.KEY_BIT_RATE) else 0,
            sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0,
            channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0,
            bitDepth = when (encoding) { 2 -> 16; 3 -> 8; 4 -> 32; else -> 0 }
        )
    } finally { extractor.release() }
}.getOrDefault(AudioInfo())

fun Track.artistForTab(settings: PlayerSettings): String {
    val value = if (settings.mainArtistsOnly) albumArtist else artist
    return if (settings.removeLeadingArticles) removeLeadingArticle(value) else value
}
fun Track.durationLabel(): String {
    val seconds = durationMs / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

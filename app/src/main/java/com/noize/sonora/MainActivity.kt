package com.noize.sonora

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executors
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    private val playerState = mutableStateOf<MediaController?>(null)
    private val tracksState = mutableStateOf<List<Track>>(emptyList())
    private val scanState = mutableStateOf("Choose a music folder to scan your library.")
    private val scanInProgressState = mutableStateOf(false)
    private val playbackMessageState = mutableStateOf("")
    private val scanExecutor = Executors.newSingleThreadExecutor()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var pendingPlayback: Pair<List<Track>, Int>? = null
    private var controllerErrorListener: Player.Listener? = null

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scanFolder(uri)
    }
    private val exportBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching { contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(SonoraBackup.export(this)) } ?: error("Could not write backup") }
            .onFailure { playbackMessageState.value = "Backup export failed: ${it.message}" }
    }
    private val importBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Could not read backup")
            SonoraBackup.import(this, raw)
        }
            .onSuccess { recreate() }
            .onFailure { playbackMessageState.value = "Backup import failed: ${it.message}" }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        tracksState.value = LibraryRepository.load(this)
        if (LibraryRepository.roots(this).isNotEmpty()) scanState.value = "${tracksState.value.size} tracks in your library"
        val savedSettings = SettingsStore.load(this)
        AppIdentity.apply(this, savedSettings.appIdentity)
        DspEngine.update(savedSettings)
        setContent {
            SonoraApp(
                tracks = tracksState.value,
                scanStatus = scanState.value,
                scanInProgress = scanInProgressState.value,
                playbackMessage = playbackMessageState.value,
                player = playerState.value,
                onChooseFolder = { folderPicker.launch(null) },
                onRescanFolder = { value -> scanFolder(Uri.parse(value)) },
                onForgetFolder = { value ->
                    LibraryRepository.forgetRoot(this, value)
                    tracksState.value = LibraryRepository.load(this)
                    scanState.value = "Folder removed · ${tracksState.value.size} tracks remain"
                },
                onRescanAll = { LibraryRepository.roots(this).forEach { scanFolder(Uri.parse(it)) } },
                onRebuildLibrary = {
                    LibraryRepository.clearTracks(this)
                    tracksState.value = emptyList()
                    LibraryRepository.roots(this).forEach { scanFolder(Uri.parse(it)) }
                },
                onExportData = { exportBackup.launch("sonora-backup.json") },
                onImportData = { importBackup.launch(arrayOf("application/json", "text/plain")) },
                onRescanLyrics = { rescanLyrics() },
                onPlay = { queue, index -> playQueue(playerState.value, queue, index) },
                onDismissPlaybackMessage = { playbackMessageState.value = "" },
                onShare = { track -> shareTrack(track) },
                onTrackUpdated = { track ->
                    LibraryRepository.updateTrack(this, track)
                    tracksState.value = tracksState.value.map { if (it.uri == track.uri) track else it }
                }
            )
        }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, android.content.ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching { future.get() }.onSuccess { controller ->
                playerState.value = controller
                if (SettingsStore.load(this).persistentShuffle) controller.shuffleModeEnabled = true
                pendingPlayback?.let { (queue, index) -> pendingPlayback = null; playQueue(controller, queue, index) }
                controllerErrorListener = object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Log.e("SonoraPlayback", "Player failure ${error.errorCodeName} (${error.errorCode})", error)
                        val detail = generateSequence(error as Throwable?) { it.cause }
                            .mapNotNull { it.message?.trim()?.takeIf(String::isNotEmpty) }
                            .firstOrNull { !it.equals("Unexpected runtime error", ignoreCase = true) }
                        playbackMessageState.value = "Can't play this file: ${detail ?: error.errorCodeName}"
                    }
                    override fun onPlayerErrorChanged(error: PlaybackException?) {
                        if (error == null) playbackMessageState.value = ""
                    }
                }.also(controller::addListener)
            }.onFailure { playbackMessageState.value = "Player connection failed: ${it.message ?: "unknown error"}" }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        controllerErrorListener?.let { playerState.value?.removeListener(it) }
        controllerErrorListener = null
        playerState.value = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }

    private fun scanFolder(uri: Uri) {
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val settings = SettingsStore.load(this)
        scanInProgressState.value = true
        scanState.value = if (settings.scanSubfolders) "Scanning this folder and subfolders…" else "Scanning this folder…"
        scanExecutor.execute {
            runCatching {
                LibraryRepository.scan(
                    this, uri, includeSubfolders = settings.scanSubfolders, autoIncludeLrc = settings.autoIncludeLrc, applyLocalArtwork = settings.autoApplyLocalArtwork,
                    extractArtistFromTitle = settings.extractArtistFromTitle, artistDelimiters = settings.artistDelimiters,
                    minimumDurationSeconds = settings.minimumDurationSeconds,
                    maximumDurationSeconds = settings.maximumDurationSeconds, minimumFileSizeBytes = settings.minimumFileSizeBytes,
                    maximumFileSizeBytes = settings.maximumFileSizeBytes
                ) { progress ->
                    runOnUiThread {
                        scanState.value = "Scanning · ${progress.visited} entries · ${progress.discoveredAudio} audio files · ${progress.folder}"
                    }
                }
            }
                .onSuccess { (tracks, added) -> runOnUiThread {
                    tracksState.value = tracks
                    scanInProgressState.value = false
                    scanState.value = "Found $added audio files · ${tracks.size} total tracks"
                } }
                .onFailure { error -> runOnUiThread { scanInProgressState.value = false; scanState.value = "Scan failed: ${error.message ?: "folder could not be read"}" } }
        }
    }

    private fun playQueue(player: Player?, tracks: List<Track>, index: Int) {
        if (tracks.isEmpty()) { playbackMessageState.value = "There are no playable tracks in this selection."; return }
        if (player == null) { pendingPlayback = tracks to index; playbackMessageState.value = "Connecting to the player…"; return }
        val settings = SettingsStore.load(this)
        if (!settings.allowSpeakerPlayback && !hasExternalAudioOutput()) {
            playbackMessageState.value = "Connect headphones or a DAC, or enable phone speaker playback in Settings → Audio."
            return
        }
        val items = tracks.map { track ->
            MediaItem.Builder()
                .setMediaId(track.uri)
                .setUri(Uri.parse(track.uri))
                .setMediaMetadata(
                    MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist)
                        .setAlbumTitle(track.album).setDisplayTitle(track.title).build()
                ).build()
        }
        runCatching {
            player.setMediaItems(items, index.coerceIn(0, items.lastIndex), 0L)
            player.prepare()
            player.play()
        }.onSuccess { playbackMessageState.value = "" }
            .onFailure {
                Log.e("SonoraPlayback", "Failed to queue selected media", it)
                playbackMessageState.value = "Can't start playback: ${it.message ?: "check file access and format support"}"
            }
    }

    private fun rescanLyrics() {
        val settings = SettingsStore.load(this)
        if (settings.lyricsProvider != "LRCLIB") {
            playbackMessageState.value = "Select LRCLIB as the lyrics provider to scan online."
            return
        }
        scanInProgressState.value = true
        scanState.value = "Checking library for missing lyrics…"
        scanExecutor.execute {
            val tracks = LibraryRepository.load(this)
            var updated = 0
            tracks.forEachIndexed { index, track ->
                runOnUiThread { scanState.value = "Lyrics · ${index + 1} of ${tracks.size} · ${track.title}" }
                if (track.lyricsText.isBlank()) {
                    runCatching {
                        OnlineMediaRepository.fetchLyrics(this, track, settings.preferSyncedLyrics, download = settings.autoDownloadLyrics || settings.autoMakeLrcFromDb).track
                    }.onSuccess { LibraryRepository.updateTrack(this, it); updated++ }
                }
            }
            runOnUiThread {
                tracksState.value = LibraryRepository.load(this)
                scanInProgressState.value = false
                scanState.value = "Lyrics scan complete · found $updated missing lyric files"
            }
        }
    }

    private fun hasExternalAudioOutput(): Boolean {
        val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val externalTypes = setOf(
            android.media.AudioDeviceInfo.TYPE_USB_DEVICE, android.media.AudioDeviceInfo.TYPE_USB_HEADSET,
            android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET
        )
        return audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any { it.type in externalTypes }
    }

    private fun shareTrack(track: Track) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "${track.title} — ${track.artist}\nShared from Sonora")
        }
        startActivity(Intent.createChooser(intent, "Share track"))
    }

    override fun onDestroy() {
        scanExecutor.shutdown()
        super.onDestroy()
    }
}

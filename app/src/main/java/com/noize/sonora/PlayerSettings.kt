package com.noize.sonora

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow

data class PlayerSettings(
    val accent: Long = 0xFF5269D8,
    val themePreset: String = "Pixel",
    val themeMode: String = "System",
    val animationStyle: String = "Material 3",
    val progressStyle: String = "Material 3",
    val dynamicColor: Boolean = true,
    val darkTheme: Boolean = false,
    val textScale: Float = 1f,
    val cornerRadiusDp: Int = 24,
    val showNavigationLabels: Boolean = true,
    val compactLibrary: Boolean = false,
    val mainArtistsOnly: Boolean = true,
    val showTechnicalDetails: Boolean = true,
    val showFilePath: Boolean = true,
    val scanSubfolders: Boolean = true,
    val normalizeAudio: Boolean = false,
    val castEnabled: Boolean = false,
    val listeningPartyEnabled: Boolean = false,
    val crossfadeMs: Int = 0,
    val persistentShuffle: Boolean = false,
    val showQueueHistory: Boolean = true,
    val keepPlayingInBackground: Boolean = true,
    val allowSpeakerPlayback: Boolean = true,
    val appIdentity: String = "Music",
    val peakMeterStyle: String = "Off",
    val navigationStyle: String = "Material 3",
    val defaultTab: String = "Home",
    val immersiveLyrics: Boolean = false,
    val immersiveLyricsTimeoutMs: Int = 4000,
    val appLanguage: String = "System",
    val frostedGlass: Boolean = false,
    val scrollbarStyle: String = "Auto",
    val followNowPlaying: Boolean = false,
    val spinArtworkAsVinyl: Boolean = false,
    val hapticsEnabled: Boolean = false,
    val folderTabEnabled: Boolean = true,
    val artistTabEnabled: Boolean = true,
    val albumTabEnabled: Boolean = true,
    val playlistTabEnabled: Boolean = true,
    val musicInfoTabEnabled: Boolean = false,
    val extractArtistFromTitle: Boolean = false,
    val artistDelimiters: String = " — | - | –",
    val removeLeadingArticles: Boolean = false,
    val minimumDurationSeconds: Int = 0,
    val maximumDurationSeconds: Int = 0,
    val minimumFileSizeBytes: Long = 0,
    val maximumFileSizeBytes: Long = 0,
    val autoIncludeLrc: Boolean = true,
    val autoMakeLrcFromDb: Boolean = false,
    val lyricsProvider: String = "LRCLIB",
    val lastFmEnabled: Boolean = false,
    val lastFmUsername: String = "",
    val lastFmApiKey: String = "",
    val eqFrequenciesHz: List<Float> = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f),
    val eqBandQ: List<Float> = List(10) { 1f },
    val eqBandTypes: List<String> = List(10) { "Bell" },
    val navigationTabs: List<String> = listOf("Home", "Library", "EQ", "Theme", "Settings"),
    val reduceMotion: Boolean = false,
    val parallax: Boolean = false,
    val blurArtwork: Boolean = false,
    val directOutput: Boolean = false,
    val eqEnabled: Boolean = false,
    val limiter: Boolean = false,
    val mono: Boolean = false,
    val invertPhase: Boolean = false,
    val preampDb: Float = 0f,
    val bassBoostDb: Float = 0f,
    val balance: Float = 0f,
    val stereoWidth: Float = 1f,
    val fadeInMs: Int = 0,
    val fadeOutMs: Int = 0,
    val pauseFadeMs: Int = 0,
    val fadeCurve: String = "Smooth",
    val outputVolume: Float = 1f,
    val eq: List<Float> = List(10) { 0f },
    val eqPreset: String = "Flat",
    val autoDownloadArtwork: Boolean = false,
    val autoDownloadArtistImage: Boolean = false,
    val autoApplyLocalArtwork: Boolean = true,
    val autoFetchLyrics: Boolean = false,
    val autoDownloadLyrics: Boolean = false,
    val preferSyncedLyrics: Boolean = true,
    val discordPresenceEnabled: Boolean = false,
    val discordApplicationId: String = "",
    val discordShowTrack: Boolean = true,
    val discordShowArtist: Boolean = true,
    val discordShowAlbum: Boolean = false,
    val discordShowArtwork: Boolean = true,
    val discordShowElapsed: Boolean = false,
    val discordPrivateMode: Boolean = false,
    val lyricsFontScale: Float = 1f
)

object SettingsStore {
    private const val FILE = "sonora_settings"
    private const val KEY = "settings_json"

    fun load(context: Context): PlayerSettings {
        val raw = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null) ?: return PlayerSettings()
        return runCatching {
            val o = JSONObject(raw)
            val bands = o.optJSONArray("eq") ?: JSONArray()
            val storedFrequencies = o.optJSONArray("eqFrequenciesHz")
            val bandCount = maxOf(10, bands.length(), storedFrequencies?.length() ?: 0).coerceAtMost(64)
            val defaultFrequencies = PlayerSettings().eqFrequenciesHz
            val qArray = o.optJSONArray("eqBandQ")
            val typeArray = o.optJSONArray("eqBandTypes")
            PlayerSettings(
                accent = o.optLong("accent", 0xFF5269D8), themePreset = o.optString("themePreset", "Pixel"),
                themeMode = o.optString("themeMode", "System"), dynamicColor = o.optBoolean("dynamicColor", true),
                animationStyle = o.optString("animationStyle", "Material 3").takeIf { it in setOf("Material 3", "Fluid", "Spring", "Fade", "Playful", "Off") } ?: "Material 3",
                progressStyle = o.optString("progressStyle", "Material 3").takeIf { it in setOf("Material 3", "Theme", "Fire", "Bubble wand", "Vinyl groove") } ?: "Material 3",
                darkTheme = o.optBoolean("darkTheme", false), textScale = o.optDouble("textScale", 1.0).toFloat(),
                cornerRadiusDp = o.optInt("cornerRadiusDp", 24).coerceIn(8, 32), showNavigationLabels = o.optBoolean("showNavigationLabels", true),
                compactLibrary = o.optBoolean("compactLibrary", false), mainArtistsOnly = o.optBoolean("mainArtistsOnly", true),
                showTechnicalDetails = o.optBoolean("showTechnicalDetails", true), showFilePath = o.optBoolean("showFilePath", true),
                scanSubfolders = o.optBoolean("scanSubfolders", true), normalizeAudio = o.optBoolean("normalizeAudio", false),
                castEnabled = o.optBoolean("castEnabled", false), listeningPartyEnabled = o.optBoolean("listeningPartyEnabled", false),
                crossfadeMs = o.optInt("crossfadeMs", 0), persistentShuffle = o.optBoolean("persistentShuffle", false),
                showQueueHistory = o.optBoolean("showQueueHistory", true), keepPlayingInBackground = o.optBoolean("keepPlayingInBackground", true),
                allowSpeakerPlayback = o.optBoolean("allowSpeakerPlayback", true), appIdentity = o.optString("appIdentity", "Music"),
                peakMeterStyle = o.optString("peakMeterStyle", "Off"), navigationStyle = o.optString("navigationStyle", "Material 3"),
                defaultTab = o.optString("defaultTab", "Home"), immersiveLyrics = o.optBoolean("immersiveLyrics", false),
                immersiveLyricsTimeoutMs = o.optInt("immersiveLyricsTimeoutMs", 4000).coerceIn(1000, 30000),
                appLanguage = o.optString("appLanguage", "System"), frostedGlass = o.optBoolean("frostedGlass", false),
                scrollbarStyle = o.optString("scrollbarStyle", "Auto"), followNowPlaying = o.optBoolean("followNowPlaying", false),
                spinArtworkAsVinyl = o.optBoolean("spinArtworkAsVinyl", false), hapticsEnabled = o.optBoolean("hapticsEnabled", false),
                folderTabEnabled = o.optBoolean("folderTabEnabled", true), artistTabEnabled = o.optBoolean("artistTabEnabled", true),
                albumTabEnabled = o.optBoolean("albumTabEnabled", true), playlistTabEnabled = o.optBoolean("playlistTabEnabled", true),
                musicInfoTabEnabled = o.optBoolean("musicInfoTabEnabled", false), extractArtistFromTitle = o.optBoolean("extractArtistFromTitle", false),
                artistDelimiters = o.optString("artistDelimiters", " — | - | –"), removeLeadingArticles = o.optBoolean("removeLeadingArticles", false),
                minimumDurationSeconds = o.optInt("minimumDurationSeconds", 0), maximumDurationSeconds = o.optInt("maximumDurationSeconds", 0),
                minimumFileSizeBytes = o.optLong("minimumFileSizeBytes", 0), maximumFileSizeBytes = o.optLong("maximumFileSizeBytes", 0),
                autoIncludeLrc = o.optBoolean("autoIncludeLrc", true), autoMakeLrcFromDb = o.optBoolean("autoMakeLrcFromDb", false),
                lyricsProvider = o.optString("lyricsProvider", "LRCLIB"), lastFmEnabled = o.optBoolean("lastFmEnabled", false),
                lastFmUsername = o.optString("lastFmUsername", ""), lastFmApiKey = o.optString("lastFmApiKey", ""),
                eqFrequenciesHz = List(bandCount) { i ->
                    val fallback = defaultFrequencies.getOrElse(i) { (20f * 1000f.pow(i / 9f)).coerceIn(20f, 20000f) }
                    storedFrequencies?.let { it.optDouble(i, fallback.toDouble()).toFloat() } ?: fallback
                },
                eqBandQ = List(bandCount) { i -> (qArray?.optDouble(i, 1.0) ?: 1.0).toFloat().coerceIn(0.25f, 4f) },
                eqBandTypes = List(bandCount) { i -> typeArray?.optString(i, "Bell")?.takeIf { it in setOf("Bell", "Low shelf", "High shelf") } ?: "Bell" },
                navigationTabs = o.optJSONArray("navigationTabs")?.let { a -> List(a.length()) { a.optString(it) } } ?: PlayerSettings().navigationTabs,
                reduceMotion = o.optBoolean("reduceMotion", false), parallax = o.optBoolean("parallax", false),
                blurArtwork = o.optBoolean("blurArtwork", false), directOutput = o.optBoolean("directOutput", false),
                eqEnabled = o.optBoolean("eqEnabled", false), limiter = o.optBoolean("limiter", false),
                mono = o.optBoolean("mono", false), invertPhase = o.optBoolean("invertPhase", false),
                preampDb = o.optDouble("preampDb", 0.0).toFloat(), bassBoostDb = o.optDouble("bassBoostDb", 0.0).toFloat(),
                balance = o.optDouble("balance", 0.0).toFloat(), stereoWidth = o.optDouble("stereoWidth", 1.0).toFloat(),
                fadeInMs = o.optInt("fadeInMs", 0), fadeOutMs = o.optInt("fadeOutMs", 0), pauseFadeMs = o.optInt("pauseFadeMs", 0),
                fadeCurve = o.optString("fadeCurve", "Smooth"), outputVolume = o.optDouble("outputVolume", 1.0).toFloat(),
                eq = List(bandCount) { i -> if (i < bands.length()) bands.optDouble(i, 0.0).toFloat() else 0f }, eqPreset = o.optString("eqPreset", "Flat"),
                autoDownloadArtwork = o.optBoolean("autoDownloadArtwork", false), autoDownloadArtistImage = o.optBoolean("autoDownloadArtistImage", false),
                autoApplyLocalArtwork = o.optBoolean("autoApplyLocalArtwork", true),
                autoFetchLyrics = o.optBoolean("autoFetchLyrics", false), autoDownloadLyrics = o.optBoolean("autoDownloadLyrics", false),
                preferSyncedLyrics = o.optBoolean("preferSyncedLyrics", true), discordPresenceEnabled = o.optBoolean("discordPresenceEnabled", false),
                discordApplicationId = o.optString("discordApplicationId", ""), discordShowTrack = o.optBoolean("discordShowTrack", true),
                discordShowArtist = o.optBoolean("discordShowArtist", true), discordShowAlbum = o.optBoolean("discordShowAlbum", false),
                discordShowArtwork = o.optBoolean("discordShowArtwork", true), discordShowElapsed = o.optBoolean("discordShowElapsed", false),
                discordPrivateMode = o.optBoolean("discordPrivateMode", false), lyricsFontScale = o.optDouble("lyricsFontScale", 1.0).toFloat()
            )
        }.getOrDefault(PlayerSettings()).let { loaded ->
            if (loaded.fadeInMs == 1400 && loaded.pauseFadeMs == 350) loaded.copy(fadeInMs = 0, fadeOutMs = 0, pauseFadeMs = 0).also { save(context, it) }
            else loaded
        }
    }

    fun exportJson(context: Context): String = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, JSONObject().toString()) ?: JSONObject().toString()

    fun importJson(context: Context, raw: String) {
        JSONObject(raw)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, raw).apply()
        save(context, load(context))
    }

    fun save(context: Context, settings: PlayerSettings) {
        val o = JSONObject().apply {
            put("accent", settings.accent); put("themePreset", settings.themePreset); put("themeMode", settings.themeMode)
            put("animationStyle", settings.animationStyle); put("progressStyle", settings.progressStyle)
            put("dynamicColor", settings.dynamicColor); put("darkTheme", settings.darkTheme); put("textScale", settings.textScale)
            put("cornerRadiusDp", settings.cornerRadiusDp); put("showNavigationLabels", settings.showNavigationLabels)
            put("compactLibrary", settings.compactLibrary); put("mainArtistsOnly", settings.mainArtistsOnly)
            put("showTechnicalDetails", settings.showTechnicalDetails); put("showFilePath", settings.showFilePath)
            put("scanSubfolders", settings.scanSubfolders); put("normalizeAudio", settings.normalizeAudio)
            put("castEnabled", settings.castEnabled); put("listeningPartyEnabled", settings.listeningPartyEnabled)
            put("crossfadeMs", settings.crossfadeMs); put("persistentShuffle", settings.persistentShuffle)
            put("showQueueHistory", settings.showQueueHistory); put("keepPlayingInBackground", settings.keepPlayingInBackground)
            put("allowSpeakerPlayback", settings.allowSpeakerPlayback); put("appIdentity", settings.appIdentity)
            put("peakMeterStyle", settings.peakMeterStyle); put("navigationStyle", settings.navigationStyle); put("defaultTab", settings.defaultTab)
            put("immersiveLyrics", settings.immersiveLyrics); put("immersiveLyricsTimeoutMs", settings.immersiveLyricsTimeoutMs)
            put("appLanguage", settings.appLanguage); put("frostedGlass", settings.frostedGlass)
            put("scrollbarStyle", settings.scrollbarStyle); put("followNowPlaying", settings.followNowPlaying); put("spinArtworkAsVinyl", settings.spinArtworkAsVinyl)
            put("hapticsEnabled", settings.hapticsEnabled); put("folderTabEnabled", settings.folderTabEnabled); put("artistTabEnabled", settings.artistTabEnabled)
            put("albumTabEnabled", settings.albumTabEnabled); put("playlistTabEnabled", settings.playlistTabEnabled); put("musicInfoTabEnabled", settings.musicInfoTabEnabled)
            put("extractArtistFromTitle", settings.extractArtistFromTitle); put("artistDelimiters", settings.artistDelimiters); put("removeLeadingArticles", settings.removeLeadingArticles)
            put("minimumDurationSeconds", settings.minimumDurationSeconds); put("maximumDurationSeconds", settings.maximumDurationSeconds)
            put("minimumFileSizeBytes", settings.minimumFileSizeBytes); put("maximumFileSizeBytes", settings.maximumFileSizeBytes)
            put("autoIncludeLrc", settings.autoIncludeLrc); put("autoMakeLrcFromDb", settings.autoMakeLrcFromDb); put("lyricsProvider", settings.lyricsProvider)
            put("lastFmEnabled", settings.lastFmEnabled); put("lastFmUsername", settings.lastFmUsername); put("lastFmApiKey", settings.lastFmApiKey)
            put("eqFrequenciesHz", JSONArray(settings.eqFrequenciesHz)); put("eqBandQ", JSONArray(settings.eqBandQ)); put("eqBandTypes", JSONArray(settings.eqBandTypes)); put("navigationTabs", JSONArray(settings.navigationTabs))
            put("reduceMotion", settings.reduceMotion); put("parallax", settings.parallax); put("blurArtwork", settings.blurArtwork)
            put("directOutput", settings.directOutput); put("eqEnabled", settings.eqEnabled); put("limiter", settings.limiter)
            put("mono", settings.mono); put("invertPhase", settings.invertPhase); put("preampDb", settings.preampDb)
            put("bassBoostDb", settings.bassBoostDb); put("balance", settings.balance); put("stereoWidth", settings.stereoWidth)
            put("fadeInMs", settings.fadeInMs); put("fadeOutMs", settings.fadeOutMs); put("pauseFadeMs", settings.pauseFadeMs)
            put("fadeCurve", settings.fadeCurve); put("outputVolume", settings.outputVolume); put("eq", JSONArray(settings.eq))
            put("eqPreset", settings.eqPreset); put("autoDownloadArtwork", settings.autoDownloadArtwork)
            put("autoDownloadArtistImage", settings.autoDownloadArtistImage); put("autoApplyLocalArtwork", settings.autoApplyLocalArtwork); put("autoFetchLyrics", settings.autoFetchLyrics)
            put("autoDownloadLyrics", settings.autoDownloadLyrics); put("preferSyncedLyrics", settings.preferSyncedLyrics)
            put("discordPresenceEnabled", settings.discordPresenceEnabled); put("discordApplicationId", settings.discordApplicationId)
            put("discordShowTrack", settings.discordShowTrack); put("discordShowArtist", settings.discordShowArtist)
            put("discordShowAlbum", settings.discordShowAlbum); put("discordShowArtwork", settings.discordShowArtwork)
            put("discordShowElapsed", settings.discordShowElapsed); put("discordPrivateMode", settings.discordPrivateMode)
            put("lyricsFontScale", settings.lyricsFontScale)
        }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).apply()
        DspEngine.update(settings)
    }
}

object DspEngine {
    val processor = ParametricEqProcessor()
    @Volatile private var settings = PlayerSettings()
    fun update(value: PlayerSettings) { settings = value; processor.update(value) }
    fun current(): PlayerSettings = settings
}

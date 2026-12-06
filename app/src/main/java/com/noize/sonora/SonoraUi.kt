package com.noize.sonora

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.*

private val DefaultEqFrequencies = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
private val LocalCardRadius = compositionLocalOf { 22.dp }
private val LocalFrostedGlass = compositionLocalOf { false }
private val LocalSonoraHaptics = compositionLocalOf { false }
private val LocalVisualStyle = compositionLocalOf { "Pixel" }
private val EqPresets = mapOf(
    "Flat" to List(10) { 0f },
    "Warm" to listOf(3f, 2.5f, 1.5f, 0.5f, -0.5f, -0.5f, 0f, 1f, 1.5f, 1f),
    "Vocal" to listOf(-2f, -1.5f, -1f, 0.5f, 2f, 2.5f, 2f, 1f, 0f, -0.5f),
    "Jazz" to listOf(2.5f, 1.5f, 1f, 1.5f, -1f, -1f, 0f, 1f, 2f, 2.5f),
    "Bass" to listOf(5f, 4f, 3f, 1.5f, 0f, -1f, -1f, 0f, 1f, 1.5f),
    "Night" to listOf(2f, 1.5f, 0f, -1f, -1.5f, -1f, 0f, 1.5f, 2f, 2f)
)

@Composable
fun SonoraApp(
    tracks: List<Track>, scanStatus: String, scanInProgress: Boolean, playbackMessage: String, player: Player?, onChooseFolder: () -> Unit,
    onRescanFolder: (String) -> Unit, onForgetFolder: (String) -> Unit, onRescanAll: () -> Unit, onRebuildLibrary: () -> Unit,
    onExportData: () -> Unit, onImportData: () -> Unit, onRescanLyrics: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit, onShare: (Track) -> Unit, onTrackUpdated: (Track) -> Unit, onDismissPlaybackMessage: () -> Unit
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    var settings by remember { mutableStateOf(SettingsStore.load(context)) }
    val libraryTabs = setOf("Artists", "Albums", "Playlists", "Folders", "Music info")
    var page by remember(settings.defaultTab) { mutableStateOf(if (settings.defaultTab in libraryTabs) "Library" else settings.defaultTab) }
    var libraryTab by remember(settings.defaultTab) { mutableStateOf(if (settings.defaultTab in libraryTabs) settings.defaultTab else "Tracks") }
    var selectedFolder by remember { mutableStateOf("") }
    var selectedAlbum by remember { mutableStateOf("") }
    var selectedAlbumTracks by remember { mutableStateOf(emptyList<Track>()) }
    var selectedArtist by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var nowPlayingOpen by remember { mutableStateOf(false) }
    var isPlaying by remember(player) { mutableStateOf(player?.isPlaying == true) }
    var currentMediaId by remember(player) { mutableStateOf(player?.currentMediaItem?.mediaId) }
    var shuffle by remember(player) { mutableStateOf(player?.shuffleModeEnabled == true) }
    var repeatMode by remember(player) { mutableIntStateOf(player?.repeatMode ?: Player.REPEAT_MODE_OFF) }
    var favorites by remember { mutableStateOf(LibraryRepository.favorites(context)) }
    var playlists by remember { mutableStateOf(LibraryRepository.playlists(context)) }
    var trackPicker by remember { mutableStateOf<Track?>(null) }
    var createPlaylist by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("") }
    var showQueue by remember { mutableStateOf(false) }
    var parallaxOffset by remember { mutableStateOf(Offset.Zero) }
    val activeTrack = remember(currentMediaId, tracks) { tracks.firstOrNull { it.uri == currentMediaId } }
    val accent = Color(settings.accent.toInt())
    val isDark = when (settings.themeMode) { "Light" -> false; "Dark" -> true; else -> androidx.compose.foundation.isSystemInDarkTheme() }
    val appView = LocalView.current
    SideEffect {
        var hostContext = context
        while (hostContext is ContextWrapper && hostContext !is Activity) hostContext = hostContext.baseContext
        (hostContext as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, appView).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }
    val colors = when (settings.themePreset) {
        "Aero", "Frutiger Aero" -> if (isDark) darkColorScheme(primary = Color(0xFF7CE3E5), secondary = Color(0xFF9BE7CE), background = Color(0xFF06202A), surface = Color(0xFF12313A), surfaceVariant = Color(0xFF1E4D55)) else lightColorScheme(primary = Color(0xFF087F8C), secondary = Color(0xFF2C9B72), background = Color(0xFFE2F9F6), surface = Color(0xFFF2FFFC), surfaceVariant = Color(0xFFC9F2EB))
        "Windows Aero" -> if (isDark) darkColorScheme(primary = Color(0xFF8CCBFF), secondary = Color(0xFFB7DDF8), background = Color(0xFF0C1724), surface = Color(0xFF142538), surfaceVariant = Color(0xFF20364C)) else lightColorScheme(primary = Color(0xFF17639C), secondary = Color(0xFF3B759B), background = Color(0xFFEAF5FF), surface = Color(0xFFF4FAFF), surfaceVariant = Color(0xFFDCEEFF))
        "Material Expressive" -> if (isDark) darkColorScheme(primary = Color(0xFFD0BCFF), secondary = Color(0xFFFFB4AB), tertiary = Color(0xFFB8E8C2), background = Color(0xFF17131D), surface = Color(0xFF211D28), surfaceVariant = Color(0xFF332D3A)) else lightColorScheme(primary = Color(0xFF6750A4), secondary = Color(0xFF9C4146), tertiary = Color(0xFF386A42), background = Color(0xFFF8F5FF), surface = Color(0xFFFFFBFF), surfaceVariant = Color(0xFFECE6F2))
        "Retro" -> if (isDark) darkColorScheme(primary = Color(0xFFFFC078), secondary = Color(0xFFD6A374), background = Color(0xFF21180F), surface = Color(0xFF302316), surfaceVariant = Color(0xFF44311E)) else lightColorScheme(primary = Color(0xFF8A4F24), secondary = Color(0xFF73512F), background = Color(0xFFF8F0DF), surface = Color(0xFFFFF8E9), surfaceVariant = Color(0xFFEEDFC4))
        "Vaporwave" -> if (isDark) darkColorScheme(primary = Color(0xFFFF8ADE), secondary = Color(0xFF77E7FF), tertiary = Color(0xFFFFD477), background = Color(0xFF171027), surface = Color(0xFF241738), surfaceVariant = Color(0xFF38234F)) else lightColorScheme(primary = Color(0xFFB13D91), secondary = Color(0xFF237F9A), tertiary = Color(0xFF8A5E20), background = Color(0xFFFFF0FA), surface = Color(0xFFFFFAFE), surfaceVariant = Color(0xFFF5DDF1))
        "Y2K" -> if (isDark) darkColorScheme(primary = Color(0xFFFF91D0), secondary = Color(0xFF93E8FF), background = Color(0xFF1D1025), surface = Color(0xFF2A1733), surfaceVariant = Color(0xFF43234E)) else lightColorScheme(primary = Color(0xFFAC3C89), secondary = Color(0xFF237F9A), background = Color(0xFFFFEFF8), surface = Color(0xFFFFF7FC), surfaceVariant = Color(0xFFF8D6EA))
        "Modern" -> if (isDark) darkColorScheme(primary = accent, secondary = Color(0xFF73D7C6), background = Color(0xFF101416), surface = Color(0xFF191F22), surfaceVariant = Color(0xFF252E32)) else lightColorScheme(primary = accent, secondary = Color(0xFF27766B), background = Color(0xFFF2F6F5), surface = Color(0xFFFFFFFF), surfaceVariant = Color(0xFFE1EBE9))
        "Minimal" -> if (isDark) darkColorScheme(primary = Color(0xFFE4E4E7), secondary = Color(0xFFBFC0C6), background = Color(0xFF101010), surface = Color(0xFF181818), surfaceVariant = Color(0xFF252525)) else lightColorScheme(primary = Color(0xFF27272A), secondary = Color(0xFF52525B), background = Color(0xFFF8F8F8), surface = Color.White, surfaceVariant = Color(0xFFECECEC))
        "Fluent" -> if (isDark) darkColorScheme(primary = Color(0xFF79B8FF), secondary = Color(0xFFC2A5FF), background = Color(0xFF151922), surface = Color(0xFF1E2530), surfaceVariant = Color(0xFF2A3442)) else lightColorScheme(primary = Color(0xFF145EA8), secondary = Color(0xFF6741A5), background = Color(0xFFF1F5FA), surface = Color.White, surfaceVariant = Color(0xFFE2EAF4))
        "Namida" -> if (isDark) darkColorScheme(primary = Color(0xFFB7D9D2), secondary = Color(0xFFD8B6C7), background = Color(0xFF101313), surface = Color(0xFF1A1E1E), surfaceVariant = Color(0xFF252A29)) else lightColorScheme(primary = Color(0xFF3D6F68), secondary = Color(0xFF9C637A), background = Color(0xFFF4F4F1), surface = Color(0xFFFCFCFA), surfaceVariant = Color(0xFFE4E8E5))
        "Spotify" -> darkColorScheme(primary = Color(0xFF1ED760), secondary = Color(0xFFB5F2C2), background = Color(0xFF080A09), surface = Color(0xFF171A18), surfaceVariant = Color(0xFF242825))
        "Apple Music" -> if (isDark) darkColorScheme(primary = Color(0xFFFF6B79), secondary = Color(0xFFFFB8BE), background = Color(0xFF171315), surface = Color(0xFF251B1E), surfaceVariant = Color(0xFF35272B)) else lightColorScheme(primary = Color(0xFFD9273E), secondary = Color(0xFF9F3441), background = Color(0xFFFFF7F7), surface = Color.White, surfaceVariant = Color(0xFFF5E5E7))
        "YouTube Music" -> if (isDark) darkColorScheme(primary = Color(0xFFFF4242), secondary = Color(0xFFFFB4AB), background = Color(0xFF111111), surface = Color(0xFF1D1D1D), surfaceVariant = Color(0xFF292929)) else lightColorScheme(primary = Color(0xFFC5221F), secondary = Color(0xFF7C2521), background = Color(0xFFFFF8F7), surface = Color.White, surfaceVariant = Color(0xFFF2E5E3))
        "Nothing" -> if (isDark) darkColorScheme(primary = Color(0xFFFF3B30), secondary = Color(0xFFE7E7E7), background = Color(0xFF090909), surface = Color(0xFF151515), surfaceVariant = Color(0xFF232323)) else lightColorScheme(primary = Color(0xFFD52218), secondary = Color(0xFF383838), background = Color(0xFFF7F7F7), surface = Color.White, surfaceVariant = Color(0xFFEAEAEA))
        "Winamp Classic" -> darkColorScheme(primary = Color(0xFFB5F35D), secondary = Color(0xFF72D7B5), background = Color(0xFF0A100A), surface = Color(0xFF141D12), surfaceVariant = Color(0xFF202C1D))
        "AMOLED" -> darkColorScheme(primary = accent, secondary = Color(0xFF79D4C0), background = Color.Black, surface = Color(0xFF080808), surfaceVariant = Color(0xFF171717))
        else -> when {
            settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            isDark -> darkColorScheme(primary = accent, secondary = Color(0xFF79D4C0), background = Color(0xFF101014), surface = Color(0xFF1B1B20), surfaceVariant = Color(0xFF292930))
            else -> lightColorScheme(primary = accent, secondary = Color(0xFF496C63), background = Color(0xFFF7F7FA), surface = Color.White, surfaceVariant = Color(0xFFE9E9F0))
        }
    }
    fun updateSettings(value: PlayerSettings) {
        val previous = settings
        settings = value
        SettingsStore.save(context, value)
        if (value.appIdentity != previous.appIdentity) AppIdentity.apply(context, value.appIdentity)
    }

    DisposableEffect(settings.parallax, settings.reduceMotion) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val listener = object : SensorEventListener {
            private val matrix = FloatArray(9)
            private val orientation = FloatArray(3)
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                SensorManager.getOrientation(matrix, orientation)
                parallaxOffset = Offset(orientation[1].coerceIn(-0.65f, 0.65f), orientation[2].coerceIn(-0.65f, 0.65f))
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (settings.parallax && !settings.reduceMotion && sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager.unregisterListener(listener) }
    }

    DisposableEffect(player, settings.showQueueHistory) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(value: Boolean) { isPlaying = value }
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                currentMediaId = mediaItem?.mediaId
                if (settings.showQueueHistory) mediaItem?.mediaId?.let { LibraryRepository.recordQueueHistory(context, it) }
                if (settings.followNowPlaying && mediaItem != null) nowPlayingOpen = true
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { shuffle = shuffleModeEnabled }
            override fun onRepeatModeChanged(repeatModeValue: Int) { repeatMode = repeatModeValue }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    val baseDensity = LocalDensity.current
    val fontDensity = Density(baseDensity.density, baseDensity.fontScale * settings.textScale)
    CompositionLocalProvider(LocalDensity provides fontDensity, LocalCardRadius provides settings.cornerRadiusDp.coerceIn(8, 32).dp, LocalFrostedGlass provides (settings.frostedGlass || settings.themePreset == "Frutiger Aero" || settings.themePreset == "Windows Aero" || settings.themePreset == "Fluent"), LocalSonoraHaptics provides settings.hapticsEnabled, LocalVisualStyle provides settings.themePreset) {
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.fillMaxSize()) {
                val aeroStyle = settings.themePreset == "Frutiger Aero" || settings.themePreset == "Windows Aero" || settings.themePreset == "Fluent"
                val animatedBackdrop = aeroStyle || settings.themePreset == "Vaporwave" || settings.themePreset == "Y2K"
                val ambient = if (animatedBackdrop && !settings.reduceMotion) {
                    val transition = rememberInfiniteTransition(label = "aeroAmbient")
                    val amount by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(if (aeroStyle) 16000 else 11000, easing = LinearEasing), RepeatMode.Reverse), label = "aeroDrift")
                    amount
                } else 0f
                Canvas(Modifier.fillMaxSize().alpha(if (aeroStyle) 0.94f else if (settings.parallax && !settings.reduceMotion) 0.5f else 0.22f)) {
                    val sensorShift = if (settings.parallax && !settings.reduceMotion) Offset(parallaxOffset.x * size.width * 0.08f, parallaxOffset.y * size.height * 0.08f) else Offset.Zero
                    when (settings.themePreset) {
                        "Frutiger Aero", "Aero" -> {
                            val center = Offset(size.width * (0.82f - 0.1f * ambient) + sensorShift.x, size.height * 0.12f + sensorShift.y)
                            val radius = size.minDimension * 0.95f
                            drawCircle(Brush.radialGradient(listOf(Color(0xFF49DDE8).copy(alpha = 0.32f), Color(0xFF66F0B0).copy(alpha = 0.12f), Color.Transparent), center, radius), radius, center)
                            drawCircle(Color.White.copy(alpha = 0.10f), radius * 0.54f, Offset(size.width * 0.12f, size.height * 0.56f), style = Stroke(1.2.dp.toPx()))
                            drawCircle(Color.White.copy(alpha = 0.07f), radius * 0.33f, Offset(size.width * 0.12f, size.height * 0.56f), style = Stroke(1.dp.toPx()))
                        }
                        "Windows Aero", "Fluent" -> {
                            val center = Offset(size.width * (0.76f - 0.07f * ambient) + sensorShift.x, size.height * 0.08f + sensorShift.y)
                            val radius = size.minDimension * 1.15f
                            drawCircle(Brush.radialGradient(listOf(Color(0xFF66B8FF).copy(alpha = 0.26f), Color(0xFF3868B8).copy(alpha = 0.12f), Color.Transparent), center, radius), radius, center)
                            drawRoundRect(Color.White.copy(alpha = 0.035f), Offset(size.width * 0.04f, size.height * 0.12f), androidx.compose.ui.geometry.Size(size.width * 0.92f, size.height * 0.74f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx()), style = Stroke(1.dp.toPx()))
                        }
                        "Material Expressive" -> {
                            val center = Offset(size.width * (0.84f - 0.08f * ambient) + sensorShift.x, size.height * 0.12f + sensorShift.y)
                            val radius = size.minDimension * 0.88f
                            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFB4AB).copy(alpha = 0.22f), Color(0xFFD0BCFF).copy(alpha = 0.13f), Color.Transparent), center, radius), radius, center)
                            drawRoundRect(Color(0xFFFFB4AB).copy(alpha = 0.04f), Offset(size.width * 0.08f, size.height * 0.36f), androidx.compose.ui.geometry.Size(size.width * 0.72f, size.height * 0.23f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(36.dp.toPx()))
                        }
                        "Vaporwave" -> {
                            val center = Offset(size.width * (0.82f - 0.1f * ambient) + sensorShift.x, size.height * 0.18f + sensorShift.y)
                            val radius = size.minDimension * 1.05f
                            drawCircle(Brush.radialGradient(listOf(Color(0xFFFF55D2).copy(alpha = 0.2f), Color(0xFF61DDFE).copy(alpha = 0.1f), Color.Transparent), center, radius), radius, center)
                            for (i in 0..4) drawLine(Color(0xFFFF9CE8).copy(alpha = 0.045f), Offset(0f, size.height * (0.62f + i * 0.035f)), Offset(size.width, size.height * (0.62f + i * 0.035f)), 1.dp.toPx())
                        }
                        "Y2K" -> {
                            val center = Offset(size.width * 0.88f, size.height * (0.12f + ambient * 0.04f))
                            drawCircle(Brush.radialGradient(listOf(Color(0xFFFF7DD8).copy(alpha = 0.2f), Color(0xFF79DCFF).copy(alpha = 0.08f), Color.Transparent), center, size.minDimension), size.minDimension, center)
                        }
                        "Nothing", "Winamp Classic" -> {
                            val accentColor = if (settings.themePreset == "Nothing") Color(0xFFFF3B30) else Color(0xFFB5F35D)
                            for (i in 0..5) drawLine(accentColor.copy(alpha = 0.025f), Offset(0f, size.height * (0.2f + i * 0.12f)), Offset(size.width, size.height * (0.2f + i * 0.12f)), 1.dp.toPx())
                        }
                    }
                    if (settings.blurArtwork) {
                        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.23f), Color.Transparent), Offset(size.width * 0.82f + sensorShift.x, size.height * 0.08f + sensorShift.y), size.minDimension * 0.95f), radius = size.minDimension * 0.95f, center = Offset(size.width * 0.82f + sensorShift.x, size.height * 0.08f + sensorShift.y))
                        drawCircle(Brush.radialGradient(listOf(Color(0xFF4F365D).copy(alpha = 0.13f), Color.Transparent), Offset(size.width * 0.08f - sensorShift.x, size.height * 0.68f - sensorShift.y), size.minDimension * 0.8f), radius = size.minDimension * 0.8f, center = Offset(size.width * 0.08f - sensorShift.x, size.height * 0.68f - sensorShift.y))
                    }
                }
                val customBackground = remember(context, page) { CustomAssetStore.path(context, "Background") }
                val backdropBitmap = remember(customBackground) { runCatching { BitmapFactory.decodeFile(customBackground) }.getOrNull() }
                if (backdropBitmap != null) Image(backdropBitmap.asImageBitmap(), "Custom background", Modifier.fillMaxSize().alpha(0.18f), contentScale = ContentScale.Crop)
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    TopHeader(page, tracks.size, settings, onOpenSettings = { page = "Settings" })
                    if (scanInProgress) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 18.dp))
                    if (playbackMessage.isNotBlank()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(sonoraCardShape()).background(MaterialTheme.colorScheme.errorContainer).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(playbackMessage, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 11.sp)
                            IconButton(onClick = onDismissPlaybackMessage) { Icon(Icons.Outlined.Close, "Dismiss playback message", tint = MaterialTheme.colorScheme.onErrorContainer) }
                        }
                    }
                    AnimatedContent(
                        targetState = page,
                        modifier = Modifier.weight(1f),
                        transitionSpec = {
                            if (settings.reduceMotion || settings.animationStyle == "Off") androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                            else when (settings.animationStyle) {
                                "Fade" -> fadeIn(tween(220)) togetherWith fadeOut(tween(170))
                                "Spring" -> (fadeIn(tween(180)) + slideInHorizontally(androidx.compose.animation.core.spring(stiffness = 420f)) { it / 9 }) togetherWith
                                    (fadeOut(tween(130)) + slideOutHorizontally(androidx.compose.animation.core.spring(stiffness = 500f)) { -it / 12 })
                                "Playful" -> (fadeIn(tween(220)) + androidx.compose.animation.scaleIn(initialScale = 0.94f, animationSpec = tween(260))) togetherWith
                                    (fadeOut(tween(140)) + androidx.compose.animation.scaleOut(targetScale = 1.03f, animationSpec = tween(180)))
                                "Fluid" -> (fadeIn(tween(260)) + slideInHorizontally(tween(320)) { it / 7 }) togetherWith
                                    (fadeOut(tween(190)) + slideOutHorizontally(tween(240)) { -it / 10 })
                                else -> (fadeIn(tween(190)) + slideInHorizontally(tween(230)) { it / 14 }) togetherWith
                                    (fadeOut(tween(130)) + slideOutHorizontally(tween(180)) { -it / 18 })
                            }
                        },
                        label = "page"
                    ) { selected ->
                        when (selected) {
                            "Home" -> HomeScreen(tracks, scanStatus, activeTrack, onChooseFolder, onPlay, favorites, onFavorite = { toggleFavorite(it, context) { favorites = it } }, onNavigateLibrary = { page = "Library" }, onOpenPlayer = { nowPlayingOpen = true })
                            "Library" -> LibraryScreen(
                                tracks, scanStatus, libraryTab, { libraryTab = it }, search, { search = it }, settings,
                                playlists, onChooseFolder, onPlay, onAddPlaylistTrack = { trackPicker = it },
                                onCreatePlaylist = { createPlaylist = true }, onPlayPlaylist = { ids -> onPlay(ids.mapNotNull { id -> tracks.firstOrNull { it.uri == id } }, 0) },
                                onInfoSearch = { track -> openMusicInfoSearch(context, track) }, onOpenFolder = { selectedFolder = it; page = "Folder" },
                                onOpenArtist = { artist -> selectedArtist = artist; page = "Artist" },
                                onOpenAlbum = { album, songs -> selectedAlbum = album; selectedAlbumTracks = songs; page = "Album" }
                            )
                            "EQ" -> EqScreen(settings, ::updateSettings)
                            "Folder" -> FolderDetailScreen(selectedFolder, tracks.filter { it.folder == selectedFolder || it.folder.startsWith("$selectedFolder/") }, onBack = { page = "Library"; libraryTab = "Folders" }, onPlay = onPlay)
                            "Album" -> AlbumDetailScreen(selectedAlbum, selectedAlbumTracks, settings, onBack = { page = "Library"; libraryTab = "Albums" }, onPlay = onPlay, onOpenArtist = { artist -> selectedArtist = artist; page = "Artist" })
                            "Artist" -> ArtistDetailScreen(selectedArtist, tracks, settings, onBack = { page = "Library"; libraryTab = "Artists" }, onPlay = onPlay, onOpenAlbum = { album, songs -> selectedAlbum = album; selectedAlbumTracks = songs; page = "Album" })
                            "Asset Studio" -> AssetStudioScreen(onBack = { page = "Theme" })
                            "Theme" -> ThemeScreen(settings, ::updateSettings, onOpenAssets = { page = "Asset Studio" })
                            "Settings" -> SettingsScreen(settings, ::updateSettings, scanStatus, tracks.size, LibraryRepository.roots(context), onChooseFolder, onRescanFolder, onForgetFolder, onRescanAll, onRebuildLibrary, onExportData, onImportData, onRescanLyrics, player, onShare = { activeTrack?.let(onShare) }, onShowQueue = { showQueue = true }, onOpenTheme = { page = "Theme" }, onDeletePlaylists = { playlists = emptyMap(); LibraryRepository.deleteAllPlaylists(context) }, onOpenAssets = { page = "Asset Studio" }, allTracks = tracks)
                            else -> HomeScreen(tracks, scanStatus, activeTrack, onChooseFolder, onPlay, favorites, onFavorite = { toggleFavorite(it, context) { favorites = it } }, onNavigateLibrary = { page = "Library" }, onOpenPlayer = { nowPlayingOpen = true })
                        }
                    }
                    AnimatedVisibility(
                        visible = player != null && player.currentMediaItem != null,
                        enter = if (settings.reduceMotion) fadeIn(tween(100)) else slideInVertically(tween(220)) { it / 2 } + fadeIn(tween(180)),
                        exit = if (settings.reduceMotion) fadeOut(tween(80)) else slideOutVertically(tween(160)) { it / 3 } + fadeOut(tween(130))
                    ) { player?.takeIf { it.currentMediaItem != null }?.let { MiniPlayer(activeTrack, it, isPlaying, onOpen = { nowPlayingOpen = true }) } }
                    NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp, modifier = Modifier.fillMaxWidth().padding(horizontal = if (LocalVisualStyle.current == "Pixel") 8.dp else 0.dp).height(if (settings.navigationStyle == "Compact") 58.dp else 72.dp).clip(sonoraCardShape()).background(sonoraSurface())) {
                        val icons = mapOf(
                            "Home" to Icons.Outlined.Home, "Library" to Icons.Outlined.LibraryMusic, "EQ" to Icons.Outlined.GraphicEq,
                            "Theme" to Icons.Outlined.Palette, "Settings" to Icons.Outlined.Tune, "Artists" to Icons.Outlined.Person,
                            "Albums" to Icons.Outlined.Album, "Playlists" to Icons.Outlined.QueueMusic, "Folders" to Icons.Outlined.Folder,
                            "Music info" to Icons.Outlined.Public
                        )
                        settings.navigationTabs.distinct().filter { it in icons || it.startsWith("Folder::") }.forEach { name ->
                            val targetTab = if (name == "Library") "Tracks" else name
                            val isLibraryShortcut = name in libraryTabs
                            val folderShortcut = name.startsWith("Folder::")
                            val label = if (folderShortcut) name.substringAfter("Folder::").substringAfterLast("/") else name
                            val selected = if (folderShortcut) page == "Folder" && selectedFolder == name.substringAfter("Folder::") else if (isLibraryShortcut) page == "Library" && libraryTab == targetTab else page == name
                            val navAssetPath = remember(page, settings.navigationTabs) { CustomAssetStore.path(context, "$name icon") }
                            val navAsset by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = navAssetPath) { value = if (navAssetPath.isBlank()) null else withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(navAssetPath) }.getOrNull() } }
                            NavigationBarItem(selected = selected, onClick = { if (settings.hapticsEnabled) hapticFeedback.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); when { folderShortcut -> { selectedFolder = name.substringAfter("Folder::"); page = "Folder" }; isLibraryShortcut || name == "Library" -> { page = "Library"; libraryTab = targetTab }; else -> page = name } }, icon = { if (navAsset != null) Image(navAsset!!.asImageBitmap(), label, Modifier.size(23.dp), contentScale = ContentScale.Fit) else ThemedNavigationIcon(if (folderShortcut) Icons.Outlined.Folder else icons.getValue(name), label) }, label = { if (settings.showNavigationLabels && settings.navigationStyle != "Icons only") Text(label, fontSize = 10.sp, maxLines = 1) }, alwaysShowLabel = settings.showNavigationLabels && settings.navigationStyle != "Icons only", colors = NavigationBarItemDefaults.colors(indicatorColor = accent.copy(alpha = 0.2f), selectedIconColor = accent, selectedTextColor = accent, unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant))
                        }
                    }
                }
                AnimatedVisibility(
                    visible = nowPlayingOpen,
                    modifier = Modifier.fillMaxSize(),
                    enter = if (settings.reduceMotion) fadeIn(tween(100)) else fadeIn(tween(170)) + slideInVertically(tween(260)) { it / 8 },
                    exit = if (settings.reduceMotion) fadeOut(tween(80)) else fadeOut(tween(120)) + slideOutVertically(tween(190)) { it / 10 }
                ) {
                    NowPlayingSheet(activeTrack, player, isPlaying, settings, ::updateSettings, onTrackUpdated, onClose = { nowPlayingOpen = false }, onShare = onShare, onShowQueue = { showQueue = true }, shuffle = shuffle, repeatMode = repeatMode, onShuffle = { player?.shuffleModeEnabled = !shuffle }, onRepeat = { player?.repeatMode = (repeatMode + 1) % 3 })
                }
                if (trackPicker != null) AddToPlaylistDialog(trackPicker!!, playlists.keys.toList(), onDismiss = { trackPicker = null }, onAdd = { name, uri ->
                    val updated = playlists.toMutableMap(); updated[name] = (updated[name].orEmpty() + uri).distinct(); playlists = updated; LibraryRepository.savePlaylists(context, updated); trackPicker = null
                }, onCreate = { createPlaylist = true })
                if (createPlaylist) AlertDialog(
                    onDismissRequest = { createPlaylist = false; playlistName = "" },
                    title = { Text("New playlist") },
                    text = { OutlinedTextField(playlistName, { playlistName = it }, label = { Text("Name") }, singleLine = true) },
                    confirmButton = { TextButton(onClick = {
                        val name = playlistName.trim(); if (name.isNotEmpty()) { playlists = playlists + (name to emptyList()); LibraryRepository.savePlaylists(context, playlists) }
                        createPlaylist = false; playlistName = ""
                    }) { Text("Create") } },
                    dismissButton = { TextButton(onClick = { createPlaylist = false }) { Text("Cancel") } }
                )
                if (showQueue) QueueDialog(player, tracks, onDismiss = { showQueue = false }, onPlay = onPlay)
            }
        }
    }
    }
}

private fun toggleFavorite(track: Track, context: Context, update: (Set<String>) -> Unit) {
    val old = LibraryRepository.favorites(context)
    val next = if (track.uri in old) old - track.uri else old + track.uri
    LibraryRepository.saveFavorites(context, next); update(next)
}

@Composable
private fun TopHeader(page: String, trackCount: Int, settings: PlayerSettings, onOpenSettings: () -> Unit) {
    val style = LocalVisualStyle.current
    val title: String? = when (page) {
        "Home" -> when (style) { "Namida" -> null; "Pixel" -> "Your Mix"; else -> "Home" }
        "Library" -> "Library"
        "EQ" -> "Equalizer"
        "Theme" -> "Theme Studio"
        "Settings" -> "Settings"
        else -> page
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = if (style == "Pixel") 14.dp else 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (style != "Pixel") Text(settings.appIdentity, fontSize = 10.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
            title?.let { Text(it, fontSize = if (style == "Pixel") 30.sp else if (style == "Winamp Classic") 21.sp else 25.sp, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, letterSpacing = if (style == "Winamp Classic") 0.sp else (-0.35).sp) }
            if (page == "Library" || page == "Home") Text("$trackCount ${if (trackCount == 1) "track" else "tracks"} in your collection", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(44.dp).clip(CircleShape).background(sonoraSurface())) {
            Icon(Icons.Outlined.Settings, "Open settings", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HomeScreen(
    tracks: List<Track>, scanStatus: String, active: Track?, onChooseFolder: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit, favorites: Set<String>, onFavorite: (Track) -> Unit,
    onNavigateLibrary: () -> Unit, onOpenPlayer: () -> Unit
) {
    if (LocalVisualStyle.current == "Pixel") {
        PixelHomeScreen(tracks, scanStatus, active, onChooseFolder, onPlay, favorites, onFavorite, onNavigateLibrary, onOpenPlayer)
        return
    }
    if (LocalVisualStyle.current == "Namida") {
        NamidaHomeScreen(tracks, scanStatus, active, onChooseFolder, onPlay, favorites, onFavorite, onNavigateLibrary, onOpenPlayer)
        return
    }
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your sound,", fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp)
                    Text("your rules.", fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.2).sp, color = MaterialTheme.colorScheme.primary)
                }
                VinylArtwork(Modifier.size(112.dp), MaterialTheme.colorScheme.primary)
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape(), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("LOCAL LIBRARY", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(5.dp))
                        Text(if (tracks.isEmpty()) "Bring your collection in" else "${tracks.size} ${if (tracks.size == 1) "track" else "tracks"} ready", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(scanStatus, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(onClick = onChooseFolder, shape = sonoraCardShape()) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(7.dp)); Text(if (tracks.isEmpty()) "Scan" else "Add")
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF251E2E)), shape = sonoraCardShape(), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF392D48)), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Usb, null, tint = MaterialTheme.colorScheme.primary) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("OUTPUT PATH", fontSize = 10.sp, color = Color(0xFFD8CCDF), letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                        Text("Android audio route", fontSize = 14.sp, color = Color(0xFFF7F1FA), fontWeight = FontWeight.Medium)
                    }
                    Text("NOT VERIFIED", fontSize = 9.sp, color = Color(0xFFFFCF87), fontWeight = FontWeight.Bold)
                }
            }
        }
        if (active != null) item {
            Text("BACK IN THE GROOVE", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Card(onClick = onOpenPlayer, colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    VinylArtwork(Modifier.size(58.dp), MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(13.dp)); Column(Modifier.weight(1f)) { Text(active.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(active.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
                    Icon(Icons.Outlined.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Your collection", fontSize = 20.sp, fontWeight = FontWeight.SemiBold); Text("Pick up where you like", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                TextButton(onClick = onNavigateLibrary) { Text("See all") }
            }
        }
        if (tracks.isEmpty()) item { EmptyState("No tracks yet", "Choose a folder above. Sonora scans only the folders you grant access to.", Icons.Outlined.LibraryMusic) }
        else items(tracks.take(8), key = { it.uri }) { track ->
            TrackRow(track, onClick = { onPlay(tracks, tracks.indexOf(track)) }, favorite = track.uri in favorites, onFavorite = { onFavorite(track) })
        }
    }
}

@Composable
private fun PixelHomeScreen(
    tracks: List<Track>, scanStatus: String, active: Track?, onChooseFolder: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit, favorites: Set<String>, onFavorite: (Track) -> Unit,
    onNavigateLibrary: () -> Unit, onOpenPlayer: () -> Unit
) {
    val albums = remember(tracks) {
        tracks.groupBy { "${it.albumArtist.ifBlank { it.artist }}|${it.album}" }.values.mapNotNull { it.firstOrNull() }.take(12)
    }
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 7.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(17.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (tracks.isEmpty()) "Your music, in one place" else "Made for your library", fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
                    Text(if (tracks.isEmpty()) "A local mix that sounds like you" else "${tracks.size} ${if (tracks.size == 1) "track" else "tracks"} · ready when you are", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FilledTonalIconButton(onClick = { if (tracks.isNotEmpty()) onPlay(tracks.shuffled(), 0) }, enabled = tracks.isNotEmpty(), modifier = Modifier.size(56.dp), shape = CircleShape) {
                    Icon(Icons.Outlined.Shuffle, "Shuffle your library")
                }
            }
        }
        if (tracks.isEmpty()) item {
            Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(Icons.Outlined.LibraryMusic, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                    Text("Start with a folder", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text(scanStatus, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    FilledTonalButton(onClick = onChooseFolder, shape = RoundedCornerShape(24.dp)) { Icon(Icons.Outlined.FolderOpen, null); Spacer(Modifier.width(7.dp)); Text("Choose music folder") }
                }
            }
        }
        if (active != null) item {
            Row(verticalAlignment = Alignment.CenterVertically) { Text("CONTINUE LISTENING", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold); TextButton(onClick = onOpenPlayer) { Text("Open player") } }
            Card(onClick = onOpenPlayer, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = RoundedCornerShape(26.dp)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AlbumTile(MaterialTheme.colorScheme.primary, Modifier.size(58.dp), active.artworkPath)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(active.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(active.artist, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    Icon(Icons.Outlined.GraphicEq, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
        }
        if (albums.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Albums for you", fontSize = 20.sp, fontWeight = FontWeight.SemiBold); Text("A little corner of your collection", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    TextButton(onClick = onNavigateLibrary) { Text("All albums") }
                }
            }
            items(albums.chunked(2), key = { row -> "pixel-albums-${row.first().uri}" }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { first ->
                        val albumTracks = remember(tracks, first.album, first.albumArtist) { tracks.filter { it.album == first.album && it.albumArtist == first.albumArtist } }
                        Card(onClick = { onPlay(albumTracks.ifEmpty { listOf(first) }, 0) }, colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = RoundedCornerShape(24.dp), modifier = Modifier.weight(1f)) {
                            Column(Modifier.padding(9.dp)) {
                                AlbumTile(MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().aspectRatio(1f), first.artworkPath)
                                Spacer(Modifier.height(8.dp))
                                Text(first.album, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(first.albumArtist.ifBlank { first.artist }, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (tracks.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Recently added", fontSize = 20.sp, fontWeight = FontWeight.SemiBold); Text("Your latest local tracks", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }; TextButton(onClick = onNavigateLibrary) { Text("See all") } }
        }
        if (tracks.isNotEmpty()) items(tracks.take(10), key = { "pixel-track-${it.uri}" }) { track ->
            TrackRow(track, onClick = { onPlay(tracks, tracks.indexOf(track)) }, favorite = track.uri in favorites, onFavorite = { onFavorite(track) })
        }
    }
}

@Composable
private fun NamidaHomeScreen(
    tracks: List<Track>, scanStatus: String, active: Track?, onChooseFolder: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit, favorites: Set<String>, onFavorite: (Track) -> Unit,
    onNavigateLibrary: () -> Unit, onOpenPlayer: () -> Unit
) {
    val albums = remember(tracks) { tracks.groupBy { "${it.albumArtist}|${it.album}" }.values.mapNotNull { it.firstOrNull() }.take(10) }
    LazyColumn(contentPadding = PaddingValues(start = 17.dp, end = 17.dp, top = 5.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your Mix", fontSize = 35.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.3).sp)
                    Text("${tracks.size} ${if (tracks.size == 1) "track" else "tracks"} · made from your library", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
                FilledTonalIconButton(onClick = { if (tracks.isNotEmpty()) onPlay(tracks.shuffled(), 0) }, modifier = Modifier.size(58.dp), shape = CircleShape) { Icon(Icons.Outlined.Shuffle, "Shuffle your library") }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Recent albums", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onNavigateLibrary) { Text("All albums") }
            }
            if (albums.isEmpty()) Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Start with a folder", fontWeight = FontWeight.SemiBold); Text(scanStatus, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
                    FilledTonalButton(onClick = onChooseFolder) { Icon(Icons.Outlined.FolderOpen, null); Spacer(Modifier.width(6.dp)); Text("Scan") }
                }
            } else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                albums.forEach { first ->
                    val albumTracks = remember(tracks, first.album, first.albumArtist) { tracks.filter { it.album == first.album && it.albumArtist == first.albumArtist } }
                    Card(onClick = { onPlay(albumTracks, 0) }, colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape(), modifier = Modifier.width(164.dp)) {
                        Column(Modifier.padding(9.dp)) {
                            AlbumTile(MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth().aspectRatio(1f), first.artworkPath)
                            Spacer(Modifier.height(8.dp))
                            Text(first.album, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(first.albumArtist, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (active != null) item {
            Card(onClick = onOpenPlayer, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), shape = sonoraCardShape()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AlbumTile(MaterialTheme.colorScheme.primary, Modifier.size(52.dp), active.artworkPath)
                    Spacer(Modifier.width(11.dp)); Column(Modifier.weight(1f)) { Text("Continue listening", color = MaterialTheme.colorScheme.onSecondaryContainer, fontSize = 10.sp); Text(active.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(active.artist, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f), fontSize = 11.sp, maxLines = 1) }
                    Icon(Icons.Outlined.PlayArrow, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
        }
        item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Recently added", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.SemiBold); TextButton(onClick = onNavigateLibrary) { Text("Browse") } } }
        if (tracks.isEmpty()) item { EmptyState("No tracks yet", "Choose a folder above. Sonora scans only the folders you grant access to.", Icons.Outlined.LibraryMusic) }
        else items(tracks.take(12), key = { "namida-${it.uri}" }) { track ->
            TrackRow(track, onClick = { onPlay(tracks, tracks.indexOf(track)) }, favorite = track.uri in favorites, onFavorite = { onFavorite(track) })
        }
    }
}

@Composable
private fun LibraryScreen(
    tracks: List<Track>, scanStatus: String, selectedTab: String, onTab: (String) -> Unit,
    search: String, onSearch: (String) -> Unit, settings: PlayerSettings, playlists: Map<String, List<String>>,
    onChooseFolder: () -> Unit, onPlay: (List<Track>, Int) -> Unit,
    onAddPlaylistTrack: (Track) -> Unit, onCreatePlaylist: () -> Unit, onPlayPlaylist: (List<String>) -> Unit, onInfoSearch: (Track) -> Unit,
    onOpenFolder: (String) -> Unit, onOpenArtist: (String) -> Unit, onOpenAlbum: (String, List<Track>) -> Unit
) {
    val tabs = buildList {
        add("Tracks")
        if (settings.artistTabEnabled) add("Artists")
        if (settings.albumTabEnabled) add("Albums")
        if (settings.playlistTabEnabled) add("Playlists")
        if (settings.folderTabEnabled) add("Folders")
        if (settings.musicInfoTabEnabled) add("Music info")
    }
    val filtered = remember(tracks, search) { tracks.filter { search.isBlank() || listOf(it.title, it.artist, it.album, it.folder).any { value -> value.contains(search, true) } } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${tracks.size} tracks", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            TextButton(onClick = onChooseFolder) { Icon(Icons.Outlined.CreateNewFolder, null, Modifier.size(16.dp)); Spacer(Modifier.width(5.dp)); Text("Add folder") }
        }
        OutlinedTextField(search, onSearch, Modifier.fillMaxWidth().padding(horizontal = 18.dp), singleLine = true, placeholder = { Text("Search this library") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, shape = sonoraCardShape())
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 14.dp, top = 10.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            tabs.forEach { tab -> FilterChip(selected = selectedTab == tab, onClick = { onTab(tab) }, label = { Text(tab) }, shape = sonoraCardShape()) }
        }
        when (selectedTab) {
            "Tracks" -> TrackList(filtered, onPlay, onAddPlaylistTrack = onAddPlaylistTrack, compact = settings.compactLibrary)
            "Artists" -> {
                val grouped = filtered.groupBy { it.artistForTab(settings) }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
                LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text(if (settings.mainArtistsOnly) "Grouped by album artist" else "Grouped by track artist", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp)) }
                    items(grouped.entries.toList(), key = { it.key }) { (name, songs) ->
                        Card(onClick = { onOpenArtist(name) }, colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                ArtistAvatar(name, MaterialTheme.colorScheme.primary, songs.firstOrNull()?.artistImagePath.orEmpty()); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(name, fontWeight = FontWeight.SemiBold); Text("${songs.size} tracks · ${songs.map { it.album }.distinct().size} releases", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }; IconButton(onClick = { onPlay(songs, 0) }) { Icon(Icons.Outlined.PlayArrow, "Play $name", tint = MaterialTheme.colorScheme.primary) }; Icon(Icons.Outlined.ChevronRight, "Open artist")
                            }
                        }
                    }
                }
            }
            "Albums" -> {
                val grouped = filtered.groupBy { it.album }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
                LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(grouped.entries.toList(), key = { it.key }) { (album, songs) ->
                        Card(onClick = { onOpenAlbum(album, songs) }, colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                AlbumTile(MaterialTheme.colorScheme.primary, Modifier.size(56.dp), songs.firstOrNull()?.artworkPath.orEmpty()); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(album, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${songs.firstOrNull()?.albumArtist?.ifBlank { songs.firstOrNull()?.artist.orEmpty() }.orEmpty()} · ${songs.size} tracks", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }; IconButton(onClick = { onPlay(songs, 0) }) { Icon(Icons.Outlined.PlayArrow, "Play $album", tint = MaterialTheme.colorScheme.primary) }; Icon(Icons.Outlined.ChevronRight, "Open album")
                            }
                        }
                    }
                }
            }
            "Playlists" -> {
                Column(Modifier.fillMaxSize()) {
                    FilledTonalButton(onClick = onCreatePlaylist, Modifier.fillMaxWidth().padding(horizontal = 18.dp)) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(5.dp)); Text("Create playlist") }
                    if (playlists.isEmpty()) EmptyState("Your playlists live here", "Create one, then add tracks from the track menu.", Icons.Outlined.QueueMusic)
                    else LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(playlists.entries.toList(), key = { it.key }) { (name, ids) ->
                            Card(onClick = { onPlayPlaylist(ids) }, colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.QueueMusic, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(25.dp)); Spacer(Modifier.width(13.dp)); Column(Modifier.weight(1f)) { Text(name, fontWeight = FontWeight.SemiBold); Text("${ids.size} tracks", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }; IconButton(onClick = { onPlayPlaylist(ids) }) { Icon(Icons.Outlined.PlayArrow, null) } }
                            }
                        }
                    }
                }
            }
            "Music info" -> {
                LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
                    item { NoticeCard("MusicBrainz lookup", "Search public artist, release, and recording entries in your browser.", Icons.Outlined.Public) }
                    items(filtered, key = { it.uri }) { track -> TrackRow(track, onClick = { onInfoSearch(track) }) }
                }
            }
            else -> {
                val folders = filtered.groupBy { it.folder }.toSortedMap(String.CASE_INSENSITIVE_ORDER)
                LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(folders.entries.toList(), key = { it.key }) { (folder, songs) ->
                        Card(onClick = { onOpenFolder(folder) }, colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(folder, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${songs.size} tracks · ${songs.map { it.album }.distinct().size} albums", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }; IconButton(onClick = { onPlay(songs, 0) }) { Icon(Icons.Outlined.PlayArrow, "Play folder", tint = MaterialTheme.colorScheme.primary) } }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumDetailScreen(
    album: String, tracks: List<Track>, settings: PlayerSettings, onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit, onOpenArtist: (String) -> Unit
) {
    val context = LocalContext.current
    val artist = tracks.firstOrNull()?.albumArtist?.takeIf { it.isNotBlank() } ?: tracks.firstOrNull()?.artist.orEmpty()
    var about by remember(album, artist) { mutableStateOf<OnlineMediaRepository.AlbumAbout?>(null) }
    var loading by remember(album, artist) { mutableStateOf(true) }
    var lookupMessage by remember(album, artist) { mutableStateOf("") }
    LaunchedEffect(album, artist) {
        loading = true
        lookupMessage = ""
        try {
            about = withContext(Dispatchers.IO) { OnlineMediaRepository.fetchAlbumAbout(context, album, artist) }
            if (about == null) lookupMessage = "No matching public album description was found."
        } catch (_: Exception) {
            about = null
            lookupMessage = "Online album details are unavailable. Your local tags and tracks are still here."
        } finally {
            loading = false
        }
    }
    val orderedTracks = remember(tracks) { tracks.sortedWith(compareBy({ it.discNumber.toIntOrNull() ?: 1 }, { it.trackNumber.substringBefore('/').toIntOrNull() ?: Int.MAX_VALUE }, { it.title.lowercase() })) }
    val contributors = remember(tracks) {
        tracks.flatMap { listOf(it.albumArtist, it.artist) }
            .flatMap { it.split(Regex("\\s*[,;&]\\s*")) }
            .map(String::trim).filter(String::isNotBlank).distinctBy(String::lowercase)
    }
    val cover = about?.imagePath?.takeIf(String::isNotBlank) ?: tracks.firstOrNull { it.artworkPath.isNotBlank() }?.artworkPath.orEmpty()
    val year = tracks.firstNotNullOfOrNull { it.year.takeIf(String::isNotBlank) } ?: "Year not tagged"
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "Back to albums") }
            Text("Album", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            IconButton(onClick = { if (orderedTracks.isNotEmpty()) onPlay(orderedTracks, 0) }, enabled = orderedTracks.isNotEmpty()) { Icon(Icons.Outlined.PlayArrow, "Play album", tint = MaterialTheme.colorScheme.primary) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = sonoraCardShape()) {
                Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), sonoraSurface()))).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    AlbumTile(MaterialTheme.colorScheme.primary, Modifier.size(132.dp), cover)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("ALBUM", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.6.sp)
                        Text(album, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 31.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { onOpenArtist(artist) }, contentPadding = PaddingValues(0.dp)) {
                            Text(artist.ifBlank { "Unknown artist" }, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text("$year · ${orderedTracks.size} tracks · ${timeLabel(orderedTracks.sumOf { it.durationMs })}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                }
            }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("ABOUT THIS ALBUM", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.4.sp)
                        when {
                            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            about != null && about!!.summary.isNotBlank() -> {
                                Text(about!!.summary, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 19.sp)
                                if (about!!.pageUrl.isNotBlank()) TextButton(onClick = { openWebPage(context, about!!.pageUrl) }) { Text("Read source: ${about!!.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            else -> Text(lookupMessage, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        }
                        if (contributors.isNotEmpty()) {
                            HorizontalDivider()
                            Text("ARTISTS & CREDITS", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.2.sp)
                            contributors.forEach { name ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Person, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
                                    Text(name, Modifier.weight(1f).padding(start = 9.dp), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(if (name.equals(artist, true)) "Album artist" else "Track artist", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("TRACKS", Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.4.sp)
                    TextButton(onClick = { if (orderedTracks.isNotEmpty()) onPlay(orderedTracks, 0) }) { Icon(Icons.Outlined.PlayArrow, null); Text("Play all") }
                }
            }
            itemsIndexed(orderedTracks, key = { _, track -> track.uri }) { index, track ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(track.trackNumber.substringBefore('/').ifBlank { (index + 1).toString() }, Modifier.width(30.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    TrackRow(track, onClick = { onPlay(orderedTracks, index) }, compact = settings.compactLibrary)
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun ArtistDetailScreen(
    artist: String, library: List<Track>, settings: PlayerSettings, onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit, onOpenAlbum: (String, List<Track>) -> Unit
) {
    val context = LocalContext.current
    val tracks = remember(library, artist, settings.mainArtistsOnly) {
        library.filter { track ->
            track.artistForTab(settings).equals(artist, true) ||
                track.albumArtist.equals(artist, true) ||
                track.artist.split(Regex("\\s*[,;&]\\s*")).any { it.equals(artist, true) }
        }
    }
    var about by remember(artist) { mutableStateOf<OnlineMediaRepository.ArtistAbout?>(null) }
    var loading by remember(artist) { mutableStateOf(true) }
    LaunchedEffect(artist) {
        loading = true
        try { about = withContext(Dispatchers.IO) { OnlineMediaRepository.fetchArtistAbout(context, artist) } }
        catch (_: Exception) { about = null }
        finally { loading = false }
    }
    val albums = remember(tracks) { tracks.groupBy { it.album }.toSortedMap(String.CASE_INSENSITIVE_ORDER) }
    val releases = remember(albums, about) {
        albums.entries.groupBy { (_, songs) ->
            val remoteType = about?.releases?.firstOrNull { it.title.equals(songs.firstOrNull()?.album, true) }?.type
            remoteType ?: when {
                songs.size <= 3 -> "Singles"
                songs.size <= 7 -> "EPs"
                else -> "Albums"
            }
        }.toSortedMap(compareBy { type -> when (type) { "Album" -> 0; "Albums" -> 0; "EP" -> 1; "EPs" -> 1; "Single" -> 2; else -> 3 } })
    }
    val heroImage = about?.imagePath?.takeIf { it.isNotBlank() }
        ?: tracks.firstOrNull { it.artistImagePath.isNotBlank() }?.artistImagePath.orEmpty()
    val image by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = heroImage) {
        value = heroImage.takeIf(String::isNotBlank)?.let { path -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() } }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "Back to artists") }
            Text("Artist", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            IconButton(onClick = { if (tracks.isNotEmpty()) onPlay(tracks, 0) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Outlined.PlayArrow, "Play artist", tint = MaterialTheme.colorScheme.primary) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(220.dp).clip(sonoraCardShape()).background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f), MaterialTheme.colorScheme.tertiary.copy(alpha = 0.62f), sonoraSurface())))) {
                    if (image != null) Image(image!!.asImageBitmap(), "Photo of $artist", Modifier.fillMaxSize().alpha(0.66f), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.76f)))))
                    Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                        Text("ARTIST", color = Color.White.copy(alpha = 0.82f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                        Text(artist, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 33.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${albums.size} releases · ${tracks.size} songs", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("ABOUT", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.4.sp)
                        when {
                            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            !about?.summary.isNullOrBlank() -> Text(about!!.summary, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 19.sp)
                            else -> Text("Artist details are unavailable right now. Your local releases and songs are still available below.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        }
                        if (!about?.pageUrl.isNullOrBlank()) TextButton(onClick = { openWebPage(context, about!!.pageUrl) }) { Text("Read artist profile") }
                    }
                }
            }
            if (tracks.isNotEmpty()) item {
                FilledTonalButton(onClick = { onPlay(tracks, 0) }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.PlayArrow, null); Spacer(Modifier.width(7.dp)); Text("Play songs by $artist", maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            releases.forEach { (type, entries) ->
                item(key = "release-section-$type") {
                    Text(type.uppercase(), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.4.sp)
                }
                items(entries, key = { (album, _) -> "artist-release-$type-$album" }) { (album, songs) ->
                    Card(onClick = { onOpenAlbum(album, songs) }, colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            AlbumTile(MaterialTheme.colorScheme.primary, Modifier.size(56.dp), songs.firstOrNull()?.artworkPath.orEmpty())
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(album, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val releaseYear = about?.releases?.firstOrNull { it.title.equals(album, true) }?.year
                                    ?.takeIf(String::isNotBlank) ?: songs.firstOrNull { it.year.isNotBlank() }?.year.orEmpty()
                                Text(listOfNotNull(releaseYear.takeIf(String::isNotBlank), "${songs.size} ${if (songs.size == 1) "song" else "songs"}").joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                            }
                            Icon(Icons.Outlined.ChevronRight, "Open $album")
                        }
                    }
                }
            }
            item { Text("SONGS", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.4.sp) }
            itemsIndexed(tracks, key = { _, track -> track.uri }) { index, track ->
                TrackRow(track, onClick = { onPlay(tracks, index) }, compact = settings.compactLibrary)
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun TrackList(tracks: List<Track>, onPlay: (List<Track>, Int) -> Unit, favorite: Set<String> = emptySet(), onFavorite: ((Track) -> Unit)? = null, onAddPlaylistTrack: ((Track) -> Unit)? = null, compact: Boolean = false) {
    if (tracks.isEmpty()) EmptyState("Nothing to show", "Scan a folder with audio files, or change the search.", Icons.Outlined.MusicNote)
    else LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(tracks, key = { it.uri }) { track -> TrackRow(track, onClick = { onPlay(tracks, tracks.indexOf(track)) }, favorite = track.uri in favorite, onFavorite = { onFavorite?.invoke(track) }, onAddToPlaylist = if (onAddPlaylistTrack != null) ({ onAddPlaylistTrack(track) }) else null, compact = compact) }
    }
}

@Composable
private fun FolderDetailScreen(folder: String, tracks: List<Track>, onBack: () -> Unit, onPlay: (List<Track>, Int) -> Unit) {
    val context = LocalContext.current
    var about by remember(folder) { mutableStateOf<OnlineMediaRepository.FolderAbout?>(null) }
    var loading by remember(folder) { mutableStateOf(true) }
    var error by remember(folder) { mutableStateOf("") }
    LaunchedEffect(folder, tracks.map { it.uri }) {
        loading = true
        error = ""
        try { about = withContext(Dispatchers.IO) { OnlineMediaRepository.fetchFolderAbout(folder, tracks) } }
        catch (failure: Exception) { error = failure.message ?: "Online details are unavailable"; about = null }
        finally { loading = false }
    }
    val duration = tracks.sumOf { it.durationMs }
    val metadataYear = tracks.mapNotNull { it.year.toIntOrNull() }.minOrNull()
    val modifiedDate = tracks.map { it.fileModifiedMs }.filter { it > 0 }.minOrNull()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "Back to folders") }
            Text(folder.substringAfterLast("/"), Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { if (tracks.isNotEmpty()) onPlay(tracks, 0) }, enabled = tracks.isNotEmpty()) { Icon(Icons.Outlined.PlayArrow, "Play folder", tint = MaterialTheme.colorScheme.primary) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(folder, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("FOLDER OVERVIEW", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    InfoLine("Tracks", tracks.size.toString())
                    InfoLine("Albums", tracks.map { it.album }.distinct().size.toString())
                    InfoLine("Artists", tracks.map { it.albumArtist }.distinct().size.toString())
                    InfoLine("Listening time", timeLabel(duration))
                    InfoLine("Year", metadataYear?.toString() ?: about?.releaseDate?.take(4)?.takeIf { it.isNotBlank() } ?: "No year in tags or public data")
                    val dateText = modifiedDate?.let { java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(java.util.Date(it)) } ?: "Not reported by storage"
                    InfoLine("Files last modified", dateText)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ABOUT", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    when {
                        loading -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Looking up related artist information…", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
                        about != null -> {
                            Text(about!!.subject, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            Text(about!!.summary, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
                            TextButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(about!!.pageUrl))) } }) { Text("Read source") }
                        }
                        error.isNotBlank() -> Text("${error}. Folder details still use your local tags above.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        else -> Text("No matching public profile was found.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) { Text("Songs", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 17.sp); Text("${tracks.size} tracks", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
            tracks.forEachIndexed { index, track -> TrackRow(track, onClick = { onPlay(tracks, index) }) }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun AssetStudioScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var slot by remember { mutableStateOf(CustomAssetStore.slots.first()) }
    var sourcePath by remember(slot) { mutableStateOf(File(context.filesDir, "custom_assets/${slot.lowercase().replace(Regex("[^a-z]+"), "_")}_source").absolutePath.takeIf { File(it).exists() }.orEmpty()) }
    var zoom by remember(slot) { mutableFloatStateOf(1f) }
    var focusX by remember(slot) { mutableFloatStateOf(0.5f) }
    var focusY by remember(slot) { mutableFloatStateOf(0.5f) }
    var status by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { sourcePath = CustomAssetStore.import(context, slot, uri).absolutePath; status = "Image loaded. Adjust the crop, then apply it." }
            .onFailure { status = it.message ?: "Could not open that image" }
    }
    val sourceBitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = sourcePath, key2 = revision) {
        value = if (sourcePath.isBlank()) null else withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(sourcePath) }.getOrNull() }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, "Back to themes") }
            Column { Text("Asset Studio", fontWeight = FontWeight.SemiBold, fontSize = 21.sp); Text("Crop, resize and replace interface artwork", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Text("ASSET SLOT", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 10.sp, letterSpacing = 1.2.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                CustomAssetStore.slots.forEach { choice -> FilterChip(selected = slot == choice, onClick = { slot = choice; status = "" }, label = { Text(choice) }) }
            }
            Box(Modifier.fillMaxWidth().heightIn(max = 360.dp).aspectRatio(if (slot == "Background") 0.62f else 1f).clip(sonoraCardShape()).background(sonoraSurface()), contentAlignment = Alignment.Center) {
                if (sourceBitmap != null) Image(sourceBitmap!!.asImageBitmap(), "Crop preview for $slot", Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = (0.5f - focusX) * with(density) { 70.dp.toPx() }, translationY = (0.5f - focusY) * with(density) { 70.dp.toPx() }), contentScale = ContentScale.Crop)
                else {
                    val savedPath = remember(slot, revision) { CustomAssetStore.path(context, slot) }
                    val saved by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = savedPath) { value = if (savedPath.isBlank()) null else withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(savedPath) }.getOrNull() } }
                    if (saved != null) Image(saved!!.asImageBitmap(), "Current $slot", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else EmptyState("No custom $slot", "Choose an image. The preview will use a centered crop.", Icons.Outlined.Image)
                }
            }
            if (sourceBitmap != null) {
                TuningSlider("Crop zoom", "Pinch-style zoom before saving", zoom, 1f, 3f, "${"%.1f".format(zoom)}×") { zoom = it }
                TuningSlider("Horizontal focus", "Move the crop window left or right", focusX, 0f, 1f, "${(focusX * 100).roundToInt()}%") { focusX = it }
                TuningSlider("Vertical focus", "Move the crop window up or down", focusY, 0f, 1f, "${(focusY * 100).roundToInt()}%") { focusY = it }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker.launch(arrayOf("image/*")) }, Modifier.weight(1f)) { Icon(Icons.Outlined.FileUpload, null); Spacer(Modifier.width(5.dp)); Text("Choose image") }
                Button(onClick = { runCatching { CustomAssetStore.saveCrop(context, slot, zoom, focusX, focusY); revision++; status = "Applied $slot" }.onFailure { status = it.message ?: "Could not apply image" } }, Modifier.weight(1f), enabled = sourceBitmap != null) { Icon(Icons.Outlined.Check, null); Spacer(Modifier.width(5.dp)); Text("Apply crop") }
            }
            OutlinedButton(onClick = { CustomAssetStore.reset(context, slot); sourcePath = ""; revision++; status = "Restored the theme default for $slot" }, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Restore, null); Spacer(Modifier.width(6.dp)); Text("Reset this asset") }
            if (status.isNotBlank()) Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            NoticeCard("Saved crop sizes", "Backgrounds are resized to portrait 1080 × 1920. Icons, album placeholders and progress thumbs are resized to 512 × 512. The original source image stays in app storage so you can adjust it again.", Icons.Outlined.Info)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TrackRow(track: Track, onClick: () -> Unit, favorite: Boolean = false, onFavorite: (() -> Unit)? = null, onAddToPlaylist: (() -> Unit)? = null, compact: Boolean = false) {
    val haptics = LocalHapticFeedback.current
    val hapticsEnabled = LocalSonoraHaptics.current
    Row(Modifier.fillMaxWidth().clip(sonoraCardShape()).background(sonoraTrackRowColor()).clickable { if (hapticsEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); onClick() }.animateContentSize().padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AlbumTile(MaterialTheme.colorScheme.primary, Modifier.size(if (compact) 36.dp else 47.dp), track.artworkPath)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${track.artist}  ·  ${track.album}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(track.durationLabel(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 6.dp))
        if (onFavorite != null) IconButton(onClick = onFavorite, modifier = Modifier.size(34.dp)) { Icon(if (favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, null, tint = if (favorite) Color(0xFFFF8FAB) else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
        if (onAddToPlaylist != null) IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(34.dp)) { Icon(Icons.Outlined.MoreVert, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
    }
}

@Composable
private fun EqScreen(settings: PlayerSettings, update: (PlayerSettings) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text("Studio EQ", fontSize = 23.sp, fontWeight = FontWeight.SemiBold); Text("${settings.eq.size} bands · processed in the PCM path (up to 64)", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
                Switch(checked = settings.eqEnabled, onCheckedChange = { update(settings.copy(eqEnabled = it, directOutput = if (it) false else settings.directOutput)) })
            }
        }
        if (settings.directOutput) item { NoticeCard("Direct output is on", "The EQ is bypassed so the app does not change the PCM samples. Turn off direct output to use effects.", Icons.Outlined.Info) }
        item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                EqPresets.keys.forEach { name -> FilterChip(selected = settings.eqPreset == name, onClick = { update(settings.copy(eqPreset = name, eq = EqPresets[name]!!, eqFrequenciesHz = DefaultEqFrequencies, eqBandQ = List(10) { 1f }, eqBandTypes = List(10) { "Bell" }, eqEnabled = name != "Flat", directOutput = false)) }, label = { Text(name) }) }
            }
        }
        item {
            val graphColor = MaterialTheme.colorScheme.primary
            Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row { Text("FREQUENCY RESPONSE", fontSize = 10.sp, letterSpacing = 1.4.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f)); Text(if (settings.eqEnabled) "ON" else "BYPASS", fontSize = 10.sp, color = MaterialTheme.colorScheme.primary) }
                    Column(Modifier.height(140.dp).fillMaxWidth()) {
                        val points = settings.eq.indices.map { i ->
                            val frequency = settings.eqFrequenciesHz.getOrElse(i) { DefaultEqFrequencies.getOrElse(i) { 1000f } }.coerceIn(20f, 20000f)
                            Offset((ln(frequency / 20f) / ln(1000f)).coerceIn(0f, 1f), settings.eq[i])
                        }.sortedBy { it.x }
                        Canvas(Modifier.fillMaxSize()) {
                            val mid = size.height / 2f
                            drawLine(Color.White.copy(alpha = 0.12f), Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
                            points.zipWithNext().forEach { (a, b) ->
                                drawLine(graphColor, Offset(a.x * size.width, mid - a.y * size.height / 16f), Offset(b.x * size.width, mid - b.y * size.height / 16f), 3.dp.toPx(), cap = StrokeCap.Round)
                            }
                            points.forEach { p -> drawCircle(graphColor, 4.dp.toPx(), Offset(p.x * size.width, mid - p.y * size.height / 16f)) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("+12 dB", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp); Text("0", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp); Text("−12 dB", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp) }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("FILTER BANDS", modifier = Modifier.weight(1f), fontSize = 11.sp, letterSpacing = 1.1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(enabled = settings.eq.size < 64, onClick = {
                    val frequencies = settings.eqFrequenciesHz.take(settings.eq.size).ifEmpty { DefaultEqFrequencies }
                    val sorted = frequencies.sorted()
                    val bounds = listOf(20f) + sorted + 20000f
                    val gap = bounds.zipWithNext().maxByOrNull { (a, b) -> ln(b / a) }
                    val frequency = gap?.let { sqrt(it.first * it.second) } ?: 1000f
                    val oldEntries = settings.eq.indices.map { i ->
                        Triple(settings.eqFrequenciesHz.getOrElse(i) { DefaultEqFrequencies.getOrElse(i) { 1000f } }, settings.eq[i], i)
                    }
                    val inserted = (oldEntries + Triple(frequency, 0f, -1)).sortedBy { it.first }
                    update(settings.copy(eq = inserted.map { it.second }, eqFrequenciesHz = inserted.map { it.first },
                        eqBandQ = inserted.map { if (it.third < 0) 1f else settings.eqBandQ.getOrElse(it.third) { 1f } },
                        eqBandTypes = inserted.map { if (it.third < 0) "Bell" else settings.eqBandTypes.getOrElse(it.third) { "Bell" } },
                        eqPreset = "Custom", eqEnabled = true, directOutput = false))
                }) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(4.dp)); Text("Add band") }
            }
        }
        items(settings.eq.size) { index ->
            Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    val frequency = settings.eqFrequenciesHz.getOrElse(index) { DefaultEqFrequencies.getOrElse(index) { 1000f } }.coerceIn(20f, 20000f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${frequencyLabel(frequency)} · ${settings.eqBandTypes.getOrElse(index) { "Bell" }}", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("${settings.eq[index].formatDb()} dB", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                        IconButton(enabled = settings.eq.size > 1, onClick = {
                            update(settings.copy(eq = settings.eq.filterIndexed { i, _ -> i != index },
                                eqFrequenciesHz = settings.eqFrequenciesHz.filterIndexed { i, _ -> i != index },
                                eqBandQ = settings.eqBandQ.filterIndexed { i, _ -> i != index },
                                eqBandTypes = settings.eqBandTypes.filterIndexed { i, _ -> i != index }, eqPreset = "Custom"))
                        }) { Icon(Icons.Outlined.Delete, "Remove band") }
                    }
                    Slider(value = (ln(frequency / 20f) / ln(1000f)).coerceIn(0f, 1f), onValueChange = { normalized ->
                        val newFrequency = 20f * 1000f.pow(normalized)
                        val entries = settings.eq.indices.map { i ->
                            Pair(if (i == index) newFrequency else settings.eqFrequenciesHz.getOrElse(i) { DefaultEqFrequencies.getOrElse(i) { 1000f } }, i)
                        }.sortedBy { it.first }
                        update(settings.copy(eqFrequenciesHz = entries.map { it.first }, eq = entries.map { settings.eq[it.second] },
                            eqBandQ = entries.map { settings.eqBandQ.getOrElse(it.second) { 1f } }, eqBandTypes = entries.map { settings.eqBandTypes.getOrElse(it.second) { "Bell" } }, eqPreset = "Custom"))
                    }, enabled = !settings.directOutput)
                    Slider(value = settings.eq[index], onValueChange = { value -> update(settings.copy(eq = settings.eq.toMutableList().also { it[index] = value }, eqPreset = "Custom", eqEnabled = true, directOutput = false)) }, valueRange = -12f..12f, enabled = !settings.directOutput)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Bell", "Low shelf", "High shelf").forEach { type ->
                            FilterChip(selected = settings.eqBandTypes.getOrElse(index) { "Bell" } == type, onClick = {
                                update(settings.copy(eqBandTypes = settings.eqBandTypes.toMutableList().also { while (it.size <= index) it.add("Bell"); it[index] = type }, eqEnabled = true, eqPreset = "Custom", directOutput = false))
                            }, label = { Text(type, fontSize = 10.sp) })
                        }
                    }
                    Text("Q ${settings.eqBandQ.getOrElse(index) { 1f }.formatQ()}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    Slider(value = settings.eqBandQ.getOrElse(index) { 1f }, onValueChange = { q -> update(settings.copy(eqBandQ = settings.eqBandQ.toMutableList().also { while (it.size <= index) it.add(1f); it[index] = q }, eqPreset = "Custom")) }, valueRange = 0.25f..4f, enabled = !settings.directOutput)
                }
            }
        }
        item { SectionTitle("Tone & channel") }
        item { TuningSlider("Preamp", "Headroom before EQ · protects against clipping", settings.preampDb, -12f, 6f, "%.1f dB".format(settings.preampDb), !settings.directOutput) { update(settings.copy(preampDb = it, eqEnabled = true)) } }
        item { TuningSlider("Bass lift", "Low frequency lift centered near 72 Hz", settings.bassBoostDb, 0f, 12f, "+%.1f dB".format(settings.bassBoostDb), !settings.directOutput) { update(settings.copy(bassBoostDb = it, eqEnabled = true)) } }
        item { TuningSlider("Stereo width", "0 = mono · 1 = original · 2 = wider", settings.stereoWidth, 0f, 2f, "%.2f×".format(settings.stereoWidth), !settings.directOutput) { update(settings.copy(stereoWidth = it)) } }
        item { TuningSlider("Balance", "Left to right channel balance", settings.balance, -1f, 1f, if (settings.balance < 0) "L %.0f%%".format(-settings.balance * 100) else "R %.0f%%".format(settings.balance * 100), !settings.directOutput) { update(settings.copy(balance = it)) } }
        item { ToggleCard("Peak limiter", "Hard ceiling at −0.0003 dBFS", settings.limiter, !settings.directOutput) { update(settings.copy(limiter = it)) } }
        item { ToggleCard("Mono fold-down", "Sum left and right to centered mono", settings.mono, !settings.directOutput) { update(settings.copy(mono = it)) } }
        item { ToggleCard("Invert phase", "Invert waveform polarity on both channels", settings.invertPhase, !settings.directOutput) { update(settings.copy(invertPhase = it)) } }
        item { Spacer(Modifier.height(6.dp)) }
    }
}

@Composable
private fun ThemeScreen(settings: PlayerSettings, update: (PlayerSettings) -> Unit, onOpenAssets: () -> Unit) {
    val swatches = listOf(0xFF5269D8, 0xFFC9A7FF, 0xFF8DD9C5, 0xFFFF9EAE, 0xFFFFC875, 0xFF8BB9FF, 0xFFE2A4FF, 0xFFFFA873, 0xFFB7D987)
    val presets = listOf("Pixel", "Material Expressive", "Namida", "Frutiger Aero", "Windows Aero", "Fluent", "Spotify", "Apple Music", "YouTube Music", "Nothing", "Winamp Classic", "Retro", "Vaporwave", "Minimal", "Y2K", "Modern", "AMOLED")
    LazyColumn(contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item { Text("Your listening room", fontSize = 24.sp, fontWeight = FontWeight.SemiBold); Text("Choose a complete visual language. Each style changes layout, shape, surfaces, controls, and motion.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
        item { FilledTonalButton(onClick = onOpenAssets, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Image, null); Spacer(Modifier.width(8.dp)); Text("Open Asset Studio") } }
        item { Text("VISUAL STYLES", fontSize = 10.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp) }
        items(presets) { preset -> ThemePreviewCard(preset, settings.themePreset == preset) { update(settings.copy(themePreset = preset)) } }
        item {
            Text("Appearance", fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("System", "Light", "Dark").forEach { mode -> FilterChip(selected = settings.themeMode == mode, onClick = { update(settings.copy(themeMode = mode, darkTheme = mode == "Dark")) }, label = { Text(mode) }) }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Accent color", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        swatches.forEach { value ->
                            Box(Modifier.size(30.dp).clip(CircleShape).background(Color(value.toInt())).clickable { update(settings.copy(accent = value, dynamicColor = false)) }, contentAlignment = Alignment.Center) {
                                if (settings.accent == value) Icon(Icons.Outlined.Check, null, tint = Color(0xFF17131D), modifier = Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
        item { ToggleCard("Wallpaper colors", "Pixel style only · Android 12+ dynamic color", settings.dynamicColor, settings.themePreset == "Pixel") { update(settings.copy(dynamicColor = it)) } }
        item { SectionTitle("Motion & artwork") }
        item { ToggleCard("Parallax artwork", "Subtle depth on the home screen", settings.parallax, !settings.reduceMotion) { update(settings.copy(parallax = it)) } }
        item { ToggleCard("Blur artwork backdrop", "Soft color wash behind the player", settings.blurArtwork) { update(settings.copy(blurArtwork = it)) } }
        item { ToggleCard("Frosted glass surfaces", "Use translucent surface layers with Aero themes", settings.frostedGlass) { update(settings.copy(frostedGlass = it)) } }
        item { ToggleCard("Reduce motion", "Turn off decorative movement", settings.reduceMotion) { update(settings.copy(reduceMotion = it, parallax = if (it) false else settings.parallax)) } }
        item { SectionTitle("Typography") }
        item { TuningSlider("Text size", "Adjusts the full interface · system text size still applies", settings.textScale, 0.85f, 1.30f, "${(settings.textScale * 100).roundToInt()}%") { update(settings.copy(textScale = it)) } }
        item { TuningSlider("Corner radius", "Set the rounding used on app cards", settings.cornerRadiusDp.toFloat(), 8f, 32f, "${settings.cornerRadiusDp} dp") { update(settings.copy(cornerRadiusDp = it.roundToInt())) } }
        item { ToggleCard("Navigation labels", "Show names beside the bottom navigation icons", settings.showNavigationLabels) { update(settings.copy(showNavigationLabels = it)) } }
    }
}

@Composable
private fun ThemePreviewCard(style: String, selected: Boolean, onSelect: () -> Unit) {
    val accent = when (style) {
        "Pixel" -> Color(0xFFB8C6FF)
        "Material Expressive" -> Color(0xFFD0BCFF)
        "Namida" -> Color(0xFF78AFA3)
        "Frutiger Aero" -> Color(0xFF25BFCB)
        "Windows Aero" -> Color(0xFF4A9FE7)
        "Fluent" -> Color(0xFF7AB8FF)
        "Spotify" -> Color(0xFF1ED760)
        "Apple Music" -> Color(0xFFFF5668)
        "YouTube Music" -> Color(0xFFFF3838)
        "Nothing" -> Color(0xFFFF3B30)
        "Winamp Classic" -> Color(0xFFB5F35D)
        "Y2K" -> Color(0xFFEC71D2)
        "Vaporwave" -> Color(0xFFFF8ADE)
        "Retro" -> Color(0xFFFFC078)
        "AMOLED" -> Color(0xFFC0C0D2)
        else -> MaterialTheme.colorScheme.primary
    }
    val base = when (style) {
        "Frutiger Aero" -> Color(0xFFBCEFF0)
        "Material Expressive" -> Color(0xFF2D2537)
        "Windows Aero" -> Color(0xFFCCE7FF)
        "Namida" -> Color(0xFFE7ECE8)
        "Apple Music" -> Color(0xFFFAE3E6)
        "YouTube Music" -> Color(0xFF252020)
        "Spotify", "Nothing", "Winamp Classic", "AMOLED" -> Color(0xFF111411)
        "Y2K" -> Color(0xFFFFD1F2)
        "Vaporwave" -> Color(0xFF211635)
        "Retro" -> Color(0xFF302316)
        "Minimal" -> Color(0xFFE5E5E5)
        "Modern" -> Color(0xFF293033)
        else -> Color(0xFF25272D)
    }
    val previewShape = RoundedCornerShape(when (style) {
        "Frutiger Aero", "Y2K", "Vaporwave" -> 27.dp
        "Pixel" -> 22.dp
        "Material Expressive" -> 25.dp
        "Apple Music" -> 20.dp
        "Namida", "Modern" -> 15.dp
        "Retro" -> 4.dp
        "Windows Aero", "Fluent" -> 11.dp
        "Spotify", "YouTube Music", "Minimal" -> 8.dp
        else -> 3.dp
    })
    val description = when (style) {
        "Pixel" -> "Expressive Material 3, pill navigation, tactile cards, and wallpaper color."
        "Material Expressive" -> "Bold M3 color, playful hero moments, generous shapes, and springy transitions."
        "Namida" -> "Artwork-first mix shelves, a compact library, and balanced dense lists."
        "Frutiger Aero" -> "Aqua gradients, floating glass panels, bubble highlights, and slow parallax."
        "Windows Aero" -> "Blue glass panes, fine chrome edges, compact controls, and layered depth."
        "Fluent" -> "Acrylic layers, cool light, restrained borders, and quiet motion."
        "Spotify" -> "Near-black surfaces, green active states, and compact listening rows."
        "Apple Music" -> "Album-led layouts, soft rose accents, and rounded transport controls."
        "YouTube Music" -> "Bold dark surfaces, red play actions, and large cover art."
        "Nothing" -> "Monochrome panels, hard geometry, signal red, and sparse labels."
        "Winamp Classic" -> "Squared meters, dense rows, phosphor green, and mono labels."
        "Minimal" -> "Low-noise surfaces, straight hierarchy, and reduced decoration."
        "Y2K" -> "Glossy candy gradients, chrome-like pills, and bright accents."
        "Vaporwave" -> "Neon dusk gradients, horizon lines, and dreamy album art framing."
        "Retro" -> "Warm paper tones, compact album shelves, and squared vintage controls."
        "AMOLED" -> "Black canvas, high contrast, and restrained color for OLED screens."
        else -> "Graphite surfaces, subtle motion, and adaptable accent color."
    }
    Card(onClick = onSelect, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (selected) accent.copy(alpha = 0.13f) else sonoraSurface()), shape = sonoraCardShape()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(style, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    if (selected) Icon(Icons.Outlined.CheckCircle, "Selected", tint = accent, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.height(3.dp))
                Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, lineHeight = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(width = 98.dp, height = 72.dp).clip(previewShape).background(Brush.linearGradient(listOf(base, base.copy(alpha = 0.7f), accent.copy(alpha = 0.28f)))), contentAlignment = Alignment.Center) {
                Column(Modifier.fillMaxWidth(0.82f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(3) { i -> Box(Modifier.weight(1f).height(if (style == "Winamp Classic") 11.dp else 15.dp).clip(if (style in setOf("Pixel", "Frutiger Aero", "Y2K")) CircleShape else RoundedCornerShape(4.dp)).background(if (i == 1) accent else Color.White.copy(alpha = 0.18f))) }
                    }
                    Box(Modifier.fillMaxWidth().height(26.dp).clip(previewShape).background(Color.White.copy(alpha = if (style == "Frutiger Aero" || style == "Windows Aero") 0.35f else 0.12f))) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.size(17.dp).clip(if (style == "Namida") RoundedCornerShape(4.dp) else CircleShape).background(Brush.linearGradient(listOf(accent, Color.White.copy(alpha = 0.65f)))))
                            Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
                            Box(Modifier.size(12.dp).clip(CircleShape).background(accent))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    settings: PlayerSettings, update: (PlayerSettings) -> Unit, scanStatus: String, trackCount: Int,
    roots: List<String>, onChooseFolder: () -> Unit, onRescanFolder: (String) -> Unit, onForgetFolder: (String) -> Unit,
    onRescanAll: () -> Unit, onRebuildLibrary: () -> Unit, onExportData: () -> Unit, onImportData: () -> Unit, onRescanLyrics: () -> Unit,
    player: Player?, onShare: () -> Unit, onShowQueue: () -> Unit, onOpenTheme: () -> Unit, onDeletePlaylists: () -> Unit,
    onOpenAssets: () -> Unit, allTracks: List<Track>
) {
    val context = LocalContext.current
    var usb by remember(context) { mutableStateOf(usbRoute(context)) }
    var section by remember { mutableStateOf("Library") }
    var forgetCandidate by remember { mutableStateOf<String?>(null) }
    var confirmRebuild by remember { mutableStateOf(false) }
    var confirmDeletePlaylists by remember { mutableStateOf(false) }
    var showFolderTabs by remember { mutableStateOf(false) }
    var recentHistory by remember(context) { mutableStateOf(LibraryRepository.queueHistory(context)) }
    val settingsScroll = rememberScrollState()
    LaunchedEffect(context) { while (true) { usb = usbRoute(context); delay(1500) } }
    LaunchedEffect(context, settings.showQueueHistory) { while (settings.showQueueHistory) { recentHistory = LibraryRepository.queueHistory(context); delay(1800) } }
    val sections = listOf("Library", "Audio", "Fades", "Artwork", "Lyrics", "Discord", "Last.fm", "Appearance", "Navigation", "Music management", "Behavior", "Playback", "Data", "Track info")
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
            Text("Settings", fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
            Text("A detailed control room for Sonora", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            sections.forEach { name -> FilterChip(selected = section == name, onClick = { section = name }, label = { Text(name) }) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize().verticalScroll(settingsScroll).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            val sectionDescription = when (section) {
                "Library" -> "Folders, organization, and browsing"
                "Audio" -> "Output routing and signal processing"
                "Fades" -> "Transitions are opt-in and start at zero"
                "Artwork" -> "Choose what Sonora finds online"
                "Lyrics" -> "Fetch, save, and read lyrics"
                "Discord" -> "Choose what a listening status may reveal"
                "Last.fm" -> "Link a scrobble account"
                "Appearance" -> "Choose a style and tune the interface"
                "Navigation" -> "Arrange your destinations"
                "Music management" -> "Set metadata and library rules"
                "Behavior" -> "Tune interaction feedback"
                "Playback" -> "Queue, sharing, and player behavior"
                "Data" -> "Back up settings and playlists"
                else -> "Technical details shown for the current song"
            }
            val sectionIcon = when (section) {
                "Library" -> Icons.Outlined.LibraryMusic
                "Audio" -> Icons.Outlined.GraphicEq
                "Fades" -> Icons.Outlined.AutoMode
                "Artwork" -> Icons.Outlined.Image
                "Lyrics" -> Icons.Outlined.Lyrics
                "Discord", "Last.fm" -> Icons.Outlined.MusicNote
                "Appearance" -> Icons.Outlined.Palette
                "Navigation" -> Icons.Outlined.Navigation
                "Music management" -> Icons.Outlined.Tune
                "Behavior" -> Icons.Outlined.TouchApp
                "Playback" -> Icons.Outlined.PlayCircle
                "Data" -> Icons.Outlined.Backup
                else -> Icons.Outlined.Info
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), shape = sonoraCardShape()) {
                Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(sectionIcon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(section, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(sectionDescription, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            when (section) {
                "Library" -> {
                    Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("Music folders · ${trackCount} tracks", fontWeight = FontWeight.SemiBold)
                            Text(scanStatus, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Button(onClick = onChooseFolder, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(7.dp)); Text("Add or scan a folder") }
                            if (roots.isEmpty()) Text("No folders saved yet. Select a folder to grant Sonora read access.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                            roots.forEach { root ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(8.dp))
                                    Text(folderLabel(root), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
                                    TextButton(onClick = { onRescanFolder(root) }) { Text("Rescan") }
                                    IconButton(onClick = { forgetCandidate = root }) { Icon(Icons.Outlined.DeleteOutline, "Remove folder", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                    ToggleCard("Scan nested folders", "Include subfolders beneath every selected music folder", settings.scanSubfolders) { update(settings.copy(scanSubfolders = it)) }
                    ToggleCard("Main album artists only", "Group Artists by album artist instead of every track artist", settings.mainArtistsOnly) { update(settings.copy(mainArtistsOnly = it)) }
                    ToggleCard("Compact library rows", "Fit more songs, artists, and albums on screen", settings.compactLibrary) { update(settings.copy(compactLibrary = it)) }
                    NoticeCard("Private folder access", "Sonora scans only folders you choose. Rescan a saved folder here or remove it from the library.", Icons.Outlined.Info)
                }
                "Audio" -> {
                    Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.Usb, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(9.dp)); Text("USB DAC route", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Text(if (usb.first) "CONNECTED" else "NOT SEEN", color = if (usb.first) Color(0xFF89D9BB) else Color(0xFFF1B971), fontSize = 9.sp, fontWeight = FontWeight.Bold) }
                            Text(usb.second, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                        }
                    }
                    ToggleCard("Direct, unprocessed output", "Bypass Sonora EQ, fades, volume scaling, and DSP. Android or a DAC may still resample; this does not prove bit-perfect output.", settings.directOutput) { update(settings.copy(directOutput = it, eqEnabled = if (it) false else settings.eqEnabled)) }
                    ToggleCard("Configurable equalizer", "Changes PCM samples and disables direct output", settings.eqEnabled, !settings.directOutput) { update(settings.copy(eqEnabled = it, directOutput = if (it) false else settings.directOutput)) }
                    TuningSlider("Preamp", "Digital headroom before EQ", settings.preampDb, -12f, 6f, "%.1f dB".format(settings.preampDb), !settings.directOutput) { update(settings.copy(preampDb = it)) }
                    TuningSlider("Bass boost", "Low frequency lift", settings.bassBoostDb, 0f, 12f, "+%.1f dB".format(settings.bassBoostDb), !settings.directOutput) { update(settings.copy(bassBoostDb = it)) }
                    TuningSlider("Stereo width", "0 = mono · 1 = original · 2 = wider", settings.stereoWidth, 0f, 2f, "%.2f×".format(settings.stereoWidth), !settings.directOutput) { update(settings.copy(stereoWidth = it)) }
                    TuningSlider("Left / right balance", "Center or shift toward one channel", settings.balance, -1f, 1f, "%.2f".format(settings.balance), !settings.directOutput) { update(settings.copy(balance = it)) }
                    ToggleCard("Peak limiter", "Prevent peaks from exceeding the digital ceiling", settings.limiter, !settings.directOutput) { update(settings.copy(limiter = it)) }
                    ToggleCard("Mono fold-down", "Sum left and right channels", settings.mono, !settings.directOutput) { update(settings.copy(mono = it)) }
                    ToggleCard("Invert phase", "Invert waveform polarity", settings.invertPhase, !settings.directOutput) { update(settings.copy(invertPhase = it)) }
                    SectionTitle("Devices & background playback")
                    ToggleCard("Normalize loudness", "Match perceived track loudness when supported · default off", settings.normalizeAudio, !settings.directOutput) { update(settings.copy(normalizeAudio = it, directOutput = if (it) false else settings.directOutput)) }
                    ToggleCard("Allow phone speaker playback", "Play through Android's default speaker when no headphones or DAC are connected", settings.allowSpeakerPlayback) { update(settings.copy(allowSpeakerPlayback = it)) }
                    ToggleCard("Keep playing when the app closes", "Keep the media session and audio service running in the background", settings.keepPlayingInBackground) { update(settings.copy(keepPlayingInBackground = it)) }
                    ToggleCard("Persistent shuffle", "Restore shuffle when Sonora reconnects to playback", settings.persistentShuffle) { update(settings.copy(persistentShuffle = it)); if (it) player?.shuffleModeEnabled = true }
                    ToggleCard("Queue history", "Remember recently played tracks on this device", settings.showQueueHistory) { update(settings.copy(showQueueHistory = it)) }
                    TuningSlider("Crossfade duration", "Sets paired fade edges; true overlapping crossfade needs a mixer", settings.crossfadeMs / 1000f, 0f, 12f, "%.1f s".format(settings.crossfadeMs / 1000f)) { update(settings.copy(crossfadeMs = (it * 1000).toInt(), fadeInMs = (it * 1000).toInt(), fadeOutMs = (it * 1000).toInt())) }
                    ToggleCard("Chromecast / device casting", "Enable cast controls · Google Cast SDK is not connected in this build", settings.castEnabled) { update(settings.copy(castEnabled = it)) }
                    ToggleCard("Listening party", "Enable synchronized remote listening · requires a party service", settings.listeningPartyEnabled) { update(settings.copy(listeningPartyEnabled = it)) }
                    TextButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Outlined.BatteryChargingFull, null); Spacer(Modifier.width(6.dp)); Text("Battery optimization settings") }
                    NoticeCard("Loudness normalization", "Normalization is saved as a preference but ReplayGain / loudness analysis is not wired to the audio path yet.", Icons.Outlined.Info)
                }
                "Fades" -> {
                    TuningSlider("Fade in", "At playback start and track changes · default off", settings.fadeInMs / 1000f, 0f, 12f, "%.1f s".format(settings.fadeInMs / 1000f), !settings.directOutput) { update(settings.copy(fadeInMs = (it * 1000).toInt())) }
                    TuningSlider("Fade out tail", "Fade the final seconds of a track · default off", settings.fadeOutMs / 1000f, 0f, 12f, "%.1f s".format(settings.fadeOutMs / 1000f), !settings.directOutput) { update(settings.copy(fadeOutMs = (it * 1000).toInt())) }
                    TuningSlider("Fade on pause", "Short fade before pausing · default off", settings.pauseFadeMs / 1000f, 0f, 5f, "%.1f s".format(settings.pauseFadeMs / 1000f), !settings.directOutput) { update(settings.copy(pauseFadeMs = (it * 1000).toInt())) }
                    Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Fade curve", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                            Text("Choose the gain ramp at the fade edges", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf("Smooth", "Linear", "Equal power").forEach { curve -> FilterChip(selected = settings.fadeCurve == curve, onClick = { update(settings.copy(fadeCurve = curve)) }, label = { Text(curve) }, enabled = !settings.directOutput) } }
                        }
                    }
                    NoticeCard("Effects and direct output", "Fades change samples at playback edges. Set each duration to 0 s for an untouched transition. A true overlapping crossfade needs an overlap mixer.", Icons.Outlined.Info)
                }
                "Artwork" -> {
                    ToggleCard("Use embedded and folder artwork", "Check the audio file for embedded cover art, then look beside tracks in album and artist folders", settings.autoApplyLocalArtwork) { update(settings.copy(autoApplyLocalArtwork = it)) }
                    ToggleCard("Find album covers automatically", "Search online when a track has no downloaded cover", settings.autoDownloadArtwork) { update(settings.copy(autoDownloadArtwork = it)) }
                    ToggleCard("Find artist images automatically", "Save a public artist image for artist browsing", settings.autoDownloadArtistImage) { update(settings.copy(autoDownloadArtistImage = it)) }
                    OutlinedButton(onClick = onRescanAll, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Refresh, null); Spacer(Modifier.width(6.dp)); Text("Rescan folders for local artwork") }
                    NoticeCard("Sources and storage", "Album art uses the iTunes Search API. Artist images use Wikipedia page thumbnails. Downloads are stored in the app's private files.", Icons.Outlined.Image)
                }
                "Lyrics" -> {
                    ToggleCard("Fetch lyrics when a song opens", "Look up lyrics online when the player opens for the current track", settings.autoFetchLyrics) { update(settings.copy(autoFetchLyrics = it)) }
                    ToggleCard("Save fetched lyrics to a file", "Keep a local .lrc or .txt copy inside Sonora", settings.autoDownloadLyrics) { update(settings.copy(autoDownloadLyrics = it)) }
                    ToggleCard("Prefer timed lyrics", "Choose synchronized LRC lyrics when the source provides them", settings.preferSyncedLyrics) { update(settings.copy(preferSyncedLyrics = it)) }
                    TuningSlider("Lyrics text size", "Scales the lyrics panel", settings.lyricsFontScale, 0.8f, 1.6f, "${(settings.lyricsFontScale * 100).roundToInt()}%") { update(settings.copy(lyricsFontScale = it)) }
                    NoticeCard("Lyrics source", "Online lookups use LRCLIB. Results can be incomplete or mismatched; review the displayed song before keeping lyrics.", Icons.Outlined.Lyrics)
                }
                "Discord" -> {
                    ToggleCard("Discord Rich Presence", "Enable the listening status integration", settings.discordPresenceEnabled) { update(settings.copy(discordPresenceEnabled = it)) }
                    OutlinedTextField(settings.discordApplicationId, { update(settings.copy(discordApplicationId = it.filter(Char::isDigit))) }, Modifier.fillMaxWidth(), label = { Text("Discord Application ID") }, singleLine = true, enabled = settings.discordPresenceEnabled, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    ToggleCard("Show track title", "Include the current title in the status", settings.discordShowTrack, settings.discordPresenceEnabled) { update(settings.copy(discordShowTrack = it)) }
                    ToggleCard("Show artist", "Include artist metadata", settings.discordShowArtist, settings.discordPresenceEnabled) { update(settings.copy(discordShowArtist = it)) }
                    ToggleCard("Show album", "Include album metadata", settings.discordShowAlbum, settings.discordPresenceEnabled) { update(settings.copy(discordShowAlbum = it)) }
                    ToggleCard("Show cover art", "Use a Discord application asset for track artwork", settings.discordShowArtwork, settings.discordPresenceEnabled) { update(settings.copy(discordShowArtwork = it)) }
                    ToggleCard("Show elapsed time", "Display a playback timer in the activity", settings.discordShowElapsed, settings.discordPresenceEnabled) { update(settings.copy(discordShowElapsed = it)) }
                    ToggleCard("Private listening", "Suppress song details from activity while enabled", settings.discordPrivateMode, settings.discordPresenceEnabled) { update(settings.copy(discordPrivateMode = it)) }
                    NoticeCard("Integration status", "Preferences are saved. Publishing requires Discord's Android Social SDK and a configured app; this project does not yet include that native SDK.", Icons.Outlined.Info)
                }
                "Last.fm" -> {
                    ToggleCard("Last.fm scrobbling", "Enable track scrobbling preferences", settings.lastFmEnabled) { update(settings.copy(lastFmEnabled = it)) }
                    OutlinedTextField(settings.lastFmUsername, { update(settings.copy(lastFmUsername = it)) }, Modifier.fillMaxWidth(), label = { Text("Last.fm username") }, enabled = settings.lastFmEnabled, singleLine = true)
                    OutlinedTextField(settings.lastFmApiKey, { update(settings.copy(lastFmApiKey = it)) }, Modifier.fillMaxWidth(), label = { Text("Last.fm API key") }, enabled = settings.lastFmEnabled, singleLine = true)
                    OutlinedButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.last.fm/api/account/create"))) } }, Modifier.fillMaxWidth()) { Text("Get a Last.fm API key") }
                    NoticeCard("Scrobbling adapter", "Account fields save locally. Sending Now Playing and scrobble requests still needs a Last.fm API session and adapter, which are not connected in this build.", Icons.Outlined.Info)
                }
                "Appearance" -> {
                    Text("App name and icon", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf("Music", "Sonora", "Vinyl Music").forEach { identity -> FilterChip(selected = settings.appIdentity == identity, onClick = { update(settings.copy(appIdentity = identity)) }, label = { Text(identity) }) }
                    }
                    NoticeCard("Launcher identity", "Changing this switches the home-screen icon and label. Music uses the included clean music-note icon by default.", Icons.Outlined.Apps)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(sonoraSurface()).clickable(onClick = onOpenTheme).padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Palette, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) { Text("Theme studio", fontWeight = FontWeight.Medium); Text("${settings.themePreset} · ${settings.themeMode} mode", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
                        Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = onOpenAssets, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Image, null); Spacer(Modifier.width(8.dp)); Text("Customize images and icons") }
                    ToggleCard("Compact library rows", "Show more content at once", settings.compactLibrary) { update(settings.copy(compactLibrary = it)) }
                    ToggleCard("Parallax artwork", "Use motion sensors for subtle depth", settings.parallax, !settings.reduceMotion) { update(settings.copy(parallax = it)) }
                    ToggleCard("Blur artwork backdrop", "Add a soft color wash behind the player", settings.blurArtwork) { update(settings.copy(blurArtwork = it)) }
                    ToggleCard("Frosted glass effect", "Translucent Material surfaces; Aero themes enable this by default", settings.frostedGlass) { update(settings.copy(frostedGlass = it)) }
                    ToggleCard("Spin cover as vinyl", "Rotate the current album cover in Now Playing", settings.spinArtworkAsVinyl) { update(settings.copy(spinArtworkAsVinyl = it)) }
                    Text("Peak meter", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf("Off", "2D", "3D").forEach { style -> FilterChip(selected = settings.peakMeterStyle == style, onClick = { update(settings.copy(peakMeterStyle = style)) }, label = { Text(style) }) } }
                    SectionTitle("Motion & playback styling")
                    Text("Screen transitions", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf("Material 3", "Fluid", "Spring", "Fade", "Playful", "Off").forEach { style ->
                            FilterChip(selected = settings.animationStyle == style, onClick = { update(settings.copy(animationStyle = style)) }, label = { Text(style) })
                        }
                    }
                    Text("Progress bar", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        listOf("Material 3", "Theme", "Fire", "Bubble wand", "Vinyl groove").forEach { style ->
                            FilterChip(selected = settings.progressStyle == style, onClick = { update(settings.copy(progressStyle = style)) }, label = { Text(style) })
                        }
                    }
                    Text("Theme uses your visual style and custom progress thumb; Fire and Bubble wand add animated accents.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, lineHeight = 16.sp)
                    ToggleCard("Reduce motion", "Disable decorative movement and parallax", settings.reduceMotion) { update(settings.copy(reduceMotion = it, parallax = if (it) false else settings.parallax)) }
                    TuningSlider("Text size", "Scale the full interface", settings.textScale, 0.85f, 1.3f, "${(settings.textScale * 100).roundToInt()}%") { update(settings.copy(textScale = it)) }
                    TuningSlider("Corner radius", "Card corner radius", settings.cornerRadiusDp.toFloat(), 8f, 32f, "${settings.cornerRadiusDp} dp") { update(settings.copy(cornerRadiusDp = it.roundToInt())) }
                    ToggleCard("Navigation labels", "Show names below navigation icons", settings.showNavigationLabels) { update(settings.copy(showNavigationLabels = it)) }
                    Text("Navigation style", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf("Material 3", "Compact", "Icons only").forEach { style -> FilterChip(selected = settings.navigationStyle == style, onClick = { update(settings.copy(navigationStyle = style, showNavigationLabels = style != "Icons only")) }, label = { Text(style) }) } }
                    Text("Default destination", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf("Home", "Library", "Artists", "Albums", "Playlists", "Folders", "EQ", "Settings").forEach { tab -> FilterChip(selected = settings.defaultTab == tab, onClick = { update(settings.copy(defaultTab = tab)) }, label = { Text(tab) }) } }
                    ToggleCard("Follow now playing", "Open the player when another track starts", settings.followNowPlaying) { update(settings.copy(followNowPlaying = it)) }
                    ToggleCard("Start in immersive lyrics", "Open time-synchronized full-screen lyrics when Now Playing opens", settings.immersiveLyrics) { update(settings.copy(immersiveLyrics = it)) }
                    TuningSlider("Lyrics controls timeout", "After tapping the immersive page, hide controls again", settings.immersiveLyricsTimeoutMs / 1000f, 1f, 30f, "${(settings.immersiveLyricsTimeoutMs / 1000f).roundToInt()} sec") { update(settings.copy(immersiveLyricsTimeoutMs = (it * 1000).roundToInt().coerceIn(1000, 30000))) }
                    Text("Scroll indicator", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf("Auto", "Always", "Hidden").forEach { option -> FilterChip(selected = settings.scrollbarStyle == option, onClick = { update(settings.copy(scrollbarStyle = option)) }, label = { Text(option) }) } }
                    Text("App language", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf("System", "English", "Latvian", "Spanish").forEach { language -> FilterChip(selected = settings.appLanguage == language, onClick = { update(settings.copy(appLanguage = language)) }, label = { Text(language) }) } }
                    Text("English UI strings are currently bundled. The language choice is saved for the localization layer.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                }
                "Navigation" -> {
                    ToggleCard("Artists library tab", "Browse by main album artist or track artist", settings.artistTabEnabled) { update(settings.copy(artistTabEnabled = it, navigationTabs = if (it) (settings.navigationTabs + "Artists").distinct() else settings.navigationTabs - "Artists")) }
                    ToggleCard("Album library tab", "Browse full albums", settings.albumTabEnabled) { update(settings.copy(albumTabEnabled = it, navigationTabs = if (it) (settings.navigationTabs + "Albums").distinct() else settings.navigationTabs - "Albums")) }
                    ToggleCard("Playlist library tab", "Browse and manage playlists", settings.playlistTabEnabled) { update(settings.copy(playlistTabEnabled = it, navigationTabs = if (it) (settings.navigationTabs + "Playlists").distinct() else settings.navigationTabs - "Playlists")) }
                    ToggleCard("Folder browser tab", "Browse by scanned folder", settings.folderTabEnabled) { update(settings.copy(folderTabEnabled = it, navigationTabs = if (it) (settings.navigationTabs + "Folders").distinct() else settings.navigationTabs - "Folders")) }
                    ToggleCard("Music database search tab", "Open MusicBrainz lookups from your library", settings.musicInfoTabEnabled) { update(settings.copy(musicInfoTabEnabled = it, navigationTabs = if (it) (settings.navigationTabs + "Music info").distinct() else settings.navigationTabs - "Music info")) }
                    SectionTitle("Bottom tab order · use arrows to reorder")
                    OutlinedButton(onClick = { showFolderTabs = true }, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.CreateNewFolder, null); Spacer(Modifier.width(7.dp)); Text("Add a folder as a bottom tab") }
                    settings.navigationTabs.forEachIndexed { index, name ->
                        Row(Modifier.fillMaxWidth().clip(sonoraCardShape()).background(sonoraSurface()).padding(horizontal = 12.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${index + 1}", color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(28.dp))
                            Text(name, Modifier.weight(1f), fontSize = 13.sp)
                            IconButton(onClick = { if (index > 0) { val tabs = settings.navigationTabs.toMutableList(); val item = tabs.removeAt(index); tabs.add(index - 1, item); update(settings.copy(navigationTabs = tabs)) } }, enabled = index > 0) { Icon(Icons.Outlined.ArrowUpward, "Move $name earlier") }
                            IconButton(onClick = { if (index < settings.navigationTabs.lastIndex) { val tabs = settings.navigationTabs.toMutableList(); val item = tabs.removeAt(index); tabs.add(index + 1, item); update(settings.copy(navigationTabs = tabs)) } }, enabled = index < settings.navigationTabs.lastIndex) { Icon(Icons.Outlined.ArrowDownward, "Move $name later") }
                        }
                    }
                    settings.navigationTabs.filter { it.startsWith("Folder::") }.forEach { folderTab ->
                        Row(Modifier.fillMaxWidth().clip(sonoraCardShape()).background(sonoraSurface()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary)
                            Text(folderTab.substringAfter("Folder::"), Modifier.weight(1f).padding(start = 9.dp), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { update(settings.copy(navigationTabs = settings.navigationTabs - folderTab)) }) { Text("Remove") }
                        }
                    }
                    NoticeCard("Folder tabs", "Each shortcut opens that folder’s detail page. Use the folder list to choose which locations live in your navigation bar.", Icons.Outlined.Info)
                }
                "Music management" -> {
                    ToggleCard("Extract artist from title", "When tags have no artist, split `Artist — Song` using the delimiters below", settings.extractArtistFromTitle) { update(settings.copy(extractArtistFromTitle = it)) }
                    OutlinedTextField(settings.artistDelimiters, { update(settings.copy(artistDelimiters = it)) }, Modifier.fillMaxWidth(), label = { Text("Title delimiters") }, supportingText = { Text("Separate delimiters with |, for example:  — | - | –") })
                    ToggleCard("Group without leading articles", "Treat The, A, and An as sort prefixes in the Artists tab", settings.removeLeadingArticles) { update(settings.copy(removeLeadingArticles = it)) }
                    OutlinedTextField(settings.minimumDurationSeconds.takeIf { it > 0 }?.toString().orEmpty(), { update(settings.copy(minimumDurationSeconds = it.toIntOrNull()?.coerceAtLeast(0) ?: 0)) }, Modifier.fillMaxWidth(), label = { Text("Minimum song duration (seconds; 0 = off)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    OutlinedTextField(settings.maximumDurationSeconds.takeIf { it > 0 }?.toString().orEmpty(), { update(settings.copy(maximumDurationSeconds = it.toIntOrNull()?.coerceAtLeast(0) ?: 0)) }, Modifier.fillMaxWidth(), label = { Text("Maximum song duration (seconds; 0 = off)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    OutlinedTextField((settings.minimumFileSizeBytes / (1024 * 1024)).takeIf { it > 0 }?.toString().orEmpty(), { update(settings.copy(minimumFileSizeBytes = (it.toLongOrNull()?.coerceAtLeast(0) ?: 0) * 1024 * 1024)) }, Modifier.fillMaxWidth(), label = { Text("Minimum file size (MB; 0 = off)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    OutlinedTextField((settings.maximumFileSizeBytes / (1024 * 1024)).takeIf { it > 0 }?.toString().orEmpty(), { update(settings.copy(maximumFileSizeBytes = (it.toLongOrNull()?.coerceAtLeast(0) ?: 0) * 1024 * 1024)) }, Modifier.fillMaxWidth(), label = { Text("Maximum file size (MB; 0 = off)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    ToggleCard("Automatically include .lrc files", "Pair local timed lyric files with audio in the same folder", settings.autoIncludeLrc) { update(settings.copy(autoIncludeLrc = it)) }
                    ToggleCard("Save fetched lyrics as .lrc", "Write synchronized lyrics to a local lyric file when available", settings.autoMakeLrcFromDb) { update(settings.copy(autoMakeLrcFromDb = it)) }
                    Text("Lyrics provider", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) { listOf("LRCLIB", "Local files").forEach { provider -> FilterChip(selected = settings.lyricsProvider == provider, onClick = { update(settings.copy(lyricsProvider = provider)) }, label = { Text(provider) }) } }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onRescanAll, Modifier.weight(1f)) { Text("Rescan all") }
                        OutlinedButton(onClick = { confirmRebuild = true }, Modifier.weight(1f)) { Text("Rebuild from 0") }
                    }
                    OutlinedButton(onClick = onRescanLyrics, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.Lyrics, null); Spacer(Modifier.width(6.dp)); Text("Rescan missing lyrics") }
                    OutlinedButton(onClick = { confirmDeletePlaylists = true }, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.DeleteOutline, null); Spacer(Modifier.width(6.dp)); Text("Delete all playlists") }
                    NoticeCard("Rebuild behavior", "Rebuilding clears Sonora's index and scans the folders you already granted. It does not delete your audio files.", Icons.Outlined.Info)
                }
                "Playback" -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { player?.shuffleModeEnabled = true }, Modifier.weight(1f)) { Icon(Icons.Outlined.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Shuffle") }
                        OutlinedButton(onClick = onShowQueue, Modifier.weight(1f)) { Icon(Icons.Outlined.QueueMusic, null); Spacer(Modifier.width(6.dp)); Text("Queue") }
                    }
                    TuningSlider("Player volume", "Digital control · disabled for direct output", settings.outputVolume, 0f, 1f, "${(settings.outputVolume * 100).roundToInt()}%", !settings.directOutput) { update(settings.copy(outputVolume = it)); player?.volume = it }
                    ToggleCard("Peak limiter", "Protect peaks when processing is active", settings.limiter, !settings.directOutput) { update(settings.copy(limiter = it)) }
                    ToggleCard("Keep playback history", "Store recently played track IDs locally", settings.showQueueHistory) { update(settings.copy(showQueueHistory = it)) }
                    if (settings.showQueueHistory) {
                        Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                            Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) { Text("RECENTLY PLAYED", Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp); TextButton(onClick = { LibraryRepository.clearQueueHistory(context); recentHistory = emptyList() }) { Text("Clear") } }
                                val indexedTracks = remember(recentHistory) { LibraryRepository.load(context).associateBy { it.uri } }
                                val historyTracks = recentHistory.mapNotNull(indexedTracks::get).take(8)
                                if (historyTracks.isEmpty()) Text("Tracks you play will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                                historyTracks.forEach { played -> Text("${played.title} · ${played.artist}", maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp) }
                            }
                        }
                    }
                    NoticeCard("Share the current track", "Android opens its share sheet. Telegram and other installed apps appear there when available.", Icons.Outlined.IosShare)
                    OutlinedButton(onClick = onShare, Modifier.fillMaxWidth()) { Text("Share now playing") }
                }
                "Behavior" -> {
                    ToggleCard("Haptic feedback", "Use short taps for supported navigation and playback actions", settings.hapticsEnabled) { update(settings.copy(hapticsEnabled = it)) }
                    NoticeCard("Interaction feedback", "Haptic preference is saved. The current build uses Android's standard touch feedback for most controls.", Icons.Outlined.Vibration)
                }
                "Data" -> {
                    OutlinedButton(onClick = onExportData, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.FileUpload, null); Spacer(Modifier.width(6.dp)); Text("Export settings and playlists") }
                    OutlinedButton(onClick = onImportData, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.FileDownload, null); Spacer(Modifier.width(6.dp)); Text("Import backup") }
                    NoticeCard("Backup content", "Backups contain app preferences and playlist track IDs. Audio files and downloaded artwork/lyrics are not copied.", Icons.Outlined.Info)
                }
                else -> {
                    ToggleCard("Show technical details", "Show format and stream information below the player", settings.showTechnicalDetails) { update(settings.copy(showTechnicalDetails = it)) }
                    ToggleCard("Show local file path", "Include the folder and content URI in track details", settings.showFilePath) { update(settings.copy(showFilePath = it)) }
                    NoticeCard("Audio format values", "Codec, bitrate, sample rate, channel count, and bit depth come from Android's media extractor. Some formats do not expose every value.", Icons.Outlined.GraphicEq)
                    NoticeCard("Bit-perfect status", "The Android output path may resample or apply system processing. Direct mode bypasses Sonora DSP; it cannot certify bit-perfect output.", Icons.Outlined.Info)
                    Text("Sonora · local-first playback · version 0.1.0", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.padding(vertical = 8.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (settings.scrollbarStyle != "Hidden" && (settings.scrollbarStyle == "Always" || settingsScroll.maxValue > 0)) {
            val scrollbarColor = MaterialTheme.colorScheme.primary
            Canvas(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(4.dp)) {
                val ratio = size.height / (size.height + settingsScroll.maxValue.coerceAtLeast(0))
                val thumbHeight = (size.height * ratio).coerceAtLeast(24.dp.toPx())
                val travel = (size.height - thumbHeight).coerceAtLeast(0f)
                val top = if (settingsScroll.maxValue > 0) travel * settingsScroll.value / settingsScroll.maxValue else 0f
                drawLine(scrollbarColor.copy(alpha = 0.6f), Offset(size.width / 2f, top), Offset(size.width / 2f, top + thumbHeight), strokeWidth = size.width, cap = StrokeCap.Round)
            }
        }
        }
    }
    if (showFolderTabs) {
        val folderNames = allTracks.map { it.folder }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
        AlertDialog(
            onDismissRequest = { showFolderTabs = false },
            title = { Text("Add folder shortcuts") },
            text = {
                if (folderNames.isEmpty()) Text("Scan a music folder first to create a shortcut.")
                else LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    items(folderNames, key = { it }) { folder ->
                        val tabName = "Folder::$folder"
                        val checked = tabName in settings.navigationTabs
                        Row(Modifier.fillMaxWidth().clickable {
                            val changed = if (checked) settings.navigationTabs - tabName else (settings.navigationTabs + tabName).distinct()
                            update(settings.copy(navigationTabs = changed))
                        }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, onCheckedChange = { enabled ->
                                val changed = if (enabled) (settings.navigationTabs + tabName).distinct() else settings.navigationTabs - tabName
                                update(settings.copy(navigationTabs = changed))
                            })
                            Text(folder, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFolderTabs = false }) { Text("Done") } }
        )
    }
    if (forgetCandidate != null) AlertDialog(
        onDismissRequest = { forgetCandidate = null },
        title = { Text("Remove scanned folder?") },
        text = { Text("Tracks from ${folderLabel(forgetCandidate!!)} will be removed from Sonora's library. The files on your device stay untouched.") },
        confirmButton = { TextButton(onClick = { onForgetFolder(forgetCandidate!!); forgetCandidate = null }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { forgetCandidate = null }) { Text("Cancel") } }
    )
    if (confirmRebuild) AlertDialog(
        onDismissRequest = { confirmRebuild = false }, title = { Text("Rebuild the library?") },
        text = { Text("This clears Sonora's index and rescans every saved folder. Your music files and playlists are kept.") },
        confirmButton = { TextButton(onClick = { confirmRebuild = false; onRebuildLibrary() }) { Text("Rebuild") } },
        dismissButton = { TextButton(onClick = { confirmRebuild = false }) { Text("Cancel") } }
    )
    if (confirmDeletePlaylists) AlertDialog(
        onDismissRequest = { confirmDeletePlaylists = false }, title = { Text("Delete all playlists?") },
        text = { Text("This removes playlist definitions from Sonora. It does not delete audio files.") },
        confirmButton = { TextButton(onClick = { confirmDeletePlaylists = false; onDeletePlaylists() }) { Text("Delete all") } },
        dismissButton = { TextButton(onClick = { confirmDeletePlaylists = false }) { Text("Cancel") } }
    )
}

private fun folderLabel(uri: String): String = android.net.Uri.parse(uri).lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { "Selected music folder" } ?: "Selected music folder"

private fun openMusicInfoSearch(context: Context, track: Track) {
    val query = android.net.Uri.encode("${track.artist} ${track.title}")
    val uri = android.net.Uri.parse("https://musicbrainz.org/search?query=$query&type=recording&method=indexed")
    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }
}

private fun openWebPage(context: Context, url: String) {
    if (url.startsWith("https://")) {
        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
    }
}

@Composable
private fun MiniPlayer(track: Track?, player: Player, isPlaying: Boolean, onOpen: () -> Unit) {
    val style = LocalVisualStyle.current
    var position by remember(player) { mutableLongStateOf(player.currentPosition) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    LaunchedEffect(player) {
        while (true) { position = player.currentPosition; duration = player.duration.coerceAtLeast(0L); delay(400) }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = if (style == "Pixel") 10.dp else 12.dp, vertical = 6.dp).clip(sonoraCardShape()).background(sonoraSurface()).clickable(onClick = onOpen).animateContentSize().padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AlbumTile(MaterialTheme.colorScheme.primary, Modifier.size(39.dp), track?.artworkPath.orEmpty()); Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(track?.title ?: player.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty().ifBlank { "Playing" }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track?.artist ?: player.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty(), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            if (duration > 0) LinearProgressIndicator(progress = { (position.toFloat() / duration).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(2.dp), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f))
        }
        IconButton(onClick = { if (isPlaying) PlaybackActions.pauseWithFade(player) else player.play() }, modifier = Modifier.size(42.dp)) { Icon(if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(25.dp)) }
        IconButton(onClick = { if (player.hasNextMediaItem()) player.seekToNextMediaItem() }, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.SkipNext, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun NowPlayingSheet(track: Track?, player: Player?, playing: Boolean, settings: PlayerSettings, updateSettings: (PlayerSettings) -> Unit, onTrackUpdated: (Track) -> Unit, onClose: () -> Unit, onShare: (Track) -> Unit, onShowQueue: () -> Unit, shuffle: Boolean, repeatMode: Int, onShuffle: () -> Unit, onRepeat: () -> Unit) {
    val context = LocalContext.current
    val style = LocalVisualStyle.current
    val scope = rememberCoroutineScope()
    var editingTags by remember(track?.uri) { mutableStateOf(false) }
    var immersiveLyrics by remember(track?.uri) { mutableStateOf(settings.immersiveLyrics) }
    var lyricsExpanded by remember(track?.uri) { mutableStateOf(false) }
    var artworkToolsExpanded by remember(track?.uri) { mutableStateOf(false) }
    var technicalInfoExpanded by remember(track?.uri) { mutableStateOf(false) }
    var onlineBusy by remember(track?.uri) { mutableStateOf(false) }
    var onlineStatus by remember(track?.uri) { mutableStateOf("") }
    var peakLevel by remember(player) { mutableFloatStateOf(0f) }
    val favorites = remember { mutableStateOf(LibraryRepository.favorites(context)) }
    var position by remember(player) { mutableLongStateOf(player?.currentPosition ?: 0L) }
    var duration by remember(player) { mutableLongStateOf(player?.duration?.coerceAtLeast(0L) ?: 0L) }
    LaunchedEffect(player) {
        while (true) { position = player?.currentPosition ?: 0L; duration = player?.duration?.coerceAtLeast(0L) ?: 0L; delay(400) }
    }
    LaunchedEffect(player) { while (true) { peakLevel = DspEngine.processor.peakLevel; delay(45) } }
    LaunchedEffect(track?.uri, settings.showTechnicalDetails) {
        val current = track ?: return@LaunchedEffect
        if (settings.showTechnicalDetails && current.sampleRateHz == 0) {
            runCatching { withContext(Dispatchers.IO) { LibraryRepository.enrichAudioInfo(context, current) } }
                .onSuccess { if (it.sampleRateHz > 0) onTrackUpdated(it) }
        }
    }
    LaunchedEffect(track?.uri, settings.immersiveLyrics) { if (settings.immersiveLyrics) immersiveLyrics = true }
    fun startOnlineTask(label: String, work: (Track) -> Track) {
        val selected = track ?: return
        if (onlineBusy) return
        scope.launch {
            onlineBusy = true
            onlineStatus = "$label…"
            try {
                val updated = withContext(Dispatchers.IO) { work(selected) }
                onTrackUpdated(updated)
                onlineStatus = "$label complete"
            } catch (error: Exception) {
                onlineStatus = error.message ?: "$label failed"
            } finally { onlineBusy = false }
        }
    }
    LaunchedEffect(track?.uri, settings.autoFetchLyrics, settings.autoDownloadLyrics, settings.autoMakeLrcFromDb, settings.lyricsProvider, settings.autoDownloadArtwork, settings.autoDownloadArtistImage) {
        var current = track ?: return@LaunchedEffect
        if (settings.autoDownloadArtwork && current.artworkPath.isBlank()) {
            runCatching { withContext(Dispatchers.IO) { OnlineMediaRepository.downloadArtwork(context, current) } }
                .onSuccess { current = it; onTrackUpdated(it) }
        }
        if (settings.autoDownloadArtistImage && current.artistImagePath.isBlank()) {
            runCatching { withContext(Dispatchers.IO) { OnlineMediaRepository.downloadArtistImage(context, current) } }
                .onSuccess { current = it; onTrackUpdated(it) }
        }
        if (settings.autoFetchLyrics && settings.lyricsProvider == "LRCLIB" && current.lyricsText.isBlank()) {
            runCatching { withContext(Dispatchers.IO) { OnlineMediaRepository.fetchLyrics(context, current, settings.preferSyncedLyrics, download = settings.autoDownloadLyrics || settings.autoMakeLrcFromDb).track } }
                .onSuccess { onTrackUpdated(it) }
        }
    }
    val sheetTop = when (style) {
        "Pixel" -> MaterialTheme.colorScheme.surfaceContainerHigh
        "Namida" -> MaterialTheme.colorScheme.surfaceVariant
        "Frutiger Aero", "Aero" -> Color(0xFF1E5961)
        "Windows Aero", "Fluent" -> Color(0xFF1B3B5D)
        "Spotify" -> Color(0xFF202420)
        "Apple Music" -> Color(0xFF4A222B)
        "YouTube Music" -> Color(0xFF3B1C1C)
        "Nothing" -> Color(0xFF252525)
        "Winamp Classic" -> Color(0xFF1A2A15)
        "Y2K" -> Color(0xFF542B50)
        else -> Color(0xFF30263A)
    }
    val sheetRadius = when (style) { "Winamp Classic", "Nothing" -> 7.dp; "Windows Aero", "Fluent" -> 18.dp; "Namida" -> 22.dp; else -> 32.dp }
    val coverScale = if (style == "Pixel" || style == "Namida") 0.68f else 0.62f
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.64f)).clickable(onClick = onClose))
        Column(Modifier.fillMaxWidth().fillMaxHeight(if (style == "Pixel" || style == "Namida") 0.96f else 0.92f).clip(RoundedCornerShape(topStart = sheetRadius, topEnd = sheetRadius)).background(Brush.verticalGradient(listOf(sheetTop, MaterialTheme.colorScheme.background))).verticalScroll(rememberScrollState()).clickable(interactionSource = null, indication = null) {}) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) { IconButton(onClick = onClose) { Icon(Icons.Outlined.KeyboardArrowDown, null) }; Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Text("NOW PLAYING", fontSize = 9.sp, letterSpacing = 2.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); Text("LOCAL FILE", fontSize = 10.sp, color = MaterialTheme.colorScheme.primary) }; IconButton(onClick = { onShowQueue(); onClose() }) { Icon(Icons.Outlined.MoreHoriz, null) } }
            Spacer(Modifier.height(8.dp))
            if (settings.peakMeterStyle != "Off") PeakMeter(peakLevel, settings.peakMeterStyle, Modifier.fillMaxWidth().padding(horizontal = 24.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (track?.artworkPath?.isNotBlank() == true && settings.spinArtworkAsVinyl) SpinningAlbumTile(MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth(coverScale).aspectRatio(1f), track.artworkPath, playing)
                else if (track?.artworkPath?.isNotBlank() == true) AlbumTile(MaterialTheme.colorScheme.primary, Modifier.fillMaxWidth(coverScale).aspectRatio(1f), track.artworkPath)
                else VinylArtwork(Modifier.fillMaxWidth(coverScale).aspectRatio(1f), MaterialTheme.colorScheme.primary, spinning = playing)
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(track?.title ?: player?.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty(), fontSize = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track?.artist ?: player?.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!track?.album.isNullOrBlank()) Text(listOfNotNull(track?.album, track?.year?.takeIf(String::isNotBlank)).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { track?.let { toggleFavorite(it, context) { favorites.value = it } } }) { Icon(if (track?.uri in favorites.value) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, null, tint = MaterialTheme.colorScheme.primary) }
                IconButton(onClick = { track?.let(onShare) }) { Icon(Icons.Outlined.IosShare, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Spacer(Modifier.height(9.dp))
            TimelineScrubber(position, duration, onSeek = { player?.seekTo(it) }, modifier = Modifier.padding(horizontal = 22.dp), style = settings.progressStyle, reduceMotion = settings.reduceMotion)
            Row(Modifier.fillMaxWidth().padding(horizontal = 25.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(timeLabel(position), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp); Text(timeLabel(duration), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
            if (style == "Pixel") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp).height(72.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick = { player?.seekToPreviousMediaItem() }, modifier = Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(30.dp)) { Icon(Icons.Outlined.SkipPrevious, "Previous track", modifier = Modifier.size(27.dp)) }
                    FilledIconButton(onClick = { if (playing) PlaybackActions.pauseWithFade(player) else player?.play() }, modifier = Modifier.weight(1.15f).fillMaxHeight(), shape = RoundedCornerShape(30.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)) { Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Play", modifier = Modifier.size(34.dp)) }
                    FilledTonalButton(onClick = { player?.seekToNextMediaItem() }, modifier = Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(30.dp)) { Icon(Icons.Outlined.SkipNext, "Next track", modifier = Modifier.size(27.dp)) }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 50.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onShuffle) { Icon(Icons.Outlined.Shuffle, "Shuffle", tint = if (shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                    IconButton(onClick = onRepeat) { Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat, "Repeat", tint = if (repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            } else Row(Modifier.fillMaxWidth().padding(horizontal = 21.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onShuffle) { Icon(Icons.Outlined.Shuffle, null, tint = if (shuffle) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = { player?.seekToPreviousMediaItem() }) { Icon(Icons.Outlined.SkipPrevious, null, modifier = Modifier.size(31.dp)) }
                FilledIconButton(onClick = { if (playing) PlaybackActions.pauseWithFade(player) else player?.play() }, modifier = Modifier.size(65.dp)) { Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, modifier = Modifier.size(33.dp)) }
                IconButton(onClick = { player?.seekToNextMediaItem() }) { Icon(Icons.Outlined.SkipNext, null, modifier = Modifier.size(31.dp)) }
                IconButton(onClick = onRepeat) { Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat, null, tint = if (repeatMode != Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.VolumeUp, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Slider(value = settings.outputVolume, onValueChange = { value -> if (!settings.directOutput) { updateSettings(settings.copy(outputVolume = value)); player?.volume = value } }, enabled = !settings.directOutput, modifier = Modifier.weight(1f)); Text(if (settings.directOutput) "DIRECT" else "VOL", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) { Text("QUEUE · ${player?.mediaItemCount ?: 0} tracks", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold); TextButton(onClick = { onShowQueue(); onClose() }) { Text("Open") } }
            if (track != null) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { lyricsExpanded = !lyricsExpanded }, Modifier.weight(1f)) { Icon(Icons.Outlined.Lyrics, null); Spacer(Modifier.width(5.dp)); Text(if (lyricsExpanded) "Hide lyrics" else "Lyrics") }
                    OutlinedButton(onClick = { lyricsExpanded = true; immersiveLyrics = true }, Modifier.weight(1f)) { Icon(Icons.Outlined.Fullscreen, null); Spacer(Modifier.width(5.dp)); Text("Focus mode") }
                    IconButton(onClick = { editingTags = true }) { Icon(Icons.Outlined.Edit, "Edit library tags") }
                }
                AnimatedVisibility(artworkToolsExpanded) {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp), colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("ARTWORK", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { startOnlineTask("Finding cover") { OnlineMediaRepository.downloadArtwork(context, it) } }, Modifier.weight(1f), enabled = !onlineBusy) { Text(if (track.artworkPath.isBlank()) "Get cover" else "Refresh cover") }
                                OutlinedButton(onClick = { startOnlineTask("Finding artist image") { OnlineMediaRepository.downloadArtistImage(context, it) } }, Modifier.weight(1f), enabled = !onlineBusy) { Text(if (track.artistImagePath.isBlank()) "Artist image" else "Refresh artist") }
                            }
                        }
                    }
                }
                TextButton(onClick = { artworkToolsExpanded = !artworkToolsExpanded }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Icon(if (artworkToolsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.Image, null)
                    Spacer(Modifier.width(5.dp)); Text(if (artworkToolsExpanded) "Hide artwork tools" else "Artwork tools")
                }
                AnimatedVisibility(lyricsExpanded) {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp), colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text("LYRICS", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp); Text(if (track.syncedLyrics) "Synchronized lyrics" else "Plain lyrics", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp) }
                                TextButton(onClick = { immersiveLyrics = true }, enabled = track.lyricsText.isNotBlank()) { Icon(Icons.Outlined.CenterFocusStrong, null); Text("Focus") }
                                OutlinedButton(onClick = { startOnlineTask("Fetching lyrics") { OnlineMediaRepository.fetchLyrics(context, it, settings.preferSyncedLyrics, force = true, download = settings.autoDownloadLyrics || settings.autoMakeLrcFromDb).track } }, enabled = !onlineBusy && settings.lyricsProvider == "LRCLIB") { Text(if (settings.lyricsProvider != "LRCLIB") "Local only" else if (track.lyricsText.isBlank()) "Find" else "Refresh") }
                            }
                            if (track.lyricsText.isNotBlank()) Text(track.lyricsText, fontSize = (15f * settings.lyricsFontScale).sp, lineHeight = (23f * settings.lyricsFontScale).sp, modifier = Modifier.fillMaxWidth(), maxLines = 8, overflow = TextOverflow.Ellipsis)
                            else Text("No lyrics saved for this song yet.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            if (onlineBusy || onlineStatus.isNotBlank()) Text(onlineStatus, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                        }
                    }
                }
                if (settings.showTechnicalDetails) {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 20.dp), colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp)) {
                            TextButton(onClick = { technicalInfoExpanded = !technicalInfoExpanded }, modifier = Modifier.fillMaxWidth()) {
                                Text("Track details", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                                Icon(if (technicalInfoExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, "Toggle track details")
                            }
                            AnimatedVisibility(technicalInfoExpanded) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    InfoLine("Codec", track.codec.ifBlank { "Unknown" })
                                    InfoLine("Bitrate", if (track.bitrate > 0) "${track.bitrate / 1000} kb/s" else "Unknown")
                                    InfoLine("Sample rate", if (track.sampleRateHz > 0) "${track.sampleRateHz / 1000f} kHz" else "Unknown")
                                    InfoLine("Bit depth", if (track.bitDepth > 0) "${track.bitDepth}-bit" else "Not reported")
                                    InfoLine("Channels", if (track.channelCount > 0) "${track.channelCount}" else "Unknown")
                                    InfoLine("Duration", track.durationLabel())
                                    InfoLine("Album", track.album)
                                    if (track.year.isNotBlank()) InfoLine("Year", track.year)
                                    InfoLine("Folder", track.folder)
                                    if (settings.showFilePath) InfoLine("File URI", track.uri)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    if (editingTags && track != null) EditTagsDialog(track, onDismiss = { editingTags = false }, onSave = { updated -> onTrackUpdated(updated.copy(tagsEdited = true)); editingTags = false })
    if (immersiveLyrics) ImmersiveLyricsOverlay(
        track = track, position = position, duration = duration, playing = playing, player = player,
        timeoutMs = settings.immersiveLyricsTimeoutMs, progressStyle = settings.progressStyle, reduceMotion = settings.reduceMotion,
        onClose = { immersiveLyrics = false }, onSeek = { player?.seekTo(it) }
    )
}

private data class TimedLyricLine(val atMs: Long?, val text: String)

private fun parseLyrics(raw: String): List<TimedLyricLine> {
    val timestamp = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]")
    val result = mutableListOf<TimedLyricLine>()
    raw.lineSequence().forEach { line ->
        val matches = timestamp.findAll(line).toList()
        val text = if (matches.isNotEmpty()) line.substring(matches.last().range.last + 1).trim() else line.replace(Regex("\\[[a-zA-Z]+:[^]]*]"), "").trim()
        if (text.isNotBlank()) {
            if (matches.isEmpty()) result += TimedLyricLine(null, text)
            else matches.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                val fraction = match.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
                result += TimedLyricLine((minutes * 60 + seconds) * 1000 + fraction, text)
            }
        }
    }
    return result.sortedBy { it.atMs ?: Long.MAX_VALUE }
}

@Composable
private fun ImmersiveLyricsOverlay(track: Track?, position: Long, duration: Long, playing: Boolean, player: Player?, timeoutMs: Int, progressStyle: String, reduceMotion: Boolean, onClose: () -> Unit, onSeek: (Long) -> Unit) {
    var controlsVisible by remember(track?.uri) { mutableStateOf(true) }
    var activityCount by remember(track?.uri) { mutableIntStateOf(0) }
    val lines = remember(track?.lyricsText) { parseLyrics(track?.lyricsText.orEmpty()) }
    val activeIndex = remember(lines, position) {
        lines.indexOfLast { it.atMs != null && it.atMs <= position }.coerceAtLeast(0)
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val context = LocalContext.current
    val cover by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = track?.artworkPath) {
        value = track?.artworkPath?.takeIf { it.isNotBlank() }?.let { path -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path) }.getOrNull() } }
    }
    LaunchedEffect(controlsVisible, activityCount, timeoutMs) {
        if (controlsVisible) { delay(timeoutMs.coerceIn(1000, 30000).toLong()); controlsVisible = false }
    }
    LaunchedEffect(activeIndex, lines.size) {
        if (lines.isNotEmpty()) runCatching { listState.animateScrollToItem(activeIndex.coerceIn(0, lines.lastIndex)) }
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF100F12)).pointerInput(Unit) {
        detectTapGestures { controlsVisible = true; activityCount++ }
    }) {
        if (cover != null) Image(cover!!.asImageBitmap(), null, Modifier.fillMaxSize().alpha(0.23f), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.52f), Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.90f)))))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 25.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedVisibility(controlsVisible, enter = fadeIn(tween(190)), exit = fadeOut(tween(220))) {
                Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Exit immersive lyrics", tint = Color.White) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("LYRICS", color = Color.White.copy(alpha = 0.7f), fontSize = 9.sp, letterSpacing = 2.sp)
                        Text("${track?.title.orEmpty()} · ${track?.artist.orEmpty()}", color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                    }
                    IconButton(onClick = { controlsVisible = true; activityCount++ }) { Icon(Icons.Outlined.QueueMusic, "Open queue", tint = Color.White) }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (lines.isEmpty()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.Lyrics, null, Modifier.size(42.dp), tint = Color.White.copy(alpha = 0.65f))
                        Spacer(Modifier.height(12.dp)); Text("No lyrics loaded", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                        Text("Find lyrics in Now Playing, then return here.", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    }
                } else LazyColumn(state = listState, modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 190.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    items(lines.size, key = { index -> "${lines[index].atMs}-$index" }) { index ->
                        val line = lines[index]
                        val selected = index == activeIndex
                        val alpha by androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else if (abs(index - activeIndex) <= 1) 0.58f else 0.27f, animationSpec = tween(if (selected) 300 else 450), label = "lyricAlpha")
                        val scale by androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0.94f, animationSpec = tween(350), label = "lyricScale")
                        Text(line.text, Modifier.fillMaxWidth().graphicsLayer(alpha = alpha, scaleX = scale, scaleY = scale).clickable {
                            line.atMs?.let(onSeek); controlsVisible = true; activityCount++
                        }.padding(vertical = 15.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = if (selected) Color.White else Color.White.copy(alpha = 0.8f), fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, fontSize = (if (selected) 30f else 22f).sp, lineHeight = (if (selected) 37f else 29f).sp)
                    }
                }
            }
            AnimatedVisibility(controlsVisible, enter = fadeIn(tween(180)), exit = fadeOut(tween(220))) {
                Column(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (track?.syncedLyrics == true) "SYNCED LYRICS" else "LYRICS", color = Color.White.copy(alpha = 0.62f), fontSize = 9.sp, letterSpacing = 1.8.sp)
                    TimelineScrubber(position, duration, onSeek, Modifier.fillMaxWidth().padding(top = 5.dp), light = true, style = progressStyle, reduceMotion = reduceMotion)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(timeLabel(position), color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { player?.seekToPreviousMediaItem(); controlsVisible = true; activityCount++ }) { Icon(Icons.Outlined.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(28.dp)) }
                        FilledIconButton(onClick = { if (playing) player?.pause() else player?.play(); controlsVisible = true; activityCount++ }, colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White, contentColor = Color.Black), modifier = Modifier.size(56.dp)) { Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Play", modifier = Modifier.size(30.dp)) }
                        IconButton(onClick = { player?.seekToNextMediaItem(); controlsVisible = true; activityCount++ }) { Icon(Icons.Outlined.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(28.dp)) }
                        Spacer(Modifier.weight(1f))
                        Text(timeLabel(duration), color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineScrubber(position: Long, duration: Long, onSeek: (Long) -> Unit, modifier: Modifier = Modifier, light: Boolean = false, style: String = "Material 3", reduceMotion: Boolean = false) {
    val context = LocalContext.current
    val thumbPath = remember(context) { CustomAssetStore.path(context, "Progress thumb") }
    val thumb by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = thumbPath) { value = if (thumbPath.isBlank()) null else withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(thumbPath) }.getOrNull() } }
    val fraction = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val accent = if (light) Color.White else MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val inactiveColor = if (light) Color.White.copy(alpha = 0.3f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val displayStyle = if (style == "Theme" && LocalVisualStyle.current in setOf("Frutiger Aero", "Aero")) "Bubble wand" else style
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reduceMotion, displayStyle) {
        if (reduceMotion || displayStyle !in setOf("Fire", "Bubble wand")) {
            phase = 0f
            return@LaunchedEffect
        }
        while (true) { phase = (phase + 0.035f) % 1f; delay(35) }
    }
    fun seekAt(x: Float, width: Float) { if (duration > 0L && width > 0f) onSeek((duration * (x / width).coerceIn(0f, 1f)).toLong()) }
    Canvas(modifier.fillMaxWidth().height(34.dp)
        .pointerInput(duration) { detectTapGestures { seekAt(it.x, size.width.toFloat()) } }
        .pointerInput(duration) { detectDragGestures { change, _ -> change.consume(); seekAt(change.position.x, size.width.toFloat()) } }) {
        val centerY = size.height / 2f
        val start = 2.dp.toPx()
        val end = size.width - 2.dp.toPx()
        val cx = start + (end - start) * fraction
        val trackWidth = if (displayStyle == "Material 3") 4.dp.toPx() else 3.dp.toPx()
        drawLine(inactiveColor, Offset(start, centerY), Offset(end, centerY), strokeWidth = trackWidth, cap = StrokeCap.Round)
        when (displayStyle) {
            "Fire" -> {
                drawLine(Brush.horizontalGradient(listOf(Color(0xFFFFF176), Color(0xFFFF9800), Color(0xFFF44336))), Offset(start, centerY), Offset(cx, centerY), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
                if (!reduceMotion && fraction > 0f) repeat(5) { index ->
                    val offset = (index / 5f + phase) % 1f
                    val x = (cx - offset * (cx - start)).coerceAtLeast(start)
                    val radius = (2.1f + (index % 2) * 1.2f) * density
                    drawCircle(Color(0xFFFFC857).copy(alpha = 0.45f + 0.4f * offset), radius, Offset(x, centerY - 5.dp.toPx() * offset))
                }
                drawCircle(Color(0xFFFF7043), 7.dp.toPx(), Offset(cx, centerY))
                drawCircle(Color(0xFFFFD180), 3.dp.toPx(), Offset(cx, centerY))
            }
            "Bubble wand" -> {
                drawLine(accent.copy(alpha = 0.62f), Offset(start, centerY), Offset(cx, centerY), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                if (fraction > 0f) repeat(7) { index ->
                    val progress = ((index + 1) / 8f) * fraction
                    val drift = if (reduceMotion) 0f else phase * 7.dp.toPx()
                    val radius = (2f + (index % 3) * 1.1f) * density
                    drawCircle(Color(0xFF91E8F7).copy(alpha = 0.74f), radius, Offset(start + (end - start) * progress, centerY - (index % 3) * 5.dp.toPx() - drift))
                    drawCircle(Color.White.copy(alpha = 0.9f), radius * 0.28f, Offset(start + (end - start) * progress - radius * 0.3f, centerY - (index % 3) * 5.dp.toPx() - drift - radius * 0.2f))
                }
                drawCircle(accent, 6.dp.toPx(), Offset(cx, centerY))
            }
            "Vinyl groove" -> {
                drawLine(accent.copy(alpha = 0.5f), Offset(start, centerY), Offset(cx, centerY), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.42f), Offset(start, centerY - 1.dp.toPx()), Offset(cx, centerY - 1.dp.toPx()), strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(accent, 6.dp.toPx(), Offset(cx, centerY))
                drawCircle(surfaceColor, 2.dp.toPx(), Offset(cx, centerY))
            }
            else -> {
                val activeColor = if (light) Color.White else accent
                drawLine(activeColor, Offset(start, centerY), Offset(cx, centerY), strokeWidth = trackWidth, cap = StrokeCap.Round)
                if (displayStyle == "Theme" && thumb != null) drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawBitmap(thumb!!, null, RectF(cx - 12.dp.toPx(), centerY - 12.dp.toPx(), cx + 12.dp.toPx(), centerY + 12.dp.toPx()), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                } else drawCircle(activeColor, if (displayStyle == "Material 3") 6.dp.toPx() else 5.dp.toPx(), Offset(cx, centerY))
            }
        }
    }
}

@Composable
private fun EditTagsDialog(track: Track, onDismiss: () -> Unit, onSave: (Track) -> Unit) {
    var title by remember(track.uri) { mutableStateOf(track.title) }
    var artist by remember(track.uri) { mutableStateOf(track.artist) }
    var albumArtist by remember(track.uri) { mutableStateOf(track.albumArtist) }
    var album by remember(track.uri) { mutableStateOf(track.album) }
    var trackNumber by remember(track.uri) { mutableStateOf(track.trackNumber) }
    var disc by remember(track.uri) { mutableStateOf(track.discNumber) }
    var year by remember(track.uri) { mutableStateOf(track.year) }
    var genre by remember(track.uri) { mutableStateOf(track.genre) }
    var composer by remember(track.uri) { mutableStateOf(track.composer) }
    var comment by remember(track.uri) { mutableStateOf(track.comment) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit music tags") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true)
                OutlinedTextField(albumArtist, { albumArtist = it }, label = { Text("Album artist") }, singleLine = true)
                OutlinedTextField(album, { album = it }, label = { Text("Album") }, singleLine = true)
                OutlinedTextField(trackNumber, { trackNumber = it }, label = { Text("Track number") }, singleLine = true)
                OutlinedTextField(disc, { disc = it }, label = { Text("Disc number") }, singleLine = true)
                OutlinedTextField(year, { year = it }, label = { Text("Year") }, singleLine = true)
                OutlinedTextField(genre, { genre = it }, label = { Text("Genre") }, singleLine = true)
                OutlinedTextField(composer, { composer = it }, label = { Text("Composer") }, singleLine = true)
                OutlinedTextField(comment, { comment = it }, label = { Text("Comment") }, minLines = 2)
                Text("These edits update Sonora's library metadata. The source audio file's embedded tags are not rewritten.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(track.copy(title = title, artist = artist, albumArtist = albumArtist, album = album, trackNumber = trackNumber, discNumber = disc, year = year, genre = genre, composer = composer, comment = comment)) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun QueueDialog(player: Player?, tracks: List<Track>, onDismiss: () -> Unit, onPlay: (List<Track>, Int) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Queue · ${player?.mediaItemCount ?: 0}") }, text = {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            val itemCount = player?.mediaItemCount ?: 0
            items(itemCount) { index ->
                val uri = player?.getMediaItemAt(index)?.mediaId
                val track = tracks.firstOrNull { it.uri == uri }
                Row(Modifier.fillMaxWidth().clickable { if (track != null) onPlay(tracks, tracks.indexOf(track)); onDismiss() }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Text("${index + 1}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(30.dp)); Column { Text(track?.title ?: player?.getMediaItemAt(index)?.mediaMetadata?.title?.toString().orEmpty(), maxLines = 1); Text(track?.artist.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) } }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}

@Composable
private fun AddToPlaylistDialog(track: Track, playlistNames: List<String>, onDismiss: () -> Unit, onAdd: (String, String) -> Unit, onCreate: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add to playlist") }, text = {
        if (playlistNames.isEmpty()) Text("Create a playlist first, then add this track.")
        else Column { playlistNames.forEach { name -> TextButton(onClick = { onAdd(name, track.uri) }, Modifier.fillMaxWidth()) { Icon(Icons.Outlined.QueueMusic, null); Spacer(Modifier.width(10.dp)); Text(name, Modifier.weight(1f)); Icon(Icons.Outlined.Add, null) } } }
    }, confirmButton = { TextButton(onClick = onCreate) { Text("New playlist") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun TuningSlider(title: String, subtitle: String, value: Float, min: Float, max: Float, label: String, enabled: Boolean = true, onValue: (Float) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = sonoraSurface()), shape = sonoraCardShape()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Medium, fontSize = 13.sp); Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }; Text(label, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp) }
            Slider(value = value.coerceIn(min, max), onValueChange = onValue, valueRange = min..max, enabled = enabled)
        }
    }
}

@Composable
private fun ToggleCard(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val hapticsEnabled = LocalSonoraHaptics.current
    Row(Modifier.fillMaxWidth().clip(sonoraCardShape()).background(sonoraSurface()).padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) { Text(title, fontWeight = FontWeight.Medium, fontSize = 13.sp); Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, lineHeight = 14.sp) }
        Switch(checked = checked, onCheckedChange = { value -> if (hapticsEnabled) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onChange(value) }, enabled = enabled)
    }
}

@Composable
private fun NoticeCard(title: String, message: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(Modifier.fillMaxWidth().clip(sonoraCardShape()).background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp)); Spacer(Modifier.width(10.dp)); Column { Text(title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp); Spacer(Modifier.height(3.dp)); Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, lineHeight = 14.sp) }
    }
}

@Composable
private fun EmptyState(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 34.dp, vertical = 38.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(60.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp)) }
        Spacer(Modifier.height(12.dp)); Text(title, fontWeight = FontWeight.SemiBold); Spacer(Modifier.height(4.dp)); Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun SectionTitle(title: String) { Text(title.uppercase(), Modifier.padding(top = 5.dp, bottom = 1.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = MaterialTheme.colorScheme.primary) }

@Composable
private fun AlbumTile(color: Color, modifier: Modifier = Modifier, imagePath: String = "", vinyl: Boolean = false) {
    val context = LocalContext.current
    val actualPath = imagePath.ifBlank { CustomAssetStore.path(context, "Album placeholder") }
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = actualPath) {
        value = if (actualPath.isBlank()) null else withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(actualPath) }.getOrNull() }
    }
    Box(modifier.clip(if (vinyl) CircleShape else RoundedCornerShape(13.dp)).background(Brush.linearGradient(listOf(color.copy(alpha = 0.9f), Color(0xFF382A43), Color(0xFF14121A)))), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(bitmap!!.asImageBitmap(), contentDescription = "Album artwork", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(Color.White.copy(alpha = 0.12f), radius = size.minDimension * 0.35f, center = Offset(size.width * 0.72f, size.height * 0.25f), style = Stroke(1.dp.toPx()))
                drawCircle(Color.Black.copy(alpha = 0.18f), radius = size.minDimension * 0.25f, center = Offset(size.width * 0.3f, size.height * 0.75f))
            }
            Icon(Icons.Outlined.MusicNote, null, tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(19.dp))
        }
        if (vinyl) Canvas(Modifier.fillMaxSize()) {
            for (ring in 1..7) drawCircle(Color.Black.copy(alpha = 0.16f), size.minDimension * ring / 16f, center = Offset(size.width / 2f, size.height / 2f), style = Stroke(1.dp.toPx()))
            drawCircle(Color.White.copy(alpha = 0.65f), size.minDimension * 0.12f, center = Offset(size.width / 2f, size.height / 2f))
            drawCircle(color, size.minDimension * 0.06f, center = Offset(size.width / 2f, size.height / 2f))
        }
    }
}

@Composable
private fun SpinningAlbumTile(color: Color, modifier: Modifier, imagePath: String, spinning: Boolean) {
    var angle by remember(imagePath) { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) {
        while (spinning) { angle = (angle + 1.2f) % 360f; delay(32) }
    }
    AlbumTile(color, modifier.graphicsLayer(rotationZ = angle), imagePath, vinyl = true)
}

@Composable
private fun ArtistAvatar(name: String, color: Color, imagePath: String = "") {
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = imagePath) {
        value = if (imagePath.isBlank()) null else withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(imagePath) }.getOrNull() }
    }
    Box(Modifier.size(46.dp).clip(CircleShape).background(Brush.linearGradient(listOf(color, Color(0xFF473855)))), contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap!!.asImageBitmap(), contentDescription = "$name artist image", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(name.take(1).uppercase(), fontWeight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.width(92.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        Text(value, Modifier.weight(1f), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PeakMeter(level: Float, style: String, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier.height(if (style == "3D") 48.dp else 12.dp)) {
        val amount = level.coerceIn(0f, 1f)
        if (style == "2D") {
            drawRoundRect(accent.copy(alpha = 0.18f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f))
            drawRoundRect(accent, size = androidx.compose.ui.geometry.Size(size.width * amount, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f))
        } else {
            val bars = 32
            val gap = 3.dp.toPx()
            val barWidth = (size.width - gap * (bars - 1)) / bars
            repeat(bars) { index ->
                val envelope = (0.25f + 0.75f * kotlin.math.abs(kotlin.math.sin(index * 0.51f)))
                val height = size.height * (amount * envelope).coerceIn(0.05f, 1f)
                val x = index * (barWidth + gap)
                drawRoundRect(accent.copy(alpha = 0.75f + envelope * 0.25f), topLeft = Offset(x, size.height - height), size = androidx.compose.ui.geometry.Size(barWidth, height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f))
            }
        }
    }
}

@Composable
private fun sonoraSurface(): Color {
    val colors = MaterialTheme.colorScheme
    val style = LocalVisualStyle.current
    return when (style) {
        "Pixel" -> colors.surfaceContainerLow
        "Material Expressive" -> colors.surfaceContainerLow
        "Namida" -> colors.surfaceVariant
        "Spotify", "YouTube Music" -> colors.surface
        "Frutiger Aero", "Aero" -> colors.surface.copy(alpha = if (LocalFrostedGlass.current) 0.72f else 0.9f)
        "Windows Aero", "Fluent" -> colors.surface.copy(alpha = if (LocalFrostedGlass.current) 0.76f else 0.94f)
        "Apple Music" -> colors.surfaceContainerLow
        "Nothing" -> colors.surface
        "Winamp Classic" -> colors.surfaceVariant
        "Y2K" -> colors.surface.copy(alpha = 0.88f)
        else -> colors.surface.copy(alpha = if (LocalFrostedGlass.current) 0.84f else 1f)
    }
}

@Composable
private fun sonoraTrackRowColor(): Color = when (LocalVisualStyle.current) {
    "Pixel", "Material Expressive", "Namida", "Spotify", "YouTube Music", "Winamp Classic" -> sonoraSurface()
    else -> Color.Transparent
}

@Composable
private fun ThemedNavigationIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String) {
    val style = LocalVisualStyle.current
    val tint = androidx.compose.material3.LocalContentColor.current
    when (style) {
        "Frutiger Aero", "Aero" -> {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFFB7FFF2), Color(0xFF39B9CA), Color(0xFF147687)))), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(Color.White.copy(alpha = 0.32f), size.minDimension * 0.34f, Offset(size.width * 0.34f, size.height * 0.24f))
                    drawCircle(Color.White.copy(alpha = 0.35f), size.minDimension * 0.41f, style = Stroke(1.dp.toPx()))
                }
                Icon(icon, description, tint = Color.White, modifier = Modifier.size(19.dp))
            }
        }
        "Windows Aero", "Fluent" -> {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.58f), MaterialTheme.colorScheme.primary.copy(alpha = 0.84f), MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f)))), contentAlignment = Alignment.Center) {
                Icon(icon, description, tint = Color.White, modifier = Modifier.size(19.dp))
            }
        }
        "Winamp Classic" -> {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF11190F)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    for (index in 0..3) drawLine(Color(0xFFB5F35D).copy(alpha = 0.26f), Offset(size.width * (0.18f + index * 0.2f), size.height * 0.18f), Offset(size.width * (0.18f + index * 0.2f), size.height * 0.82f), 1.dp.toPx())
                }
                Icon(icon, description, tint = Color(0xFFB5F35D), modifier = Modifier.size(18.dp))
            }
        }
        "Nothing" -> {
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0xFF1A1111)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) { drawCircle(Color(0xFFFF3B30).copy(alpha = 0.8f), size.minDimension * 0.46f, style = Stroke(1.dp.toPx())) }
                Icon(icon, description, tint = Color(0xFFFF6B60), modifier = Modifier.size(18.dp))
            }
        }
        else -> Icon(icon, description, tint = tint)
    }
}

@Composable
private fun sonoraCardShape(): RoundedCornerShape {
    val base = LocalCardRadius.current.value
    val radius = when (LocalVisualStyle.current) {
        "Frutiger Aero", "Aero", "Y2K" -> base * 1.18f
        "Material Expressive" -> base * 1.12f
        "Vaporwave" -> base * 1.05f
        "Namida" -> base * 0.82f
        "Windows Aero", "Fluent" -> base * 0.62f
        "Spotify", "YouTube Music" -> base * 0.48f
        "Apple Music" -> base * 0.9f
        "Nothing" -> base * 0.3f
        "Winamp Classic", "Retro" -> base * 0.16f
        "Minimal" -> base * 0.52f
        else -> base
    }.coerceIn(3f, 38f).dp
    return RoundedCornerShape(radius)
}

@Composable
private fun VinylArtwork(modifier: Modifier = Modifier, color: Color, spinning: Boolean = false) {
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(spinning) { while (spinning) { rotation = (rotation + 1.2f) % 360f; delay(32) } }
    Canvas(modifier) {
        val radius = size.minDimension * 0.48f
        val center = Offset(size.width / 2, size.height / 2)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF3C3541), Color(0xFF17141B), Color(0xFF08070A)), center, radius), radius, center)
        for (i in 1..8) drawCircle(Color.White.copy(alpha = 0.055f), radius * (i / 9f), center, style = Stroke(0.7.dp.toPx()))
        drawCircle(Brush.linearGradient(listOf(color, Color(0xFFE1B8E9))), radius * 0.36f, center)
        drawCircle(Color(0xFF241C2A), radius * 0.11f, center)
        val angle = rotation * PI / 180
        drawLine(Color.White.copy(alpha = 0.23f), Offset(center.x + cos(angle).toFloat() * radius * 0.16f, center.y + sin(angle).toFloat() * radius * 0.16f), Offset(center.x + cos(angle).toFloat() * radius * 0.32f, center.y + sin(angle).toFloat() * radius * 0.32f), 1.dp.toPx(), cap = StrokeCap.Round)
    }
}

private fun usbRoute(context: Context): Pair<Boolean, String> {
    val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val usbTypes = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET)
    val device = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in usbTypes }
    if (device == null) return false to "No USB DAC output is currently visible to Android. The standard Android audio route may resample audio."
    val rates = device.sampleRates.filter { it > 0 }.distinct().sorted()
    val rateText = rates.take(8).joinToString(", ").ifBlank { "rate not reported" }
    return true to "${device.productName} · advertised sample rates: $rateText Hz. Route is detected; bit-perfect output is not measured."
}

private fun Float.formatDb(): String = if (this > 0f) "+%.1f".format(this) else "%.1f".format(this)
private fun Float.formatQ(): String = "%.2f".format(this)
private fun frequencyLabel(value: Float): String = if (value >= 1000f) "%.2f kHz".format(value / 1000f) else "%.0f Hz".format(value)
private fun timeLabel(milliseconds: Long): String { val seconds = milliseconds.coerceAtLeast(0L) / 1000; return "%d:%02d".format(seconds / 60, seconds % 60) }

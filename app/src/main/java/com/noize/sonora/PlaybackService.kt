package com.noize.sonora

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

object PlaybackActions {
    @Volatile private var fadePauseAction: (() -> Unit)? = null
    internal fun installPauseAction(action: (() -> Unit)?) { fadePauseAction = action }
    fun pauseWithFade(fallback: Player?) {
        val action = fadePauseAction
        if (action != null) action() else fallback?.pause()
    }
}

@UnstableApi
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private val handler = Handler(Looper.getMainLooper())
    private var fadeStart = 0L
    private var fadeDuration = 0
    private var pauseFadeStart = 0L
    private var pauseFadeDuration = 0
    private var pauseFadeActive = false
    private var resumeFadePending = false
    private val fadeTicker = object : Runnable {
        override fun run() {
            if (!::player.isInitialized || player.playbackState == Player.STATE_IDLE) return
            val settings = DspEngine.current()
            val multiplier = if (settings.directOutput) 1f else {
                val fadeIn = if (fadeDuration > 0) shapeFade(((android.os.SystemClock.elapsedRealtime() - fadeStart).toFloat() / fadeDuration).coerceIn(0f, 1f), settings.fadeCurve) else 1f
                if (fadeIn >= 1f) fadeDuration = 0
                val remaining = if (player.duration > 0) player.duration - player.currentPosition else Long.MAX_VALUE
                val fadeOutDuration = settings.fadeOutMs
                val fadeOut = if (fadeOutDuration > 0 && remaining < fadeOutDuration) shapeFade((remaining.toFloat() / fadeOutDuration).coerceIn(0f, 1f), settings.fadeCurve) else 1f
                val pauseFade = if (pauseFadeActive) {
                    val progress = ((android.os.SystemClock.elapsedRealtime() - pauseFadeStart).toFloat() / pauseFadeDuration).coerceIn(0f, 1f)
                    if (progress >= 1f) {
                        pauseFadeActive = false
                        resumeFadePending = true
                        player.pause()
                    }
                    shapeFade(1f - progress, settings.fadeCurve)
                } else 1f
                minOf(fadeIn, fadeOut, pauseFade)
            }
            player.volume = if (settings.directOutput) 1f else settings.outputVolume.coerceIn(0f, 1f) * multiplier
            if (player.isPlaying || fadeDuration > 0 || pauseFadeActive) handler.postDelayed(this, 40)
        }
    }

    override fun onCreate() {
        super.onCreate()
        DspEngine.update(SettingsStore.load(this))
        val renderers = object : DefaultRenderersFactory(this) {
            init { setEnableDecoderFallback(true) }
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(DspEngine.processor))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                    .build()
            }
        }
        player = ExoPlayer.Builder(this, renderers).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
            addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = beginFadeIn()
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) {
                        if (resumeFadePending || currentPosition < 500L) {
                            resumeFadePending = false
                            beginFadeIn()
                        }
                        handler.removeCallbacks(fadeTicker)
                        handler.post(fadeTicker)
                    }
                }
            })
        }
        session = MediaSession.Builder(this, player).build()
        PlaybackActions.installPauseAction(::pauseWithFade)
    }

    private fun pauseWithFade() {
        if (!::player.isInitialized || !player.isPlaying) return
        val settings = DspEngine.current()
        pauseFadeDuration = if (settings.directOutput) 0 else settings.pauseFadeMs.coerceIn(0, 5000)
        if (pauseFadeDuration == 0) {
            player.pause()
            return
        }
        pauseFadeStart = android.os.SystemClock.elapsedRealtime()
        pauseFadeActive = true
        handler.removeCallbacks(fadeTicker)
        handler.post(fadeTicker)
    }

    private fun beginFadeIn() {
        val settings = DspEngine.current()
        fadeDuration = if (settings.directOutput) 0 else settings.fadeInMs.coerceIn(0, 12000)
        fadeStart = android.os.SystemClock.elapsedRealtime()
        if (::player.isInitialized) player.volume = if (fadeDuration > 0) 0f else 1f
        handler.removeCallbacks(fadeTicker)
        handler.post(fadeTicker)
    }

    private fun shapeFade(value: Float, curve: String): Float = when (curve) {
        "Linear" -> value
        "Equal power" -> kotlin.math.sin(value * Math.PI / 2.0).toFloat()
        else -> value * value * (3f - 2f * value)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!SettingsStore.load(this).keepPlayingInBackground && ::player.isInitialized) {
            player.pause()
            player.stop()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        PlaybackActions.installPauseAction(null)
        handler.removeCallbacks(fadeTicker)
        if (::session.isInitialized) session.release()
        if (::player.isInitialized) player.release()
        super.onDestroy()
    }
}

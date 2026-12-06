package com.example.localplayer.audio

import android.content.Intent
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.localplayer.App
import com.example.localplayer.util.AudioRoute
import com.example.localplayer.util.AudioRoutes
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import android.media.AudioAttributes as PlatformAudioAttributes

/**
 * Media3 MediaSessionService: foreground service (mediaPlayback) + wake lock so One UI's Device Care
 * does not kill playback with the screen off. Handles Android 14 bit-perfect USB DAC mixer attributes.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var bitPerfect = false
    private var route = AudioRoute.SPEAKER
    private var sampleRate = 0

    override fun onCreate() {
        super.onCreate()
        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)

        player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        session = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>
                ): ListenableFuture<MutableList<MediaItem>> {
                    val resolved = mediaItems.map {
                        it.buildUpon().setUri(it.requestMetadata.mediaUri ?: it.localConfiguration?.uri).build()
                    }.toMutableList()
                    return Futures.immediateFuture(resolved)
                }
            })
            .build()

        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                val g = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                sampleRate = g?.getTrackFormat(0)?.sampleRate?.takeIf { it > 0 } ?: 0
                applyBitPerfect()
            }
        })

        val app = application as App
        scope.launch {
            app.settings.settings.map { it.bitPerfect }.distinctUntilChanged().collect {
                bitPerfect = it
                applyBitPerfect()
            }
        }
        scope.launch {
            AudioRoutes.flow(this@PlaybackService).collect {
                route = it
                applyBitPerfect()
            }
        }
    }

    private fun applyBitPerfect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try { applyBitPerfectApi34() } catch (_: Exception) { }
        }
    }

    /**
     * USB DAC: asks the platform mixer for MIXER_BEHAVIOR_BIT_PERFECT (no resampling / volume / effects).
     * The built-in 3.5 mm jack has no bit-perfect mixer mode on Android, so there we only keep the pipeline
     * clean (PCM, no app-side DSP, no float conversion) – Samsung system effects can't be disabled by apps.
     */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun applyBitPerfectApi34() {
        val am = getSystemService(AudioManager::class.java) ?: return
        val usb = AudioRoutes.usbDevice(am) ?: return
        val attrs = PlatformAudioAttributes.Builder()
            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        if (!bitPerfect) {
            am.clearPreferredMixerAttributes(attrs, usb)
            return
        }
        val bp = am.getSupportedMixerAttributes(usb)
            .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
        if (bp.isEmpty()) return
        val pick = bp.firstOrNull { it.format.sampleRate == sampleRate }
            ?: bp.maxByOrNull { it.format.sampleRate } ?: return
        am.setPreferredMixerAttributes(attrs, usb, pick)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

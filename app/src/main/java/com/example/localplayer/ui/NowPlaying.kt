package com.example.localplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.example.localplayer.audio.AudioInfo
import com.example.localplayer.util.AudioRoute
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun NowPlayingScreen(vm: MainViewModel, actions: TrackActions, onClose: () -> Unit) {
    val low = LocalLowProfile.current
    val hz = LocalRefreshHz.current
    val settings by vm.settings.collectAsStateWithLifecycleCompat()
    val ps by vm.playerState.collectAsStateWithLifecycleCompat()
    val track by vm.currentTrack.collectAsStateWithLifecycleCompat()
    val art by vm.art.collectAsStateWithLifecycleCompat()
    val accent by vm.accent.collectAsStateWithLifecycleCompat()
    val info by vm.audioInfo.collectAsStateWithLifecycleCompat()
    val route by vm.route.collectAsStateWithLifecycleCompat()
    val lyrics by vm.lyrics.collectAsStateWithLifecycleCompat()
    val waveform by vm.waveform.collectAsStateWithLifecycleCompat()

    var polled by remember { mutableLongStateOf(0L) }
    LaunchedEffect(low) {
        while (true) {
            polled = vm.position()
            delay(if (low) 1000L else 200L) // 1 Hz polling in Low-Profile mode
        }
    }
    var showQueue by remember { mutableStateOf(false) }

    val showWave = settings.waveformVisible && !low
    val duration = ps.durationMs.coerceAtLeast(1L)
    val shown = rememberPacedPosition(polled, ps.isPlaying, ps.durationMs, hz, enabled = showWave)
    val artBmp = art
    val artImage = remember(artBmp) { artBmp?.asImageBitmap() }

    val enter: EnterTransition = if (low) EnterTransition.None else fadeIn() + expandVertically()
    val exit: ExitTransition = if (low) ExitTransition.None else fadeOut() + shrinkVertically()
    val bg = MaterialTheme.colorScheme.background

    Box(Modifier.fillMaxSize()) {
        if (!low && artImage != null) {
            Image(artImage, null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(80.dp).alpha(0.45f))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, bg))))
        }
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp)
        ) {
            // ---- top bar ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Close") }
                Spacer(Modifier.weight(1f))
                RefreshPill(settings.refreshRate, low) { vm.cycleRefresh() }
                IconToggle(Icons.Rounded.BatterySaver, settings.lowProfile || low, "Low-Profile battery mode") {
                    vm.setLowProfile(!settings.lowProfile)
                }
                IconToggle(Icons.Rounded.Lyrics, settings.lyricsVisible, "Toggle lyrics") {
                    vm.setLyricsVisible(!settings.lyricsVisible)
                }
                IconToggle(Icons.Rounded.GraphicEq, settings.waveformVisible, "Toggle waveform") {
                    vm.setWaveformVisible(!settings.waveformVisible)
                }
                track?.let { TrackMenu(it, actions) }
            }

            // ---- artwork / lyrics area ----
            Column(Modifier.weight(1f).fillMaxWidth()) {
                AnimatedVisibility(
                    visible = !settings.lyricsVisible, enter = enter, exit = exit,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        ArtBox(artImage, low, accent, Modifier.fillMaxWidth(0.85f).aspectRatio(1f))
                        Spacer(Modifier.height(20.dp))
                        TitleBlock(ps.title, ps.artist, centered = true)
                    }
                }
                AnimatedVisibility(
                    visible = settings.lyricsVisible, enter = enter, exit = exit,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ArtBox(artImage, low, accent, Modifier.size(64.dp))
                            Spacer(Modifier.size(14.dp))
                            TitleBlock(ps.title, ps.artist, centered = false)
                        }
                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.weight(1f).fillMaxWidth().glass(low)) {
                            LyricsView(lyrics, polled, low, onSeek = { ms -> polled = ms; vm.seekTo(ms) })
                        }
                    }
                }
            }

            // ---- audio metadata ----
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(routeIcon(route), null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(6.dp))
                Text(
                    metaText(info, route, settings.bitPerfect),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(6.dp))

            // ---- waveform / progress ----
            AnimatedVisibility(visible = showWave, enter = enter, exit = exit) {
                WaveformScrubber(
                    amps = waveform,
                    progress = shown.toFloat() / duration,
                    accent = accent,
                    onSeekFraction = { f -> val ms = (f * duration).toLong(); polled = ms; vm.seekTo(ms) }
                )
            }
            AnimatedVisibility(visible = !showWave, enter = enter, exit = exit) {
                MinimalProgressBar(
                    progress = polled.toFloat() / duration,
                    color = if (low) Color.White else accent,
                    onSeek = { f -> val ms = (f * duration).toLong(); polled = ms; vm.seekTo(ms) }
                )
            }
            Row(Modifier.fillMaxWidth()) {
                val t = if (showWave) shown else polled
                Text(fmtTime(t), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(fmtTime(ps.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // ---- transport ----
            Row(
                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconToggle(Icons.Rounded.Shuffle, ps.shuffle, "Shuffle") { vm.toggleShuffle() }
                IconButton(onClick = { vm.previous() }) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(34.dp)) }
                val playBg = if (low) Modifier.border(1.dp, Color.White, CircleShape) else Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
                Box(
                    Modifier.size(68.dp).clip(CircleShape).then(playBg).clickableNoRipple { vm.togglePlay() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause",
                        Modifier.size(38.dp),
                        tint = if (low) Color.White else MaterialTheme.colorScheme.onPrimary
                    )
                }
                IconButton(onClick = { vm.next() }) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(34.dp)) }
                IconToggle(
                    if (ps.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    ps.repeatMode != Player.REPEAT_MODE_OFF, "Repeat"
                ) { vm.cycleRepeat() }
                IconToggle(Icons.Rounded.QueueMusic, showQueue, "Queue") { showQueue = true }
            }
        }
    }

    if (showQueue) {
        QueueDialog(ps.queue, ps.currentIndex, onPlay = { vm.skipTo(it) }, onRemove = { vm.removeFromQueue(it) },
            onDismiss = { showQueue = false })
    }
}

@Composable
private fun TitleBlock(title: String, artist: String, centered: Boolean) {
    Column(horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start)
        Text(artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ArtBox(bitmap: ImageBitmap?, low: Boolean, accent: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(if (low) 12.dp else 24.dp)
    if (low || bitmap == null) {
        Box(modifier.border(1.dp, Color(0xFF444444), shape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.fillMaxSize(0.4f), tint = Color(0xFF888888))
        }
    } else {
        Image(
            bitmap, null, contentScale = ContentScale.Crop,
            modifier = modifier.shadow(16.dp, shape, ambientColor = accent, spotColor = accent).clip(shape)
        )
    }
}

private fun routeIcon(r: AudioRoute) = when (r) {
    AudioRoute.USB_DAC -> Icons.Rounded.Usb
    AudioRoute.BLUETOOTH -> Icons.Rounded.Bluetooth
    AudioRoute.WIRED_JACK -> Icons.Rounded.Headphones
    AudioRoute.SPEAKER -> Icons.Rounded.Speaker
}

private fun metaText(info: AudioInfo?, route: AudioRoute, bitPerfect: Boolean): String {
    val parts = ArrayList<String>()
    if (info != null) {
        parts += info.format
        val bd = info.bitDepth?.let { "$it-bit" }
        val sr = info.sampleRateHz?.let {
            if (it % 1000 == 0) "${it / 1000} kHz" else String.format(Locale.US, "%.1f kHz", it / 1000f)
        }
        listOfNotNull(bd, sr).takeIf { it.isNotEmpty() }?.let { parts += it.joinToString(" / ") }
        info.bitrateKbps?.let { parts += String.format(Locale.US, "%,d kbps", it) }
    }
    parts += when (route) {
        AudioRoute.USB_DAC -> if (bitPerfect) "USB DAC · bit-perfect" else "USB DAC"
        AudioRoute.BLUETOOTH -> "Bluetooth"
        AudioRoute.WIRED_JACK -> "3.5 mm Jack"
        AudioRoute.SPEAKER -> "Speaker"
    }
    return parts.joinToString(" • ")
}

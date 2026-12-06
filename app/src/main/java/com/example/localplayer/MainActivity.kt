package com.example.localplayer

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.localplayer.data.TrackEntity
import com.example.localplayer.ui.AppTheme
import com.example.localplayer.ui.IconToggle
import com.example.localplayer.ui.LibraryScreen
import com.example.localplayer.ui.LocalLowProfile
import com.example.localplayer.ui.LocalRefreshHz
import com.example.localplayer.ui.LyricsEditorDialog
import com.example.localplayer.ui.MainViewModel
import com.example.localplayer.ui.MiniPlayer
import com.example.localplayer.ui.NowPlayingScreen
import com.example.localplayer.ui.PlaylistDetailScreen
import com.example.localplayer.ui.PlaylistPickerDialog
import com.example.localplayer.ui.PlaylistsScreen
import com.example.localplayer.ui.RefreshPill
import com.example.localplayer.ui.SettingsScreen
import com.example.localplayer.ui.TrackActions
import kotlin.math.abs

/** Locks the window to the closest supported display mode (e.g. 60/90/120 Hz on the Galaxy A52s 5G). */
object RefreshRateManager {
    /** @param targetHz 0 = system default. Returns the refresh rate the app should pace its frames to. */
    @Suppress("DEPRECATION")
    fun apply(activity: Activity, targetHz: Int): Float {
        val display: Display = (if (Build.VERSION.SDK_INT >= 30) activity.display
        else activity.windowManager.defaultDisplay) ?: return 60f
        val window = activity.window
        val lp = window.attributes
        val cur = display.mode
        val sameRes = display.supportedModes.filter {
            it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight
        }.ifEmpty { display.supportedModes.toList() }

        if (targetHz <= 0) {
            lp.preferredDisplayModeId = 0
            lp.preferredRefreshRate = 0f
            window.attributes = lp
            return sameRes.maxOfOrNull { it.refreshRate } ?: display.refreshRate
        }
        val best = sameRes.minWithOrNull(
            compareBy<Display.Mode> { abs(it.refreshRate - targetHz) }.thenBy { it.refreshRate }
        ) ?: return display.refreshRate
        if (lp.preferredDisplayModeId != best.modeId) {
            lp.preferredDisplayModeId = best.modeId
            lp.preferredRefreshRate = best.refreshRate
            window.attributes = lp
        }
        return best.refreshRate
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        (application as App).player.connect()
        setContent {
            val vm: MainViewModel = viewModel()
            val low by vm.effectiveLowProfile.collectAsStateWithLifecycle()
            val accent by vm.accent.collectAsStateWithLifecycle()
            val refresh by vm.effectiveRefresh.collectAsStateWithLifecycle()
            var appliedHz by remember { mutableFloatStateOf(60f) }
            LaunchedEffect(refresh) { appliedHz = RefreshRateManager.apply(this@MainActivity, refresh) }
            CompositionLocalProvider(LocalRefreshHz provides appliedHz) {
                AppTheme(lowProfile = low, accent = if (low) Color.White else accent) { AppRoot(vm) }
            }
        }
    }
}

@Composable
fun AppRoot(vm: MainViewModel) {
    val ctx = LocalContext.current
    val low = LocalLowProfile.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ps by vm.playerState.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openPlaylist by rememberSaveable { mutableStateOf<Long?>(null) }
    var nowPlaying by rememberSaveable { mutableStateOf(false) }
    var pickerTrack by remember { mutableStateOf<TrackEntity?>(null) }
    var lyricsTrack by remember { mutableStateOf<TrackEntity?>(null) }

    // ---- permissions ----
    val audioPerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val needed = remember {
        buildList {
            add(audioPerm)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    fun hasAudio() = ContextCompat.checkSelfPermission(ctx, audioPerm) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(hasAudio()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasAudio()
        if (granted) vm.rescan()
    }
    LaunchedEffect(Unit) {
        val missing = needed.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (hasAudio()) vm.rescan()
        if (missing.isNotEmpty()) launcher.launch(missing.toTypedArray())
    }

    val actions = remember {
        TrackActions(
            playNext = { vm.playNext(it) },
            enqueue = { vm.enqueue(it) },
            addToPlaylist = { pickerTrack = it },
            editLyrics = { lyricsTrack = it }
        )
    }

    BackHandler(enabled = nowPlaying) { nowPlaying = false }
    BackHandler(enabled = !nowPlaying && tab == 1 && openPlaylist != null) { openPlaylist = null }

    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(bg)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    when (tab) { 0 -> "Library"; 1 -> "Playlists"; else -> "Settings" },
                    style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f)
                )
                RefreshPill(settings.refreshRate, low) { vm.cycleRefresh() }
                IconToggle(Icons.Rounded.BatterySaver, settings.lowProfile || low, "Low-Profile battery mode") {
                    vm.setLowProfile(!settings.lowProfile)
                }
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> LibraryScreen(vm, ps, granted, { launcher.launch(needed.toTypedArray()) }, actions)
                    1 -> {
                        val id = openPlaylist
                        if (id == null) {
                            PlaylistsScreen(
                                playlists,
                                onOpen = { openPlaylist = it },
                                onCreate = { vm.createPlaylist(it) },
                                onRename = { pid, n -> vm.renamePlaylist(pid, n) },
                                onDelete = { vm.deletePlaylist(it) }
                            )
                        } else {
                            PlaylistDetailScreen(vm, playlists.firstOrNull { it.id == id }, id, { openPlaylist = null }, actions)
                        }
                    }
                    else -> SettingsScreen(vm)
                }
            }
            if (ps.mediaId != null) {
                MiniPlayer(ps, low, onOpen = { nowPlaying = true }, onToggle = { vm.togglePlay() }, onNext = { vm.next() })
            }
            NavigationBar(containerColor = Color.Transparent, windowInsets = WindowInsets(0)) {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Rounded.LibraryMusic, null) }, label = { Text("Library") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Rounded.QueueMusic, null) }, label = { Text("Playlists") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Rounded.Settings, null) }, label = { Text("Settings") })
            }
        }

        AnimatedVisibility(
            visible = nowPlaying,
            enter = if (low) EnterTransition.None else slideInVertically { it } + fadeIn(),
            exit = if (low) ExitTransition.None else slideOutVertically { it } + fadeOut()
        ) {
            Box(Modifier.fillMaxSize().background(bg)) { NowPlayingScreen(vm, actions) { nowPlaying = false } }
        }
    }

    pickerTrack?.let { t ->
        PlaylistPickerDialog(
            playlists,
            onPick = { vm.addToPlaylist(it, t.id); pickerTrack = null },
            onCreate = { name -> vm.createPlaylist(name) { id -> vm.addToPlaylist(id, t.id) }; pickerTrack = null },
            onDismiss = { pickerTrack = null }
        )
    }
    lyricsTrack?.let { t ->
        val loaded by produceLyrics(vm, t)
        if (loaded.first) {
            LyricsEditorDialog(
                track = t, initial = loaded.second, offline = settings.offlineMode,
                onFetch = { cb -> vm.fetchLyrics(t, cb) },
                onSave = { text, off -> vm.saveLyrics(t, text, off); lyricsTrack = null },
                onDismiss = { lyricsTrack = null }
            )
        }
    }
}

@Composable
private fun produceLyrics(vm: MainViewModel, t: TrackEntity) =
    androidx.compose.runtime.produceState(initialValue = false to (null as com.example.localplayer.data.LyricsData?), t.id) {
        value = true to vm.loadLyrics(t)
    }

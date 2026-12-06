@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.localplayer.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localplayer.audio.PlayerUi
import com.example.localplayer.data.PlaylistEntry
import com.example.localplayer.data.PlaylistUi
import com.example.localplayer.data.TrackEntity
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

class TrackActions(
    val playNext: (TrackEntity) -> Unit,
    val enqueue: (TrackEntity) -> Unit,
    val addToPlaylist: (TrackEntity) -> Unit,
    val editLyrics: (TrackEntity) -> Unit
)

@Composable
fun TrackMenu(track: TrackEntity, actions: TrackActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "More") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Play next") }, onClick = { open = false; actions.playNext(track) })
            DropdownMenuItem(text = { Text("Add to queue") }, onClick = { open = false; actions.enqueue(track) })
            DropdownMenuItem(text = { Text("Add to playlist") }, onClick = { open = false; actions.addToPlaylist(track) })
            DropdownMenuItem(text = { Text("Lyrics (edit / fetch / offset)") }, onClick = { open = false; actions.editLyrics(track) })
        }
    }
}

@Composable
fun TrackRow(track: TrackEntity, active: Boolean, onClick: () -> Unit, actions: TrackActions) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                "${track.artist} • ${track.album}", style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(fmtTime(track.durationMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TrackMenu(track, actions)
    }
}

@Composable
fun LibraryScreen(vm: MainViewModel, ps: PlayerUi, hasPermission: Boolean, onRequestPermission: () -> Unit, actions: TrackActions) {
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val filtered = remember(tracks, query) {
        if (query.isBlank()) tracks
        else tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text("Search ${tracks.size} tracks") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
        if (!hasPermission) {
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("Allow access to your audio files to build the library.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onRequestPermission) { Text("Grant permission") }
            }
        } else if (tracks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (scanning) "Scanning…" else "No music found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(filtered.size, key = { filtered[it].id }) { i ->
                    val t = filtered[i]
                    TrackRow(t, ps.mediaId == t.id.toString(), onClick = { vm.play(filtered, i) }, actions = actions)
                }
            }
        }
    }
}

@Composable
fun PlaylistsScreen(
    playlists: List<PlaylistUi>,
    onOpen: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit
) {
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<PlaylistUi?>(null) }
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = { creating = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
            Icon(Icons.Rounded.Add, null); Spacer(Modifier.size(6.dp)); Text("New playlist")
        }
        if (playlists.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No playlists yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(playlists, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().clickable { onOpen(p.id) }.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${p.count} tracks", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { renaming = p }) { Icon(Icons.Rounded.Edit, "Rename") }
                    IconButton(onClick = { onDelete(p.id) }) { Icon(Icons.Rounded.Delete, "Delete") }
                }
            }
        }
    }
    if (creating) TextInputDialog("New playlist", "", "Create", { onCreate(it); creating = false }, { creating = false })
    renaming?.let { p ->
        TextInputDialog("Rename playlist", p.name, "Save", { onRename(p.id, it); renaming = null }, { renaming = null })
    }
}

@Composable
fun PlaylistDetailScreen(vm: MainViewModel, playlist: PlaylistUi?, playlistId: Long, onBack: () -> Unit, actions: TrackActions) {
    val entries by remember(playlistId) { vm.playlistEntries(playlistId) }.collectAsStateWithLifecycle(emptyList())
    var local by remember { mutableStateOf<List<PlaylistEntry>>(emptyList()) }
    LaunchedEffect(entries) { local = entries }
    // Persist the new order shortly after a drag settles.
    LaunchedEffect(local) {
        kotlinx.coroutines.delay(700)
        val ids = local.map { it.rowId }
        if (ids.isNotEmpty() && ids != entries.map { it.rowId }) vm.reorderPlaylist(ids)
    }
    val lazyState = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(lazyState) { from, to ->
        local = local.toMutableList().apply { add(to.index, removeAt(from.index)) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Back") }
            Text(playlist?.name ?: "Playlist", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = { if (local.isNotEmpty()) vm.play(local.map { it.track }, 0) }) { Text("Play all") }
        }
        if (local.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Empty. Use ⋮ → Add to playlist on any track.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyColumn(state = lazyState, modifier = Modifier.fillMaxSize()) {
            items(local, key = { it.rowId }) { e ->
                ReorderableItem(reorder, key = e.rowId) { isDragging ->
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (isDragging) MaterialTheme.colorScheme.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { vm.play(local.map { it.track }, local.indexOf(e)) }
                            .padding(start = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.draggableHandle().padding(12.dp)) { Icon(Icons.Rounded.DragHandle, "Reorder") }
                        Column(Modifier.weight(1f)) {
                            Text(e.track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            Text(e.track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.removeEntry(e.rowId) }) { Icon(Icons.Rounded.Delete, "Remove") }
                        TrackMenu(e.track, actions)
                    }
                }
            }
        }
    }
}

@Composable
fun MiniPlayer(ps: PlayerUi, low: Boolean, onOpen: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).glass(low).clickable(onClick = onOpen).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(ps.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            Text(ps.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onToggle) { Icon(if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause") }
        IconButton(onClick = onNext) { Icon(Icons.Rounded.SkipNext, "Next") }
    }
}

@Composable
private fun rememberResumeTick(): Int {
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
}

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val lowEff by vm.effectiveLowProfile.collectAsStateWithLifecycle()
    val trackCount = vm.tracks.collectAsStateWithLifecycle().value.size
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    val allFiles = remember(tick) { Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager() }
    val batteryOk = remember(tick) {
        (ctx.getSystemService(android.content.Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        SectionTitle("Power")
        SwitchRow("Low-Profile Battery Mode", "Pure black monochrome UI, 60 Hz, no blur/waveform/art colors, 1 Hz UI polling. Audio quality unchanged.", s.lowProfile) { vm.setLowProfile(it) }
        SwitchRow("Auto-enable below 20% battery", "Temporarily applies Low-Profile mode when not charging.", s.autoLowProfile) { vm.setAutoLowProfile(it) }
        if (lowEff && !s.lowProfile) Text("Low-Profile is currently active because of low battery.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)

        SectionTitle("Display refresh rate")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Auto", 120 to "120 Hz", 90 to "90 Hz", 60 to "60 Hz").forEach { (v, label) ->
                FilterChip(selected = s.refreshRate == v, onClick = { vm.setRefreshRate(v) }, label = { Text(label) })
            }
        }
        Text(
            if (lowEff) "Locked to 60 Hz while Low-Profile mode is active; your choice is restored afterwards."
            else "Applied via preferredDisplayModeId on the closest supported mode.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)
        )

        SectionTitle("Audio")
        SwitchRow("Bit-Perfect Mode", "Android 14: requests bit-perfect mixer path for USB DACs (no resampling/effects). 3.5 mm jack keeps a clean PCM path; Samsung system effects can't be disabled by apps.", s.bitPerfect) { vm.setBitPerfect(it) }

        SectionTitle("Now Playing")
        SwitchRow("Show lyrics", "When hidden, artwork expands to centre stage.", s.lyricsVisible) { vm.setLyricsVisible(it) }
        SwitchRow("Show waveform visualizer", "When hidden, a minimal scrubbable progress line is used.", s.waveformVisible) { vm.setWaveformVisible(it) }

        SectionTitle("Privacy")
        SwitchRow("Strict Offline Mode", "Blocks every network request (online lyrics fetching).", s.offlineMode) { vm.setOffline(it) }

        SectionTitle("Library & permissions")
        Text("$trackCount tracks indexed", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { vm.rescan() }) { Text("Rescan library (internal + microSD)") }
        TextButton(onClick = {
            if (Build.VERSION.SDK_INT >= 30) {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            }
        }, enabled = !allFiles) { Text(if (allFiles) "All-files access granted (.lrc files readable)" else "Grant all-files access (read/write .lrc files)") }
        TextButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
        }, enabled = !batteryOk) { Text(if (batteryOk) "Battery optimisation: unrestricted" else "Exempt from battery optimisation (keeps playback alive)") }
        Text(
            "Samsung tip: Settings → Battery → Background usage limits → Never sleeping apps → add Local Player.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

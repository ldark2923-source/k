package com.example.localplayer.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.localplayer.App
import com.example.localplayer.audio.AudioInfo
import com.example.localplayer.audio.AudioInfoReader
import com.example.localplayer.audio.ArtLoader
import com.example.localplayer.audio.WaveformAnalyzer
import com.example.localplayer.data.AppSettings
import com.example.localplayer.data.LyricsData
import com.example.localplayer.data.PlaylistEntry
import com.example.localplayer.data.SettingsRepository
import com.example.localplayer.data.TrackEntity
import com.example.localplayer.util.AudioRoute
import com.example.localplayer.util.AudioRoutes
import com.example.localplayer.util.BatteryState
import com.example.localplayer.util.accentFromBitmap
import com.example.localplayer.util.batteryFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val a = app as App
    private val ctx = app
    private val eager = SharingStarted.Eagerly

    val settings: StateFlow<AppSettings> = a.settings.settings.stateIn(viewModelScope, eager, AppSettings())
    private val battery = batteryFlow(app).stateIn(viewModelScope, eager, BatteryState(100, false))

    /** Manual Low-Profile OR auto-enabled when battery < 20% (and not charging). */
    val effectiveLowProfile: StateFlow<Boolean> = combine(settings, battery) { s, b ->
        s.lowProfile || (s.autoLowProfile && b.percent < 20 && !b.charging)
    }.stateIn(viewModelScope, eager, false)

    /** Low-Profile forces 60Hz; turning it off restores the user's choice automatically. */
    val effectiveRefresh: StateFlow<Int> = combine(settings, effectiveLowProfile) { s, lp ->
        if (lp) 60 else s.refreshRate
    }.stateIn(viewModelScope, eager, 0)

    val tracks = a.db.library().observeTracks().stateIn(viewModelScope, eager, emptyList())
    val playlists = a.playlistRepo.playlists.stateIn(viewModelScope, eager, emptyList())
    val playerState = a.player.state
    val scanning = MutableStateFlow(false)
    val route: StateFlow<AudioRoute> = AudioRoutes.flow(app).stateIn(viewModelScope, eager, AudioRoute.SPEAKER)

    val currentTrack: StateFlow<TrackEntity?> = playerState.map { it.mediaId }.distinctUntilChanged()
        .mapLatest { id -> id?.toLongOrNull()?.let { a.db.library().getTrack(it) } }
        .stateIn(viewModelScope, eager, null)

    val art: StateFlow<Bitmap?> = combine(currentTrack, effectiveLowProfile) { t, lp -> t to lp }
        .mapLatest { (t, lp) -> if (t == null || lp) null else ArtLoader.load(ctx, t) }
        .stateIn(viewModelScope, eager, null)

    val accent: StateFlow<Color> = art.mapLatest { b -> if (b == null) DefaultAccent else accentFromBitmap(b) }
        .stateIn(viewModelScope, eager, DefaultAccent)

    val audioInfo: StateFlow<AudioInfo?> = currentTrack.transformLatest<TrackEntity?, AudioInfo?> { t ->
        emit(null)
        if (t != null) emit(AudioInfoReader.read(ctx, t))
    }.stateIn(viewModelScope, eager, null)

    /** Analysis runs only while visible and not in Low-Profile; changing either cancels the job. */
    val waveform: StateFlow<FloatArray?> = combine(currentTrack, settings, effectiveLowProfile) { t, s, lp ->
        if (t != null && s.waveformVisible && !lp) t else null
    }.distinctUntilChanged().transformLatest<TrackEntity?, FloatArray?> { t ->
        emit(null)
        if (t != null) emit(WaveformAnalyzer.analyze(ctx, t))
    }.stateIn(viewModelScope, eager, null)

    private val lyricsTick = MutableStateFlow(0)
    val lyrics: StateFlow<LyricsData?> = combine(currentTrack, lyricsTick) { t, _ -> t }
        .transformLatest<TrackEntity?, LyricsData?> { t ->
            emit(null)
            if (t != null) emit(a.lyricsRepo.load(t))
        }.stateIn(viewModelScope, eager, null)

    // ---- settings ----
    private fun update(block: suspend SettingsRepository.() -> Unit) {
        viewModelScope.launch { a.settings.block() }
    }
    fun setLowProfile(v: Boolean) = update { setLowProfile(v) }
    fun setAutoLowProfile(v: Boolean) = update { setAutoLowProfile(v) }
    fun setLyricsVisible(v: Boolean) = update { setLyricsVisible(v) }
    fun setWaveformVisible(v: Boolean) = update { setWaveformVisible(v) }
    fun setOffline(v: Boolean) = update { setOfflineMode(v) }
    fun setBitPerfect(v: Boolean) = update { setBitPerfect(v) }
    fun setRefreshRate(v: Int) = update { setRefreshRate(v) }
    fun cycleRefresh() {
        val next = when (settings.value.refreshRate) { 0 -> 120; 120 -> 90; 90 -> 60; else -> 0 }
        setRefreshRate(next)
    }

    // ---- library ----
    fun rescan() {
        if (scanning.value) return
        viewModelScope.launch {
            scanning.value = true
            try { a.scanner.scan() } catch (_: Exception) { } finally { scanning.value = false }
        }
    }

    // ---- playback ----
    fun position(): Long = a.player.position()
    fun play(list: List<TrackEntity>, index: Int) = a.player.playTracks(list, index)
    fun playNext(t: TrackEntity) = a.player.playNext(t)
    fun enqueue(t: TrackEntity) = a.player.addToQueue(t)
    fun togglePlay() = a.player.togglePlay()
    fun next() = a.player.next()
    fun previous() = a.player.previous()
    fun seekTo(ms: Long) = a.player.seekTo(ms)
    fun toggleShuffle() = a.player.toggleShuffle()
    fun cycleRepeat() = a.player.cycleRepeat()
    fun skipTo(i: Int) = a.player.skipTo(i)
    fun removeFromQueue(i: Int) = a.player.removeFromQueue(i)

    // ---- playlists ----
    fun playlistEntries(id: Long): Flow<List<PlaylistEntry>> = a.playlistRepo.entries(id)
    fun createPlaylist(name: String, then: (Long) -> Unit = {}) {
        viewModelScope.launch { then(a.playlistRepo.create(name)) }
    }
    fun renamePlaylist(id: Long, name: String) { viewModelScope.launch { a.playlistRepo.rename(id, name) } }
    fun deletePlaylist(id: Long) { viewModelScope.launch { a.playlistRepo.delete(id) } }
    fun addToPlaylist(pid: Long, tid: Long) { viewModelScope.launch { a.playlistRepo.addTrack(pid, tid) } }
    fun removeEntry(rowId: Long) { viewModelScope.launch { a.playlistRepo.removeEntry(rowId) } }
    fun reorderPlaylist(rowIds: List<Long>) { viewModelScope.launch { a.playlistRepo.reorder(rowIds) } }

    // ---- lyrics ----
    suspend fun loadLyrics(t: TrackEntity): LyricsData? = a.lyricsRepo.load(t)
    fun saveLyrics(t: TrackEntity, text: String, offsetMs: Long) {
        viewModelScope.launch {
            a.lyricsRepo.save(t, text, offsetMs, "user", true)
            lyricsTick.value++
        }
    }
    fun fetchLyrics(t: TrackEntity, onResult: (Result<String>) -> Unit) {
        viewModelScope.launch { onResult(a.lyricsRepo.fetchOnline(t)) }
    }
}

package com.example.localplayer

import android.app.Application
import com.example.localplayer.audio.PlayerConnection
import com.example.localplayer.data.AppDatabase
import com.example.localplayer.data.LyricsRepository
import com.example.localplayer.data.MediaStoreScanner
import com.example.localplayer.data.PlaylistRepository
import com.example.localplayer.data.SettingsRepository
import com.example.localplayer.util.NetworkGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {
    lateinit var settings: SettingsRepository
    lateinit var db: AppDatabase
    lateinit var player: PlayerConnection
    lateinit var scanner: MediaStoreScanner
    lateinit var lyricsRepo: LyricsRepository
    lateinit var playlistRepo: PlaylistRepository
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        db = AppDatabase.build(this)
        player = PlayerConnection(this)
        scanner = MediaStoreScanner(this, db.library())
        lyricsRepo = LyricsRepository(this, db.library())
        playlistRepo = PlaylistRepository(db)
        appScope.launch { settings.settings.collect { NetworkGuard.offline = it.offlineMode } }
    }
}

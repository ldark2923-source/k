package com.example.localplayer.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore by preferencesDataStore(name = "settings")

data class AppSettings(
    val lyricsVisible: Boolean = true,
    val waveformVisible: Boolean = true,
    /** 0 = auto/system, otherwise 60/90/120 */
    val refreshRate: Int = 0,
    val lowProfile: Boolean = false,
    val autoLowProfile: Boolean = false,
    val offlineMode: Boolean = false,
    val bitPerfect: Boolean = false
)

class SettingsRepository(private val context: Context) {
    private object K {
        val lyrics = booleanPreferencesKey("lyrics_visible")
        val wave = booleanPreferencesKey("waveform_visible")
        val refresh = intPreferencesKey("refresh_rate")
        val low = booleanPreferencesKey("low_profile")
        val autoLow = booleanPreferencesKey("auto_low_profile")
        val offline = booleanPreferencesKey("offline_mode")
        val bitPerfect = booleanPreferencesKey("bit_perfect")
    }

    val settings: Flow<AppSettings> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p: Preferences ->
            AppSettings(
                lyricsVisible = p[K.lyrics] ?: true,
                waveformVisible = p[K.wave] ?: true,
                refreshRate = p[K.refresh] ?: 0,
                lowProfile = p[K.low] ?: false,
                autoLowProfile = p[K.autoLow] ?: false,
                offlineMode = p[K.offline] ?: false,
                bitPerfect = p[K.bitPerfect] ?: false
            )
        }

    suspend fun setLyricsVisible(v: Boolean) { context.dataStore.edit { it[K.lyrics] = v } }
    suspend fun setWaveformVisible(v: Boolean) { context.dataStore.edit { it[K.wave] = v } }
    suspend fun setRefreshRate(v: Int) { context.dataStore.edit { it[K.refresh] = v } }
    suspend fun setLowProfile(v: Boolean) { context.dataStore.edit { it[K.low] = v } }
    suspend fun setAutoLowProfile(v: Boolean) { context.dataStore.edit { it[K.autoLow] = v } }
    suspend fun setOfflineMode(v: Boolean) { context.dataStore.edit { it[K.offline] = v } }
    suspend fun setBitPerfect(v: Boolean) { context.dataStore.edit { it[K.bitPerfect] = v } }
}

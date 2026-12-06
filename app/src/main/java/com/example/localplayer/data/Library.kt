package com.example.localplayer.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media as A
import androidx.room.withTransaction
import com.example.localplayer.lyrics.EmbeddedLyrics
import com.example.localplayer.lyrics.LrcParser
import com.example.localplayer.lyrics.ParsedLyrics
import com.example.localplayer.util.NetworkGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Scans internal storage and microSD (all MediaStore external volumes). */
class MediaStoreScanner(private val context: Context, private val dao: LibraryDao) {
    @Suppress("DEPRECATION")
    suspend fun scan(): Int = withContext(Dispatchers.IO) {
        val collection = if (Build.VERSION.SDK_INT >= 29)
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            A._ID, A.TITLE, A.ARTIST, A.ALBUM, A.ALBUM_ID, A.DURATION,
            A.DISPLAY_NAME, A.MIME_TYPE, A.SIZE, A.DATE_ADDED, A.DATA
        )
        val selection = "(${A.IS_MUSIC} != 0 OR ${A.DISPLAY_NAME} LIKE '%.dsf' OR ${A.DISPLAY_NAME} LIKE '%.dff' " +
            "OR ${A.DISPLAY_NAME} LIKE '%.aif' OR ${A.DISPLAY_NAME} LIKE '%.aiff' OR ${A.DISPLAY_NAME} LIKE '%.flac' " +
            "OR ${A.DISPLAY_NAME} LIKE '%.wav') AND ${A.DURATION} > 0"
        val list = ArrayList<TrackEntity>()
        context.contentResolver.query(collection, projection, selection, null, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(A._ID)
            val iTitle = c.getColumnIndexOrThrow(A.TITLE)
            val iArtist = c.getColumnIndexOrThrow(A.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(A.ALBUM)
            val iAlbumId = c.getColumnIndexOrThrow(A.ALBUM_ID)
            val iDur = c.getColumnIndexOrThrow(A.DURATION)
            val iName = c.getColumnIndexOrThrow(A.DISPLAY_NAME)
            val iMime = c.getColumnIndexOrThrow(A.MIME_TYPE)
            val iSize = c.getColumnIndexOrThrow(A.SIZE)
            val iDate = c.getColumnIndexOrThrow(A.DATE_ADDED)
            val iData = c.getColumnIndexOrThrow(A.DATA)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val artist = c.getString(iArtist)?.takeIf { it != "<unknown>" } ?: "Unknown artist"
                val album = c.getString(iAlbum)?.takeIf { it != "<unknown>" } ?: "Unknown album"
                list += TrackEntity(
                    id = id,
                    title = c.getString(iTitle) ?: c.getString(iName) ?: "Unknown",
                    artist = artist,
                    album = album,
                    albumId = c.getLong(iAlbumId),
                    durationMs = c.getLong(iDur),
                    uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString(),
                    path = c.getString(iData) ?: "",
                    displayName = c.getString(iName) ?: "",
                    mime = c.getString(iMime) ?: "audio/*",
                    size = c.getLong(iSize),
                    dateAdded = c.getLong(iDate)
                )
            }
        }
        dao.upsertTracks(list)
        val keep = list.map { it.id }.toHashSet()
        val stale = dao.allIds().filter { it !in keep }
        stale.chunked(500).forEach { dao.deleteByIds(it) }
        list.size
    }
}

class PlaylistRepository(private val db: AppDatabase) {
    private val dao = db.playlists()

    val playlists: Flow<List<PlaylistUi>> = combine(dao.observePlaylists(), dao.observeCounts()) { ps, cs ->
        val m = cs.associate { it.playlistId to it.cnt }
        ps.map { PlaylistUi(it.id, it.name, m[it.id] ?: 0) }
    }

    fun entries(id: Long): Flow<List<PlaylistEntry>> = dao.observeEntries(id)

    suspend fun create(name: String): Long =
        dao.insertPlaylist(PlaylistEntity(name = name.trim(), createdAt = System.currentTimeMillis()))

    suspend fun rename(id: Long, name: String) = dao.rename(id, name.trim())

    suspend fun delete(id: Long) = db.withTransaction {
        dao.clearPlaylistTracks(id)
        dao.deletePlaylist(id)
    }

    suspend fun addTrack(playlistId: Long, trackId: Long) {
        val pos = dao.maxPosition(playlistId) + 1
        dao.insertEntry(PlaylistTrackEntity(playlistId = playlistId, trackId = trackId, position = pos))
    }

    suspend fun removeEntry(rowId: Long) = dao.deleteEntry(rowId)

    suspend fun reorder(orderedRowIds: List<Long>) = db.withTransaction {
        orderedRowIds.forEachIndexed { i, id -> dao.setPosition(id, i) }
    }
}

data class LyricsData(val text: String, val offsetMs: Long, val source: String) {
    val parsed: ParsedLyrics by lazy { LrcParser.parse(text) }
}

class LyricsRepository(private val context: Context, private val dao: LibraryDao) {

    suspend fun load(track: TrackEntity): LyricsData? = withContext(Dispatchers.IO) {
        dao.getLyrics(track.id)?.let { return@withContext LyricsData(it.text, it.offsetMs, it.source) }

        val fromFile = try {
            lrcFile(track)?.takeIf { it.canRead() }?.readText()
        } catch (e: Exception) { null }
        if (!fromFile.isNullOrBlank()) {
            save(track, fromFile, 0, "file", false)
            return@withContext LyricsData(fromFile, 0, "file")
        }
        val embedded = EmbeddedLyrics.read(context, Uri.parse(track.uri), track.displayName)
        if (!embedded.isNullOrBlank()) {
            save(track, embedded, 0, "embedded", false)
            return@withContext LyricsData(embedded, 0, "embedded")
        }
        null
    }

    suspend fun save(track: TrackEntity, text: String, offsetMs: Long, source: String, writeFile: Boolean) =
        withContext(Dispatchers.IO) {
            dao.upsertLyrics(LyricsEntity(track.id, text, offsetMs, source))
            if (writeFile && Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
                try { lrcFile(track)?.writeText(text) } catch (_: Exception) { }
            }
        }

    suspend fun fetchOnline(track: TrackEntity): Result<String> = withContext(Dispatchers.IO) {
        try {
            NetworkGuard.check()
            Result.success(LrcLib.fetch(track) ?: throw IllegalStateException("No lyrics found online"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun lrcFile(track: TrackEntity): File? {
        if (track.path.isBlank()) return null
        val f = File(track.path)
        return File(f.parentFile, f.nameWithoutExtension + ".lrc")
    }
}

object LrcLib {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun get(url: String): String? {
        NetworkGuard.check()
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", "LocalPlayer/1.0 (Android)")
            if (conn.responseCode != 200) return null
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun pick(o: JSONObject): String? {
        val synced = if (o.isNull("syncedLyrics")) null else o.getString("syncedLyrics")
        val plain = if (o.isNull("plainLyrics")) null else o.getString("plainLyrics")
        return synced?.takeIf { it.isNotBlank() } ?: plain?.takeIf { it.isNotBlank() }
    }

    fun fetch(track: TrackEntity): String? {
        val url = "https://lrclib.net/api/get?track_name=${enc(track.title)}&artist_name=${enc(track.artist)}" +
            "&album_name=${enc(track.album)}&duration=${track.durationMs / 1000}"
        get(url)?.let { pick(JSONObject(it))?.let { r -> return r } }
        val search = get("https://lrclib.net/api/search?q=${enc(track.title + " " + track.artist)}") ?: return null
        val arr = JSONArray(search)
        for (i in 0 until arr.length()) {
            pick(arr.getJSONObject(i))?.let { return it }
        }
        return null
    }
}

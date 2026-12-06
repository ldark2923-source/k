package com.example.localplayer.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val uri: String,
    val path: String,
    val displayName: String,
    val mime: String,
    val size: Long,
    val dateAdded: Long
)

@Entity(tableName = "lyrics")
data class LyricsEntity(
    @PrimaryKey val trackId: Long,
    val text: String,
    val offsetMs: Long = 0,
    val source: String = "user"
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long
)

@Entity(tableName = "playlist_tracks", indices = [Index("playlistId")])
data class PlaylistTrackEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val playlistId: Long,
    val trackId: Long,
    val position: Int
)

data class PlaylistEntry(val rowId: Long, @Embedded val track: TrackEntity)
data class PlaylistCount(val playlistId: Long, val cnt: Int)
data class PlaylistUi(val id: Long, val name: String, val count: Int)

@Dao
interface LibraryDao {
    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE")
    fun observeTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun getTrack(id: Long): TrackEntity?

    @Upsert
    suspend fun upsertTracks(list: List<TrackEntity>)

    @Query("SELECT id FROM tracks")
    suspend fun allIds(): List<Long>

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT * FROM lyrics WHERE trackId = :id")
    suspend fun getLyrics(id: Long): LyricsEntity?

    @Upsert
    suspend fun upsertLyrics(l: LyricsEntity)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT playlistId AS playlistId, COUNT(*) AS cnt FROM playlist_tracks GROUP BY playlistId")
    fun observeCounts(): Flow<List<PlaylistCount>>

    @Insert
    suspend fun insertPlaylist(p: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id")
    suspend fun clearPlaylistTracks(id: Long)

    @Query(
        "SELECT p.rowId AS rowId, t.* FROM playlist_tracks p " +
            "INNER JOIN tracks t ON t.id = p.trackId WHERE p.playlistId = :id ORDER BY p.position"
    )
    fun observeEntries(id: Long): Flow<List<PlaylistEntry>>

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :id")
    suspend fun maxPosition(id: Long): Int

    @Insert
    suspend fun insertEntry(e: PlaylistTrackEntity): Long

    @Query("DELETE FROM playlist_tracks WHERE rowId = :rowId")
    suspend fun deleteEntry(rowId: Long)

    @Query("UPDATE playlist_tracks SET position = :pos WHERE rowId = :rowId")
    suspend fun setPosition(rowId: Long, pos: Int)
}

@Database(
    entities = [TrackEntity::class, LyricsEntity::class, PlaylistEntity::class, PlaylistTrackEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun playlists(): PlaylistDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "library.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}

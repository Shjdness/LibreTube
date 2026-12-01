package com.github.libretube.db.dao

import androidx.room.*
import com.github.libretube.util.PlaylistListeningStore.Entry

@Dao
interface PlaylistListeningDao {
    @Query("SELECT * FROM PlaylistListening ORDER BY updatedAt DESC, playlistId LIMIT 50")
    suspend fun getAll(): List<Entry>
    @Query("SELECT * FROM PlaylistListening WHERE playlistId = :id")
    suspend fun get(id: String): Entry?
    @Upsert
    suspend fun upsert(entry: Entry)
    @Query("DELETE FROM PlaylistListening WHERE playlistId NOT IN (SELECT playlistId FROM PlaylistListening ORDER BY updatedAt DESC, playlistId LIMIT 50)")
    suspend fun trim()
    @Transaction
    suspend fun save(entry: Entry) { upsert(entry); trim() }
    @Transaction
    suspend fun merge(entries: List<Entry>) {
        entries.forEach { entry ->
            val current = get(entry.playlistId)
            if (current == null || entry.updatedAt >= current.updatedAt) upsert(entry)
        }
        trim()
    }
}

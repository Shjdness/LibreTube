package com.github.libretube.util

import android.content.Context
import android.util.AtomicFile
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.github.libretube.api.JsonHelper
import com.github.libretube.db.DatabaseHolder.Database
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Room keeps listening state and backup restoration in the same transaction. */
object PlaylistListeningStore {
    @Serializable
    @Entity(tableName = "PlaylistListening")
    data class Entry(@PrimaryKey val playlistId: String, val name: String = "", val trackId: String = "",
        val title: String = "", val positionMs: Long = 0, val updatedAt: Long = 0,
        val author: String? = null, val sort: Int = 0, val query: String = "")
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0L)
    private val mutex = Mutex()
    @Volatile private var migrated = false
    suspend fun migrateLegacy(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (migrated) return@withLock
            val legacy = AtomicFile(File(context.filesDir, "playlist-listening.json"))
            try {
            if (legacy.baseFile.exists() || File(legacy.baseFile.path + ".bak").exists()) {
                require(maxOf(legacy.baseFile.length(), File(legacy.baseFile.path + ".bak").length()) <= 1024 * 1024) { "Legacy listening state is too large" }
                val entries = legacy.openRead().use { input ->
                    val bytes = input.readBytes()
                    require(bytes.size <= 1024 * 1024) { "Legacy listening state is too large" }
                    JsonHelper.json.decodeFromString(ListSerializer(Entry.serializer()), bytes.toString(Charsets.UTF_8))
                }
                Database.playlistListeningDao().merge(entries.take(50))
                legacy.delete()
            }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.w("PlaylistListening", "Legacy state retained for recovery", e) }
            migrated = true
        }
    }
    suspend fun entries(context: Context): List<Entry> = withContext(Dispatchers.IO) {
        migrateLegacy(context)
        Database.playlistListeningDao().getAll().filter { it.trackId.isNotBlank() }
    }
    suspend fun get(context: Context, id: String): Entry? = withContext(Dispatchers.IO) {
        migrateLegacy(context)
        Database.playlistListeningDao().get(id)
    }
    suspend fun context(context: Context, id: String, author: String?, sort: Int, query: String) = withContext(Dispatchers.IO) {
        migrateLegacy(context)
        mutex.withLock {
            val old = Database.playlistListeningDao().get(id) ?: Entry(id)
            try {
                Database.playlistListeningDao().save(old.copy(author = author, sort = sort.coerceIn(0, 7), query = ""))
                changes.value++
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.w("PlaylistListening", "Could not save context", e) }
        }
    }
    suspend fun recordEntry(context: Context, entry: Entry) = withContext(Dispatchers.IO) {
        migrateLegacy(context)
        mutex.withLock {
            val old = Database.playlistListeningDao().get(entry.playlistId)
            Database.playlistListeningDao().save(entry.copy(author = old?.author, sort = old?.sort ?: 0, query = ""))
            changes.value++
        }
    }
    fun validateBackup(entries: List<Entry>) {
        require(entries.size <= 500) { "Too many playlist checkpoints" }
        require(entries.all { it.playlistId.isNotBlank() && it.playlistId.length <= 200 &&
            (it.trackId.matches(Regex("[A-Za-z0-9_-]{11}")) || (it.trackId.isEmpty() && it.positionMs == 0L)) &&
            it.positionMs in 0..604800000L &&
            it.updatedAt >= 0 && it.sort in 0..7 && it.name.length <= 10000 && it.title.length <= 10000 &&
            it.query.length <= 500 && (it.author?.length ?: 0) <= 1000 }) { "Invalid playlist checkpoint" }
    }
    fun remapForRestore(entries: List<Entry>, ids: Map<String, String>): List<Entry> = entries.mapNotNull { entry ->
        if (com.github.libretube.api.PlaylistsHelper.getPlaylistType(entry.playlistId) == com.github.libretube.enums.PlaylistType.PRIVATE)
            ids[entry.playlistId]?.let { entry.copy(playlistId = it, query = "") }
        else entry.copy(query = "")
    }.sortedByDescending { it.updatedAt }.take(50)
}

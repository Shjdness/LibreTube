package com.github.libretube.util

import android.content.Context
import android.util.AtomicFile
import com.github.libretube.api.JsonHelper
import com.github.libretube.extensions.toID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/** Small, bounded listening history; audio and full queues are never duplicated here. */
object PlaylistListeningStore {
    @Serializable
    data class Entry(val playlistId: String, val name: String = "", val trackId: String = "",
        val title: String = "", val positionMs: Long = 0, val updatedAt: Long = 0,
        val author: String? = null, val sort: Int = 0, val query: String = "")
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0L)
    private val mutex = Mutex()
    private val serializer = ListSerializer(Entry.serializer())
    private fun file(context: Context) = File(context.filesDir, "playlist-listening.json")
    private fun read(context: Context) = runCatching {
        JsonHelper.json.decodeFromString(serializer, AtomicFile(file(context)).openRead().bufferedReader().use { it.readText() })
    }.getOrDefault(emptyList())
    suspend fun entries(context: Context): List<Entry> = withContext(Dispatchers.IO) {
        mutex.withLock { read(context).filter { it.trackId.isNotBlank() }.sortedByDescending { it.updatedAt } }
    }
    suspend fun get(context: Context, id: String): Entry? = withContext(Dispatchers.IO) {
        mutex.withLock { read(context).firstOrNull { it.playlistId == id } }
    }
    private fun persist(context: Context, entry: Entry) {
        val entries = (listOf(entry) + read(context).filterNot { it.playlistId == entry.playlistId })
            .sortedByDescending { it.updatedAt }.take(50)
        PlaybackStateStore.atomicWrite(file(context), JsonHelper.json.encodeToString(serializer, entries))
        changes.value++
    }
    suspend fun context(context: Context, id: String, author: String?, sort: Int, query: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val old = read(context).firstOrNull { it.playlistId == id } ?: Entry(id)
            runCatching { persist(context, old.copy(author = author, sort = sort.coerceIn(0, 7), query = query.take(500), updatedAt = System.currentTimeMillis())) }
                .onFailure { android.util.Log.w("PlaylistListening", "Could not save playlist context", it) }
            Unit
        }
    }
    suspend fun recordEntry(context: Context, entry: Entry) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val old = read(context).firstOrNull { it.playlistId == entry.playlistId }
            persist(context, entry.copy(author = old?.author, sort = old?.sort ?: 0, query = old?.query.orEmpty()))
        }
    }
}

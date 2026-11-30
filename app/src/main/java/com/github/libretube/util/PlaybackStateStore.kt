package com.github.libretube.util

import android.content.Context
import android.util.AtomicFile
import com.github.libretube.api.JsonHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.extensions.toID
import com.github.libretube.obj.AudioTrack
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID

/** A single IO writer owns disk state. UI synchronization never encloses disk IO. */
object PlaybackStateStore {
    @Serializable
    data class State(val trackId: String, val positionMs: Long, val localOnly: Boolean,
        val queueName: String?, val tracks: List<StreamItem>, val playlistId: String? = null,
        val playlistNextPage: String? = null, val pausedAt: Long = 0)
    @Serializable
    data class QueueSnapshot(val generation: String, val tracks: List<AudioTrack>)
    @Serializable
    data class Progress(val generation: String, val trackId: String, val positionMs: Long,
        val localOnly: Boolean, val queueName: String?, val playlistId: String?,
        val playlistNextPage: String?, val pausedAt: Long = 0)
    private data class Write(val context: Context, val state: State?, val generation: String, val epoch: Long)
    val changes = MutableStateFlow(0L)
    private val lock = Any()
    private val diskLock = Any()
    private var epoch = 0L
    private var revision = Long.MIN_VALUE
    private var generation = ""
    private var cached: State? = null
    private var cleared = false
    private val writes = Channel<Write>(Channel.CONFLATED)
    private val pendingHistory = linkedMapOf<String, PlaylistListeningStore.Entry>()
    private fun directory(context: Context) = File(context.filesDir, "playback-state").apply { check(isDirectory || mkdirs()) }
    private fun oldPreferences(context: Context) = context.getSharedPreferences("libreplayer_playback", Context.MODE_PRIVATE)

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (write in writes) {
                try {
                    if (synchronized(lock) { write.epoch != epoch }) continue
                    val history = synchronized(lock) { pendingHistory.values.toList().also { pendingHistory.clear() } }
                    for (entry in history) {
                        try { PlaylistListeningStore.recordEntry(write.context, entry) }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { android.util.Log.w("PlaylistListening", "Could not save checkpoint", e) }
                    }
                    synchronized(diskLock) { persist(write) }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { android.util.Log.w("PlaybackStateStore", "Could not save playback state", e) }
            }
        }
    }

    private fun persist(write: Write) {
        if (synchronized(lock) { write.epoch != epoch }) return
        val dir = directory(write.context)
        val state = write.state
        if (state == null) {
            dir.listFiles().orEmpty().forEach { it.delete() }
            check(oldPreferences(write.context).edit().clear().commit())
            return
        }
        val queueFile = File(dir, "queue-" + write.generation + ".json")
        if (!queueFile.exists()) atomicWrite(queueFile, JsonHelper.json.encodeToString(
            QueueSnapshot.serializer(), QueueSnapshot(write.generation, state.tracks.mapNotNull(AudioTrack::fromStream))))
        // The old progress remains valid until this commit succeeds; keep its queue until then.
        atomicWrite(File(dir, "progress.json"), JsonHelper.json.encodeToString(Progress.serializer(),
            Progress(write.generation, state.trackId, state.positionMs, state.localOnly, state.queueName,
                state.playlistId, state.playlistNextPage, state.pausedAt)))
        dir.listFiles().orEmpty().filter { it.name.startsWith("queue-") && it != queueFile }.forEach { it.delete() }
        if (oldPreferences(write.context).all.isNotEmpty()) check(oldPreferences(write.context).edit().clear().commit())
    }

    internal fun atomicWrite(file: File, text: String) {
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try { output.write(text.toByteArray(Charsets.UTF_8)); atomic.finishWrite(output) }
        catch (e: Exception) { atomic.failWrite(output); throw e }
    }

    fun save(context: Context, trackId: String, positionMs: Long, localOnly: Boolean, name: String?,
        playlistId: String?, nextPage: String?, pausedAt: Long, queueRevision: Long, tracks: () -> List<StreamItem>) {
        synchronized(lock) {
            val queue = if (cached == null || revision != queueRevision) tracks() else cached!!.tracks
            if (queue.none { it.url?.toID() == trackId }) return
            if (cached == null || revision != queueRevision) { generation = UUID.randomUUID().toString(); revision = queueRevision }
            val state = State(trackId, positionMs, localOnly, name, queue, playlistId, nextPage, pausedAt)
            val changed = cached?.trackId != trackId || cached?.playlistId != playlistId
            cached = state
            playlistId?.let { id ->
                pendingHistory.remove(id)
                pendingHistory[id] = PlaylistListeningStore.Entry(id, name.orEmpty(), trackId,
                    queue.firstOrNull { it.url?.toID() == trackId }?.title.orEmpty(), positionMs.coerceAtLeast(0), System.currentTimeMillis())
                while (pendingHistory.size > 50) pendingHistory.remove(pendingHistory.keys.first())
            }
            cleared = false
            if (changed) changes.value++
            writes.trySend(Write(context.applicationContext, state, generation, epoch))
        }
    }

    /** Call on IO. Legacy data is retained until the first successful new-format write. */
    fun load(context: Context): State? {
        val startEpoch = synchronized(lock) {
            if (cleared) return null
            cached?.let { return it }
            epoch
        }
        val loaded = synchronized(diskLock) {
            val modern = runCatching {
                val dir = directory(context)
                val progress = JsonHelper.json.decodeFromString(Progress.serializer(),
                    AtomicFile(File(dir, "progress.json")).openRead().bufferedReader().use { it.readText() })
                require(progress.generation.matches(Regex("[a-fA-F0-9-]{36}")))
                val queue = JsonHelper.json.decodeFromString(QueueSnapshot.serializer(),
                    AtomicFile(File(dir, "queue-" + progress.generation + ".json")).openRead().bufferedReader().use { it.readText() })
                require(queue.generation == progress.generation && queue.tracks.any { it.id == progress.trackId })
                State(progress.trackId, progress.positionMs.coerceAtLeast(0), progress.localOnly, progress.queueName,
                    queue.tracks.map(AudioTrack::toStreamItem), progress.playlistId, progress.playlistNextPage, progress.pausedAt)
            }.getOrNull()
            modern ?: runCatching {
                val prefs = oldPreferences(context)
                val queueJson = prefs.getString("queue_v2", null)
                val progressJson = prefs.getString("progress_v2", null)
                if (queueJson != null && progressJson != null) {
                    val queue = JsonHelper.json.decodeFromString(QueueSnapshot.serializer(), queueJson)
                    val progress = JsonHelper.json.decodeFromString(Progress.serializer(), progressJson)
                    require(queue.generation == progress.generation)
                    State(progress.trackId, progress.positionMs, progress.localOnly, progress.queueName,
                        queue.tracks.map(AudioTrack::toStreamItem), progress.playlistId, progress.playlistNextPage, progress.pausedAt)
                } else prefs.getString("queue", null)?.let { JsonHelper.json.decodeFromString(State.serializer(), it) }
            }.getOrNull()
        }
        return synchronized(lock) { if (cleared || startEpoch != epoch) null else cached ?: loaded }
    }

    fun clear(context: Context) = synchronized(lock) {
        epoch++; revision = Long.MIN_VALUE; cached = null; cleared = true; changes.value++
        writes.trySend(Write(context.applicationContext, null, "", epoch))
        Unit
    }
}

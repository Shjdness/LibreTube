package com.github.libretube

import com.github.libretube.api.JsonHelper
import com.github.libretube.api.PlaylistsHelper
import com.github.libretube.api.obj.StreamItem
import com.github.libretube.db.obj.*
import com.github.libretube.enums.FileType
import com.github.libretube.enums.PlaylistType
import com.github.libretube.obj.BackupFile
import com.github.libretube.repo.AudioLibraryRepository
import com.github.libretube.repo.RawByteStreamDownloadProvider
import com.github.libretube.util.PlayingQueue
import com.github.libretube.util.PlaylistListeningStore
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.buffer
import okio.sink
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class Reliability240Test {
    @Test fun playlistContextWithoutPlaybackRemainsRestorable() {
        PlaylistListeningStore.validateBackup(listOf(PlaylistListeningStore.Entry("3", author = "name:alpha", sort = 4)))
    }

    @Test fun nextAndPreviousKeepTheCurrentAnchorWhenItBecomesUnavailable() {
        try {
            PlayingQueue.setStreams(listOf("QAoffline01", "QAoffline02", "QAoffline03").map { StreamItem(url = it, title = it) })
            assertEquals(listOf("QAoffline02", "QAoffline03"), PlayingQueue.adjacentIds("QAoffline01", repeatAll = false,
                eligible = setOf("QAoffline02", "QAoffline03")))
            assertEquals(listOf("QAoffline01"), PlayingQueue.adjacentIds("QAoffline02", reverse = true, repeatAll = false,
                eligible = setOf("QAoffline01", "QAoffline03")))
            assertEquals(listOf("QAoffline01", "QAoffline02"), PlayingQueue.adjacentIds("QAoffline03", repeatAll = true,
                eligible = setOf("QAoffline01", "QAoffline02")))
        } finally { PlayingQueue.clear() }
    }
    @Test fun publicAlbumsAndMixesAreNotLocalNumericPlaylists() {
        for (id in listOf("OLAK5uy_fixture_album", "RDfixture_mix", "UUfixture_channel", "PLfixture", "999999999999999"))
            assertEquals(PlaylistType.PUBLIC, PlaylistsHelper.getPlaylistType(id))
        assertEquals(PlaylistType.PRIVATE, PlaylistsHelper.getPlaylistType("3"))
    }
    @Test fun statusSnapshotsNeverMutateThePublishedRow() {
        val file = Files.createTempFile("audio-state-", ".bin")
        try {
            Files.write(file, ByteArray(10))
            val original = DownloadWithItems(Download("QAoffline01"), listOf(DownloadItem(type = FileType.AUDIO,
                videoId = "QAoffline01", fileName = "test", path = file, downloadSize = 10)))
            val ready = AudioLibraryRepository.snapshotForDisplay(original, AudioDownloadStatus("QAoffline01", true))
            assertNotNull(ready.finishedAudio)
            val bad = AudioLibraryRepository.snapshotForDisplay(original, AudioDownloadStatus("QAoffline01", false, "size"))
            assertFalse(ready.audioUnavailable)
            assertEquals("", ready.unavailableReason)
            assertTrue(bad.audioUnavailable)
            assertNull(bad.finishedAudio)
            assertNotSame(ready, bad)
            assertNotSame(ready.audioItem, bad.audioItem)
        } finally { Files.deleteIfExists(file) }
    }
    @Test fun backupRemapsLocalPlaylistIdsAndRetainsPublicAlbums() {
        val local = PlaylistListeningStore.Entry("3", trackId = "QAoffline01", positionMs = 12345, author = "id:author", sort = 4)
        val album = local.copy(playlistId = "OLAK5uy_album")
        val absent = local.copy(playlistId = "4")
        PlaylistListeningStore.validateBackup(listOf(local, album, absent))
        val restored = PlaylistListeningStore.remapForRestore(listOf(local, album, absent), mapOf("3" to "100"))
        assertEquals(setOf("100", "OLAK5uy_album"), restored.map { it.playlistId }.toSet())
        assertEquals(12345L, restored.first { it.playlistId == "100" }.positionMs)
        assertEquals(4, restored.first { it.playlistId == "100" }.sort)
    }
    @Test fun listeningBackupRoundTripsAndOlderBackupsRemainReadable() {
        val entry = PlaylistListeningStore.Entry("3", trackId = "QAoffline01", positionMs = 23456)
        val file = BackupFile(playlistListening = listOf(entry))
        val encoded = JsonHelper.json.encodeToString(BackupFile.serializer(), file)
        assertEquals(listOf(entry), JsonHelper.json.decodeFromString(BackupFile.serializer(), encoded).playlistListening)
        assertTrue(JsonHelper.json.decodeFromString(BackupFile.serializer(), "{}").playlistListening.orEmpty().isEmpty())
    }
    @Test(expected = IllegalArgumentException::class) fun invalidListeningBackupIsRejectedBeforeRestore() {
        PlaylistListeningStore.validateBackup(listOf(PlaylistListeningStore.Entry("3", trackId = "QAoffline01", positionMs = -1)))
    }
    @Test fun cancellationStopsA200ResponseWithoutWaitingForTheServer() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val bytes = ByteArray(131072) { 65 }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/audio") { exchange ->
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            runCatching { exchange.responseBody.use { output ->
                output.write(bytes, 0, 4096); output.flush(); entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                output.write(bytes, 4096, bytes.size - 4096)
            } }
            exchange.close()
        }
        server.start()
        val file = Files.createTempFile("audio-cancel-", ".bin")
        try {
            val item = DownloadItem(type = FileType.AUDIO, videoId = "QAoffline01", fileName = "test",
                path = file, downloadSize = bytes.size.toLong())
            val provider = RawByteStreamDownloadProvider(("http://127.0.0.1:" + server.address.port + "/audio").toHttpUrl(),
                OkHttpClient.Builder().retryOnConnectionFailure(false).readTimeout(5, TimeUnit.SECONDS).build())
            file.sink(StandardOpenOption.APPEND).buffer().use { sink ->
                val task = launch(Dispatchers.IO) { provider.downloadNextChunk(item, sink) }
                assertTrue(withContext(Dispatchers.IO) { entered.await(3, TimeUnit.SECONDS) })
                withTimeout(1500) { task.cancelAndJoin() }
                assertTrue(task.isCancelled)
                assertEquals(0L, Files.size(file))
            }
        } finally { release.countDown(); server.stop(0); Files.deleteIfExists(file) }
    }
}

package com.github.libretube.ui.dialogs

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import androidx.room.withTransaction
import com.github.libretube.R
import com.github.libretube.constants.IntentData
import com.github.libretube.db.DatabaseHolder.Database
import com.github.libretube.helpers.PreferenceHelper
import com.github.libretube.extensions.toastFromMainDispatcher
import com.github.libretube.obj.BackupFile
import com.github.libretube.obj.PipedImportPlaylist
import com.github.libretube.obj.PreferenceItem
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

class BackupDialog : DialogFragment() {
    sealed class BackupOption(
        @StringRes val name: Int,
        val onSelected: suspend (BackupFile) -> Unit
    ) {
        data object Listening : BackupOption(R.string.audio_recent_playlists, onSelected = {
            it.playlistListening = Database.playlistListeningDao().getAll()
        })
        data object TimeMarks : BackupOption(R.string.audio_time_marks, onSelected = {
            it.timeMarks = Database.audioTimeMarkDao().getAll()
        })

        data object WatchHistory : BackupOption(R.string.watch_history, onSelected = {
            it.watchHistory = Database.watchHistoryDao().getAll()
        })

        data object WatchPositions : BackupOption(R.string.watch_positions, onSelected = {
            it.watchPositions = Database.watchPositionDao().getAll()
        })

        data object SearchHistory : BackupOption(R.string.search_history, onSelected = {
            it.searchHistory = Database.searchHistoryDao().getAll()
        })

        data object LocalSubscriptions : BackupOption(R.string.local_subscriptions, onSelected = {
            it.subscriptions = Database.localSubscriptionDao().getAll()
        })

        data object CustomInstances : BackupOption(R.string.backup_customInstances, onSelected = {
            it.customInstances = Database.customInstanceDao().getAll()
        })

        data object PlaylistBookmarks : BackupOption(R.string.bookmarks, onSelected = {
            it.playlistBookmarks = Database.playlistBookmarkDao().getAll()
            val existing = Database.playlistBookmarkDao().getSnapshots().associateBy { snapshot -> snapshot.playlistId }
            it.bookmarkSnapshots = it.playlistBookmarks.orEmpty().mapNotNull { bookmark ->
                existing[bookmark.playlistId] ?: com.github.libretube.api.PlaylistsHelper
                    .getCachedPlaylist(bookmark.playlistId)?.let { playlist ->
                        com.github.libretube.db.obj.BookmarkSnapshot(bookmark.playlistId,
                            Json.encodeToString(playlist), false, playlist.relatedStreams.size)
                    }
            }
        })

        data object Downloads : BackupOption(R.string.downloads, onSelected = {
            it.pendingAudio = Database.downloadDao().getPendingAudio()
            it.pendingPlaylists = Database.downloadDao().getPendingPlaylists()
            it.downloads = Database.downloadDao().getAll().mapNotNull { download ->
                val audio = download.audioItem ?: return@mapNotNull null
                com.github.libretube.obj.OfflineDownloadBackup(
                    download.download.toStreamItem(), audio.path.fileName.toString(),
                    if (audio.isFinished) audio.downloadSize else -1, audio.format, audio.quality
                )
            }
        })

        data object LocalPlaylists : BackupOption(R.string.local_playlists, onSelected = {
            it.localPlaylists = Database.localPlaylistsDao().getAll()
            it.playlists = it.localPlaylists?.map { (playlist, playlistVideos) ->
                val videos = playlistVideos.map { item ->
                    "${ShareDialog.YOUTUBE_FRONTEND_URL}/watch?v=${item.videoId}"
                }
                PipedImportPlaylist(playlist.name, "playlist", "private", videos)
            }
        })

        data object SubscriptionGroups : BackupOption(R.string.channel_groups, onSelected = {
            it.groups = Database.subscriptionGroupsDao().getAll()
        })

        data object Preferences : BackupOption(R.string.preferences, onSelected = { file ->
            file.preferences = PreferenceHelper.settings.all.map { (key, value) ->
                val jsonValue = when (value) {
                    is Number -> JsonPrimitive(value)
                    is Boolean -> JsonPrimitive(value)
                    is String -> JsonPrimitive(value)
                    is Set<*> -> JsonPrimitive(value.joinToString(","))
                    else -> JsonNull
                }
                PreferenceItem(key, jsonValue)
            }
        })
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val backupOptions = listOf(
            BackupOption.Listening,
            BackupOption.TimeMarks,
            BackupOption.WatchHistory,
            BackupOption.WatchPositions,
            BackupOption.SearchHistory,
            BackupOption.LocalSubscriptions,
            BackupOption.CustomInstances,
            BackupOption.PlaylistBookmarks,
            BackupOption.Downloads,
            BackupOption.LocalPlaylists,
            BackupOption.SubscriptionGroups,
            BackupOption.Preferences
        )

        val backupItems = backupOptions.map { context?.getString(it.name)!! }.toTypedArray()

        val selected = BooleanArray(backupOptions.size) { true }

        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.backup)
            .setMultiChoiceItems(backupItems, selected) { _, index, newValue ->
                selected[index] = newValue
            }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.backup, null)
            .show()
            .apply {
                getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                    val appContext = requireContext().applicationContext
                    requireDialog().hide()

                    lifecycleScope.launch(Dispatchers.IO) {
                        try {
                            com.github.libretube.util.PlaylistListeningStore.migrateLegacy(appContext)
                            val backupFile = BackupFile()

                            Database.withTransaction {
                                backupOptions.forEachIndexed { index, option ->
                                    if (selected[index]) option.onSelected(backupFile)
                                }
                                // Checkpoints need their local playlist identity even in a selective backup.
                                val savedIds = backupFile.playlistListening.orEmpty().map { it.playlistId }.toSet()
                                if (savedIds.isNotEmpty() && backupFile.localPlaylists.isNullOrEmpty()) {
                                    backupFile.localPlaylists = Database.localPlaylistsDao().getAll().filter {
                                        it.playlist.id.toString() in savedIds
                                    }
                                }
                            }

                            val file = java.io.File.createTempFile("backup-", ".json", appContext.cacheDir)
                            file.writeText(Json.encodeToString(backupFile))
                            kotlinx.coroutines.withContext(Dispatchers.Main) {
                                setFragmentResult(BACKUP_DIALOG_REQUEST_KEY,
                                    bundleOf(IntentData.backupFile to file.name))
                                dismiss()
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            appContext.toastFromMainDispatcher(R.string.backup_creation_failed)
                            kotlinx.coroutines.withContext(Dispatchers.Main) { dismissAllowingStateLoss() }
                        }
                    }
                }
            }
    }

    companion object {
        const val BACKUP_DIALOG_REQUEST_KEY = "backup_dialog_request_key"
    }
}

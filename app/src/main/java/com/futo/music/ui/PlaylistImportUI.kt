package com.futo.music.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.lifecycleScope
import com.futo.music.R
import com.futo.music.RootApplication
import com.futo.music.UIDialogs
import com.futo.music.activities.MainActivity
import com.futo.music.files.M3UPlaylistResolver
import com.futo.music.files.PlaylistConflictResolution
import com.futo.music.files.PlaylistFileImporter
import com.futo.music.files.PlaylistImportEntry
import com.futo.music.files.PlaylistSyncState
import com.futo.music.files.toDisplayPath
import com.futo.music.fragments.main.FilesFragment
import com.futo.music.logging.Logger
import com.futo.music.models.ImageVariable
import com.futo.music.states.StateAnnouncement
import com.futo.music.states.StateApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.resume

fun PlaylistFileImporter.showImportDialog(activity: MainActivity, key: String) {
    val entry = beginImport(key) ?: return
    activity.lifecycleScope.launch {
        try {
            val result = withContext(Dispatchers.IO) {
                M3UPlaylistResolver.resolve(activity, entry.uri, entry.parentUri)
            }
            val tracks = result.tracks.distinctBy { it.id }
            if (tracks.isEmpty()) {
                UIDialogs.appToast(activity.getString(R.string.playlist_import_no_tracks))
                return@launch
            }

            if (result.skipped > 0 || result.duplicates > 0) {
                val confirmed = suspendCancellableCoroutine<Boolean> { continuation ->
                    val title = activity.getString(R.string.playlist_import_partial_title)
                    val message = activity.getString(
                        R.string.playlist_import_partial,
                        tracks.size,
                        result.skipped,
                        result.duplicates
                    )
                    val dialog = UIDialogs.showConfirmDialog(
                        activity, 0, title, message,
                        {
                            if (continuation.isActive)
                                continuation.resume(true)
                        },
                        {
                            if (continuation.isActive)
                                continuation.resume(false)
                        }
                    )

                    dialog.setOnCancelListener {
                        if (continuation.isActive)
                            continuation.resume(false)
                    }
                    continuation.invokeOnCancellation {
                        activity.runOnUiThread { dialog.dismiss() }
                    }
                }

                if (!confirmed)
                    return@launch
            }

            suspendCancellableCoroutine<Unit> { continuation ->
                val dialog = UIDialogs.showCreatePlaylistDialog(
                    activity, StateApp.instance.scope, tracks, result.name
                ) { playlistId ->
                    StateApp.instance.scope.launch(Dispatchers.IO) {
                        try {
                            if (playlistId != null) {
                                recordImport(key, playlistId, result)
                                withContext(Dispatchers.Main) {
                                    UIDialogs.appToast(activity.getString(R.string.playlist_import_added))
                                }
                            }
                        } finally {
                            if (continuation.isActive)
                                continuation.resume(Unit)
                        }
                    }
                }

                continuation.invokeOnCancellation {
                    activity.runOnUiThread { dialog.cancel() }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Logger.e("PlaylistImports", "Could not import ${entry.name}", error)
            UIDialogs.appToast(activity.getString(R.string.playlist_import_failed))
        } finally {
            endImport(key)
        }
    }
}

internal class PlaylistImportNotifications(private val importer: PlaylistFileImporter) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val context: Context = RootApplication.applicationContext
    private val announcementGroups = mutableMapOf<String, Set<String>>()
    private val syncAnnouncements = mutableMapOf<String, PlaylistSyncState>()

    init {
        // Posting releases importer event locks before notifying announcement listeners.
        importer.onPlaylistsFound.subscribe(this) { entries ->
            mainHandler.post { showDiscovered(entries) }
        }
        importer.onSyncResult.subscribe(this) { entry ->
            mainHandler.post { showSyncNotification(entry) }
        }
        importer.onChanged.subscribe(this) {
            mainHandler.post { refresh() }
        }
    }

    private fun showDiscovered(entries: List<PlaylistImportEntry>) {
        if (entries.size >= 5) {
            val id = "playlist-import-batch-${UUID.randomUUID()}"
            val message = context.resources.getQuantityString(
                R.plurals.playlist_import_batch, entries.size, entries.size
            )
            announcementGroups[id] = entries.map { it.key }.toSet()

            StateAnnouncement.instance.registerAnnouncement(
                id,
                context.getString(R.string.playlist_import_found),
                message,
                icon = ImageVariable.fromResource(R.drawable.ic_playlist),
                actionButton = context.getString(R.string.playlist_import_review),
                action = {
                    val activity = StateApp.instance.activity()
                    activity?.runOnUiThread {
                        activity.navigate<FilesFragment>(FilesFragment.IMPORTABLE)
                    }
                }
            )
            return
        }

        for (entry in entries) {
            val id = "playlist-import-${entry.key}"
            val filePath = entry.uri.toDisplayPath("${entry.folderName}/${entry.fileName}")
            announcementGroups[id] = setOf(entry.key)

            StateAnnouncement.instance.registerAnnouncement(
                id,
                context.getString(R.string.playlist_import_single_title, entry.fileName),
                filePath,
                icon = ImageVariable.fromResource(R.drawable.ic_playlist),
                actionButton = context.getString(R.string.playlist_import_add),
                action = {
                    val activity = StateApp.instance.activity()
                    activity?.runOnUiThread {
                        importer.showImportDialog(activity, entry.key)
                    }
                },
                actionButton2 = context.getString(R.string.playlist_import_ignore),
                action2 = { importer.ignore(entry.key) }
            )
        }
    }

    private fun showSyncNotification(entry: PlaylistImportEntry) {
        val applicationContext = context.applicationContext
        val state = entry.sync ?: return
        val id = "playlist-sync-${entry.key}"
        if (state.conflict == null && !state.issue) {
            syncAnnouncements.remove(entry.key)
            StateAnnouncement.instance.deleteAnnouncement(id)
            return
        }

        if (syncAnnouncements[entry.key] == state)
            return
        syncAnnouncements[entry.key] = state

        val filePath = entry.uri.toDisplayPath("${entry.folderName}/${entry.fileName}")
        val conflict = state.conflict
        if (conflict != null) {
            val message = context.getString(
                R.string.playlist_sync_conflict_message,
                conflict.fileTracks.size,
                conflict.appTracks.size
            )

            StateAnnouncement.instance.registerAnnouncement(
                id,
                context.getString(R.string.playlist_sync_conflict_title, entry.fileName),
                "$filePath\n$message",
                icon = ImageVariable.fromResource(R.drawable.ic_playlist),
                actionButton = context.getString(R.string.playlist_sync_keep_file),
                action = {
                    importer.resolveConflict(applicationContext, entry.key, PlaylistConflictResolution.USE_FILE, conflict)
                },
                actionButton2 = context.getString(R.string.playlist_sync_keep_app),
                action2 = {
                    importer.resolveConflict(applicationContext, entry.key, PlaylistConflictResolution.KEEP_APP, conflict)
                }
            )
        } else {
            val message = context.getString(R.string.playlist_sync_failed_message)
            StateAnnouncement.instance.registerAnnouncement(
                id,
                context.getString(R.string.playlist_sync_failed_title, entry.fileName),
                "$filePath\n$message",
                icon = ImageVariable.fromResource(R.drawable.ic_playlist),
                actionButton = context.getString(R.string.playlist_sync_retry),
                action = { importer.retrySync(applicationContext, entry.key) }
            )
        }
    }

    private fun refresh() {
        val groups = announcementGroups.toMap()
        val pendingKeys = importer.getImportablePlaylists()
            .filter { it.status == "pending" }
            .map { it.key }
            .toSet()
        val visibleAnnouncements = StateAnnouncement.instance.getVisibleAnnouncements().associateBy { it.id }

        for ((id, keys) in groups) {
            val pendingCount = keys.count { it in pendingKeys }
            if (pendingCount == 0) {
                StateAnnouncement.instance.deleteAnnouncement(id)
                announcementGroups.remove(id)
            } else if (keys.size > 1) {
                val message = context.resources.getQuantityString(
                    R.plurals.playlist_import_batch, pendingCount, pendingCount
                )
                visibleAnnouncements[id]?.msg = message
            }
        }

        StateAnnouncement.instance.onAnnouncementChanged.emit()
    }
}

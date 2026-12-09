package com.futo.music.files

import android.content.Context
import com.futo.music.states.StateDatabase
import kotlinx.serialization.Serializable

class PlaylistFileSync {
    fun syncPlaylist(context: Context, entry: PlaylistImportEntry, resolution: PlaylistConflictResolution? = null, forceRead: Boolean = false): SyncResult {
        val database = StateDatabase.instance
        val lastSync = entry.sync ?: PlaylistSyncState()
        val playlistId = entry.playlistId
        if (lastSync.detached || playlistId == null || database.getPlaylist(playlistId) == null) {
            val detachedState = lastSync.copy(conflict = null, issue = false, detached = true)
            return SyncResult(detachedState)
        }

        val currentTrackIds = database.getPlaylistTrackIds(playlistId)
        val lastConflict = lastSync.conflict
        if (resolution == null && !forceRead && !lastSync.issue) {
            val fileUnchanged = lastSync.version?.matches(entry.sourceSize, entry.sourceModified) == true
            if (lastConflict == null && fileUnchanged)
                return SyncResult(lastSync)

            if (lastConflict != null) {
                val conflictFileUnchanged = lastConflict.version.matches(entry.sourceSize, entry.sourceModified)
                val conflictAppUnchanged = lastConflict.appTracks == currentTrackIds
                if (conflictFileUnchanged && conflictAppUnchanged)
                    return SyncResult(lastSync)
            }
        }

        val source = M3UPlaylistResolver.resolve(context, entry.uri, entry.parentUri, allowEmpty = true)
        if (source.skipped != 0)
            return SyncResult(lastSync.copy(issue = true, conflict = null))

        val fileTrackIds = source.tracks.map { it.id }.distinct()
        val conflict = PlaylistSyncConflict(
            version = source.version,
            fileTracks = fileTrackIds,
            appTracks = currentTrackIds
        )
        val syncedState = PlaylistSyncState(
            version = source.version,
            fileTracks = fileTrackIds,
            appTracks = currentTrackIds
        )

        if (resolution != null) {
            if (lastConflict != conflict)
                return SyncResult(lastSync.copy(conflict = conflict, issue = false))
            if (resolution == PlaylistConflictResolution.KEEP_APP)
                return SyncResult(syncedState)
        } else {
            if (fileTrackIds == currentTrackIds)
                return SyncResult(syncedState)
            if (lastSync.fileTracks == fileTrackIds) {
                val unchangedTracksState = lastSync.copy(version = source.version, conflict = null, issue = false)
                return SyncResult(unchangedTracksState)
            }
            if (lastSync.appTracks != currentTrackIds)
                return SyncResult(lastSync.copy(conflict = conflict, issue = false))
        }

        val playlistUpdated = database.db.runInTransaction<Boolean> {
            if (database.getPlaylist(playlistId) == null)
                return@runInTransaction false

            val appTracksUnchanged = database.getPlaylistTrackIds(playlistId) == currentTrackIds
            if (!appTracksUnchanged)
                return@runInTransaction false

            val tracksAvailable = fileTrackIds.all { database.db.tracksDao().get(it) != null }
            check(tracksAvailable) { "Playlist tracks are no longer available" }

            for (reference in database.getPlaylistTrackRefs(playlistId)) {
                database.removeTrackFromPlaylist(playlistId, reference.trackId)
            }
            for ((index, trackId) in fileTrackIds.withIndex()) {
                database.addTrackToPlaylist(playlistId, trackId, index)
            }
            database.updatePlaylistMetadata(playlistId)
            true
        }

        if (!playlistUpdated) {
            if (database.getPlaylist(playlistId) == null) {
                val detachedState = lastSync.copy(conflict = null, issue = false, detached = true)
                return SyncResult(detachedState)
            }

            val latestTrackIds = database.getPlaylistTrackIds(playlistId)
            val updatedConflict = conflict.copy(appTracks = latestTrackIds)
            return SyncResult(lastSync.copy(conflict = updatedConflict, issue = false))
        }

        return SyncResult(syncedState.copy(appTracks = fileTrackIds), playlistUpdated = true)
    }

    data class SyncResult(
        val state: PlaylistSyncState,
        val playlistUpdated: Boolean = false
    )
}

enum class PlaylistConflictResolution { USE_FILE, KEEP_APP }

@Serializable
data class PlaylistSyncState(
    val version: PlaylistFileVersion? = null,
    val fileTracks: List<Long>? = null,
    val appTracks: List<Long>? = null,
    val conflict: PlaylistSyncConflict? = null,
    val issue: Boolean = false,
    val detached: Boolean = false
)

@Serializable
data class PlaylistSyncConflict(
    val version: PlaylistFileVersion,
    val fileTracks: List<Long>,
    val appTracks: List<Long>
)

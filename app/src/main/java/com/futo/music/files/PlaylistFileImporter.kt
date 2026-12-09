package com.futo.music.files

import android.content.Context
import com.futo.music.constructs.Event0
import com.futo.music.constructs.Event1
import com.futo.music.logging.Logger
import com.futo.music.states.StateApp
import com.futo.music.states.StateDatabase
import com.futo.music.storage.file.FragmentedStorage
import com.futo.music.storage.file.FragmentedStorageFileJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class PlaylistFileImporter {
    private val lock = Any()
    private val store = FragmentedStorage.get<PlaylistImportStore>("playlistImports")
    private val busy = mutableSetOf<String>()
    private var reportedInitialDiscovery = false
    private val fileSync = PlaylistFileSync()

    val onChanged = Event0()
    val onPlaylistsFound = Event1<List<PlaylistImportEntry>>()
    val onSyncResult = Event1<PlaylistImportEntry>()

    fun getImportablePlaylists(includeIgnored: Boolean = false): List<PlaylistImportEntry> {
        return synchronized(lock) {
            val importableEntries = store.entries.filter { entry ->
                val pending = entry.status == "pending"
                val needsAttention = entry.sync?.conflict != null || entry.sync?.issue == true
                val showIgnored = includeIgnored && entry.status == "ignored"
                pending || needsAttention || showIgnored
            }

            importableEntries.sortedBy { it.name.lowercase() }
        }
    }

    fun isBusy(key: String): Boolean = synchronized(lock) { key in busy }

    fun ignore(key: String) {
        StateApp.instance.scope.launch(Dispatchers.IO) {
            synchronized(lock) {
                if (key in busy)
                    return@launch

                val entry = store.entries.firstOrNull { it.key == key }
                if (entry?.status == "imported")
                    return@launch

                replaceStatus(key, "ignored")
            }

            onChanged.emit()
        }
    }

    fun forgetDirectory(rootId: Long) {
        synchronized(lock) {
            store.entries.removeAll { it.rootId == rootId && it.status == "pending" }
            store.saveBlocking()
        }

        onChanged.emit()
    }

    internal fun beginImport(key: String): PlaylistImportEntry? {
        val entry = synchronized(lock) {
            val availableEntry = store.entries.firstOrNull { it.key == key && it.status != "imported" }
                ?: return null

            if (!busy.add(key))
                return null
            availableEntry
        }

        onChanged.emit()
        return entry
    }

    internal fun recordImport(key: String, playlistId: Long, result: M3UPlaylistResolver.ResolvedPlaylist) {
        val trackIds = result.tracks.map { it.id }.distinct()
        val initialSync = PlaylistSyncState(
            version = result.version,
            fileTracks = trackIds,
            appTracks = trackIds
        )

        synchronized(lock) {
            replaceStatus(key, "imported", playlistId, initialSync)
        }

        StateApp.instance.refreshHome()
        StateDatabase.instance.onLibraryUpdated.emit()
        onChanged.emit()
    }

    internal fun endImport(key: String) {
        synchronized(lock) { busy.remove(key) }
        onChanged.emit()
    }

    fun processScannedPlaylists(context: Context, playlistFiles: List<PlaylistImportEntry>) {
        val uniqueFiles = playlistFiles.associateBy { it.key }.values
        val discovered = synchronized(lock) {
            val indicesByKey = store.entries.withIndex().associate { it.value.key to it.index }
            val newEntries = mutableListOf<PlaylistImportEntry>()
            var modified = false

            for (entry in uniqueFiles) {
                val index = indicesByKey[entry.key]
                if (index == null) {
                    store.entries.add(entry)
                    newEntries.add(entry)
                    modified = true
                } else {
                    val previous = store.entries[index]
                    val updated = entry.copy(
                        status = previous.status,
                        playlistId = previous.playlistId,
                        sync = previous.sync
                    )
                    if (updated != previous) {
                        store.entries[index] = updated
                        modified = true
                    }
                }
            }

            if (modified)
                store.saveBlocking()

            val entriesToAnnounce = if (reportedInitialDiscovery)
                newEntries
            else
                store.entries.filter { it.status == "pending" }
            reportedInitialDiscovery = true
            entriesToAnnounce
        }

        onPlaylistsFound.emit(discovered)
        for (entry in uniqueFiles) {
            syncPlaylist(context, entry.key)
        }
        onChanged.emit()
    }

    fun retrySync(context: Context, key: String) {
        StateApp.instance.scope.launch(Dispatchers.IO) {
            syncPlaylist(context.applicationContext, key, forceRead = true)
        }
    }

    fun resolveConflict(context: Context, key: String, resolution: PlaylistConflictResolution, expectedConflict: PlaylistSyncConflict) {
        StateApp.instance.scope.launch(Dispatchers.IO) {
            syncPlaylist(context.applicationContext, key, resolution = resolution, expectedConflict = expectedConflict)
        }
    }

    private fun syncPlaylist(context: Context, key: String, forceRead: Boolean = false, resolution: PlaylistConflictResolution? = null, expectedConflict: PlaylistSyncConflict? = null) {
        val entry = synchronized(lock) {
            val importedEntry = store.entries.firstOrNull { it.key == key && it.status == "imported" }
                ?: return
            val lastSync = importedEntry.sync
            if (resolution != null && lastSync?.conflict != expectedConflict)
                return

            if (!forceRead && resolution == null && lastSync != null) {
                if (lastSync.detached)
                    return

                val fileUnchanged = lastSync.version?.matches(importedEntry.sourceSize, importedEntry.sourceModified) == true
                if (!lastSync.issue && lastSync.conflict == null && fileUnchanged)
                    return
            }

            if (!busy.add(key))
                return
            importedEntry
        }

        onChanged.emit()

        try {
            val result = fileSync.syncPlaylist(context, entry, resolution, forceRead)
            synchronized(lock) {
                val index = store.entries.indexOfFirst { it.key == key }
                if (index >= 0 && store.entries[index].sync != result.state) {
                    store.entries[index] = store.entries[index].copy(sync = result.state)
                    store.saveBlocking()
                }
            }

            if (result.playlistUpdated) {
                StateApp.instance.refreshHome()
                StateDatabase.instance.onLibraryUpdated.emit()
            }
            onSyncResult.emit(entry.copy(sync = result.state))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Logger.e("PlaylistImports", "Could not sync ${entry.fileName}", error)
            val previousSync = entry.sync ?: PlaylistSyncState()
            val failedSync = previousSync.copy(issue = true, conflict = null)
            synchronized(lock) {
                val index = store.entries.indexOfFirst { it.key == key }
                if (index >= 0) {
                    store.entries[index] = store.entries[index].copy(sync = failedSync)
                    store.saveBlocking()
                }
            }
            onSyncResult.emit(entry.copy(sync = failedSync))
        } finally {
            synchronized(lock) { busy.remove(key) }
            onChanged.emit()
        }
    }

    private fun replaceStatus(key: String, status: String, playlistId: Long? = null, sync: PlaylistSyncState? = null) {
        val index = store.entries.indexOfFirst { it.key == key }
        if (index >= 0) {
            store.entries[index] = store.entries[index].copy(
                status = status,
                playlistId = playlistId,
                sync = sync
            )
            store.saveBlocking()
        }
    }
}

@Serializable
data class PlaylistImportEntry(
    val key: String,
    val rootId: Long,
    val uri: String,
    val parentUri: String,
    val name: String,
    val folderName: String,
    val status: String = "pending",
    val playlistId: Long? = null,
    val fileName: String = name,
    val sourceSize: Long? = null,
    val sourceModified: Long? = null,
    val sync: PlaylistSyncState? = null
) {
    companion object {
        fun fromFile(rootId: Long, file: FastDocumentFile, parentUri: String, folderName: String): PlaylistImportEntry {
            val key = UUID.nameUUIDFromBytes("${file.uri.authority}:${file.id}".toByteArray()).toString()

            return PlaylistImportEntry(
                key = key,
                rootId = rootId,
                uri = file.uri.toString(),
                parentUri = parentUri,
                name = file.name.substringBeforeLast('.'),
                folderName = folderName,
                fileName = file.name,
                sourceSize = file.size,
                sourceModified = file.lastModified
            )
        }
    }
}

@Serializable
class PlaylistImportStore : FragmentedStorageFileJson() {
    var entries: MutableList<PlaylistImportEntry> = mutableListOf()
    override fun encode(): String = Json.encodeToString(this)
}

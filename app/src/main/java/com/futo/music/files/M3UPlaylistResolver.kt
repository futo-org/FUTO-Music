package com.futo.music.files

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.futo.music.states.StateDatabase
import com.futo.music.storage.db.DBTrack
import kotlinx.serialization.Serializable
import java.security.MessageDigest

object M3UPlaylistResolver {
    private const val MAX_PLAYLIST_CHARACTERS = 2 * 1024 * 1024;

    fun resolve(context: Context, uri: String, parentUri: String, allowEmpty: Boolean = false): ResolvedPlaylist {
        val source = Uri.parse(uri);
        val versionBeforeRead = PlaylistFileVersion.read(context, source);
        val text = readPlaylistText(context, source);
        val contentHash = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) };

        val playlist = M3UPlaylist.parse(text, source, allowEmpty)
            ?: error("Unsupported or empty playlist");
        val parentDirectory = readDirectory(context, Uri.parse(parentUri));
        val directoryFiles = readDirectories(parentDirectory, playlist.getRequiredSubFolders());
        val tracks = resolveTracks(context, playlist, directoryFiles);

        val versionAfterRead = PlaylistFileVersion.read(context, source);
        check(versionBeforeRead == versionAfterRead) { "Playlist changed while being read" };

        val uniqueTrackCount = tracks.distinctBy { it.id }.size;
        return ResolvedPlaylist(
            name = playlist.name ?: source.lastPathSegment.orEmpty(),
            tracks = tracks,
            skipped = playlist.items.size - tracks.size,
            duplicates = tracks.size - uniqueTrackCount,
            version = versionAfterRead.copy(digest = contentHash)
        );
    }

    private fun readPlaylistText(context: Context, source: Uri): String {
        val stream = context.contentResolver.openInputStream(source)
            ?: error("Playlist is unavailable");

        stream.bufferedReader().use { reader ->
            val buffer = CharArray(8192);
            val text = StringBuilder();

            while (true) {
                val charactersRead = reader.read(buffer);
                if (charactersRead < 0)
                    break;

                require(text.length + charactersRead <= MAX_PLAYLIST_CHARACTERS) { "Playlist is too large" };
                text.append(buffer, 0, charactersRead);
            }

            return text.toString();
        }
    }

    private fun readDirectory(context: Context, uri: Uri): FastDocumentFile {
        val documentId = if (DocumentsContract.isDocumentUri(context, uri))
            DocumentsContract.getDocumentId(uri)
        else
            DocumentsContract.getTreeDocumentId(uri);

        val documentUri = DocumentsContract.buildDocumentUriUsingTree(uri, documentId);
        val cursor = context.contentResolver.query(documentUri, FastDocumentFile.FAST_DOC_COLUMNS, null, null, null)
            ?: error("Playlist directory is unavailable");

        cursor.use {
            check(cursor.moveToFirst()) { "Playlist directory is unavailable" };
            return FastDocumentFile(
                docId = cursor.getString(0),
                path = documentUri,
                name = cursor.getString(1),
                mimeType = cursor.getString(2)
            );
        }
    }

    private fun readDirectories(parentDirectory: FastDocumentFile, paths: List<String>): Map<String, List<FastDocumentFile>> {
        val directoryFiles = mutableMapOf("" to parentDirectory.getFiles());

        for (path in paths) {
            var parentPath = "";
            for (directoryName in path.split('/')) {
                val directoryPath = if (parentPath.isEmpty()) directoryName else "$parentPath/$directoryName";

                if (!directoryFiles.containsKey(directoryPath)) {
                    val parentFiles = directoryFiles.getValue(parentPath);
                    val directory = parentFiles.firstOrNull { it.isDirectory && it.name == directoryName };
                    directoryFiles[directoryPath] = directory?.getFiles().orEmpty();
                }

                parentPath = directoryPath;
            }
        }

        return directoryFiles;
    }

    private fun resolveTracks(context: Context, playlist: M3UPlaylist, directoryFiles: Map<String, List<FastDocumentFile>>): List<DBTrack> {
        val tracks = mutableListOf<DBTrack>();
        val tracksByPath = mutableMapOf<String, DBTrack?>();

        for (item in playlist.items) {
            val relativePath = item.relativePath ?: continue;

            if (!tracksByPath.containsKey(relativePath)) {
                val directoryPath = relativePath.substringBeforeLast('/', "");
                val fileName = relativePath.substringAfterLast('/');
                val files = directoryFiles[directoryPath].orEmpty();
                val file = files.firstOrNull { !it.isDirectory && it.name == fileName };

                tracksByPath[relativePath] = if (file != null) findTrack(context, file) else null;
            }

            val track = tracksByPath[relativePath] ?: continue;
            tracks.add(track);
        }

        return tracks;
    }

    private fun findTrack(context: Context, file: FastDocumentFile): DBTrack? {
        val candidates = StateDatabase.instance.db.tracksDao().getAllByFileName(file.name);
        val uriMatch = candidates.firstOrNull { it.contentUrl == file.uri.toString() };
        if (uriMatch != null)
            return uriMatch;

        val authority = file.uri.authority;
        if (authority == "com.android.externalstorage.documents" || authority == "com.android.providers.media.documents") {
            val mediaUri = MediaStore.getMediaUri(context, file.uri);
            if (mediaUri != null) {
                val mediaId = ContentUris.parseId(mediaUri);
                val mediaStoreMatch = candidates.firstOrNull { it.mediaStoreId == mediaId };
                if (mediaStoreMatch != null)
                    return mediaStoreMatch;
            }
        }

        return candidates.singleOrNull();
    }

    data class ResolvedPlaylist(
        val name: String,
        val tracks: List<DBTrack>,
        val skipped: Int,
        val duplicates: Int,
        val version: PlaylistFileVersion
    );
}

@Serializable
data class PlaylistFileVersion(
    val size: Long? = null,
    val modified: Long? = null,
    val digest: String? = null
) {
    fun matches(sourceSize: Long?, sourceModified: Long?): Boolean {
        if (size == null && modified == null)
            return false;

        return size == sourceSize && modified == sourceModified;
    }

    companion object {
        fun read(context: Context, source: Uri): PlaylistFileVersion {
            val columns = arrayOf(
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            );
            val cursor = context.contentResolver.query(source, columns, null, null, null)
                ?: return PlaylistFileVersion();

            cursor.use {
                check(cursor.moveToFirst()) { "Playlist is unavailable" };

                var size = readLong(cursor, DocumentsContract.Document.COLUMN_SIZE);
                if (size != null && size < 0)
                    size = null;

                var modified = readLong(cursor, DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                if (modified != null && modified <= 0)
                    modified = null;

                return PlaylistFileVersion(size = size, modified = modified);
            }
        }

        private fun readLong(cursor: Cursor, column: String): Long? {
            val index = cursor.getColumnIndex(column);
            if (index < 0 || cursor.isNull(index))
                return null;

            return cursor.getLong(index);
        }
    }
}

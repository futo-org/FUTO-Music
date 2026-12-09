package com.futo.music.files

import android.net.Uri
import com.futo.music.toFileNameWithoutExtension

class M3UPlaylist {
    var name: String? = null;
    var path: Uri? = null;
    val items = mutableListOf<Item>();

    fun getRequiredSubFolders(): List<String> {
        return items.mapNotNull { it.relativePath?.substringBeforeLast('/', "") }
            .filter { it.isNotEmpty() }.distinct();
    }

    companion object {
        private val SAFE_DIR_CHARS = Regex("^[A-Za-z0-9 _-]+$");

        fun parse(str: String, path: Uri? = null, allowEmpty: Boolean = false): M3UPlaylist? {
            val lines = str.removePrefix("\uFEFF").lineSequence();
            if (lines.firstOrNull()?.trim() != "#EXTM3U") return null;
            val playlist = M3UPlaylist();
            playlist.path = path;
            for (rawLine in lines.drop(1)) {
                val line = rawLine.trim();
                when {
                    line.startsWith("#PLAYLIST:", ignoreCase = true) -> playlist.name = line.substringAfter(':').trim();
                    line.isNotEmpty() && !line.startsWith('#') -> playlist.items.add(Item(line));
                }
            }
            if (playlist.name.isNullOrBlank() && path != null)
                playlist.name = path.lastPathSegment?.substringAfterLast('/')?.toFileNameWithoutExtension();
            return playlist.takeIf { allowEmpty || it.items.isNotEmpty() };
        }

        private fun relativePath(path: String): String? {
            val normalized = path.replace('\\', '/');
            if (normalized.startsWith('/') || Uri.parse(normalized).scheme != null) return null;
            val segments = normalized.split('/').filter { it.isNotEmpty() && it != "." };
            if (segments.isEmpty() || segments.any { it == ".." || '\u0000' in it }) return null;
            // Preserve the directory allowlist before any document-tree lookup.
            if (segments.dropLast(1).any { !SAFE_DIR_CHARS.matches(it) }) return null;
            return segments.joinToString("/");
        }
    }

    data class Item(val path: String) {
        val relativePath: String? get() = relativePath(path);
    }
}

package com.futo.music.logic.equalizer

import androidx.media3.common.MediaItem
import com.futo.music.models.playable.IPlayable
import com.futo.music.states.StateDatabase
import com.futo.music.storage.db.AppDatabase
import com.futo.music.storage.db.DBAlbum
import com.futo.music.storage.db.DBArtist
import com.futo.music.storage.db.DBPlaylist

internal object EqualizerPlaybackContext {
    fun resolve(item: MediaItem?, playingSource: IPlayable?, database: AppDatabase = StateDatabase.instance.db): List<EqualizerTarget> {
        val id = item?.mediaId?.toLongOrNull()?.takeIf { it > 0 } ?: return emptyList()
        val track = database.tracksDao().get(id) ?: return emptyList()
        val albums = database.albumDao().getTrackAlbums(id).sortedBy { it.id }
        val artists = database.artistDao().getTrackArtists(id).sortedBy { it.id }
        val album = albums.find { it.id == (playingSource as? DBAlbum)?.id } ?: albums.firstOrNull()
        val artist = artists.find { it.id == (playingSource as? DBArtist)?.id }
            ?: artists.find { it.id == track.artistId } ?: artists.firstOrNull()
        return buildList {
            add(EqualizerTarget(EqualizerScope.SONG, id, track.name))
            (playingSource as? DBPlaylist)?.let { playlist ->
                database.playlistDao().get(playlist.id)?.let {
                    add(EqualizerTarget(EqualizerScope.PLAYLIST, it.id, it.name))
                }
            }
            album?.let { add(EqualizerTarget(EqualizerScope.ALBUM, it.id, it.name)) }
            artist?.let { add(EqualizerTarget(EqualizerScope.ARTIST, it.id, it.name)) }
        }
    }
}

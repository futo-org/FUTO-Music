package com.futo.music.ui.views.collections

import com.futo.music.models.playable.IPlayable
import com.futo.music.settings.Settings
import com.futo.music.storage.db.DBAlbum

fun IPlayable.isVisibleInAlbumLists(): Boolean =
    this !is DBAlbum || !Settings.instance.media.hideSingleAlbums || trackCount != 1

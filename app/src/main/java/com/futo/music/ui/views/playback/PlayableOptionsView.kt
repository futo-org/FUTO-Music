package com.futo.music.ui.views.playback

import com.futo.music.navigatePlayback
import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.futo.music.PlaySettings
import com.futo.music.dp
import com.futo.music.R
import com.futo.music.UIDialogs
import com.futo.music.audioContainerToExtension
import com.futo.music.constructs.Event0
import com.futo.music.fragments.main.ArtistFragment
import com.futo.music.fragments.main.HomeFragment
import com.futo.music.getPlayedDate
import com.futo.music.isHidden
import com.futo.music.logging.Logger
import com.futo.music.models.playable.IPlayable
import com.futo.music.models.playable.PlayableType
import com.futo.music.models.playable.Album
import com.futo.music.models.playable.Track
import com.futo.music.ui.views.images.PlayableThumbnailLoader
import com.futo.music.models.playable.IPlayableTrack
import com.futo.music.states.StateApp
import com.futo.music.states.StateDatabase
import com.futo.music.states.StateQueue
import com.futo.music.storage.db.DBAlbum
import com.futo.music.storage.db.DBArtist
import com.futo.music.storage.db.DBPlaylist
import com.futo.music.storage.db.DBSetHidden
import com.futo.music.storage.db.DBTrack
import com.futo.music.toSafeFileName
import com.futo.music.ui.buttons.IconButton
import com.futo.music.ui.buttons.ListButton
import com.futo.music.ui.buttons.RatingsButton
import com.futo.music.withSettings
import com.futo.music.zipArrays
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import kotlin.jvm.Throws

class PlayableOptionsView: ConstraintLayout {

    private var _currentPlayable: IPlayable? = null;
    private var _currentPlayableParent: IPlayable? = null;

    private val _root: ConstraintLayout;

    private val _buttonPlay: IconButton;
    private val _buttonPlayNext: IconButton;
    private val _buttonQueueAdd: IconButton;

    private val _ratings: RatingsButton;

    private val _buttonPlaylistAdd: ListButton;
    private val _buttonArtist: ListButton;
    private val _buttonRate: ListButton;
    private val _buttonShare: ListButton;
    private val _buttonRename: ListButton;
    private val _buttonDelete: ListButton;
    private val _buttonHide: ListButton;
    private val _buttonUnhide: ListButton;

    private val _textTitle: TextView;
    private val _textSubtitle: TextView;
    private val _thumbnailLoader: PlayableThumbnailLoader;

    val onHide = Event0();

    private var _showWasInstant = false;

    var isVisible: Boolean = false
        get() {
            return field;
        }
        private set(value) {
            field = value;
        }

    constructor(context: Context, attrs: AttributeSet? = null): super(context, attrs) {
        inflate(context, R.layout.view_playable_options_view, this);
        _root = findViewById<ConstraintLayout>(R.id.root);
        _buttonPlay = findViewById(R.id.button_play);
        _buttonPlayNext = findViewById(R.id.button_play_next);
        _buttonQueueAdd = findViewById(R.id.button_queue_add);
        for (button in listOf(_buttonPlay, _buttonPlayNext, _buttonQueueAdd)) {
            button.root.layoutParams.width = 90.dp(resources);
            (button.layoutParams as LinearLayout.LayoutParams).apply {
                leftMargin = 0;
                rightMargin = 0;
            };
        }
        _textTitle = findViewById(R.id.text_title);
        _textSubtitle = findViewById(R.id.text_playable_subtitle);
        _thumbnailLoader = PlayableThumbnailLoader(findViewById(R.id.image_playable_art));

        _ratings = findViewById(R.id.ratings);

        _buttonPlaylistAdd = findViewById(R.id.button_add_playlist);
        _buttonArtist = findViewById(R.id.button_artist);
        _buttonRate = findViewById(R.id.button_rate);
        _buttonShare = findViewById(R.id.button_share);

        _buttonRename = findViewById(R.id.button_rename_playlist);
        _buttonDelete = findViewById(R.id.button_delete);
        _buttonHide = findViewById(R.id.button_hide);
        _buttonUnhide = findViewById(R.id.button_unhide);

        //this.translationY = 1f;
        this.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
        //this.alpha = 0f;

        //visibility = INVISIBLE;


        _buttonPlay.onClick.subscribe {
            hide();
            val parent = _currentPlayableParent;
            val current = _currentPlayable ?: return@subscribe;
            val currentItemID = if(current is IPlayableTrack) current.getItemId() else null;
            if(parent != null && currentItemID != null) {
                getScope()?.launch(Dispatchers.IO) {
                    try {
                        val tracks = parent.getTracks(context);
                        val trackIndex = tracks.indexOfFirst { it.getItemId() != null && it.getItemId() == currentItemID};

                        withContext(Dispatchers.Main) {
                            if(trackIndex >= 0) {
                                StateApp.instance.activity()?.fragCurrent?.navigatePlayback(parent.withSettings(
                                    PlaySettings(index = trackIndex)));
                            }
                            else
                                StateApp.instance.activity()?.fragCurrent?.navigatePlayback(current);
                        }
                    }
                    catch(ex: Throwable) {
                        Logger.e("PlayableOptionsView", "Failed to play as collection", ex);
                            withContext(Dispatchers.Main) {
                            StateApp.instance.activity()?.fragCurrent?.navigatePlayback(current);
                        }
                    }
                }
            }
            else
                StateApp.instance.activity()?.fragCurrent?.navigatePlayback(current);
        }
        _buttonPlayNext.onClick.subscribe {
            _currentPlayable?.let {
                if(it is DBTrack)
                    StateQueue.instance.setQueuePlayNext(context, it);
            }
            hide();
        }
        _buttonQueueAdd.onClick.subscribe {
            _currentPlayable?.let {
                if(it is DBTrack)
                    StateQueue.instance.setQueueAdd(context, it);
            }
            hide();
        }
        _buttonPlaylistAdd.onClick.subscribe {
            _currentPlayable?.let {
                if(it is DBTrack) {
                    UIDialogs.showAddToPlaylistDialog(context, getScope(), "Add to playlist, items are immediately added", it);
                }
                else if(it is DBAlbum) {
                    UIDialogs.showAddToPlaylistDialog(context, getScope(), "Add to playlist, items are immediately added", it);
                }
                else if(it is DBArtist) {
                    UIDialogs.showAddToPlaylistDialog(context, getScope(), "Add to playlist, items are immediately added", it);
                }
            }
            hide();
        }
        _buttonRename.onClick.subscribe {
            val playlist = _currentPlayable as? DBPlaylist ?: return@subscribe;
            val activity = StateApp.instance.activity() ?: return@subscribe;
            hide();
            UIDialogs.showRenamePlaylistDialog(activity, activity.lifecycleScope, playlist.id) { name ->
                if (name != null) {
                    activity.getFragment<HomeFragment>()?.clearPlaylistsCache();
                    activity.refresh();
                }
            }
        }
        _buttonRate.onClick.subscribe {
            _currentPlayable?.let {
                if(it is DBTrack)
                    UIDialogs.showRatingDialog(context, getScope(), it, null, null, null);
                else if(it is DBPlaylist)
                    UIDialogs.showRatingDialog(context, getScope(), null, it, null, null);
                else if(it is DBAlbum)
                    UIDialogs.showRatingDialog(context, getScope(), null, null, it, null);
                else if(it is DBArtist)
                    UIDialogs.showRatingDialog(context, getScope(), null, null, null, it);
            }
            hide();
        }
        _buttonArtist.onClick.subscribe {
            _currentPlayable?.let {
                if(it is DBTrack) {
                    getScope().launch(Dispatchers.IO) {
                        val artist = StateDatabase.instance.getArtist(it.artistId ?: return@launch);
                        withContext(Dispatchers.Main) {
                            StateApp.instance.activity()?.navigate<ArtistFragment>(artist);
                        }
                    }
                }
                else if(it is DBArtist) {
                    StateApp.instance.activity()?.navigate<ArtistFragment>(it);
                }
            }
            hide();
        }
        _buttonShare.onClick.subscribe {
            hide();
            _currentPlayable?.let {
                val fileName = if(it is DBTrack)
                    it.getShareFileName()
                else
                    it.name.toSafeFileName() + ".zip";

                val shareFile = StateApp.instance.getShareFile(fileName);
                shareFile.delete();
                shareFile.createNewFile();
                if(it is DBTrack) {
                    shareFile.outputStream().use { output ->
                        it.getStream(context).use {
                            it?.copyTo(output);
                        }
                    }
                    StateApp.instance.shareFile(fileName, it.mimeType ?: "application/octet-stream", shareFile);
                }
                else {
                    UIDialogs.showDialogProgress(context) { dialog ->
                        dialog.setText("Zipping your files..")
                        val scope = findViewTreeLifecycleOwner()?.lifecycleScope;
                        if(scope == null)
                        {
                            dialog.dismiss();
                            return@showDialogProgress;
                        }
                        scope.launch(Dispatchers.IO) {
                            try {
                                val tracks = it.getTracks(context);
                                shareFile.outputStream().use {
                                    zipArrays(
                                        tracks.filterIsInstance<DBTrack>()
                                            .map { Pair(it.getShareFileName(), it.getStream(context)) }
                                            .filter { it.second != null }
                                            .map { Pair(it.first, it.second!!) }, it, true, { progress, max ->
                                                scope.launch(Dispatchers.Main) {
                                                    dialog.setProgress(progress.toFloat() / max.coerceAtLeast(1));
                                                }
                                        }
                                    );
                                }
                                StateApp.instance.shareFile(fileName, "application/octet-stream", shareFile);
                            }
                            catch(ex: Throwable) {
                                UIDialogs.toast(ex.message ?: "Error in zipping");
                            }
                            finally {
                                dialog.dismiss();
                            }
                        }
                    }
                }
            }
        }
        _buttonDelete.onClick.subscribe {
            hide();
            _currentPlayable?.let {
                if(it is DBPlaylist) {
                    UIDialogs.showConfirmSheet(context, 0, "Delete [${it.name}]", "Are you sure you want to delete [${it.name}]?", {
                        getScope().launch(Dispatchers.IO) {
                            StateDatabase.instance.deletePlaylist(it.id);
                            withContext(Dispatchers.Main) {
                                StateApp.instance.activity()?.refresh();
                            }
                            //StateApp.instance.activity()?.refresh();
                        }
                    }, {

                    });
                }

            }
        }
        _buttonHide.onClick.subscribe {
            hide();
            _currentPlayable?.let {
                UIDialogs.showConfirmSheet(context, 0, "Hide [${it.name}]", "Are you sure you want to hide [${it.name}]?\n\nHidden items can be found through settings to unhide.", {
                    getScope().launch(Dispatchers.IO) {
                        if(it is DBAlbum)
                            StateDatabase.instance.db.albumDao().setHidden(DBSetHidden(it.id, true));
                        else if(it is DBArtist)
                            StateDatabase.instance.db.artistDao().setHidden(DBSetHidden(it.id, true));
                        else if(it is DBPlaylist)
                            StateDatabase.instance.db.playlistDao().setHidden(DBSetHidden(it.id, true));
                        else if(it is DBTrack)
                            StateDatabase.instance.db.tracksDao().setHidden(DBSetHidden(it.id, true));

                        withContext(Dispatchers.Main) {
                            StateApp.instance.activity()?.refresh();


                            if(it is DBAlbum || it is DBArtist) {
                                UIDialogs.showConfirmSheet(context, 0, "Hide tracks of [${it.name}]?", "Would you like to hide all tracks part of [${it.name}] as well?", {
                                    getScope().launch(Dispatchers.IO) {
                                        val tracks = it.getTracks(context);

                                        for(track in tracks) {
                                            if(track is DBTrack)
                                                StateDatabase.instance.db.tracksDao().setHidden(DBSetHidden(track.id, true));
                                        }
                                    }
                                })
                            }
                        }
                        //StateApp.instance.activity()?.refresh();
                    }
                }, {

                });
            }
        }
        _buttonUnhide.onClick.subscribe {
            hide();
            _currentPlayable?.let {getScope().launch(Dispatchers.IO) {
                if(it is DBAlbum)
                    StateDatabase.instance.db.albumDao().setHidden(DBSetHidden(it.id, false));
                else if(it is DBArtist)
                    StateDatabase.instance.db.artistDao().setHidden(DBSetHidden(it.id, false));
                else if(it is DBPlaylist)
                    StateDatabase.instance.db.playlistDao().setHidden(DBSetHidden(it.id, false));
                else if(it is DBTrack)
                    StateDatabase.instance.db.tracksDao().setHidden(DBSetHidden(it.id, false));

                withContext(Dispatchers.Main) {
                    StateApp.instance.activity()?.refresh();
                }
                //StateApp.instance.activity()?.refresh();
            }
            }
        }
    }

    fun getScope(): CoroutineScope {
        return findViewTreeLifecycleOwner()?.lifecycleScope ?: StateApp.instance.scopeOrNull!!
    }

    fun setPlayable(playable: IPlayable, parentPlayable: IPlayable? = null) {
        _currentPlayable = playable;
        _currentPlayableParent = parentPlayable;

        setButtons(playable, parentPlayable);

        _textTitle.text = playable.name;
        _textTitle.isVisible = playable.name.isNotBlank();
        _textSubtitle.text = getSubtitle(playable);
        _textSubtitle.isVisible = _textSubtitle.text.isNotBlank();
        val artwork = object : IPlayable by playable {
            override fun getImage() = when (playable) {
                is DBTrack -> playable.getImage()?.takeUnless { it.isEmpty || it.resId == R.drawable.ic_image_broken }
                    ?: StateDatabase.instance.getTrackAlbums(playable.id)
                        .firstNotNullOfOrNull { it.getImage()?.takeUnless { image -> image.isEmpty } };
                is Track -> playable.album?.getImage() ?: playable.getImage();
                else -> playable.getImage();
            };
        };
        val placeholder = when (playable.type) {
            PlayableType.Album -> R.drawable.unknown_album;
            PlayableType.Playlist -> R.drawable.unknown_playlist;
            else -> R.drawable.unknown_music;
        };
        _thumbnailLoader.load(artwork, placeholder);

        _ratings.setRatingsFor(playable);
    }
    private fun getSubtitle(playable: IPlayable): String {
        val type = when (playable.type) {
            PlayableType.Track -> R.string.playable_type_song;
            PlayableType.Album -> R.string.playable_type_album;
            PlayableType.Artist -> R.string.playable_type_artist;
            PlayableType.Playlist -> R.string.playable_type_playlist;
            PlayableType.Vibe -> R.string.playable_type_vibe;
            else -> null;
        }?.let { context.getString(it) };
        val detail = when (playable) {
            is DBTrack -> playable.artistLine?.takeIf { it.isNotBlank() } ?: playable.author;
            is DBAlbum -> playable.authors;
            is Track -> playable.artist?.name;
            is Album -> playable.artist?.name;
            is DBPlaylist -> getTrackCount(playable.trackCount);
            is DBArtist -> getTrackCount(playable.trackCount);
            else -> null;
        }?.trim()?.takeIf { it.isNotBlank() };
        return if (type != null && detail != null)
            context.getString(R.string.playable_subtitle, type, detail)
        else detail ?: type ?: "";
    }

    private fun getTrackCount(count: Int): String? {
        return if (count >= 0) resources.getQuantityString(R.plurals.playable_track_count, count, count) else null;
    }

    fun hide() {
        onHide.emit();
    }


    fun setButtons(playable: IPlayable, parentPlayable: IPlayable? = null) {
        _buttonQueueAdd.textView.setText(R.string.add_to_queue);
        if(playable is DBTrack) {
            _buttonPlayNext.isVisible = true;
            _buttonQueueAdd.isVisible = true;
        }
        else {
            _buttonPlayNext.isVisible = false;
            _buttonQueueAdd.isVisible = false;
        }

        if(playable is DBTrack || playable is DBPlaylist || playable is DBAlbum || playable is DBArtist)
            _ratings.isVisible = true;
        else
            _ratings.isVisible = false;
        _buttonRate.isVisible = false;

        if(playable is DBTrack || playable is DBArtist || playable is DBAlbum)
            _buttonPlaylistAdd.isVisible = true;
        else
            _buttonPlaylistAdd.isVisible = false;

        if((playable is DBTrack && playable.artistId != null) || playable is DBArtist)
            _buttonArtist.isVisible = true;
        else
            _buttonArtist.isVisible = false;

        _buttonRename.isVisible = playable is DBPlaylist;
        if(playable is DBPlaylist) {
            _buttonDelete.isVisible = true;
        }
        else
            _buttonDelete.isVisible = false;

        if(playable is DBTrack || playable is DBPlaylist || playable is DBAlbum || playable is DBArtist) {
            if(playable.isHidden()) {
                _buttonUnhide.isVisible = true;
                _buttonHide.isVisible = false;
            }
            else
            {
                _buttonUnhide.isVisible = false;
                _buttonHide.isVisible = true;
            }
        }
        else {
            _buttonUnhide.isVisible = false;
            _buttonHide.isVisible = false;
        }
    }


}
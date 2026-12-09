package com.futo.music.fragments.main

import com.futo.music.images.loadArtwork
import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.TimeBar
import com.bumptech.glide.Glide
import com.bumptech.glide.RequestBuilder
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.futo.music.IPlayableWithPlaySettings
import com.futo.music.R
import com.futo.music.UIDialogs
import com.futo.music.ui.dialogs.EqualizerDialog
import com.futo.music.dp
import com.futo.music.fragments.MainFragView
import com.futo.music.gestures.OnSwipeTouchListener
import com.futo.music.logging.Logger
import com.futo.music.logic.equalizer.EqualizerState
import com.futo.music.logic.equalizer.EqualizerStatus
import com.futo.music.logic.equalizer.PlaybackEqualizer
import com.futo.music.logic.PlayerManager
import com.futo.music.models.playable.IPlayable
import com.futo.music.models.playable.IPlayableTrack
import com.futo.music.models.playable.QueueType
import com.futo.music.states.DBPlayableType
import com.futo.music.states.StateApp
import com.futo.music.states.StateDatabase
import com.futo.music.states.StateQueue
import com.futo.music.storage.db.DBAlbum
import com.futo.music.storage.db.DBArtist
import com.futo.music.storage.db.DBPlaylist
import com.futo.music.storage.db.DBTrack
import com.futo.music.ui.buttons.RatingsButton
import com.futo.music.ui.views.StarButton
import com.futo.music.ui.views.playback.PlayingInfoOverlay
import com.futo.music.ui.views.playback.QueueOverlay
import com.google.android.material.imageview.ShapeableImageView
import jp.wasabeef.glide.transformations.BlurTransformation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlaybackFragment: MainFragment() {
    override val isMainView : Boolean = true;
    override val isTab: Boolean = false;
    override val isHistory: Boolean = true;

    override val hasParameterHistory: Boolean = false;

    private var _player: PlayerManager? = null;

    private var _view: FragView? = null;

    fun setPlayer(player: PlayerManager) {
        _player = player;
        _view?.onPlayerAvailable(player);
    }

    fun canStartSheetDrag(rawX: Float, rawY: Float): Boolean = _view?.canStartSheetDrag(rawX, rawY) == true;

    override fun onBackPressed(): Boolean {
        return _view?.onBackPressed() ?: false;
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    override fun onShownWithView(parameter: Any?, isBack: Boolean) {
        super.onShownWithView(parameter, isBack);
        _view?.onShown(parameter);
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig);

        StateApp.instance.activity()?.let { act -> //Forces rerendering with different layout without recreating the entire MainActivity.
            if(act.fragCurrent == this) {
                parentFragmentManager.beginTransaction()
                    .detach(this).commitNow();
                parentFragmentManager.beginTransaction()
                    .attach(this).commitNow();
            }
        }
    }

    override fun onHide() {
        super.onHide();
        _view?.onHide();
    }

    override fun onCreateMainView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = FragView(this, inflater);
        _player?.let {
            view.onPlayerAvailable(it);
        }
        _view = view;
        return view;
    }
    override fun onDestroyMainView() {
        super.onDestroyMainView();
        _view?.cleanup();
        _view = null;
    }


    class FragView(frag: PlaybackFragment, inflater: LayoutInflater): MainFragView<PlaybackFragment>(frag, inflater, R.layout.fragment_player) {

        private val _root: ConstraintLayout?;

        private val _imageArt: ShapeableImageView;
        private val _imageBackground: ImageView;
        private val _coverArtwork: ArtworkTransition;
        private val _backgroundArtwork: ArtworkTransition;
        private val _metadataContainer: View;
        private val _metadataRows: List<View>;
        private var _displayedMetadata: DisplayMetadata? = null;
        private var _pendingMetadata: DisplayMetadata? = null;
        private var _pendingTitle: String? = null;
        private val _textTitle: TextView;
        private val _textArtist: TextView;
        private val _textAlbum: TextView;

        private val _imageArtist: ImageView;
        private val _imageAlbum: ImageView;

        private val _buttonBack: ImageButton;
        private val _buttonOptions: ImageButton;

        private val _buttonPlay: ImageButton;
        private val _buttonLeft: ImageButton;
        private val _buttonRight: ImageButton;

        private val _buttonShuffle: ImageButton;
        private val _buttonRepeat: ImageButton;

        private val _buttonInfo: ImageButton;
        private val _textRatingNote: TextView;
        private val _containerQueue: LinearLayout;
        private val _textQueue: TextView;
        private val _buttonPlaylistAdd: ImageButton;

        private val _imageReason: ImageView;
        private val _textReason: TextView;

        private val _starAlbum: StarButton?;
        private val _starArtist: StarButton?;

        private val _buttonsRating: RatingsButton;

        private val _queueOverlay: QueueOverlay;

        private val _viewControls: PlayerControlView;
        private val _timeBar: TimeBar;

        private var _isPlaying: Boolean = false;

        private var _trackCurrent: DBTrack? = null;
        private var _mediaItemCurrent: MediaItem? = null;
        private var _mediaMetadataCurrent: MediaMetadata? = null;
        private var _mediaUpdateJob: Job? = null;
        private var _mediaUpdateVersion = 0L;
        private var _isHidden = false;

        private val _listener = object: PlayerManager.Listener {
            override fun onPlayingChanged(isPlaying: Boolean) {
                this@FragView.onPlayingChanged(isPlaying);
            }

            @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
            override fun onMediaMetadataChanged(player: Player, mediaMetadata: MediaMetadata?) {
                val item = _mediaItemCurrent ?: return;
                if (_isHidden || mediaMetadata == null)
                    return;
                val currentItem = StateQueue.instance.restoreMediaItem(player.currentMediaItem);
                if (currentItem?.mediaId != item.mediaId)
                    return;
                val metadata = item.mediaMetadata.buildUpon().populate(mediaMetadata).apply {
                    if (mediaMetadata.artworkData != null && mediaMetadata.artworkUri == null)
                        setArtworkUri(null);
                }.build();
                if (metadata != _mediaMetadataCurrent)
                    updateCurrentMedia(player, item, metadata);
            }

            override fun onMediaItemChanged(player: Player, mediaItem: MediaItem?, reason: Int) {
                if (!_isHidden)
                    updateCurrentMedia(player, mediaItem, mediaItem?.mediaMetadata);
            }

            override fun onMediaClose() {
                setPlayButtonState(false);
            }

            override fun onProgressChanged(progressMs: Long, contentLengthMs: Long) {

            }
        }

        init {
            _root = findViewById(R.id.root);

            _imageArt = findViewById(R.id.image_art);
            _imageBackground = frag.requireActivity().findViewById(R.id.playback_background_top);
            // Apply background opacity after blending the overlapping artwork layers.
            _imageBackground.forceHasOverlappingRendering(true);
            _coverArtwork = ArtworkTransition(_imageArt, context.getDrawable(R.drawable.unknown_music));
            _backgroundArtwork = ArtworkTransition(_imageBackground, null, 0.4f, 2.3f);

            _metadataContainer = findViewById(R.id.container_title);
            _textTitle = findViewById(R.id.text_title);
            _textAlbum = findViewById(R.id.text_album);
            _textArtist = findViewById(R.id.text_artist);
            _metadataRows = listOf(_textArtist.parent as View, _textAlbum.parent as View);

            _imageArtist = findViewById(R.id.image_artist);
            _imageAlbum = findViewById(R.id.image_album);


            _buttonsRating = findViewById(R.id.buttons_rating);
            _textRatingNote = findViewById(R.id.text_rating_note);

            _textTitle.isSelected = true;

            _buttonBack = findViewById(R.id.button_back);
            _buttonOptions = findViewById(R.id.button_options);

            _buttonLeft = findViewById(R.id.button_left);
            _buttonRight = findViewById(R.id.button_right);
            _buttonPlay = findViewById(R.id.button_play);

            _buttonShuffle = findViewById(R.id.button_shuffle);
            _buttonRepeat = findViewById(R.id.button_loop);

            _starArtist = findViewById(R.id.star_artist);
            _starAlbum = findViewById(R.id.star_album);

            _buttonInfo = findViewById(R.id.button_meta);
            _containerQueue = findViewById(R.id.container_queue);
            _textQueue = findViewById(R.id.text_queue);
            _buttonPlaylistAdd = findViewById(R.id.button_add_playlist);
            _queueOverlay = findViewById(R.id.overlay_queue);

            _imageReason = findViewById(R.id.image_reason);
            _textReason = findViewById(R.id.text_reason);
            _imageReason.isVisible = false;

            _buttonBack.setOnClickListener {
                fragment.closeSegment();
            }

            _buttonOptions.isVisible = true;
            _buttonOptions.minimumWidth = 48.dp(resources)
            _buttonOptions.setImageResource(R.drawable.ic_equalizer)
            _buttonOptions.contentDescription = context.getString(R.string.equalizer_title)
            _buttonOptions.setOnClickListener {
                EqualizerDialog.show(fragment.childFragmentManager)
            }
            PlaybackEqualizer.controller.onStateChanged.subscribe(this) { state ->
                setEqualizerButtonState(state)
            }
            setEqualizerButtonState(PlaybackEqualizer.controller.state.value)

            _buttonShuffle.setOnClickListener {

                if(StateQueue.instance.queueType == QueueType.SmartShuffle) {
                    UIDialogs.appToast("You are playing a smart shuffle, you cannot change this.")
                    return@setOnClickListener;
                }
                if(StateQueue.instance.queueType == QueueType.Shuffle) {
                    UIDialogs.appToast("You are playing a shuffle, you cannot change this.")
                    return@setOnClickListener;
                }

                val player = frag?._player?.player ?: return@setOnClickListener;
                player.shuffleModeEnabled = !player.shuffleModeEnabled;
                setShuffleButtonState(player.shuffleModeEnabled);
            }
            _buttonRepeat.setOnClickListener {
                val player = frag?._player?.player ?: return@setOnClickListener;
                if(player.repeatMode == Player.REPEAT_MODE_OFF)
                    player.repeatMode = Player.REPEAT_MODE_ALL;
                else if(player.repeatMode == Player.REPEAT_MODE_ALL)
                    player.repeatMode = Player.REPEAT_MODE_ONE;
                else
                    player.repeatMode = Player.REPEAT_MODE_OFF;

                setRepeatButtonState(player.repeatMode);
            }

            _viewControls = findViewById(R.id.view_control);
            _timeBar = _viewControls.findViewById(R.id.time_progress);
            _viewControls.post {
                val timeBarRect = Rect();
                _timeBar.getHitRect(timeBarRect);

                _viewControls.setOnTouchListener { view, event ->
                    event.setLocation(event.x,
                        (timeBarRect.top + timeBarRect.height() - 1).toFloat()
                    );
                    _timeBar.onTouchEvent(event);
                }
            }

            _buttonPlay.setOnClickListener {
                if(fragment._player?.isEnded ?: false) {
                    fragment._player?.player?.seekTo(0);
                    fragment._player?.play();
                }
                else {
                    if (_isPlaying)
                        fragment._player?.player?.pause();
                    else
                        fragment._player?.play();
                }
            }
            _buttonLeft.setOnClickListener {
                if(fragment._player?.player?.hasPreviousMediaItem() ?: false) {
                    fragment._player?.player?.seekToPreviousMediaItem();
                }
            }
            _buttonRight.setOnClickListener {
                if(fragment._player?.player?.hasNextMediaItem() ?: false) {
                    fragment._player?.player?.seekToNextMediaItem();
                }
                else if((fragment._player?.player?.mediaItemCount ?: 0) > 1) {
                    fragment._player?.player?.seekTo(0, 0);
                }
            }

            _buttonInfo.setOnClickListener {
                val trackNow = _trackCurrent;
                if(trackNow != null) {
                    /*
                    val queued = StateQueue.instance.getQueuePlayable();

                    fragment.lifecycleScope.launch(Dispatchers.IO) {
                        val track = StateDatabase.instance.getTrack(trackNow.id);
                        val playlist = if(queued is DBPlaylist) StateDatabase.instance.getPlaylist(queued.id) else null;
                        val album = if(queued is DBAlbum) StateDatabase.instance.getAlbum(queued.id) else null;
                        val artist = if(queued is DBArtist) StateDatabase.instance.getArtist(queued.id) else null;

                        withContext(Dispatchers.Main) {
                            UIDialogs.showRatingDialog(context, fragment.lifecycleScope, track, playlist, album, artist) {
                                fragment.lifecycleScope.launch(Dispatchers.IO) {
                                    val refetchTrack = StateDatabase.instance.getTrack(_trackCurrent?.id ?: return@launch) ?: return@launch;
                                    withContext(Dispatchers.Main) {
                                        //_buttonInfo.setRating(refetchTrack.score)
                                    }
                                }
                            };
                        }
                    }*/
                    showPlaying(trackNow);
                }
            }

            _containerQueue.setOnClickListener {
                val currentPlayable = StateQueue.instance.getQueuePlayable() ?: return@setOnClickListener;
                val currentTracks = StateQueue.instance.getQueue();

                showQueue(currentPlayable, currentTracks);
            }
            _queueOverlay.onClose.subscribe {
                hideQueue();
            }
            _queueOverlay.onTrackClicked.subscribe {
                StateQueue.instance.setQueueCurrent(it);
                hideQueue();
            }
            _queueOverlay.onTrackRemoved.subscribe {
                StateQueue.instance.removeQueueItem(it);
                val currentPlayable = StateQueue.instance.getQueuePlayable() ?: return@subscribe;
                val currentTracks = StateQueue.instance.getQueue();
                _queueOverlay.setPlayable(currentPlayable, currentTracks);
            }
            _queueOverlay.onTrackMoved.subscribe { from, to ->
                StateQueue.instance.moveQueueItem(from, to);
                _queueOverlay.setPlayable(StateQueue.instance.getQueuePlayable(), StateQueue.instance.getQueue());
            }

            _buttonPlaylistAdd.setOnClickListener {
                val track = _trackCurrent;
                if(track != null) {
                    UIDialogs.showAddToPlaylistDialog(context, fragment.lifecycleScope, "Select which playlist you'd like to add this track to.", track);
                }
                else UIDialogs.appToast("No current track set?");
            }
            _imageArt.setOnTouchListener(object: OnSwipeTouchListener(context) {
                override fun onSwipeRight() {
                    super.onSwipeRight();
                    if(fragment._player?.player?.hasPreviousMediaItem() ?: false) {
                        fragment._player?.player?.seekToPreviousMediaItem();
                    }
                }

                override fun onSwipeLeft() {
                    super.onSwipeLeft();
                    if(fragment._player?.player?.hasNextMediaItem() ?: false) {
                        fragment._player?.player?.seekToNextMediaItem();
                    }
                }
            });


            frag._player?.let {
                onPlayerAvailable(it);
            }

            fun navArtist() {
                fragment.lifecycleScope.launch(Dispatchers.IO) {
                    val track = _trackCurrent ?: return@launch;
                    val artist = StateDatabase.instance.getTrackArtists(track.id).firstOrNull();
                    withContext(Dispatchers.Main) {
                        if(artist == null)
                            UIDialogs.appToast("No artist found");
                        else
                            fragment.navigate<ArtistFragment>(artist);
                    }
                }
            }
            _imageArtist.setOnClickListener {
                navArtist();
            }
            _textArtist.setOnClickListener {
                navArtist()
            }
            fun navAlbum() {
                fragment.lifecycleScope.launch(Dispatchers.IO) {
                    val track = _trackCurrent ?: return@launch;
                    val album = StateDatabase.instance.getTrackAlbums(track.id).firstOrNull();
                    withContext(Dispatchers.Main) {
                        if(album == null)
                            UIDialogs.appToast("No album found");
                        else
                            fragment.navigate<AlbumFragment>(album);
                    }
                }
            }
            _imageAlbum.setOnClickListener {
                navAlbum();
            }
            _textAlbum.setOnClickListener {
                navAlbum();
            }
        }


        fun canStartSheetDrag(rawX: Float, rawY: Float): Boolean {
            if (_isQueueVisible || _isPlayingVisible) return false;
            val hit = Rect();
            return listOf(_viewControls, _buttonsRating).none {
                it.getGlobalVisibleRect(hit) && hit.contains(rawX.toInt(), rawY.toInt());
            };
        }

        fun onBackPressed(): Boolean {
            if(_isQueueVisible)
            {
                hideQueue();
                return true;
            }
            if(_isPlayingVisible) {
                hidePlaying();
                return true;
            }
            return false;
        }
        private var _isQueueVisible = false;
        fun showQueue(playable: IPlayable, tracks: List<IPlayableTrack>) {
            _queueOverlay.setPlayable(playable, tracks);

            _queueOverlay.translationY = 1f;
            _queueOverlay.visibility = VISIBLE;

            val animations = arrayListOf<Animator>();
            animations.add(ObjectAnimator.ofFloat(_queueOverlay, "translationY", _queueOverlay.measuredHeight.toFloat(), 0.0f)
                .setDuration(200L).apply {
                    this.interpolator = AccelerateDecelerateInterpolator()
                })

            val animatorSet = AnimatorSet();
            animatorSet.playTogether(animations);
            animatorSet.start();
            _isQueueVisible = true;
        }
        fun hideQueue() {
            _queueOverlay.translationY = 0f;

            val animations = arrayListOf<Animator>();
            animations.add(ObjectAnimator.ofFloat(_queueOverlay, "translationY", 0.0f, _queueOverlay.measuredHeight.toFloat())
                .setDuration(200L).apply {
                    this.interpolator = AccelerateDecelerateInterpolator()
                })

            val animatorSet = AnimatorSet();
            animatorSet.playTogether(animations);
            animatorSet.start();

            _isQueueVisible = false;
        }
        private var _isPlayingVisible = false;
        private var _lastPlayingDialog: Dialog? = null;
        fun showPlaying(playable: IPlayable) {
            if(playable !is DBTrack)
                return;

            val view = PlayingInfoOverlay(context);
            view.onClose.subscribe {
                hidePlaying();
            }
            view.setPlayable(playable);

            val dialog = Dialog(context);
            //dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.setContentView(view);
            dialog.window?.let {
                it.setWindowAnimations(R.anim.fade_in);
                it.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
                it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                it.setBackgroundDrawableResource(android.R.color.transparent);
                //WindowCompat.setDecorFitsSystemWindows(it, true);
                it.statusBarColor = Color.TRANSPARENT
                it.navigationBarColor = Color.TRANSPARENT
            }
            dialog.setOnDismissListener {
                _lastPlayingDialog = null;
                _isPlayingVisible = false;
                _root?.alpha = 1f;
            }
            _lastPlayingDialog = dialog;
            _isPlayingVisible = true;

            _root?.alpha = 0f;
            dialog.show();
        }
        fun hidePlaying() {
            _lastPlayingDialog?.hide();
            _lastPlayingDialog = null;
            _isPlayingVisible = false;
            _root?.alpha = 1f;
        }


        private fun updateCurrentMedia(player: Player, mediaItem: MediaItem?, metadata: MediaMetadata?) {
            cancelMediaUpdate();
            val version = _mediaUpdateVersion;
            _mediaItemCurrent = mediaItem;
            _mediaMetadataCurrent = metadata;
            _trackCurrent = null;

            _imageBackground.animate().setListener(null);
            _imageBackground.animate().cancel();
            setMetadataNavigationEnabled(false);
            _buttonsRating.setInteractionEnabled(false);
            _textReason.isVisible = false;
            _imageReason.isVisible = false;
            _queueOverlay.setCurrentTrack(null);

            setPlaySkipButtonStates(player.hasPreviousMediaItem(), player.hasNextMediaItem(), player.mediaItemCount > 1);
            updateQueueState();
            if (mediaItem == null) {
                _coverArtwork.showFallback();
                _backgroundArtwork.showFallback();
                _buttonsRating.setRatingsFor(null);
                _buttonsRating.visibility = View.INVISIBLE;
                setRatingFrom(null);
                updateMetadata("", DisplayMetadata("", "", null, null));
                return;
            }

            // Resolve the track and artwork together; never read mutable track state from an older request.
            _mediaUpdateJob = fragment.lifecycleScope.launch(Dispatchers.Main) {
                try {
                    val (track, artist, album) = withContext(Dispatchers.IO) {
                        val track = mediaItem.mediaId.toLongOrNull()?.let { StateDatabase.instance.getTrack(it) };
                        val artist = track?.artistId?.let { StateDatabase.instance.getArtist(it) };
                        val album = track?.mediaStoreAlbumId?.let { StateDatabase.instance.getAlbumByMSID(it) };
                        Triple(track, artist, album);
                    };
                    _trackCurrent = track;
                    _buttonsRating.setRatingsFor(track) { _, _, type -> setRatingFrom(type); };
                    _buttonsRating.visibility = if (track != null) View.VISIBLE else View.INVISIBLE;
                    _buttonsRating.setInteractionEnabled(track != null);
                    setRatingFrom(track?.let { DBPlayableType.ofValue(it.scoreLevel) });
                    _queueOverlay.setCurrentTrack(track);

                    val title = track?.name ?: metadata?.title?.toString().orEmpty();
                    val artistName = track?.artistLine?.takeIf { it.isNotEmpty() }
                        ?: metadata?.artist?.toString()?.takeIf { it.isNotEmpty() } ?: "Unknown Artist";
                    val albumName = track?.albumLine?.takeIf { it.isNotEmpty() }
                        ?: metadata?.albumTitle?.toString().orEmpty();
                    updateMetadata(title, DisplayMetadata(artistName, albumName, artist?.score, album?.score));

                    val image = withContext(Dispatchers.IO) { track?.getImage(true); };
                    val metadataArt: Any? = metadata?.artworkUri ?: metadata?.artworkData;
                    val request = image?.getGlideLoad(_imageArt) ?: Glide.with(_imageArt).loadArtwork(metadataArt);
                    val isCurrent = { version == _mediaUpdateVersion && !_isHidden };
                    _backgroundArtwork.load(request.clone().transform(CenterCrop(), BlurTransformation(25, 3)), 512, 512, isCurrent);
                    _coverArtwork.load(request.centerCrop(), _imageArt.width.takeIf { it > 0 } ?: 512,
                        _imageArt.height.takeIf { it > 0 } ?: 512, isCurrent);

                    val reason = StateQueue.instance.getRecommendationReason(player.currentMediaItemIndex);
                    _textReason.isVisible = !reason.isNullOrEmpty();
                    _imageReason.isVisible = !reason.isNullOrEmpty();
                    if (!reason.isNullOrEmpty())
                        _textReason.text = "Reason: " + reason;
                }
                catch (ex: CancellationException) {
                    throw ex;
                }
                catch (ex: Exception) {
                    Logger.e("PlaybackFragment", "Failed to update current track artwork", ex);
                    _coverArtwork.showFallback();
                    _backgroundArtwork.showFallback();
                }
            };
        }

        private fun cancelMediaUpdate() {
            _mediaUpdateVersion++;
            _mediaUpdateJob?.cancel();
            _mediaUpdateJob = null;
            _coverArtwork.cancelPending();
            _backgroundArtwork.cancelPending();
        }

        fun onPlayingChanged(isPlaying: Boolean) {
            _isPlaying = isPlaying;
            fragment.lifecycleScope.launch(Dispatchers.Main) {
                setPlayButtonState(isPlaying);
            }
        }

        private fun updateTitle(title: String) {
            if (title == _pendingTitle)
                return;

            _textTitle.animate().cancel();
            _textTitle.animate().withEndAction(null);
            _pendingTitle = null;
            if (_textTitle.text.toString() == title) {
                if (_textTitle.alpha != 1f)
                    _textTitle.animate().alpha(1f).setDuration(60).start();
                return;
            }
            if (_displayedMetadata == null || !_textTitle.isLaidOut || _isHidden) {
                _textTitle.text = title;
                _textTitle.alpha = 1f;
                return;
            }

            _pendingTitle = title;
            _textTitle.animate().alpha(0f).setDuration(30).withEndAction {
                val pending = _pendingTitle ?: return@withEndAction;
                _pendingTitle = null;
                _textTitle.text = pending;
                _textTitle.animate().alpha(1f).setDuration(60).withEndAction(null).start();
            }.start();
        }

        private fun updateMetadata(title: String, metadata: DisplayMetadata) {
            updateTitle(title);
            if (metadata == _pendingMetadata)
                return;

            for (row in _metadataRows) {
                row.animate().cancel();
                row.animate().withEndAction(null);
            }
            _pendingMetadata = null;
            val displayed = _displayedMetadata;
            if (displayed == null || !_metadataContainer.isLaidOut || _isHidden) {
                applyMetadata(metadata);
                _metadataRows.forEach { it.alpha = 1f; };
                return;
            }

            val changedRows = mutableListOf<View>();
            if (metadata.artist != displayed.artist)
                changedRows.add(_metadataRows[0]);
            if (metadata.album != displayed.album)
                changedRows.add(_metadataRows[1]);

            for (row in _metadataRows) {
                if (row !in changedRows && row.alpha != 1f)
                    row.animate().alpha(1f).setDuration(180).start();
            }
            if (changedRows.isEmpty()) {
                applyMetadata(metadata);
                return;
            }

            _pendingMetadata = metadata;
            setMetadataNavigationEnabled(false);
            for (row in changedRows) {
                val animation = row.animate().alpha(0f).setDuration(120);
                if (row === changedRows.first()) {
                    animation.withEndAction {
                        val pending = _pendingMetadata ?: return@withEndAction;
                        _pendingMetadata = null;
                        applyMetadata(pending);
                        for (changedRow in changedRows)
                            changedRow.animate().alpha(1f).setDuration(180).withEndAction(null).start();
                    };
                }
                animation.start();
            }
        }

        private fun applyMetadata(metadata: DisplayMetadata) {
            if (_textArtist.text.toString() != metadata.artist)
                _textArtist.text = metadata.artist;
            if (_textAlbum.text.toString() != metadata.album)
                _textAlbum.text = metadata.album;
            _imageArtist.isVisible = metadata.artist.isNotEmpty();
            _imageAlbum.isVisible = metadata.album.isNotEmpty();
            _starArtist?.isVisible = metadata.artistRating != null;
            metadata.artistRating?.let { _starArtist?.setRating(it); };
            _starAlbum?.isVisible = metadata.albumRating != null;
            metadata.albumRating?.let { _starAlbum?.setRating(it); };
            _displayedMetadata = metadata;
            setMetadataNavigationEnabled(_trackCurrent != null);
        }

        private fun setMetadataNavigationEnabled(enabled: Boolean) {
            _textArtist.isEnabled = enabled;
            _imageArtist.isEnabled = enabled;
            _textAlbum.isEnabled = enabled;
            _imageAlbum.isEnabled = enabled;
        }

        private fun finishMetadataTransition() {
            _textTitle.animate().cancel();
            _textTitle.animate().withEndAction(null);
            _pendingTitle?.let { _textTitle.text = it; };
            _pendingTitle = null;
            _textTitle.alpha = 1f;
            for (row in _metadataRows) {
                row.animate().cancel();
                row.animate().withEndAction(null);
                row.alpha = 1f;
            }
            _pendingMetadata?.let { applyMetadata(it); };
            _pendingMetadata = null;
        }

        private data class DisplayMetadata(val artist: String, val album: String, val artistRating: Int?, val albumRating: Int?);

        fun setRatingFrom(type: DBPlayableType?) {
            if(type != DBPlayableType.Track && type != null) {
                _textRatingNote.text = "from " + type.name;
            }
            else
                _textRatingNote.text = "";
        }


        fun setRepeatButtonState(repeat: Int) {
            if(repeat == Player.REPEAT_MODE_OFF)
                _buttonRepeat.setImageResource(R.drawable.ic_repeat);
            else if(repeat == Player.REPEAT_MODE_ALL)
                _buttonRepeat.setImageResource(R.drawable.ic_repeat_active);
            else if(repeat == Player.REPEAT_MODE_ONE)
                _buttonRepeat.setImageResource(R.drawable.ic_repeat_one_active);
        }
        fun setShuffleButtonState(shuffling: Boolean) {
            when(StateQueue.instance.queueType) {
                QueueType.Shuffle -> _buttonShuffle.setImageResource(R.drawable.ic_shuffle_active);
                QueueType.SmartShuffle -> _buttonShuffle.setImageResource(R.drawable.ic_imagine_active);
                else -> {
                    _buttonShuffle.setImageResource(
                        if(shuffling)
                            R.drawable.ic_shuffle_active
                        else
                            R.drawable.ic_shuffle
                    )
                }
            }
        }
        fun setPlayButtonState(isPlaying: Boolean) {
            if(isPlaying)
                _buttonPlay.setImageResource(R.drawable.ic_pause);
            else
                _buttonPlay.setImageResource(R.drawable.ic_play);
        }
        fun setPlaySkipButtonStates(prev: Boolean, next: Boolean, isCollection: Boolean = false) {
            if(prev) {
                _buttonLeft.alpha = 1f;
            }
            else {
                _buttonLeft.alpha = 0.3f;
            }
            if(next) {
                _buttonRight.setImageResource(R.drawable.ic_skip_next)
                _buttonRight.alpha = 1f;
            }
            else {
                if(isCollection) {
                    _buttonRight.setImageResource(R.drawable.ic_replay)
                    _buttonRight.alpha = 1f;
                }
                else {
                    _buttonRight.setImageResource(R.drawable.ic_skip_next)
                    _buttonRight.alpha = 0.3f;
                }
            }
        }

        fun updateQueueState() {
            val queue = StateQueue.instance.getQueuePlayable();
            val queueList = StateQueue.instance.getQueue();
            if(queueList.size > 1) {
                val name = if(queue != null) queue.name else "Queue";
                _textQueue.text = name;
                _containerQueue.alpha = 1f;
            }
            else
                _containerQueue.alpha = 0f;
        }

        fun onPlayerAvailable(player: PlayerManager) {
            _viewControls.player = player.player;
            player.subscribeAndInvoke(this, _listener);

            setRepeatButtonState(player.player.repeatMode);
            setShuffleButtonState(player.player.shuffleModeEnabled);

            _viewControls.setProgressUpdateListener({ position: Long, bufferedPosition: Long ->
                _timeBar.setDuration(player.player.duration);
                _timeBar.setPosition(position);
                _timeBar.setBufferedPosition(bufferedPosition);
            });
            _timeBar.addListener(object : TimeBar.OnScrubListener {
                override fun onScrubStart(timeBar: TimeBar, position: Long) {
                    player.player.seekTo(position);
                }

                override fun onScrubMove(timeBar: TimeBar, position: Long) {
                    player.player.seekTo(position);
                }

                override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                    player.player.seekTo(position);
                }
            })
        }

        fun onShown(parameter: Any? = null) {
            _isHidden = false;
            if(parameter is IPlayable) {
                val player = fragment?._player?.player;
                if(player != null) {
                    player.shuffleModeEnabled = false;
                    setShuffleButtonState(player.shuffleModeEnabled);
                }
                StateQueue.instance.setQueue(context, parameter, {
                    if(it.size == 0) {
                        fragment.lifecycleScope.launch(Dispatchers.Main) {
                            fragment.closeSegment();
                            UIDialogs.appToast("No tracks in this collection");

                        }
                    }
                    fragment.lifecycleScope.launch(Dispatchers.Main) {
                        setShuffleButtonState(player?.shuffleModeEnabled ?: return@launch);
                    }
                });
            }
            if(parameter is IPlayableWithPlaySettings) {
                if(parameter.playSettings.shuffle) {
                    val player = fragment?._player?.player;
                    if(player != null) {
                        player.shuffleModeEnabled = true;
                        setShuffleButtonState(player.shuffleModeEnabled);
                    }
                }
                StateQueue.instance.setQueue(context, parameter.playable, {
                    if(it.size == 0) {
                        fragment.lifecycleScope.launch(Dispatchers.Main) {
                            fragment.closeSegment();
                            UIDialogs.appToast("No tracks in this collection");

                        }
                    }
                    fragment.lifecycleScope.launch(Dispatchers.Main) {
                        val player = fragment._player?.player;
                        setShuffleButtonState(player?.shuffleModeEnabled ?: return@launch);
                    }
                }, parameter.playSettings.index);
            }
            if(parameter == null) {
                val manager = fragment._player ?: return;
                val player = manager.player;
                val mediaItem = manager.lastMediaItem ?: player.currentMediaItem;
                updateCurrentMedia(player, mediaItem, mediaItem?.mediaMetadata);
                _listener.onMediaMetadataChanged(player, player.mediaMetadata);
            }
        }

        fun onHide() {
            _isHidden = true;
            cancelMediaUpdate();
            _coverArtwork.finishTransition();
            _backgroundArtwork.finishTransition();
            finishMetadataTransition();
        }

        fun cleanup(){
            _isHidden = true;
            cancelMediaUpdate();
            _coverArtwork.clear();
            _backgroundArtwork.clear();
            finishMetadataTransition();
            PlaybackEqualizer.controller.onStateChanged.remove(this)
            fragment._player?.unsubscribe(this);
        }

        private fun setEqualizerButtonState(state: EqualizerState) {
            val active = state.enabled && state.status == EqualizerStatus.READY
            _buttonOptions.isSelected = active
            _buttonOptions.setColorFilter(context.getColor(if (active) R.color.equalizer_accent else R.color.white))
            ViewCompat.setStateDescription(_buttonOptions,
                context.getString(if (active) R.string.equalizer_active else R.string.equalizer_inactive))
        }

    }
    private class ArtworkTransition(private val view: ImageView, private val fallback: Drawable?, private val opacity: Float? = null, private val heightScale: Float? = null) {
        private val glide = Glide.with(view);
        private var currentTarget: CustomTarget<Drawable>? = null;
        private var previousTarget: CustomTarget<Drawable>? = null;
        private var pendingTarget: CustomTarget<Drawable>? = null;
        private var currentDrawable: Drawable? = fallback;
        private val finish = Runnable { finishTransition(); };

        init {
            view.setImageDrawable(fallback);
            if (opacity != null)
                view.alpha = if (fallback != null) opacity else 0f;
        }

        fun load(request: RequestBuilder<Drawable>, width: Int, height: Int, isCurrent: () -> Boolean) {
            cancelPending();
            val target = object : CustomTarget<Drawable>(width, height) {
                override fun onResourceReady(resource: Drawable, transition: Transition<in Drawable>?) {
                    if (!isCurrent())
                        return;

                    pendingTarget = null;
                    show(resource, this);
                }

                override fun onLoadFailed(errorDrawable: Drawable?) {
                    if (isCurrent())
                        show(fallback, null);
                }

                override fun onLoadCleared(placeholder: Drawable?) {
                    if (currentTarget === this || previousTarget === this) {
                        view.removeCallbacks(finish);
                        view.setImageDrawable(fallback);
                        currentDrawable = fallback;
                    }
                    if (currentTarget === this)
                        currentTarget = null;
                    if (previousTarget === this)
                        previousTarget = null;
                }
            };
            pendingTarget = target;
            request.into(target);
        }

        fun showFallback() {
            cancelPending();
            show(fallback, null);
        }

        fun cancelPending() {
            val target = pendingTarget;
            pendingTarget = null;
            if (target != null)
                glide.clear(target);
        }

        fun finishTransition() {
            view.removeCallbacks(finish);
            view.setImageDrawable(currentDrawable);
            if (opacity != null)
                view.alpha = if (currentDrawable != null) opacity else 0f;

            val target = previousTarget;
            previousTarget = null;
            if (target != null)
                glide.clear(target);
        }

        fun clear() {
            cancelPending();
            finishTransition();
            val target = currentTarget;
            currentTarget = null;
            currentDrawable = fallback;
            view.setImageDrawable(fallback);
            if (opacity != null)
                view.alpha = if (fallback != null) opacity else 0f;
            if (target != null)
                glide.clear(target);
        }

        private fun show(resource: Drawable?, target: CustomTarget<Drawable>?) {
            val displayed = currentDrawable;
            val sameBitmap = displayed is BitmapDrawable && resource is BitmapDrawable &&
                displayed.bitmap === resource.bitmap;
            if (displayed === resource || sameBitmap) {
                val previous = currentTarget;
                currentTarget = target;
                currentDrawable = resource;
                if (previous != null)
                    glide.clear(previous);
                return;
            }

            finishTransition();
            val previousDrawable = currentDrawable;
            previousTarget = currentTarget;
            currentTarget = target;
            currentDrawable = resource;
            if (heightScale != null)
                view.scaleY = heightScale;
            if (opacity != null)
                view.alpha = opacity;

            // Both Glide targets stay alive until the fade stops drawing the outgoing image.
            val transition = TransitionDrawable(arrayOf(
                previousDrawable ?: ColorDrawable(Color.TRANSPARENT),
                resource ?: ColorDrawable(Color.TRANSPARENT)
            ));
            transition.isCrossFadeEnabled = resource == null;
            view.setImageDrawable(transition);
            transition.startTransition(350);
            view.postDelayed(finish, 350);
        }
    }

}

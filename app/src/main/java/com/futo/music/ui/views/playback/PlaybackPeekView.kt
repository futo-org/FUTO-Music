package com.futo.music.ui.views.playback

import com.futo.music.seekToNextOrStart
import com.futo.music.images.loadArtwork
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.graphics.Rect
import kotlin.math.abs
import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.bumptech.glide.Glide
import com.bumptech.glide.RequestManager
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.futo.music.R
import com.futo.music.constructs.Event0
import com.futo.music.constructs.Event1
import com.futo.music.logging.Logger
import com.futo.music.logic.PlayerManager
import com.futo.music.states.StateDatabase
import com.futo.music.states.StateQueue
import com.futo.music.ui.views.progress.ProgressBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlaybackPeekView: ConstraintLayout {
    private val _root: ConstraintLayout;

    private val _imageArt: ImageView;
    private val _textTitle: TextView;
    private val _textArtist: TextView;
    private val _buttonPlay: ImageButton;
    private val _buttonNext: ImageButton;
    private val _buttonClose: ImageButton;

    private val _progress: ProgressBar;

    private var _player: PlayerManager? = null;
    private val _imageRequests: RequestManager;
    private var _mediaItemCurrent: MediaItem? = null;
    private var _mediaMetadataCurrent: MediaMetadata? = null;
    private var _mediaUpdateJob: Job? = null;
    private var _mediaUpdateVersion = 0L;

    private var expandDown: MotionEvent? = null;
    private var expandDragging = false;
    private var expandHorizontal = false;
    private val expandSlop = ViewConfiguration.get(context).scaledTouchSlop;

    var onExpandDrag: ((MotionEvent) -> Unit)? = null;

    val onClick = Event0()


    constructor(context: Context, attrs: AttributeSet? = null): super(context, attrs) {
        inflate(context, R.layout.view_playback_peek, this);
        _root = findViewById<ConstraintLayout>(R.id.root);

        _imageArt = findViewById(R.id.image_art);
        _imageRequests = Glide.with(_imageArt);
        _textTitle = findViewById(R.id.text_title);
        _textArtist = findViewById(R.id.text_artist);
        _buttonPlay = findViewById(R.id.button_play);
        _buttonNext = findViewById(R.id.button_next);
        _buttonClose = findViewById(R.id.button_close);

        _progress = findViewById(R.id.progress_player);
        _progress.activeColor = Color.argb(68, 255, 255, 255);
        _progress.inactiveColor = Color.argb(10, 255, 255, 255);

        _textTitle.isSelected = true;

        setOnClickListener {
            onClick.emit();
        }

        _buttonPlay.setOnClickListener {
            _player?.let {
                if(it.isPlaybackRequested)
                    it?.player?.pause();
                else
                    it.play();
            }
        }
        _buttonNext.setOnClickListener {
            _player?.player?.seekToNextOrStart();
        }
        _buttonClose.setOnClickListener {
            _player?.player?.stop();
            StateQueue.instance.clearQueue();
            clearCurrentMedia();
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetExpandGesture();
                val controls = Rect();
                findViewById<android.view.View>(R.id.container_buttons).getGlobalVisibleRect(controls);
                if (onExpandDrag != null && !controls.contains(event.rawX.toInt(), event.rawY.toInt()))
                    expandDown = MotionEvent.obtain(event);
            }
            MotionEvent.ACTION_MOVE -> if (startExpandDrag(event)) return true;
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> resetExpandGesture();
        }
        return super.onInterceptTouchEvent(event);
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE && !expandDragging) startExpandDrag(event);
        if (!expandDragging) return super.onTouchEvent(event);
        onExpandDrag?.invoke(event);
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN)
            resetExpandGesture();
        return true;
    }

    private fun startExpandDrag(event: MotionEvent): Boolean {
        val down = expandDown ?: return false;
        val dx = event.rawX - down.rawX;
        val dy = event.rawY - down.rawY;
        if (abs(dx) > expandSlop && abs(dx) > abs(dy)) expandHorizontal = true;
        if (!expandHorizontal && dy < -expandSlop && abs(dy) > abs(dx) * 1.3f) {
            expandDragging = true;
            parent?.requestDisallowInterceptTouchEvent(true);
            onExpandDrag?.invoke(down);
            return true;
        }
        return false;
    }

    private fun resetExpandGesture() {
        expandDown?.recycle();
        expandDown = null;
        expandDragging = false;
        expandHorizontal = false;
    }

    fun setPlayer(player: PlayerManager) {
        _player?.unsubscribe(this);
        cancelMediaUpdate();
        _player = player;
        if (isAttachedToWindow)
            bindPlayer();
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow();
        bindPlayer();
    }

    override fun onDetachedFromWindow() {
        resetExpandGesture();
        _player?.unsubscribe(this);
        cancelMediaUpdate();
        super.onDetachedFromWindow();
    }

    private fun bindPlayer() {
        val manager = _player ?: return;
        val listener = object: PlayerManager.Listener {
            override fun onPlayingChanged(isPlaying: Boolean) {
                if (!isCurrentManager(manager)) return;
                _buttonPlay.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play);
            }

            @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
            override fun onMediaMetadataChanged(player: Player, mediaMetadata: MediaMetadata?) {
                if (!isCurrentManager(manager) || mediaMetadata == null) return;
                val item = _mediaItemCurrent ?: return;
                if (StateQueue.instance.restoreMediaItem(player.currentMediaItem)?.mediaId != item.mediaId) return;
                val metadata = item.mediaMetadata.buildUpon().populate(mediaMetadata).apply {
                    if (mediaMetadata.artworkData != null && mediaMetadata.artworkUri == null)
                        setArtworkUri(null);
                }.build();
                if (metadata != _mediaMetadataCurrent)
                    updateCurrentMedia(player, item, metadata);
            }

            override fun onMediaItemChanged(player: Player, mediaItem: MediaItem?, reason: Int) {
                if (isCurrentManager(manager))
                    updateCurrentMedia(player, mediaItem, mediaItem?.mediaMetadata);
            }

            override fun onMediaClose() {
                if (isCurrentManager(manager))
                    clearCurrentMedia();
            }

            override fun onProgressChanged(progressMs: Long, contentLengthMs: Long) {
                if (!isCurrentManager(manager)) return;
                _progress.progress = if (contentLengthMs > 0) progressMs.toFloat() / contentLengthMs else 0f;
            }
        };
        manager.subscribe(this, listener);
        val player = manager.player;
        listener.onPlayingChanged(manager.isPlaybackRequested);
        if (player.playbackState == Player.STATE_ENDED) {
            clearCurrentMedia();
            return;
        }
        val item = StateQueue.instance.restoreMediaItem(player.currentMediaItem);
        updateCurrentMedia(player, item, item?.mediaMetadata);
        listener.onMediaMetadataChanged(player, player.mediaMetadata);
        listener.onProgressChanged(player.currentPosition, player.contentDuration);
    }

    private fun updateCurrentMedia(player: Player, mediaItem: MediaItem?, metadata: MediaMetadata?) {
        if (mediaItem == null) {
            clearCurrentMedia();
            return;
        }
        cancelMediaUpdate();
        val version = _mediaUpdateVersion;
        _mediaItemCurrent = mediaItem;
        _mediaMetadataCurrent = metadata;
        _imageArt.setImageResource(R.drawable.unknown_music);
        setTrackInfo(metadata?.title?.toString() ?: "", metadata?.artist?.toString(), player.hasNextMediaItem());
        _mediaUpdateJob = findViewTreeLifecycleOwner()?.lifecycleScope?.launch {
            try {
                val track = withContext(Dispatchers.IO) {
                    mediaItem.mediaId.toLongOrNull()?.let { StateDatabase.instance.getTrack(it) };
                };
                if (!isCurrentUpdate(version, player)) return@launch;
                if (track != null)
                    setTrackInfo(track.name, track.artistLine, player.hasNextMediaItem());
                val image = withContext(Dispatchers.IO) { track?.getImage(true); };
                if (!isCurrentUpdate(version, player)) return@launch;
                val metadataArt: Any? = metadata?.artworkUri ?: metadata?.artworkData;
                (image?.getGlideLoad(_imageArt) ?: _imageRequests.loadArtwork(metadataArt))
                    .placeholder(R.drawable.unknown_music)
                    .fallback(R.drawable.unknown_music)
                    .error(R.drawable.unknown_music)
                    .transition(DrawableTransitionOptions.withCrossFade())
                    .into(_imageArt);
            }
            catch (ex: CancellationException) {
                throw ex;
            }
            catch (ex: Exception) {
                Logger.w("PlaybackPeek", "Failed to update current track artwork: ${ex.message}");
            }
        };
    }

    private fun setTrackInfo(name: String, artist: String?, hasNext: Boolean) {
        _buttonNext.alpha = if (hasNext) 1f else 0.3f;
        _textTitle.text = name;
        _textArtist.text = artist ?: "";
        _textArtist.isVisible = !artist.isNullOrBlank();
        visibility = VISIBLE;
    }

    private fun isCurrentManager(manager: PlayerManager): Boolean = isAttachedToWindow && _player === manager;

    private fun isCurrentUpdate(version: Long, player: Player): Boolean =
        version == _mediaUpdateVersion && isAttachedToWindow && _player?.player === player;

    private fun cancelMediaUpdate() {
        _mediaUpdateVersion++;
        _mediaUpdateJob?.cancel();
        _mediaUpdateJob = null;
        _imageRequests.clear(_imageArt);
    }

    private fun clearCurrentMedia() {
        cancelMediaUpdate();
        _mediaItemCurrent = null;
        _mediaMetadataCurrent = null;
        _imageArt.setImageResource(R.drawable.unknown_music);
        _textTitle.text = "";
        _textArtist.text = "";
        _textArtist.isVisible = false;
        _progress.progress = 0f;
        visibility = GONE;
    }

    companion object {
        var isVisible: Boolean = false
                private set;

        val onVisibileChanged = Event1<Boolean>();
    }
}

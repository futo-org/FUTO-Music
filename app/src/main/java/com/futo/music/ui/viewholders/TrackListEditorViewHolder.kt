package com.futo.music.ui.viewholders

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView.ViewHolder
import com.futo.music.R
import com.futo.music.constructs.Event1
import com.futo.music.models.playable.IPlayable
import com.futo.music.models.playable.Track
import com.futo.music.models.playable.IPlayableTrack
import com.futo.music.ui.views.images.PlayableThumbnailLoader
import com.futo.music.storage.db.DBTrack
import com.futo.music.states.StateDatabase

class TrackListEditorViewHolder : ViewHolder {
    private val _root: ConstraintLayout;
    private val _imageDragDrop: ImageButton
    private val _imageThumbnail: ImageView;
    private val thumbnailLoader: PlayableThumbnailLoader;
    private val _textName: TextView;
    private val _textMetadata: TextView;

    private val _buttonDelete: ImageButton;
    private val _buttonMore: ImageButton;

    var track: IPlayableTrack? = null
        private set;

    private val currentIndicator: View?;

    val onClick = Event1<IPlayableTrack>();
    val onRemove = Event1<IPlayableTrack>();
    val onOptions = Event1<IPlayableTrack>();

    @SuppressLint("ClickableViewAccessibility")
    constructor(view: View, touchHelper: ItemTouchHelper? = null) : super(view) {
        _root = view.findViewById(R.id.root);

        _textName = view.findViewById(R.id.text_name);
        _textMetadata = view.findViewById(R.id.text_metadata);
        _imageThumbnail = view.findViewById(R.id.image_thumbnail);
        thumbnailLoader = PlayableThumbnailLoader(_imageThumbnail);
        _imageDragDrop = view.findViewById(R.id.image_drag_drop);
        _buttonDelete = view.findViewById(R.id.button_delete);
        _buttonMore = view.findViewById(R.id.button_more);

        currentIndicator = view.findViewById(R.id.queue_current_indicator);

        _imageDragDrop.setOnTouchListener { _, event ->
            if (touchHelper != null && event.action == MotionEvent.ACTION_DOWN) {
                touchHelper.startDrag(this);
            }
            false
        };

        _root.setOnClickListener {
            val v = track ?: return@setOnClickListener;
            onClick.emit(v);
        };

        _buttonDelete?.setOnClickListener {
            val v = track ?: return@setOnClickListener;
            onRemove.emit(v);
        };
        _buttonMore?.setOnClickListener {
            val v = track ?: return@setOnClickListener;
            onOptions.emit(v);
        }

    }

    fun bind(t: IPlayableTrack, canEdit: Boolean, thumbnailVisible: Boolean = false, selected: Boolean = false) {
        track = t;
        _textName.text = (t as? IPlayable)?.name ?: _root.context.getString(R.string.queue_unknown_song);
        _textMetadata.text = when (t) {
            is DBTrack -> t.artistLine?.takeIf { it.isNotBlank() } ?: t.author;
            is Track -> t.artist?.name ?: "";
            else -> "";
        };
        _textMetadata.visibility = if (_textMetadata.text.isNotBlank()) View.VISIBLE else View.GONE;
        _buttonDelete.visibility = if (canEdit) View.VISIBLE else View.GONE;
        _buttonMore.visibility = if (t is DBTrack) View.VISIBLE else View.GONE;
        _imageDragDrop.visibility = if (canEdit) View.VISIBLE else View.GONE;
        _imageThumbnail.visibility = if (thumbnailVisible) View.VISIBLE else View.GONE;
        if (thumbnailVisible && t is IPlayable) {
            val artwork = if (currentIndicator != null && t is DBTrack) object : IPlayable by t {
                override fun getImage() = t.getImage()?.takeUnless { it.isEmpty || it.resId == R.drawable.ic_image_broken }
                    ?: StateDatabase.instance.getTrackAlbums(t.id).firstNotNullOfOrNull { it.getImage()?.takeUnless { image -> image.isEmpty } };
            } else t;
            thumbnailLoader.load(artwork, R.drawable.unknown_music);
        } else {
            thumbnailLoader.clear();
            _imageThumbnail.setImageResource(R.drawable.unknown_music);
        }
        setSelected(selected);
    }

    fun setSelected(selected: Boolean) {
        if (currentIndicator != null) {
            _root.isSelected = selected;
            currentIndicator.visibility = if (selected) View.VISIBLE else View.INVISIBLE;
            return;
        }
        if(selected)
            _root.setBackgroundColor(android.graphics.Color.argb(0.1f, 1f, 1f, 1f));
        else
            _root.setBackgroundColor(android.graphics.Color.TRANSPARENT);
    }
}
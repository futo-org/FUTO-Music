package com.futo.music.ui.viewholders

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.futo.music.R
import com.futo.music.constructs.Event1
import com.futo.music.models.playable.IPlayableTrack
import com.futo.music.storage.db.DBTrack
import kotlin.let

class TrackListEditorAdapter : RecyclerView.Adapter<TrackListEditorViewHolder> {
    private var _allTracks: ArrayList<IPlayableTrack> = arrayListOf();
    private var _tracks: ArrayList<IPlayableTrack>? = null;
    private val _touchHelper: ItemTouchHelper;

    val onClick = Event1<IPlayableTrack>();
    val onRemove = Event1<IPlayableTrack>();
    val onOptions = Event1<IPlayableTrack>();
    val onClickIndex = Event1<Int>();
    val onRemoveIndex = Event1<Int>();
    var currentIndex: Int? = null;
    var queueStyle = false;

    var canEdit = false
        private set;

    var isThumbnailsVisible: Boolean = false
        private set;

    private var _trackCurrent: IPlayableTrack? = null;
    private val _trackCurrentChanged: Event1<IPlayableTrack?>;

    constructor(touchHelper: ItemTouchHelper, trackChanged: Event1<IPlayableTrack?>, trackCurrent: IPlayableTrack? = null) : super() {
        _touchHelper = touchHelper;
        _trackCurrentChanged = trackChanged;
        _trackCurrent = trackCurrent;
        trackChanged.subscribe {
            _trackCurrent = it;
            notifyItemRangeChanged(0, itemCount, "selection");
        }
    }

    override fun getItemCount() = _tracks?.size ?: 0;

    override fun getItemViewType(position: Int): Int = if (queueStyle) 1 else 0;

    override fun onCreateViewHolder(viewGroup: ViewGroup, viewType: Int): TrackListEditorViewHolder {
        val view = LayoutInflater.from(viewGroup.context).inflate(if (viewType == 1) R.layout.list_queue_track else R.layout.list_track_editable, viewGroup, false);
        val holder = TrackListEditorViewHolder(view, _touchHelper);

        holder.onRemove.subscribe { v ->
            val position = holder.bindingAdapterPosition;
            if (position != RecyclerView.NO_POSITION) {
                onRemoveIndex.emit(if (_tracks === _allTracks) position else _allTracks.indexOf(v));
                onRemove.emit(v);
            }
        };
        holder.onOptions.subscribe { v -> onOptions.emit(v); };
        holder.onClick.subscribe { v ->
            val position = holder.bindingAdapterPosition;
            if (position != RecyclerView.NO_POSITION) { onClickIndex.emit(position); onClick.emit(v); };
        };

        return holder;
    }

    override fun onBindViewHolder(viewHolder: TrackListEditorViewHolder, position: Int) {
        val tracks = _tracks ?: return;
        viewHolder.bind(tracks[position], canEdit, isThumbnailsVisible, isSelected(position));
    }

    override fun onBindViewHolder(holder: TrackListEditorViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty()) holder.setSelected(isSelected(position));
        else onBindViewHolder(holder, position);
    }

    private fun isSelected(position: Int): Boolean = currentIndex?.let { it == position }
        ?: (_trackCurrent != null && _tracks?.getOrNull(position)?.getItemId() == _trackCurrent?.getItemId());

    fun setCanEdit(canEdit: Boolean, notify: Boolean = false) {
        this.canEdit = canEdit;
        if (notify) {
            _tracks?.let { notifyItemRangeChanged(0, it.size); };
        }
    }

    fun setThumbnailsVisible(visible: Boolean, notify: Boolean = false) {
        this.isThumbnailsVisible = visible;
        if (notify) {
            _tracks?.let { notifyItemRangeChanged(0, it.size); };
        }
    }

    fun setFilter(str: String) {
        val query = str.trim().lowercase()

        _tracks = if (query.isEmpty())
            _allTracks
        else
            ArrayList(_allTracks.filter { track -> if(track is DBTrack) (track.name.lowercase().contains(query) || (track.artistLine?.lowercase()?.contains(query) ?: false)) else false })

        notifyDataSetChanged()
    }
    fun setTracks(tracks: ArrayList<IPlayableTrack>, canEdit: Boolean) {
        _allTracks = tracks;
        _tracks = tracks;
        setCanEdit(canEdit, false);
        notifyDataSetChanged();
    }
}

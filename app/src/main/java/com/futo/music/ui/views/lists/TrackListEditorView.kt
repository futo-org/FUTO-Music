package com.futo.music.ui.views.lists

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.futo.music.constructs.Event1
import com.futo.music.constructs.Event2
import com.futo.music.models.playable.IPlayableTrack
import com.futo.music.ui.adapters.ItemMoveCallback
import com.futo.music.ui.viewholders.TrackListEditorAdapter
import java.util.*
import kotlin.collections.toList
import kotlin.ranges.downTo
import kotlin.ranges.until

class TrackListEditorView : FrameLayout {
    private var _trackCurrent: IPlayableTrack? = null;
    private val _trackCurrentChanged = Event1<IPlayableTrack?>();

    private val _tracks : ArrayList<IPlayableTrack> = ArrayList();

    private var _adapterTracks: TrackListEditorAdapter? = null;

    val recycler: RecyclerView;

    val onTrackMoved = Event2<Int, Int>();
    val onTrackIndexClicked = Event1<Int>();
    val onTrackIndexRemoved = Event1<Int>();
    val onTrackOrderChanged = Event1<List<IPlayableTrack>>()
    val onTrackRemoved = Event1<IPlayableTrack>();
    val onTrackOptions = Event1<IPlayableTrack>();
    val onTrackClicked = Event1<IPlayableTrack>();
    val isEmpty get() = _tracks.isEmpty();
    val itemMoveCallback: ItemMoveCallback

    constructor(context: Context, attrs: AttributeSet? = null) : super(context, attrs) {
        val recyclerPlaylist = RecyclerView(context, attrs);
        recycler = recyclerPlaylist;
        recyclerPlaylist.isSaveEnabled = false;

        recyclerPlaylist.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        addView(recyclerPlaylist);

        itemMoveCallback = ItemMoveCallback();
        val touchHelper = ItemTouchHelper(itemMoveCallback);
        val adapterVideos = TrackListEditorAdapter(touchHelper, _trackCurrentChanged, _trackCurrent);
        recyclerPlaylist.adapter = adapterVideos;
        recyclerPlaylist.layoutManager = LinearLayoutManager(context);
        touchHelper.attachToRecyclerView(recyclerPlaylist);

        itemMoveCallback.onRowMoved.subscribe { fromPosition, toPosition ->
            synchronized(_tracks) {
                if (fromPosition < toPosition) {
                    for (i in fromPosition until toPosition)
                        Collections.swap(_tracks, i, i + 1)
                } else {
                    for (i in fromPosition downTo toPosition + 1)
                        Collections.swap(_tracks, i, i - 1)
                }
                //onTrackOrderChanged.emit(_tracks.toList());
                adapterVideos.notifyItemMoved(fromPosition, toPosition);
            }
        };
        itemMoveCallback.onRowClear.subscribe { holder, from, to ->
            if(from != null && to != null && from != to) {
                onTrackMoved.emit(from, to);
                onTrackOrderChanged.emit(_tracks.toList());
            }
        }

        adapterVideos.onOptions.subscribe { v ->
            onTrackOptions?.emit(v);
        }
        adapterVideos.onRemoveIndex.subscribe { index ->
            synchronized(_tracks) {
                if (index in _tracks.indices) {
                    val removed = _tracks.removeAt(index);
                    adapterVideos.notifyItemRemoved(index);
                    onTrackIndexRemoved.emit(index);
                    onTrackRemoved.emit(removed);
                }
            }
        };
        adapterVideos.onClick.subscribe(onTrackClicked::emit);
        adapterVideos.onClickIndex.subscribe(onTrackIndexClicked::emit);

        _adapterTracks = adapterVideos;
    }

    fun setQueueStyle() {
        _adapterTracks?.queueStyle = true;
        setThumbnailsVisible(true);
        _adapterTracks?.notifyDataSetChanged();
    }

    fun getTracks(): List<IPlayableTrack> = synchronized(_tracks) { _tracks.toList(); };

    fun setThumbnailsVisible(visible: Boolean) {
        _adapterTracks?.setThumbnailsVisible(visible)
    }
    fun setEditable(editable: Boolean) {
        itemMoveCallback.canEdit = editable;
        _adapterTracks?.setCanEdit(editable, _adapterTracks?.canEdit != editable);
    }

    fun setFilter(str: String) {
        _adapterTracks?.setFilter(str);
    }

    fun setCurrentTrack(track: IPlayableTrack?, index: Int? = null) {
        _adapterTracks?.currentIndex = index;
        _trackCurrent = track;
        _trackCurrentChanged.emit(track);
    }

    fun setTracks(tracks: List<IPlayableTrack>?, canEdit: Boolean) {
        synchronized(_tracks) {
            _tracks.clear();
            _tracks.addAll(tracks ?: listOf());
            itemMoveCallback.canEdit = canEdit
            _adapterTracks?.setTracks(_tracks, canEdit);
        }
    }

    fun addTracks(tracks: List<IPlayableTrack>) {
        synchronized(_tracks) {
            val index = _tracks.size;
            _tracks.addAll(tracks);
            _adapterTracks?.notifyItemRangeInserted(index, tracks.size);
        }
    }
}
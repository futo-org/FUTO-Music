package com.futo.music.ui.views.playback

import android.content.Context
import android.util.AttributeSet
import android.widget.ImageButton
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.futo.music.R
import com.futo.music.UIDialogs
import com.futo.music.constructs.Event0
import com.futo.music.constructs.Event1
import com.futo.music.constructs.Event2
import com.futo.music.fragments.main.HomeFragment
import com.futo.music.models.playable.IPlayable
import com.futo.music.models.playable.IPlayableTrack
import com.futo.music.states.StateApp
import com.futo.music.states.StateQueue
import com.futo.music.storage.db.DBTrack
import com.futo.music.toHumanTime
import com.futo.music.ui.views.lists.TrackListEditorView

class QueueOverlay(context: Context, attrs: AttributeSet? = null) : ConstraintLayout(context, attrs) {
    private val title: TextView;
    private val summary: TextView;
    private val position: TextView;
    private val empty: TextView;
    private val note: TextView;
    private val save: ImageButton;
    private val editor: TrackListEditorView;
    private var tracks: List<IPlayableTrack> = emptyList();
    private var saving = false;

    val onTrackClicked = Event1<Int>();
    val onTrackRemoved = Event1<Int>();
    val onTrackMoved = Event2<Int, Int>();
    val onClose = Event0();

    init {
        inflate(context, R.layout.view_queue, this);
        title = findViewById(R.id.text_title);
        summary = findViewById(R.id.queue_summary);
        position = findViewById(R.id.queue_position);
        empty = findViewById(R.id.queue_empty);
        note = findViewById(R.id.queue_save_note);
        save = findViewById(R.id.button_save_queue);
        editor = findViewById(R.id.track_editor);
        editor.setQueueStyle();
        findViewById<ImageButton>(R.id.button_close).setOnClickListener { onClose.emit(); };
        save.setOnClickListener { savePlaylist(); };
        editor.onTrackIndexClicked.subscribe(onTrackClicked::emit);
        editor.itemMoveCallback.onRowMoved.subscribe { _, _ -> setCurrentTrack(StateQueue.instance.getCurrentTrack()); };
        editor.onTrackIndexRemoved.subscribe {
            tracks = editor.getTracks();
            updateSummary();
            onTrackRemoved.emit(it);
        };
        editor.onTrackMoved.subscribe { from, to ->
            tracks = editor.getTracks();
            onTrackMoved.emit(from, to);
            setCurrentTrack(StateQueue.instance.getCurrentTrack());
        };
        editor.onTrackOptions.subscribe { if (it is DBTrack) UIDialogs.overlayPlayable(it); };
        updateSummary();
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow();
        StateQueue.instance.onQueueChanged.subscribe(this) {
            post {
                if (isAttachedToWindow && isShown)
                    setPlayable(StateQueue.instance.getQueuePlayable(), StateQueue.instance.getQueue());
            };
        };
    }

    override fun onDetachedFromWindow() {
        StateQueue.instance.onQueueChanged.remove(this);
        super.onDetachedFromWindow();
    }

    fun setPlayable(item: IPlayable?, tracks: List<IPlayableTrack>) {
        title.text = item?.name ?: "";
        title.isVisible = title.text.isNotBlank();
        if (this.tracks != tracks) {
            this.tracks = tracks.toList();
            editor.setTracks(tracks, true);
        }
        updateSummary();
        setCurrentTrack(StateQueue.instance.getCurrentTrack());
    }

    fun setCurrentTrack(track: IPlayableTrack?) {
        var index = StateQueue.instance.getCurrentIndex()?.takeIf { tracks == StateQueue.instance.getQueue() };
        val from = editor.itemMoveCallback.fromPos;
        val to = editor.itemMoveCallback.toPos;
        if (index != null && from != null && to != null) {
            index = when {
                index == from -> to;
                from < to && index in (from + 1)..to -> index - 1;
                to < from && index in to until from -> index + 1;
                else -> index;
            };
        }
        editor.setCurrentTrack(track, index);
        position.text = if (index != null) context.getString(R.string.queue_position, index + 1, tracks.size) else "";
        position.isVisible = index != null;
    }

    private fun updateSummary() {
        val count = resources.getQuantityString(R.plurals.playable_track_count, tracks.size, tracks.size);
        val duration = tracks.filterIsInstance<DBTrack>().sumOf { it.duration.coerceAtLeast(0).toLong() };
        summary.text = if (duration > 0) context.getString(R.string.queue_summary_duration, count, duration.toHumanTime(false)) else count;
        empty.isVisible = tracks.isEmpty();
        editor.isVisible = tracks.isNotEmpty();
        val supported = tracks.all { it is DBTrack && it.id > 0 };
        save.isEnabled = !saving && tracks.isNotEmpty() && supported;
        save.alpha = if (save.isEnabled) 1f else 0.45f;
        val repeated = tracks.filterIsInstance<DBTrack>().distinctBy { it.id }.size < tracks.size;
        note.text = when {
            !supported -> context.getString(R.string.queue_save_library_only);
            repeated -> context.getString(R.string.queue_save_repeated);
            else -> "";
        };
        note.isVisible = note.text.isNotEmpty();
    }

    private fun savePlaylist() {
        val scope = findViewTreeLifecycleOwner()?.lifecycleScope ?: return;
        val currentTracks = editor.getTracks();
        if (saving || currentTracks.isEmpty() || currentTracks.any { it !is DBTrack || it.id <= 0 }) return;
        val snapshot = currentTracks.filterIsInstance<DBTrack>().distinctBy { it.id };
        saving = true;
        updateSummary();
        UIDialogs.showCreatePlaylistDialog(context, scope, snapshot) { id ->
            saving = false;
            if (isAttachedToWindow) updateSummary();
            if (id != null) {
                StateApp.instance.activity()?.getFragment<HomeFragment>()?.clearPlaylistsCache();
                UIDialogs.appToast(context.getString(R.string.queue_saved));
            }
        };
    }
}

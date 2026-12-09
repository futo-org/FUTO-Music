package com.futo.music

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Animatable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.method.ScrollingMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.addTextChangedListener
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import com.futo.music.extensions.assume
import com.futo.music.logging.Logger
import com.futo.music.models.playable.IPlayable
import com.futo.music.states.DBPlayableType
import com.futo.music.states.StateApp
import com.futo.music.states.StateDatabase
import com.futo.music.storage.db.DBAlbum
import com.futo.music.storage.db.DBArtist
import com.futo.music.storage.db.DBPlaylist
import com.futo.music.storage.db.DBSetShuffleCombined
import com.futo.music.storage.db.DBTrack
import com.futo.music.ui.adapters.AnyInsertedAdapterView.Companion.asAnyWithViews
import com.futo.music.ui.buttons.PillButton
import com.futo.music.ui.buttons.StandardButton
import com.futo.music.ui.dialogs.ChangelogDialog
import com.futo.music.ui.dialogs.ProgressDialog
import com.futo.music.ui.viewholders.ListPlaylistToggleViewHolder
import com.futo.music.ui.viewholders.ListPlaylistViewHolder
import com.futo.music.ui.views.LoaderView
import com.futo.music.ui.views.SheetBar
import com.futo.music.ui.views.containers.PlaylistsToggleView
import com.futo.music.ui.views.containers.SettingsToggleView
import com.futo.music.ui.views.containers.TextInputForm
import com.futo.music.ui.views.playback.PlayableOptionsView
import com.futo.music.ui.views.toasts.ToastView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.collections.map
import kotlin.collections.toList
import kotlin.let

class UIDialogs {
    companion object {
        private val TAG = "Dialogs"

        private val _openDialogs = arrayListOf<AlertDialog>();

        private fun registerDialogOpened(dialog: AlertDialog) {
            _openDialogs.add(dialog);
        }

        private fun registerDialogClosed(dialog: AlertDialog) {
            _openDialogs.remove(dialog);
        }


        fun showDialogProgress(context: Context, handler: ((ProgressDialog)->Unit)): ProgressDialog {
            val dialog = ProgressDialog(context, handler);
            registerDialogOpened(dialog);
            dialog.setOnDismissListener {
                registerDialogClosed(dialog)
            };
            dialog.show();
            return dialog;
        }

        fun dismissAllDialogs() {
            for (openDialog in _openDialogs) {
                openDialog.dismiss();
            }

            _openDialogs.clear();
        }

        fun overlayPlayable(playable: IPlayable, parentPlayable: IPlayable? = null) {
            StateApp.instance.activity()?.let {
                var dialog: BottomSheetDialog? = null;
                val overlay = PlayableOptionsView(it);
                overlay.setPlayable(playable, parentPlayable)
                overlay.onHide.subscribe {
                    dialog?.hide();
                }
                dialog = showSheet(it, overlay, addTopHandle = true)
            }
        }
        fun overlayPlayableOld(playable: IPlayable) {
            StateApp.instance.activity()?.let {
                it.showPlayableOverlay(playable);
            }
        }

        fun toast(context : Context, text : String, long : Boolean = false) {
            Toast.makeText(context, text, if(long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show();
        }
        fun toast(text : String, long : Boolean = false) {
            StateApp.instance.scopeOrNull?.launch(Dispatchers.Main) {
                try {
                    RootApplication.applicationContext.let {
                        toast(it, text, long);
                    }
                } catch (e: Throwable) {
                    Logger.e(TAG, "Failed to show toast.", e);
                }
            }
        }
        fun appToast(text: String, long: Boolean = false) {
            appToast(ToastView.Toast(text, long))
        }
        fun appToastError(text: String, long: Boolean) {
            RootApplication.applicationContext.let {
                appToast(ToastView.Toast(text, long, it.getColor(R.color.pastel_red)));
            };
        }
        fun appToast(toast: ToastView.Toast) {
            StateApp.instance.activity()?.let {
                it.showAppToast(toast);
            }
        }

        fun showAlphaDialog(context: Context, scope: CoroutineScope): Dialog {

            return showGuideDialog(context,scope, listOf(
                GuideItem(
                    "FUTO Music Alpha",
                    "This is the alpha version of FUTO Music, an on-device music app.\n\nAs this is an alpha version, it is under active development, and may have significant changes as it progresses.",
                    R.mipmap.ic_launcher,
                    ),
                GuideItem(
                    "Work in Progress",
                    "We are actively working on several features to be released in the near future such as:",
                    R.drawable.ic_settings,
                    listOf(
                        GuideItemOption(context, "Better Metadata Auto-Tagging"),
                        GuideItemOption(context, "Improved Smart Shuffles"),
                        GuideItemOption(context, "Better Car Support"),
                        GuideItemOption(context, "Additional Features"),
                    ))
            ), true)
        }

        class GuideItem(
            val title: String,
            val text: String,
            val icon: Int = 0,
            val views: List<View>? = null
        )
        class GuideItemOption: androidx.appcompat.widget.AppCompatTextView {
            constructor(context: Context, text: String): super(context) {
                this.setBackgroundResource(R.drawable.background_pill_tblack_round);
                this.textAlignment = TextView.TEXT_ALIGNMENT_CENTER;
                this.text = text;
                val dp5 = 10.dp(resources);
                this.setPadding(dp5, dp5, dp5, dp5);
                this.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, 0, 0, 5.dp(resources));
                }
            }
        }

        fun showGuideDialog(context: Context, scope: CoroutineScope, items: List<GuideItem>, cancellable: Boolean = false, onComplete: (()->Unit)? = null, finalText: String = "Get Started"): Dialog {
            val builder = AlertDialog.Builder(context);
            val view = LayoutInflater.from(context).inflate(R.layout.dialog_guide, null);
            builder.setView(view);
            builder.setCancelable(cancellable);
            val dialog = builder.create();
            registerDialogOpened(dialog);
            dialog.setOnDismissListener {
                registerDialogClosed(dialog);
            }

            val img = view.findViewById<ImageView>(R.id.image);
            val title = view.findViewById<TextView>(R.id.title);
            val text = view.findViewById<TextView>(R.id.text);
            val buttonBack = view.findViewById<StandardButton>(R.id.button_back);
            val buttonNext = view.findViewById<StandardButton>(R.id.button_next);
            val views = view.findViewById<LinearLayout>(R.id.views);

            var index = 0;
            fun setState(index: Int) {
                val data = items[index];
                img.setImageResource(data.icon);
                title.setText(data.title);
                text.setText(data.text);

                views.removeAllViews()
                if(data.views != null) {
                    for(view in data.views){
                        views.addView(view);
                    }
                }

                if(index > 0)
                    buttonBack.isVisible = true;
                if(index < items.size - 1)
                    buttonNext.isVisible = true;
                if(index == 0)
                    buttonBack.isVisible = false;
                if(index == items.size - 1)
                    buttonNext.text.setText(finalText);
                else
                    buttonNext.text.setText("Next");
                if(index >= items.size)
                    dialog.hide();
            }

            buttonBack.onClick.subscribe {
                index--;
                index = Math.max(0, index);
                setState(index);
            }
            buttonNext.onClick.subscribe {
                index++;
                if(index >= items.size) {
                    dialog.hide();
                    return@subscribe;
                }
                setState(index);
            }

            setState(0);
            dialog.show();
            return dialog;
        }

        fun showRatingDialog(context: Context, scope: CoroutineScope, track: DBTrack? = null, playlist: DBPlaylist? = null, album: DBAlbum? = null, artist: DBArtist? = null, onDismissed: (()->Unit)? = null) {
            scope.launch(Dispatchers.IO) {
                if(track == null && playlist == null && album == null && artist == null) {
                    appToast("Unknown Item");
                    return@launch;
                }
                withContext(Dispatchers.Main) {
                    val builder = AlertDialog.Builder(context);
                    val view = LayoutInflater.from(context).inflate(R.layout.dialog_rating, null);
                    builder.setView(view);
                    builder.setCancelable(true);

                    val dialog = builder.create();
                    registerDialogOpened(dialog);


                    var item = if(track !=  null)
                        track
                    else if(playlist != null)
                        playlist
                    else if(album != null)
                        album
                    else if(artist != null)
                        artist;
                    else throw IllegalStateException("No item to rate?");

                    val textItem = view.findViewById<TextView>(R.id.text_item);

                    val buttonTrack = view.findViewById<Button>(R.id.button_track);
                    val buttonPlaylist = view.findViewById<Button>(R.id.button_playlist);
                    val buttonAlbum = view.findViewById<Button>(R.id.button_album);
                    val buttonArtist = view.findViewById<Button>(R.id.button_artist);
                    val buttonsTypes = listOf(buttonTrack, buttonPlaylist, buttonAlbum, buttonArtist);

                    val buttonStars = listOf(
                        view.findViewById<ImageButton>(R.id.button_star_1),
                        view.findViewById<ImageButton>(R.id.button_star_2),
                        view.findViewById<ImageButton>(R.id.button_star_3),
                        view.findViewById<ImageButton>(R.id.button_star_4),
                        view.findViewById<ImageButton>(R.id.button_star_5),
                    )

                    fun updateStarUI(rating: Int) {
                        buttonStars.forEachIndexed { index, button ->
                            button.apply {
                                if (rating > 0 && rating > index * 20)
                                    button.setImageResource(androidx.media3.session.R.drawable.media3_icon_star_filled);
                                else
                                    button.setImageResource(androidx.media3.session.R.drawable.media3_icon_star_unfilled);
                            }
                        }
                    }
                    fun updateSelectUI() {
                        val toSelect = if(item is DBTrack)
                            buttonTrack;
                        else if(item is DBPlaylist)
                            buttonPlaylist;
                        else if(item is DBAlbum)
                            buttonAlbum;
                        else if(item is DBArtist)
                            buttonArtist
                        else null;
                        buttonsTypes.forEach {
                            if(it == toSelect)
                                it.setBackgroundResource(R.drawable.background_button_accent);
                            else
                                it.setBackgroundResource(R.drawable.background_button_black);
                        }
                        textItem.text = item.name;
                    }

                    if(track == null)
                        buttonTrack.isVisible = false;
                    else
                    {
                        buttonTrack.isVisible = true;
                        buttonTrack.setOnClickListener {
                            item = track;
                            updateSelectUI();
                            updateStarUI(item.score ?: 0);
                        }
                    }
                    if(playlist == null)
                        buttonPlaylist.isVisible = false;
                    else
                    {
                        buttonPlaylist.isVisible = true;
                        buttonPlaylist.setOnClickListener {
                            item = playlist
                            updateSelectUI();
                            updateStarUI(item.score ?: 0);
                        }
                    }
                    if(album == null)
                        buttonAlbum.isVisible = false;
                    else
                    {
                        buttonAlbum.isVisible = true;
                        buttonAlbum.setOnClickListener {
                            item = album;
                            updateSelectUI();
                            updateStarUI(item.score ?: 0);
                        }
                    }
                    if(artist == null)
                        buttonArtist.isVisible = false;
                    else
                    {
                        buttonArtist.isVisible = true;
                        buttonArtist.setOnClickListener {
                            item = artist;
                            updateSelectUI();
                            updateStarUI(item.score ?: 0);
                        }
                    }

                    updateSelectUI();
                    updateStarUI(item.score ?: 0);
                    buttonStars.forEachIndexed { index, button ->
                        button.apply {
                            this.setOnClickListener {
                                val rating = (index + 1) * 20;
                                updateStarUI(rating);
                                val currentItem = item;
                                currentItem.score = rating;
                                scope.launch(Dispatchers.IO) {
                                    var trackRatingResult: Pair<DBPlayableType?, Int>? = null;
                                    val result = if (currentItem is DBAlbum)
                                        StateDatabase.instance.setRatingAlbum(currentItem.id, rating);
                                    else if (currentItem is DBArtist)
                                        StateDatabase.instance.setRatingArtist(currentItem.id, rating);
                                    else if (currentItem is DBPlaylist)
                                        StateDatabase.instance.setRatingPlaylist(currentItem.id, rating);
                                    else if (currentItem is DBTrack) {
                                        trackRatingResult = StateDatabase.instance.setRatingTrack(
                                            currentItem.id,
                                            rating
                                        )
                                        trackRatingResult != null
                                    }
                                    else false
                                    if(!result) {
                                        appToast("Failed to update rating");
                                    }
                                }
                            }
                        }
                    }

                    dialog.setOnDismissListener {
                        registerDialogClosed(dialog);
                        onDismissed?.invoke();
                    }
                    dialog.show();
                }
            }
        }

        fun showAddToPlaylistDialog(context: Context, scope: CoroutineScope, reason: String, playable: IPlayable) {
            scope.launch(Dispatchers.IO) {
                var dialog: BottomSheetDialog? = null;

                val tracks = playable.getTracks(context);

                val trackArt = if(playable is DBAlbum) playable.getImage()
                    else if(playable is DBArtist) playable.getImage()
                    else null;
                val playlists = StateDatabase.instance.getPlaylistsByRecent()
                val partOf = listOf<DBPlaylist>();
                val list = playlists.map { ListPlaylistToggleViewHolder.Item(it, partOf.any{ part -> part.id == it.id}) }.sortedBy { if(it.added) 1 else 0 };
                withContext(Dispatchers.Main) {
                    val togglesView = PlaylistsToggleView(context,
                        preViews = arrayListOf(
                            TextView(context).apply {
                                this.text = "Playlists"
                                this.textSize = 6.dp(resources).toFloat();
                                this.textAlignment = TextView.TEXT_ALIGNMENT_CENTER
                                this.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                                    this.setMargins(0,15.dp(resources),0,10.dp(resources));
                                }
                            },
                            TextView(context).apply {
                                this.text = reason
                                this.textSize = 4.dp(resources).toFloat();
                                this.setTextColor(Color.rgb(150, 150, 150));
                                this.textAlignment = TextView.TEXT_ALIGNMENT_CENTER
                                this.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                                    this.setMargins(0,0,0,15.dp(resources));
                                }
                            }),
                        addButtonText = "New Playlist",
                        addButtonHandler = {
                            dialog?.hide();
                            showCreatePlaylistDialog(context, scope) {
                                showAddToPlaylistDialog(context, scope, reason, playable);
                            }
                        });
                    togglesView.onPlaylistToggleChanged.subscribe { item ->
                        if(!item.added){
                            scope.launch(Dispatchers.IO) {
                                for (track in tracks.filterIsInstance<DBTrack>())
                                    StateDatabase.instance.removeTrackFromPlaylist(
                                        item.playlist.id,
                                        track.id
                                    );
                                StateDatabase.instance.updatePlaylistMetadata(item.playlist.id);
                                StateDatabase.instance.onLibraryUpdated.emit();
                                val playlist = StateDatabase.instance.getPlaylist(item.playlist.id);
                                if(playlist != null) {
                                    item.playlist = playlist;
                                    withContext(Dispatchers.Main) {
                                        togglesView.adapter.notifyContentChange(item);
                                    }
                                }
                            }
                        }
                        else {
                            showConfirmDialog(context, R.drawable.ic_playlist_add,
                                "Add ${tracks.size} songs to playlist?",
                                "After leaving the playlist add dialog, you cannot undo this in batch.", {
                                    scope.launch(Dispatchers.IO) {
                                        var currentTracks =
                                            StateDatabase.instance.getPlaylistTracks(item.playlist.id);
                                        var added = 0;
                                        for (track in tracks.filterIsInstance<DBTrack>()
                                            .filter { x -> !currentTracks.any { it.id == x.id } }) {
                                            val id = StateDatabase.instance.addTrackToPlaylist(
                                                item.playlist.id,
                                                track.id
                                            );
                                            if (id > 0) {

                                                StateDatabase.instance.updatePlaylistMetadata(item.playlist.id);
                                                StateDatabase.instance.onLibraryUpdated.emit();
                                                added++;
                                            }
                                        }
                                        val playlist = StateDatabase.instance.getPlaylist(item.playlist.id);
                                        if(playlist != null) {
                                            item.playlist = playlist;
                                            withContext(Dispatchers.Main) {
                                                togglesView.adapter.notifyContentChange(item);
                                            }
                                        }
                                    }
                                }, {
                                    item.added = false;
                                    togglesView.adapter.notifyContentChange(item);
                                });
                        }
                    }
                    togglesView.setPlaylists(list);
                    togglesView.setTopViews(listOf(
                        SheetBar(context)
                    ));
                    dialog = showSheet(context, togglesView);
                }
            }
        }
        fun showAddToPlaylistDialog(context: Context, scope: CoroutineScope, reason: String, track: DBTrack) {
            scope.launch(Dispatchers.IO) {
                var dialog: BottomSheetDialog? = null;

                val trackArt = StateDatabase.instance.getTrackAlbumArt(track.id);
                val playlists = StateDatabase.instance.getPlaylistsByRecent()
                val partOf = StateDatabase.instance.getTrackPlaylists(track.id);
                val list = playlists.map { ListPlaylistToggleViewHolder.Item(it, partOf.any{ part -> part.id == it.id}) }.sortedBy { if(it.added) 1 else 0 };
                withContext(Dispatchers.Main) {
                    val togglesView = PlaylistsToggleView(context,
                        preViews = arrayListOf(
                            TextView(context).apply {
                                this.text = "Playlists"
                                this.textSize = 6.dp(resources).toFloat();
                                this.textAlignment = TextView.TEXT_ALIGNMENT_CENTER
                                this.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                                    this.setMargins(0,15.dp(resources),0,10.dp(resources));
                                }
                            },
                            TextView(context).apply {
                                this.text = reason
                                this.textSize = 4.dp(resources).toFloat();
                                this.setTextColor(Color.rgb(150, 150, 150));
                                this.textAlignment = TextView.TEXT_ALIGNMENT_CENTER
                                this.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                                    this.setMargins(0,0,0,15.dp(resources));
                                }
                            }),
                        addButtonText = "New Playlist",
                        addButtonHandler = {
                        dialog?.hide();
                        showCreatePlaylistDialog(context, scope) {
                            showAddToPlaylistDialog(context, scope, reason, track);
                        }
                    });
                    togglesView.onPlaylistToggleChanged.subscribe { item ->
                        scope.launch(Dispatchers.IO) {
                            if(!item.added) {
                                StateDatabase.instance.removeTrackFromPlaylist(item.playlist.id, track.id);
                                StateDatabase.instance.updatePlaylistMetadata(item.playlist.id);
                                StateDatabase.instance.onLibraryUpdated.emit();
                            }
                            else {
                                val id = StateDatabase.instance.addTrackToPlaylist(item.playlist.id, track.id);
                                if (id > 0) {

                                    StateDatabase.instance.updatePlaylistMetadata(item.playlist.id);
                                    StateDatabase.instance.onLibraryUpdated.emit();
                                }
                            }
                            val playlist = StateDatabase.instance.getPlaylist(item.playlist.id);
                            if(playlist != null) {
                                item.playlist = playlist;
                                withContext(Dispatchers.Main) {
                                    togglesView.adapter.notifyContentChange(item);
                                }
                            }
                        }
                    }
                    togglesView.setPlaylists(list);
                    togglesView.setTopViews(listOf(
                        SheetBar(context)
                    ));
                    dialog = showSheet(context, togglesView);
                }
            }
        }
        fun showAddToPlaylistDialogOld(context: Context, scope: CoroutineScope, reason: String, track: DBTrack) {
            scope.launch(Dispatchers.IO) {
                val trackArt = StateDatabase.instance.getTrackAlbumArt(track.id);
                val playlists = StateDatabase.instance.getPlaylistsByRecent()
                val partOf = StateDatabase.instance.getTrackPlaylists(track.id);
                val list = playlists.map { ListPlaylistViewHolder.Item(it, partOf.any{ part -> part.id == it.id}) };
                withContext(Dispatchers.Main) {
                    var dialog: AlertDialog? = null;
                    dialog = showAdapterDialog(context, "Select a playlist", reason, {
                        it.asAnyWithViews<ListPlaylistViewHolder.Item, ListPlaylistViewHolder>( ArrayList(list), arrayListOf(), arrayListOf(
                            LinearLayout(context)
                                .apply {
                                    val button = PillButton(context, null)
                                        .withIcon(androidx.media3.session.R.drawable.media3_icon_plus)
                                        .withText("Add")
                                    this.addView(button);
                                    this.layoutParams = ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                                    this.gravity = Gravity.RIGHT;

                                    button.onClick.subscribe {
                                        dialog?.hide();
                                        showCreatePlaylistDialog(context, scope) {
                                            showAddToPlaylistDialog(context, scope, reason, track);
                                        }
                                    }
                                }

                        ), RecyclerView.VERTICAL, false, { view ->
                            view.onClick.subscribe { view, item ->
                                scope.launch(Dispatchers.IO) {
                                    if(item.added) {
                                        StateDatabase.instance.removeTrackFromPlaylist(item.playlist.id, track.id);
                                        item.added = false;

                                        StateDatabase.instance.updatePlaylistMetadata(item.playlist.id);
                                        StateDatabase.instance.onLibraryUpdated.emit();
                                    }
                                    else {
                                        val id = StateDatabase.instance.addTrackToPlaylist(item.playlist.id, track.id);
                                        if (id > 0) {
                                            UIDialogs.appToast("Added to [${item.playlist.name}]");
                                            item.added = true;

                                            StateDatabase.instance.updatePlaylistMetadata(item.playlist.id);
                                            StateDatabase.instance.onLibraryUpdated.emit();
                                        }
                                    }
                                    withContext(Dispatchers.Main) {
                                        view.updateAdded();
                                    }
                                }
                            }
                        });
                    });
                }
            }
        }
        fun showCreatePlaylistDialog(context: Context, scope: CoroutineScope, tracks: List<DBTrack> = emptyList(), initialName: String = "", onResult: (Long?)->Unit): AlertDialog {
            return showPlaylistNameDialog(context, scope, null, initialName) { name ->
                if (name == null)
                    onResult(null);
                else
                    scope.launch(Dispatchers.IO) {
                        try {
                            val id = StateDatabase.instance.createPlaylist(name, tracks);
                            withContext(Dispatchers.Main) { onResult(id); }
                        } catch (ex: kotlinx.coroutines.CancellationException) {
                            throw ex;
                        } catch (ex: Exception) {
                            Logger.e("UIDialogs", "Could not create playlist", ex);
                            withContext(Dispatchers.Main) {
                                appToast(context.getString(R.string.playlist_create_failed));
                                onResult(null);
                            }
                        }
                    };
            }
        }

        fun showRenamePlaylistDialog(context: Context, scope: CoroutineScope, playlistId: Long, onResult: (String?)->Unit) {
            scope.launch(Dispatchers.IO) {
                val playlist = StateDatabase.instance.getPlaylist(playlistId);
                withContext(Dispatchers.Main) {
                    if (playlist == null) {
                        onResult(null);
                        return@withContext;
                    }
                    showPlaylistNameDialog(context, scope, playlist) { name ->
                        if (name == null)
                            onResult(null);
                        else
                            scope.launch(Dispatchers.IO) {
                                StateDatabase.instance.updatePlaylistName(playlist.id, name);
                                withContext(Dispatchers.Main) { onResult(name); }
                            };
                    }
                }
            }
        }

        private fun showPlaylistNameDialog(context: Context, scope: CoroutineScope, playlist: DBPlaylist?, initialName: String = "", onResult: (String?)->Unit): AlertDialog {
            val isRename = playlist != null;
            lateinit var dialog: AlertDialog;
            var submitted = false;
            fun closeInput() {
                hideKeyboard(context, dialog.findViewById(R.id.dialog_text_input));
            }
            dialog = showDialog(context, 0, false,
                if (isRename) "Rename Playlist" else "New Playlist",
                if (isRename) "Enter a new name for your playlist" else "Enter a name for your new playlist",
                null, playlist?.name ?: initialName, "Playlist name...", 0,
                Action("Cancel", {
                    closeInput();
                    onResult(null);
                }),
                Action.withInput(if (isRename) "Rename" else "Create", { result ->
                    if (submitted)
                        return@withInput;
                    val name = result?.text;
                    if (name.isNullOrBlank()) {
                        onResult(null);
                        return@withInput;
                    }
                    submitted = true;
                    closeInput();
                    scope.launch(Dispatchers.IO) {
                        val exists = StateDatabase.instance.db.playlistDao().nameExists(name, playlist?.id);
                        withContext(Dispatchers.Main) {
                            if (exists) {
                                val confirmation = showConfirmDialog(context, 0,
                                    "Playlist [$name] already exists",
                                    if (isRename) "Are you sure you want to rename this playlist to the same name?"
                                    else "Are you sure you want to create a playlist with the same name?",
                                    { onResult(name); }, { onResult(null); });
                                confirmation.findViewById<ImageView>(R.id.dialog_icon).isVisible = false;
                                confirmation.setOnCancelListener { onResult(null); };
                            }
                            else
                                onResult(name);
                        }
                    }
                }, ActionStyle.PRIMARY));

            dialog.setOnCancelListener { onResult(null); };
            dialog.findViewById<ImageView>(R.id.dialog_icon).isVisible = false;
            val input = dialog.findViewById<EditText>(R.id.dialog_text_input);
            val submit = dialog.findViewById<LinearLayout>(R.id.dialog_buttons).getChildAt(1);
            fun updateSubmit() {
                submit.isEnabled = !input.text.isNullOrBlank();
                submit.alpha = if (submit.isEnabled) 1f else 0.5f;
            }
            input.setSingleLine(true);
            input.imeOptions = EditorInfo.IME_ACTION_DONE;
            input.addTextChangedListener { updateSubmit(); };
            input.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) {
                    if (submit.isEnabled)
                        submit.performClick();
                    true;
                }
                else false;
            };
            updateSubmit();
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            input.requestFocus();
            input.setSelection(input.text.length);
            input.post {
                if (dialog.isShowing)
                    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                        ?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
            return dialog;
        }

        fun showInputDialog(context: Context, scope: CoroutineScope, title: String, description: String, hint: String, button: String, onResult: (String?)->Unit) {
            var sheet: BottomSheetDialog? = null;
            var textInputForm: TextInputForm? = null;
            textInputForm = TextInputForm(context).apply {
                this.setData(
                    title,
                    description,
                    hint,
                    button,
                    {
                        hideKeyboard(context, textInputForm!!.input);
                        sheet?.hide();
                        onResult(it);
                    },
                    {
                        hideKeyboard(context, textInputForm!!.input);
                        sheet?.hide();
                        onResult(null);
                    })
            };
            sheet = showSheet(context, textInputForm, {
                hideKeyboard(context, textInputForm!!.input);
                onResult(null)
            }, true)
        }

        fun showLoader(context: Context, title: String, description: String): BottomSheetDialog {
            var sheet: BottomSheetDialog? = null;
            val loader = ImageView(context).apply {
                this.setImageResource(com.futo.futopay.R.drawable.ic_loader_animated);
                this.layoutParams = FrameLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, (context.resources.displayMetrics.density * 50 + 0.5).toInt())
                val animateable = this.drawable as Animatable;
                animateable.start();
            }
            sheet = showSheet(context, loader, {

            }, true)
            return sheet!!;
        }


        fun showSheetVertical(context: Context, onClose: (() -> Unit)?, vararg views: View): BottomSheetDialog? {
            return showSheet(context, LinearLayout(context).apply {
                this.orientation = LinearLayout.VERTICAL;

                for(view in views)
                    this.addView(view);
            }, onClose ?: {}, true)
        }

        fun showSheet(context: Context, view: View, onClose: (()->Unit)? = null, addTopHandle: Boolean = false, skipAnimations: Boolean = false): BottomSheetDialog? {
            return StateApp.instance.activity()?.let {
                val dialog = BottomSheetDialog(context);
                if(skipAnimations) {
                    val behavior = dialog.behavior;
                    behavior.skipCollapsed = true;
                    behavior.state = BottomSheetBehavior.STATE_EXPANDED;
                }

                var viewToUse = if(addTopHandle) {
                    val linear = LinearLayout(context);
                    linear.orientation = LinearLayout.VERTICAL;
                    linear.addView(SheetBar(context))
                    linear.addView(view);
                    linear;
                } else view;

                dialog.setContentView(viewToUse);


                dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                dialog.setOnShowListener {
                    Handler(Looper.getMainLooper()).post {
                        val bottomSheet = (dialog as? BottomSheetDialog)?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) as? FrameLayout
                        bottomSheet?.let {
                            BottomSheetBehavior.from(it).state = BottomSheetBehavior.STATE_EXPANDED
                        }
                    }
                }

                dialog.show();

                //TODO: add to theme
                val background = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet);
                background?.setBackgroundResource(R.drawable.background_sheet);

                try {
                    dialog.window?.let {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            it.setDecorFitsSystemWindows(false)
                        };
                    }
                }catch(ex: Throwable){}

                ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
                    val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                    v.setPadding(0, 0, 0, systemBars.bottom) // Add the nav bar height as padding
                    insets
                }
                return@let dialog;
            }
        }

        fun showAdapterDialog(context: Context, title: String, textDetails: String, prepareRecycler: (RecyclerView)->Unit): AlertDialog {
            val builder = AlertDialog.Builder(context);
            val view = LayoutInflater.from(context).inflate(R.layout.dialog_select_adapter_item, null);
            builder.setView(view);
            builder.setCancelable(true);

            val dialog = builder.create();
            registerDialogOpened(dialog);

            view.findViewById<TextView>(R.id.dialog_text).apply {
                if (title == null)
                    this.visibility = View.GONE;
                else {
                    this.text = title;
                }
            };
            view.findViewById<TextView>(R.id.dialog_text_details).apply {
                if (textDetails == null)
                    this.visibility = View.GONE;
                else {
                    this.text = textDetails;
                }
            };
            view.findViewById<RecyclerView>(R.id.recycler).apply {
                prepareRecycler(this);
            }


            dialog.setOnDismissListener {
                registerDialogClosed(dialog);
            }
            dialog.show();
            return dialog;
        }

        fun showDialog(context: Context, icon: Int, text: String, textDetails: String? = null, code: String? = null, defaultCloseAction: Int, vararg actions: Action): AlertDialog {
            return showDialog(context, icon, false, text, textDetails, code, defaultCloseAction, *actions);
        }
        fun showDialog(context: Context, icon: Int, animated: Boolean, text: String, textDetails: String? = null, code: String? = null, defaultCloseAction: Int, vararg actions: Action): AlertDialog
                = showDialog(context, icon, animated, text, textDetails, code, null, null, defaultCloseAction, *actions);

        fun getDialogView(context: Context, icon: Int, animated: Boolean, text: String, textDetails: String? = null, code: String? = null, input: String?, placeholder: String?, onDismissed: (() -> Unit)? = null, immersive: Boolean = false, fillButtons: Boolean = false, vararg actions: Action): View {
            val view = LayoutInflater.from(context).inflate(R.layout.dialog_multi_button, null);

            if(immersive) {
                view.setBackgroundColor(Color.TRANSPARENT);
                view.findViewById<LinearLayout>(R.id.container_parent).setPadding(0, 0, 0, 0);
            }

            view.findViewById<ImageView>(R.id.dialog_icon).apply {
                this.setImageResource(icon);
                if(animated)
                    this.drawable.assume<Animatable, Unit> { it.start() };
                if(icon == 0)
                    this.visibility = View.GONE;
            }

            view.findViewById<TextView>(R.id.dialog_text).apply {
                this.text = text;
            };
            view.findViewById<TextView>(R.id.dialog_text_details).apply {
                if (textDetails == null)
                    this.visibility = View.GONE;
                else {
                    this.text = textDetails;
                }
            };
            var inputView = view.findViewById<TextView>(R.id.dialog_text_input);
            fun hideKeyboard() {
                val inputManager = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager?
                    ?: return;
                inputManager?.hideSoftInputFromWindow(inputView.windowToken, 0);
                inputView.clearFocus();
            }
            inputView.apply {
                if (input == null && placeholder == null) this.visibility = View.GONE;
                else {
                    this.text = input ?: "";
                    this.hint = placeholder ?: "";
                    this.visibility = View.VISIBLE;
                    this.textAlignment = if(actions.any { it.center }) View.TEXT_ALIGNMENT_CENTER else View.TEXT_ALIGNMENT_TEXT_START
                }
                this.addTextChangedListener {
                    if(it == null)
                        return@addTextChangedListener;
                    for (i in it.length - 1 downTo 0) {
                        if (it[i] === '\n') {
                            it.delete(i, i + 1)
                            hideKeyboard()
                            return@addTextChangedListener;
                        }
                    }
                }
            };
            view.findViewById<TextView>(R.id.dialog_text_code).apply {
                if (code == null) this.visibility = View.GONE;
                else {
                    this.text = code;
                    this.movementMethod = ScrollingMovementMethod.getInstance();
                    this.visibility = View.VISIBLE;
                    this.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                }
            };
            view.findViewById<LinearLayout>(R.id.dialog_buttons).apply {
                val center = actions.any { it?.center == true };
                val buttons = actions.map<Action, TextView> { act ->
                    val buttonView = TextView(context);
                    val dp10 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10f, resources.displayMetrics).toInt();
                    val dp28 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 28f, resources.displayMetrics).toInt();
                    val dp14 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 14.0f, resources.displayMetrics).toInt();
                    buttonView.layoutParams = LinearLayout.LayoutParams(if(fillButtons) 0 else WRAP_CONTENT, WRAP_CONTENT).apply {
                        this.marginStart = if(actions.size >= 2) dp14 / 2 else dp28 / 2;
                        this.marginEnd = if(actions.size >= 2) dp14 / 2 else dp28 / 2;
                        if(fillButtons)
                            this.weight = 1f;
                    };
                    buttonView.setTextColor(Color.WHITE);
                    buttonView.textSize = 14f;
                    buttonView.typeface = resources.getFont(R.font.inter_regular);
                    buttonView.text = act.text;
                    buttonView.setOnClickListener { act.invokeAction(DialogResult(inputView?.text?.toString())); onDismissed?.invoke() };
                    when(act.style) {
                        ActionStyle.PRIMARY -> buttonView.setBackgroundResource(R.drawable.background_button_primary);
                        ActionStyle.ACCENT -> buttonView.setBackgroundResource(R.drawable.background_button_accent);
                        ActionStyle.DANGEROUS -> buttonView.setBackgroundResource(R.drawable.background_button_pred);
                        ActionStyle.DANGEROUS_TEXT -> buttonView.setTextColor(ContextCompat.getColor(context, R.color.pastel_red))
                        else -> buttonView.setTextColor(ContextCompat.getColor(context, R.color.white))
                    }
                    val paddingSpecialButtons = if(actions.size > 2) dp14 else dp28;
                    if(act.style != ActionStyle.NONE && act.style != ActionStyle.DANGEROUS_TEXT)
                        buttonView.setPadding(paddingSpecialButtons, dp10, paddingSpecialButtons, dp10);
                    else
                        buttonView.setPadding(dp10, dp10, dp10, dp10);

                    if(fillButtons)
                        buttonView.textAlignment = TextView.TEXT_ALIGNMENT_CENTER;

                    return@map buttonView;
                };
                if(actions.size <= 1 || center)
                    this.gravity = Gravity.CENTER;
                else
                    this.gravity = Gravity.END;
                for(button in buttons)
                    this.addView(button);
            };
            return view;
        }
        fun showDialog(context: Context, icon: Int, animated: Boolean, text: String, textDetails: String? = null, code: String? = null, input: String?, placeholder: String?, defaultCloseAction: Int, vararg actions: Action): AlertDialog {
            val builder = AlertDialog.Builder(context);
            val view = LayoutInflater.from(context).inflate(R.layout.dialog_multi_button, null);
            builder.setView(view);
            builder.setCancelable(defaultCloseAction > -2);
            val dialog = builder.create();
            registerDialogOpened(dialog);

            view.findViewById<ImageView>(R.id.dialog_icon).apply {
                this.setImageResource(icon);
                if(animated)
                    this.drawable.assume<Animatable, Unit> { it.start() };
            }
            view.findViewById<TextView>(R.id.dialog_text).apply {
                this.text = text;
            };
            view.findViewById<TextView>(R.id.dialog_text_details).apply {
                if (textDetails == null)
                    this.visibility = View.GONE;
                else {
                    this.text = textDetails;
                }
            };
            var inputView = view.findViewById<TextView>(R.id.dialog_text_input);
            fun hideKeyboard() {
                val inputManager = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager?
                    ?: return;
                inputManager?.hideSoftInputFromWindow(inputView.windowToken, 0);
                inputView.clearFocus();
            }
            inputView.apply {
                if (input == null && placeholder == null) this.visibility = View.GONE;
                else {
                    this.text = input ?: "";
                    this.hint = placeholder ?: "";
                    this.visibility = View.VISIBLE;
                    this.textAlignment = if(actions.any { it.center }) View.TEXT_ALIGNMENT_CENTER else View.TEXT_ALIGNMENT_TEXT_START
                }
                this.addTextChangedListener {
                    if(it == null)
                        return@addTextChangedListener;
                    for (i in it.length - 1 downTo 0) {
                        if (it[i] === '\n') {
                            it.delete(i, i + 1)
                            hideKeyboard()
                            return@addTextChangedListener;
                        }
                    }
                }
            };
            view.findViewById<TextView>(R.id.dialog_text_code).apply {
                if (code == null) this.visibility = View.GONE;
                else {
                    this.text = code;
                    this.movementMethod = ScrollingMovementMethod.getInstance();
                    this.visibility = View.VISIBLE;
                    this.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                    this.setHorizontallyScrolling(true);
                    this.setMovementMethod(ScrollingMovementMethod());
                }
            };
            view.findViewById<LinearLayout>(R.id.dialog_buttons).apply {
                val center = actions.any { it?.center == true };
                val buttons = actions.map<Action, TextView> { act ->
                    val buttonView = TextView(context);
                    val dp10 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10f, resources.displayMetrics).toInt();
                    val dp28 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 28f, resources.displayMetrics).toInt();
                    val dp14 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 14.0f, resources.displayMetrics).toInt();
                    buttonView.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                        this.marginStart = if(actions.size >= 2) dp14 / 2 else dp28 / 2;
                        this.marginEnd = if(actions.size >= 2) dp14 / 2 else dp28 / 2;
                    };
                    buttonView.setTextColor(Color.WHITE);
                    buttonView.textSize = 14f;
                    buttonView.typeface = resources.getFont(R.font.inter_regular);
                    buttonView.text = act.text;
                    buttonView.setOnClickListener { act.invokeAction(DialogResult(inputView?.text?.toString())); dialog.dismiss(); };
                    when(act.style) {
                        ActionStyle.PRIMARY -> buttonView.setBackgroundResource(R.drawable.background_button_primary);
                        ActionStyle.ACCENT -> buttonView.setBackgroundResource(R.drawable.background_button_accent);
                        ActionStyle.DANGEROUS -> buttonView.setBackgroundResource(R.drawable.background_button_pred);
                        ActionStyle.DANGEROUS_TEXT -> buttonView.setTextColor(ContextCompat.getColor(context, R.color.pastel_red))
                        else -> buttonView.setTextColor(ContextCompat.getColor(context, R.color.white))
                    }
                    val paddingSpecialButtons = if(actions.size > 2) dp14 else dp28;
                    if(act.style != ActionStyle.NONE && act.style != ActionStyle.DANGEROUS_TEXT)
                        buttonView.setPadding(paddingSpecialButtons, dp10, paddingSpecialButtons, dp10);
                    else
                        buttonView.setPadding(dp10, dp10, dp10, dp10);

                    return@map buttonView;
                };
                if(actions.size <= 1 || center)
                    this.gravity = Gravity.CENTER;
                else
                    this.gravity = Gravity.END;
                for(button in buttons)
                    this.addView(button);
            };
            dialog.setOnCancelListener {
                if(defaultCloseAction >= 0 && defaultCloseAction < actions.size)
                    actions[defaultCloseAction].invokeAction(DialogResult(inputView?.text?.toString()));
            }
            dialog.setOnDismissListener {
                registerDialogClosed(dialog);
            }
            dialog.show();
            return dialog;
        }
        fun showDialogVertical(context: Context, icon: Int, animated: Boolean, text: String, textDetails: String? = null, code: String? = null, input: String?, placeholder: String?, defaultCloseAction: Int, vararg actions: Action): AlertDialog {
            val builder = AlertDialog.Builder(context);
            val view = LayoutInflater.from(context).inflate(R.layout.dialog_multi_button, null);
            builder.setView(view);
            builder.setCancelable(defaultCloseAction > -2);
            val dialog = builder.create();
            registerDialogOpened(dialog);

            view.findViewById<ImageView>(R.id.dialog_icon).apply {
                this.setImageResource(icon);
                if(animated)
                    this.drawable.assume<Animatable, Unit> { it.start() };
                if(icon <= 0)
                    this.isVisible = false;
            }
            view.findViewById<TextView>(R.id.dialog_text).apply {
                this.text = text;
            };
            view.findViewById<TextView>(R.id.dialog_text_details).apply {
                if (textDetails == null)
                    this.visibility = View.GONE;
                else {
                    this.text = textDetails;
                }
            };
            var inputView = view.findViewById<TextView>(R.id.dialog_text_input);
            inputView.apply {
                if (input == null && placeholder == null) this.visibility = View.GONE;
                else {
                    this.text = input ?: "";
                    this.hint = placeholder ?: "";
                    this.visibility = View.VISIBLE;
                    this.textAlignment = if(actions.any { it.center }) View.TEXT_ALIGNMENT_CENTER else View.TEXT_ALIGNMENT_TEXT_START
                }
            };
            view.findViewById<TextView>(R.id.dialog_text_code).apply {
                if (code == null) this.visibility = View.GONE;
                else {
                    this.text = code;
                    this.movementMethod = ScrollingMovementMethod.getInstance();
                    this.visibility = View.VISIBLE;
                    this.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                }
            };
            view.findViewById<LinearLayout>(R.id.dialog_buttons).apply {

                val center = actions.any { it?.center == true };
                val buttons = actions.map<UIDialogs.Action, TextView> { act ->
                    val buttonView = TextView(context);
                    val dp10 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 10f, resources.displayMetrics).toInt();
                    val dp28 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 28f, resources.displayMetrics).toInt();
                    val dp14 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 14.0f, resources.displayMetrics).toInt();
                    buttonView.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                        this.marginStart = if(actions.size >= 2) dp14 / 2 else dp28 / 2;
                        this.marginEnd = if(actions.size >= 2) dp14 / 2 else dp28 / 2;
                    };
                    buttonView.setTextColor(Color.WHITE);
                    buttonView.textSize = 14f;
                    buttonView.typeface = resources.getFont(R.font.inter_regular);
                    buttonView.text = act.text;
                    buttonView.setOnClickListener { act.invokeAction(DialogResult(inputView?.text?.toString())); dialog.dismiss(); };
                    when(act.style) {
                        UIDialogs.ActionStyle.PRIMARY -> buttonView.setBackgroundResource(R.drawable.background_button_primary);
                        UIDialogs.ActionStyle.ACCENT -> buttonView.setBackgroundResource(R.drawable.background_button_accent);
                        UIDialogs.ActionStyle.DANGEROUS -> buttonView.setBackgroundResource(R.drawable.background_button_pred);
                        UIDialogs.ActionStyle.DANGEROUS_TEXT -> buttonView.setTextColor(ContextCompat.getColor(context, R.color.pastel_red))
                        else -> buttonView.setTextColor(ContextCompat.getColor(context, R.color.white))
                    }
                    val paddingSpecialButtons = if(actions.size > 2) dp14 else dp28;
                    if(act.style != UIDialogs.ActionStyle.NONE && act.style != UIDialogs.ActionStyle.DANGEROUS_TEXT)
                        buttonView.setPadding(paddingSpecialButtons, dp10, paddingSpecialButtons, dp10);
                    else
                        buttonView.setPadding(dp10, dp10, dp10, dp10);

                    return@map buttonView;
                };
                this.orientation = LinearLayout.VERTICAL;
                this.gravity = Gravity.CENTER;
                for(button in buttons)
                    this.addView(button);
            };
            dialog.setOnCancelListener {
                if(defaultCloseAction >= 0 && defaultCloseAction < actions.size)
                    actions[defaultCloseAction].invokeAction(DialogResult(inputView?.text?.toString()));
            }
            dialog.setOnDismissListener {
                registerDialogClosed(dialog);
            }
            dialog.show();
            return dialog;
        }

        fun showChangelog(context: Context, version: Int, changelog: String, onUpdate: (() -> Unit)? = null): AlertDialog {
            val dialog = ChangelogDialog(context, version, changelog, onUpdate);
            registerDialogOpened(dialog);
            dialog.setOnDismissListener { registerDialogClosed(dialog); }
            dialog.show();
            return dialog;
        }

        fun showConfirmDialog(context: Context, icon: Int, title: String, description: String, onConfirm: ()->Unit, onDeny: (()->Unit)? = null): Dialog{
            return showDialog(context, icon, title, description, null, 0,
                UIDialogs.Action("Cancel", onDeny ?: {}, ActionStyle.NONE, true),
                UIDialogs.Action("Confirm", onConfirm, ActionStyle.PRIMARY, true));
        }
        fun showConfirmSheet(context: Context, icon: Int, title: String, description: String, onConfirm: ()->Unit, onDeny: (()->Unit)? = null): Dialog{
            var sheet: BottomSheetDialog? = null;
            sheet = showSheet(context, getDialogView(context, icon, false, title, description, null, null, null, {
                sheet!!.hide();
            }, true, true,
                UIDialogs.Action("Cancel", onDeny ?: {}, ActionStyle.ACCENT, true),
                UIDialogs.Action("Confirm", onConfirm, ActionStyle.PRIMARY, true)).apply {
                    this.setBackgroundColor(Color.TRANSPARENT)
            },
                onDeny, true);
            return sheet!!;
        }

        fun hideKeyboard(context: Context, inputView: View){
            val inputManager = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager?
                ?: return;
            inputManager?.hideSoftInputFromWindow(inputView.windowToken, 0);
            inputView.clearFocus();
        }
    }



    class Descriptor(val icon: Int, val text: String, val textDetails: String? = null, val code: String? = null, val defaultCloseAction: Int, vararg acts: Action) {
        var shouldShow: ()->Boolean = {true};
        val actions: List<Action> = acts.toList();

        fun withCondition(shouldShow: () -> Boolean): Descriptor {
            this.shouldShow = shouldShow;
            return this;
        }
    }
    class Action {
        val text: String;
        val action: ((DialogResult?)->Unit);
        val style: ActionStyle;
        var center: Boolean;

        constructor(text: String, action: ()->Unit, style: ActionStyle = ActionStyle.NONE, center: Boolean = false) {
            this.text = text;
            this.action = { action() };
            this.style = style;
            this.center = center;
        }
        protected constructor(text: String, action: (DialogResult?)->Unit, style: ActionStyle = ActionStyle.NONE, center: Boolean = false) {
            this.text = text;
            this.action = action;
            this.style = style;
            this.center = center;
        }

        fun invokeAction(input: DialogResult? = null) {
            this.action(input);
        }

        companion object {
            fun withInput(text: String, action: (DialogResult?)->Unit, style: ActionStyle = ActionStyle.NONE, center: Boolean = false): Action {
                return Action(text, action, style, center);
            }
        }
    }
    class DialogResult(
      val text: String?
    );
    enum class ActionStyle {
        NONE,
        PRIMARY,
        ACCENT,
        DANGEROUS,
        DANGEROUS_TEXT
    }
}
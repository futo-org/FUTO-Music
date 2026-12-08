package com.futo.music.fragments.main

import com.futo.music.navigatePlayback
import android.content.ContentUris
import android.provider.MediaStore
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.futo.music.BuildConfig
import com.futo.music.PlaySettings
import com.futo.music.R
import com.futo.music.UIDialogs
import com.futo.music.dp
import com.futo.music.files.DocumentDirectoryItem
import com.futo.music.files.DocumentFileItem
import com.futo.music.files.FastDocumentFile
import com.futo.music.files.M3UPlaylist
import com.futo.music.fragments.MainFragView
import com.futo.music.ui.views.topbars.GeneralTopBarView
import com.futo.music.logging.Logger
import com.futo.music.models.ImageVariable
import com.futo.music.models.playable.Vibe
import com.futo.music.openPlayable
import com.futo.music.states.StateApp
import com.futo.music.states.StateDatabase
import com.futo.music.states.StateFiles
import com.futo.music.storage.db.DBDirectory
import com.futo.music.storage.db.DBTrack
import com.futo.music.ui.adapters.FilesAdapter
import com.futo.music.ui.adapters.IFileItem
import com.futo.music.ui.buttons.ListButton
import com.futo.music.ui.buttons.StandardButton
import com.futo.music.ui.decorator.VerticalSpacingDecoration
import com.futo.music.ui.viewholders.FilesFileViewHolder
import com.futo.music.ui.views.NoResultsView
import com.futo.music.withSettings
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.OffsetDateTime
import kotlin.system.measureTimeMillis


class FilesFragment: MainFragment() {
    override val isMainView : Boolean = true;
    override val isTab: Boolean = false;
    override val hasBottomBar: Boolean get() = true;

    override val fragmentTitle: String? get() = "Files"

    private var _view: FragView? = null;



    override fun onShownWithView(parameter: Any?, isBack: Boolean) {
        super.onShownWithView(parameter, isBack);
        _view?.onShown(parameter);
    }

    override fun onHide() {
        super.onHide();
        _view?.onHide();
    }

    override fun onCreateMainView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = FragView(this, inflater);
        _view = view;
        StateFiles.instance.onScanning.subscribe(this) {
            _view?.setScanning(it);
        }
        StateFiles.instance.onScanningFinished.subscribe(this) {
            _view?.setScanning(null);
        }
        return view;
    }
    override fun onDestroyMainView() {
        super.onDestroyMainView();
        StateFiles.instance.onScanning.remove(this);
        StateFiles.instance.onScanningFinished.remove(this);
        _view = null;
    }


    override fun onBackPressed(): Boolean {
        val view = _view ?: return super.onBackPressed();

        if(view.stack.isEmpty() || view.stack.size == 1)
            return super.onBackPressed();

        view.back();

        return true;
    }


    class FragView(frag: FilesFragment, inflater: LayoutInflater): MainFragView<FilesFragment>(frag, inflater, R.layout.fragment_files) {

        val filesAdapter: FilesAdapter;

        val stack = mutableListOf<Pair<IFileItem?, List<IFileItem>>>();
        val buttons: LinearLayout;
        val progressBar: ProgressBar;

        val emptyView: NoResultsView;
        val emptyView2: NoResultsView;

        init {
            findViewById<GeneralTopBarView>(R.id.topbar).apply {
                setFragment(fragment);
                setTitleMini("(v${BuildConfig.VERSION_CODE})");
                setTitlePress { StateApp.instance.activity()?.showAlphaNotice(); }
                setHelpButton { showHelp(); }
            }
            findViewById<View>(R.id.files_add_directory).setOnClickListener { addDirectory(); }

            val recycler = findViewById<RecyclerView>(R.id.recycler);

            recycler.addItemDecoration(VerticalSpacingDecoration(5.dp(resources), 100.dp(resources)));
            //recycler.setPadding(0, 5.dp(resources), 0, 100.dp(resources));
            //recycler.clipToPadding = false;

            buttons = LinearLayout(context).apply {
                this.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 100.dp(resources));

                val buttonPlayAll = StandardButton(context, null)
                    .withIcon(R.drawable.ic_play)
                    .withText("Play All")
                    .withBackground(R.drawable.background_button_primary)
                    .apply {
                        val params = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT);
                        params.weight = 1f;
                        this.layoutParams = params;
                    };
                val buttonShuffle = StandardButton(context, null)
                    .withIcon(R.drawable.ic_shuffle_white)
                    .withText("Shuffle All")
                    .withBackground(R.drawable.background_button_accent)
                    .apply {
                        val params = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT);
                        params.weight = 1f;
                        this.layoutParams = params;
                    };

                buttonPlayAll.onClick.subscribe {
                    val current = stack.lastOrNull() ?: return@subscribe;
                    if(current.first == null)
                        return@subscribe;
                    val allMusic = current?.second?.filter { it is DocumentFileItem && it.track != null }?.map { (it as DocumentFileItem).track!! } ?: return@subscribe;
                    val vibe = Vibe("Folder: " + current.first!!.name, ImageVariable.fromResource(0), listOf(), listOf(), allMusic);
                    fragment.navigatePlayback(vibe);
                }
                buttonShuffle.onClick.subscribe {
                    val current = stack.lastOrNull() ?: return@subscribe;
                    if(current.first == null)
                        return@subscribe;
                    val allMusic = current?.second?.filter { it is DocumentFileItem && it.track != null }?.map { (it as DocumentFileItem).track!! } ?: return@subscribe;
                    val vibe = Vibe("Folder: " + current.first!!.name, ImageVariable.fromResource(0), listOf(), listOf(), allMusic);
                    fragment.navigatePlayback(vibe.withSettings(PlaySettings(shuffle = true)))
                }

                this.addView(buttonPlayAll);
                this.addView(buttonShuffle);
            }
            buttons.isVisible = false;
            findViewById<LinearLayout>(R.id.container_before).addView(buttons);

            progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                this.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 5.dp(resources));
            }
            progressBar.isVisible = false;
            findViewById<LinearLayout>(R.id.container_after).addView(progressBar);

            emptyView = NoResultsView(context, "No Directories Yet", "Add directories using the + icon.\nOnly the root directory of your music has to be added (or multiple).\n\nAdding directories also adds support for:",
                R.drawable.ic_files,
                listOf(
                    LinearLayout(context).apply {
                        this.gravity = Gravity.CENTER;
                        this.orientation = LinearLayout.VERTICAL;
                        addView(UIDialogs.Companion.GuideItemOption(context, "Album Thumbnails (eg. folder.jpg)"));
                        addView(UIDialogs.Companion.GuideItemOption(context, "Playlists (eg. myPlaylist.m3u)"));
                    }
                ))
            emptyView.isVisible = false;
            emptyView.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                this.setMargins(0, 50.dp(resources), 0, 0);
            }
            emptyView2 = NoResultsView(context, "Empty Directory", "This directory is empty", R.drawable.ic_files, listOf())
            emptyView2.isVisible = false;
            emptyView2.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                this.setMargins(0, 50.dp(resources), 0, 0);
            }
            findViewById<LinearLayout>(R.id.container_before).addView(emptyView);
            findViewById<LinearLayout>(R.id.container_before).addView(emptyView2);

            val fadeOffset = 10.dp(resources);
            recycler.setFadingEdgeLength(fadeOffset);
            filesAdapter = FilesAdapter({
                it.view.onClick.subscribe { view, item ->
                    if(item is DBDirectory && StateFiles.instance.dirsInaccessibleIds.contains(item.id)) {
                        showFolderInaccessibleDialog(item);
                    }
                    else
                        open(item);
                }
                it.view.onOptions.subscribe { view, item ->
                    if(item is DBDirectory) {
                        if(StateFiles.instance.dirsInaccessibleIds.contains(item.id)) {
                            showFolderInaccessibleDialog(item);
                            return@subscribe;
                        }

                        var sheet: BottomSheetDialog? = null;
                        sheet = UIDialogs.showSheetVertical(context, {

                        },
                            ListButton(context).withData(R.drawable.ic_trash, "Delete") {
                                sheet?.dismiss();
                                UIDialogs.showConfirmSheet(context, R.drawable.ic_trash, "Remove [${item.name}]", "Would you like to remove ${item.name} from the app?", {
                                   deleteDirectory(item.id);
                                });
                            }.withMarginBottom(5),
                            ListButton(context).withData(R.drawable.ic_scan, "Rescan") {
                                sheet?.dismiss();
                                fragment.lifecycleScope.launch(Dispatchers.IO) {
                                    val id = item.id;
                                    val dir = StateDatabase.instance.db.directoryDao().get(id);
                                    if(dir != null)
                                        StateFiles.instance.scanAndProcessDirectory(context, dir, null, false, true);
                                    else UIDialogs.appToast("Directory not found?");
                                }
                            }.withMarginBottom(5)
                        );
                    }
                    else if(item is DocumentDirectoryItem) {

                    }
                    else if(item is DocumentFileItem) {
                        if(item.track != null) {
                            item.track!!.openPlayable(fragment, true);
                        }
                    }
                }
                if(it.view is FilesFileViewHolder) {
                    it.view.onTrackChanged.subscribe { view, item ->
                        if(!buttons.isVisible && item is DocumentFileItem && item.track != null)
                            buttons.isVisible = true;
                    }
                }
            });
            val mLayoutManager = LinearLayoutManager(context)
            recycler.setLayoutManager(mLayoutManager)
            recycler.adapter = filesAdapter;
        }

        fun showFolderInaccessibleDialog(item: DBDirectory) {
            UIDialogs.showDialog(context, R.drawable.ic_folder_limited_pred, "Directory Unavailable", "Directory [${item.name}] is no longer available. Either you removed it or temporary unavailable.\nWould you like to delete it?",
                null, 0, UIDialogs.Action("Keep", {

                }, UIDialogs.ActionStyle.NONE),
                UIDialogs.Action("Delete", {
                    deleteDirectory(item.id);
                }, UIDialogs.ActionStyle.DANGEROUS));
        }

        fun deleteDirectory(id: Long) {
            fragment.lifecycleScope.launch(Dispatchers.IO) {
                StateDatabase.instance.db.directoryDao().delete(id);
                StateDatabase.instance.db.filesDao().deleteRoot(id);
                StateFiles.instance.updateFileAccessIds();
                withContext(Dispatchers.Main) {
                    updateContent();
                }
            }
        }

        fun showEmpty(show: Boolean, isRoot: Boolean) {
            if(show) {
                if(isRoot) {
                    emptyView.isVisible = true;
                    emptyView2.isVisible = false;
                }
                else {
                    emptyView.isVisible = false;
                    emptyView2.isVisible = true;
                }
            }
            else {
                emptyView.isVisible = false;
                emptyView2.isVisible = false;
            }
        }

        fun getSubDirectories(paths: List<String>): Map<String, List<IFileItem>> {
            val current = stack.lastOrNull() ?: return mapOf();
            if(current.first == null)
                return mapOf();
            val base = if(current.first is DBDirectory)
                FastDocumentFile.fromUri(context, Uri.parse((current.first as DBDirectory).path)) ?: return mapOf();
            else if(current.first is DocumentDirectoryItem)
                (current.first as DocumentDirectoryItem).getDocFile() ?: return mapOf();
            else return mapOf();

            val map = mutableMapOf<String, List<IFileItem>>();
            for(path in paths) {
                val segments = path.split("/");
                var dirFile: FastDocumentFile? = base;
                for(seg in segments) {
                    dirFile = dirFile?.findFile(seg);
                    if(dirFile == null)
                        break;
                }
                if(dirFile == null)
                    continue;

                try {
                    map[path] = DocumentDirectoryItem(dirFile)?.getFiles() ?: continue;
                }
                catch(ex: Throwable) {
                    Logger.e("FilesFragment", "Failed to parse directory: " + path + "\n" + ex.message, ex);
                }
            }
            return map;
        }

        fun updateContent(item: Pair<IFileItem?, List<IFileItem>>? = null) {
            if(item != null) {
                stack.add(item);
                filesAdapter.setData(item.second);
                updateOtherUI();

                showEmpty(item.second.isEmpty(), false);
                return;
            }

            val current = stack.removeLastOrNull();
            if(current == null || current.first == null)
                fragment.lifecycleScope.launch(Dispatchers.IO) {
                    val items = StateDatabase.instance.db.directoryDao().getAll();
                    stack.add(Pair(null, items));
                    withContext(Dispatchers.Main) {
                        filesAdapter.setData(items);
                        showEmpty(items.isEmpty(), true);
                    }
                }
            else if(current.first is DocumentDirectoryItem) {
                val childs = (current.first as DocumentDirectoryItem).getFiles();
                stack.add(Pair(current.first, childs));
                filesAdapter.setData(childs);
                showEmpty(childs.isEmpty(), false);
            }
            else if(current.first is DBDirectory) {
                val childs = (current.first as DBDirectory).getFiles(context);
                stack.add(Pair(current.first, childs));
                filesAdapter.setData(childs);
                showEmpty(childs.isEmpty(), false);
            }
            updateOtherUI();
        }

        fun getCurrentMusic(): List<DBTrack> {
            val current = stack.lastOrNull() ?: return listOf();
            return current?.second?.filter { it is DocumentFileItem && it.track != null }?.map { (it as DocumentFileItem).track!! } ?: return listOf();
        }
        fun updateOtherUI(){
            val hasMusic = stack.lastOrNull()?.second?.any { it is DocumentFileItem && it.track != null } ?: false;
            buttons.isVisible = hasMusic;
        }

        private var lastScanningSet: Long? = null;
        fun setScanning(str: String?) {
            val now = System.currentTimeMillis();
            if(str != null && lastScanningSet != null && ((now - lastScanningSet!!) < 300))
                return;
            lastScanningSet = System.currentTimeMillis();
            fragment.lifecycleScope.launch(Dispatchers.Main) {
                if(str == null)
                    progressBar.isVisible = false;
                else {
                    progressBar.isIndeterminate = true;
                    progressBar.isVisible = true;
                }
            }
        }

        fun open(item: IFileItem) {
            try {
                if (item is DBDirectory || item is DocumentDirectoryItem) {
                    val childs = if (item is DBDirectory) item.getFiles(context) else if (item is DocumentDirectoryItem) item.getFiles() else return;
                    updateContent(Pair(item, childs));
                } else if (item is DocumentFileItem) {
                    if (item.track != null) {
                        item.track!!.openPlayable(fragment);
                    } else if (item.name.endsWith(".m3u", true) || item.name.endsWith(".m3u8", true)) {
                        openPlaylist(item);
                    }
                } else {
                    UIDialogs.appToast("Not implemented yet");
                }
            }
            catch(ex: Throwable) {
                UIDialogs.appToast("Could not open directory:\n" + ex.message);
                if(item is DBDirectory) {
                    StateFiles.instance.dirsInaccessibleIds.add(item.id);
                    updateContent();
                }
            }
        }
        private fun findPlaylistTrack(file: DocumentFileItem): DBTrack? {
            val candidates = StateDatabase.instance.db.tracksDao().getAllByFileName(file.name);
            candidates.firstOrNull { it.contentUrl == file.uri.toString() }?.let { return it; };
            if (file.uri.authority == "com.android.externalstorage.documents" || file.uri.authority == "com.android.providers.media.documents") {
                val mediaUri = MediaStore.getMediaUri(context, file.uri);
                if (mediaUri != null) {
                    val mediaId = ContentUris.parseId(mediaUri);
                    candidates.firstOrNull { it.mediaStoreId == mediaId }?.let { return it; };
                }
            }
            return candidates.singleOrNull();
        }

        private fun openPlaylist(item: DocumentFileItem) {
            fragment.lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val m3u = M3UPlaylist.parse(item.docFile.readAsText(context) ?: return@launch, item.uri) ?: return@launch;
                    val requiredDirs = m3u.getRequiredSubFolders();
                    val requiredPaths = m3u.items.mapNotNull { it.relativePath }.toSet();
                    val directories = getSubDirectories(requiredDirs).toMutableMap();
                    directories[""] = stack.lastOrNull()?.second ?: emptyList();
                    val musicByPath = mutableMapOf<String, DBTrack>();
                    for ((directory, files) in directories) {
                        for (file in files.filterIsInstance<DocumentFileItem>()) {
                            val relativePath = if (directory.isEmpty()) file.name else "$directory/${file.name}";
                            if (relativePath !in requiredPaths) continue;
                            val track = findPlaylistTrack(file);
                            if (track != null) musicByPath[relativePath] = track;
                        }
                    }
                    val tracks = m3u.items.mapNotNull { musicByPath[it.relativePath] };

                    withContext(Dispatchers.Main) {
                        if (tracks.isEmpty())
                            UIDialogs.appToast("No compatible tracks in playlist.\nOnly relative audio files in sub directories allowed.");
                        else {
                            val vibe = Vibe("M3U: ${m3u.name}", ImageVariable.fromResource(R.drawable.ic_link), listOf(), listOf(), tracks);
                            vibe.openPlayable(fragment);
                        }
                    }
                } catch (ex: CancellationException) {
                    throw ex;
                } catch (ex: Exception) {
                    Logger.e("FilesFragment", "Could not open playlist ${item.name}", ex);
                    withContext(Dispatchers.Main) {
                        UIDialogs.appToast("Could not parse ${item.name}\n${ex.message}");
                    }
                }
            }
        }

        fun back() {
            val last = stack.lastOrNull();
            if(last != null)
                stack.remove(last);
            updateContent();
        }

        fun onShown(paramter: Any? = null) {
            updateContent();
        }

        private fun showHelp() {
            UIDialogs.showGuideDialog(context, fragment.lifecycleScope, listOf(
                UIDialogs.Companion.GuideItem("File Directories", "Access your media from the filesystem directly, as well as providing the app with additional folder metadata.", R.drawable.ic_files),
                UIDialogs.Companion.GuideItem("Album Thumbnails", "Adding directories that contain your media files allows for scanning for thumbnail images (eg. folder.jpg) to display in the app.", R.drawable.ic_album),
                UIDialogs.Companion.GuideItem("Playlist Files", "Playlist files (.m3u) are automatically found and synced on startup after selecting them.", R.drawable.ic_playlist_add,
                    listOf())
            ), finalText = "Ok")
        }

        private fun addDirectory() {
            StateApp.instance.activity()?.pickFolder { uri ->
                if(uri == null)
                    return@pickFolder;
                fragment.lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val doc = DocumentFile.fromTreeUri(context, uri);

                        if (doc?.name == null)
                            UIDialogs.toast("No document found?");

                        val item = DBDirectory(
                            0,
                            doc!!.name!!,
                            OffsetDateTime.now(),
                            OffsetDateTime.now(),
                            uri.toString(), false
                        );
                        val ids = StateDatabase.instance.db.directoryDao().insert(item);
                        withContext(Dispatchers.Main) {
                            updateContent();
                        }
                        if(ids.size > 0) {
                            val refetch = StateDatabase.instance.db.directoryDao().get(ids.first());
                            if(refetch != null)
                                StateFiles.instance.scanAndProcessDirectory(context, refetch, null, false, true);
                        }
                    }
                    catch(ex: Throwable) {
                        withContext(Dispatchers.Main) {
                            UIDialogs.appToast("Failed to get document:\n" + ex.message);
                            Logger.e("FilesFragment", "Failed to get document", ex);
                        }
                    }
                }
            }
        }

        fun onHide() {
            
        }
    }
}
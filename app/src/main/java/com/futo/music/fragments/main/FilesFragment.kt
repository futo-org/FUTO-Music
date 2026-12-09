package com.futo.music.fragments.main

import com.futo.music.navigatePlayback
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
import com.futo.music.fragments.MainFragView
import com.futo.music.ui.views.topbars.GeneralTopBarView
import com.futo.music.logging.Logger
import com.futo.music.models.ImageVariable
import com.futo.music.models.playable.Vibe
import com.futo.music.openPlayable
import com.futo.music.states.StateApp
import com.futo.music.states.StateDatabase
import com.futo.music.files.toDisplayPath
import com.futo.music.files.M3UPlaylistResolver
import com.futo.music.ui.views.PlaylistImportsView
import com.google.android.material.tabs.TabLayout
import android.widget.FrameLayout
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
    private var showImports = false;

    companion object { const val IMPORTABLE = "importable" }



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
        StateFiles.instance.playlistImporter.onChanged.remove(this);
        StateFiles.instance.onScanning.remove(this);
        StateFiles.instance.onScanningFinished.remove(this);
        _view = null;
    }


    override fun onBackPressed(): Boolean {
        val view = _view ?: return super.onBackPressed();

        if (showImports) return super.onBackPressed();
        if(view.stack.isEmpty() || view.stack.size == 1)
            return super.onBackPressed();

        view.back();

        return true;
    }


    class FragView(frag: FilesFragment, inflater: LayoutInflater): MainFragView<FilesFragment>(frag, inflater, R.layout.fragment_files) {

        private val tabs: TabLayout = findViewById(R.id.files_tabs);
        private val imports = PlaylistImportsView(context, StateFiles.instance.playlistImporter);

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

            findViewById<FrameLayout>(R.id.files_imports).addView(imports);
            tabs.addTab(tabs.newTab().setText(R.string.files_directories));
            tabs.addTab(tabs.newTab().setText(context.getString(R.string.files_importable, 0)));
            tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab) { showTab(tab.position == 1); }
                override fun onTabUnselected(tab: TabLayout.Tab) {}
                override fun onTabReselected(tab: TabLayout.Tab) {}
            });
            findViewById<View>(R.id.files_up).setOnClickListener { if (stack.size > 1) back(); };
            StateFiles.instance.playlistImporter.onChanged.subscribe(fragment) {
                fragment.lifecycleScope.launch(Dispatchers.Main) { refreshImports(); };
            };
            refreshImports();
            tabs.getTabAt(if (fragment.showImports) 1 else 0)?.select();
            showTab(fragment.showImports);

            val recycler = findViewById<RecyclerView>(R.id.recycler);

            recycler.addItemDecoration(VerticalSpacingDecoration(0, 100.dp(resources)));

            buttons = LinearLayout(context).apply {
                this.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
                val horizontalInset = resources.getDimensionPixelSize(R.dimen.bottom_navigation_horizontal_margin);
                setPadding(horizontalInset, 5.dp(resources), horizontalInset, 5.dp(resources));
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    val menu = fragment.activity?.findViewById<View>(R.id.home_tabs) ?: return@addOnLayoutChangeListener;
                    if (menu.width == 0) return@addOnLayoutChangeListener;
                    val menuPosition = IntArray(2);
                    val position = IntArray(2);
                    menu.getLocationOnScreen(menuPosition);
                    getLocationOnScreen(position);
                    val left = (menuPosition[0] - position[0]).coerceAtLeast(0);
                    val right = (width - left - menu.width).coerceAtLeast(0);
                    if (paddingLeft != left || paddingRight != right)
                        post { setPadding(left, paddingTop, right, paddingBottom); };
                };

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

                (buttonPlayAll.root.layoutParams as LinearLayout.LayoutParams).apply {
                    marginStart = 0;
                    marginEnd = 5.dp(resources);
                };
                (buttonShuffle.root.layoutParams as LinearLayout.LayoutParams).apply {
                    marginStart = 5.dp(resources);
                    marginEnd = 0;
                };
                this.addView(buttonPlayAll);
                this.addView(buttonShuffle);
            }
            buttons.isVisible = false;
            findViewById<LinearLayout>(R.id.container_after).addView(buttons);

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
                    it.view.onTrackChanged.subscribe { _, _ ->
                        updateOtherUI();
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
                StateFiles.instance.playlistImporter.forgetDirectory(id);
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
                    withContext(Dispatchers.Main) {
                        stack.add(Pair(null, items));
                        updateOtherUI();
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
        private fun refreshImports() {
            tabs.getTabAt(1)?.text = context.getString(R.string.files_importable, StateFiles.instance.playlistImporter.getImportablePlaylists().size);
            imports.refresh();
        }

        private fun showTab(importable: Boolean) {
            fragment.showImports = importable;
            findViewById<View>(R.id.files_imports).isVisible = importable;
            findViewById<View>(R.id.files_content).isVisible = !importable;
            findViewById<View>(R.id.files_location).isVisible = !importable;
            findViewById<View>(R.id.files_add_directory).isVisible = !importable && stack.lastOrNull()?.first == null;
        }

        fun updateOtherUI(){
            val current = stack.lastOrNull()?.first;
            findViewById<View>(R.id.files_add_directory).isVisible = !fragment.showImports && current == null;
            val fallback = stack.mapNotNull { it.first?.name }.joinToString("/");
            findViewById<TextView>(R.id.files_current_directory).text =
                current?.path?.toDisplayPath(fallback) ?: context.getString(R.string.files_selected_directories);
            findViewById<View>(R.id.files_up).apply {
                isEnabled = stack.size > 1;
                alpha = if (isEnabled) 1f else 0.3f;
            };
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
        private fun openPlaylist(item: DocumentFileItem) {
            fragment.lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val parent = stack.lastOrNull()?.first?.path ?: return@launch;
                    val result = M3UPlaylistResolver.resolve(context, item.uri.toString(), parent);
                    val tracks = result.tracks;

                    withContext(Dispatchers.Main) {
                        if (tracks.isEmpty())
                            UIDialogs.appToast("No compatible tracks in playlist.\nOnly relative audio files in sub directories allowed.");
                        else {
                            val vibe = Vibe("M3U: ${result.name}", ImageVariable.fromResource(R.drawable.ic_link), listOf(), listOf(), tracks);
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
            if (paramter == IMPORTABLE) tabs.getTabAt(1)?.select();
            refreshImports();
            updateContent();
        }

        private fun showHelp() {
            UIDialogs.showGuideDialog(context, fragment.lifecycleScope, listOf(
                UIDialogs.Companion.GuideItem("File Directories", "Access your media from the filesystem directly, as well as providing the app with additional folder metadata.", R.drawable.ic_files),
                UIDialogs.Companion.GuideItem("Album Thumbnails", "Adding directories that contain your media files allows for scanning for thumbnail images (eg. folder.jpg) to display in the app.", R.drawable.ic_album),
                UIDialogs.Companion.GuideItem("Playlist Files", context.getString(R.string.playlist_import_help), R.drawable.ic_playlist_add,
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
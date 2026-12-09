package com.futo.music.activities

import android.view.MotionEvent
import com.futo.music.ui.views.playback.PlaybackSheetLayout
import com.futo.music.ui.views.playback.PlaybackPeekView
import android.animation.Animator
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.Intent.FLAG_ACTIVITY_NEW_TASK
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.view.ViewPropertyAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.window.OnBackInvokedDispatcher
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.database.getStringOrNull
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.futo.music.R
import com.futo.music.navigatePlayback
import com.futo.music.RootInsetsController
import com.futo.music.UIDialogs
import com.futo.music.UIDialogs.ActionStyle
import com.futo.music.constructs.Event1
import com.futo.music.fragments.bottom.MenuBottomBarFragment
import com.futo.music.fragments.main.ArtistFragment
import com.futo.music.fragments.main.ContentsFragment
import com.futo.music.fragments.main.HomeFragment
import com.futo.music.fragments.main.MainFragment
import com.futo.music.fragments.main.NotificationOverlayView
import com.futo.music.fragments.main.PlaybackFragment
import com.futo.music.fragments.main.SearchFragment
import com.futo.music.fragments.main.SetupFragment
import com.futo.music.fragments.top.GeneralTopBarFragment
import com.futo.music.fragments.top.NavigationTopBarFragment
import com.futo.music.fragments.top.TopFragment
import com.futo.music.logging.Logger
import com.futo.music.logic.PlayerManager
import com.futo.music.models.playable.IPlayable
import com.futo.music.services.PlaybackService
import com.futo.music.states.AnnouncementType
import com.futo.music.states.StateAnnouncement
import com.futo.music.states.StateApp
import com.futo.music.states.StateDatabase
import com.futo.music.states.StateLibrary
import com.futo.music.states.StateQueue
import com.futo.music.ui.views.playback.PlayableOptionOverlay
import com.futo.music.ui.views.toasts.ToastView
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.PrintWriter
import java.io.StringWriter
import java.lang.reflect.InvocationTargetException
import java.util.LinkedList
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.reflect.KClassifier
import androidx.core.graphics.drawable.toDrawable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.updateLayoutParams
import com.bumptech.glide.RequestBuilder
import com.futo.music.BuildConfig
import com.futo.music.Constants
import com.futo.music.fragments.main.AlbumFragment
import com.futo.music.fragments.main.BuyFragment
import com.futo.music.fragments.main.FilesFragment
import com.futo.music.fragments.main.PlaylistFragment
import com.futo.music.fragments.main.RatingsListFragment
import com.futo.music.fragments.main.SettingsFragment
import com.futo.music.models.ImageVariable
import com.futo.music.models.playable.Album
import com.futo.music.models.playable.Artist
import com.futo.music.models.playable.Track
import com.futo.music.states.SessionAnnouncement
import com.futo.music.states.PlaylistScanResult
import com.futo.music.states.StateFiles
import com.futo.music.states.StatePayment
import com.futo.music.storage.file.FragmentedStorage
import com.futo.music.storage.file.StringStorage
import com.futo.music.toGradientDrawable
import com.futo.music.toHumanBytesSize
import com.futo.music.updater.Updater
import com.google.android.material.bottomsheet.BottomSheetBehavior
import kotlinx.coroutines.DelicateCoroutinesApi
import java.io.BufferedWriter
import java.io.File
import kotlin.system.measureTimeMillis

class MainActivity : AppCompatActivity() {

    private lateinit var _rootView: ConstraintLayout;
    private lateinit var _playbackSheet: PlaybackSheetLayout;
    private var _playbackUnderlay: MainFragment? = null;
    private var _openingPlayerFromDrag = false;
    private var _finishingPlayerCollapse = false;
    private var _restoringPlayerUnderlay = false;

    private lateinit var _fragContainerTopBar: FragmentContainerView;
    private lateinit var _fragContainerMain: FragmentContainerView;
    private lateinit var _fragContainerBotBar: FragmentContainerView;

    private lateinit var _fragContainerSheet: FragmentContainerView;
    private lateinit var _containerSheet: FrameLayout;
    lateinit var overlay_container: FrameLayout;
    private lateinit var _sheetBehavior: BottomSheetBehavior<FrameLayout>;
    private var _sheetCloseHandler: (()->Unit)? = null;

    private lateinit var _toastView: ToastView;
    private lateinit var _overlayPlayable: PlayableOptionOverlay;

    private lateinit var _backgroundTop: ImageView;
    private lateinit var _backgroundBottom: ImageView;
    private var _backgroundsDisposed = false;
    private val canUpdateBackgrounds: Boolean
        get() = !_backgroundsDisposed && !isFinishing && !isDestroyed;

    //Topbar
    private val _fragTopGeneral = GeneralTopBarFragment();
    private val _fragTopNavigation = NavigationTopBarFragment();

    //BottomBar
    private val _fragBotMenu = MenuBottomBarFragment();

    private val _fragHome = HomeFragment();
    private val _fragSearch = SearchFragment();
    private val _fragContents = ContentsFragment();
    private val _fragPlayer = PlaybackFragment();
    private val _fragNotifs = NotificationOverlayView.Frag();
    private val _fragArtist = ArtistFragment();
    private val _fragAlbum = AlbumFragment();
    private val _fragPlaylist = PlaylistFragment();
    private val _fragSettings = SettingsFragment();
    private val _fragRatingsList = RatingsListFragment();
    private val _fragFiles = FilesFragment();
    private val _fragBuy = BuyFragment();

    //Main

    private lateinit var _rootInsetsController: RootInsetsController

    private var _updater: Updater? = null;

    private val _queue: LinkedList<Pair<MainFragment, Any?>> = LinkedList();
    var fragCurrent: MainFragment? = null; private set;
    private var _parameterCurrent: Any? = null;
    private var _refresher: (()->Unit)? = null

    var fragBeforeOverlay: MainFragment? = null; private set;

    val onNavigated = Event1<MainFragment>();

    var isConnectedTop: Boolean = false;

    var isSyncing: Boolean = false
        private set;

    val fragmentsMain = mapOf<KClassifier, FragmentDefinition>(
        Pair(HomeFragment::class, FragmentDefinition(null, _fragBotMenu, { _fragHome }, connectTop = true)),
        Pair(SearchFragment::class, FragmentDefinition(null, _fragBotMenu, { _fragSearch })),
        Pair(ContentsFragment::class, FragmentDefinition(null, _fragBotMenu, { _fragContents })),
        Pair(PlaybackFragment::class, FragmentDefinition(null, null, { _fragPlayer }, animExit = R.anim.slide_down)),
        Pair(NotificationOverlayView.Frag::class, FragmentDefinition(null, null, { _fragNotifs })),
        Pair(ArtistFragment::class, FragmentDefinition(null, _fragBotMenu, { _fragArtist })),
        Pair(AlbumFragment::class, FragmentDefinition(null, _fragBotMenu, { _fragAlbum })),
        Pair(PlaylistFragment::class, FragmentDefinition(null, _fragBotMenu, { _fragPlaylist })),
        Pair(SettingsFragment::class, FragmentDefinition(null, null, { _fragSettings })),
        Pair(RatingsListFragment::class, FragmentDefinition(_fragTopNavigation, _fragBotMenu, { _fragRatingsList })),
        Pair(FilesFragment::class, FragmentDefinition(null, _fragBotMenu, { _fragFiles })),
        Pair(BuyFragment::class, FragmentDefinition(_fragTopNavigation, _fragBotMenu, { _fragBuy }))
    );

    init {
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            val writer = StringWriter();

            var excp = throwable;
            Logger.e("Application", "Uncaught", excp);

            //Resolve invocation chains
            while (excp is InvocationTargetException || excp is java.lang.RuntimeException) {
                val before = excp;

                if (excp is InvocationTargetException)
                    excp = excp.targetException ?: excp.cause ?: excp;
                else if (excp is java.lang.RuntimeException)
                    excp = excp.cause ?: excp;

                if (excp == before)
                    break;
            }
            writer.write((excp.message ?: "Empty error") + "\n\n");
            excp.printStackTrace(PrintWriter(writer));
            val message = writer.toString();
            Logger.e(TAG, message, excp);

            val exIntent = Intent(this, ExceptionActivity::class.java);
            exIntent.addFlags(FLAG_ACTIVITY_NEW_TASK);
            exIntent.putExtra(ExceptionActivity.EXTRA_STACK, message);
            startActivity(exIntent);

            Runtime.getRuntime().exit(0);
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data);

    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen();
        super.onCreate(savedInstanceState);

        if(resources.configuration.smallestScreenWidthDp < 600)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;

        enableEdgeToEdge(
            navigationBarStyle = SystemBarStyle.light(
                Color.TRANSPARENT, Color.TRANSPARENT
            )
        )

        StateApp.instance.registerContext(this);
        StateApp.instance.registerScope(lifecycleScope);

        lifecycleScope.launch(Dispatchers.IO) {
            StateQueue.instance.restoreQueue(this@MainActivity);


            val allThumbs = StateDatabase.instance.db.directoryThumbDao().getAll();
            StateFiles.instance.prefillThumbnails(allThumbs);
        }

        setContentView(R.layout.activity_main);

        _rootView = findViewById(R.id.rootView);
        _fragContainerTopBar = findViewById(R.id.fragment_top_bar);
        _fragContainerMain = findViewById(R.id.fragment_main);
        _fragContainerBotBar = findViewById(R.id.fragment_bottom_bar);
        _fragContainerSheet = findViewById(R.id.overlay_sheet_fragment);
        _containerSheet = findViewById(R.id.overlay_sheet);
        overlay_container = findViewById(R.id.overlay_container);
        _toastView = findViewById(R.id.toast_view);
        _overlayPlayable = findViewById(R.id.overlay_playable)

        _playbackSheet = findViewById(R.id.playback_sheet);
        _playbackSheet.canStartDrag = { _fragPlayer.canStartSheetDrag(it.rawX, it.rawY) };
        _playbackSheet.onMinimized = {
            if (fragCurrent === _fragPlayer && !supportFragmentManager.isStateSaved) {
                _finishingPlayerCollapse = true;
                try { closeSegment(); } finally { _finishingPlayerCollapse = false; }
            }
        };

        _backgroundTop = findViewById(R.id.image_background_top);
        _backgroundTop.post {
            _backgroundTop.pivotY = 0f;
        }
        _backgroundBottom = findViewById(R.id.image_background_bottom);
        _backgroundBottom.post {
            _backgroundBottom.pivotY = _backgroundBottom.height.toFloat();
        }

        _sheetBehavior = BottomSheetBehavior<FrameLayout>.from(_containerSheet);
        _sheetBehavior.state = BottomSheetBehavior.STATE_HIDDEN;
        _sheetBehavior.addBottomSheetCallback(object: BottomSheetBehavior.BottomSheetCallback() {
            override fun onStateChanged(sheet: View, state: Int) {
                when(state) {
                    BottomSheetBehavior.STATE_EXPANDED -> {}
                    BottomSheetBehavior.STATE_COLLAPSED -> {
                        Logger.i(TAG, "Sheet closed");
                        _sheetCloseHandler?.invoke();
                    }
                    BottomSheetBehavior.STATE_DRAGGING -> {}
                }
            }
            override fun onSlide(p0: View, p1: Float) {

            }
        });

        _rootInsetsController = RootInsetsController.attach(this, _rootView);
        _rootInsetsController.setLightSystemBarAppearance(lightStatus = false, lightNav = false);
        _rootInsetsController.onPaddingChanged.subscribe { top, bottom ->
            _playbackSheet.setContentInsets(_rootView.paddingLeft, top, _rootView.paddingRight, bottom);
            findViewById<ImageView>(R.id.image_background_top).updateLayoutParams {
                if(this is ViewGroup.MarginLayoutParams) {
                    this.topMargin = top * -1;
                }
            }
            findViewById<ImageView>(R.id.image_background_bottom).updateLayoutParams {
                if(this is ViewGroup.MarginLayoutParams) {
                    this.bottomMargin = bottom * -1;
                }
            }
        }

        for(frag in fragmentsMain) {
            frag.value.get().topBar = frag.value.topbar;
            frag.value.get().botBar = frag.value.botbar;
        }

        _fragTopGeneral.setTitleLongPress {
            UIDialogs.showDialogVertical(this, 0, false, "Hidden Menu", "Some hidden options for testing", null, null, null, -1,
                UIDialogs.Action("Rescan", {
                    sync(true)
                }, ActionStyle.PRIMARY));
        }

        createPlayer {
            it.subscribe("main", object: PlayerManager.Listener {
                override fun onPlayingChanged(isPlaying: Boolean) {

                }

                override fun onMediaItemChanged(player: Player, mediaItem: MediaItem?, reason: Int) {
                    if(mediaItem != null) {
                        val id = mediaItem.mediaId.toLongOrNull()
                        if(id != null && id > 0) {
                            lifecycleScope.launch(Dispatchers.IO) {
                                try {
                                    StateDatabase.instance.setPlayedTrack(id);
                                } catch (ex: Throwable) {
                                    Logger.e(TAG, "Failed to update played date for track", ex);
                                }
                            }
                        }
                    }
                }

                override fun onMediaMetadataChanged(player: Player, mediaMetadata: MediaMetadata?) {

                }

                override fun onMediaClose() {
                }

                override fun onProgressChanged(progressMs: Long, contentLengthMs: Long) {

                }
            });

            _fragPlayer.setPlayer(it);
            _fragBotMenu.setPlayer(it);
        }


        fragCurrent?.onShown(null, false);


        hasAudioPermission {
            if(it) {
                val startUpFrag = _fragHome;
                val startUpBot = _fragBotMenu;

                fragCurrent = startUpFrag;

                supportFragmentManager.beginTransaction()
                    //.replace(R.id.fragment_top_bar, _fragTopGeneral)
                    .replace(R.id.fragment_main, startUpFrag)
                    .replace(R.id.fragment_bottom_bar, startUpBot)
                    .commitNow();

                _fragTopGeneral.onShowFragment(startUpFrag);
                startUpFrag.onShown(null, false);
                onNavigated.emit(_fragHome);

                if(startUpBot is MenuBottomBarFragment)
                    startUpBot.updateBottomMenuState(_fragHome)

                val definitionNew = fragmentsMain.values.find { it.get() == _fragHome };
                if(isConnectedTop != definitionNew?.connectTop) {
                    isConnectedTop = !isConnectedTop;
                    if(isConnectedTop) {
                        val constraintSet = ConstraintSet();
                        constraintSet.clone(_rootView);
                        constraintSet.connect(R.id.fragment_main, ConstraintSet.TOP, ConstraintSet.PARENT_ID,ConstraintSet.TOP, 0);
                        constraintSet.applyTo(_rootView);
                    }
                    else {
                        val constraintSet = ConstraintSet();
                        constraintSet.clone(_rootView);
                        constraintSet.connect(R.id.fragment_main, ConstraintSet.TOP, R.id.fragment_top_bar,ConstraintSet.BOTTOM, 0);
                        constraintSet.applyTo(_rootView);
                    }
                }

                sync();
            }
            else {
                val setupFrag = SetupFragment();
                fragCurrent = setupFrag;
                supportFragmentManager.beginTransaction()
                    .replace(R.id.fragment_main, setupFrag)
                    .commitNow();
            }
        }


        if(Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                handleBack();
            }
        }
        else
            onBackPressedDispatcher.addCallback {
                handleBack();
            }

        if(true) //TODO: !IS_PLAYSTORE
        {
            _updater = Updater(
                Constants.getApkUrl(),
                Constants.getVersionUrl(),
                Constants.getChangelogUrl(),
                File(this.filesDir, Constants.FILE_UPDATING));
            checkForUpdate(false);
        }

        val store = FragmentedStorage.get<StringStorage>("showedAlpha");
        if(store.value != "v1") {
            store.setAndSave("v1");
            showAlphaNotice();
        }

        StateLibrary.instance.onSyncCompleted.subscribe {
            getFragment<HomeFragment>()?.clearCache()
        }
    }

    override fun onPause() {
        if (this::_playbackSheet.isInitialized) _playbackSheet.finishMotion();
        super.onPause();
    }

    override fun onDestroy() {
        if (this::_playbackSheet.isInitialized) _playbackSheet.close();
        _backgroundsDisposed = true;
        if (this::_backgroundTop.isInitialized)
            cancelBackgroundAnimation(_backgroundTop);
        if (this::_backgroundBottom.isInitialized)
            cancelBackgroundAnimation(_backgroundBottom);
        _lastTopAnimation = null;
        _lastBottomAnimation = null;
        super.onDestroy();

        StateLibrary.instance.onSyncCompleted.remove(this);
    }

    val requestUnknownInstallUnknownLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        try {

            val existingAnnouncement = StateAnnouncement.instance.getVisibleAnnouncements().find { it.id.startsWith("update_installing_") };
            if(existingAnnouncement != null)
                StateAnnouncement.instance.closeAnnouncement(existingAnnouncement.id);

            StateAnnouncement.instance.registerAnnouncementSession(SessionAnnouncement(
                "update_installing_" + UUID.randomUUID().toString(),
                "Installing Update..", "You have to approve the update.", AnnouncementType.ONGOING,
                icon = ImageVariable.fromResource(R.mipmap.ic_launcher),
            ).withProgress());
            _updater?.install(this);
        }catch(ex: Throwable) {
            UIDialogs.appToast("Failed to resume install process:\n" + ex.message);
        }
    };

    fun showAlphaNotice() {
        UIDialogs.showAlphaDialog(this, lifecycleScope);
    }

    fun getUpdater(): Updater?{
        return _updater;
    }
    @OptIn(DelicateCoroutinesApi::class)
    fun checkForUpdate(skipDownloadQuery: Boolean) {
        if(BuildConfig.IS_PLAYSTORE_BUILD)
            return;

        fun downloadUpdate(version: Int) {
            val announcement = SessionAnnouncement(
                "update_downloading_" + UUID.randomUUID().toString(),
                "Downloading Update (v${version})", "Downloading..", AnnouncementType.ONGOING,
                icon = ImageVariable.fromResource(R.mipmap.ic_launcher)
            );
            announcement.progressText = "Downloading..";
            announcement.progress = 0.0;
            StateAnnouncement.instance.registerAnnouncementSession(announcement);
            //GlobalScope used to continue outside of the lifecycle for now.
            GlobalScope.launch(Dispatchers.IO) {
                try {
                    _updater?.download { total, progress, percentage ->
                        lifecycleScope.launch(Dispatchers.Main) {
                            announcement.setProgress(
                                percentage,
                                "${progress.toHumanBytesSize(false)}/${total.toHumanBytesSize(false)}"
                            );
                        }
                    }
                    withContext(Dispatchers.Main) {
                        StateAnnouncement.instance.closeAnnouncement(
                            announcement.id
                        );
                        StateAnnouncement.instance.registerAnnouncement(
                            "update_install_" + UUID.randomUUID().toString(),
                            "Update ready to be installed (v$version)",
                            "This may require permissions.", AnnouncementType.SESSION,
                            icon = ImageVariable.fromResource(R.mipmap.ic_launcher),
                            actionButton = "Install",
                            action = {
                                StateAnnouncement.instance.closeAnnouncement(it.id);
                                StateAnnouncement.instance.registerAnnouncementSession(SessionAnnouncement(
                                    "update_installing_" + UUID.randomUUID().toString(),
                                    "Installing Update (v${version})..", "You have to approve the update.", AnnouncementType.ONGOING,
                                    icon = ImageVariable.fromResource(R.mipmap.ic_launcher),
                                ).withProgress());
                                _updater?.install(this@MainActivity);
                            })
                    }
                }
                catch(ex: Throwable) {
                    Logger.e(TAG, "Update download failed", ex);
                    StateAnnouncement.instance.closeAnnouncement(announcement.id);
                    StateAnnouncement.instance.registerAnnouncement(
                        "update_downloading_error_" + UUID.randomUUID().toString(),
                        "Update Download Failed ($version)", ex.message ?: "", AnnouncementType.SESSION,
                        actionButton = "Re-download",
                        action = {
                            StateAnnouncement.instance.closeAnnouncement(it.id);
                            downloadUpdate(version);
                        });
                }
            }
        }

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val updateVersion = _updater?.hasUpdate(BuildConfig.VERSION_CODE);
                if (updateVersion != null) {
                    if(!skipDownloadQuery) {
                        val changelog = _updater?.getChangelog(updateVersion);
                        StateAnnouncement.instance.registerAnnouncement(
                            "update_download_" + UUID.randomUUID().toString(),
                            "New update available (v${updateVersion})",
                            "Download the update", AnnouncementType.SESSION,
                            icon = ImageVariable.fromResource(R.mipmap.ic_launcher),
                            actionButton = "Download",
                            action = {
                                StateAnnouncement.instance.deleteAnnouncement(it.id);
                                downloadUpdate(updateVersion);
                            },
                            actionButton2 = if(changelog != null) "Changelog" else null,
                            action2 = if(changelog != null)  {{
                                UIDialogs.showChangelog(this@MainActivity, updateVersion, changelog);
                            }} else null);
                    }
                    else
                        downloadUpdate(updateVersion);
                }
            }
            catch(ex: Throwable) {
                Logger.e(TAG, "Update version check failed", ex);
            }
        }
    }

    fun sync(force: Boolean = false, quick: Boolean = true, after: (()->Unit)? = null) {
        lifecycleScope.launch(Dispatchers.IO) {
            if(isSyncing)
                return@launch;
            val playlistScan = PlaylistScanResult();
            var shouldSync = force || StateLibrary.instance.requireSync(this@MainActivity);
            var shouldScanDeleted = false;

            if(!shouldSync) {
                val countDB = StateDatabase.instance.getTrackCount();
                val countMS = StateLibrary.instance.getTrackCount(this@MainActivity);
                shouldSync = countDB < countMS;
                shouldScanDeleted = countDB > countMS;
            }
            if(shouldSync) {
                isSyncing = true;
                val announce = StateAnnouncement.instance.registerLoading("Scanning for media", "Importing new music from your phone", ImageVariable.fromResource(R.drawable.ic_scan),
                    "importing", true);
                UIDialogs.appToast("We're importing your music!\nGive us a minute.")
                try {
                    val results = if(quick)
                        StateLibrary.instance.syncDatabaseQuick(applicationContext, { max, progress, type, text ->
                            if (max > 0) {
                                announce.setProgress(progress.toDouble() / max, text);
                            }
                        });
                    else
                        StateLibrary.instance.syncDatabase(applicationContext, { max, progress, type, text ->
                            if (max > 0) {
                                announce.setProgress(progress.toDouble() / max, text);
                            }
                        });

                    var alreadyScanned = mutableListOf<Long>();
                    for(rescan in results.rescanIds) {
                        val time = measureTimeMillis {
                            try {
                                val db = StateDatabase.instance.db.directoryDao().get(rescan);
                                Logger.i(TAG, "Rescanning ${db?.name}")
                                if (db != null) {
                                    StateFiles.instance.scanAndProcessDirectory(applicationContext, db, null, true, playlistScan = playlistScan);
                                    alreadyScanned.add(db.id);
                                }
                            } catch (ex: Throwable) {
                                Logger.e(TAG, "Rescan failed for ${rescan}", ex);
                            }
                        }
                        Logger.i(TAG, "Rescan of ${rescan} took ${time}ms");
                    }
                    val allDirs = StateDatabase.instance.db.directoryDao().getAll();
                    for(dir in allDirs) {
                        try {
                            if(alreadyScanned.contains(dir.id))
                                continue;
                            val namesToSearch = HashSet(results.newFileNames);
                            StateFiles.instance.scanAndProcessDirectory(applicationContext, dir, namesToSearch, true, true, playlistScan);
                        }
                        catch(ex: Throwable) {
                            Logger.e(TAG, "Failed to scan-added ${dir.name}", ex);
                        }
                    }

                    after?.invoke();

                    StateAnnouncement.instance.deleteAnnouncement(announce.id);
                    StateAnnouncement.instance.registerAnnouncement("import-success-" + UUID.randomUUID().toString() , "Import Success", "Imported ${results.albums} albums (${results.albumsNew} new), ${results.artists} artists (${results.artistsNew} new), ${results.tracks} tracks (${results.tracksNew} new)", AnnouncementType.SESSION);
                    StateApp.instance.refreshHome();
                }
                catch(ex: Throwable) {
                    Logger.e(TAG, "Import failed", ex);
                    StateAnnouncement.instance.deleteAnnouncement(announce.id);
                    StateAnnouncement.instance.registerAnnouncement("import-failed-" + UUID.randomUUID().toString(), "Import failed", ex.message ?: "", AnnouncementType.SESSION);
                }
                finally {
                    isSyncing = false;
                }
            }
            else if(shouldScanDeleted) {
                val deleted = StateLibrary.instance.syncDatabaseDeleted(applicationContext);
                if (deleted.first > 0) {
                    StateAnnouncement.instance.registerAnnouncement(
                        "import-deleted-" + UUID.randomUUID().toString(),
                        "Tracks removed",
                        "Removed ${deleted} tracks as they were not found on your device",
                        AnnouncementType.SESSION
                    );
                    for(rescan in deleted.second) {
                        val time = measureTimeMillis {
                            try {
                                val db = StateDatabase.instance.db.directoryDao().get(rescan);
                                Logger.i(TAG, "Rescanning ${db?.name}")
                                if (db != null) {
                                    StateFiles.instance.scanAndProcessDirectory(applicationContext, db, null, true, playlistScan = playlistScan);
                                }
                            } catch (ex: Throwable) {
                                Logger.e(TAG, "Rescan failed for ${rescan}", ex);
                            }
                        }
                        Logger.i(TAG, "Rescan of ${rescan} took ${time}ms");
                    }
                }
            }
            StateFiles.instance.scanPlaylistFiles(applicationContext, playlistScan);
            StateFiles.instance.playlistImporter.processScannedPlaylists(applicationContext, playlistScan.playlists);
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        _rootInsetsController.onConfigurationChanged();
    }

    override fun onBackPressed() {
        handleBack();
    }

    private val _backgroundTransitionDuration = 1000L;
    private var _lastTopAnimation: ViewPropertyAnimator? = null;
    fun setBackgroundTopGradient(color: Int, heightScale: Float = 0.5f, opacity: Float = 1.0f)
            = setBackgroundTop(color.toGradientDrawable(Color.BLACK,
        GradientDrawable.Orientation.TOP_BOTTOM), heightScale, opacity)
    fun setBackgroundTop(drawable: Drawable, heightScale: Float = 1f, opacity: Float = 1f, glideBuilder: ((RequestBuilder<Drawable>)->RequestBuilder<Drawable>)? = null) {
        if (!canUpdateBackgrounds) return;
        cancelBackgroundAnimation(_backgroundTop);


        if(drawable is BitmapDrawable && _backgroundTop.scaleY != heightScale) {
            _lastTopAnimation = _backgroundTop.animate()
                .alpha(0f)
                .setDuration(_backgroundTransitionDuration / 2)
                .setListener(object: Animator.AnimatorListener {
                    override fun onAnimationCancel(p0: Animator) { }
                    override fun onAnimationEnd(p0: Animator) {
                        _lastTopAnimation?.setListener(null);
                        Logger.i(TAG, "setBackgroundTop clear animation ended");
                        _backgroundTop.scaleY = heightScale;
                        _backgroundTop.setBackgroundColor(Color.BLACK);
                        setBackgroundTop(drawable, heightScale, opacity, glideBuilder);
                    }
                    override fun onAnimationRepeat(p0: Animator) {}
                    override fun onAnimationStart(p0: Animator) {}
                })
                .let {
                    it.start();
                    return@let it;
                }
        }
        else {
            var builder =  Glide.with(_backgroundTop)
                .load(drawable);

            if(glideBuilder != null)
                builder = glideBuilder(builder);
            builder
                .transition(DrawableTransitionOptions.withCrossFade())
                .into(_backgroundTop);
            if(_backgroundTop.scaleY != heightScale || _backgroundTop.alpha != opacity)
                _lastTopAnimation = _backgroundTop.animate()
                    .scaleY(heightScale)
                    .setDuration(_backgroundTransitionDuration)
                    .alpha(opacity)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .let {
                        it.start();
                        return@let it;
                    }
        }
    }
    fun setBackgroundTopColor(color: Int, heightScale: Float = 1f) {
        if (!canUpdateBackgrounds) return;
        if(heightScale == 0f && color == Color.BLACK) {
            hideBackgroundTop();
        }
        else {
            cancelBackgroundAnimation(_backgroundTop);
            Glide.with(_backgroundTop)
                .load(color.toDrawable())
                .transition(DrawableTransitionOptions.withCrossFade())
                .into(_backgroundTop);

            _lastTopAnimation = _backgroundTop.animate()
                .scaleY(heightScale)
                .setDuration(500)
                .alpha(1f)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .let {
                    it.start();
                    return@let it;
                }
        }
    }
    fun hideBackgroundTop() {
        if (!canUpdateBackgrounds) return;
        cancelBackgroundAnimation(_backgroundTop);
        if(_backgroundTop.scaleY != 0f) {
            if(_backgroundTop.scaleY <= 0.5f) {
                _backgroundTop.animate()
                    .scaleY(0f)
                    .alpha(0f)
                    .setListener(object : Animator.AnimatorListener {
                        override fun onAnimationCancel(p0: Animator) {}
                        override fun onAnimationEnd(p0: Animator) {
                            _lastTopAnimation?.setListener(null);
                            _backgroundTop.setBackgroundColor(Color.BLACK);
                        }

                        override fun onAnimationRepeat(p0: Animator) {}
                        override fun onAnimationStart(p0: Animator) {}
                    })
                    .setDuration(_backgroundTransitionDuration)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .start();
            }
            else {
                _backgroundTop.animate()
                    .alpha(0f)
                    .setListener(object : Animator.AnimatorListener {
                        override fun onAnimationCancel(p0: Animator) {}
                        override fun onAnimationEnd(p0: Animator) {
                            _lastTopAnimation?.setListener(null);
                            _backgroundTop.scaleY = 0f;
                            _backgroundTop.setBackgroundColor(Color.BLACK);
                        }

                        override fun onAnimationRepeat(p0: Animator) {}
                        override fun onAnimationStart(p0: Animator) {}
                    })
                    .setDuration(_backgroundTransitionDuration)
                    .setInterpolator(AccelerateDecelerateInterpolator())
                    .start();
            }
        }
    }
    private var _lastBottomAnimation: ViewPropertyAnimator? = null;
    fun setBackgroundBottomGradient(color: Int, heightScale: Float = 0.5f, opacity: Float = 1f)
        = setBackgroundBottom(android.graphics.Color.TRANSPARENT.toGradientDrawable(color,
        GradientDrawable.Orientation.TOP_BOTTOM), heightScale, opacity)
    fun setBackgroundBottom(drawable: Drawable, heightScale: Float = 1f, opacity: Float = 1f) {
        if (!canUpdateBackgrounds) return;
        cancelBackgroundAnimation(_backgroundBottom);
        Glide.with(_backgroundBottom)
            .load(drawable)
            .transition(DrawableTransitionOptions.withCrossFade())
            .into(_backgroundBottom);

       _lastBottomAnimation =  _backgroundBottom.animate()
            .scaleY(heightScale)
            .setDuration(_backgroundTransitionDuration)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .alpha(opacity)
            .let {
                it.start();
                return@let it;
            }
    }
    fun setBackgroundBottomColor(color: Int, heightScale: Float = 1f) {
        if (!canUpdateBackgrounds) return;
        if(heightScale == 0f && color == Color.BLACK) {
            hideBackgroundBottom();
        }
        else {
            cancelBackgroundAnimation(_backgroundBottom);
            Glide.with(_backgroundBottom)
                .load(color.toDrawable())
                .transition(DrawableTransitionOptions.withCrossFade())
                .into(_backgroundBottom);
            _lastBottomAnimation = _backgroundBottom.animate()
                .scaleY(heightScale)
                .setDuration(_backgroundTransitionDuration)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .let {
                    it.start();
                    return@let it;
                }
        }
    }
    fun hideBackgroundBottom() {
        if (!canUpdateBackgrounds) return;
        cancelBackgroundAnimation(_backgroundBottom);
        if(_backgroundBottom.scaleY != 0f)
            _lastBottomAnimation = _backgroundBottom.animate()
                .scaleY(0f)
                .alpha(0f)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .setListener(object: Animator.AnimatorListener {
                    override fun onAnimationCancel(p0: Animator) { }
                    override fun onAnimationEnd(p0: Animator) {
                        _lastBottomAnimation?.setListener(null);
                        _backgroundBottom.setBackgroundColor(Color.BLACK);
                    }
                    override fun onAnimationRepeat(p0: Animator) {}
                    override fun onAnimationStart(p0: Animator) {}
                })
                .setDuration(500)
                .let {
                    it.start();
                    return@let it;
                }
    }

    private fun cancelBackgroundAnimation(view: ImageView) {
        // Cancellation also invokes onAnimationEnd; detach it before it can start an obsolete load.
        view.animate().setListener(null).cancel();
    }


    fun handleBack() {
        Logger.i(TAG, "onBackPressed")

        if(_overlayPlayable.isVisible) {
            _overlayPlayable.hide();
            return;
        }

        if (fragCurrent?.onBackPressed() ?: false)
            return;

        if (!(fragCurrent?.onBackPressed() ?: true))
            closeSegment();

    }


    //#region Navigation
    fun refresh() {
        if(fragCurrent is HomeFragment)
            StateApp.instance.refreshHome();
        val currentMain = fragCurrent;
        val currentParams = _parameterCurrent;
        if(currentMain != null) {
            if(_refresher != null)
                _refresher?.invoke();
            else
                navigate(currentMain, currentParams, false, false, true);
        }
    }

    inline fun <reified T : Fragment> navigate(parameter: Any? = null, withHistory: Boolean = true, isBack: Boolean = false, forceReload: Boolean = false) {
        val fragment = getFragment<T>();
        if(fragment is MainFragment)
            navigate(fragment, parameter, withHistory, isBack, forceReload = forceReload);
    }
    fun dragPlayerFromMini(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            _openingPlayerFromDrag = true;
            try { navigate<PlaybackFragment>(); }
            finally { _openingPlayerFromDrag = false; }
        }
        if (fragCurrent === _fragPlayer) _playbackSheet.dragFromMini(event);
    }

    private fun usePlaybackBackgrounds(playback: Boolean) {
        cancelBackgroundAnimation(_backgroundTop);
        cancelBackgroundAnimation(_backgroundBottom);
        _backgroundTop = findViewById(if (playback) R.id.playback_background_top else R.id.image_background_top);
        _backgroundBottom = findViewById(if (playback) R.id.playback_background_bottom else R.id.image_background_bottom);
        _backgroundTop.pivotY = 0f;
        _backgroundBottom.pivotY = _backgroundBottom.height.toFloat();
    }

    private fun setPlayerUnderlayAccessible(accessible: Boolean) {
        val importance = if (accessible) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
        _fragContainerMain.importantForAccessibility = importance;
        _fragContainerTopBar.importantForAccessibility = importance;
        _fragContainerBotBar.importantForAccessibility = importance;
    }

    fun toggleFiles() {
        if (fragCurrent is FilesFragment)
            closeSegment();
        else
            navigate<FilesFragment>();
    }

    fun setRefresher(refresher: (()->Unit)? = null) {
        _refresher = refresher;
    }

    /**
     * Navigate takes a MainFragment, and makes them the current main visible view
     * A parameter can be provided which becomes available in the onShow of said fragment
     */
    @SuppressLint("CommitTransaction")
    fun navigate(segment: MainFragment, parameter: Any? = null, withHistory: Boolean = true, isBack: Boolean = false, forceReload: Boolean = false, refresher: (()->Unit)? = null) {
        //Logger.i(TAG, "Navigate to $segment (parameter=$parameter, withHistory=$withHistory, isBack=$isBack)")

        if (segment === _fragPlayer && fragCurrent !== _fragPlayer && isBack) {
            val returnPage = _queue.lastOrNull();
            if (returnPage != null && returnPage.first !== fragCurrent && returnPage.first !== _fragPlayer) {
                _restoringPlayerUnderlay = true;
                try { navigate(returnPage.first, returnPage.second, false, true); }
                finally { _restoringPlayerUnderlay = false; }
            }
        }
        if (segment != fragCurrent || forceReload) {
            val openingPlayer = segment === _fragPlayer;
            val visiblePrevious = if (fragCurrent === _fragPlayer) _playbackUnderlay else fragCurrent;
            fragCurrent?.onHide();
            if (openingPlayer) {
                _playbackUnderlay = visiblePrevious;
                usePlaybackBackgrounds(true);
            } else if (fragCurrent === _fragPlayer) {
                _playbackSheet.close();
                usePlaybackBackgrounds(false);
                setPlayerUnderlayAccessible(true);
                _playbackUnderlay = null;
            }
            if (openingPlayer || segment !== visiblePrevious) {
                setBackgroundTopColor(Color.BLACK, 0f);
                setBackgroundBottomColor(Color.BLACK, 0f);
            }

            if (openingPlayer) {
                supportFragmentManager.beginTransaction()
                    .replace(R.id.fragment_player_sheet, segment)
                    .commitNow();
                setPlayerUnderlayAccessible(false);
                _playbackSheet.open(_fragBotMenu.view?.findViewById<PlaybackPeekView>(R.id.player_peek), _openingPlayerFromDrag);
            } else {
                if (segment.isMainView) {
                    var transaction = supportFragmentManager.beginTransaction();
                    if (segment.topBar != null) {
                        if (segment.topBar != visiblePrevious?.topBar) {
                            transaction = transaction
                                .show(segment.topBar as Fragment)
                                .replace(R.id.fragment_top_bar, segment.topBar as Fragment);
                            visiblePrevious?.topBar?.onHide();
                        }
                    } else if (visiblePrevious?.topBar != null)
                        transaction.hide(visiblePrevious?.topBar as Fragment);

                    segment.topBar?.let {
                        it.onShowFragment(segment);
                    }

                    val definitionOld = fragmentsMain.values.find { it.get() == visiblePrevious };
                    val definitionNew = fragmentsMain.values.find { it.get() == segment };
                    //if(definitionOld?.animExit != null || definitionNew?.animEnter != null)
                     transaction = transaction.setCustomAnimations(R.anim.fade_in, R.anim.fade_out);

                    if (segment !== visiblePrevious || forceReload)
                        transaction = transaction.replace(R.id.fragment_main, segment);
                    if (_fragPlayer.isAdded)
                        transaction = transaction.remove(_fragPlayer);

                    if(!segment.hasBottomBar) {
                        if(visiblePrevious?.hasBottomBar ?: false)
                            transaction = transaction.hide(_fragBotMenu);
                    }
                    else {
                        if(visiblePrevious?.hasBottomBar ?: false) {
                            if(visiblePrevious!!.botBar == null)
                                throw NullPointerException("Missing Botbar definition despite it being enabled for this view..");
                            transaction = transaction
                                .hide(visiblePrevious!!.botBar!!)
                                .show(segment.botBar!!)
                                .replace(R.id.fragment_bottom_bar, segment.botBar!!);
                        }
                        else if(segment.botBar != visiblePrevious?.botBar)
                            transaction = transaction
                                .show(segment.botBar!!)
                                .replace(R.id.fragment_bottom_bar, segment.botBar!!)
                    }
                    transaction.commitNow();

                    if(isConnectedTop != definitionNew?.connectTop) {
                        isConnectedTop = !isConnectedTop;
                        if(isConnectedTop) {
                            val constraintSet = ConstraintSet();
                            constraintSet.clone(_rootView);
                            constraintSet.connect(R.id.fragment_main, ConstraintSet.TOP, ConstraintSet.PARENT_ID,ConstraintSet.TOP, 0);
                            constraintSet.applyTo(_rootView);
                        }
                        else {
                            val constraintSet = ConstraintSet();
                            constraintSet.clone(_rootView);
                            constraintSet.connect(R.id.fragment_main, ConstraintSet.TOP, R.id.fragment_top_bar,ConstraintSet.BOTTOM, 0);
                            constraintSet.applyTo(_rootView);
                        }
                    }
                } else {

                    if (!segment.hasBottomBar) {
                        supportFragmentManager.beginTransaction()
                            .hide(_fragBotMenu)
                            .commitNow();
                    }
                }

            }

            val switchingTopBarPages =
                (fragCurrent is SettingsFragment || fragCurrent is NotificationOverlayView.Frag || fragCurrent is FilesFragment) &&
                (segment is SettingsFragment || segment is NotificationOverlayView.Frag || segment is FilesFragment);
            if (!switchingTopBarPages && !_restoringPlayerUnderlay) {
                val lastOnQueue = _queue.lastOrNull();
                if(lastOnQueue != null && lastOnQueue.first == segment)
                    _queue.removeLast();
                else if (fragCurrent?.isHistory ?: false && withHistory && _queue.lastOrNull() != fragCurrent)
                    _queue.add(Pair(fragCurrent!!, _parameterCurrent));
            }

            if (segment.isOverlay && !(fragCurrent?.isOverlay ?: false) && withHistory)// && fragCurrent.isHistory)
                fragBeforeOverlay = fragCurrent;

            fragCurrent = segment;
            _parameterCurrent = parameter;
            _refresher = refresher;
        }

        segment.topBar?.onShown(parameter);
        segment.onShown(parameter, isBack);
        onNavigated.emit(segment);
    }

    /**
     * Called when the current segment (main) should be closed, if already at a root view (tab), close application
     * If called with a non-null fragment, it will only close if the current fragment is the provided one
     */
    fun closeSegment(fragment: MainFragment? = null) {
        if (fragCurrent === _fragPlayer && !_finishingPlayerCollapse) {
            _playbackSheet.minimize();
            return;
        }
        if (fragCurrent === _fragPlayer && _queue.isEmpty()) {
            navigate(_playbackUnderlay ?: _fragHome, null, false, true);
            return;
        }
        if ((fragment?.isOverlay ?: false) && fragBeforeOverlay != null) {
            navigate(fragBeforeOverlay!!, null, false, true);
        } else {
            val last = _queue.lastOrNull();
            if (last != null) {
                _queue.remove(last);
                navigate(last.first, if(last.first.hasParameterHistory) last.second else null, false, true);
            } else {
                if (false) { //Is not playing? kill
                    Logger.i(TAG, "Closing activity because _fragVideoDetail.state == closed");
                    finish();
                } else {
                    moveTaskToBack(false);
                }
            }
        }
    }
    inline fun <reified T : Fragment> getFragment(): T {
        val clazz = T::class;
        if(fragmentsMain.containsKey(clazz))
            return fragmentsMain[clazz]!!.get.invoke() as T;
        throw IllegalArgumentException("Fragment type ${T::class.java.name} is not available in MainActivity");
    }
    //#endregion

    //#region Permissions
    var _callbackPermissionAudio: ((Boolean)->Unit)? = null;
    val permissionReqAudio = registerForActivityResult(ActivityResultContracts.RequestPermission(), { isGranted ->
        //Clear syncs after
        //StateLibrary.instance.resetSyncs();
        _callbackPermissionAudio?.invoke(isGranted);
    });
    fun requestPermissionAudio(cb: ((Boolean)->Unit)? = null) {
        _callbackPermissionAudio = cb;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionReqAudio.launch(android.Manifest.permission.READ_MEDIA_AUDIO)
        }
        else {
            permissionReqAudio.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE);
        }

    }

    fun hasAudioPermission(handler: ((Boolean)->Unit)) {
        when {
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED -> {
                handler.invoke(true);
            }
            ActivityCompat.shouldShowRequestPermissionRationale(this, android.Manifest.permission.READ_MEDIA_AUDIO) -> {
                requestPermissionAudio {
                    handler.invoke(it);
                }
            }
            else -> {
                requestPermissionAudio {
                    handler.invoke(it);
                }
            }
        }
    }
    fun requestPermissions(handler: ((Boolean)->Unit)?) {
        when {
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED -> {
                handler?.invoke(true);
            }
            ActivityCompat.shouldShowRequestPermissionRationale(this, android.Manifest.permission.READ_MEDIA_AUDIO) -> {
                requestPermissionAudio {
                    handler?.invoke(it);
                }
            }
            else -> {
                requestPermissionAudio {
                    handler?.invoke(it);
                }
            }
        }
    }

    //#endregion

    //#region Overlay

    fun showPlayableOverlay(playable: IPlayable) {
        lifecycleScope.launch(Dispatchers.Main) {
            _overlayPlayable.show(playable);
        }
    }
    fun showSheet(fragment: Fragment, onClose: (()-> Unit)? = null) {
        lifecycleScope.launch(Dispatchers.Main) {
            _sheetCloseHandler = onClose;
            supportFragmentManager.beginTransaction()
                .replace(R.id.overlay_sheet_fragment, fragment)
                .commitNow();
            _sheetBehavior.state = BottomSheetBehavior.STATE_EXPANDED;
        }
    }

    private val _toastQueue = ConcurrentLinkedQueue<ToastView.Toast>();
    private var _toastJob: Job? = null;
    fun showAppToast(toast: ToastView.Toast) {
        synchronized(_toastQueue) {
            _toastQueue.add(toast);
            if (_toastJob?.isActive != true)
                _toastJob = lifecycleScope.launch(Dispatchers.Default) {
                    launchAppToastJob();
                };
        }
    }
    private suspend fun launchAppToastJob() {
        Logger.i(TAG, "Starting appToast loop");
        while (!_toastQueue.isEmpty()) {
            val toast = _toastQueue.poll() ?: continue;
            Logger.i(TAG, "Showing next toast (${toast.msg})");

            lifecycleScope.launch(Dispatchers.Main) {
                if (!_toastView.isVisible) {
                    Logger.i(TAG, "First showing toast");
                    _toastView.setToast(toast);
                    _toastView.show(true);
                } else {
                    _toastView.setToastAnimated(toast);
                }
            }
            if (toast.long)
                delay(5000);
            else
                delay(2500);
        }
        Logger.i(TAG, "Ending appToast loop");
        lifecycleScope.launch(Dispatchers.Main) {
            _toastView.hide(true) {
            };
        }
    }
    //#endregion

    fun createPlayer(playerCallback: (PlayerManager)->Unit) {

        val sessionToken = SessionToken(this.applicationContext, ComponentName(this.applicationContext, PlaybackService::class.java))
        val mediacontrollerFuture = MediaController
            .Builder(this.applicationContext, sessionToken)
            .buildAsync()

        mediacontrollerFuture.addListener({
            val player = mediacontrollerFuture.get();
            val fullPlayer = PlaybackService.getLastPlayer();

            val playerManager = PlayerManager(fullPlayer ?: player);
            StateQueue.instance.setPlayer(playerManager);
            playerCallback.invoke(playerManager);
        }, MoreExecutors.directExecutor());

    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent);

        var targetData: String? = null;
        when(intent?.action) {
            Intent.ACTION_SEND -> {
                targetData = intent.dataString;
                if(!targetData.isNullOrEmpty()) {
                    Logger.i(TAG, "View Received: " + targetData);
                }
                else {
                    val audioUri: Uri? = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java);
                    if(audioUri != null)
                        targetData = audioUri.toString();
                }
            }
            Intent.ACTION_VIEW -> {
                targetData = intent.dataString;
                if(!targetData.isNullOrEmpty()) {
                    Logger.i(TAG, "View Received: " + targetData);
                }
                else {
                    val audioUri: Uri? = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                    if(audioUri != null)
                        targetData = audioUri.toString();
                }
            }
        }
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if(targetData != null) {
                    handleUrl(targetData);
                }
            }
            catch(ex: Throwable) {
                Logger.e(TAG, "Failed to handle intent: " + ex.message);
                withContext(Dispatchers.Main) {
                    UIDialogs.appToast("Opening file failed:\n" + ex.message);
                }
            }
        }
    }
    fun handleUrl(url: String) {
        if(url.startsWith("content://")) {
            handleContent(url);
        }
        else if(url.startsWith("futo-music://license/")) {
            try {
                val result = StatePayment.instance.setPaymentLicenseUrl(url)
                if(result)
                    UIDialogs.appToast("Your app has been activated!");
                else
                    UIDialogs.appToast("Invalid license key");
            }
            catch(ex: Throwable) {
                UIDialogs.appToast("Invalid license key:\n" + ex.message);
            }
        }
    }

    fun handleContent(contentUrl: String) {
        var title: String = contentUrl;
        var hasFileName: Boolean  = false;

        val cursor = contentResolver.query(Uri.parse(contentUrl), null, null, null);
        cursor?.use {
            if(cursor.moveToFirst()) {
                val displayName = cursor.getStringOrNull(cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME));
                if(!displayName.isNullOrBlank()) {
                    title = displayName;
                    hasFileName = true;
                }
            }
        }

        if(hasFileName) {
            val dbT = StateDatabase.instance.getTrackByFileName(title);
            if (dbT != null) {
                lifecycleScope.launch(Dispatchers.Main) {
                    fragCurrent?.navigatePlayback(dbT);
                }
                return;
            }

            val t = StateLibrary.instance.getTrackByDisplayName(this, title);
            if (t != null) {
                lifecycleScope.launch(Dispatchers.Main) {
                    fragCurrent?.navigatePlayback(t);
                }
                return;
            }
        }


        val retriever = MediaMetadataRetriever();

        var artist: String? = null;
        var album: String? = null;


        try {
            retriever.setDataSource(contentUrl);
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            title =
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: contentUrl;
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
        }
        catch(ex: Throwable) {

        }

        val track = Track(title, Uri.parse(contentUrl), null);
        if(!artist.isNullOrBlank())
            track.withArtist(Artist(artist, null, null));
        if(!album.isNullOrBlank())
            track.withAlbum(Album(album, null, null, null, null));

        lifecycleScope.launch(Dispatchers.Main) {
            fragCurrent?.navigatePlayback(track);
        }
    }


    private var folderCallback: ((uri: Uri?)->Unit)? = null;
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION

            contentResolver.takePersistableUriPermission(uri, flags)

            folderCallback?.invoke(uri);
        }
    }
    private var fileCallback: ((uri: Uri?)->Unit)? = null;
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION

            contentResolver.takePersistableUriPermission(uri, flags)

            fileCallback?.invoke(uri);
        }
    }

    private var saveCallback: ((BufferedWriter?)-> Unit)? = null;
    private val saveFileJson = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            uri ?: return@registerForActivityResult
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                saveCallback?.invoke(it);
            }
        }

    fun pickFolder(callback: ((uri: Uri?)->Unit)) {
        folderCallback = callback;
        folderPicker.launch(null);
    }
    fun pickFile(callback: ((uri: Uri?)->Unit), fileTypes: Array<String>? = null) {
        fileCallback = callback;
        filePicker.launch(fileTypes);
    }

    fun saveFileJson(fileName: String, callback: (BufferedWriter?)-> Unit) {
        saveCallback = callback;
        saveFileJson.launch(fileName);
    }

    companion object {
        val TAG = "MainActivity";
        val CODE_REQ_INSTALL_UNKNOWN = 1191;
    }

    class FragmentDefinition(
        val topbar: TopFragment?,
        val botbar: MenuBottomBarFragment?,
        val get: ()-> MainFragment,
        val animEnter: Int? = null,
        val animExit: Int? = null,
        val animePopEnter: Int? = null,
        val animPopExit: Int? = null,
        val connectTop: Boolean = false
    )
}

package com.futo.music.fragments.bottom

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.futo.music.R
import com.futo.music.UIDialogs
import com.futo.music.fragments.main.FilesFragment
import com.futo.music.fragments.main.HomeFragment
import com.futo.music.fragments.main.MainFragment
import com.futo.music.fragments.main.PlaybackFragment
import com.futo.music.logging.Logger
import com.futo.music.logic.PlayerManager
import com.futo.music.models.ImageVariable
import com.futo.music.states.SessionAnnouncement
import com.futo.music.states.StateAnnouncement
import com.futo.music.states.StateApp
import com.google.android.material.tabs.TabLayout
import com.futo.music.ui.views.playback.PlaybackPeekView
import com.futo.music.ui.views.progress.ProgressBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class MenuBottomBarFragment : BotFragment() {
    private var _view: MenuBottomBarView? = null;
    private var _player: PlayerManager? = null;

    private var _lastKnownView: MainFragment? = null;


    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = MenuBottomBarView(this, inflater);
        _player?.let {
            view.setPlayer(it);
        }
        _lastKnownView?.let {
            view.updateBottomMenuState(it);
        }
        _view = view;
        return view;
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);
        StateApp.instance.activity()?.onNavigated?.subscribe(this) {
            updateBottomMenuState(it);
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        StateApp.instance.activity()?.onNavigated?.remove(this);
    }

    fun setPlayer(player: PlayerManager) {
        _player = player;
        _view?.setPlayer(player);
    }

    override fun onResume() {
        super.onResume();
    }

    override fun onDestroyView() {
        super.onDestroyView();

        _view?.cleanup();
        _view = null;
    }

    fun updateBottomMenuState(frag: MainFragment) {
        _lastKnownView = frag;
        _view?.updateBottomMenuState(frag);
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig);
    }


        @SuppressLint("ViewConstructor")
    class MenuBottomBarView : LinearLayout {
            private val _fragment: MenuBottomBarFragment;
            private val _announcementDispatcher = Dispatchers.IO.limitedParallelism(1);
            private val _inflater: LayoutInflater;

            private val _playerPeek: PlaybackPeekView;

            private val _progress: ProgressBar;

            private val _tabs: TabLayout;
            private val _tabIndicator: Drawable;
            private val _hiddenTabIndicator = ColorDrawable(Color.TRANSPARENT);
            private var updatingTabs = false;

            val containerProgress: ConstraintLayout;
            val textProgressTitle: TextView;
            val textProgressDescription: TextView;
            val progressAnn: android.widget.ProgressBar;
            val imageProgress: ImageView;

            constructor(
                fragment: MenuBottomBarFragment,
                inflater: LayoutInflater
            ) : super(inflater.context) {
                _fragment = fragment;
                _inflater = inflater;
                inflater.inflate(R.layout.fragment_overview_bottom_bar, this);

                _tabs = findViewById(R.id.home_tabs);
                _tabIndicator = _tabs.tabSelectedIndicator;
                HomeFragment.HomeTab.entries.forEach { tab ->
                    _tabs.addTab(_tabs.newTab()
                        .setText(tab.title)
                        .setIcon(tab.icon)
                        .setCustomView(R.layout.view_home_tab), false);
                }
                _tabs.getTabAt(fragment.requireFragment<HomeFragment>().currentTab.ordinal)?.select();
                _tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                    override fun onTabSelected(tab: TabLayout.Tab) { openHomeTab(tab); }
                    override fun onTabUnselected(tab: TabLayout.Tab) {}
                    override fun onTabReselected(tab: TabLayout.Tab) { openHomeTab(tab); }
                });

                containerProgress = findViewById(R.id.progress_container);
                textProgressTitle = findViewById(R.id.text_progress_title);
                textProgressDescription = findViewById(R.id.text_progress_description);
                progressAnn = findViewById(R.id.progress_ann);
                imageProgress = findViewById(R.id.progress_image);

                _playerPeek = findViewById(R.id.player_peek);
                _playerPeek.onExpandDrag = { (fragment.activity as? com.futo.music.activities.MainActivity)?.dragPlayerFromMini(it); };
                _progress = findViewById(R.id.progress);
                _progress.inactiveColor = Color.TRANSPARENT;

                _playerPeek.onClick.subscribe {
                    fragment.navigate<PlaybackFragment>();
                }
            }

            override fun onAttachedToWindow() {
                super.onAttachedToWindow();
                StateAnnouncement.instance.onAnnouncementChanged.subscribe(this) {
                    _fragment.lifecycleScope.launch(_announcementDispatcher) {
                        checkForProgressAnnouncement();
                    }
                }
                _fragment.lifecycleScope.launch(_announcementDispatcher) {
                    checkForProgressAnnouncement();
                }
            }
            override fun onDetachedFromWindow() {
                super.onDetachedFromWindow();
                StateAnnouncement.instance.onAnnouncementChanged.remove(this);
            }

            fun updateBottomMenuState(currentFragment: MainFragment) {
                if (currentFragment !is HomeFragment && currentFragment !is FilesFragment) return;
                updatingTabs = true;
                try {
                    if (currentFragment is HomeFragment) {
                        _tabs.setSelectedTabIndicator(_tabIndicator);
                        _tabs.getTabAt(currentFragment.currentTab.ordinal)?.select();
                    } else {
                        _tabs.selectTab(null);
                        _tabs.setSelectedTabIndicator(_hiddenTabIndicator);
                        for (index in 0 until _tabs.tabCount) {
                            (_tabs.getTabAt(index)?.customView?.parent as? View)?.apply {
                                isSelected = false;
                                isActivated = false;
                            }
                        }
                    }
                } finally {
                    updatingTabs = false;
                }
            }

            private fun openHomeTab(tab: TabLayout.Tab) {
                if (updatingTabs) return;
                val activity = StateApp.instance.activity() ?: return;
                val home = activity.getFragment<HomeFragment>();
                home.selectTab(HomeFragment.HomeTab.entries[tab.position]);
                if (activity.fragCurrent !== home)
                    activity.navigate<HomeFragment>();
            }

            fun setPlayer(player: PlayerManager) {
                _playerPeek.setPlayer(player);
            }

            fun cleanup() {
                StateAnnouncement.instance.onAnnouncementChanged.remove(this);
            }

            fun onBackPressed(): Boolean {
                return false;
            }





            fun showProgress(title: String, description:String, progressVal: Float, icon: ImageVariable? = null) {
                val isVisible = containerProgress.isVisible;
                if(!isVisible)
                    containerProgress.isVisible = true;
                textProgressTitle.text = title;
                textProgressDescription.text = description;
                if(icon?.resId != null)
                    imageProgress.setImageResource(icon.resId);
                progressAnn.isIndeterminate = progressVal <= 0f || progressVal >= 1f;
                progressAnn.progress = (progressVal * 100).toInt();
            }
            fun hideProgress() {
                containerProgress.visibility = View.GONE;
            }

            private var shownAnnouncement: SessionAnnouncement? = null;
            fun checkForProgressAnnouncement() {
                if(shownAnnouncement?.isRemoved ?: false)
                    return;
                val announcementWithProgress = StateAnnouncement.instance.getVisibleAnnouncements().find { it is SessionAnnouncement && it.progress != null } as SessionAnnouncement?;
                if(announcementWithProgress != null) {
                    shownAnnouncement = announcementWithProgress;
                    var lastUpdate = System.currentTimeMillis();
                    announcementWithProgress?.onProgressChanged?.subscribe(this) {
                        if(shownAnnouncement == announcementWithProgress) {
                            val nowMs = System.currentTimeMillis();
                            if(nowMs - lastUpdate > 100) {
                                lastUpdate = nowMs;
                                _fragment.lifecycleScope.launch(Dispatchers.Main) {
                                    showProgress(announcementWithProgress.title, announcementWithProgress.progressText ?: "", announcementWithProgress.progress?.toFloat() ?: -1f);
                                }
                            }
                        }
                    }
                    _fragment.lifecycleScope.launch(Dispatchers.Main) {
                        showProgress(announcementWithProgress?.title ?: "", announcementWithProgress?.progressText ?: "", announcementWithProgress.progress?.toFloat() ?: -1f, announcementWithProgress.icon);
                    }
                }
                else
                    _fragment.lifecycleScope.launch(Dispatchers.Main) {
                        hideProgress();
                    }
            }
        }
}
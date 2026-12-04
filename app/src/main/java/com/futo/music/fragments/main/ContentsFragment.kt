package com.futo.music.fragments.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.lifecycleScope
import com.futo.music.R
import com.futo.music.fragments.MainFragView
import com.futo.music.models.playable.IPlayable
import com.futo.music.openPlayable
import com.futo.music.settings.Settings
import com.futo.music.states.StateDatabase
import com.futo.music.storage.db.DBPlaylist
import com.futo.music.ui.views.collections.CollectionBrowserView
import com.futo.music.ui.views.general.SortDropdownType
import com.futo.music.ui.views.topbars.NavigationTopBarView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ContentsFragment : MainFragment() {
    private var customTitle: String? = null
    private var browserView: FragView? = null
    private var browserState: Bundle? = null

    override val isMainView = true
    override val isTab = true
    override val hasBottomBar = true
    override val fragmentTitle: String get() = customTitle ?: "Contents"

    override fun onShownWithView(parameter: Any?, isBack: Boolean) {
        super.onShownWithView(parameter, isBack)
        browserView?.onShown(parameter, if (isBack) browserState else null)
    }

    override fun onHide() {
        browserState = browserView?.browser?.saveBrowserState()
        browserView?.cancelRefresh()
        browserView?.browser?.search?.closeKeyboard(activity)
        super.onHide()
    }

    override fun onCreateMainView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return FragView(this, inflater).also { browserView = it }
    }

    override fun onDestroyMainView() {
        browserState = browserView?.browser?.saveBrowserState()
        browserView?.cancelRefresh()
        browserView = null
        super.onDestroyMainView()
    }

    class FragView(frag: ContentsFragment, inflater: LayoutInflater) : MainFragView<ContentsFragment>(frag, inflater, R.layout.fragment_contents) {
        private val topbar: NavigationTopBarView = findViewById(R.id.topbar)
        private var alwaysOptions = false
        private var refreshJob: Job? = null

        val browser: CollectionBrowserView = findViewById(R.id.collection_browser)

        init {
            topbar.setFragment(fragment)
            browser.onClick.subscribe { it.openPlayable(fragment, alwaysOptions) }
            browser.onLongClick.subscribe { it.openPlayable(fragment, true) }
        }

        fun cancelRefresh() {
            refreshJob?.cancel()
            refreshJob = null
        }

        fun onShown(parameter: Any?, state: Bundle?) {
            cancelRefresh()
            val parameters = when (parameter) {
                is Parameters -> parameter
                is List<*> -> Parameters(parameter.filterIsInstance<IPlayable>())
                is Pair<*, *> -> Parameters(
                    (parameter.second as? List<*>)?.filterIsInstance<IPlayable>() ?: emptyList(),
                    parameter.first as? String
                )
                is Triple<*, *, *> -> Parameters(
                    (parameter.second as? List<*>)?.filterIsInstance<IPlayable>() ?: emptyList(),
                    parameter.first as? String,
                    (parameter.third as? List<*>)?.filterIsInstance<Int>()
                )
                else -> return
            }
            fragment.customTitle = parameters.title
            topbar.setTitle(fragment.fragmentTitle)
            alwaysOptions = parameters.flags?.contains(FLAG_ALWAYS_OPTIONS) == true
            browser.grid.gridSettings.showPlays = parameters.flags?.contains(FLAG_MOST_PLAYED) == true
            browser.setListView(parameters.flags?.contains(FLAG_LIST) == true || Settings.instance.general.preferListView)
            browser.setData(parameters.collection)
            parameters.sortOrder?.let { browser.setSort(it) }
            if (state != null) {
                browser.restoreBrowserState(state)
                browser.setData(parameters.collection)
            }
            if (parameters.collection.any { it is DBPlaylist }) {
                refreshJob = fragment.lifecycleScope.launch {
                    val refreshed = withContext(Dispatchers.IO) {
                        parameters.collection.mapNotNull {
                            if (it is DBPlaylist) StateDatabase.instance.getPlaylist(it.id) else it
                        }
                    }
                    browser.setData(refreshed)
                }
            }
        }
    }

    class Parameters(
        val collection: List<IPlayable>,
        val title: String? = null,
        val flags: List<Int>? = null,
        val sortOrder: SortDropdownType? = null
    )

    companion object {
        const val FLAG_ALWAYS_OPTIONS = 1
        const val FLAG_MOST_PLAYED = 2
        const val FLAG_LIST = 3
    }
}

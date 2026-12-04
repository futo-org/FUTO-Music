package com.futo.music.fragments.main

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.futo.music.R
import com.futo.music.fragments.MainFragView
import com.futo.music.isInFiles
import com.futo.music.openPlayable
import com.futo.music.settings.Settings
import com.futo.music.states.StateApp
import com.futo.music.states.StateDatabase
import com.futo.music.ui.views.collections.isVisibleInAlbumLists
import com.futo.music.ui.views.NoResultsView
import com.futo.music.ui.views.containers.ContentGrid
import com.futo.music.ui.views.general.SearchBarView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SearchFragment: MainFragment() {
    private var _view: FragView? = null;
    private var _lastSearch: String = "";

    override val isMainView : Boolean = true;
    override val isTab: Boolean = true;
    override val hasBottomBar: Boolean get() = true;

    override val fragmentTitle: String = "Search";

    override fun onShownWithView(parameter: Any?, isBack: Boolean) {
        super.onShownWithView(parameter, isBack);
        _view?.onShown(parameter, isBack);
    }

    override fun onHide() {
        super.onHide();
        _view?.onHide();
    }

    override fun onCreateMainView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = FragView(this, inflater);
        _view = view;
        return view;
    }
    override fun onDestroyMainView() {
        _view?.cancelSearch();
        super.onDestroyMainView();
        _view = null;
    }


    class FragView(frag: SearchFragment, inflater: LayoutInflater): MainFragView<SearchFragment>(frag, inflater, R.layout.fragment_search) {
        private var _searchJob: Job? = null;

        val search: SearchBarView;
        val gridSearch: ContentGrid;
        val emptyView: NoResultsView;

        init {
            search = findViewById(R.id.view_search);
            gridSearch = findViewById(R.id.grid_search);
            emptyView = findViewById(R.id.view_empty);
            search.setSaveState(false);

            gridSearch.onOutsideClick.subscribe {
                search.closeKeyboard(StateApp.instance.activity());
            }

            gridSearch.onClick.subscribe {
                it.openPlayable(fragment);
                search.closeKeyboard(StateApp.instance.activity())
            }
            gridSearch.onLongClick.subscribe {
                it.openPlayable(fragment, true);
                search.closeKeyboard(StateApp.instance.activity())
            }

            search.onChange.subscribe {
                fragment._lastSearch = it;
                updateContent(it);
            }
            search.onEnter.subscribe {
                search.closeKeyboard(fragment.activity);
            }

            search.setText(fragment._lastSearch);
        }

        fun updateContent(str: String) {
            cancelSearch();
            if(str.isEmpty() || (str.length == 1 && (str[0] in 'A'..'Z' || str[0] in 'a'..'z'))) {
                emptyView.isVisible = true;
                gridSearch.setData(listOf())
                gridSearch.visibility = GONE;
                emptyView.setText("Search", "At least 2 characters are required\n(or 1 non-alphabetic)");
            }
            else {
                emptyView.isVisible = false;
                gridSearch.isVisible = true;
                _searchJob = fragment.lifecycleScope.launch(Dispatchers.IO) {
                    var search = StateDatabase.instance.search(str).filter { it.isVisibleInAlbumLists() };
                    if(Settings.instance.media.filterByFiles)
                        search = search.filter { it.isInFiles() };

                    withContext(Dispatchers.Main) {
                        if (search.isNullOrEmpty()) {
                            gridSearch.setData(listOf())
                            gridSearch.visibility = GONE;
                            emptyView.setText("No results", "No results were found for your query.");
                            emptyView.isVisible = true;
                        }
                        else {
                            gridSearch.setData(search);
                            gridSearch.visibility = VISIBLE;
                            emptyView.isVisible = false;
                        }
                    }
                }
            }
        }

        fun onShown(parameter: Any? = null, isBack: Boolean = false) {
            val query = when {
                isBack -> fragment._lastSearch;
                parameter == "FORCE_CLEAR" -> "";
                parameter is String && parameter.isNotEmpty() -> parameter;
                else -> fragment._lastSearch;
            };
            search.setText(query);
            if (!isBack)
                search.focus(fragment.activity);
        }

        fun cancelSearch() {
            _searchJob?.cancel();
            _searchJob = null;
        }

        fun onHide() {

        }
    }
}

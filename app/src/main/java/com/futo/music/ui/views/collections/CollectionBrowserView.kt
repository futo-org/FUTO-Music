package com.futo.music.ui.views.collections

import android.content.Context
import android.os.Bundle
import android.os.Parcelable
import android.util.AttributeSet
import android.util.SparseArray
import android.widget.ImageButton
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import com.futo.music.R
import com.futo.music.constructs.Event1
import com.futo.music.isInFiles
import com.futo.music.models.playable.IPlayable
import com.futo.music.sort
import com.futo.music.storage.db.DBTrack
import com.futo.music.ui.views.NoResultsView
import com.futo.music.ui.views.containers.ContentGrid
import com.futo.music.ui.views.general.SearchBarView
import com.futo.music.ui.views.general.SortDropdown
import com.futo.music.ui.views.general.SortDropdownType

class CollectionBrowserView(context: Context, attrs: AttributeSet? = null) : ConstraintLayout(context, attrs) {
    private var contents: List<IPlayable> = emptyList()
    private var selectedSort = SortDropdownType.CountDesc
    private var pendingScroll: Parcelable? = null
    private var emptyTitle = context.getString(R.string.collection_empty_title)
    private var emptyMessage = context.getString(R.string.collection_empty_message)
    private var loading = false
    private val sortDropdown: SortDropdown
    private val sortDirection: ImageButton
    private val toggleList: ImageButton
    private val count: TextView
    private val emptyView: NoResultsView
    private val fastScroller: CollectionFastScroller

    val search: SearchBarView
    val grid: ContentGrid
    val onClick = Event1<IPlayable>()
    val onLongClick = Event1<IPlayable>()

    init {
        inflate(context, R.layout.view_collection_browser, this)
        search = findViewById(R.id.collection_search)
        grid = findViewById(R.id.collection_grid)
        sortDropdown = findViewById(R.id.collection_sort)
        sortDirection = findViewById(R.id.collection_sort_direction)
        toggleList = findViewById(R.id.collection_toggle)
        count = findViewById(R.id.collection_count)
        emptyView = findViewById(R.id.collection_empty)
        fastScroller = findViewById(R.id.collection_fast_scroll)
        fastScroller.attach(grid.recycler) { position ->
            grid.adapter.data.getOrNull(position)?.let { CollectionScrollLabel.format(context, it, selectedSort) } ?: ""
        }
        search.setSaveState(false)
        search.onChange.subscribe { render() }
        sortDropdown.setSelected(selectedSort)
        sortDropdown.onSelectedChanged.subscribe {
            if (selectedSort.ascendingType != it) {
                selectedSort = it.withDirection(it != SortDropdownType.Alphabetic)
                render()
            }
        }
        sortDirection.setOnClickListener { setSort(selectedSort.withDirection(!selectedSort.isDescending)) }
        toggleList.setOnClickListener { setListView(!grid.gridSettings.listView) }
        grid.onClick.subscribe { onClick.emit(it) }
        grid.onLongClick.subscribe { onLongClick.emit(it) }
        render()
    }

    fun setData(items: List<IPlayable>, tracksOnly: Boolean = items.isNotEmpty() && items.all { it is DBTrack }) {
        contents = items
        loading = false
        val options = if (tracksOnly) SortDropdown.OPTIONS.filter {
            it != SortDropdownType.Count
        } else SortDropdown.OPTIONS
        if (selectedSort.ascendingType !in options) selectedSort = SortDropdownType.Alphabetic
        if (sortDropdown.availableOptions != options) sortDropdown.setFilters(options)
        sortDropdown.setSelected(selectedSort)
        render()
    }

    fun setSort(sort: SortDropdownType) {
        selectedSort = sort
        sortDropdown.setSelected(sort)
        render()
    }

    fun setListView(enabled: Boolean) {
        grid.setListView(enabled)
        fastScroller.reset()
        toggleList.setImageResource(if (enabled) R.drawable.ic_grid_view else R.drawable.ic_list)
        toggleList.contentDescription = context.getString(
            if (enabled) R.string.collection_show_grid else R.string.collection_show_list
        )
    }

    fun setEmptyMessage(title: String, message: String) {
        emptyTitle = title
        emptyMessage = message
        render()
    }

    fun setLoading() {
        loading = true
        grid.isVisible = false
        fastScroller.reset()
        count.text = context.getString(R.string.collection_loading)
        emptyView.isVisible = true
        emptyView.setText(context.getString(R.string.collection_loading), "")
    }

    fun showError() {
        loading = false
        grid.isVisible = false
        fastScroller.reset()
        count.text = ""
        emptyView.isVisible = true
        emptyView.setText(context.getString(R.string.collection_load_error), context.getString(R.string.collection_retry))
    }

    fun saveBrowserState(): Bundle = Bundle().apply {
        putString("query", search.getText())
        putString("sort", selectedSort.name)
        putBoolean("list", grid.gridSettings.listView)
        putParcelable("scroll", pendingScroll ?: grid.recycler.layoutManager?.onSaveInstanceState())
    }

    fun restoreBrowserState(state: Bundle) {
        selectedSort = SortDropdownType.entries.firstOrNull { it.name == state.getString("sort") }
            ?: SortDropdownType.Alphabetic
        setListView(state.getBoolean("list"))
        sortDropdown.setSelected(selectedSort)
        search.setText(state.getString("query", ""))
        pendingScroll = state.getParcelable("scroll")
    }

    // Each tab saves its own state; shared child IDs must not restore another page's filter or scroll.
    override fun dispatchSaveInstanceState(container: SparseArray<Parcelable>) {
        dispatchFreezeSelfOnly(container)
    }

    override fun dispatchRestoreInstanceState(container: SparseArray<Parcelable>) {
        dispatchThawSelfOnly(container)
    }

    private fun render() {
        sortDirection.scaleY = if (selectedSort.isDescending) 1f else -1f
        sortDirection.contentDescription = context.getString(
            if (selectedSort.isDescending) R.string.sort_direction_descending else R.string.sort_direction_ascending)
        if (loading) return
        val query = search.getText().trim()
        val visible = contents.filter { it.isInFiles() && it.name.contains(query, ignoreCase = true) }.sort(selectedSort)
        count.text = resources.getQuantityString(R.plurals.collection_item_count, visible.size, visible.size)
        grid.setData(visible)
        grid.isVisible = visible.isNotEmpty()
        fastScroller.reset()
        emptyView.isVisible = visible.isEmpty()
        emptyView.setText(
            if (query.isEmpty()) emptyTitle else context.getString(R.string.collection_no_matches),
            if (query.isEmpty()) emptyMessage else context.getString(R.string.collection_change_filter)
        )
        if (visible.isNotEmpty()) {
            pendingScroll?.let { state ->
                pendingScroll = null
                grid.recycler.post { grid.recycler.layoutManager?.onRestoreInstanceState(state) }
            }
        }
    }
}

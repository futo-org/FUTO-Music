package com.futo.music.ui.views

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.futo.music.R
import com.futo.music.states.StateApp
import com.futo.music.ui.showImportDialog
import com.futo.music.dp
import com.futo.music.files.toDisplayPath
import com.futo.music.files.PlaylistImportEntry
import com.futo.music.files.PlaylistConflictResolution
import com.futo.music.files.PlaylistFileImporter
import com.futo.music.ui.buttons.StandardButton

class PlaylistImportsView(context: Context, private val importer: PlaylistFileImporter) : LinearLayout(context) {
    private val items = mutableListOf<PlaylistImportEntry>()
    private val showIgnored = SwitchCompat(context)
    private val empty = TextView(context)
    private val adapter = object : RecyclerView.Adapter<Row>() {
        override fun getItemCount(): Int = items.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Row = Row()
        override fun onBindViewHolder(holder: Row, position: Int) = holder.bind(items[position])
    }

    init {
        orientation = VERTICAL

        showIgnored.text = context.getString(R.string.playlist_import_show_ignored)
        showIgnored.setTextColor(Color.LTGRAY)
        showIgnored.setPadding(16.dp(resources), 0, 16.dp(resources), 0)
        addView(showIgnored, LayoutParams(LayoutParams.MATCH_PARENT, 48.dp(resources)))
        showIgnored.setOnCheckedChangeListener { _, _ -> refresh() }

        empty.text = context.getString(R.string.playlist_import_none)
        empty.setTextColor(Color.LTGRAY)
        empty.gravity = Gravity.CENTER
        empty.setPadding(24.dp(resources), 32.dp(resources), 24.dp(resources), 0)
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val playlistList = RecyclerView(context)
        playlistList.layoutManager = LinearLayoutManager(context)
        playlistList.adapter = adapter
        playlistList.clipToPadding = false
        playlistList.setPadding(12.dp(resources), 4.dp(resources), 12.dp(resources), 16.dp(resources))
        addView(playlistList, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        refresh()
    }

    fun refresh() {
        items.clear()
        items.addAll(importer.getImportablePlaylists(showIgnored.isChecked))
        adapter.notifyDataSetChanged()
        empty.visibility = if (items.isEmpty()) VISIBLE else GONE
    }

    private inner class Row : RecyclerView.ViewHolder(LinearLayout(context)) {
        private val title = TextView(context)
        private val details = TextView(context)
        private val secondaryButton = StandardButton(context, null).withIcon(-1)
            .withText(context.getString(R.string.playlist_import_ignore))
        private val primaryButton = StandardButton(context, null).withIcon(-1)
            .withText(context.getString(R.string.playlist_import_add))
            .withBackground(R.drawable.background_button_primary)
        private var entry: PlaylistImportEntry? = null

        init {
            val card = itemView as LinearLayout
            card.orientation = VERTICAL
            card.setBackgroundResource(R.drawable.background_bar_transparant_round_15dp)
            card.setPadding(16.dp(resources), 12.dp(resources), 12.dp(resources), 6.dp(resources))
            card.layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 8.dp(resources)
            }

            title.textSize = 16f
            title.setTextColor(Color.WHITE)
            card.addView(title)

            details.textSize = 12f
            details.setTextColor(Color.LTGRAY)
            details.setPadding(0, 4.dp(resources), 0, 8.dp(resources))
            card.addView(details)

            val buttons = LinearLayout(context)
            buttons.gravity = Gravity.END
            buttons.addView(secondaryButton)
            buttons.addView(primaryButton)
            card.addView(buttons, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

            secondaryButton.setTransparant()
            for (button in listOf(secondaryButton, primaryButton)) {
                button.text.textSize = 14f
                button.text.typeface = ResourcesCompat.getFont(context, R.font.inter_medium)
                button.root.setPadding(16.dp(resources), 6.dp(resources), 16.dp(resources), 6.dp(resources))
                button.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, 48.dp(resources))
            }

            secondaryButton.onClick.subscribe {
                val item = entry ?: return@subscribe
                val conflict = item.sync?.conflict
                if (conflict != null)
                    importer.resolveConflict(context, item.key, PlaylistConflictResolution.KEEP_APP, conflict)
                else
                    importer.ignore(item.key)
            }
            primaryButton.onClick.subscribe {
                val item = entry ?: return@subscribe
                val conflict = item.sync?.conflict
                if (conflict != null)
                    importer.resolveConflict(context, item.key, PlaylistConflictResolution.USE_FILE, conflict)
                else if (item.sync?.issue == true)
                    importer.retrySync(context, item.key)
                else {
                    val activity = StateApp.instance.activity() ?: return@subscribe
                    importer.showImportDialog(activity, item.key)
                }
            }
        }

        fun bind(value: PlaylistImportEntry) {
            entry = value
            title.text = context.getString(R.string.playlist_import_single_title, value.fileName)

            val folderPath = value.parentUri.toDisplayPath(value.folderName)
            val ignored = value.status == "ignored"
            val conflict = value.sync?.conflict
            val syncFailed = value.sync?.issue == true

            details.text = context.getString(R.string.playlist_import_folder, folderPath)
            if (ignored)
                details.append("\n" + context.getString(R.string.playlist_import_ignored))
            if (conflict != null) {
                val message = context.getString(
                    R.string.playlist_sync_conflict_message,
                    conflict.fileTracks.size,
                    conflict.appTracks.size
                )
                details.append("\n$message")
            } else if (syncFailed)
                details.append("\n" + context.getString(R.string.playlist_sync_failed_message))

            val secondaryLabel = if (conflict != null)
                R.string.playlist_sync_keep_app
            else
                R.string.playlist_import_ignore
            val primaryLabel = when {
                conflict != null -> R.string.playlist_sync_keep_file
                syncFailed -> R.string.playlist_sync_retry
                else -> R.string.playlist_import_add
            }
            secondaryButton.withText(context.getString(secondaryLabel))
            primaryButton.withText(context.getString(primaryLabel))
            secondaryButton.visibility = if (ignored || syncFailed) GONE else VISIBLE

            val busy = importer.isBusy(value.key)
            secondaryButton.root.isEnabled = !busy
            primaryButton.root.isEnabled = !busy
            itemView.alpha = if (busy) 0.5f else 1f
        }
    }
}

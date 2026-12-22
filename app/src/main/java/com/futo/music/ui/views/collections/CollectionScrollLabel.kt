package com.futo.music.ui.views.collections

import android.content.Context
import com.futo.music.R
import com.futo.music.getAddedDate
import com.futo.music.getItemCount
import com.futo.music.getPlayedDate
import com.futo.music.models.playable.IPlayable
import com.futo.music.storage.db.DBTrack
import com.futo.music.ui.views.general.SortDropdownType
import java.text.BreakIterator
import java.text.NumberFormat
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

object CollectionScrollLabel {
    fun format(context: Context, item: IPlayable, sort: SortDropdownType): String {
        val locale = context.resources.configuration.locales[0]
        return when (sort) {
            SortDropdownType.Alphabetic, SortDropdownType.AlphabeticDesc -> {
                val name = item.name.trim()
                if (name.isEmpty() || !Character.isLetter(name.codePointAt(0))) "#"
                else {
                    val letters = BreakIterator.getCharacterInstance(locale).apply { setText(name) }
                    name.substring(0, letters.next()).uppercase(locale)
                }
            }
            SortDropdownType.Added, SortDropdownType.AddedDesc,
            SortDropdownType.Played, SortDropdownType.PlayedDesc -> {
                val played = sort == SortDropdownType.Played || sort == SortDropdownType.PlayedDesc
                val date = if (played) item.getPlayedDate() else item.getAddedDate()
                if (date == OffsetDateTime.MIN) context.getString(
                    if (played) R.string.collection_never_played else R.string.collection_unknown_date
                ) else date.format(DateTimeFormatter.ofPattern("MMM yyyy", locale))
            }
            SortDropdownType.Count, SortDropdownType.CountDesc -> {
                val count = item.getItemCount()
                context.resources.getQuantityString(R.plurals.collection_scroll_tracks, count, NumberFormat.getIntegerInstance(locale).format(count))
            }
            SortDropdownType.Rating, SortDropdownType.RatingDesc -> context.getString(R.string.collection_scroll_rating, item.score / 20)
            SortDropdownType.Plays, SortDropdownType.PlaysDesc -> {
                val plays = (item as? DBTrack)?.plays ?: 0
                context.resources.getQuantityString(R.plurals.collection_scroll_plays, plays, NumberFormat.getIntegerInstance(locale).format(plays))
            }
        }
    }
}

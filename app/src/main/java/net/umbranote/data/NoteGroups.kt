package net.umbranote.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** How the note list is ordered. */
enum class NoteSort(val label: String) { Edited("Date Edited"), Created("Date Created"), Title("Title") }

/** One line of the note list: a section heading or a note. */
sealed interface ListEntry {
    val key: String

    data class Header(val label: String) : ListEntry {
        override val key get() = "section:$label"
    }

    data class Note(val meta: NoteMeta) : ListEntry {
        override val key get() = meta.id
    }
}

/** The date a note is sorted and grouped by. */
fun NoteMeta.sortDate(sort: NoteSort) = if (sort == NoteSort.Created) created else modified

/**
 * Orders a notebook's notes for the list, as Apple Notes does: pinned notes first under "Pinned",
 * then the rest. Sorted by a date and grouped, the rest fall under "Today", "Yesterday",
 * "Previous 7 Days", "Previous 30 Days", then each earlier month of this year by name, then each
 * earlier year. Sorted by title (or with grouping off), they're one block, headed "Notes" only when
 * there are pinned notes above it.
 */
fun arrangeNotes(
    notes: List<NoteMeta>,
    sort: NoteSort,
    groupByDate: Boolean,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): List<ListEntry> {
    val order: Comparator<NoteMeta> = when (sort) {
        NoteSort.Title -> compareBy<NoteMeta, String>(String.CASE_INSENSITIVE_ORDER) { it.title.ifEmpty { "New Note" } }
            .thenByDescending { it.modified }
        else -> compareByDescending { it.sortDate(sort) }
    }
    val (pinned, rest) = notes.sortedWith(order).partition { it.pinned }
    val out = mutableListOf<ListEntry>()
    if (pinned.isNotEmpty()) {
        out += ListEntry.Header("Pinned")
        pinned.mapTo(out) { ListEntry.Note(it) }
    }
    if (groupByDate && sort != NoteSort.Title) {
        var last: String? = null
        for (n in rest) {
            val label = dateGroup(Instant.ofEpochMilli(n.sortDate(sort)).atZone(zone).toLocalDate(), today, locale)
            if (label != last) { out += ListEntry.Header(label); last = label }
            out += ListEntry.Note(n)
        }
    } else {
        if (pinned.isNotEmpty() && rest.isNotEmpty()) out += ListEntry.Header("Notes")
        rest.mapTo(out) { ListEntry.Note(it) }
    }
    return out
}

/** The date section a note falls in. Dates in the future (a clock set wrong elsewhere) count as today. */
fun dateGroup(d: LocalDate, today: LocalDate, locale: Locale = Locale.getDefault()): String = when {
    !d.isBefore(today) -> "Today"
    d == today.minusDays(1) -> "Yesterday"
    d.isAfter(today.minusDays(7)) -> "Previous 7 Days"
    d.isAfter(today.minusDays(30)) -> "Previous 30 Days"
    d.year == today.year -> d.month.getDisplayName(TextStyle.FULL_STANDALONE, locale)
    else -> d.year.toString()
}

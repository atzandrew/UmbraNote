package net.umbranote

import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import net.umbranote.data.ListEntry
import net.umbranote.data.NoteMeta
import net.umbranote.data.NoteSort
import net.umbranote.data.arrangeNotes
import net.umbranote.data.dateGroup
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteGroupsTest {
    private val today = LocalDate.of(2026, 12, 2)

    private fun at(daysAgo: Long, hour: Int = 12) =
        today.minusDays(daysAgo).atTime(hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun n(title: String, editedDaysAgo: Long, createdDaysAgo: Long = editedDaysAgo, pinned: Boolean = false) =
        NoteMeta(id = title, notebookId = "nb", title = title, created = at(createdDaysAgo), modified = at(editedDaysAgo), pinned = pinned)

    private fun arrange(notes: List<NoteMeta>, sort: NoteSort = NoteSort.Edited, group: Boolean = true) =
        arrangeNotes(notes, sort, group, today, ZoneOffset.UTC, Locale.ENGLISH).map {
            when (it) {
                is ListEntry.Header -> "# ${it.label}"
                is ListEntry.Note -> it.meta.title
            }
        }

    @Test fun groupsByEditDate() {
        val notes = listOf(
            n("old", 400), n("today", 0), n("week", 3), n("month", 20), n("yesterday", 1),
            n("october", 45), n("lastYear", 340),
        )
        assertEquals(
            listOf(
                "# Today", "today", "# Yesterday", "yesterday", "# Previous 7 Days", "week",
                "# Previous 30 Days", "month", "# October", "october", "# 2025", "lastYear", "old",
            ),
            arrange(notes),
        )
    }

    @Test fun pinnedComeFirstThenTheirDateGroups() {
        val notes = listOf(n("a", 0), n("pinnedOld", 60, pinned = true), n("b", 2))
        assertEquals(listOf("# Pinned", "pinnedOld", "# Today", "a", "# Previous 7 Days", "b"), arrange(notes))
    }

    @Test fun byCreatedDateUsesCreated() {
        val notes = listOf(n("editedToday", editedDaysAgo = 0, createdDaysAgo = 10), n("newer", editedDaysAgo = 5, createdDaysAgo = 5))
        assertEquals(listOf("# Previous 7 Days", "newer", "# Previous 30 Days", "editedToday"), arrange(notes, NoteSort.Created))
    }

    @Test fun byTitleIsOneAlphabeticalBlock() {
        val notes = listOf(n("banana", 0), n("Apple", 50), n("cherry", 1), n("pin", 3, pinned = true))
        assertEquals(listOf("# Pinned", "pin", "# Notes", "Apple", "banana", "cherry"), arrange(notes, NoteSort.Title))
    }

    @Test fun groupingOffIsNewestFirstWithNoHeadingsUnlessPinned() {
        val notes = listOf(n("old", 90), n("new", 0))
        assertEquals(listOf("new", "old"), arrange(notes, group = false))
    }

    @Test fun edgesOfTheRanges() {
        assertEquals("Previous 7 Days", dateGroup(today.minusDays(6), today, Locale.ENGLISH))
        assertEquals("Previous 30 Days", dateGroup(today.minusDays(7), today, Locale.ENGLISH))
        assertEquals("Previous 30 Days", dateGroup(today.minusDays(29), today, Locale.ENGLISH))
        assertEquals("November", dateGroup(today.minusDays(30), today, Locale.ENGLISH))
        assertEquals("Today", dateGroup(today.plusDays(3), today, Locale.ENGLISH))
        // Early in the year, last December is last year, not "December".
        assertEquals("2025", dateGroup(LocalDate.of(2025, 12, 1), LocalDate.of(2026, 1, 15), Locale.ENGLISH))
    }
}

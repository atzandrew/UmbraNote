package net.umbranote

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.umbranote.data.Index
import net.umbranote.data.ListEntry
import net.umbranote.data.NoteMeta
import net.umbranote.data.Prefs
import net.umbranote.data.arrangeNotes
import net.umbranote.sync.DriveAuth

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val umbra = app as UmbraApp
    private val store = umbra.store
    private val settings = umbra.settings
    private val sync = umbra.sync

    val index = store.state
    val revisions = store.revisions
    val prefs = settings.prefs
    val syncStatus = sync.status

    var notebookId by mutableStateOf(
        settings.value.lastNotebook?.takeIf { id -> store.notebook(id)?.deleted == false }
            ?: store.snapshot().notebooks.first { !it.deleted }.id
    )
        private set
    var openNoteId by mutableStateOf<String?>(null)
        private set
    /** The note created most recently, so the editor can play the "new note" entrance. */
    var freshNoteId by mutableStateOf<String?>(null)
        private set

    var listVisible by mutableStateOf(true)
    var notebooksOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var query by mutableStateOf("")

    private var pending: Pair<String, String>? = null
    private var saveJob: Job? = null

    /** A notebook's notes as the list shows them: sorted, pinned first, in sections ([arrangeNotes]). */
    fun notesIn(idx: Index, nb: String, prefs: Prefs): List<ListEntry> =
        arrangeNotes(idx.notes.filter { !it.deleted && it.notebookId == nb }, prefs.sort, prefs.groupByDate)

    fun setPinned(id: String, pinned: Boolean) {
        store.setPinned(id, pinned)
        sync.requestSync(3_000)
    }

    /** Notes whose text contains [query], newest first, each with a snippet around the match. */
    fun search(query: String) = store.search(query)

    /** True while something local hasn't reached Drive yet (shown as a dotted cloud). */
    fun hasUnsynced(idx: Index) = store.hasUnsynced(idx)

    /** The note's text for the editor (front matter, such as the pin, left out). */
    fun noteText(id: String) = store.body(id)

    /** The image file for an attachment name, and the folder they all live in. */
    fun attachment(name: String) = store.attachment(name)
    val attachDir get() = store.attachDir

    /** Keeps the selected notebook valid when sync removes it. */
    fun ensureNotebook(idx: Index) {
        if (idx.notebooks.none { it.id == notebookId && !it.deleted }) {
            notebookId = idx.notebooks.first { !it.deleted }.id
        }
        openNoteId?.let { id -> if (idx.notes.none { it.id == id && !it.deleted }) openNoteId = null }
    }

    fun selectNotebook(id: String) {
        // The open note belongs to the old notebook: close it, so an empty notebook shows an
        // empty editor rather than a page from somewhere else.
        if (id != notebookId || store.note(openNoteId ?: "")?.notebookId != id) {
            leaveCurrent()
            openNoteId = null
        } else flush()
        notebookId = id
        settings.update { it.copy(lastNotebook = id) }
        notebooksOpen = false
        listVisible = true
    }

    fun openNote(id: String?, narrow: Boolean) {
        if (id == openNoteId) { if (narrow) listVisible = false; return }
        leaveCurrent()
        openNoteId = id
        if (narrow && id != null) listVisible = false
    }

    fun newNote(narrow: Boolean) {
        leaveCurrent()
        query = ""
        val meta = store.createNote(notebookId)
        freshNoteId = meta.id
        openNoteId = meta.id
        if (narrow) listVisible = false
    }

    /** Saves the open note and drops it if it was left empty. */
    private fun leaveCurrent() {
        flush()
        val id = openNoteId ?: return
        if (store.body(id).isBlank()) store.deleteNote(id)
        if (freshNoteId == id) freshNoteId = null
        if (store.note(id)?.dirty == true) sync.requestSync(LEAVE_SYNC_DELAY_MS)
    }

    /** Back to the note list (narrow screens): counts as leaving the note. */
    fun showList() {
        flush()
        listVisible = true
        openNoteId?.let { id -> if (store.note(id)?.dirty == true) sync.requestSync(LEAVE_SYNC_DELAY_MS) }
    }

    fun onEdit(id: String, text: String) {
        pending = id to text
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(500)
            flush()
            // Long edits still reach Drive, but not on every pause. Leaving the note syncs sooner.
            sync.requestSync(delayMs = EDIT_SYNC_DELAY_MS)
        }
    }

    fun flush() {
        val p = pending ?: return
        pending = null
        store.write(p.first, p.second)
    }

    /** A note as it was just before it was deleted, so Undo can put it back. */
    class Deleted(val meta: NoteMeta, val text: String)

    /** Notes deleted while the Undo bar has been showing; Undo restores all of them. */
    var undoable by mutableStateOf<List<Deleted>>(emptyList())
        private set

    fun deleteNote(id: String) {
        if (id == openNoteId) { flush(); openNoteId = null }
        val meta = store.note(id) ?: return
        undoable = undoable + Deleted(meta, store.read(id))
        store.deleteNote(id)
        // Drive hears about it once the chance to undo has passed (each delete pushes this back).
        sync.requestSync(UNDO_WINDOW_MS + 1_000)
    }

    fun undoDeletes() {
        undoable.forEach { store.restoreNote(it.meta, it.text) }
        undoable = emptyList()
        sync.requestSync(3_000)
    }

    /** The Undo bar timed out: the deletes stand. */
    fun forgetDeletes() { undoable = emptyList() }

    fun moveNote(id: String, nb: String) {
        flush()
        store.moveNote(id, nb)
        if (id == openNoteId && nb != notebookId) openNoteId = null
        sync.requestSync(3_000)
    }

    fun createNotebook(name: String) {
        val nb = store.createNotebook(name)
        selectNotebook(nb.id)
        sync.requestSync(1_000)
    }

    fun renameNotebook(id: String, name: String) { store.renameNotebook(id, name); sync.requestSync(1_000) }

    fun deleteNotebook(id: String) {
        store.deleteNotebook(id)
        ensureNotebook(store.snapshot())
        sync.requestSync(1_000)
    }

    suspend fun importImage(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching { store.importImage(getApplication(), uri) }.getOrNull()
    }

    fun updatePrefs(fn: (Prefs) -> Prefs) = settings.update(fn)

    // ---- Drive -----------------------------------------------------------

    var authError by mutableStateOf<String?>(null)

    /** Starts Google sign-in. Returns an intent when the user must pick an account / consent. */
    suspend fun connectDrive(): PendingIntent? {
        authError = null
        return try {
            when (val o = DriveAuth.authorize(getApplication())) {
                is DriveAuth.Outcome.Token -> { onToken(o.token); null }
                is DriveAuth.Outcome.NeedsUser -> o.intent
            }
        } catch (e: Exception) {
            authError = e.message ?: "Sign-in failed"
            null
        }
    }

    fun onAuthResult(data: Intent?) {
        val token = DriveAuth.fromIntent(getApplication(), data)
        if (token == null) authError = "Sign-in cancelled" else onToken(token)
    }

    private fun onToken(token: String) {
        sync.setToken(token)
        settings.update { it.copy(driveEnabled = true) }
        sync.requestSync()
    }

    fun disconnectDrive() = sync.disconnect()
    fun syncNow() { flush(); sync.requestSync() }

    companion object {
        const val EDIT_SYNC_DELAY_MS = 120_000L
        const val LEAVE_SYNC_DELAY_MS = 2_000L
        /** How long the Undo bar stays after the last delete. */
        const val UNDO_WINDOW_MS = 5_000L
    }
}

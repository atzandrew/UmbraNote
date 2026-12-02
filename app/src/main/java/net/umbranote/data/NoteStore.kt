package net.umbranote.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Local source of truth: one Markdown file per note plus a JSON index.
 * Every change goes through [update], which publishes a new immutable [Index].
 */
class NoteStore(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val notesDir = File(dir, "notes")
    val attachDir = File(dir, "attachments")
    private val indexFile = File(dir, "index.json")
    private val lock = Any()

    private val contents = ConcurrentHashMap<String, String>()
    private val _state: MutableStateFlow<Index>
    val state: StateFlow<Index>

    /** Bumped when a note's content is replaced from Drive, so an open editor reloads. */
    private val _revisions = MutableStateFlow<Map<String, Int>>(emptyMap())
    val revisions: StateFlow<Map<String, Int>> = _revisions.asStateFlow()

    init {
        notesDir.mkdirs(); attachDir.mkdirs()
        var idx = runCatching { json.decodeFromString<Index>(indexFile.readText()) }.getOrNull() ?: Index()
        idx = idx.withANotebook()
        _state = MutableStateFlow(idx)
        state = _state.asStateFlow()
        writeIndex(idx)
        idx.notes.forEach { n -> noteFile(n.id).takeIf { it.exists() }?.let { contents[n.id] = it.readText() } }
    }

    fun snapshot(): Index = _state.value

    fun update(fn: (Index) -> Index): Index = synchronized(lock) {
        val next = fn(_state.value)
        if (next != _state.value) {
            _state.value = next
            writeIndex(next)
        }
        next
    }

    /** Changes the note with [id] (nothing happens if there is none). */
    fun updateNote(id: String, fn: (NoteMeta) -> NoteMeta) = update { idx ->
        idx.copy(notes = idx.notes.map { if (it.id == id) fn(it) else it })
    }

    /** Changes the notebook with [id] (nothing happens if there is none). */
    fun updateNotebook(id: String, fn: (Notebook) -> Notebook) = update { idx ->
        idx.copy(notebooks = idx.notebooks.map { if (it.id == id) fn(it) else it })
    }

    private fun writeIndex(idx: Index) {
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(json.encodeToString(Index.serializer(), idx))
        tmp.renameTo(indexFile)
    }

    private fun noteFile(id: String) = File(notesDir, "$id.md")

    private fun writeFile(id: String, text: String) {
        val tmp = File(notesDir, "$id.md.tmp")
        tmp.writeText(text)
        tmp.renameTo(noteFile(id))
        contents[id] = text
    }

    /** The whole note file, front matter included (what goes to Drive). */
    fun read(id: String): String = contents[id] ?: ""

    /** The note's text without its front matter: what the editor, the list and search see. */
    fun body(id: String): String = Md.body(read(id))

    fun note(id: String): NoteMeta? = snapshot().notes.firstOrNull { it.id == id }
    fun notebook(id: String): Notebook? = snapshot().notebooks.firstOrNull { it.id == id }

    private fun NoteMeta.withText(text: String): NoteMeta {
        val s = Md.summarize(Md.body(text))
        return copy(title = s.title, preview = s.preview, thumb = s.thumb, pinned = Md.isPinned(text))
    }

    // ---- Notes -----------------------------------------------------------

    fun createNote(notebookId: String, text: String = ""): NoteMeta {
        val now = System.currentTimeMillis()
        val meta = NoteMeta(id = newId(), notebookId = notebookId, created = now, modified = now).withText(text)
        writeFile(meta.id, text)
        update { it.copy(notes = it.notes + meta) }
        return meta
    }

    /** Local edit from the editor: [body] is the text without front matter, which stays as it is. */
    fun write(id: String, body: String) {
        val text = Md.split(read(id)).front + body
        if (contents[id] == text) return
        writeFile(id, text)
        val now = System.currentTimeMillis()
        updateNote(id) { it.withText(text).copy(modified = now, dirty = true) }
    }

    /**
     * Replaces the note file without counting it as an edit (no new "modified" time, not dirty):
     * for sync, when only the front matter changes.
     */
    fun replaceQuietly(id: String, text: String) {
        writeFile(id, text)
        updateNote(id) { it.withText(text) }
    }

    fun deleteNote(id: String) {
        update { idx ->
            val n = idx.notes.firstOrNull { it.id == id } ?: return@update idx
            if (n.driveId == null) idx.copy(notes = idx.notes - n)
            else idx.copy(notes = idx.notes.map { if (it.id == id) it.copy(deleted = true) else it })
        }
        if (note(id) == null) dropFile(id)
    }

    /**
     * Puts back a note deleted moments ago (undo), given its index entry and text from just before
     * the delete. If sync already took it off Drive, it comes back unlinked and goes up as a new file.
     * If its notebook is gone too, it lands in the first notebook.
     */
    fun restoreNote(meta: NoteMeta, text: String) {
        if (note(meta.id) != null) {
            updateNote(meta.id) { it.copy(deleted = false) }
            return
        }
        val book = notebook(meta.notebookId)?.takeIf { !it.deleted }?.id ?: snapshot().notebooks.first { !it.deleted }.id
        writeFile(meta.id, text)
        update { it.copy(notes = it.notes + meta.unlinked().copy(notebookId = book, deleted = false, dirty = true)) }
    }

    /**
     * Pins or unpins a note: sets `pinned: true` in its front matter, or takes it out. Doesn't count
     * as an edit (the note keeps its place among the others); the next sync passes it on.
     */
    fun setPinned(id: String, pinned: Boolean) {
        val text = read(id)
        val next = Md.withPinned(text, pinned)
        if (next == text) return
        writeFile(id, next)
        updateNote(id) { it.withText(next).copy(pinDirty = true) }
    }

    fun moveNote(id: String, notebookId: String) = updateNote(id) {
        if (it.notebookId != notebookId) it.copy(notebookId = notebookId, dirty = true) else it
    }

    private fun dropFile(id: String) {
        contents.remove(id)
        noteFile(id).delete()
    }

    // ---- Notebooks -------------------------------------------------------

    fun createNotebook(name: String): Notebook {
        val nb = Notebook(newId(), uniqueNotebookName(name.trim().ifEmpty { "Notebook" }))
        update { it.copy(notebooks = it.notebooks + nb) }
        return nb
    }

    private fun uniqueNotebookName(name: String, exceptId: String? = null): String {
        val taken = snapshot().notebooks.filter { !it.deleted && it.id != exceptId }.map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in taken) return name
        var i = 2
        while ("$name $i".lowercase() in taken) i++
        return "$name $i"
    }

    fun renameNotebook(id: String, name: String) {
        val clean = Md.fileName(name).takeIf { name.isNotBlank() } ?: return
        val unique = uniqueNotebookName(clean, id)
        updateNotebook(id) { it.copy(name = unique, nameDirty = it.driveId != null) }
    }

    /** Deletes a notebook and all its notes (locally now, on Drive at the next sync). */
    fun deleteNotebook(id: String) {
        val doomed = snapshot().notes.filter { it.notebookId == id }.map { it.id }
        update { idx ->
            val nb = idx.notebooks.firstOrNull { it.id == id } ?: return@update idx
            val books = if (nb.driveId == null) idx.notebooks - nb
            else idx.notebooks.map { if (it.id == id) it.copy(deleted = true) else it }
            idx.copy(notebooks = books, notes = idx.notes.filter { it.notebookId != id }).withANotebook()
        }
        doomed.forEach(::dropFile)
    }

    // ---- Sync helpers ----------------------------------------------------

    fun purgeNote(id: String) {
        update { idx -> idx.copy(notes = idx.notes.filter { it.id != id }) }
        dropFile(id)
    }

    fun purgeNotebook(id: String) {
        val doomed = snapshot().notes.filter { it.notebookId == id }.map { it.id }
        update { idx ->
            idx.copy(notebooks = idx.notebooks.filter { it.id != id }, notes = idx.notes.filter { it.notebookId != id }).withANotebook()
        }
        doomed.forEach(::dropFile)
    }

    /** A Drive folder with no notebook here yet. */
    fun addRemoteNotebook(name: String, driveId: String) = update { it.copy(notebooks = it.notebooks + Notebook(newId(), name, driveId = driveId)) }

    /**
     * The notebook's Drive folder is gone but it holds unsynced edits: forget the Drive links so the
     * next pass uploads it as a new folder with its notes.
     */
    fun unlinkNotebook(id: String) = update { idx ->
        idx.copy(
            notebooks = idx.notebooks.map { if (it.id == id) it.copy(driveId = null, nameDirty = false) else it },
            notes = idx.notes.map { if (it.notebookId == id) it.unlinked().copy(dirty = true) else it },
        )
    }

    /** Remembers that attachment [name] is on Drive as [driveId]. */
    fun recordAttachment(name: String, driveId: String) = update { it.copy(attachments = it.attachments + (name to driveId)) }

    /** Content from Drive replaces the local copy (local copy was not dirty). */
    fun applyRemote(id: String, text: String, version: String, md5: String?, parent: String, name: String, notebookId: String) {
        // Only a real change to the text counts as a newer edit; a front matter change (a pin) doesn't.
        val edited = Md.body(text) != body(id)
        writeFile(id, text)
        updateNote(id) {
            it.withText(text).copy(
                notebookId = notebookId, driveVersion = version, driveMd5 = md5, driveParent = parent, driveName = name,
                dirty = false, pinDirty = false, syncedBody = Md.hash(Md.body(text)),
                modified = if (edited) System.currentTimeMillis() else it.modified,
            )
        }
        _revisions.value = _revisions.value + (id to ((_revisions.value[id] ?: 0) + 1))
    }

    /** A note found on Drive that isn't here yet. Returns its id. */
    fun importRemote(
        notebookId: String, text: String, driveId: String, version: String, md5: String?, parent: String, name: String,
        modified: Long,
    ): String {
        val meta = NoteMeta(
            id = newId(), notebookId = notebookId, created = modified, modified = modified,
            driveId = driveId, driveVersion = version, driveMd5 = md5, driveParent = parent, driveName = name, dirty = false,
            syncedBody = Md.hash(Md.body(text)),
        ).withText(text)
        writeFile(meta.id, text)
        update { it.copy(notes = it.notes + meta) }
        return meta.id
    }

    /**
     * Marks [uploadedText] as what Drive now has. Stays dirty if the note was edited while uploading,
     * and pin-dirty if its pin was changed meanwhile.
     */
    fun markUploaded(
        id: String, driveId: String, version: String, md5: String?, parent: String, name: String,
        uploadedModified: Long, uploadedText: String,
    ) = updateNote(id) {
        it.copy(
            driveId = driveId, driveVersion = version, driveMd5 = md5, driveParent = parent, driveName = name,
            dirty = it.dirty && it.modified != uploadedModified,
            pinDirty = it.pinDirty && Md.isPinned(read(id)) != Md.isPinned(uploadedText),
            syncedBody = Md.hash(Md.body(uploadedText)),
        )
    }

    // ---- Attachments -----------------------------------------------------

    fun attachment(name: String) = File(attachDir, name)

    /** Copies a picked image into attachments, downscaled to at most 2048 px. Returns its file name. */
    fun importImage(context: Context, uri: Uri): String {
        val src = ImageDecoder.createSource(context.contentResolver, uri)
        val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            val w = info.size.width; val h = info.size.height
            val scale = minOf(1f, 2048f / maxOf(w, h))
            decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val name = "img-$stamp-${UUID.randomUUID().toString().take(4)}.jpg"
        attachment(name).outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 86, it) }
        return name
    }

    fun search(query: String): List<Pair<NoteMeta, String>> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return snapshot().notes.filter { !it.deleted }.mapNotNull { n ->
            val text = body(n.id)
            val i = text.indexOf(q, ignoreCase = true)
            if (i < 0) return@mapNotNull null
            val start = (text.lastIndexOf('\n', i).coerceAtLeast(0))
            val snippet = Md.plain(text.substring(start, (i + 120).coerceAtMost(text.length)).replace('\n', ' '))
            n to snippet
        }.sortedByDescending { it.first.modified }
    }

    /**
     * Anything Drive doesn't have yet: deletions, renames, new notebooks, edited notes. A new note
     * nobody has typed in stays local, so it doesn't count.
     */
    fun hasUnsynced(idx: Index = snapshot()): Boolean =
        idx.notes.any { it.deleted || (it.pinDirty && it.driveId != null) || (it.dirty && (it.driveId != null || body(it.id).isNotBlank())) } ||
            idx.notebooks.any { it.deleted || it.nameDirty || it.driveId == null }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()

        /** There is always at least one notebook to put notes in. */
        private fun Index.withANotebook(): Index =
            if (notebooks.any { !it.deleted }) this else copy(notebooks = notebooks + Notebook(newId(), "Notes"))
    }
}

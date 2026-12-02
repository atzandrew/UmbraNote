package net.umbranote.sync

import java.io.File
import net.umbranote.data.Md
import net.umbranote.data.NoteMeta
import net.umbranote.data.NoteStore

/**
 * One two-way sync between the local store and Drive:
 *   My Drive/UmbraNote/<Notebook>/<Title>.md
 *   My Drive/UmbraNote/attachments/<image>
 *
 * Notebooks are matched to folders and notes to files by Drive id. A note changed on both sides
 * keeps both: the local text stays in the note (and goes up to Drive), the Drive text becomes a
 * new note titled "<title> (conflict)". It has no Android or account dependencies, so the unit
 * tests run it against an in-memory Drive.
 */
class SyncPass(private val store: NoteStore, private val api: Drive) {
    private lateinit var root: String
    private lateinit var attFolder: String
    private var attRemote: Map<String, DriveFile>? = null

    suspend fun run() {
        root = ensureFolder(store.snapshot().rootId, "UmbraNote", "root")
        attFolder = ensureFolder(store.snapshot().attachmentsId, "attachments", root)
        store.update { it.copy(rootId = root, attachmentsId = attFolder) }
        syncNotebooks()
        syncNotes()
    }

    private suspend fun ensureFolder(known: String?, name: String, parent: String): String {
        if (known != null) {
            val f = api.get(known)
            // A folder in the bin doesn't count: syncing into it would hide every note.
            if (f != null && f.isFolder && !f.trashed && (parent == "root" || parent in f.parents)) return known
        }
        return (api.findFolder(name, parent) ?: api.createFolder(name, parent)).id
    }

    /** Gives a notebook a Drive folder: a free one with its name, or a new one. */
    private suspend fun linkFolder(notebookId: String, name: String, remote: List<DriveFile>) {
        val taken = store.snapshot().notebooks.mapNotNull { it.driveId }.toSet()
        val match = remote.firstOrNull { it.name == name && it.id !in taken }
        val id = match?.id ?: api.createFolder(name, root).id
        store.updateNotebook(notebookId) { it.copy(driveId = id, nameDirty = false) }
    }

    private suspend fun syncNotebooks() {
        val remote = api.children(root).filter { it.isFolder && it.name != "attachments" }
        for (nb in store.snapshot().notebooks) {
            val linkedRemote = nb.driveId?.let { id -> remote.firstOrNull { it.id == id } }
            when {
                nb.deleted -> {
                    nb.driveId?.let { api.trash(it) }
                    store.purgeNotebook(nb.id)
                }
                nb.driveId != null && linkedRemote == null -> {
                    // Folder gone from Drive. Keep the notebook only if it holds unsynced edits, and
                    // give it a new folder now so those edits go up in this pass.
                    val notes = store.snapshot().notes.filter { it.notebookId == nb.id }
                    if (notes.any { it.dirty }) {
                        store.unlinkNotebook(nb.id)
                        linkFolder(nb.id, nb.name, remote)
                    } else store.purgeNotebook(nb.id)
                }
                nb.driveId == null -> linkFolder(nb.id, nb.name, remote)
                nb.nameDirty -> {
                    api.update(nb.driveId, nb.name, FOLDER_MIME, null)
                    store.updateNotebook(nb.id) { it.copy(nameDirty = false) }
                }
                linkedRemote != null && linkedRemote.name != nb.name -> {
                    store.updateNotebook(nb.id) { it.copy(name = linkedRemote.name) }
                }
            }
        }
        for (f in remote) {
            if (store.snapshot().notebooks.none { it.driveId == f.id }) store.addRemoteNotebook(f.name, f.id)
        }
    }

    private suspend fun syncNotes() {
        val books = store.snapshot().notebooks.filter { !it.deleted && it.driveId != null }
        val folderToBook = books.associate { it.driveId!! to it.id }
        val remote = mutableMapOf<String, DriveFile>()
        for (nb in books) {
            api.children(nb.driveId!!).filter { !it.isFolder && it.name.endsWith(".md", ignoreCase = true) }
                .forEach { remote[it.id] = it }
        }
        val seen = HashSet<String>()
        for (meta in store.snapshot().notes) {
            meta.driveId?.let(seen::add)
            val r = meta.driveId?.let { remote[it] }
            when {
                meta.deleted -> {
                    meta.driveId?.let { api.trash(it) }
                    store.purgeNote(meta.id)
                }
                // A new note nobody has typed in yet stays local.
                meta.driveId == null -> if (store.body(meta.id).isNotBlank()) upload(meta)
                r == null -> {
                    if (meta.dirty) {
                        store.updateNote(meta.id) { it.unlinked() }
                        store.note(meta.id)?.let { upload(it) }
                    } else store.purgeNote(meta.id)
                }
                else -> {
                    // Drive bumps `version` for server-side metadata changes too, so content is
                    // compared by md5. Notes synced before md5 was recorded fall back to version.
                    val remoteChanged =
                        if (r.md5 != null && meta.driveMd5 != null) r.md5 != meta.driveMd5
                        else r.version != meta.driveVersion
                    val parent = r.parents.firstOrNull { it in folderToBook } ?: continue
                    // Pinned the old way (a Drive property): move the pin into the file.
                    val m = if (r.pinned) movePinIntoFile(meta.id, r) else meta
                    when {
                        remoteChanged -> merge(m, r, parent, folderToBook.getValue(parent))
                        m.driveMd5 == null && r.md5 != null && !m.dirty && !m.pinDirty -> {
                            // Adopt the hash for notes synced before md5 was tracked.
                            store.updateNote(m.id) { it.copy(driveMd5 = r.md5, driveVersion = r.version) }
                        }
                        m.dirty || m.pinDirty -> upload(m)
                        parent != m.driveParent -> {
                            // Moved to another notebook on Drive (version unchanged).
                            store.updateNote(m.id) { it.copy(notebookId = folderToBook.getValue(parent), driveParent = parent) }
                        }
                    }
                }
            }
        }
        for ((id, r) in remote) {
            if (id in seen) continue
            val parent = r.parents.firstOrNull { it in folderToBook } ?: continue
            val text = download(r)
            val noteId = store.importRemote(folderToBook.getValue(parent), text, r.id, r.version, r.md5, parent, r.name, System.currentTimeMillis())
            if (r.pinned) movePinIntoFile(noteId, r) // goes up with the next pass
        }
    }

    /**
     * Drive's copy changed since the last sync. Only the note's text decides who changed what; the
     * front matter (the pin) is merged on its own, so a pin on one side and an edit on the other
     * never makes a conflict copy:
     *  - Text not edited here: take Drive's file, keeping a pin changed here.
     *  - Text edited on both sides, differently: keep both. This note keeps its text and goes up;
     *    Drive's text becomes a new note titled "<title> (conflict)".
     *  - Otherwise (Drive changed only its front matter, or both made the same edit): keep this
     *    text under Drive's front matter, with the merged pin.
     * The pin: one changed here since the last sync wins; otherwise Drive's.
     */
    private suspend fun merge(meta: NoteMeta, r: DriveFile, parent: String, notebookId: String) {
        val id = meta.id
        val remoteText = download(r)
        val remoteBody = Md.body(remoteText)
        val localBody = store.body(id)
        val pin = if (meta.pinDirty) meta.pinned else Md.isPinned(remoteText)
        // Notes synced before the text's fingerprint was kept: assume Drive's text did change.
        val remoteEdited = meta.syncedBody == null || Md.hash(remoteBody) != meta.syncedBody
        when {
            !meta.dirty -> {
                store.applyRemote(id, remoteText, r.version, r.md5, parent, r.name, notebookId)
                if (pin != Md.isPinned(remoteText)) {
                    store.setPinned(id, pin)
                    store.note(id)?.let { upload(it) }
                }
            }
            remoteEdited && remoteBody != localBody -> {
                val lines = remoteBody.split("\n").toMutableList()
                val first = lines.indexOfFirst { it.isNotBlank() }.coerceAtLeast(0)
                lines[first] = lines[first].trimEnd() + " (conflict)"
                store.createNote(meta.notebookId, lines.joinToString("\n"))
                store.setPinned(id, pin)
                store.note(id)?.let { upload(it, force = true) }
            }
            else -> {
                val merged = Md.withPinned(Md.split(remoteText).front + localBody, pin)
                store.replaceQuietly(id, merged)
                if (merged == remoteText) {
                    store.markUploaded(id, r.id, r.version, r.md5, parent, r.name, meta.modified, merged)
                } else {
                    store.note(id)?.let { upload(it, force = true) }
                }
            }
        }
    }

    /** Moves a pin kept the old way (a Drive app property) into the note's front matter. */
    private suspend fun movePinIntoFile(id: String, r: DriveFile): NoteMeta {
        api.clearPinnedProperty(r.id)
        store.setPinned(id, true)
        return store.note(id)!!
    }

    private suspend fun download(r: DriveFile): String {
        val text = api.download(r.id).decodeToString()
        for (name in Md.attachmentRefs(text)) {
            val f = store.attachment(name)
            if (f.exists()) continue
            val ra = attachmentsRemote()[name] ?: continue
            val tmp = File(f.parentFile, "$name.part")
            tmp.writeBytes(api.download(ra.id))
            tmp.renameTo(f)
            store.recordAttachment(name, ra.id)
        }
        return text
    }

    private suspend fun attachmentsRemote(): Map<String, DriveFile> =
        attRemote ?: api.children(attFolder).associateBy { it.name }.also { attRemote = it }

    private suspend fun upload(stale: NoteMeta, force: Boolean = false) {
        val meta = store.note(stale.id) ?: return
        if (!meta.dirty && !meta.pinDirty && !force && meta.driveId != null) return
        val nb = store.notebook(meta.notebookId) ?: return
        val parent = nb.driveId ?: return
        val text = store.read(meta.id)
        val stamp = meta.modified

        for (name in Md.attachmentRefs(text)) {
            if (store.snapshot().attachments.containsKey(name)) continue
            val f = store.attachment(name)
            if (!f.exists()) continue
            val id = attachmentsRemote()[name]?.id ?: api.create(name, attFolder, "image/jpeg", f.readBytes()).id
            store.recordAttachment(name, id)
        }

        val name = uniqueName(meta, parent)
        val bytes = text.toByteArray()
        val f = if (meta.driveId == null) {
            api.create(name, parent, MARKDOWN_MIME, bytes)
        } else {
            val moved = meta.driveParent != null && meta.driveParent != parent
            api.update(
                meta.driveId, name, MARKDOWN_MIME, bytes,
                addParent = if (moved) parent else null,
                removeParent = if (moved) meta.driveParent else null,
            )
        }
        store.markUploaded(meta.id, f.id, f.version, f.md5, parent, name, stamp, text)
    }

    private fun uniqueName(meta: NoteMeta, parent: String): String {
        val base = Md.fileName(meta.title)
        val taken = store.snapshot().notes
            .filter { it.id != meta.id && it.driveParent == parent && it.driveName != null }
            .map { it.driveName!!.lowercase() }.toSet()
        var name = "$base.md"
        var i = 2
        while (name.lowercase() in taken) name = "$base ${i++}.md"
        return name
    }
}

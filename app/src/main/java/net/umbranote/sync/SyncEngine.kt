package net.umbranote.sync

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.umbranote.data.Md
import net.umbranote.data.NoteMeta
import net.umbranote.data.NoteStore
import net.umbranote.data.Notebook
import net.umbranote.data.SettingsRepo
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Two-way sync between the local store and Drive:
 *   My Drive/UmbraNote/<Notebook>/<Title>.md
 *   My Drive/UmbraNote/attachments/<image>
 * Conflicts (changed on both sides) keep both: the Drive copy becomes "<title> (conflict)".
 */
class SyncEngine(
    private val context: Context,
    private val store: NoteStore,
    private val settings: SettingsRepo,
    private val scope: CoroutineScope,
) {
    sealed interface Status {
        data object Off : Status
        data object Running : Status
        data class Done(val at: Long) : Status
        data class Failed(val message: String) : Status
        data object NeedsSignIn : Status
    }

    private val _status = MutableStateFlow<Status>(if (settings.value.driveEnabled) Status.Done(store.snapshot().lastSync) else Status.Off)
    val status: StateFlow<Status> = _status.asStateFlow()

    private val mutex = Mutex()
    /** Set when a run is wanted; the next run to take the mutex clears it. */
    private val wanted = AtomicBoolean(false)
    /** The debounce timer only. Runs are launched separately so a new request never cancels one. */
    private var timer: Job? = null
    private var token: String? = null
    private var tokenAt = 0L

    /** Sync soon; repeated calls within [delayMs] collapse into one run. */
    fun requestSync(delayMs: Long = 0) {
        if (!settings.value.driveEnabled) return
        timer?.cancel()
        timer = scope.launch {
            delay(delayMs)
            wanted.set(true)
            // Not a child of the timer: cancelling the timer later must not stop a run midway.
            scope.launch {
                // A request made during a run waits for it, then runs once more to pick up its changes.
                mutex.withLock { if (wanted.getAndSet(false)) run() }
            }
        }
    }

    fun setToken(t: String) { token = t; tokenAt = System.currentTimeMillis() }

    fun disconnect() {
        settings.update { it.copy(driveEnabled = false) }
        val t = token
        token = null
        _status.value = Status.Off
        if (t != null) scope.launch { DriveAuth.clearToken(context, t) }
    }

    private class NeedsSignIn : Exception()

    private suspend fun token(): String {
        token?.let { if (System.currentTimeMillis() - tokenAt < 45 * 60_000) return it }
        when (val o = DriveAuth.authorize(context)) {
            is DriveAuth.Outcome.Token -> { setToken(o.token); return o.token }
            is DriveAuth.Outcome.NeedsUser -> throw NeedsSignIn()
        }
    }

    private suspend fun invalidate() {
        token?.let { DriveAuth.clearToken(context, it) }
        token = null
    }

    private suspend fun run() {
        _status.value = Status.Running
        try {
            Pass(DriveApi(::token, ::invalidate)).run()
            store.update { it.copy(lastSync = System.currentTimeMillis()) }
            _status.value = Status.Done(System.currentTimeMillis())
        } catch (e: NeedsSignIn) {
            _status.value = Status.NeedsSignIn
        } catch (e: kotlinx.coroutines.CancellationException) {
            _status.value = Status.Done(store.snapshot().lastSync)
            throw e
        } catch (e: Exception) {
            Log.w("UmbraSync", "sync failed", e)
            _status.value = Status.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** One sync pass. */
    private inner class Pass(private val api: DriveApi) {
        private lateinit var root: String
        private lateinit var attFolder: String
        private var attRemote: Map<String, DriveApi.DFile>? = null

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
                if (f != null && f.isFolder && (parent == "root" || parent in f.parents)) return known
            }
            return (api.findFolder(name, parent) ?: api.createFolder(name, parent)).id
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
                        // Folder gone from Drive. Keep it only if it holds unsynced edits.
                        val notes = store.snapshot().notes.filter { it.notebookId == nb.id }
                        if (notes.any { it.dirty }) unlinkNotebook(nb) else store.purgeNotebook(nb.id)
                    }
                    nb.driveId == null -> {
                        val taken = store.snapshot().notebooks.mapNotNull { it.driveId }.toSet()
                        val match = remote.firstOrNull { it.name == nb.name && it.id !in taken }
                        val id = match?.id ?: api.createFolder(nb.name, root).id
                        store.update { idx -> idx.copy(notebooks = idx.notebooks.map { if (it.id == nb.id) it.copy(driveId = id, nameDirty = false) else it }) }
                    }
                    nb.nameDirty -> {
                        api.update(nb.driveId, nb.name, DriveApi.FOLDER, null)
                        store.update { idx -> idx.copy(notebooks = idx.notebooks.map { if (it.id == nb.id) it.copy(nameDirty = false) else it }) }
                    }
                    linkedRemote != null && linkedRemote.name != nb.name -> {
                        store.update { idx -> idx.copy(notebooks = idx.notebooks.map { if (it.id == nb.id) it.copy(name = linkedRemote.name) else it }) }
                    }
                }
            }
            for (f in remote) {
                if (store.snapshot().notebooks.none { it.driveId == f.id }) {
                    store.update { it.copy(notebooks = it.notebooks + Notebook(NoteStore.newId(), f.name, driveId = f.id)) }
                }
            }
        }

        private fun unlinkNotebook(nb: Notebook) = store.update { idx ->
            idx.copy(
                notebooks = idx.notebooks.map { if (it.id == nb.id) it.copy(driveId = null, nameDirty = false) else it },
                notes = idx.notes.map { if (it.notebookId == nb.id) it.copy(driveId = null, driveVersion = null, driveParent = null, dirty = true) else it },
            )
        }

        private suspend fun syncNotes() {
            val books = store.snapshot().notebooks.filter { !it.deleted && it.driveId != null }
            val folderToBook = books.associate { it.driveId!! to it.id }
            val remote = mutableMapOf<String, DriveApi.DFile>()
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
                    meta.driveId == null -> if (store.read(meta.id).isNotBlank()) upload(meta)
                    r == null -> {
                        if (meta.dirty) {
                            store.update { idx -> idx.copy(notes = idx.notes.map { if (it.id == meta.id) it.copy(driveId = null, driveVersion = null, driveParent = null) else it }) }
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
                        when {
                            remoteChanged && meta.dirty -> {
                                val text = download(r)
                                if (text == store.read(meta.id)) {
                                    // Same content on both sides: nothing to resolve.
                                    store.markUploaded(meta.id, r.id, r.version, r.md5, parent, r.name, meta.modified)
                                } else {
                                    val lines = text.split("\n").toMutableList()
                                    val first = lines.indexOfFirst { it.isNotBlank() }.coerceAtLeast(0)
                                    lines[first] = lines[first].trimEnd() + " (conflict)"
                                    store.createNote(meta.notebookId, lines.joinToString("\n"))
                                    upload(meta, force = true)
                                }
                            }
                            remoteChanged -> {
                                val text = download(r)
                                store.applyRemote(meta.id, text, r.version, r.md5, parent, r.name, folderToBook.getValue(parent))
                            }
                            meta.driveMd5 == null && r.md5 != null && !meta.dirty -> {
                                // Adopt the hash for notes synced before md5 was tracked.
                                store.update { idx -> idx.copy(notes = idx.notes.map { if (it.id == meta.id) it.copy(driveMd5 = r.md5, driveVersion = r.version) else it }) }
                            }
                            meta.dirty -> upload(meta)
                            parent != meta.driveParent -> {
                                // Moved to another notebook on Drive (version unchanged).
                                store.update { idx -> idx.copy(notes = idx.notes.map { if (it.id == meta.id) it.copy(notebookId = folderToBook.getValue(parent), driveParent = parent) else it }) }
                            }
                        }
                    }
                }
            }
            for ((id, r) in remote) {
                if (id in seen) continue
                val parent = r.parents.firstOrNull { it in folderToBook } ?: continue
                val text = download(r)
                store.importRemote(folderToBook.getValue(parent), text, r.id, r.version, r.md5, parent, r.name, System.currentTimeMillis())
            }
        }

        private suspend fun download(r: DriveApi.DFile): String {
            val text = api.download(r.id).decodeToString()
            for (name in Md.attachmentRefs(text)) {
                val f = store.attachment(name)
                if (f.exists()) continue
                val ra = attachmentsRemote()[name] ?: continue
                val tmp = java.io.File(f.parentFile, "$name.part")
                tmp.writeBytes(api.download(ra.id))
                tmp.renameTo(f)
                store.update { it.copy(attachments = it.attachments + (name to ra.id)) }
            }
            return text
        }

        private suspend fun attachmentsRemote(): Map<String, DriveApi.DFile> =
            attRemote ?: api.children(attFolder).associateBy { it.name }.also { attRemote = it }

        private suspend fun upload(stale: NoteMeta, force: Boolean = false) {
            val meta = store.note(stale.id) ?: return
            if (!meta.dirty && !force && meta.driveId != null) return
            val nb = store.notebook(meta.notebookId) ?: return
            val parent = nb.driveId ?: return
            val text = store.read(meta.id)
            val stamp = meta.modified

            for (name in Md.attachmentRefs(text)) {
                if (store.snapshot().attachments.containsKey(name)) continue
                val f = store.attachment(name)
                if (!f.exists()) continue
                val id = attachmentsRemote()[name]?.id ?: api.create(name, attFolder, "image/jpeg", f.readBytes()).id
                store.update { it.copy(attachments = it.attachments + (name to id)) }
            }

            val name = uniqueName(meta, parent)
            val bytes = text.toByteArray()
            val f = if (meta.driveId == null) {
                api.create(name, parent, MIME_MD, bytes)
            } else {
                val moved = meta.driveParent != null && meta.driveParent != parent
                api.update(
                    meta.driveId, name, MIME_MD, bytes,
                    addParent = if (moved) parent else null,
                    removeParent = if (moved) meta.driveParent else null,
                )
            }
            store.markUploaded(meta.id, f.id, f.version, f.md5, parent, name, stamp)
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

    companion object {
        const val MIME_MD = "text/markdown"
    }
}

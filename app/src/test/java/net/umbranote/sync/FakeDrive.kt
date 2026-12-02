package net.umbranote.sync

import java.security.MessageDigest

/**
 * An in-memory Google Drive for sync tests. It behaves like the real one where sync depends on it:
 * ids never change, every write bumps the file's version, md5 follows the content, a trashed file
 * drops out of folder listings but can still be fetched by id, and "root" is My Drive.
 *
 * The `remote…` helpers play "someone else, on another device", changing Drive behind the app's back.
 */
class FakeDrive : Drive {
    class Node(
        val id: String,
        var name: String,
        val mime: String,
        val parents: MutableList<String>,
        var bytes: ByteArray,
        var version: Int = 1,
        var trashed: Boolean = false,
        var pinned: Boolean = false,
    ) {
        val text get() = bytes.decodeToString()
    }

    val nodes = linkedMapOf<String, Node>()
    /** Calls that change Drive. A sync with nothing to do must leave this alone. */
    var writes = 0
        private set
    private var nextId = 0

    private fun DriveFile(n: Node) = DriveFile(
        n.id, n.name, n.mime, n.version.toString(), n.parents.toList(),
        md5 = if (n.mime == FOLDER_MIME) null else md5(n.bytes),
        trashed = n.trashed,
        pinned = n.pinned,
    )

    private fun add(name: String, parent: String, mime: String, bytes: ByteArray): Node =
        Node("f${nextId++}", name, mime, mutableListOf(parent), bytes).also { nodes[it.id] = it }

    private fun node(id: String) = nodes[id] ?: throw DriveException(404, "no file $id")

    // ---- Drive -----------------------------------------------------------

    override suspend fun get(id: String) = nodes[id]?.let(::DriveFile)

    override suspend fun children(folderId: String) = childNodes(folderId).map(::DriveFile)

    override suspend fun findFolder(name: String, parent: String) =
        children(parent).firstOrNull { it.isFolder && it.name == name }

    override suspend fun createFolder(name: String, parent: String): DriveFile {
        writes++
        return DriveFile(add(name, parent, FOLDER_MIME, ByteArray(0)))
    }

    override suspend fun download(id: String) = node(id).bytes

    override suspend fun create(name: String, parent: String, mime: String, bytes: ByteArray): DriveFile {
        writes++
        return DriveFile(add(name, parent, mime, bytes))
    }

    override suspend fun update(
        id: String, name: String?, mime: String, bytes: ByteArray?,
        addParent: String?, removeParent: String?,
    ): DriveFile {
        writes++
        val n = node(id)
        name?.let { n.name = it }
        bytes?.let { n.bytes = it }
        removeParent?.let { n.parents.remove(it) }
        addParent?.let { n.parents.add(it) }
        n.version++
        return DriveFile(n)
    }

    override suspend fun clearPinnedProperty(id: String) {
        writes++
        node(id).apply { pinned = false; version++ } // Drive bumps the version for property changes too
    }

    override suspend fun trash(id: String) {
        writes++
        nodes[id]?.trashed = true
    }

    // ---- Looking around (for assertions) ---------------------------------

    fun childNodes(folderId: String) = nodes.values.filter { !it.trashed && folderId in it.parents }

    /** A folder by its path from My Drive, e.g. folder("UmbraNote", "Notes"). */
    fun folder(vararg path: String): Node? {
        var at = "root"
        var found: Node? = null
        for (name in path) {
            found = childNodes(at).firstOrNull { it.mime == FOLDER_MIME && it.name == name } ?: return null
            at = found.id
        }
        return found
    }

    /** The Markdown files in a folder, by name. */
    fun notesIn(folder: Node) = childNodes(folder.id).filter { it.mime != FOLDER_MIME }.associateBy { it.name }

    // ---- Someone else changes Drive --------------------------------------

    fun remoteEdit(id: String, text: String) { node(id).apply { bytes = text.toByteArray(); version++ } }
    fun remoteRename(id: String, name: String) { node(id).apply { this.name = name; version++ } }
    fun remoteMove(id: String, to: Node) { node(id).apply { parents.clear(); parents.add(to.id); version++ } }
    fun remoteDelete(id: String) { node(id).trashed = true }
    /** Pins a file the old way, as a Drive app property (from before pins moved into front matter). */
    fun remoteLegacyPin(id: String) { node(id).apply { pinned = true; version++ } }
    /** Drive bumps versions on its own (e.g. after processing an upload) without changing content. */
    fun serverTouch(id: String) { node(id).version++ }
    fun remoteAddFile(parent: Node, name: String, bytes: ByteArray): Node = add(name, parent.id, MARKDOWN_MIME, bytes)
    fun remoteAddNote(parent: Node, name: String, text: String) = remoteAddFile(parent, name, text.toByteArray())
    fun remoteAddFolder(parent: Node, name: String) = add(name, parent.id, FOLDER_MIME, ByteArray(0))

    private fun md5(b: ByteArray) = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }
}

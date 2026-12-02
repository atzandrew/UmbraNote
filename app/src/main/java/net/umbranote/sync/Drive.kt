package net.umbranote.sync

const val FOLDER_MIME = "application/vnd.google-apps.folder"
const val MARKDOWN_MIME = "text/markdown"

/** A file or folder on Drive, as a sync pass sees it. */
data class DriveFile(
    val id: String,
    val name: String,
    val mime: String,
    val version: String,
    val parents: List<String>,
    /** Content hash; only set for binary (non-Google-Docs) files. */
    val md5: String? = null,
    /** In the bin. Only [Drive.get] can return such a file; folder listings leave them out. */
    val trashed: Boolean = false,
    /** The note is pinned (an app property on the file, so the text stays plain Markdown). */
    val pinned: Boolean = false,
) {
    val isFolder get() = mime == FOLDER_MIME
}

/**
 * The Drive operations a sync pass needs. [DriveApi] talks to Google; the unit tests use an
 * in-memory fake, so sync decisions can be tested without a network or an account.
 */
interface Drive {
    /** The file, or null if it doesn't exist. */
    suspend fun get(id: String): DriveFile?
    /** Everything directly inside [folderId] that isn't in the bin. */
    suspend fun children(folderId: String): List<DriveFile>
    suspend fun findFolder(name: String, parent: String): DriveFile?
    suspend fun createFolder(name: String, parent: String): DriveFile
    suspend fun download(id: String): ByteArray
    suspend fun create(name: String, parent: String, mime: String, bytes: ByteArray): DriveFile
    /** Changes content, name and/or parent folder of a file. Null [name]/[bytes] leave them as they are. */
    suspend fun update(
        id: String, name: String?, mime: String, bytes: ByteArray?,
        addParent: String? = null, removeParent: String? = null,
    ): DriveFile
    /** Sets or clears the file's "pinned" property. Leaves its content alone. */
    suspend fun setPinned(id: String, pinned: Boolean): DriveFile
    /** Moves to the bin; a file that's already gone is fine. */
    suspend fun trash(id: String)
}

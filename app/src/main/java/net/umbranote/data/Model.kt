package net.umbranote.data

import kotlinx.serialization.Serializable

@Serializable
data class Notebook(
    val id: String,
    val name: String,
    val driveId: String? = null,
    /** Renamed locally since the last sync. */
    val nameDirty: Boolean = false,
    /** Deleted locally; removed from Drive at the next sync. */
    val deleted: Boolean = false,
)

@Serializable
data class NoteMeta(
    val id: String,
    val notebookId: String,
    val title: String = "",
    val preview: String = "",
    /** Name of the first attached image, used as the list thumbnail. */
    val thumb: String? = null,
    val created: Long,
    val modified: Long,
    val driveId: String? = null,
    val driveVersion: String? = null,
    /** md5 of the content last uploaded to or downloaded from Drive. */
    val driveMd5: String? = null,
    val driveParent: String? = null,
    val driveName: String? = null,
    /** Changed locally since the last upload. */
    val dirty: Boolean = true,
    /** Deleted locally; trashed on Drive at the next sync. */
    val deleted: Boolean = false,
    /** Shown at the top of its notebook. Kept on Drive as a file property, not in the text. */
    val pinned: Boolean = false,
    /** [pinned] changed locally since the last sync. */
    val pinDirty: Boolean = false,
) {
    /** The same note with no Drive copy: the next sync uploads it as a new file. */
    fun unlinked() = copy(driveId = null, driveVersion = null, driveParent = null)
}

@Serializable
data class Index(
    val notebooks: List<Notebook> = emptyList(),
    val notes: List<NoteMeta> = emptyList(),
    val rootId: String? = null,
    val attachmentsId: String? = null,
    /** Attachment file name -> Drive file id, for files already on Drive. */
    val attachments: Map<String, String> = emptyMap(),
    val lastSync: Long = 0,
)

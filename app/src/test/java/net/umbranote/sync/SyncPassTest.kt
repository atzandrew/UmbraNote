package net.umbranote.sync

import kotlinx.coroutines.runBlocking
import net.umbranote.data.NoteStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Each sync decision, against an in-memory Drive. The pattern: set up both sides, run a pass,
 * then check both sides. "Remote" means a change made on Drive by another device.
 */
class SyncPassTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var store: NoteStore
    private val drive = FakeDrive()

    @Before fun setUp() { store = NoteStore(tmp.newFolder("umbra")) }

    private fun sync() = runBlocking { SyncPass(store, drive).run() }

    /** The notebook every new store starts with ("Notes"). */
    private val home get() = store.snapshot().notebooks.first { !it.deleted }
    private fun note(text: String, notebookId: String = home.id) = store.createNote(notebookId, text).id
    private fun meta(id: String) = store.note(id)!!
    private fun fileOf(id: String) = drive.nodes.getValue(meta(id).driveId!!)
    private fun folder(name: String) = drive.folder("UmbraNote", name)!!
    private fun notesNamed(title: String) = store.snapshot().notes.filter { it.title == title && !it.deleted }

    // ---- First sync and quiet syncs -------------------------------------

    @Test fun firstSyncUploadsNotesIntoTheirNotebookFolder() {
        val id = note("Shopping\nmilk")
        sync()
        val files = drive.notesIn(folder("Notes"))
        assertEquals(setOf("Shopping.md"), files.keys)
        assertEquals("Shopping\nmilk", files.getValue("Shopping.md").text)
        assertEquals(files.getValue("Shopping.md").id, meta(id).driveId)
        assertFalse(meta(id).dirty)
    }

    @Test fun anEmptyNewNoteStaysLocal() {
        val id = note("")
        sync()
        assertTrue(drive.notesIn(folder("Notes")).isEmpty())
        assertNull(meta(id).driveId)
    }

    @Test fun aSyncWithNothingToDoWritesNothing() {
        note("Shopping\nmilk")
        sync()
        val writes = drive.writes
        sync()
        assertEquals(writes, drive.writes)
    }

    @Test fun driveBumpingAVersionOnItsOwnIsNotAnEdit() {
        // Drive raises `version` after uploads without the content changing. Treating that as a
        // remote edit once made every local edit come back as a conflict.
        val id = note("Shopping\nmilk")
        sync()
        drive.serverTouch(fileOf(id).id)
        store.write(id, "Shopping\nmilk\neggs")
        sync()
        assertTrue(notesNamed("Shopping (conflict)").isEmpty())
        assertEquals("Shopping\nmilk\neggs", fileOf(id).text)
    }

    // ---- Edits ------------------------------------------------------------

    @Test fun aLocalEditIsUploadedToTheSameFile() {
        val id = note("Shopping\nmilk")
        sync()
        val fileId = fileOf(id).id
        store.write(id, "Shopping\nmilk\neggs")
        sync()
        assertEquals(fileId, meta(id).driveId)
        assertEquals("Shopping\nmilk\neggs", fileOf(id).text)
        assertFalse(meta(id).dirty)
    }

    @Test fun changingTheTitleRenamesTheFile() {
        val id = note("Shopping\nmilk")
        sync()
        store.write(id, "Groceries\nmilk")
        sync()
        assertEquals("Groceries.md", fileOf(id).name)
    }

    @Test fun aRemoteEditIsDownloaded() {
        val id = note("Shopping\nmilk")
        sync()
        drive.remoteEdit(fileOf(id).id, "Shopping\nbread")
        sync()
        assertEquals("Shopping\nbread", store.read(id))
        assertFalse(meta(id).dirty)
        // The open editor reloads when this goes up.
        assertEquals(1, store.revisions.value[id])
    }

    @Test fun editsOnBothSidesKeepBoth() {
        val id = note("Shopping\nmilk")
        sync()
        store.write(id, "Shopping\nmilk\neggs")
        drive.remoteEdit(fileOf(id).id, "Shopping\nbread")
        sync()
        // The local text wins the original note and file...
        assertEquals("Shopping\nmilk\neggs", store.read(id))
        assertEquals("Shopping\nmilk\neggs", fileOf(id).text)
        // ...and Drive's text survives as a new note, uploaded on the next pass.
        val conflict = notesNamed("Shopping (conflict)").single()
        assertEquals("Shopping (conflict)\nbread", store.read(conflict.id))
        sync()
        assertEquals(setOf("Shopping.md", "Shopping (conflict).md"), drive.notesIn(folder("Notes")).keys)
    }

    @Test fun theSameEditOnBothSidesIsNotAConflict() {
        val id = note("Shopping\nmilk")
        sync()
        store.write(id, "Shopping\nbread")
        drive.remoteEdit(fileOf(id).id, "Shopping\nbread")
        sync()
        assertTrue(notesNamed("Shopping (conflict)").isEmpty())
        assertFalse(meta(id).dirty)
    }

    @Test fun notesWithTheSameTitleGetDifferentFileNames() {
        note("Todo\na")
        note("Todo\nb")
        sync()
        assertEquals(setOf("Todo.md", "Todo 2.md"), drive.notesIn(folder("Notes")).keys)
    }

    // ---- Deletes --------------------------------------------------------

    @Test fun aLocalDeleteTrashesTheFile() {
        val id = note("Shopping\nmilk")
        sync()
        val file = fileOf(id)
        store.deleteNote(id)
        sync()
        assertTrue(file.trashed)
        assertNull(store.note(id))
    }

    @Test fun undoBeforeSyncKeepsTheSameFile() {
        val id = note("Shopping\nmilk")
        sync()
        val before = meta(id)
        val fileId = before.driveId
        store.deleteNote(id)
        store.restoreNote(before, "Shopping\nmilk")
        sync()
        assertEquals(fileId, meta(id).driveId)
        assertFalse(fileOf(id).trashed)
        assertEquals("Shopping\nmilk", store.read(id))
    }

    @Test fun undoAfterSyncBringsTheNoteBackAsANewFile() {
        val id = note("Shopping\nmilk")
        sync()
        val before = meta(id)
        val oldFile = fileOf(id)
        store.deleteNote(id)
        sync() // the delete reaches Drive: old file in the bin, note purged locally
        assertNull(store.note(id))
        store.restoreNote(before, "Shopping\nmilk")
        sync()
        assertTrue(oldFile.trashed)
        assertNotEquals(oldFile.id, meta(id).driveId)
        assertEquals("Shopping\nmilk", fileOf(id).text)
        assertEquals(setOf("Shopping.md"), drive.notesIn(folder("Notes")).keys)
    }

    @Test fun undoOfANeverSyncedNoteBringsItsTextBack() {
        val id = note("Draft\nidea")
        val before = meta(id)
        store.deleteNote(id) // never on Drive: removed outright, file and all
        assertNull(store.note(id))
        store.restoreNote(before, "Draft\nidea")
        assertEquals("Draft\nidea", store.read(id))
        sync()
        assertEquals("Draft\nidea", fileOf(id).text)
    }

    // ---- Pins -----------------------------------------------------------------

    @Test fun aPinGoesUpWithoutTouchingTheText() {
        val id = note("Shopping\nmilk")
        sync()
        val before = fileOf(id).text
        store.setPinned(id, true)
        assertTrue(store.hasUnsynced())
        sync()
        assertTrue(fileOf(id).pinned)
        assertEquals(before, fileOf(id).text)
        assertFalse(meta(id).pinDirty)
        assertFalse(meta(id).dirty)
        val writes = drive.writes
        sync()
        assertEquals("nothing more to do", writes, drive.writes)
    }

    @Test fun aNewNotePinnedBeforeItsFirstSyncArrivesPinned() {
        val id = note("Draft\nidea")
        store.setPinned(id, true)
        sync()
        assertTrue(fileOf(id).pinned)
        assertFalse(meta(id).pinDirty)
    }

    @Test fun aPinFromAnotherDeviceArrives() {
        val id = note("Shopping\nmilk")
        sync()
        drive.remotePin(fileOf(id).id, true)
        sync()
        assertTrue(meta(id).pinned)
        assertFalse(meta(id).dirty)
        drive.remotePin(fileOf(id).id, false)
        sync()
        assertFalse(meta(id).pinned)
    }

    @Test fun aLocalPinWinsOverDrive() {
        val id = note("Shopping\nmilk")
        sync()
        drive.remotePin(fileOf(id).id, true)
        store.setPinned(id, true)
        store.setPinned(id, false) // changed here since the last sync: this side decides
        sync()
        assertFalse(fileOf(id).pinned)
        assertFalse(meta(id).pinned)
    }

    @Test fun aPinnedNoteOnDriveImportsPinned() {
        sync()
        val f = drive.remoteAddNote(folder("Notes"), "Plans.md", "Plans\nsoon")
        drive.remotePin(f.id, true)
        sync()
        assertTrue(notesNamed("Plans").single().pinned)
    }

    @Test fun aPinnedNoteKeepsItsPinThroughAnEdit() {
        val id = note("Shopping\nmilk")
        store.setPinned(id, true)
        sync()
        store.write(id, "Shopping\nmilk\neggs")
        sync()
        assertTrue(fileOf(id).pinned)
        assertTrue(meta(id).pinned)
    }

    @Test fun aRemoteDeleteRemovesTheNote() {
        val id = note("Shopping\nmilk")
        sync()
        drive.remoteDelete(fileOf(id).id)
        sync()
        assertNull(store.note(id))
    }

    @Test fun aRemoteDeleteKeepsUnsyncedLocalEdits() {
        val id = note("Shopping\nmilk")
        sync()
        val oldFile = fileOf(id).id
        drive.remoteDelete(oldFile)
        store.write(id, "Shopping\nmilk\neggs")
        sync()
        assertNotEquals(oldFile, meta(id).driveId)
        assertEquals("Shopping\nmilk\neggs", fileOf(id).text)
        assertFalse(fileOf(id).trashed)
    }

    // ---- Moves ------------------------------------------------------------

    @Test fun aLocalMoveMovesTheFile() {
        val work = store.createNotebook("Work")
        val id = note("Plan\nship it")
        sync()
        val fileId = fileOf(id).id
        store.moveNote(id, work.id)
        sync()
        assertEquals(fileId, meta(id).driveId)
        assertEquals(listOf(folder("Work").id), fileOf(id).parents)
    }

    @Test fun aRemoteMoveMovesTheNote() {
        val work = store.createNotebook("Work")
        val id = note("Plan\nship it")
        sync()
        drive.remoteMove(fileOf(id).id, folder("Work"))
        sync()
        assertEquals(work.id, meta(id).notebookId)
        assertEquals("Plan\nship it", store.read(id))
    }

    // ---- Things that appear on Drive -------------------------------------

    @Test fun aNewFileOnDriveBecomesANote() {
        sync()
        drive.remoteAddNote(folder("Notes"), "Ideas.md", "Ideas\nfly")
        sync()
        val n = notesNamed("Ideas").single()
        assertEquals(home.id, n.notebookId)
        assertEquals("Ideas\nfly", store.read(n.id))
        assertFalse(n.dirty)
    }

    @Test fun aNewFolderOnDriveBecomesANotebook() {
        sync()
        drive.remoteAddFolder(drive.folder("UmbraNote")!!, "Travel")
        sync()
        assertNotNull(store.snapshot().notebooks.singleOrNull { it.name == "Travel" && it.driveId == folder("Travel").id })
    }

    // ---- Notebooks ----------------------------------------------------------

    @Test fun notebookRenamesGoBothWays() {
        sync()
        store.renameNotebook(home.id, "Home")
        sync()
        assertEquals("Home", drive.nodes.getValue(home.driveId!!).name)
        drive.remoteRename(home.driveId!!, "House")
        sync()
        assertEquals("House", home.name)
    }

    @Test fun deletingANotebookTrashesItsFolder() {
        val work = store.createNotebook("Work")
        val id = note("Plan\nship it", work.id)
        sync()
        val workFolder = folder("Work")
        store.deleteNotebook(work.id)
        sync()
        assertTrue(workFolder.trashed)
        assertNull(store.note(id))
        assertTrue(store.snapshot().notebooks.none { it.id == work.id })
    }

    // ---- Pictures -----------------------------------------------------------

    @Test fun aNotesPictureIsUploadedToAttachments() {
        store.attachment("img-1.jpg").writeBytes(byteArrayOf(1, 2, 3))
        note("Pic\n![](../attachments/img-1.jpg)")
        sync()
        val att = drive.childNodes(folder("attachments").id).single()
        assertEquals("img-1.jpg", att.name)
        assertArrayEquals(byteArrayOf(1, 2, 3), att.bytes)
    }

    @Test fun aPictureInARemoteNoteIsDownloaded() {
        sync()
        drive.remoteAddFile(folder("attachments"), "img-2.jpg", byteArrayOf(4, 5))
        drive.remoteAddNote(folder("Notes"), "Other.md", "Other\n![](../attachments/img-2.jpg)")
        sync()
        assertArrayEquals(byteArrayOf(4, 5), store.attachment("img-2.jpg").readBytes())
    }

    // ---- The app's own folders ---------------------------------------------

    @Test fun binningTheUmbraNoteFolderStartsAFreshOne() {
        // If someone puts the whole UmbraNote folder in the Drive bin, notes must not keep
        // syncing into the bin where nobody sees them.
        val id = note("Shopping\nmilk")
        sync()
        drive.remoteDelete(drive.folder("UmbraNote")!!.id)
        store.write(id, "Shopping\nmilk\neggs")
        sync()
        val fresh = drive.folder("UmbraNote")
        assertNotNull("a new UmbraNote folder outside the bin", fresh)
        // The edited note goes up into it (its old notebook folder went to the bin with the rest).
        val n = store.note(id)!!
        val file = drive.nodes.getValue(n.driveId!!)
        assertEquals("Shopping\nmilk\neggs", file.text)
        assertEquals(fresh!!.id, drive.nodes.getValue(file.parents.single()).parents.single())
    }
}

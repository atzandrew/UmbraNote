package net.umbranote.ui

import androidx.compose.foundation.text.contextmenu.builder.item
import androidx.compose.foundation.text.contextmenu.modifier.appendTextContextMenuComponents
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.ViewSidebar
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.StrikethroughS
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.umbranote.MainViewModel
import net.umbranote.data.Index

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorPane(vm: MainViewModel, idx: Index, wide: Boolean) {
    val c = LocalUmbra.current
    val revs by vm.revisions.collectAsStateWithLifecycle()
    val openId = vm.openNoteId
    val meta = idx.notes.firstOrNull { it.id == openId }
    val current = remember { mutableStateOf<EditorState?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { vm.importImage(uri)?.let { current.value?.insertImage(it) } }
    }
    val context = LocalContext.current
    val clipHasImage = rememberClipboardHasImage()
    /** Copies every picture on the clipboard into the note, in order, at the cursor. */
    fun pasteImages() {
        val uris = clipboardImageUris(context)
        if (uris.isEmpty()) return
        scope.launch { uris.forEach { u -> vm.importImage(u)?.let { current.value?.insertImage(it) } } }
    }

    // Pictures from the keyboard (its clipboard panel, image keyboards) go in at the cursor.
    AcceptKeyboardImages(onImage = { u -> vm.importImage(u)?.let { current.value?.insertImage(it) } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding()
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            // "Paste image" in the text fields' long-press menu, when the clipboard holds a picture.
            // Checked as the menu opens, so it never offers a paste that isn't there.
            .appendTextContextMenuComponents {
                if (openId != null && clipboardHasImageNow(context)) {
                    item(key = PasteImageKey, label = "Paste image") { close(); pasteImages() }
                }
            }
                // Ctrl+V (or Shift+Insert) on a hardware keyboard pastes a copied picture. Text on the
                // clipboard falls through to the text field as usual.
                .onPreviewKeyEvent { e ->
                    val paste = e.type == KeyEventType.KeyDown &&
                        ((e.isCtrlPressed && e.key == Key.V) || (e.isShiftPressed && e.key == Key.Insert))
                    if (paste && openId != null && clipHasImage) { pasteImages(); true } else false
                },
        ) {
            // Top bar
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (vm.listVisible) { vm.flush(); vm.listVisible = false } else vm.showList() }) {
                    Icon(Icons.AutoMirrored.Outlined.ViewSidebar, "Show or hide notes", tint = c.accent)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    AnimatedContent(meta?.modified?.let(::friendlyDate) ?: "", label = "date") { d ->
                        Text(d, color = c.muted, fontSize = 13.sp)
                    }
                }
                ComposeButton { vm.newNote(!wide) }
                if (meta != null) NoteMenu(vm, idx, meta.id)
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                AnimatedContent(
                    targetState = openId to (openId?.let { revs[it] } ?: 0),
                    transitionSpec = {
                        val (id, rev) = targetState
                        when {
                            id != null && id == initialState.first -> fadeIn(tween(160)) togetherWith fadeOut(tween(100))
                            id != null && id == vm.freshNoteId && rev == 0 ->
                                (slideInVertically(spring(dampingRatio = 0.78f, stiffness = 380f)) { it / 6 } +
                                    scaleIn(spring(dampingRatio = 0.78f, stiffness = 380f), initialScale = 0.94f) +
                                    fadeIn(tween(200))) togetherWith
                                    (fadeOut(tween(110)) + scaleOut(tween(160), targetScale = 0.97f))
                            // Old and new overlap for the whole fade, so there's no moment of empty page.
                            else -> (fadeIn(tween(220)) + slideInVertically(tween(260)) { 24 }) togetherWith
                                (fadeOut(tween(220)) + slideOutVertically(tween(260)) { -12 })
                        }
                    },
                    label = "note",
                ) { (id, rev) ->
                    if (id == null) {
                        EmptyEditor { vm.newNote(!wide) }
                    } else {
                        val state = remember(id, rev) { EditorState(vm.noteText(id)) }
                        if (id == vm.openNoteId) SideEffect { current.value = state }
                        NoteEditor(
                            state = state,
                            autoFocus = id == vm.freshNoteId && rev == 0,
                            onChange = { vm.onEdit(id, it) },
                            resolveImage = { imageModel(it, vm.attachDir) },
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = WindowInsets.isImeVisible && openId != null,
                enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 500f)) { it } + fadeIn(),
                exit = slideOutVertically(tween(140)) { it } + fadeOut(tween(140)),
            ) {
                FormatBar(
                    canPaste = clipHasImage,
                    onAction = { a ->
                        val st = current.value ?: return@FormatBar
                        when (a) {
                            Fmt.Heading -> st.cycleHeading()
                            Fmt.Bold -> st.wrap("**")
                            Fmt.Italic -> st.wrap("*")
                            Fmt.Strike -> st.wrap("~~")
                            Fmt.Bullet -> st.toggleBullet()
                            Fmt.Check -> st.toggleChecklist()
                            Fmt.Table -> st.insertTable()
                            Fmt.Image -> picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            Fmt.Paste -> pasteImages()
                            Fmt.Hide -> focus.clearFocus()
                        }
                    },
                )
            }
        }
    }
}

private enum class Fmt(val icon: ImageVector, val label: String) {
    Heading(Icons.Outlined.TextFields, "Heading"),
    Bold(Icons.Outlined.FormatBold, "Bold"),
    Italic(Icons.Outlined.FormatItalic, "Italic"),
    Strike(Icons.Outlined.StrikethroughS, "Strikethrough"),
    Bullet(Icons.AutoMirrored.Outlined.FormatListBulleted, "Bulleted list"),
    Check(Icons.Outlined.CheckBox, "Checklist"),
    Table(Icons.Outlined.TableChart, "Table"),
    Image(Icons.Outlined.AddPhotoAlternate, "Picture"),
    /** Only shown while the clipboard holds a picture. */
    Paste(Icons.Outlined.ContentPaste, "Paste picture"),
    Hide(Icons.Outlined.KeyboardHide, "Hide keyboard"),
}

@Composable
private fun FormatBar(canPaste: Boolean, onAction: (Fmt) -> Unit) {
    val c = LocalUmbra.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
            // One solid, grained surface: rounded, no outline, no sheen.
            .glass(
                RoundedCornerShape(14.dp), elevation = 12.dp, lit = false,
                // A step lighter than the panes around it: lifted grey on dark themes, white on light.
                fill = if (c.dark) lerp(c.glassStrong.copy(alpha = 1f), Color.White, 0.09f) else Color.White,
            ),
    ) {
        // Equal slots across the full width, so every button fits; no sideways scrolling.
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Fmt.entries.filter { it != Fmt.Paste || canPaste }.forEach { f ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    IconButton(onClick = { onAction(f) }, modifier = Modifier.size(42.dp)) {
                        Icon(f.icon, f.label, tint = if (f == Fmt.Hide) c.muted else c.accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyEditor(onNew: () -> Unit) {
    val c = LocalUmbra.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("No note selected", color = c.muted, fontSize = 17.sp)
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onNew) { Text("New note", color = c.accent) }
    }
}

@Composable
private fun NoteMenu(vm: MainViewModel, idx: Index, noteId: String) {
    val c = LocalUmbra.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, "More", tint = c.accent) }
        NoteActionsMenu(
            expanded = open, onDismiss = { open = false },
            notebooks = idx.notebooks, currentNotebookId = idx.notes.firstOrNull { it.id == noteId }?.notebookId,
            onMove = { vm.moveNote(noteId, it) },
            onDelete = { vm.deleteNote(noteId); vm.listVisible = true },
            pinned = idx.notes.firstOrNull { it.id == noteId }?.pinned == true,
            onPin = { vm.setPinned(noteId, it) },
            deleteLabel = "Delete note",
        )
    }
}

/**
 * True while the clipboard holds a picture. Only the clip's description is read (no "pasted from
 * your clipboard" notice); it is checked again whenever the clip changes or the window regains
 * focus, e.g. after copying a picture in another app.
 */
@Composable
private fun rememberClipboardHasImage(): Boolean {
    val context = LocalContext.current
    val cm = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    var has by remember { mutableStateOf(false) }
    fun check() { has = cm?.primaryClipDescription?.hasMimeType("image/*") == true }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) { if (focused) check() }
    DisposableEffect(cm) {
        val l = ClipboardManager.OnPrimaryClipChangedListener { check() }
        cm?.addPrimaryClipChangedListener(l)
        onDispose { cm?.removePrimaryClipChangedListener(l) }
    }
    return has
}

/** Content URIs of the pictures on the clipboard (reading them grants this app access). */
private fun clipboardImageUris(context: Context): List<Uri> {
    val cm = context.getSystemService(ClipboardManager::class.java) ?: return emptyList()
    val clip = cm.primaryClip ?: return emptyList()
    if (!clip.description.hasMimeType("image/*")) return emptyList()
    return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
}

/** Key for the "Paste image" entry in the text long-press menu. */
private object PasteImageKey

/** True if the clipboard holds a picture right now (reads only its description, not the picture). */
private fun clipboardHasImageNow(context: Context): Boolean =
    context.getSystemService(ClipboardManager::class.java)?.primaryClipDescription?.hasMimeType("image/*") == true

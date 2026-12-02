package net.umbranote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.umbranote.MainViewModel
import net.umbranote.data.Index
import net.umbranote.data.Notebook

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotebookPanel(vm: MainViewModel, idx: Index, progress: Float) {
    val c = LocalUmbra.current
    val books = idx.notebooks.filter { !it.deleted }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Notebook?>(null) }
    LaunchedEffect(vm.notebooksOpen) { if (!vm.notebooksOpen) adding = false }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 6.dp)) {
        Text(
            "Notebooks", color = c.text, fontSize = 28.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 22.dp, top = 14.dp, bottom = 10.dp),
        )
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(books, key = { _, b -> b.id }) { i, nb ->
                // Rows slide in one after another as the panel opens.
                val local = ((progress * 1.6f) - i * 0.07f).coerceIn(0f, 1f)
                val count = idx.notes.count { it.notebookId == nb.id && !it.deleted }
                val sel = nb.id == vm.notebookId
                val bg by animateColorAsState(if (sel) c.selected else Color.Transparent, label = "nbBg")
                Row(
                    Modifier
                        .animateItem()
                        .graphicsLayer { alpha = local; translationX = (1f - local) * -60.dp.toPx() }
                        .fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)
                        .clip(OptionShape).background(bg)
                        .combinedClickable(onClick = { vm.selectNotebook(nb.id) }, onLongClick = { editing = nb })
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Book, null, tint = if (sel) c.accent else c.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(nb.name, color = c.text, fontSize = 17.sp, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("$count", color = c.muted, fontSize = 14.sp)
                }
            }
            item(key = "new") {
                Column(Modifier.animateItem()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)
                            .clip(OptionShape).clickable { adding = !adding }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.CreateNewFolder, null, tint = c.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("New notebook", color = c.accent, fontSize = 17.sp)
                    }
                    AnimatedVisibility(adding, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        NewNotebookField(onDone = { name -> adding = false; if (name.isNotBlank()) vm.createNotebook(name) })
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable { vm.notebooksOpen = false; vm.settingsOpen = true }
                .padding(horizontal = 22.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Settings, null, tint = c.muted, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text("Settings & sync", color = c.muted, fontSize = 15.sp)
        }
    }

    editing?.let { nb -> NotebookDialog(vm, nb, canDelete = books.size > 1) { editing = null } }
}

@Composable
private fun NewNotebookField(onDone: (String) -> Unit) {
    val c = LocalUmbra.current
    var name by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.requestFocus() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
            .clip(RectangleShape).background(c.faint.copy(alpha = 0.5f)).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
            if (name.isEmpty()) Text("Name", color = c.muted, fontSize = 16.sp)
            BasicTextField(
                name, { name = it }, singleLine = true,
                textStyle = TextStyle(color = c.text, fontSize = 16.sp, fontFamily = LocalUmbraType.current.family),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(name) }),
                modifier = Modifier.fillMaxWidth().focusRequester(fr),
            )
        }
        TextButton(onClick = { onDone(name) }) { Text("Create", color = c.accent) }
    }
}

@Composable
private fun NotebookDialog(vm: MainViewModel, nb: Notebook, canDelete: Boolean, onDismiss: () -> Unit) {
    val c = LocalUmbra.current
    var name by remember { mutableStateOf(nb.name) }
    var confirmDelete by remember { mutableStateOf(false) }
    val count = vm.index.value.notes.count { it.notebookId == nb.id && !it.deleted }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (confirmDelete) "Delete “${nb.name}”?" else "Notebook") },
        text = {
            if (confirmDelete) Text("This deletes the notebook and its $count notes, here and in Google Drive (they go to the Drive bin).")
            else OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") })
        },
        confirmButton = {
            if (confirmDelete) TextButton(onClick = { vm.deleteNotebook(nb.id); onDismiss() }) { Text("Delete", color = c.danger) }
            else TextButton(onClick = { vm.renameNotebook(nb.id, name); onDismiss() }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (!confirmDelete && canDelete) TextButton(onClick = { confirmDelete = true }) { Text("Delete…", color = c.danger) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

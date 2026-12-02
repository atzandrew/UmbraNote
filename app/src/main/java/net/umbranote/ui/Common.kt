package net.umbranote.ui

import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch
import net.umbranote.data.Notebook

// Small pieces shared by several screens.

/** New-note button with a small squash-and-spin on press. */
@Composable
fun ComposeButton(onClick: () -> Unit) {
    val c = LocalUmbra.current
    val scope = rememberCoroutineScope()
    val pop = remember { Animatable(1f) }
    val spin = remember { Animatable(0f) }
    IconButton(onClick = {
        scope.launch { pop.snapTo(0.78f); pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 700f)) }
        scope.launch { spin.snapTo(-14f); spin.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = 500f)) }
        onClick()
    }) {
        Icon(
            Icons.Outlined.EditNote, "New note", tint = c.accent,
            modifier = Modifier.size(28.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value; rotationZ = spin.value },
        )
    }
}

/** "3:41 PM", "Yesterday", "Tuesday", or a short date for anything older. */
fun friendlyDate(ms: Long): String {
    val z = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(ms).atZone(z)
    val today = LocalDate.now(z)
    return when (dt.toLocalDate()) {
        today -> dt.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        today.minusDays(1) -> "Yesterday"
        else -> if (dt.toLocalDate().isAfter(today.minusDays(7))) dt.format(DateTimeFormatter.ofPattern("EEEE"))
        else dt.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))
    }
}

/**
 * A note's actions: "Move to…" (which then lists the other notebooks) and "Delete". Used by the
 * long-press on a note in the list and by the editor's ⋮ button.
 */
@Composable
fun NoteActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    notebooks: List<Notebook>,
    currentNotebookId: String?,
    onMove: (notebookId: String) -> Unit,
    onDelete: () -> Unit,
    pinned: Boolean,
    onPin: (Boolean) -> Unit,
    deleteLabel: String = "Delete",
) {
    val c = LocalUmbra.current
    var picking by remember { mutableStateOf(false) }
    DropdownMenu(expanded, onDismissRequest = { picking = false; onDismiss() }) {
        if (!picking) {
            DropdownMenuItem(
                text = { Text(if (pinned) "Unpin" else "Pin") },
                leadingIcon = { Icon(Icons.Outlined.PushPin, null) },
                onClick = { onDismiss(); onPin(!pinned) },
            )
            DropdownMenuItem(
                text = { Text("Move to…") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null) },
                onClick = { picking = true },
            )
            DropdownMenuItem(
                text = { Text(deleteLabel, color = c.danger) },
                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = c.danger) },
                onClick = { onDismiss(); onDelete() },
            )
        } else {
            notebooks.filter { !it.deleted && it.id != currentNotebookId }.forEach { nb ->
                DropdownMenuItem(text = { Text(nb.name) }, onClick = { picking = false; onDismiss(); onMove(nb.id) })
            }
        }
    }
}

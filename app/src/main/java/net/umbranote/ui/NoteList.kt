package net.umbranote.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.lerp
import net.umbranote.MainViewModel
import net.umbranote.data.Index
import net.umbranote.data.NoteMeta
import net.umbranote.sync.SyncEngine
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteListPane(vm: MainViewModel, idx: Index, wide: Boolean) {
    val c = LocalUmbra.current
    val book = idx.notebooks.firstOrNull { it.id == vm.notebookId }
    val notes = remember(idx, vm.notebookId) { vm.notesIn(idx, vm.notebookId) }
    val searching = vm.query.isNotBlank()
    val results = remember(idx, vm.query) { vm.store.search(vm.query) }
    val status by vm.syncStatus.collectAsStateWithLifecycle()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // The pull-to-refresh spinner is only for a pull the user made. Background syncs (app start,
    // leaving a note, after edits) only show in the header icon.
    // Anything Drive doesn't have yet. New notes nobody has typed in stay local, so they don't count.
    val unsynced = remember(idx) {
        idx.notes.any { it.deleted || (it.dirty && (it.driveId != null || vm.store.read(it.id).isNotBlank())) } ||
            idx.notebooks.any { it.deleted || it.nameDirty || it.driveId == null }
    }
    var pulled by remember { mutableStateOf(false) }

    // When a note moves to the top (it was just edited), the list would otherwise keep the old top
    // row pinned, leaving the moved note above the visible area, which looks like it vanished.
    // Scroll smoothly up with it instead.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val topId = if (searching) null else notes.firstOrNull()?.id
    var lastTop by remember { mutableStateOf(topId) }
    LaunchedEffect(topId) {
        if (topId != null && lastTop != null && topId != lastTop) {
            listState.animateScrollToItem(0)
        }
        lastTop = topId
    }
    LaunchedEffect(pulled) {
        if (!pulled) return@LaunchedEffect
        withTimeoutOrNull(3_000) { vm.syncStatus.first { it is SyncEngine.Status.Running } }
        vm.syncStatus.first { it !is SyncEngine.Status.Running }
        pulled = false
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // Header: notebook name opens the notebook panel.
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val arrow by animateFloatAsState(if (vm.notebooksOpen) -90f else 0f, panelSpring(), label = "arrow")
            Row(
                Modifier.weight(1f).clip(OptionShape)
                    .clickable { vm.notebooksOpen = true }.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedContent(
                    book?.name ?: "",
                    transitionSpec = {
                        (fadeIn(spring(stiffness = 500f)) + androidx.compose.animation.slideInVertically { it / 2 }) togetherWith
                            (fadeOut() + androidx.compose.animation.slideOutVertically { -it / 2 })
                    },
                    label = "bookName",
                ) { name ->
                    Text(name, color = c.text, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(
                    Icons.Outlined.ExpandMore, "Notebooks", tint = c.accent,
                    modifier = Modifier.padding(start = 4.dp).graphicsLayer { rotationZ = arrow },
                )
            }
            SyncIcon(status, unsynced) { vm.syncNow() }
            IconButton(onClick = { vm.settingsOpen = true }) { Icon(Icons.Outlined.Settings, "Settings", tint = c.muted) }
        }

        SearchField(vm.query, { vm.query = it })

        PullToRefreshBox(
            isRefreshing = pulled,
            onRefresh = { pulled = true; vm.syncNow() },
            modifier = Modifier.weight(1f),
        ) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                if (searching) {
                    items(results, key = { it.first.id }) { (n, snippet) ->
                        val nbName = idx.notebooks.firstOrNull { it.id == n.notebookId }?.name ?: ""
                        NoteRow(
                            vm, idx, n, selected = n.id == vm.openNoteId,
                            subtitle = { SnippetText(snippet, vm.query, nbName) },
                            modifier = Modifier.animateItem(),
                        ) {
                            if (n.notebookId != vm.notebookId) vm.selectNotebook(n.notebookId)
                            vm.openNote(n.id, !wide)
                        }
                    }
                    if (results.isEmpty()) item { Empty("No matches") }
                } else {
                    items(notes, key = { it.id }) { n ->
                        NoteRow(vm, idx, n, selected = n.id == vm.openNoteId, modifier = Modifier.animateItem(
                            fadeInSpec = spring(stiffness = 300f),
                            // Slow enough to follow a note as it moves to the top after an edit.
                            placementSpec = spring(dampingRatio = 0.9f, stiffness = 160f),
                        )) {
                            // Leaving an empty search for a note drops its focus (and the keyboard).
                            // With something typed, the search stays as it is.
                            if (vm.query.isBlank()) focusManager.clearFocus()
                            vm.openNote(n.id, !wide)
                        }
                    }
                    if (notes.isEmpty()) item { Empty("No notes yet") }
                }
            }
        }

        // Footer: note count and the compose button.
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (searching) "${results.size} found" else "${notes.size} ${if (notes.size == 1) "note" else "notes"}",
                color = c.muted, fontSize = 13.sp, modifier = Modifier.weight(1f),
            )
            ComposeButton { vm.newNote(!wide) }
        }
    }
}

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

/**
 * Small, header-only sync state: a spinning arrow while syncing, a dotted cloud while local changes
 * wait to go up, a solid cloud when everything is on Drive.
 */
@Composable
private fun SyncIcon(status: SyncEngine.Status, unsynced: Boolean, onClick: () -> Unit) {
    val c = LocalUmbra.current
    val spin = remember { Animatable(0f) }
    val running = status is SyncEngine.Status.Running
    LaunchedEffect(running) {
        if (running) while (true) {
            spin.snapTo(0f)
            spin.animateTo(-360f, androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing))
        } else spin.animateTo(0f)
    }
    val state = when {
        status == SyncEngine.Status.Off -> "off"
        running -> "running"
        status is SyncEngine.Status.Failed || status == SyncEngine.Status.NeedsSignIn -> "error"
        unsynced -> "pending"
        else -> "done"
    }
    IconButton(onClick = onClick) {
        AnimatedContent(state, transitionSpec = { scaleIn() + fadeIn() togetherWith scaleOut() + fadeOut() }, label = "syncIcon") { st ->
            when (st) {
                "off" -> Icon(Icons.Outlined.CloudOff, "Sync off", tint = c.muted.copy(alpha = 0.5f))
                "running" -> Icon(Icons.Outlined.Sync, "Syncing", tint = c.accent, modifier = Modifier.graphicsLayer { rotationZ = spin.value })
                "error" -> Icon(Icons.Outlined.ErrorOutline, "Sync problem", tint = Color(0xFFFF6961))
                "pending" -> DottedCloud(c.muted, Modifier.size(24.dp))
                else -> Icon(Icons.Outlined.CloudDone, "Synced", tint = c.muted)
            }
        }
    }
}

/** Cloud outline drawn with a dashed stroke: "not on Drive yet". */
@Composable
private fun DottedCloud(color: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val u = size.minDimension / 24f
        fun circle(cx: Float, cy: Float, r: Float) = androidx.compose.ui.graphics.Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset(cx * u, cy * u), r * u))
        }
        val base = androidx.compose.ui.graphics.Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(3f * u, 11.5f * u, 21f * u, 19f * u, 3.75f * u, 3.75f * u))
        }
        val cloud = androidx.compose.ui.graphics.Path().apply {
            op(base, circle(8.5f, 12.5f, 4f), androidx.compose.ui.graphics.PathOperation.Union)
        }
        val full = androidx.compose.ui.graphics.Path().apply {
            op(cloud, circle(14f, 10.5f, 5.5f), androidx.compose.ui.graphics.PathOperation.Union)
        }
        drawPath(
            full, color,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 1.8f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round,
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(0.1f * u, 3.1f * u)),
            ),
        )
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val c = LocalUmbra.current
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // Active: the box brightens and its border lightens. A short, even ease; nothing bounces.
    val k by animateFloatAsState(
        if (focused) 1f else 0f,
        androidx.compose.animation.core.tween(220, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "searchFocus",
    )
    val bg = if (c.dark) lerp(Color.Black.copy(alpha = 0.28f), Color.White.copy(alpha = 0.08f), k)
        else lerp(Color.White.copy(alpha = 0.55f), Color.White, k)
    val edge = if (c.dark) lerp(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.42f), k)
        else lerp(Color.Black.copy(alpha = 0.14f), Color.Black.copy(alpha = 0.08f), k)

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(OptionShape)
            .background(bg)
            .border(1.dp, edge, OptionShape)
            // The whole box takes the tap, not just the text.
            .clickable(remember { MutableInteractionSource() }, indication = null) { fr.requestFocus() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = lerp(c.muted, c.text, 0.35f * k), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search", color = c.muted, fontSize = 16.sp, modifier = Modifier.graphicsLayer { alpha = 1f - 0.3f * k })
            BasicTextField(
                query, onQuery, singleLine = true,
                textStyle = TextStyle(color = c.text, fontSize = 16.sp, fontFamily = LocalUmbraType.current.family),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth().focusRequester(fr).onFocusChanged { focused = it.isFocused },
            )
        }
        AnimatedVisibility(query.isNotEmpty(), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
            Icon(
                Icons.Outlined.Close, "Clear", tint = c.muted,
                modifier = Modifier.size(20.dp).clip(CircleShape).clickable { onQuery("") },
            )
        }
    }
}

@Composable
private fun Empty(text: String) {
    val c = LocalUmbra.current
    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
        Text(text, color = c.muted, fontSize = 15.sp)
    }
}

@Composable
private fun SnippetText(snippet: String, query: String, notebook: String) {
    val c = LocalUmbra.current
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = c.accent, fontWeight = FontWeight.Medium)) { append(notebook) }
        append("  ")
        val i = snippet.indexOf(query.trim(), ignoreCase = true)
        if (i < 0) append(snippet) else {
            append(snippet.substring(0, i))
            withStyle(SpanStyle(color = c.text, background = c.selected, fontWeight = FontWeight.SemiBold)) {
                append(snippet.substring(i, i + query.trim().length))
            }
            append(snippet.substring(i + query.trim().length))
        }
    }
    Text(text, color = c.muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun NoteRow(
    vm: MainViewModel,
    idx: Index,
    n: NoteMeta,
    selected: Boolean,
    modifier: Modifier = Modifier,
    subtitle: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val c = LocalUmbra.current
    var menu by remember { mutableStateOf(false) }
    var moveMenu by remember { mutableStateOf(false) }
    // Selected: a dense accent fill with a border darker than the accent, so it reads as pressed in.
    // Selected: a solid card lifted by a soft drop shadow, no border. Dark themes use the theme's
    // darkest colour; light themes use pure white. The card is its own layer whose alpha fades the
    // fill and the shadow together, so no half-transparent fill shows a dark shadow through it.
    val sel by animateFloatAsState(
        if (selected) 1f else 0f,
        androidx.compose.animation.core.tween(240, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "rowSel",
    )
    val cardCol = if (c.dark) c.backdrop else Color.White
    val shadowCol = if (c.dark) Color.Black else Color(0x552A2F45)
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue == SwipeToDismissBoxValue.EndToStart) vm.deleteNote(n.id)
    }

    SwipeToDismissBox(
        state = swipe,
        enableDismissFromStartToEnd = false,
        modifier = modifier,
        backgroundContent = {
            val p = swipe.progress
            // Rows are see-through now, so the red layer is only drawn while a swipe is under way.
            if (swipe.dismissDirection != SwipeToDismissBoxValue.EndToStart) return@SwipeToDismissBox
            Box(
                Modifier.fillMaxSize().padding(vertical = 2.dp).clip(OptionShape)
                    .background(Color(0xFFE5484D)).padding(end = 22.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    Icons.Outlined.Delete, "Delete", tint = Color.White,
                    modifier = Modifier.graphicsLayer { val s = 0.7f + 0.5f * p.coerceIn(0f, 0.6f); scaleX = s; scaleY = s },
                )
            }
        },
    ) {
        Box {
            if (sel > 0.001f) {
                Box(
                    Modifier.matchParentSize().padding(vertical = 2.dp)
                        .graphicsLayer {
                            alpha = sel
                            val k = 0.97f + 0.03f * sel
                            scaleX = k; scaleY = k
                            shadowElevation = 6.dp.toPx()
                            shape = OptionShape; clip = true
                            ambientShadowColor = shadowCol; spotShadowColor = shadowCol
                        }
                        .background(cardCol)
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp)
                    .then(if (swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart) Modifier.glass(OptionShape, elevation = 0.dp, strong = true) else Modifier)
                    .clip(OptionShape)
                    .combinedClickable(onClick = onClick, onLongClick = { menu = true })
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        n.title.ifEmpty { "New Note" }, color = c.text, fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    if (subtitle != null) subtitle() else Row {
                        Text(friendlyDate(n.modified), color = c.text.copy(alpha = 0.75f), fontSize = 14.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            n.preview.ifEmpty { "No additional text" }, color = c.muted, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                n.thumb?.let { t ->
                    Spacer(Modifier.width(10.dp))
                    AsyncImage(
                        model = vm.store.attachment(t), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(46.dp).clip(RectangleShape),
                    )
                }
            }
            DropdownMenu(menu, onDismissRequest = { menu = false; moveMenu = false }) {
                if (!moveMenu) {
                    DropdownMenuItem(
                        text = { Text("Move to…") }, leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null) },
                        onClick = { moveMenu = true },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = Color(0xFFE5484D)) },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = Color(0xFFE5484D)) },
                        onClick = { menu = false; vm.deleteNote(n.id) },
                    )
                } else {
                    idx.notebooks.filter { !it.deleted && it.id != n.notebookId }.forEach { nb ->
                        DropdownMenuItem(text = { Text(nb.name) }, onClick = { menu = false; moveMenu = false; vm.moveNote(n.id, nb.id) })
                    }
                }
            }
        }
    }
}

package net.umbranote.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.umbranote.MainViewModel
import net.umbranote.data.Index
import net.umbranote.data.NoteMeta
import net.umbranote.sync.SyncEngine

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteListPane(vm: MainViewModel, idx: Index, wide: Boolean) {
    val c = LocalUmbra.current
    val book = idx.notebooks.firstOrNull { it.id == vm.notebookId }
    val notes = remember(idx, vm.notebookId) { vm.notesIn(idx, vm.notebookId) }
    val searching = vm.query.isNotBlank()
    val results = remember(idx, vm.query) { vm.search(vm.query) }
    val status by vm.syncStatus.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val unsynced = remember(idx) { vm.hasUnsynced(idx) }
    // The pull-to-refresh spinner is only for a pull the user made. Background syncs (app start,
    // leaving a note, after edits) only show in the header icon.
    var pulled by remember { mutableStateOf(false) }

    // When a note moves to the top (it was just edited), the list would otherwise keep the old top
    // row pinned, leaving the moved note above the visible area, which looks like it vanished.
    // Scroll smoothly up with it instead.
    val listState = rememberLazyListState()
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
                        (fadeIn(spring(stiffness = 500f)) + slideInVertically { it / 2 }) togetherWith
                            (fadeOut() + slideOutVertically { -it / 2 })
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

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val c = LocalUmbra.current
    val fr = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // Active: the box brightens and its border lightens. A short, even ease; nothing bounces.
    val k by animateFloatAsState(
        if (focused) 1f else 0f,
        tween(220, easing = FastOutSlowInEasing),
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
    // Selected: a solid card lifted by a soft drop shadow, no border. Dark themes use the theme's
    // darkest colour; light themes use pure white. The card is its own layer whose alpha fades the
    // fill and the shadow together, so no half-transparent fill shows a dark shadow through it.
    val sel by animateFloatAsState(
        if (selected) 1f else 0f,
        tween(240, easing = FastOutSlowInEasing),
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
                    .background(c.danger).padding(end = 22.dp),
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
                        model = vm.attachment(t), contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(46.dp).clip(RectangleShape),
                    )
                }
            }
            NoteActionsMenu(
                expanded = menu, onDismiss = { menu = false },
                notebooks = idx.notebooks, currentNotebookId = n.notebookId,
                onMove = { vm.moveNote(n.id, it) },
                onDelete = { vm.deleteNote(n.id) },
            )
        }
    }
}

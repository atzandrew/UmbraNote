package net.umbranote.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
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
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.umbranote.MainViewModel
import net.umbranote.data.Index
import net.umbranote.data.ListEntry
import net.umbranote.data.NoteMeta
import net.umbranote.data.NoteSort
import net.umbranote.data.sortDate
import net.umbranote.sync.SyncEngine

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteListPane(vm: MainViewModel, idx: Index, wide: Boolean, swipe: SwipeOpen) {
    val c = LocalUmbra.current
    val book = idx.notebooks.firstOrNull { it.id == vm.notebookId }
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    // Sorted, pinned first, in sections ("Pinned", "Today", "Yesterday", ... or "Notes").
    val entries = remember(idx, vm.notebookId, prefs.sort, prefs.groupByDate) { vm.notesIn(idx, vm.notebookId, prefs) }
    val notes = remember(entries) { entries.filterIsInstance<ListEntry.Note>().map { it.meta } }
    val searching = vm.query.isNotBlank()
    val results = remember(idx, vm.query) { vm.search(vm.query) }
    val status by vm.syncStatus.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val unsynced = remember(idx) { vm.hasUnsynced(idx) }
    // The pull-to-refresh spinner is only for a pull the user made. Background syncs (app start,
    // leaving a note, after edits) only show in the header icon.
    var pulled by remember { mutableStateOf(false) }
    /** The note swiped open onto its Delete button, if any. Scrolling the list closes it. */

    // When a note moves to the top (it was just edited), the list would otherwise keep the old top
    // row pinned, leaving the moved note above the visible area, which looks like it vanished.
    // Scroll smoothly up with it instead.
    val listState = rememberLazyListState()
    // An edit moves a note to the top of its group; pinned notes sit above, so follow the first unpinned.
    val topId = if (searching) null else (notes.firstOrNull { !it.pinned } ?: notes.firstOrNull())?.id
    var lastTop by remember { mutableStateOf(topId) }
    LaunchedEffect(topId) {
        if (topId != null && lastTop != null && topId != lastTop) {
            listState.animateScrollToItem(0)
        }
        lastTop = topId
    }
    LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress) swipe.row = null }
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
            SortButton(prefs.sort, prefs.groupByDate) { sort, group -> vm.updatePrefs { it.copy(sort = sort, groupByDate = group) } }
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
                            swipe = swipe,
                            subtitle = { SnippetText(snippet, vm.query, nbName) },
                            modifier = Modifier.animateItem(),
                        ) {
                            if (n.notebookId != vm.notebookId) vm.selectNotebook(n.notebookId)
                            vm.openNote(n.id, !wide)
                        }
                    }
                    if (results.isEmpty()) item { Empty("No matches") }
                } else {
                    items(
                        entries,
                        key = { it.key },
                        contentType = { it::class },
                    ) { e ->
                        if (e is ListEntry.Header) {
                            SectionHeader(e.label, Modifier.animateItem())
                            return@items
                        }
                        val n = (e as ListEntry.Note).meta
                        NoteRow(
                            vm, idx, n, selected = n.id == vm.openNoteId,
                            swipe = swipe, date = n.sortDate(prefs.sort),
                            modifier = Modifier.animateItem(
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

/**
 * One note in the list. Swiping left slides it open onto a red Delete button (it never deletes by
 * itself); tap the button to delete. Only one row is open at a time ([open]/[onOpenChange]), and a
 * tap on the row, a scroll or opening another row closes it. While it's open, the slide and the
 * glass card's shadow stay inside the row's outline, so nothing draws over the list's edge.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteRow(
    vm: MainViewModel,
    idx: Index,
    n: NoteMeta,
    selected: Boolean,
    swipe: SwipeOpen,
    modifier: Modifier = Modifier,
    subtitle: (@Composable () -> Unit)? = null,
    /** The date shown under the title: the one the list is sorted by. */
    date: Long = n.modified,
    onClick: () -> Unit,
) {
    val c = LocalUmbra.current
    var menu by remember { mutableStateOf(false) }
    val open = swipe.row == n.id
    fun onOpenChange(o: Boolean) {
        if (o) swipe.row = n.id else if (swipe.row == n.id) swipe.row = null
    }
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

    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val reveal = with(LocalDensity.current) { DeleteReveal.toPx() }
    /**
     * How far the note has slid: left uncovers Delete (-reveal = open on it), right uncovers Pin
     * (let go past halfway and it pins, then slides back).
     */
    val slide = remember { Animatable(0f) }
    val deleteSide by remember { derivedStateOf { slide.value < -0.5f } }
    val pinSide by remember { derivedStateOf { slide.value > 0.5f } }
    val sliding = deleteSide || pinSide
    var width by remember { mutableIntStateOf(0) }
    /**
     * Settling back to rest from one side must not overshoot onto the other: that would flash the
     * other side's button for a frame or two. So the spring is fenced at rest on the far side.
     */
    fun fenceAtRest() {
        if (slide.value > 0f) slide.updateBounds(lowerBound = 0f, upperBound = null)
        else slide.updateBounds(lowerBound = null, upperBound = 0f)
    }
    LaunchedEffect(open) { if (!open) { fenceAtRest(); slide.animateTo(0f, CloseSpring) } }
    /** 0 at rest .. 1 slid a full button's width, either way. */
    val openness = { (abs(slide.value) / reveal).coerceIn(0f, 1f) }

    fun delete() {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        scope.launch {
            slide.animateTo(-width.toFloat(), tween(200, easing = FastOutSlowInEasing))
            onOpenChange(false)
            vm.deleteNote(n.id)
        }
    }

    Box(
        modifier
            .padding(vertical = 2.dp)
            .onSizeChanged { width = it.width }
            .then(if (sliding) Modifier.clip(OptionShape).drawWithContent {
                drawContent()
                // An edged frame on the row's own outline, drawn over the card: it stays put while the
                // card slides beneath it, brightest at the top-left corner and fading along both edges.
                val a = openness()
                if (a <= 0f) return@drawWithContent
                val reach = size.height * 2.2f
                // White light on dark themes; on light ones white wouldn't show, so a faint dark line.
                val (ink, peak) = if (c.dark) Color.White to 0.665f else Color.Black to 0.18f
                val brush = Brush.linearGradient(
                    0f to ink.copy(alpha = peak * a),
                    0.5f to ink.copy(alpha = peak * 0.47f * a),
                    1f to ink.copy(alpha = 0f),
                    start = Offset.Zero, end = Offset(reach, reach * 0.35f),
                )
                // Twice the width, centred on the outline: the clip keeps the inner 1dp.
                drawOutline(OptionShape.createOutline(size, layoutDirection, this), brush, style = Stroke(2.dp.toPx()))
            } else Modifier)
            .pointerInput(reveal) {
                val tracker = VelocityTracker()
                var raw = 0f
                /** -1 past halfway to Delete, +1 past halfway to Pin, 0 neither. */
                var armed = 0
                fun armOf(x: Float) = when {
                    x < -reveal / 2 -> -1
                    x > reveal / 2 -> 1
                    else -> 0
                }
                detectHorizontalDragGestures(
                    onDragStart = {
                        slide.updateBounds(lowerBound = null, upperBound = null)
                        tracker.resetTracking(); raw = slide.value; armed = armOf(raw)
                    },
                    onDragEnd = {
                        val v = tracker.calculateVelocity().x
                        val x = slide.value
                        // Pin side: past halfway, or a quick flick right, pins (unless flung back left).
                        val pin = x > 0f && v > -FLICK && (x > reveal / 2 || v > FLICK)
                        // Delete side: a quick flick decides on its own; otherwise where it was let go.
                        val opening = !pin && when {
                            v < -FLICK -> true
                            v > FLICK -> false
                            else -> x < -reveal / 2
                        }
                        if (pin) {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            vm.setPinned(n.id, !n.pinned)
                        }
                        if (!opening) fenceAtRest()
                        scope.launch {
                            slide.animateTo(if (opening) -reveal else 0f, if (opening) RowSpring else CloseSpring, initialVelocity = v)
                        }
                        onOpenChange(opening)
                    },
                    onDragCancel = { fenceAtRest(); scope.launch { slide.animateTo(0f, CloseSpring) }; onOpenChange(false) },
                ) { change, dx ->
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    raw += dx
                    // Follows the finger to a button's width either way, then resists.
                    val shown = when {
                        raw > reveal -> reveal + (raw - reveal) * 0.25f
                        raw < -reveal -> -reveal + (raw + reveal) * 0.25f
                        else -> raw
                    }
                    scope.launch { slide.snapTo(shown) }
                    val nowArmed = armOf(raw)
                    if (nowArmed != armed) {
                        armed = nowArmed
                        if (nowArmed != 0) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                }
            },
    ) {
        if (pinSide) PinBehind(
            pinned = n.pinned,
            progress = { (slide.value / reveal).coerceIn(0f, 1.5f) },
            modifier = Modifier.matchParentSize(),
        )
        if (deleteSide) DeleteBehind(
            progress = openness, onDelete = ::delete,
            onPlaced = { if (open) swipe.deleteButton = it },
            modifier = Modifier.matchParentSize(),
        )
        Box(Modifier.graphicsLayer { translationX = slide.value }) {
            // Sliding, the note becomes a glass card: it fades in over the first part of the slide
            // (and out over the last part of closing), so nothing pops on or off. Its shadow lands
            // only on the red behind it.
            if (sliding) {
                Box(
                    Modifier.matchParentSize()
                        .graphicsLayer {
                            alpha = (openness() * 4f).coerceIn(0f, 1f)
                            // Fade without an offscreen layer, which would cut the shadow off at the card's edge.
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        }
                        .glass(OptionShape, elevation = 14.dp, strong = true)
                )
            }
            if (sel > 0.001f) {
                Box(
                    Modifier.matchParentSize()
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
                Modifier.fillMaxWidth()
                    .clip(OptionShape)
                    .combinedClickable(
                        onClick = { if (open) onOpenChange(false) else onClick() },
                        onLongClick = { if (!open) menu = true },
                    )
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
                        Text(friendlyDate(date), color = c.text.copy(alpha = 0.75f), fontSize = 14.sp)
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
                pinned = n.pinned,
                onPin = { vm.setPinned(n.id, it) },
            )
        }
    }
}

/** The red Delete button a note slides open onto. Its label grows in as the note uncovers it. */
@Composable
private fun DeleteBehind(
    progress: () -> Float,
    onDelete: () -> Unit,
    onPlaced: (LayoutCoordinates) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalUmbra.current
    Box(modifier.background(c.danger)) {
        // Only the part the note uncovers is the button.
        Box(
            Modifier.align(Alignment.CenterEnd).width(DeleteReveal).fillMaxHeight()
                .onGloballyPositioned(onPlaced)
                .clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
        Row(
            Modifier.graphicsLayer {
                val p = progress().coerceIn(0f, 1f)
                alpha = p
                val s = 0.8f + 0.2f * p
                scaleX = s; scaleY = s
            },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Delete, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("Delete", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        }
    }
}

/**
 * What a note uncovers when swiped right: Pin (or Unpin) in the accent colour. Let go past halfway
 * and it happens; the label pops a little once it would.
 */
@Composable
private fun PinBehind(pinned: Boolean, progress: () -> Float, modifier: Modifier = Modifier) {
    val c = LocalUmbra.current
    Box(modifier.background(c.accent), contentAlignment = Alignment.CenterStart) {
        Row(
            Modifier.width(DeleteReveal).graphicsLayer {
                val p = progress()
                alpha = p.coerceIn(0f, 1f)
                val s = if (p > 0.5f) 1.08f else 0.8f + 0.2f * p.coerceIn(0f, 1f)
                scaleX = s; scaleY = s
            },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.PushPin, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (pinned) "Unpin" else "Pin", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** A small heading in the note list ("Pinned", "Today", "October", ...). */
@Composable
private fun SectionHeader(label: String, modifier: Modifier = Modifier) {
    val c = LocalUmbra.current
    Text(
        label, color = c.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.fillMaxWidth().padding(start = 14.dp, top = 12.dp, bottom = 4.dp),
    )
}

/**
 * The list's sort menu: Date Edited, Date Created or Title, and whether to split the list into
 * date sections (not offered for Title, which is always one A-Z block).
 */
@Composable
private fun SortButton(sort: NoteSort, groupByDate: Boolean, onChange: (NoteSort, Boolean) -> Unit) {
    val c = LocalUmbra.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, "Sort notes", tint = c.muted) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            Text(
                "Sort by", color = c.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            NoteSort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label) },
                    trailingIcon = { if (s == sort) Icon(Icons.Outlined.Check, null, tint = c.accent) },
                    onClick = { onChange(s, groupByDate) },
                )
            }
            if (sort != NoteSort.Title) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Group by date") },
                    trailingIcon = { if (groupByDate) Icon(Icons.Outlined.Check, null, tint = c.accent) },
                    onClick = { onChange(sort, !groupByDate) },
                )
            }
        }
    }
}

/** Width of the Delete button a note slides open onto. */
private val DeleteReveal = 104.dp
/** Opening a row: quick, no bounce. */
private val RowSpring = spring<Float>(dampingRatio = 1f, stiffness = 500f)
/** Closing a row: slower, easing in to rest with the faintest settle. */
private val CloseSpring = spring<Float>(dampingRatio = 0.85f, stiffness = 260f)
/** Finger speed (px/s) above which a flick opens or closes a row whatever its position. */
private const val FLICK = 900f

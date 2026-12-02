package net.umbranote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.io.File
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import net.umbranote.data.Md

/** Where a text field sits and how its drawn text maps back, so taps on blank page can place the cursor. */
internal class TextHit {
    var coords: LayoutCoordinates? = null
    var layout: TextLayoutResult? = null
    var mapping: OffsetMapping = OffsetMapping.Identity
}

@Composable
private fun rememberTextHit(hits: MutableMap<Long, TextHit>, key: Long): TextHit {
    val hit = remember(key) { TextHit() }
    DisposableEffect(key) {
        hits[key] = hit
        onDispose { hits.remove(key) }
    }
    return hit
}

@Composable
fun NoteEditor(
    state: EditorState,
    autoFocus: Boolean,
    onChange: (String) -> Unit,
    resolveImage: (String) -> Any,
    maxWidth: Dp = 760.dp,
) {
    val c = LocalUmbra.current
    val t = LocalUmbraType.current
    // No fixed lineHeight: it would force every line (titles and headings too) to the body
    // line height, so big text overlapped when wrapped and the cursor never grew with it.
    val base = TextStyle(color = c.text, fontSize = t.size, fontFamily = t.family)

    LaunchedEffect(state) {
        snapshotFlow { state.toMarkdown() }.drop(1).collect(onChange)
    }
    LaunchedEffect(state) {
        if (autoFocus) {
            // Let the new-note entrance settle first, so the keyboard doesn't open (and resize the
            // pane) while the page is still sliding and scaling in.
            delay(320)
            state.focusFirst()
        }
    }

    val scroll = rememberScrollState()
    val hits = remember(state) { HashMap<Long, TextHit>() }
    val area = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val keyboard = LocalSoftwareKeyboardController.current

    /** A tap on blank page (margins, gaps, below the text): cursor to the nearest text, keyboard up. */
    fun tapAt(pos: Offset) {
        val box = area[0] ?: return
        val placed = state.blocks.mapNotNull { b ->
            val h = hits[b.key] ?: return@mapNotNull null
            val co = h.coords?.takeIf { it.isAttached } ?: return@mapNotNull null
            val lay = h.layout ?: return@mapNotNull null
            Triple(b, h, box.localBoundingBoxOf(co, clipBounds = false)) to lay
        }
        val below = placed.isEmpty() || pos.y > placed.last().first.third.bottom
        if (below) {
            state.focusEnd()
        } else {
            val (t, lay) = placed.minBy { (t, _) ->
                val r = t.third
                when { pos.y < r.top -> r.top - pos.y; pos.y > r.bottom -> pos.y - r.bottom; else -> 0f }
            }
            val (b, h, r) = t
            val local = Offset(
                (pos.x - r.left).coerceIn(0f, r.width),
                (pos.y - r.top).coerceIn(0f, (r.height - 1f).coerceAtLeast(0f)),
            )
            state.focusAt(b, h.mapping.transformedToOriginal(lay.getOffsetForPosition(local)))
        }
        // The field may already have focus with the keyboard dismissed; focusing alone won't reopen it.
        keyboard?.show()
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { area[0] = it }
            // Text fields, pictures and tables handle their own taps; this only sees the rest.
            .pointerInput(state) { detectTapGestures { tapAt(it) } },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = maxWidth)
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(horizontal = 22.dp)
                .padding(top = 4.dp, bottom = 160.dp)
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            state.blocks.forEachIndexed { i, b ->
                androidx.compose.runtime.key(b.key) {
                    when (b) {
                        is EBlock.Text -> TextBlock(state, b, base, isTitle = i == 0, hit = rememberTextHit(hits, b.key))
                        is EBlock.Check -> CheckBlock(state, b, base, hit = rememberTextHit(hits, b.key))
                        is EBlock.Image -> ImageBlock(state, b, resolveImage(b.src))
                        is EBlock.Table -> TableBlock(state, b, base)
                    }
                }
            }
            // Room to scroll the last line up; taps here (and anywhere blank) go to tapAt.
            Spacer(Modifier.fillMaxWidth().height(240.dp))
        }
    }
}

@Composable
private fun rememberBlockFocus(state: EditorState, key: Long): FocusRequester {
    val fr = remember { FocusRequester() }
    LaunchedEffect(state.focusRequest) {
        if (state.focusRequest == key) {
            fr.requestFocus()
            state.focusRequest = null
        }
    }
    return fr
}

@Composable
private fun TextBlock(state: EditorState, b: EBlock.Text, base: TextStyle, isTitle: Boolean, hit: TextHit) {
    val c = LocalUmbra.current
    val fr = rememberBlockFocus(state, b.key)
    val look = remember(c, base.fontSize, isTitle) { MarkdownLook(c, base.fontSize, isTitle) }
    // An empty title has no characters to carry the title size, so the cursor would be body sized.
    val style = if (isTitle && b.value.text.isEmpty()) base.copy(fontSize = base.fontSize * MarkdownLook.TITLE_SCALE, fontWeight = FontWeight.Bold) else base
    BasicTextField(
        value = b.value,
        onValueChange = { state.onTextChange(b, it) },
        textStyle = style,
        cursorBrush = SolidColor(c.accent),
        visualTransformation = look,
        onTextLayout = { hit.layout = it; hit.mapping = look.filter(AnnotatedString(b.value.text)).offsetMapping },
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { hit.coords = it }
            .focusRequester(fr)
            .onFocusChanged { if (it.isFocused) { state.focusedKey = b.key; state.selectedImage = null } }
            .onPreviewKeyEvent { e ->
                e.type == KeyEventType.KeyDown && e.key == Key.Backspace && state.onTextBackspace(b)
            },
    )
}

@Composable
private fun CheckBlock(state: EditorState, b: EBlock.Check, base: TextStyle, hit: TextHit) {
    val c = LocalUmbra.current
    val fr = rememberBlockFocus(state, b.key)
    val textColor by animateColorAsState(if (b.checked) c.muted else c.text, tween(220), label = "checkText")
    val look = remember(c, base.fontSize) { MarkdownLook(c, base.fontSize, titleLine = false, inlineOnly = true) }
    val density = LocalDensity.current
    val step = with(density) { CheckIndent.toPx() }
    // Where the item sits (its nesting, eased), and how far a sideways swipe is pulling it.
    val indentX = remember { Animatable(b.depth * step) }
    LaunchedEffect(b.depth, step) { indentX.animateTo(b.depth * step, spring(dampingRatio = 0.9f, stiffness = 500f)) }
    val pull = remember { Animatable(0f) }
    Row(
        Modifier
            .fillMaxWidth()
            .nestSwipe(state, b, step, indentX, pull)
            .padding(start = with(density) { indentX.value.coerceAtLeast(0f).toDp() }, top = 2.dp, bottom = 2.dp)
            .graphicsLayer { translationX = pull.value },
        verticalAlignment = Alignment.Top,
    ) {
        AnimatedCheck(
            checked = b.checked,
            onToggle = { state.toggleCheck(b) },
            modifier = Modifier.padding(top = with(LocalDensity.current) {
                ((base.fontSize.toPx() * 1.2f - 22.dp.toPx()) / 2f).coerceAtLeast(0f).toDp()
            }),
        )
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = b.value,
            onValueChange = { state.onCheckChange(b, it) },
            textStyle = base.copy(color = textColor, textDecoration = if (b.checked) TextDecoration.LineThrough else null),
            cursorBrush = SolidColor(c.accent),
            visualTransformation = look,
            onTextLayout = { hit.layout = it; hit.mapping = look.filter(AnnotatedString(b.value.text)).offsetMapping },
            modifier = Modifier
                .weight(1f)
                .onGloballyPositioned { hit.coords = it }
                .focusRequester(fr)
                .onFocusChanged { if (it.isFocused) { state.focusedKey = b.key; state.selectedImage = null } }
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.Backspace -> state.onCheckBackspace(b)
                        // Hardware keyboard: Tab nests the item, Shift+Tab un-nests it.
                        Key.Tab -> { state.indent(b, if (e.isShiftPressed) -1 else +1); true }
                        else -> false
                    }
                },
        )
    }
}

/** How far one checklist nesting level moves an item right: its checkbox (22dp) plus the gap (10dp). */
private val CheckIndent = 32.dp

/**
 * Swipe a checklist item right to nest it under the item above, left to un-nest it (as in Apple
 * Notes). The item follows the finger up to one level, then resists; past halfway a haptic tick says
 * "let go and it moves". A direction that can't nest any further barely gives. Only a clearly
 * sideways drag starts this, so scrolling the note up and down still works over items.
 *
 * On release the pull is folded into [indentX] in the same frame, so the item glides on from where
 * the finger left it instead of jumping back first.
 */
private fun Modifier.nestSwipe(
    state: EditorState,
    b: EBlock.Check,
    step: Float,
    indentX: Animatable<Float, AnimationVector1D>,
    pull: Animatable<Float, AnimationVector1D>,
): Modifier = composed {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    pointerInput(b, step) {
        var raw = 0f
        var armed = 0
        fun settle(commit: Boolean) {
            val dir = armed
            armed = 0
            scope.launch {
                if (commit && dir != 0) {
                    state.indent(b, dir)
                    indentX.snapTo(indentX.value + pull.value)
                    pull.snapTo(0f)
                } else {
                    pull.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 600f))
                }
            }
        }
        detectHorizontalDragGestures(
            onDragStart = { raw = 0f; armed = 0 },
            onDragEnd = { settle(commit = true) },
            onDragCancel = { settle(commit = false) },
        ) { change, dx ->
            change.consume()
            raw += dx
            val dir = raw.sign.toInt()
            val allowed = state.canIndent(b, dir)
            // Free up to one level (or a quarter of one when blocked), then a fifth of any extra.
            val free = if (allowed) step else step * 0.25f
            val shown = if (abs(raw) <= free) raw else dir * (free + (abs(raw) - free) * 0.2f)
            scope.launch { pull.snapTo(shown) }
            val nowArmed = if (allowed && abs(raw) > step * 0.5f) dir else 0
            if (nowArmed != armed) {
                armed = nowArmed
                if (nowArmed != 0) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        }
    }
}

/** A round checkbox: the fill pops in with a spring and the tick draws itself. */
@Composable
fun AnimatedCheck(checked: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalUmbra.current
    val fill by animateFloatAsState(
        if (checked) 1f else 0f,
        spring(dampingRatio = 0.5f, stiffness = 600f), label = "fill",
    )
    val tick = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) {
        if (checked) tick.animateTo(1f, tween(260, delayMillis = 60)) else tick.snapTo(0f)
    }
    Box(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .clickable(onClick = onToggle)
            .drawBehind {
                val r = size.minDimension / 2f
                drawCircle(c.muted, r - 1.dp.toPx(), style = Stroke(1.6.dp.toPx()), alpha = 1f - fill.coerceIn(0f, 1f))
                drawCircle(c.accent, r * fill.coerceIn(0f, 1.15f))
                if (tick.value > 0f) {
                    val p = Path().apply {
                        moveTo(size.width * 0.28f, size.height * 0.52f)
                        lineTo(size.width * 0.44f, size.height * 0.67f)
                        lineTo(size.width * 0.73f, size.height * 0.36f)
                    }
                    val pm = PathMeasure().apply { setPath(p, false) }
                    val seg = Path()
                    pm.getSegment(0f, pm.length * tick.value, seg, true)
                    drawPath(seg, if (c.dark) Color.Black else Color.White, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
                }
            },
    )
}

@Composable
private fun ImageBlock(state: EditorState, b: EBlock.Image, model: Any) {
    val c = LocalUmbra.current
    val selected = state.selectedImage == b.key
    val outline by animateColorAsState(if (selected) c.accent else Color.Transparent, label = "imgOutline")
    var loaded by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (loaded) 1f else 0f, tween(300), label = "imgFade")
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        AsyncImage(
            model = model,
            contentDescription = b.alt.ifEmpty { null },
            contentScale = ContentScale.FillWidth,
            onSuccess = { loaded = true },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .clip(RectangleShape)
                .border(2.dp, outline, RectangleShape)
                .graphicsLayer { this.alpha = alpha; val s = 0.97f + 0.03f * alpha; scaleX = s; scaleY = s }
                .background(c.faint.copy(alpha = 0.06f))
                .clickable { state.selectedImage = if (selected) null else b.key },
        )
        AnimatedVisibility(
            selected,
            enter = scaleIn(spring(dampingRatio = 0.6f)) + fadeIn(),
            exit = scaleOut() + fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Color(0xCC000000))
                    .clickable { state.remove(b); state.selectedImage = null },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Delete, "Remove image", tint = Color.White, modifier = Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun TableBlock(state: EditorState, b: EBlock.Table, base: TextStyle) {
    val c = LocalUmbra.current
    val fr = rememberBlockFocus(state, b.key)
    val cellStyle = base.copy(fontSize = base.fontSize * 0.92f)
    val active = state.focusedKey == b.key && b.focus != null
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            Column(
                Modifier.clip(RectangleShape).border(1.dp, c.faint, RectangleShape)
            ) {
                b.rows.forEachIndexed { r, row ->
                    Row(Modifier.background(if (r == 0) c.faint.copy(alpha = 0.08f) else Color.Transparent)) {
                        row.forEachIndexed { col, cell ->
                            val isFocus = b.focus == (r to col)
                            BasicTextField(
                                value = cell,
                                onValueChange = { v -> row[col] = v.replace("\n", " ") },
                                textStyle = cellStyle.copy(fontWeight = if (r == 0) FontWeight.SemiBold else FontWeight.Normal),
                                cursorBrush = SolidColor(c.accent),
                                modifier = Modifier
                                    .width(132.dp)
                                    .then(if (r == 0 && col == 0) Modifier.focusRequester(fr) else Modifier)
                                    .onFocusChanged {
                                        if (it.isFocused) { b.focus = r to col; state.focusedKey = b.key; state.selectedImage = null }
                                        else if (isFocus) b.focus = null
                                    }
                                    .drawBehind {
                                        val w = 1.dp.toPx()
                                        if (col > 0) drawLine(c.faint, Offset(0f, 0f), Offset(0f, size.height), w)
                                        if (r > 0) drawLine(c.faint, Offset(0f, 0f), Offset(size.width, 0f), w)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(active, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            val (fr0, fc0) = b.focus ?: (0 to 0)
            Row(
                Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TableChip("+ Row") { b.addRow(fr0) }
                TableChip("+ Column") { b.addCol(fc0) }
                TableChip("− Row") { b.removeRow(fr0) }
                TableChip("− Column") { b.removeCol(fc0) }
                TableChip("Delete table") { state.remove(b) }
            }
        }
    }
}

@Composable
private fun TableChip(label: String, onClick: () -> Unit) {
    val c = LocalUmbra.current
    Text(
        label,
        color = c.accent,
        fontSize = 13.sp,
        modifier = Modifier.clip(RectangleShape).background(c.selected.copy(alpha = 0.5f))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Resolves an image src from the note to something Coil can load. */
fun imageModel(src: String, attachDir: File): Any =
    Md.attachmentName(src)?.let { File(attachDir, it) } ?: src

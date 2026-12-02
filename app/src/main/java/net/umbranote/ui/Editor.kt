package net.umbranote.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.drop
import net.umbranote.data.Md
import java.io.File

/** Styles Markdown in place: same characters, so cursor offsets map 1:1. */
private class MarkdownLook(
    private val c: UmbraColors,
    private val base: TextUnit,
    private val titleLine: Boolean,
) : VisualTransformation {
    override fun filter(text: AnnotatedString) = TransformedText(style(text.text), OffsetMapping.Identity)

    private val heading = Regex("""^(#{1,6})\s""")
    private val bullet = Regex("""^(\s*)([-*+])\s""")
    private val numbered = Regex("""^(\s*)(\d+\.)\s""")
    private val inline = listOf(
        Regex("""\*\*(.+?)\*\*""") to SpanStyle(fontWeight = FontWeight.Bold),
        Regex("""__(.+?)__""") to SpanStyle(fontWeight = FontWeight.Bold),
        Regex("""(?<![*\w])\*(?!\*)(.+?)(?<!\*)\*(?![*\w])""") to SpanStyle(fontStyle = FontStyle.Italic),
        Regex("""(?<![_\w])_(?!_)(.+?)(?<!_)_(?![_\w])""") to SpanStyle(fontStyle = FontStyle.Italic),
        Regex("""~~(.+?)~~""") to SpanStyle(textDecoration = TextDecoration.LineThrough),
    )
    private val code = Regex("""`([^`]+)`""")

    fun style(src: String): AnnotatedString {
        // Bullets show as "•" (same length, so offsets stay identical).
        val shown = StringBuilder(src)
        val marker = SpanStyle(color = c.muted)
        val spans = mutableListOf<Triple<SpanStyle, Int, Int>>()
        var start = 0
        src.split('\n').forEachIndexed { i, line ->
            val end = start + line.length
            val h = heading.find(line)
            when {
                i == 0 && titleLine -> {
                    spans += Triple(SpanStyle(fontSize = base * 1.55f, fontWeight = FontWeight.Bold), start, end)
                    h?.let { spans += Triple(marker.copy(fontSize = base * 0.9f), start, start + it.value.length) }
                }
                h != null -> {
                    val f = when (h.groupValues[1].length) { 1 -> 1.4f; 2 -> 1.25f; 3 -> 1.12f; else -> 1.04f }
                    spans += Triple(SpanStyle(fontSize = base * f, fontWeight = FontWeight.Bold), start, end)
                    spans += Triple(marker.copy(fontSize = base * 0.85f), start, start + h.value.length)
                }
                line.startsWith(">") -> spans += Triple(SpanStyle(color = c.muted, fontStyle = FontStyle.Italic), start, end)
                else -> {
                    bullet.find(line)?.let {
                        val at = start + it.groupValues[1].length
                        shown.setCharAt(at, '•')
                        spans += Triple(SpanStyle(color = c.accent, fontWeight = FontWeight.Bold), at, at + 1)
                    } ?: numbered.find(line)?.let {
                        val at = start + it.groupValues[1].length
                        spans += Triple(SpanStyle(color = c.accent), at, at + it.groupValues[2].length)
                    }
                }
            }
            for ((re, st) in inline) re.findAll(line).forEach { m ->
                val s = start + m.range.first; val e = start + m.range.last + 1
                val inner = m.groups[1]!!.range
                spans += Triple(st, s, e)
                spans += Triple(marker, s, start + inner.first)
                spans += Triple(marker, start + inner.last + 1, e)
            }
            code.findAll(line).forEach { m ->
                spans += Triple(SpanStyle(fontFamily = FontFamily.Monospace, background = c.faint), start + m.range.first, start + m.range.last + 1)
            }
            start = end + 1
        }
        return buildAnnotatedString {
            append(shown.toString())
            spans.forEach { (s, a, b) -> if (a < b) addStyle(s, a, b) }
        }
    }
}

@Composable
fun NoteEditor(
    state: EditorState,
    autoFocus: Boolean,
    onChange: (String) -> Unit,
    resolveImage: (String) -> Any,
    modifier: Modifier = Modifier,
) {
    val c = LocalUmbra.current
    val t = LocalUmbraType.current
    val base = TextStyle(color = c.text, fontSize = t.size, fontFamily = t.family, lineHeight = 1.45.em)

    LaunchedEffect(state) {
        snapshotFlow { state.toMarkdown() }.drop(1).collect(onChange)
    }
    LaunchedEffect(state) { if (autoFocus) state.focusFirst() }

    val scroll = rememberScrollState()
    Column(
        modifier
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
                    is EBlock.Text -> TextBlock(state, b, base, isTitle = i == 0)
                    is EBlock.Check -> CheckBlock(state, b, base)
                    is EBlock.Image -> ImageBlock(state, b, resolveImage(b.src))
                    is EBlock.Table -> TableBlock(state, b, base)
                }
            }
        }
        // Tapping below the last line puts the cursor at the end.
        Spacer(
            Modifier.fillMaxWidth().height(240.dp)
                .clickable(remember { MutableInteractionSource() }, indication = null) { state.focusEnd() }
        )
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
private fun TextBlock(state: EditorState, b: EBlock.Text, base: TextStyle, isTitle: Boolean) {
    val c = LocalUmbra.current
    val fr = rememberBlockFocus(state, b.key)
    val look = remember(c, base.fontSize, isTitle) { MarkdownLook(c, base.fontSize, isTitle) }
    BasicTextField(
        value = b.value,
        onValueChange = { state.onTextChange(b, it) },
        textStyle = base,
        cursorBrush = SolidColor(c.accent),
        visualTransformation = look,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(fr)
            .onFocusChanged { if (it.isFocused) { state.focusedKey = b.key; state.selectedImage = null } }
            .onPreviewKeyEvent { e ->
                e.type == KeyEventType.KeyDown && e.key == Key.Backspace && state.onTextBackspace(b)
            },
    )
}

@Composable
private fun CheckBlock(state: EditorState, b: EBlock.Check, base: TextStyle) {
    val c = LocalUmbra.current
    val fr = rememberBlockFocus(state, b.key)
    val textColor by animateColorAsState(if (b.checked) c.muted else c.text, tween(220), label = "checkText")
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
        AnimatedCheck(
            checked = b.checked,
            onToggle = { state.toggleCheck(b) },
            modifier = Modifier.padding(top = with(androidx.compose.ui.platform.LocalDensity.current) {
                ((base.fontSize.toPx() * 1.45f - 22.dp.toPx()) / 2f).coerceAtLeast(0f).toDp()
            }),
        )
        Spacer(Modifier.width(10.dp))
        BasicTextField(
            value = b.value,
            onValueChange = { state.onCheckChange(b, it) },
            textStyle = base.copy(color = textColor, textDecoration = if (b.checked) TextDecoration.LineThrough else null),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier
                .weight(1f)
                .focusRequester(fr)
                .onFocusChanged { if (it.isFocused) { state.focusedKey = b.key; state.selectedImage = null } }
                .onPreviewKeyEvent { e ->
                    e.type == KeyEventType.KeyDown && e.key == Key.Backspace && state.onCheckBackspace(b)
                },
        )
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
                .clip(RoundedCornerShape(14.dp))
                .border(2.dp, outline, RoundedCornerShape(14.dp))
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
                Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, c.faint, RoundedCornerShape(10.dp))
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
        modifier = Modifier.clip(RoundedCornerShape(50)).background(c.selected.copy(alpha = 0.5f))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Resolves an image src from the note to something Coil can load. */
fun imageModel(src: String, attachDir: File): Any =
    Md.attachmentName(src)?.let { File(attachDir, it) } ?: src

package net.umbranote.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import net.umbranote.data.Md
import kotlin.math.sign

/** One editable piece of a note. The note's Markdown is the blocks joined by newlines. */
sealed class EBlock(val key: Long) {
    /** A block you type into: plain text, or one checklist item. */
    sealed class Editable(key: Long, text: String, cursor: Int) : EBlock(key) {
        var value by mutableStateOf(TextFieldValue(text, TextRange(cursor)))

        /** Puts the cursor after the last character. */
        fun cursorToEnd() { value = value.copy(selection = TextRange(value.text.length)) }
    }

    class Text(key: Long, text: String, cursor: Int = text.length) : Editable(key, text, cursor)

    class Check(key: Long, checked: Boolean, text: String, cursor: Int = text.length, depth: Int = 0) : Editable(key, text, cursor) {
        var checked by mutableStateOf(checked)
        /** Nesting level: 0 at the left edge, 1 under the item above, and so on. */
        var depth by mutableStateOf(depth)
    }

    class Image(key: Long, val src: String, val alt: String) : EBlock(key)

    class Table(key: Long, rows: List<List<String>>) : EBlock(key) {
        val rows: SnapshotStateList<SnapshotStateList<String>> =
            rows.map { it.toMutableStateList() }.toMutableStateList()
        /** Focused cell (row, column), or null. */
        var focus by mutableStateOf<Pair<Int, Int>?>(null)
        val cols get() = rows.maxOfOrNull { it.size } ?: 0

        fun addRow(after: Int = rows.lastIndex) { rows.add(after + 1, MutableList(cols) { "" }.toMutableStateList()) }
        fun addCol(after: Int = cols - 1) { rows.forEach { it.add((after + 1).coerceAtMost(it.size), "") } }
        fun removeRow(r: Int) { if (rows.size > 1) rows.removeAt(r); focus = null }
        fun removeCol(c: Int) { if (cols > 1) rows.forEach { if (c < it.size) it.removeAt(c) }; focus = null }
    }
}

private val linePrefix = Regex("""^(#{1,6}\s|>\s?)""")
/** Longest first, so "****" is handled as an empty bold pair rather than two italics. */
private val emptyPairs = listOf("**", "__", "~~", "*", "_", "`")
private val spanPatterns = mapOf(
    "**" to Regex("""\*\*(.+?)\*\*"""),
    "~~" to Regex("""~~(.+?)~~"""),
    "*" to Regex("""(?<![*\w])\*(?![*\s])(.+?)(?<![*\s])\*(?![*\w])"""),
)

class EditorState(markdown: String) {
    private var nextKey = 0L
    /**
     * Spaces per checklist nesting level, taken from the note (the smallest indent among its
     * checklist lines), so a file nested with 4 spaces is written back with 4. New notes use 2.
     */
    private var indentUnit = 2
    val blocks = mutableStateListOf<EBlock>()

    /** Last focused block, used by the formatting toolbar. */
    var focusedKey by mutableStateOf<Long?>(null)
    /** A block that should take focus on the next frame. */
    var focusRequest by mutableStateOf<Long?>(null)
    var selectedImage by mutableStateOf<Long?>(null)

    init {
        blocks.addAll(parse(markdown))
        normalize()
    }

    private fun key() = nextKey++

    private fun parse(md: String): List<EBlock> {
        val lines = md.removeSuffix("\n").split("\n")
        indentUnit = lines.filter { Md.checkLine.matches(it) }.map(::indentWidth).filter { it > 0 }.minOrNull() ?: 2
        val out = mutableListOf<EBlock>()
        val buf = mutableListOf<String>()
        fun flush() {
            if (buf.isNotEmpty()) { out += EBlock.Text(key(), buf.joinToString("\n"), 0); buf.clear() }
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val check = Md.checkLine.matchEntire(line)
            val image = Md.imageLine.matchEntire(line.trim())
            when {
                check != null -> {
                    flush()
                    out += EBlock.Check(key(), check.groupValues[1] != " ", check.groupValues[2], 0, indentWidth(line) / indentUnit)
                    i++
                }
                image != null -> {
                    flush()
                    out += EBlock.Image(key(), image.groupValues[2], image.groupValues[1])
                    i++
                }
                Md.isTableRow(line) && i + 1 < lines.size && Md.isTableSep(lines[i + 1]) -> {
                    flush()
                    val rows = mutableListOf(Md.splitRow(line))
                    i += 2
                    while (i < lines.size && Md.isTableRow(lines[i])) rows += Md.splitRow(lines[i++])
                    val w = rows.maxOf { it.size }
                    out += EBlock.Table(key(), rows.map { r -> r + List(w - r.size) { "" } })
                }
                else -> { buf += line; i++ }
            }
        }
        flush()
        return out
    }

    fun toMarkdown(): String = blocks.joinToString("\n") { b ->
        when (b) {
            is EBlock.Text -> b.value.text
            is EBlock.Check -> " ".repeat(b.depth * indentUnit) + "- [${if (b.checked) "x" else " "}] ${b.value.text}"
            is EBlock.Image -> "![${b.alt}](${b.src})"
            is EBlock.Table -> buildString {
                b.rows.forEachIndexed { r, row ->
                    if (r > 0) append('\n')
                    append(Md.joinRow(row))
                    if (r == 0) append('\n').append("|" + " --- |".repeat(row.size))
                }
            }
        }
    }.trimEnd().let { if (it.isEmpty()) "" else "$it\n" }

    private fun normalize() {
        if (blocks.isEmpty() || blocks.last() !is EBlock.Text) blocks.add(EBlock.Text(key(), "", 0))
    }

    fun focused(): EBlock? = blocks.firstOrNull { it.key == focusedKey }

    private fun focus(b: EBlock) { focusRequest = b.key; focusedKey = b.key }

    fun focusFirst() { blocks.firstOrNull { it is EBlock.Editable }?.let(::focus) }

    /** Cursor at [offset] (in the block's own text) and focus there. */
    fun focusAt(b: EBlock, offset: Int) {
        if (b !is EBlock.Editable) return
        b.value = b.value.copy(selection = TextRange(offset.coerceIn(0, b.value.text.length)))
        focus(b)
    }

    fun focusEnd() {
        val last = blocks.last() as EBlock.Text
        last.cursorToEnd()
        focus(last)
    }

    private val listMarker = Regex("""^(\s*)([-*+]|(\d+)\.)\s""")

    // ---- Hidden-marker housekeeping --------------------------------------

    /** Bold/italic/strike pressed with nothing selected: wrap whatever is typed next. */
    private var pendingMarker: String? = null
    private var pendingKey: Long? = null
    private var pendingAt = -1

    private fun applyPending(key: Long, old: TextFieldValue, new: TextFieldValue): TextFieldValue {
        val m = pendingMarker ?: return new
        val at = pendingAt
        if (pendingKey != key || at > old.text.length) { pendingMarker = null; return new }
        if (new.text == old.text) {
            if (new.selection != old.selection) pendingMarker = null
            return new
        }
        val ins = new.text.length - old.text.length
        val inserted = if (ins > 0 && new.text.startsWith(old.text.substring(0, at)) && new.text.endsWith(old.text.substring(at)))
            new.text.substring(at, at + ins) else null
        pendingMarker = null
        if (inserted == null || '\n' in inserted) return new
        fun shift(x: Int) = when { x < at -> x; x <= at + ins -> x + m.length; else -> x + 2 * m.length }
        val text = old.text.substring(0, at) + m + inserted + m + old.text.substring(at)
        // Typing continues before the closing marker, i.e. inside the style.
        return TextFieldValue(
            text,
            TextRange(shift(new.selection.start), shift(new.selection.end)),
            new.composition?.let { TextRange(shift(it.start).coerceAtLeast(at + m.length), shift(it.end)) },
        )
    }

    /**
     * One character was deleted. Markers are hidden on screen, so don't leave half of one behind:
     * deleting into a heading or quote prefix removes the whole prefix, and a style left with no
     * text in it loses both of its markers.
     */
    private fun tidyDeletion(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
        if (new.text.length != old.text.length - 1 || !new.selection.collapsed) return new
        val d = new.selection.start
        if (old.text.removeRange(d, d + 1) != new.text) return new
        val ls = if (d == 0) 0 else old.text.lastIndexOf('\n', d - 1) + 1
        val oldLine = old.text.substring(ls, old.text.indexOf('\n', ls).let { if (it < 0) old.text.length else it })
        linePrefix.find(oldLine)?.let { p ->
            if (d < ls + p.value.length) {
                return TextFieldValue(old.text.removeRange(ls, ls + p.value.length), TextRange(ls))
            }
        }
        for (m in emptyPairs) {
            if (d >= m.length && new.text.startsWith(m, d) && new.text.startsWith(m, d - m.length)) {
                return TextFieldValue(new.text.removeRange(d - m.length, d + m.length), TextRange(d - m.length))
            }
        }
        return new
    }

    private fun preprocess(key: Long, old: TextFieldValue, new: TextFieldValue): TextFieldValue =
        tidyDeletion(old, applyPending(key, old, new))

    fun onTextChange(b: EBlock.Text, incoming: TextFieldValue) {
        val old = b.value
        val new = preprocess(b.key, old, incoming)
        val pos = new.selection.start
        if (new.selection.collapsed && new.text.length == old.text.length + 1 && pos > 0 &&
            new.text[pos - 1] == '\n' && new.text.removeRange(pos - 1, pos) == old.text
        ) {
            val lineStart = new.text.lastIndexOf('\n', pos - 2) + 1
            val prevLine = new.text.substring(lineStart, pos - 1)
            val m = listMarker.find(prevLine)
            if (m != null) {
                if (prevLine.length == m.value.length) {
                    // Enter on an empty list item ends the list.
                    val t = new.text.removeRange(lineStart, pos)
                    b.value = TextFieldValue(t, TextRange(lineStart))
                    return
                }
                val marker = m.groupValues[3].toIntOrNull()?.let { "${m.groupValues[1]}${it + 1}. " } ?: m.value
                b.value = TextFieldValue(new.text.substring(0, pos) + marker + new.text.substring(pos), TextRange(pos + marker.length))
                return
            }
        }
        b.value = new
    }

    fun onCheckChange(b: EBlock.Check, incoming: TextFieldValue) {
        val new = preprocess(b.key, b.value, incoming)
        val nl = new.text.indexOf('\n')
        if (nl < 0) { b.value = new; return }
        val before = new.text.substring(0, nl)
        val after = new.text.substring(nl + 1).replace("\n", " ")
        val i = blocks.indexOf(b)
        if (i < 0) return
        if (before.isEmpty() && after.isEmpty()) {
            // Enter on an empty item: step out one level, and at the left edge end the list.
            if (b.depth > 0) { b.depth--; b.value = TextFieldValue(""); return }
            val t = EBlock.Text(key(), "", 0)
            blocks[i] = t
            focus(t)
            return
        }
        b.value = TextFieldValue(before, TextRange(before.length))
        val n = EBlock.Check(key(), false, after, 0, b.depth)
        blocks.add(i + 1, n)
        focus(n)
    }

    /** Backspace at the start of a checklist item. Returns true if handled. */
    fun onCheckBackspace(b: EBlock.Check): Boolean {
        if (b.value.selection.start != 0 || !b.value.selection.collapsed) return false
        // A nested item steps out a level first; only at the left edge does it stop being an item.
        if (b.depth > 0) { b.depth--; return true }
        val i = blocks.indexOf(b)
        if (i < 0) return false
        if (b.value.text.isEmpty()) {
            blocks.removeAt(i)
            normalize()
            when (val prev = blocks.getOrNull(i - 1)) {
                is EBlock.Editable -> { prev.cursorToEnd(); focus(prev) }
                else -> blocks.getOrNull(i)?.let(::focus)
            }
        } else {
            val t = EBlock.Text(key(), b.value.text, 0)
            blocks[i] = t
            focus(t)
        }
        return true
    }

    /** Backspace at the start of an empty text block removes it. */
    fun onTextBackspace(b: EBlock.Text): Boolean {
        if (b.value.text.isNotEmpty() || b.value.selection.start != 0) return false
        val i = blocks.indexOf(b)
        if (i <= 0) return false
        val prev = blocks[i - 1]
        if (i == blocks.lastIndex && prev !is EBlock.Editable) {
            if (prev is EBlock.Image) selectedImage = prev.key
            return true
        }
        blocks.removeAt(i)
        normalize()
        when (prev) {
            is EBlock.Editable -> { prev.cursorToEnd(); focus(prev) }
            is EBlock.Image -> selectedImage = prev.key
            else -> {}
        }
        return true
    }

    fun toggleCheck(b: EBlock.Check) { b.checked = !b.checked }

    /**
     * Nests a checklist item one level deeper (+1) or less deep (-1). An item can sit at most one
     * level deeper than the checklist item right above it.
     */
    fun indent(b: EBlock.Check, delta: Int) {
        if (canIndent(b, delta)) b.depth += delta.sign
    }

    /** True if [indent] by [delta] would change anything (used to make a blocked swipe feel stuck). */
    fun canIndent(b: EBlock.Check, delta: Int): Boolean = when {
        delta > 0 -> b.depth < maxDepth(b)
        delta < 0 -> b.depth > 0
        else -> false
    }

    private fun maxDepth(b: EBlock.Check): Int {
        val above = blocks.getOrNull(blocks.indexOf(b) - 1) as? EBlock.Check
        return above?.let { it.depth + 1 } ?: 0
    }

    private fun indentWidth(line: String) = line.takeWhile { it == ' ' || it == '\t' }.sumOf { if (it == '\t') 4 else 1 }

    // ---- Toolbar ---------------------------------------------------------

    private fun lineAt(t: String, pos: Int): IntRange {
        val s = if (pos == 0) 0 else t.lastIndexOf('\n', pos - 1) + 1
        val e = t.indexOf('\n', pos).let { if (it < 0) t.length else it }
        return s until e
    }

    private fun EBlock.Text.editLine(fn: (String) -> String) {
        val v = value
        val r = lineAt(v.text, v.selection.start)
        val line = v.text.substring(r.first, r.last + 1)
        val next = fn(line)
        val delta = next.length - line.length
        value = TextFieldValue(
            v.text.replaceRange(r.first, r.last + 1, next),
            TextRange((v.selection.end + delta).coerceIn(r.first, r.first + next.length)),
        )
    }

    fun cycleHeading() {
        val b = focused() as? EBlock.Text ?: return
        b.editLine { line ->
            val m = Regex("""^(#{1,3}) """).find(line)
            val rest = line.removePrefix(m?.value ?: "")
            when (m?.groupValues?.get(1)?.length) {
                null -> "# $rest"
                1 -> "## $rest"
                2 -> "### $rest"
                else -> rest
            }
        }
    }

    fun toggleBullet() {
        val b = focused() as? EBlock.Text ?: return
        b.editLine { line ->
            val m = listMarker.find(line)
            if (m != null) line.removePrefix(m.value) else "- $line"
        }
    }

    fun wrap(marker: String) {
        val b = focused() as? EBlock.Editable ?: return
        val v = b.value
        val sel = v.selection
        val t = v.text
        val next = if (sel.collapsed) {
            val pos = sel.start
            if (closesAt(t, pos, marker)) {
                // Inside this style already: step past its closing marker so typing leaves it.
                pendingMarker = null
                TextFieldValue(t, TextRange(pos + marker.length))
            } else {
                // No empty "****" in the text: the next typed characters get wrapped instead.
                val again = pendingMarker == marker && pendingKey == b.key && pendingAt == pos
                pendingMarker = if (again) null else marker
                pendingKey = b.key
                pendingAt = pos
                return
            }
        } else {
            val s = sel.min; val e = sel.max
            val inner = t.substring(s, e)
            val wrapped = s >= marker.length && t.startsWith(marker, s - marker.length) && t.startsWith(marker, e)
            if (wrapped) TextFieldValue(
                t.substring(0, s - marker.length) + inner + t.substring(e + marker.length),
                TextRange(s - marker.length, e - marker.length),
            ) else TextFieldValue(
                t.substring(0, s) + marker + inner + marker + t.substring(e),
                TextRange(s + marker.length, e + marker.length),
            )
        }
        b.value = next
    }

    /** True if a [marker] span on the cursor's line ends with its closing marker at [pos]. */
    private fun closesAt(t: String, pos: Int, marker: String): Boolean {
        val re = spanPatterns[marker] ?: return false
        val r = lineAt(t, pos)
        val line = t.substring(r.first, r.last + 1)
        return re.findAll(line).any { r.first + it.range.last + 1 - marker.length == pos }
    }

    fun toggleChecklist() {
        val b = focused()
        val i = blocks.indexOf(b)
        when (b) {
            is EBlock.Check -> {
                val t = EBlock.Text(key(), b.value.text)
                blocks[i] = t
                focus(t)
            }
            is EBlock.Text -> {
                val t = b.value.text
                val r = lineAt(t, b.value.selection.start)
                val line = t.substring(r.first, r.last + 1).let { l -> listMarker.find(l)?.let { l.removePrefix(it.value) } ?: l }
                val parts = mutableListOf<EBlock>()
                if (r.first > 0) parts += EBlock.Text(key(), t.substring(0, r.first - 1))
                val c = EBlock.Check(key(), false, line)
                parts += c
                if (r.last + 1 < t.length) parts += EBlock.Text(key(), t.substring(r.last + 2), 0)
                blocks.removeAt(i)
                blocks.addAll(i, parts)
                normalize()
                focus(c)
            }
            else -> {
                val c = EBlock.Check(key(), false, "")
                blocks.add(blocks.lastIndex, c)
                focus(c)
            }
        }
    }

    /** Inserts a block below the cursor line, splitting the text block if needed. */
    private fun insertBlock(nb: EBlock) {
        val b = focused()
        val i = blocks.indexOf(b)
        val after = EBlock.Text(key(), "", 0)
        when {
            b is EBlock.Text -> {
                val t = b.value.text
                val r = lineAt(t, b.value.selection.start)
                val lineEmpty = r.isEmpty()
                val beforeText = when {
                    lineEmpty && r.first == 0 -> null
                    lineEmpty -> t.substring(0, r.first - 1)
                    else -> t.substring(0, r.last + 1)
                }
                val rest = if (r.last + 1 < t.length) t.substring(r.last + 2) else ""
                after.value = TextFieldValue(rest, TextRange(0))
                blocks.removeAt(i)
                val parts = listOfNotNull(beforeText?.let { EBlock.Text(key(), it) }, nb, after)
                blocks.addAll(i, parts)
            }
            i >= 0 -> blocks.addAll(i + 1, listOf(nb, after))
            else -> blocks.addAll(blocks.lastIndex, listOf(nb, after))
        }
        normalize()
        if (nb is EBlock.Table) { nb.focus = 0 to 0; focusRequest = nb.key; focusedKey = nb.key } else focus(after)
    }

    fun insertImage(name: String) = insertBlock(EBlock.Image(key(), Md.ATTACH_PREFIX + name, ""))

    fun insertTable() = insertBlock(EBlock.Table(key(), listOf(listOf("", "", ""), listOf("", "", ""))))

    fun remove(b: EBlock) {
        val i = blocks.indexOf(b)
        if (i < 0) return
        blocks.removeAt(i)
        // Merge the text blocks that now touch, so no stray blank line is left behind.
        val prev = blocks.getOrNull(i - 1)
        val next = blocks.getOrNull(i)
        if (prev is EBlock.Text && next is EBlock.Text && next.value.text.isEmpty() && i != blocks.lastIndex) blocks.removeAt(i)
        normalize()
    }
}

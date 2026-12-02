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

/** One editable piece of a note. The note's Markdown is the blocks joined by newlines. */
sealed class EBlock(val key: Long) {
    class Text(key: Long, text: String, cursor: Int = text.length) : EBlock(key) {
        var value by mutableStateOf(TextFieldValue(text, TextRange(cursor)))
    }

    class Check(key: Long, checked: Boolean, text: String, cursor: Int = text.length) : EBlock(key) {
        var checked by mutableStateOf(checked)
        var value by mutableStateOf(TextFieldValue(text, TextRange(cursor)))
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

class EditorState(markdown: String) {
    private var nextKey = 0L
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
                    out += EBlock.Check(key(), check.groupValues[1] != " ", check.groupValues[2], 0)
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
            is EBlock.Check -> "- [${if (b.checked) "x" else " "}] ${b.value.text}"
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

    fun focusFirst() { blocks.firstOrNull { it is EBlock.Text || it is EBlock.Check }?.let(::focus) }

    fun focusEnd() {
        val last = blocks.last() as EBlock.Text
        last.value = last.value.copy(selection = TextRange(last.value.text.length))
        focus(last)
    }

    // ---- Typing ----------------------------------------------------------

    private val listMarker = Regex("""^(\s*)([-*+]|(\d+)\.)\s""")

    fun onTextChange(b: EBlock.Text, new: TextFieldValue) {
        val old = b.value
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

    fun onCheckChange(b: EBlock.Check, new: TextFieldValue) {
        val nl = new.text.indexOf('\n')
        if (nl < 0) { b.value = new; return }
        val before = new.text.substring(0, nl)
        val after = new.text.substring(nl + 1).replace("\n", " ")
        val i = blocks.indexOf(b)
        if (i < 0) return
        if (before.isEmpty() && after.isEmpty()) {
            val t = EBlock.Text(key(), "", 0)
            blocks[i] = t
            focus(t)
            return
        }
        b.value = TextFieldValue(before, TextRange(before.length))
        val n = EBlock.Check(key(), false, after, 0)
        blocks.add(i + 1, n)
        focus(n)
    }

    /** Backspace at the start of a checklist item. Returns true if handled. */
    fun onCheckBackspace(b: EBlock.Check): Boolean {
        if (b.value.selection.start != 0 || !b.value.selection.collapsed) return false
        val i = blocks.indexOf(b)
        if (i < 0) return false
        if (b.value.text.isEmpty()) {
            blocks.removeAt(i)
            normalize()
            when (val prev = blocks.getOrNull(i - 1)) {
                is EBlock.Check -> { prev.value = prev.value.copy(selection = TextRange(prev.value.text.length)); focus(prev) }
                is EBlock.Text -> { prev.value = prev.value.copy(selection = TextRange(prev.value.text.length)); focus(prev) }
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
        if (i == blocks.lastIndex && prev !is EBlock.Text && prev !is EBlock.Check) {
            if (prev is EBlock.Image) selectedImage = prev.key
            return true
        }
        blocks.removeAt(i)
        normalize()
        when (prev) {
            is EBlock.Text -> { prev.value = prev.value.copy(selection = TextRange(prev.value.text.length)); focus(prev) }
            is EBlock.Check -> { prev.value = prev.value.copy(selection = TextRange(prev.value.text.length)); focus(prev) }
            is EBlock.Image -> selectedImage = prev.key
            else -> {}
        }
        return true
    }

    fun toggleCheck(b: EBlock.Check) { b.checked = !b.checked }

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
        val b = focused()
        val v = when (b) { is EBlock.Text -> b.value; is EBlock.Check -> b.value; else -> return }
        val sel = v.selection
        val t = v.text
        val next = if (sel.collapsed) {
            TextFieldValue(t.substring(0, sel.start) + marker + marker + t.substring(sel.start), TextRange(sel.start + marker.length))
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
        when (b) { is EBlock.Text -> b.value = next; is EBlock.Check -> b.value = next; else -> {} }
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

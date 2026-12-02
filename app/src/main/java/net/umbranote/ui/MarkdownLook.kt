package net.umbranote.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit

/**
 * Styles Markdown and hides its syntax: heading, quote and inline markers (`#`, `>`, `**`, `*`, `_`,
 * `~~`, backticks) are dropped from what is drawn, and the offset mapping skips over them. The text
 * itself (and so the saved Markdown) keeps every character. Bullets show as "•".
 *
 * Where hidden markers collapse to one visible position, the cursor lands inside the formatting:
 * after an opening marker or line prefix, before a closing marker.
 */
internal class MarkdownLook(
    private val c: UmbraColors,
    private val base: TextUnit,
    private val titleLine: Boolean,
    private val inlineOnly: Boolean = false,
) : VisualTransformation {
    private var lastIn: String? = null
    private var lastOut: TransformedText? = null

    override fun filter(text: AnnotatedString): TransformedText {
        if (text.text == lastIn) return lastOut!!
        return render(text.text).also { lastIn = text.text; lastOut = it }
    }

    fun render(src: String): TransformedText {
        val n = src.length
        val hidden = BooleanArray(n)
        val after = BooleanArray(n) // hidden char whose collapsed position should map past it
        val shownChars = src.toCharArray()
        val spans = mutableListOf<Triple<SpanStyle, Int, Int>>()

        fun hide(from: Int, to: Int, preferAfter: Boolean) {
            for (k in from until to) { hidden[k] = true; after[k] = preferAfter }
        }

        var start = 0
        src.split('\n').forEachIndexed { i, line ->
            val end = start + line.length
            if (!inlineOnly) {
                val h = heading.find(line)
                when {
                    i == 0 && titleLine -> {
                        spans += Triple(SpanStyle(fontSize = base * TITLE_SCALE, fontWeight = FontWeight.Bold), start, end)
                        h?.let { hide(start, start + it.value.length, true) }
                    }
                    h != null -> {
                        spans += Triple(SpanStyle(fontSize = base * headingScale(h.groupValues[1].length), fontWeight = FontWeight.Bold), start, end)
                        hide(start, start + h.value.length, true)
                    }
                    quote.find(line) != null -> {
                        val q = quote.find(line)!!
                        hide(start, start + q.value.length, true)
                        spans += Triple(SpanStyle(color = c.muted, fontStyle = FontStyle.Italic), start, end)
                    }
                    else -> {
                        bullet.find(line)?.let {
                            val at = start + it.groupValues[1].length
                            shownChars[at] = '•'
                            spans += Triple(SpanStyle(color = c.accent, fontWeight = FontWeight.Bold), at, at + 1)
                        } ?: numbered.find(line)?.let {
                            val at = start + it.groupValues[1].length
                            spans += Triple(SpanStyle(color = c.accent), at, at + it.groupValues[2].length)
                        }
                    }
                }
            }
            // Inline markers. Code first; its contents are literal. Then the rest, first match wins.
            val claimed = BooleanArray(line.length)
            code.findAll(line).forEach { m ->
                val s = m.range.first; val e = m.range.last + 1
                for (k in s until e) claimed[k] = true
                hide(start + s, start + s + 1, true)
                hide(start + e - 1, start + e, false)
                spans += Triple(SpanStyle(fontFamily = FontFamily.Monospace, background = c.faint), start + s, start + e)
            }
            for ((re, len, st) in inline) re.findAll(line).forEach { m ->
                val s = m.range.first; val e = m.range.last + 1
                val markers = (s until s + len) + (e - len until e)
                // Markers already used (by code or an earlier match) can't be reused.
                if (markers.any { claimed[it] }) return@forEach
                markers.forEach { claimed[it] = true }
                hide(start + s, start + s + len, true)
                hide(start + e - len, start + e, false)
                spans += Triple(st, start + s, start + e)
            }
            start = end + 1
        }

        // Offset maps. o2t: every original offset to its drawn offset (hidden chars collapse).
        val o2t = IntArray(n + 1)
        var t = 0
        for (o in 0..n) { o2t[o] = t; if (o < n && !hidden[o]) t++ }
        val tLen = t
        // t2o: leftmost original offset by default, i.e. before a hidden run ...
        val t2o = IntArray(tLen + 1) { -1 }
        for (o in 0..n) if (t2o[o2t[o]] == -1) t2o[o2t[o]] = o
        // ... but past runs that end with an opening marker or line prefix.
        var r = 0
        while (r < n) {
            if (!hidden[r]) { r++; continue }
            var e = r
            while (e < n && hidden[e]) e++
            if (after[e - 1]) t2o[o2t[r]] = e
            r = e
        }

        val shown = buildString(tLen) { for (o in 0 until n) if (!hidden[o]) append(shownChars[o]) }
        val styled = buildAnnotatedString {
            append(shown)
            spans.forEach { (st, a, b) -> val ta = o2t[a]; val tb = o2t[b]; if (ta < tb) addStyle(st, ta, tb) }
        }
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = o2t[offset.coerceIn(0, n)]
            override fun transformedToOriginal(offset: Int) = t2o[offset.coerceIn(0, tLen)]
        }
        return TransformedText(styled, mapping)
    }

    companion object {
        const val TITLE_SCALE = 1.55f
        fun headingScale(level: Int) = when (level) { 1 -> 1.4f; 2 -> 1.25f; 3 -> 1.12f; else -> 1.04f }

        private val heading = Regex("""^(#{1,6})\s""")
        private val quote = Regex("""^>\s?""")
        private val bullet = Regex("""^(\s*)([-*+])\s""")
        private val numbered = Regex("""^(\s*)(\d+\.)\s""")
        private val code = Regex("""`([^`]+)`""")
        private val inline = listOf(
            Triple(Regex("""\*\*(.+?)\*\*"""), 2, SpanStyle(fontWeight = FontWeight.Bold)),
            Triple(Regex("""__(.+?)__"""), 2, SpanStyle(fontWeight = FontWeight.Bold)),
            Triple(Regex("""~~(.+?)~~"""), 2, SpanStyle(textDecoration = TextDecoration.LineThrough)),
            Triple(Regex("""(?<![*\w])\*(?![*\s])(.+?)(?<![*\s])\*(?![*\w])"""), 1, SpanStyle(fontStyle = FontStyle.Italic)),
            Triple(Regex("""(?<![_\w])_(?![_\s])(.+?)(?<![_\s])_(?![_\w])"""), 1, SpanStyle(fontStyle = FontStyle.Italic)),
        )
    }
}

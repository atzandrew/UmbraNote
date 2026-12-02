package net.umbranote

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.sp
import net.umbranote.ui.EBlock
import net.umbranote.ui.EditorState
import net.umbranote.ui.MarkdownLook
import net.umbranote.ui.UmbraColors
import org.junit.Assert.assertEquals
import org.junit.Test

class HiddenMarkdownTest {
    private val colors = UmbraColors(
        Color.White, Color.White, Color.White, Color.Black, Color.Gray, Color.LightGray, Color.Blue, Color.Cyan, false,
    )
    private fun look(title: Boolean = false) = MarkdownLook(colors, 17.sp, title)
    private fun shown(src: String, title: Boolean = false) = look(title).render(src).text.text

    @Test fun markersAreHidden() {
        assertEquals("Shopping\nSome bold and italic and gone.", shown("# Shopping\nSome **bold** and *italic* and ~~gone~~."))
        assertEquals("Title\nHeading\nquote", shown("Title\n## Heading\n> quote", title = true))
        assertEquals("• one\n1. two", shown("- one\n1. two"))
        assertEquals("use code here", shown("use `code` here"))
        // Markers inside code stay literal.
        assertEquals("a **b** c", shown("a `**b**` c"))
    }

    @Test fun unmatchedMarkersStayVisible() {
        assertEquals("2 * 3 = 6", shown("2 * 3 = 6"))
        assertEquals("**open", shown("**open"))
    }

    @Test fun mappingIsInRangeAndMonotonic() {
        for (src in listOf("# Hi **there** *you*\n> q\n- x ~~y~~", "", "****", "`a`", "**b**")) {
            val t = look(true).render(src)
            val m = t.offsetMapping
            var prev = 0
            for (o in 0..src.length) {
                val x = m.originalToTransformed(o)
                assert(x in 0..t.text.length) { "o2t($o)=$x for '$src'" }
                assert(x >= prev); prev = x
            }
            for (x in 0..t.text.length) {
                val o = m.transformedToOriginal(x)
                assert(o in 0..src.length) { "t2o($x)=$o for '$src'" }
                assertEquals(x, m.originalToTransformed(o))
            }
        }
    }

    @Test fun cursorLandsInsideFormatting() {
        val src = "a **bold** z"
        val m = look().render(src).offsetMapping
        // Drawn "a bold z": before "b" -> after the opening marker; after "d" -> before the closing one.
        assertEquals(src.indexOf('b'), m.transformedToOriginal(2))
        assertEquals(src.indexOf('d') + 1, m.transformedToOriginal(6))
        // Start of a heading line -> after "# ".
        assertEquals(2, MarkdownLook(colors, 17.sp, false).render("# H").offsetMapping.transformedToOriginal(0))
    }

    private fun type(s: EditorState, b: EBlock.Text, text: String, cursor: Int) =
        s.onTextChange(b, TextFieldValue(text, TextRange(cursor)))

    @Test fun boldWithNoSelectionWrapsNextTyping() {
        val s = EditorState("Note\nab\n")
        val b = s.blocks[0] as EBlock.Text
        b.value = TextFieldValue(b.value.text, TextRange(7))
        s.focusedKey = b.key
        s.wrap("**")
        assertEquals("Note\nab", b.value.text) // nothing inserted yet
        type(s, b, "Note\nabx", 8)
        assertEquals("Note\nab**x**", b.value.text)
        assertEquals(TextRange(10), b.value.selection)
        type(s, b, "Note\nab**xy**", 11)
        assertEquals("Note\nab**xy**", b.value.text)
        // Bold again steps out; typing then lands after the markers.
        s.wrap("**")
        assertEquals(TextRange(13), b.value.selection)
    }

    @Test fun deletingLastStyledCharRemovesMarkers() {
        val s = EditorState("x**a**\n")
        val b = s.blocks[0] as EBlock.Text
        type(s, b, "x****", 3)
        assertEquals("x", b.value.text)
        assertEquals(TextRange(1), b.value.selection)
    }

    @Test fun backspaceIntoHeadingPrefixRemovesIt() {
        val s = EditorState("T\n## Head\n")
        val b = s.blocks[0] as EBlock.Text
        // Cursor shown at the start of "Head" is after "## "; backspace deletes the space.
        type(s, b, "T\n##Head", 4)
        assertEquals("T\nHead", b.value.text)
        assertEquals(TextRange(2), b.value.selection)
    }
}

package net.umbranote

import net.umbranote.data.Md
import net.umbranote.ui.EBlock
import net.umbranote.ui.EditorState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundTripTest {
    private fun rt(md: String) = EditorState(md).toMarkdown()

    @Test fun plainText() {
        val md = "# Shopping\n\nSome **bold** and *italic*.\n- one\n- two\n"
        assertEquals(md, rt(md))
    }

    @Test fun checklistImageTable() {
        val md = """
            Trip
            - [ ] passport
            - [x] tickets
            ![](../attachments/img-1.jpg)
            | Day | Place |
            | --- | --- |
            | 1 | Rome |
            | 2 | Pisa \| Lucca |
            After the table
        """.trimIndent() + "\n"
        val s = EditorState(md)
        val kinds = s.blocks.map { it::class.simpleName }
        assertEquals(listOf("Text", "Check", "Check", "Image", "Table", "Text"), kinds)
        assertEquals("Pisa | Lucca", (s.blocks[4] as EBlock.Table).rows[2][1])
        assertEquals(md, s.toMarkdown())
    }

    @Test fun blankLinesKept() {
        val md = "Title\n\n- [ ] a\n\n\nEnd\n"
        assertEquals(md, rt(md))
    }

    @Test fun empty() = assertEquals("", rt(""))

    @Test fun summary() {
        val s = Md.summarize("# Hello *world*\n\n- [ ] milk\n![](../attachments/x.jpg)\n")
        assertEquals("Hello world", s.title)
        assertEquals("milk", s.preview)
        assertEquals("x.jpg", s.thumb)
    }

    @Test fun checklistEnterSplits() {
        val s = EditorState("- [ ] ab\n")
        val c = s.blocks[0] as EBlock.Check
        s.onCheckChange(c, c.value.copy(text = "a\nb"))
        assertEquals("- [ ] a\n- [ ] b\n", s.toMarkdown())
        assertTrue(s.blocks.last() is EBlock.Text)
    }

    // ---- Nested checklists ---------------------------------------------------

    @Test fun nestedChecklistKeepsItsIndent() {
        val md = "Packing\n- [ ] clothes\n  - [x] socks\n  - [ ] shirts\n    - [ ] blue one\n- [ ] passport\n"
        val s = EditorState(md)
        assertEquals(listOf(0, 1, 1, 2, 0), s.blocks.filterIsInstance<EBlock.Check>().map { it.depth })
        assertEquals(md, s.toMarkdown())
    }

    @Test fun fourSpaceNestingStaysFourSpaces() {
        val md = "- [ ] a\n    - [ ] b\n        - [ ] c\n"
        val s = EditorState(md)
        assertEquals(listOf(0, 1, 2), s.blocks.filterIsInstance<EBlock.Check>().map { it.depth })
        assertEquals(md, s.toMarkdown())
    }

    @Test fun enterKeepsTheDepth() {
        val s = EditorState("- [ ] a\n  - [ ] bc\n")
        val c = s.blocks[1] as EBlock.Check
        s.onCheckChange(c, c.value.copy(text = "b\nc"))
        assertEquals("- [ ] a\n  - [ ] b\n  - [ ] c\n", s.toMarkdown())
    }

    @Test fun enterOnAnEmptyNestedItemOutdentsIt() {
        val s = EditorState("- [ ] a\n  - [ ] \n- [ ] z\n")
        val c = s.blocks[1] as EBlock.Check
        s.onCheckChange(c, c.value.copy(text = "\n"))
        assertEquals("- [ ] a\n- [ ] \n- [ ] z\n", s.toMarkdown())
    }

    @Test fun backspaceAtTheStartOfANestedItemOutdentsIt() {
        val s = EditorState("- [ ] a\n  - [ ] b\n")
        val c = s.blocks[1] as EBlock.Check
        c.value = c.value.copy(selection = androidx.compose.ui.text.TextRange(0))
        assertTrue(s.onCheckBackspace(c))
        assertEquals("- [ ] a\n- [ ] b\n", s.toMarkdown())
    }

    @Test fun indentGoesAtMostOneLevelDeeperThanTheItemAbove() {
        val s = EditorState("- [ ] a\n- [ ] b\n")
        val b = s.blocks[1] as EBlock.Check
        s.indent(b, +1); s.indent(b, +1)
        assertEquals("- [ ] a\n  - [ ] b\n", s.toMarkdown())
        s.indent(b, -1)
        assertEquals("- [ ] a\n- [ ] b\n", s.toMarkdown())
        val a = s.blocks[0] as EBlock.Check
        s.indent(a, +1)
        assertEquals(0, a.depth)
    }

    @Test fun canIndentSaysWhetherASwipeWouldDoAnything() {
        val s = EditorState("- [ ] a\n  - [ ] b\n")
        val a = s.blocks[0] as EBlock.Check
        val b = s.blocks[1] as EBlock.Check
        assertFalse(s.canIndent(a, +1)) // nothing above to nest under
        assertFalse(s.canIndent(a, -1)) // already at the left edge
        assertFalse(s.canIndent(b, +1)) // already one level below a
        assertTrue(s.canIndent(b, -1))
    }
}

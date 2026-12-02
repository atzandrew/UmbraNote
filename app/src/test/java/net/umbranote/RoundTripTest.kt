package net.umbranote

import net.umbranote.data.Md
import net.umbranote.ui.EBlock
import net.umbranote.ui.EditorState
import org.junit.Assert.assertEquals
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
}

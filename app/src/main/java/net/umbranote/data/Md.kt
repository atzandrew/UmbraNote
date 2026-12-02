package net.umbranote.data

/** Small Markdown helpers shared by the store, sync and editor. */
object Md {
    val checkLine = Regex("""^\s*[-*+] \[([ xX])\] ?(.*)$""")
    val imageLine = Regex("""^!\[([^\]]*)\]\(([^)\s]+)\)$""")
    private val imageAny = Regex("""!\[[^\]]*\]\(([^)\s]+)\)""")
    private val tableRow = Regex("""^\s*\|.*\|\s*$""")
    private val tableSep = Regex("""^\s*\|(\s*:?-{1,}:?\s*\|)+\s*$""")

    const val ATTACH_PREFIX = "../attachments/"

    fun isTableRow(line: String) = tableRow.matches(line)
    fun isTableSep(line: String) = tableSep.matches(line)

    fun splitRow(line: String): List<String> {
        val inner = line.trim().removePrefix("|").removeSuffix("|")
        val cells = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length && inner[i + 1] == '|') {
                sb.append('|'); i += 2; continue
            }
            if (c == '|') { cells += sb.toString().trim(); sb.clear() } else sb.append(c)
            i++
        }
        cells += sb.toString().trim()
        return cells
    }

    fun joinRow(cells: List<String>) =
        "| " + cells.joinToString(" | ") { it.replace("|", "\\|").replace("\n", " ") } + " |"

    /** File name of a local attachment, or null for external images. */
    fun attachmentName(src: String): String? =
        if (src.contains("attachments/")) src.substringAfterLast('/') else null

    fun attachmentRefs(text: String): Set<String> =
        imageAny.findAll(text).mapNotNull { attachmentName(it.groupValues[1]) }.toSet()

    /** Strips Markdown syntax for list titles and previews. */
    fun plain(line: String): String {
        var s = line.trim()
        checkLine.matchEntire(s)?.let { s = it.groupValues[2] }
        s = s.replace(Regex("""^#{1,6}\s+"""), "")
            .replace(Regex("""^>\s?"""), "")
            .replace(Regex("""^([-*+]|\d+\.)\s+"""), "")
            .replace(Regex("""!\[[^\]]*\]\([^)]*\)"""), "")
            .replace(Regex("""\[([^\]]*)\]\([^)]*\)"""), "$1")
            .replace(Regex("""(\*\*|__|~~|`)"""), "")
            .replace(Regex("""(?<![\w*])[*_](?=\S)|(?<=\S)[*_](?![\w*])"""), "")
        return s.trim()
    }

    data class Summary(val title: String, val preview: String, val thumb: String?)

    fun summarize(text: String): Summary {
        val lines = text.lineSequence()
            .filterNot { isTableSep(it) }
            .map { if (isTableRow(it)) splitRow(it).filter(String::isNotBlank).joinToString("  ") else it }
            .map(::plain)
            .filter { it.isNotBlank() }
            .take(4).toList()
        val thumb = attachmentRefs(text).firstOrNull()
        return Summary(
            title = lines.firstOrNull()?.take(80) ?: "",
            preview = lines.drop(1).joinToString("  ").take(140),
            thumb = thumb,
        )
    }

    /** A safe Drive file name for a note title. */
    fun fileName(title: String): String {
        val base = title.replace(Regex("""[\\/:*?"<>|#\[\]^]"""), " ")
            .replace(Regex("""\s+"""), " ").trim().take(60)
        return base.ifEmpty { "Untitled" }
    }
}

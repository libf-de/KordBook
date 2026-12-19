package de.libf.kordbook.ui.components

import de.libf.kordbook.data.model.ChordFormat

/** Song text wrapped for a narrow screen, plus how its lines relate to the original lines. */
data class WrappedText(val text: String, val lineMap: LineMap)

/**
 * Wraps song lines to at most [maxChars] visible characters (chord tags don't count, monospace font assumed).
 *
 * Ultimate Guitar songs put chords on their own line above the lyrics; such a pair is wrapped together at the
 * same column, so every chord stays above its word.
 */
fun wrapChords(text: String?, format: ChordFormat, maxChars: Int): WrappedText {
    val lines = (text ?: "").split("\n")
    val width = maxChars.coerceAtLeast(8)
    val out = mutableListOf<String>()
    val blocks = mutableListOf<LineMap.Block>()

    fun emit(sources: Int, wrapped: List<String>) {
        out += wrapped
        blocks += LineMap.Block(sources, wrapped.size)
    }

    when (format) {
        ChordFormat.UG -> {
            var i = 0
            while (i < lines.size) {
                val line = UgLine.parse(lines[i])
                val next = lines.getOrNull(i + 1)?.let { UgLine.parse(it) }
                if (line.isChordLine && next != null && next.isLyricLine) {
                    emit(2, wrapPair(line, next, width))
                    i += 2
                } else {
                    emit(1, if (line.isSection) listOf(lines[i]) else wrapSingle(line, width).map { it.render() })
                    i++
                }
            }
        }
        ChordFormat.CHORDPRO -> lines.forEach { line ->
            emit(1, if (line.trim().startsWith("{")) listOf(line) else wrapChordPro(line, width))
        }
        ChordFormat.NULL -> lines.forEach { emit(1, wrapPlain(it, width)) }
    }

    return WrappedText(out.joinToString("\n"), LineMap.fromBlocks(blocks))
}

/** A line of an Ultimate Guitar song: plain text with `[ch]X[/ch]` chords, measured in visible columns. */
private class UgLine(val segments: List<Segment>) {
    class Segment(val text: String, val isChord: Boolean)

    class Chord(val start: Int, val end: Int)

    val length: Int = segments.sumOf { it.text.length }

    val chords: List<Chord> = buildList {
        var col = 0
        segments.forEach {
            if (it.isChord) add(Chord(col, col + it.text.length))
            col += it.text.length
        }
    }

    val isChordLine get() = chords.isNotEmpty() && segments.all { it.isChord || it.text.isBlank() }
    val isLyricLine get() = chords.isEmpty() && segments.any { it.text.isNotBlank() } && !isSection
    val isSection get() = SECTION.containsMatchIn(segments.joinToString("") { it.text }) && chords.isEmpty()

    /** Visible character at [col], or null for columns covered by a chord or past the end. */
    fun charAt(col: Int): Char? {
        var c = 0
        segments.forEach {
            if (col < c + it.text.length) return if (it.isChord) null else it.text[col - c]
            c += it.text.length
        }
        return null
    }

    /** Splits at a column that doesn't cut a chord. */
    fun split(col: Int): Pair<UgLine, UgLine> {
        val left = mutableListOf<Segment>()
        val right = mutableListOf<Segment>()
        var c = 0
        segments.forEach {
            when {
                c + it.text.length <= col -> left += it
                c >= col -> right += it
                else -> {
                    left += Segment(it.text.substring(0, col - c), false)
                    right += Segment(it.text.substring(col - c), false)
                }
            }
            c += it.text.length
        }
        return UgLine(left) to UgLine(right)
    }

    fun dropLeading(count: Int): UgLine = if (count <= 0) this else split(count).second

    fun leadingSpaces(): Int {
        var n = 0
        while (charAt(n) == ' ') n++
        return n
    }

    fun render(): String = segments.joinToString("") { if (it.isChord) "[ch]${it.text}[/ch]" else it.text }.trimEnd()

    companion object {
        private val CHORD = Regex("""\[ch](.*?)\[/ch]""")
        private val SECTION = Regex("""^\[[A-Z][a-zA-Z0-9_\- ]+]""")

        fun parse(raw: String): UgLine {
            val line = raw.replace("\r", "").replace("[tab]", "").replace("[/tab]", "")
            val segments = mutableListOf<Segment>()
            var last = 0
            CHORD.findAll(line).forEach { m ->
                if (m.range.first > last) segments += Segment(line.substring(last, m.range.first), false)
                segments += Segment(m.groupValues[1], true)
                last = m.range.last + 1
            }
            if (last < line.length) segments += Segment(line.substring(last), false)
            return UgLine(segments)
        }
    }
}

private fun cutsChord(lines: List<UgLine>, col: Int, width: Int) = lines.any { line ->
    line.chords.any { it.start < col && it.end > width }
}

/** Best column to break [lines] (wrapped together) so the first part fits in [width]. */
private fun breakColumn(lines: List<UgLine>, width: Int): Int {
    // Prefer a space in the text, so no word is cut.
    for (col in width downTo 1) {
        if (cutsChord(lines, col, width)) continue
        if (lines.any { line -> line.chords.any { it.start < col && it.end > col } }) continue
        // A chord on the space before a word belongs to that word, so it must not stay behind.
        val chordOnLastSpace = lines.any { line -> line.chords.any { it.start == col - 1 } } &&
            lines.any { it.charAt(col - 1) == ' ' }
        if (chordOnLastSpace) continue
        val atSpace = lines.all { line ->
            col >= line.length || line.charAt(col) == ' ' || line.charAt(col - 1) == ' ' ||
                (line.charAt(col) == null && line.charAt(col - 1) == null)
        }
        if (atSpace) return col
    }
    // Long word: cut it, but still never through a chord.
    for (col in width downTo 1) {
        if (lines.none { line -> line.chords.any { it.start < col && it.end > col } }) return col
    }
    return width
}

private fun wrapLines(lines: List<UgLine>, width: Int): List<List<UgLine>> {
    val parts = mutableListOf<List<UgLine>>()
    var rest = lines
    while (rest.maxOf { it.length } > width) {
        val col = breakColumn(rest, width)
        val split = rest.map { it.split(col) }
        parts += split.map { it.first }
        // Leading spaces of the continuation are dropped, but only as many as all lines share.
        val right = split.map { it.second }
        val lead = right.minOf { it.leadingSpaces() }
        rest = right.map { it.dropLeading(lead) }
    }
    parts += rest
    return parts
}

private fun wrapPair(chords: UgLine, lyrics: UgLine, width: Int): List<String> =
    wrapLines(listOf(chords, lyrics), width).flatMap { part -> part.map { it.render() } }

private fun wrapSingle(line: UgLine, width: Int): List<UgLine> =
    wrapLines(listOf(line), width).map { it.single() }

/** ChordPro chords are drawn above their text, so only the text counts for the width. */
private fun wrapChordPro(line: String, width: Int): List<String> {
    val chord = Regex("""\[[^]]*]""")
    val visible = StringBuilder()
    val rawIndexOf = mutableListOf<Int>()
    var i = 0
    while (i < line.length) {
        val m = chord.matchAt(line, i)
        if (m != null) {
            i = m.range.last + 1
            continue
        }
        visible.append(line[i])
        rawIndexOf += i
        i++
    }
    if (visible.length <= width) return listOf(line)

    val result = mutableListOf<String>()
    var start = 0
    var rawStart = 0
    while (visible.length - start > width) {
        val space = (start + width downTo start + 1).firstOrNull { visible[it] == ' ' }
        if (space != null) {
            result += line.substring(rawStart, rawIndexOf[space]).trimEnd()
            var next = space
            while (next < visible.length && visible[next] == ' ') next++
            // Chords sitting on the dropped spaces move to the next line.
            rawStart = rawIndexOf[next - 1] + 1
            start = next
        } else {
            // One long word: cut it.
            val cut = start + width
            val rawCut = rawIndexOf[cut - 1] + 1
            result += line.substring(rawStart, rawCut)
            rawStart = rawCut
            start = cut
        }
    }
    result += line.substring(rawStart)
    return result
}

private fun wrapPlain(line: String, width: Int): List<String> {
    if (line.length <= width) return listOf(line)
    val result = mutableListOf<String>()
    var rest = line
    while (rest.length > width) {
        val cut = (width downTo 1).firstOrNull { rest[it] == ' ' } ?: width
        result += rest.substring(0, cut).trimEnd()
        rest = rest.substring(cut).trimStart()
    }
    result += rest
    return result
}

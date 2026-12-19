package de.libf.kordbook.ui.components

import de.libf.kordbook.data.model.ChordFormat
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LineWrapperTest {
    private val chordTag = Regex("""\[ch](.*?)\[/ch]""")

    private fun visible(line: String) = chordTag.replace(line) { it.groupValues[1] }

    /** Column of each chord name in a UG chord line. */
    private fun chordColumns(line: String): List<Pair<Int, String>> {
        var removed = 0
        return chordTag.findAll(line).map { m ->
            val col = m.range.first - removed
            removed += m.value.length - m.groupValues[1].length
            col to m.groupValues[1]
        }.toList()
    }

    @Test
    fun shortLinesStayUntouched() {
        val text = "[Intro]\n[ch]Em[/ch] [ch]C[/ch]\nshort line"
        val wrapped = wrapChords(text, ChordFormat.UG, 40)
        assertEquals(text, wrapped.text)
    }

    @Test
    fun chordAndLyricLineWrapTogether() {
        val chords = "[ch]Em[/ch]            [ch]C[/ch]                 [ch]G[/ch]   [ch]D/F#[/ch]"
        val lyrics = "   Another head hangs lowly, child is slowly taken"
        val wrapped = wrapChords("$chords\n$lyrics", ChordFormat.UG, 24).text.split("\n")

        assertTrue(wrapped.size >= 4 && wrapped.size % 2 == 0, "pairs expected: $wrapped")
        wrapped.forEach { assertTrue(visible(it).length <= 24, "too long: '$it'") }

        // Every chord keeps its position over the same lyric character.
        val originalLyric = lyrics
        val originalChords = chordColumns(chords).map { (col, name) -> name to originalLyric.getOrNull(col) }
        val wrappedChords = wrapped.chunked(2).flatMap { (c, l) ->
            chordColumns(c).map { (col, name) -> name to l.getOrNull(col) }
        }
        assertEquals(originalChords.map { it.first }, wrappedChords.map { it.first })
        // Chords above words still point at the same letter (spaces may be dropped at line breaks).
        originalChords.zip(wrappedChords).forEach { (o, w) ->
            if (o.second != null && o.second != ' ') assertEquals(o.second, w.second, "chord ${o.first}")
        }
        // No word is cut.
        assertEquals(
            lyrics.trim().split(Regex(" +")),
            wrapped.chunked(2).flatMap { it[1].trim().split(Regex(" +")) }.filter { it.isNotEmpty() },
        )
    }

    @Test
    fun longChordOnlyLineNeverCutsAChord() {
        val line = (1..10).joinToString("  ") { "[ch]D/F#[/ch]" }
        val wrapped = wrapChords(line, ChordFormat.UG, 15).text.split("\n")
        assertTrue(wrapped.size > 1)
        wrapped.forEach {
            assertTrue(visible(it).length <= 15)
            assertTrue(visible(it).split(Regex(" +")).filter { w -> w.isNotEmpty() }.all { w -> w == "D/F#" }, it)
        }
    }

    @Test
    fun chordProWrapsByTextOnly() {
        val line = "[Am]Another head hangs [C]lowly, child is [G]slowly taken"
        val wrapped = wrapChords(line, ChordFormat.CHORDPRO, 20).text.split("\n")
        assertTrue(wrapped.size > 1)
        wrapped.forEach { assertTrue(it.replace(Regex("""\[[^]]*]"""), "").length <= 20, it) }
        assertEquals(listOf("[Am]", "[C]", "[G]"), wrapped.flatMap { Regex("""\[[^]]*]""").findAll(it).map { m -> m.value } })
    }

    @Test
    fun lineMapFollowsBlocks() {
        val chords = "[ch]Em[/ch]            [ch]C[/ch]                 [ch]G[/ch]"
        val lyrics = "   Another head hangs lowly, child is slowly taken"
        val wrapped = wrapChords("intro\n$chords\n$lyrics\noutro", ChordFormat.UG, 24)
        val map = wrapped.lineMap
        // "outro" (source 3) is the last displayed line, after the header items.
        val lines = wrapped.text.split("\n")
        assertEquals(lines.size - 1 + 2, map.toItem(3f).first)
        // Round trip inside the wrapped pair.
        listOf(1f, 1.3f, 1.9f, 2.5f).forEach { p ->
            val (item, frac) = map.toItem(p)
            assertTrue(abs(map.toSource(item, frac) - p) < 1e-4, "position $p")
        }
    }
}

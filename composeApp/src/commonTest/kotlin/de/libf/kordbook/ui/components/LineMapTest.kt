package de.libf.kordbook.ui.components

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LineMapTest {
    private val eps = 1e-4f

    @Test
    fun identity() {
        val map = LineMap.identity("a\nb\nc")
        for (item in 2..4) {
            assertEquals((item - 2).toFloat(), map.toSource(item, 0f), eps)
            assertEquals(item - 2 + 0.5f, map.toSource(item, 0.5f), eps)
        }
        val (i, f) = map.toItem(1.25f)
        assertEquals(3, i)
        assertEquals(0.25f, f, eps)
    }

    @Test
    fun wrappedLinesAreInverse() {
        val map = LineMap.fromParts(listOf(1, 3, 2))
        // item 2 = source 0; items 3..5 = source 1 parts; items 6..7 = source 2 parts
        assertEquals(1f + 1f / 3f, map.toSource(4, 0f), eps)
        assertEquals(2.5f, map.toSource(6, 0.0f) + 0.5f - 0f - 0f + 0f, 1f) // sanity, loose
        var p = 0f
        while (p < 3f) {
            val (item, frac) = map.toItem(p)
            val back = map.toSource(item, frac)
            assertTrue(abs(back - p) < eps, "p=$p item=$item frac=$frac back=$back")
            p += 0.037f
        }
    }

    @Test
    fun headerItemsAreNegative() {
        val map = LineMap.fromParts(listOf(1, 3, 2))
        assertEquals(-2f, map.toSource(0, 0f), eps)
        assertEquals(-1f + 0.5f, map.toSource(1, 0.5f), eps)
        val (i, f) = map.toItem(-1f)
        assertEquals(1, i)
        assertEquals(0f, f, eps)
        assertEquals(0, map.toItem(-2f).first)
    }

    @Test
    fun positionsPastTheEnd() {
        val map = LineMap.fromParts(listOf(1, 3, 2)) // 3 sources, 6 lines
        assertEquals(3f, map.toSource(8, 0f), eps)
        assertEquals(4.5f, map.toSource(9, 0.5f), eps)
        val (i, f) = map.toItem(4.5f)
        assertEquals(9, i)
        assertEquals(0.5f, f, eps)
        val (i2, _) = map.toItem(3f)
        assertEquals(8, i2)
    }
}

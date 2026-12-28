package com.dartsoutsheet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DartTest {

    @Test
    fun `scores and labels cover singles doubles trebles and bull`() {
        assertEquals(60, Dart.treble(20).score)
        assertEquals("T20", Dart.treble(20).label)
        assertEquals(32, Dart.double(16).score)
        assertEquals("D16", Dart.double(16).label)
        assertEquals(7, Dart.single(7).score)
        assertEquals("S7", Dart.single(7).label)

        assertEquals(25, Dart.OUTER_BULL.score)
        assertEquals("25", Dart.OUTER_BULL.label)
        assertFalse(Dart.OUTER_BULL.isDouble)

        assertEquals(50, Dart.BULL.score)
        assertEquals("Bull", Dart.BULL.label)
        assertTrue(Dart.BULL.isDouble)
        assertEquals(Dart.BULL, Dart.double(25))
    }

    @Test
    fun `illegal board segments are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { Dart(21, DartMultiplier.SINGLE) }
        assertThrows(IllegalArgumentException::class.java) { Dart(0, DartMultiplier.DOUBLE) }
        assertThrows(IllegalArgumentException::class.java) { Dart(25, DartMultiplier.TREBLE) }
    }

    @Test
    fun `treble exposes its single for miss fallbacks`() {
        assertEquals(Dart.single(20), Dart.treble(20).asSingle())
        assertNull(Dart.double(20).asSingle())
        assertNull(Dart.BULL.asSingle())
    }

    @Test
    fun `board universe has 62 legal darts and 21 finishing doubles`() {
        assertEquals(62, Dart.ALL_DARTS.size)
        assertEquals(21, Dart.ALL_DOUBLES.size)
        assertEquals(Dart.ALL_DARTS.size, Dart.ALL_DARTS.distinct().size)
        assertEquals(Dart.ALL_DOUBLES.size, Dart.ALL_DOUBLES.distinct().size)
        assertTrue(Dart.ALL_DARTS.all { it.score > 0 })
        assertTrue(Dart.ALL_DOUBLES.all { it.isDouble })
    }

    @Test
    fun `notation parser accepts board shorthand`() {
        assertEquals(Dart.treble(20), DartNotation.parse("T20"))
        assertEquals(Dart.treble(20), DartNotation.parse("t20"))
        assertEquals(Dart.double(16), DartNotation.parse("D16"))
        assertEquals(Dart.single(5), DartNotation.parse("S5"))
        assertEquals(Dart.single(5), DartNotation.parse("5"))
        assertEquals(Dart.BULL, DartNotation.parse("Bull"))
        assertEquals(Dart.BULL, DartNotation.parse("D25"))
        assertEquals(Dart.OUTER_BULL, DartNotation.parse("25"))
        assertEquals(Dart.OUTER_BULL, DartNotation.parse("S25"))
    }

    @Test
    fun `notation parser rejects impossible darts`() {
        assertThrows(IllegalArgumentException::class.java) { DartNotation.parse("T25") }
        assertThrows(IllegalArgumentException::class.java) { DartNotation.parse("D21") }
        assertThrows(IllegalArgumentException::class.java) { DartNotation.parse("X20") }
        assertThrows(IllegalArgumentException::class.java) { DartNotation.parse("") }
    }

    @Test
    fun `route parser supports spaces commas and multiple arguments`() {
        val expected = listOf(Dart.treble(20), Dart.treble(19), Dart.double(20))
        assertEquals(expected, DartNotation.parseRoute("T20 T19 D20"))
        assertEquals(expected, DartNotation.parseRoute("T20, T19,  D20"))
        assertEquals(expected, DartNotation.route("T20", "T19 D20"))
        assertEquals(expected, DartNotation.route("T20 T19", "D20"))
    }
}

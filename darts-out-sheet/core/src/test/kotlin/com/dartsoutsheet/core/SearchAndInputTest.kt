package com.dartsoutsheet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchAndInputTest {

    private val engine = CheckoutEngine()
    private val chart = engine.chart()

    @Test
    fun `empty search returns the whole chart untouched`() {
        assertEquals(chart, CheckoutSearch.filter(chart, ""))
        assertEquals(chart, CheckoutSearch.filter(chart, "   "))
    }

    @Test
    fun `numeric search puts exact score first then related scores`() {
        val exact121 = CheckoutSearch.filter(chart, "121")
        assertEquals(121, exact121.first().score)

        val twelve = CheckoutSearch.filter(chart, "12")
        assertEquals(12, twelve.first().score) // exact score 12 ranks ahead of prefix matches
        val scores = twelve.map { it.score }
        assertTrue(120 in scores)
        assertTrue(121 in scores)
        assertTrue(112 in scores)
        assertTrue(128 in scores)

        val twelveOh = CheckoutSearch.filter(chart, "120")
        assertEquals(120, twelveOh.first().score)
        assertEquals(120, twelveOh.last().score)

        val ninetySix = CheckoutSearch.filter(chart, " 96 ")
        assertEquals(96, ninetySix.first().score)
        assertTrue(ninetySix.all { it.score.toString().contains("96") || it.allRoutes.any { r -> r.label.contains("96") } })
    }

    @Test
    fun `dart notation search finds matching outs and bogeys never match`() {
        val d16 = CheckoutSearch.filter(chart, "D16")
        assertTrue(d16.any { it.score == 32 })
        assertTrue(d16.any { it.score == 80 })
        assertTrue(d16.none { it.score == 159 })

        val t20t19 = CheckoutSearch.filter(chart, "t20 t19")
        assertTrue(t20t19.any { it.score == 167 })
        assertTrue(t20t19.none { it.score == 170 })
        assertTrue(t20t19.none { it.isBogey })

        val fullRoute = CheckoutSearch.filter(chart, "T20 T19 Bull")
        assertEquals(listOf(167), fullRoute.map { it.score })

        assertTrue(CheckoutSearch.filter(chart, "not-a-dart").isEmpty())
    }

    @Test
    fun `score input appends up to three digits and handles leading zeroes`() {
        assertEquals("1", ScoreInput.append("", '1'))
        assertEquals("12", ScoreInput.append("1", '2'))
        assertEquals("121", ScoreInput.append("12", '1'))
        assertEquals("121", ScoreInput.append("121", '7')) // buffer full

        assertEquals("0", ScoreInput.append("", '0'))
        assertEquals("0", ScoreInput.append("0", '0'))
        assertEquals("5", ScoreInput.append("0", '5'))

        assertEquals("7", ScoreInput.append("", 7))
        assertEquals("121", ScoreInput.append("12", 1))
        assertEquals("12", ScoreInput.append("12", 'x'))
    }

    @Test
    fun `score input backspace clear parse and step work at the edges`() {
        assertEquals("12", ScoreInput.backspace("121"))
        assertEquals("1", ScoreInput.backspace("12"))
        assertEquals("", ScoreInput.backspace("1"))
        assertEquals("", ScoreInput.backspace(""))
        assertEquals("", ScoreInput.clear())

        assertEquals(121, ScoreInput.toScore("121"))
        assertEquals(0, ScoreInput.toScore("0"))
        assertNull(ScoreInput.toScore(""))
        assertNull(ScoreInput.toScore("abc"))

        assertEquals(120, ScoreInput.step(121, -1))
        assertEquals(122, ScoreInput.step(121, 1))
        assertEquals(0, ScoreInput.step(0, -1))
        assertEquals(999, ScoreInput.step(999, 1))
        assertEquals(170, ScoreInput.step(169, 1))
        assertFalse(ScoreInput.step(0, 0) != 0)
    }
}

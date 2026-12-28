package com.dartsoutsheet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutRulesTest {

    @Test
    fun `defaults expose the expected preferred doubles setup darts and bogeys`() {
        val rules = CheckoutRules()
        assertEquals(
            listOf("D20", "D16", "D8", "Bull"),
            rules.preferredDoubles.map { it.label },
        )
        assertEquals(listOf("T20", "T19", "T18"), rules.preferredSetupDarts.map { it.label })
        assertEquals(setOf(159, 162, 163, 165, 166, 168, 169), rules.bogeyNumbers)
        assertEquals(21, rules.rankedDoubles.size)
        assertEquals(rules.rankedDoubles.size, rules.rankedDoubles.distinct().size)

        val costs = rules.rankedDoubles.map { rules.doubleCost(it) }
        assertEquals(costs.sorted(), costs)
        assertTrue(rules.preferredSetupDarts.all { rules.setupCost(it) <= 2 })
        assertTrue(rules.setupCost(Dart.treble(17)) < rules.setupCost(Dart.treble(10)))
        assertTrue(rules.setupCost(Dart.treble(10)) < rules.setupCost(Dart.single(5)))
        assertTrue(rules.setupCost(Dart.single(20)) < rules.setupCost(Dart.double(20)))
        assertTrue(rules.setupCost(Dart.BULL) > rules.setupCost(Dart.double(20)))
    }

    @Test
    fun `tweaking preferred doubles changes route preference`() {
        val defaultEngine = CheckoutEngine()
        assertEquals("T16 D16", defaultEngine.lookup(80).primary?.label)

        val d10First = CheckoutRules(
            preferredDoubles = listOf(Dart.double(10), Dart.double(16), Dart.double(20), Dart.double(8), Dart.BULL),
        )
        val engine = CheckoutEngine(d10First)
        assertEquals("T20 D10", engine.lookup(80).primary?.label)
        assertEquals(Dart.double(10), engine.lookup(80).primary?.finishingDart)

        // Changing the finish preference must not break route validity.
        (2..170).filterNot { CheckoutRules.isBogey(it) }.forEach { score ->
            val info = engine.lookup(score)
            if (info.isCheckout) assertTrue(info.primary!!.finishingDart.isDouble)
        }
    }

    @Test
    fun `tweaking preferred setup darts changes the chosen setup`() {
        assertEquals("T20 T18 D20", CheckoutEngine().lookup(154).primary?.label)

        val t19First = CheckoutEngine(
            CheckoutRules(
                preferredSetupDarts = listOf(Dart.treble(19), Dart.treble(18), Dart.treble(20)),
            ),
        )
        assertEquals("T19 T19 D20", t19First.lookup(154).primary?.label)
    }

    @Test
    fun `custom route becomes the primary and keeps generated alternatives`() {
        val rules = CheckoutRules(
            customRoutes = mapOf(
                121 to DartNotation.route("T20", "T7", "D20"),
            ),
        )
        val engine = CheckoutEngine(rules)
        val info = engine.lookup(121)

        assertEquals(CheckoutStatus.CHECKOUT, info.status)
        assertEquals("T20 T7 D20", info.primary?.label)
        assertEquals("T20 T7 D20", info.allRoutes.first().label)
        assertEquals("T20 T7 D20", info.routesWithDarts(3).first().label)
        assertTrue(info.routesWithDarts(3).size > 1)
        assertTrue(info.routesWithDarts(3).drop(1).any { it.label == "T20 T15 D8" })

        // Miss routes follow the custom primary, not the generated default.
        assertEquals(2, info.missRoutes.size)
        assertEquals(Dart.treble(7), info.missRoutes[1].intended)
        assertEquals(54, info.missRoutes[1].remaining)
        assertEquals(1, info.missRoutes[1].dartsLeft)
        assertNull(info.missRoutes[1].fallback)
        assertEquals("T17 Bull", info.missRoutes[0].fallback?.label)
    }

    @Test
    fun `primary stays first in allRoutes even when a custom route is longer than the shortest out`() {
        val engine = CheckoutEngine(
            CheckoutRules(customRoutes = mapOf(40 to DartNotation.route("S20", "S10", "D5"))),
        )
        val info = engine.lookup(40)
        assertEquals("S20 S10 D5", info.primary?.label)
        assertEquals("S20 S10 D5", info.allRoutes.first().label)
        assertEquals(40, info.allRoutes.first().score)
        // Generated tiers are still available, including the natural one-dart D20.
        assertEquals("D20", info.routesWithDarts(1).single().label)
        assertEquals("S20 S10 D5", info.routesWithDarts(3).first().label)
        // S20 and S10 are singles, so the custom route has no setup treble that needs a miss row.
        assertTrue(info.missRoutes.isEmpty())
    }

    @Test
    fun `custom two dart route overrides the default without removing it`() {
        val engine = CheckoutEngine(
            CheckoutRules(customRoutes = mapOf(100 to DartNotation.route("Bull", "Bull"))),
        )
        val info = engine.lookup(100)
        assertEquals("Bull Bull", info.primary?.label)
        assertEquals("T20 D20", info.routesWithDarts(2).getOrNull(1)?.label)
        assertEquals(2, info.dartCount)
        // Neither set-up dart is a treble, so there are no single-instead-of-treble miss rows.
        assertTrue(info.missRoutes.isEmpty())

        // With only one dart allowed, the two-dart custom route is ignored.
        assertNull(engine.lookup(100, maxDarts = 1).primary)
    }

    @Test
    fun `custom route limit respects the requested dart limit`() {
        val engine = CheckoutEngine(
            CheckoutRules(customRoutes = mapOf(121 to DartNotation.route("T20", "T7", "D20"))),
            )
        val three = engine.lookup(121, maxDarts = 3)
        assertEquals("T20 T7 D20", three.primary?.label)
        assertTrue(three.missRoutes[0].fallback?.label == "T17 Bull")
    }

    @Test
    fun `invalid custom routes fail loudly`() {
        fun rules(score: Int, vararg tokens: String) =
            CheckoutRules(customRoutes = mapOf(score to DartNotation.route(*tokens)))

        // Wrong total.
        assertThrows(IllegalArgumentException::class.java) { rules(100, "T20", "D19") }
        // Does not finish on a double.
        assertThrows(IllegalArgumentException::class.java) { rules(100, "T20", "T20") }
        // Too many darts.
        assertThrows(IllegalArgumentException::class.java) { rules(40, "D10", "D10", "D10", "D10") }
        // Outside chart range.
        assertThrows(IllegalArgumentException::class.java) { rules(1, "S1") }
        assertThrows(IllegalArgumentException::class.java) { rules(171, "T20", "T20", "Bull") }
        // Empty route.
        assertThrows(IllegalArgumentException::class.java) { CheckoutRules(customRoutes = mapOf(40 to emptyList())) }
    }

    @Test
    fun `invalid rule configuration fails loudly`() {
        assertThrows(IllegalArgumentException::class.java) {
            CheckoutRules(preferredDoubles = listOf(Dart.treble(20)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            CheckoutRules(preferredSetupDarts = listOf(Dart.double(20)))
        }
        assertThrows(IllegalArgumentException::class.java) { CheckoutRules(maxDarts = 4) }
        assertThrows(IllegalArgumentException::class.java) { CheckoutRules(maxDarts = 0) }
        assertThrows(IllegalArgumentException::class.java) { CheckoutRules(maxScore = 1) }
        assertThrows(IllegalArgumentException::class.java) { CheckoutRules(alternativesPerTier = 0) }
    }

    @Test
    fun `preferred list order controls all other doubles and options are honoured`() {
        val onlyEight = CheckoutEngine(
            CheckoutRules(preferredDoubles = listOf(Dart.double(8))),
        )
        // D8 remains the only one-dart finish for 16; 80 still finishes, and D8 ranks first overall.
        assertEquals("D8", onlyEight.lookup(16).primary?.label)
        assertEquals(Dart.double(8), onlyEight.rules.rankedDoubles.first())
        assertEquals(80, onlyEight.lookup(80).primary?.score)

        val oneAlternative = CheckoutEngine(CheckoutRules(alternativesPerTier = 1))
        val info = oneAlternative.lookup(170)
        assertEquals(1, info.routesWithDarts(3).size)
        assertEquals("T20 T20 Bull", info.routesWithDarts(3).single().label)

        val twoDartMax = CheckoutEngine(CheckoutRules(maxDarts = 2))
        assertEquals("T20 Bull", twoDartMax.lookup(110).primary?.label)
        assertNull(twoDartMax.lookup(170).primary)
        assertEquals(CheckoutStatus.NO_CHECKOUT, twoDartMax.lookup(170).status)
        assertFalse(twoDartMax.lookup(170).isBogey)

        val lowMax = CheckoutEngine(CheckoutRules(maxScore = 100))
        assertEquals(CheckoutStatus.TOO_HIGH, lowMax.lookup(101).status)
        assertNotNull(lowMax.lookup(100).primary)
    }
}

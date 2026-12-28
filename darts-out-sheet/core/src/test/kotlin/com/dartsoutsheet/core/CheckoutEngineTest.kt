package com.dartsoutsheet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckoutEngineTest {

    private val engine = CheckoutEngine()

    private fun primaryLabel(score: Int): String? = engine.lookup(score).primary?.label

    @Test
    fun `170 uses the maximum three dart finish`() {
        val info = engine.lookup(170)
        assertEquals(CheckoutStatus.CHECKOUT, info.status)
        assertEquals("T20 T20 Bull", info.primary?.label)
        assertEquals(3, info.dartCount)
        assertEquals(listOf(3), info.availableDartCounts)
        assertTrue(info.routesWithDarts(1).isEmpty())
        assertTrue(info.routesWithDarts(2).isEmpty())
        assertTrue(info.routesWithDarts(3).isNotEmpty())
    }

    @Test
    fun `the seven bogey numbers have no checkout at all`() {
        val expectedBogeys = setOf(159, 162, 163, 165, 166, 168, 169)
        expectedBogeys.forEach { score ->
            val info = engine.lookup(score)
            assertEquals("score $score", CheckoutStatus.BOGEY, info.status)
            assertTrue("score $score should be bogey", info.isBogey)
            assertFalse(info.isCheckout)
            assertNull(info.primary)
            assertTrue(info.routesByDarts.isEmpty())
            assertTrue(info.allRoutes.isEmpty())
            assertTrue(info.missRoutes.isEmpty())
            assertTrue(engine.isBogey(score))
        }

        // Neighbours of bogeys are ordinary checkouts.
        listOf(170, 167, 164, 161, 160, 158, 157, 156, 155, 154, 153, 152, 151, 150, 149, 148, 147, 146, 145, 144, 143, 142, 141, 140, 139, 138, 137, 136, 135, 134, 133, 132, 131, 130, 129, 128, 127, 126, 125, 124, 123, 122, 121, 120).forEach { score ->
            assertFalse("score $score is not a bogey", engine.lookup(score).isBogey)
            assertEquals("score $score should be a checkout", CheckoutStatus.CHECKOUT, engine.lookup(score).status)
        }
    }

    @Test
    fun `score classification handles zero one negatives and scores above 170`() {
        assertEquals(CheckoutStatus.FINISHED, engine.lookup(0).status)
        assertNull(engine.lookup(0).primary)

        val one = engine.lookup(1)
        assertEquals(CheckoutStatus.NO_CHECKOUT, one.status)
        assertFalse(one.isBogey)
        assertNull(one.primary)

        assertEquals(CheckoutStatus.TOO_HIGH, engine.lookup(171).status)
        assertEquals(CheckoutStatus.TOO_HIGH, engine.lookup(999).status)
        assertNull(engine.lookup(999).primary)
        assertEquals(CheckoutStatus.INVALID, engine.lookup(-5).status)

        assertEquals(170, engine.lookup(170).primary!!.score)
        assertTrue(engine.isCheckout(170))
        assertFalse(engine.isCheckout(171))
        assertFalse(engine.isCheckout(169))
    }

    @Test
    fun `chart contains 169 scores with 162 checkouts and exactly seven bogeys`() {
        val chart = engine.chart()
        assertEquals((170 downTo 2).toList(), chart.map { it.score })
        assertEquals(169, chart.size)

        val bogeys = chart.filter { it.status == CheckoutStatus.BOGEY }.map { it.score }.toSet()
        assertEquals(setOf(169, 168, 166, 165, 163, 162, 159), bogeys)
        assertEquals(162, chart.count { it.isCheckout })
        assertEquals(162, engine.checkoutScores().size)
        assertTrue(chart.all { it.isCheckout != it.isBogey })

        // Every non-bogey score from 2..170 has at least one generated route.
        (2..170).filterNot { it in bogeys }.forEach { score ->
            val info = engine.lookup(score)
            assertEquals(CheckoutStatus.CHECKOUT, info.status)
            assertNotNull("score $score", info.primary)
        }
    }

    @Test
    fun `one dart finishes map every double and nothing else`() {
        val doubleScores = Dart.ALL_DOUBLES.map { it.score }.toSet()
        assertEquals((1..20).map { it * 2 }.toSet() + 50, doubleScores)
        assertEquals(21, doubleScores.size)

        (2..50).forEach { score ->
            val info = engine.lookup(score)
            if (score in doubleScores) {
                val expected = Dart.ALL_DOUBLES.first { it.score == score }
                assertEquals("score $score", expected.label, info.primary?.label)
                assertEquals(1, info.primary?.dartCount)
                assertEquals(listOf(CheckoutRoute(listOf(expected))), info.routesWithDarts(1))
            } else {
                assertTrue("score $score must not have a 1-dart route", info.routesWithDarts(1).isEmpty())
                assertTrue(info.primary == null || info.dartCount!! > 1)
            }
        }

        assertEquals("D20", primaryLabel(40))
        assertEquals("D16", primaryLabel(32))
        assertEquals("D8", primaryLabel(16))
        assertEquals("Bull", primaryLabel(50))
        assertEquals("D1", primaryLabel(2))
        assertEquals("D18", primaryLabel(36))
    }

    @Test
    fun `two dart finishes choose preferred doubles and clean setups`() {
        assertEquals("T20 Bull", primaryLabel(110))
        assertEquals("T20 D20", primaryLabel(100))
        assertEquals("T16 Bull", primaryLabel(98))
        assertEquals("T20 D18", primaryLabel(96))
        assertEquals("T16 D8", primaryLabel(64))
        assertEquals("T15 D8", primaryLabel(61))
        assertEquals("S20 D20", primaryLabel(60))
        assertEquals("T14 D8", primaryLabel(58))
        assertEquals("S16 Bull", primaryLabel(66))
        assertEquals("T18 D8", primaryLabel(70))
        assertEquals("T4 D16", primaryLabel(44))
        assertEquals("T16 Bull", primaryLabel(98))

        listOf(110, 100, 98, 96, 64, 61, 60, 58, 66, 70, 44).forEach { score ->
            val info = engine.lookup(score)
            assertEquals("score $score", 2, info.dartCount)
            assertTrue("score $score should list 2-dart routes", info.routesWithDarts(2).isNotEmpty())
            assertTrue("score $score should not have a 1-dart route", info.routesWithDarts(1).isEmpty())
        }

        // 99 cannot be taken out in two darts, but has a three-dart route.
        val ninetyNine = engine.lookup(99)
        assertTrue(ninetyNine.routesWithDarts(2).isEmpty())
        assertEquals(3, ninetyNine.dartCount)
        assertEquals("T16 S19 D16", ninetyNine.primary?.label)

        // Even 1-dart finishes keep longer alternatives where they exist.
        val forty = engine.lookup(40)
        assertEquals("D20", forty.primary?.label)
        assertEquals(listOf(1, 2, 3), forty.availableDartCounts)
        assertTrue(forty.routesWithDarts(2).isNotEmpty())
        assertTrue(forty.routesWithDarts(3).isNotEmpty())
        assertTrue(forty.routesWithDarts(2).all { it.dartCount == 2 && it.finishingDart.isDouble })
        assertTrue(forty.routesWithDarts(3).all { it.dartCount == 3 && it.finishingDart.isDouble })

        val fifty = engine.lookup(50)
        assertEquals("Bull", fifty.primary?.label)
        assertEquals(listOf(1, 2, 3), fifty.availableDartCounts)
    }

    @Test
    fun `three dart routes follow the conventional top of the chart`() {
        assertEquals("T20 T19 Bull", primaryLabel(167))
        assertEquals("T20 T18 Bull", primaryLabel(164))
        assertEquals("T20 T17 Bull", primaryLabel(161))
        assertEquals("T20 T20 D20", primaryLabel(160))
        // Bull is a preferred finish, so clean T16/T15 setups into Bull beat less-loved doubles.
        assertEquals("T20 T16 Bull", primaryLabel(158))
        assertEquals("T20 T19 D20", primaryLabel(157))
        assertEquals("T20 T20 D18", primaryLabel(156))
        assertEquals("T20 T15 Bull", primaryLabel(155))
        assertEquals("T20 T18 D20", primaryLabel(154))
        assertEquals("T20 T20 D16", primaryLabel(152))
        assertEquals("T20 T19 D16", primaryLabel(149))
        assertEquals("T20 T18 D16", primaryLabel(146))
        assertEquals("T20 T20 D12", primaryLabel(144))
        assertEquals("T20 T19 D12", primaryLabel(141))
        assertEquals("T20 T16 D16", primaryLabel(140))
        assertEquals("T20 T20 D8", primaryLabel(136))
        assertEquals("T20 T15 D8", primaryLabel(121))
        assertEquals("T20 S19 Bull", primaryLabel(129))
        assertEquals("T20 S19 D20", primaryLabel(119))
    }

    @Test
    fun `every listed chart route is legal and every tier is ranked and capped`() {
        engine.chart().forEach { info ->
            assertEquals("primary for ${info.score}", info.primary, info.allRoutes.firstOrNull())
            info.routesByDarts.forEach { (dartCount, routes) ->
                assertTrue("tier $dartCount for ${info.score}", routes.size in 1..engine.rules.alternativesPerTier)
                assertEquals("duplicate routes for ${info.score} tier $dartCount", routes.size, routes.map { it.dartCount to it.label }.distinct().size)
                routes.forEach { route -> assertValidRoute(info.score, route, dartCount) }
            }
            info.availableDartCounts.forEach { dartCount ->
                assertTrue(info.routesWithDarts(dartCount).all { it.dartCount == dartCount })
            }
            if (info.isCheckout) {
                val shortestTier = info.availableDartCounts.first()
                assertEquals("primary uses fewest darts for ${info.score}", shortestTier, info.primary?.dartCount)
                info.missRoutes.forEach { miss ->
                    assertEquals(info.primary!!.darts[miss.dartIndex], miss.intended)
                    assertEquals(miss.intended.asSingle(), miss.hitSingle)
                    assertTrue(miss.dartsLeft >= 1)
                    miss.fallback?.let { fallback ->
                        assertValidRoute(miss.remaining, fallback, fallback.dartCount)
                        assertTrue(fallback.dartCount <= miss.dartsLeft)
                    }
                }
            }
        }
    }

    private fun assertValidRoute(score: Int, route: CheckoutRoute, expectedDarts: Int) {
        assertEquals("dart count for $score", expectedDarts, route.dartCount)
        assertEquals("sum for $score", score, route.score)
        assertTrue("finish must be a double for $score", route.finishingDart.isDouble)
        assertTrue("route length for $score", route.dartCount in 1..3)
        assertTrue("only bull may use segment 25", route.darts.none { it.segment == 25 && it.multiplier == DartMultiplier.TREBLE })

        var remaining = score
        route.darts.forEachIndexed { index, dart ->
            remaining -= dart.score
            assertTrue("route for $score went negative", remaining >= 0)
            if (index < route.dartCount - 1) {
                assertTrue("route for $score left ${remaining} before its last dart", remaining >= 2)
                assertFalse("route for $score reached zero early", remaining == 0)
            } else {
                assertEquals("route for $score did not end at zero", 0, remaining)
            }
        }
    }

    @Test
    fun `miss routes for 121 fall back after the first dart and cannot finish after the second`() {
        val info = engine.lookup(121)
        assertEquals("T20 T15 D8", info.primary?.label)
        assertEquals(2, info.missRoutes.size)

        val firstMiss = info.missRoutes[0]
        assertEquals(1, firstMiss.dartNumber)
        assertEquals(Dart.treble(20), firstMiss.intended)
        assertEquals(Dart.single(20), firstMiss.hitSingle)
        assertEquals(101, firstMiss.remaining)
        assertEquals(2, firstMiss.dartsLeft)
        assertEquals("T17 Bull", firstMiss.fallback?.label)
        assertEquals(101, firstMiss.fallback?.score)

        val secondMiss = info.missRoutes[1]
        assertEquals(2, secondMiss.dartNumber)
        assertEquals(Dart.treble(15), secondMiss.intended)
        assertEquals(Dart.single(15), secondMiss.hitSingle)
        assertEquals(46, secondMiss.remaining)
        assertEquals(1, secondMiss.dartsLeft)
        assertNull(secondMiss.fallback)
        assertFalse(secondMiss.hasFallback)
    }

    @Test
    fun `high finishes leave too much after a single miss to fall back in the same visit`() {
        // 170: T20 -> S20 leaves 150 with two darts; two darts can only take out up to 110.
        val oneSeventy = engine.lookup(170)
        assertEquals("T20 T20 Bull", oneSeventy.primary?.label)
        assertEquals(2, oneSeventy.missRoutes.size)

        val miss170 = oneSeventy.missRoutes[0]
        assertEquals(Dart.single(20), miss170.hitSingle)
        assertEquals(150, miss170.remaining)
        assertEquals(2, miss170.dartsLeft)
        assertNull(miss170.fallback)

        val miss170Second = oneSeventy.missRoutes[1]
        assertEquals(2, miss170Second.dartNumber)
        assertEquals(90, miss170Second.remaining)
        assertEquals(1, miss170Second.dartsLeft)
        assertNull(miss170Second.fallback)

        // 160: T20 -> S20 leaves 140; after one T20, the second T20 -> S20 leaves 80.
        val oneSixty = engine.lookup(160)
        assertEquals("T20 T20 D20", oneSixty.primary?.label)
        assertEquals(140, oneSixty.missRoutes[0].remaining)
        assertNull(oneSixty.missRoutes[0].fallback)
        assertEquals(80, oneSixty.missRoutes[1].remaining)
        assertNull(oneSixty.missRoutes[1].fallback)
    }

    @Test
    fun `low three dart finishes find two dart fallbacks after dart one`() {
        // 130 = T20 T18 D8. If dart one is S20, 110 is left with two darts: T20 Bull.
        val info = engine.lookup(130)
        assertEquals("T20 T18 D8", info.primary?.label)
        val firstMiss = info.missRoutes[0]
        assertEquals(110, firstMiss.remaining)
        assertEquals(2, firstMiss.dartsLeft)
        assertEquals("T20 Bull", firstMiss.fallback?.label)
        assertNull(info.missRoutes[1].fallback)

        // 120 = T20 S20 D20: only the first dart is a setup treble; S20 leaves 100 = T20 D20.
        val oneTwenty = engine.lookup(120)
        assertEquals("T20 S20 D20", oneTwenty.primary?.label)
        assertEquals(1, oneTwenty.missRoutes.size)
        assertEquals(100, oneTwenty.missRoutes.single().remaining)
        assertEquals("T20 D20", oneTwenty.missRoutes.single().fallback?.label)
    }

    @Test
    fun `miss routes handle bull finishes and two dart outs without inventing a finish`() {
        // T20 -> S20 leaves 76 with one dart, so there is no finish.
        val ninetySix = engine.lookup(96)
        assertEquals("T20 D18", ninetySix.primary?.label)
        assertEquals(1, ninetySix.missRoutes.size)
        assertEquals(76, ninetySix.missRoutes.single().remaining)
        assertNull(ninetySix.missRoutes.single().fallback)

        // One-dart finishes have no setup treble to miss.
        assertTrue(engine.lookup(40).missRoutes.isEmpty())
        assertTrue(engine.lookup(32).missRoutes.isEmpty())
        assertTrue(engine.lookup(50).missRoutes.isEmpty())

        // A single instead of the finishing treble is not a "miss route" either.
        val oneEighty = engine.lookup(180)
        assertEquals(CheckoutStatus.TOO_HIGH, oneEighty.status)
        assertTrue(oneEighty.missRoutes.isEmpty())
    }

    @Test
    fun `second dart single can still leave a bull finish`() {
        // 127 = T20 T17 D8. T17 -> S17 leaves exactly 50 with the last dart: Bull.
        val info = engine.lookup(127)
        assertEquals("T20 T17 D8", info.primary?.label)
        assertEquals(2, info.missRoutes.size)
        val firstMiss = info.missRoutes[0]
        assertEquals(107, firstMiss.remaining)
        assertEquals("T19 Bull", firstMiss.fallback?.label)
        val secondMiss = info.missRoutes[1]
        assertEquals(Dart.treble(17), secondMiss.intended)
        assertEquals(50, secondMiss.remaining)
        assertEquals(1, secondMiss.dartsLeft)
        assertEquals("Bull", secondMiss.fallback?.label)

        // High finishes with a Bull last dart have no one-dart fallback after a missed treble:
        // 167 = T20 T19 Bull; T20 -> S20 leaves 147 and the second dart cannot be followed by a finish.
        val oneSixtySeven = engine.lookup(167)
        assertEquals("T20 T19 Bull", oneSixtySeven.primary?.label)
        assertTrue(oneSixtySeven.missRoutes.all { it.fallback == null })
    }

    @Test
    fun `limiting the visit to fewer darts constrains lookup and fallback`() {
        val info = engine.lookup(110, maxDarts = 2)
        assertEquals("T20 Bull", info.primary?.label)
        assertEquals(setOf(2), info.routesByDarts.keys)

        val noTwoDartRoute = engine.lookup(99, maxDarts = 2)
        assertEquals(CheckoutStatus.NO_CHECKOUT, noTwoDartRoute.status)
        assertNull(noTwoDartRoute.primary)
        assertFalse(noTwoDartRoute.isBogey)

        // 100 needs two darts; with only one allowed there is no checkout.
        assertNull(engine.lookup(100, maxDarts = 1).primary)
        assertEquals("D20", engine.lookup(40, maxDarts = 1).primary?.label)

        // Bogey status is independent of the dart limit.
        assertEquals(CheckoutStatus.BOGEY, engine.lookup(169, maxDarts = 2).status)
    }
}

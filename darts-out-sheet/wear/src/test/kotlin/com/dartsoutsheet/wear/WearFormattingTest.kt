package com.dartsoutsheet.wear

import com.dartsoutsheet.core.CheckoutEngine
import com.dartsoutsheet.core.CheckoutStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class WearFormattingTest {

    private val engine = CheckoutEngine()

    @Test
    fun `badge text reflects the shared checkout engine`() {
        assertEquals("3-DART OUT", wearBadgeText(engine.lookup(170)))
        assertEquals("2-DART OUT", wearBadgeText(engine.lookup(96)))
        assertEquals("1-DART OUT", wearBadgeText(engine.lookup(40)))
        assertEquals("BOGEY", wearBadgeText(engine.lookup(169)))
        assertEquals("TOO HIGH", wearBadgeText(engine.lookup(171)))
        assertEquals("NO OUT", wearBadgeText(engine.lookup(1)))
        assertEquals("FINISHED", wearBadgeText(engine.lookup(0)))
        assertEquals("INVALID", wearBadgeText(engine.lookup(-1)))
        assertEquals(CheckoutStatus.BOGEY, engine.lookup(159).status)
    }

    @Test
    fun `warning copy covers every non checkout state`() {
        val bogey = engine.lookup(168)
        assertEquals("NO 3-DART OUT", wearWarningTitle(bogey))
        assertEquals("Avoid leaving 168", wearWarningDetail(bogey))

        assertEquals("ABOVE 170", wearWarningTitle(engine.lookup(180)))
        assertEquals("Max out: T20 T20 Bull", wearWarningDetail(engine.lookup(180)))
        assertEquals("GAME SHOT", wearWarningTitle(engine.lookup(0)))
        assertEquals("NO OUT", wearWarningTitle(engine.lookup(1)))
        assertEquals("Lowest finish is D1 (2)", wearWarningDetail(engine.lookup(1)))
    }

    @Test
    fun `miss summary includes fallback when one exists and says no finish otherwise`() {
        val oneTwentyOne = engine.lookup(121)
        assertEquals("101 left → T17 Bull", wearMissSummary(oneTwentyOne.missRoutes[0]))
        assertEquals("46 left · no finish", wearMissSummary(oneTwentyOne.missRoutes[1]))

        val oneSeventy = engine.lookup(170)
        assertEquals("150 left · no finish", wearMissSummary(oneSeventy.missRoutes[0]))
    }

    @Test
    fun `stepping clamps to the supported display range`() {
        assertEquals(122, wearStep(121, 1))
        assertEquals(120, wearStep(121, -1))
        assertEquals(0, wearStep(0, -1))
        assertEquals(999, wearStep(999, 1))
    }
}

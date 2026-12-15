package inflation.ecology

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A leader's standing: levelled as far as people can leave, passed down by unevenness, and the graves that show it (Standing.kt). */
class StandingTest {
    private fun leveller() = Band(0).also { it.traditions[Tradition.LEVELLING] = true }

    @Test fun levellingCutsMobileBandsMoreThanTiedOnes() {
        val free = leveller().also { it.lead = 2f }
        val tied = leveller().also { it.lead = 2f; it.atHome = true; it.homeTime = 0.9f }
        levelYear(free, 0f, 1f); levelYear(tied, 180f, 1f)
        assertTrue(free.lead < tied.lead, "a band free to leave is levelled more: ${free.lead} vs ${tied.lead}")
        assertTrue(free.lead >= LEAD_FLOOR, "never below the floor")
        assertEquals(2f - free.lead, free.leadLevelled, 1e-6f)
    }

    @Test fun withoutTheCustomNothingIsLevelled() {
        val b = Band(0).also { it.lead = 2f; it.traditions[Tradition.LEVELLING] = false }
        levelYear(b, 0f, 1f)
        assertEquals(2f, b.lead)
    }

    @Test fun standingPassesDownByUnevenness() {
        val even = Band(0).also { it.lead = 2f; it.unevenness = 0.05f }
        val uneven = Band(0).also { it.lead = 2f; it.unevenness = 0.3f }
        leaderMayDie(even, 5, 5, Random(1)); leaderMayDie(uneven, 5, 5, Random(1))
        assertEquals(0.1f, even.lead, 1e-6f); assertEquals(0, even.leadHeirs)
        assertEquals(0.6f, uneven.lead, 1e-6f); assertEquals(1, uneven.leadHeirs); assertEquals(1, uneven.leadPassed)
        assertEquals(2f, uneven.leaderDied)
    }

    @Test fun childrenAreBuriedRichOnlyAsHeirs() {
        val plain = Band(0).also { it.ornaments = 100f }
        assertEquals(GRAVE_GOODS * 100f, graveGoodsOf(plain, 1, 2), 1e-4f)
        assertEquals(0, plain.gravesWithGoods[Grave.CHILD.ordinal]); assertEquals(2, plain.graves[Grave.CHILD.ordinal])
        val ranked = Band(0).also { it.ornaments = 100f; it.leadHeirs = HEIR_GRAVES; it.leaderDied = 1f }
        // (The leader's grave is the one grown death: twice the share at standing 1; and two heirs' graves.)
        assertEquals(GRAVE_GOODS * 100f * 4f, graveGoodsOf(ranked, 1, 2), 1e-4f)
        assertEquals(1, ranked.graves[Grave.LEADER.ordinal]); assertEquals(2, ranked.gravesWithGoods[Grave.CHILD.ordinal])
        assertEquals(0f, ranked.leaderDied)
    }
}

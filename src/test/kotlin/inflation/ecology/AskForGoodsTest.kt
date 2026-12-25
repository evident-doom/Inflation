package inflation.ecology

import inflation.world.World
import inflation.world.WorldConfig
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Asking for goods ([askForGoods]): a band short of a traded good is given some by a band it has met nearby that can spare
 * it, its carriers walk for it, and goods only move between bands, none made or lost.
 */
class AskForGoodsTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `a band short of goods is given some, walks for them, and no goods are made or lost`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        sim.step()
        val gs = sim.groups; val w = sim.weather
        val (g, o) = gs.nearBands(w, ASK_REACH_KM)
        val gb = g.band!!; val ob = o.band!!
        for (m in TRADED) { gb.goods[m] = 0f; ob.goods[m] = 50f * YEAR_NEED[m] * max(1, o.adults) }
        gb.lastMet[o.id] = 0
        fun totals() = TRADED.map { m -> gs.groups.liveBands().sumOf { it.band!!.goods[m].toDouble() } }
        val before = totals(); val walked = gb.walkOwed
        gs.askForGoods(w)
        val after = totals()
        for ((j, m) in TRADED.withIndex())
            assertTrue(abs(before[j] - after[j]) <= 1e-4 * max(1.0, before[j]), "$m: %.3f kg before, %.3f after".format(before[j], after[j]))
        assertTrue(TRADED.any { gb.goods[it] > 0f }, "the band short of goods was given none")
        assertTrue(gb.walkOwed > walked, "its carriers did not walk")
    }
}

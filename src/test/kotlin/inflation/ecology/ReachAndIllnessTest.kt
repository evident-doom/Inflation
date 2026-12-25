package inflation.ecology

import inflation.world.World
import inflation.world.WorldConfig
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The ground's reach ([reachOf]) and the sickness a band foresees ([illnessAhead]): a shared search answers as its own
 * would, and the foreseen deaths go with the step's days, the same a day at any step length.
 */
class ReachAndIllnessTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `a search of the ground answers the same within a reach however far it went`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        sim.step()
        val gs = sim.groups
        val g = gs.groups.first { it.alive && it.band != null }
        val from = gs.hw.placeHex[g.place]; val band = gs.hw.placeHeight[g.place.i]
        gs.planner.reachCache.clear()
        val near = gs.reachOf(g.species, band, from, 40f, sim.weather)
        gs.planner.reachCache.clear()
        val far = gs.reachOf(g.species, band, from, 120f, sim.weather)
        assertTrue(far.hexes.size >= near.hexes.size)
        val cut = far.within(40f)
        assertContentEquals(near.hexes.a, cut.hexes.a, "the hexes within 40 km")
        assertContentEquals(near.dist, cut.dist, "their km of easy going")
        assertContentEquals(near.via.a, cut.via.a, "the ways to them")
    }

    @Test
    fun `foreseen sickness deaths go with the step's days, not their square`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        sim.step()
        val gs = sim.groups
        val g = gs.groups.first { it.alive && it.band != null }
        val b = g.band!!
        for (d in Illness.entries) { b.sick[d] = 0f; b.immune[d] = 0f }
        val tick = sim.clock.tickDays
        fun ahead(days: Int): Float {
            sim.clock.days = days
            try { return gs.illnessAhead(b, g.place, 20f, 2f, 10, 1f, false) } finally { sim.clock.days = tick }
        }
        val one = ahead(tick); val six = ahead(6 * tick)
        assertTrue(one > 0f, "a crowded camp foresees some sickness")
        assertEquals(6f, six / one, 1e-3f)
    }
}

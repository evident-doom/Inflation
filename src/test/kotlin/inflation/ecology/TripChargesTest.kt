package inflation.ecology

import inflation.world.Hex
import inflation.world.World
import inflation.world.WorldConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Every going by the ground is charged and leaves a path (Movement.kt: "none is free, and none leaves no path"): a [trip]
 * wears each border of its way and puts its walk where [WalkPaid] says, and [walkOver] does the same for a band going whole.
 */
class TripChargesTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    /** A hex two borders or more from band [g]'s by the ground, and its way. */
    private fun HexGroups.somewhereAway(g: HexGroup, sim: HexSim): Pair<Hex, Way> {
        val from = hw.placeHex[g.place]
        for (d in 0 until 6) {
            val a = hex.neighbour(from, d); if (a.none) continue
            for (e in 0 until 6) {
                val b = hex.neighbour(a, e); if (b.none || b == from) continue
                val way = findWay(g, from, b, sim.weather) ?: continue
                if (way.hexes.size >= 3) return b to way
            }
        }
        error("no hex two borders away by land")
    }

    private fun HexGroups.wornAlong(way: Way): Float {
        var sum = 0f
        for (i in 0 until way.hexes.size - 1) {
            val a = way.hexes[i]; val b = way.hexes[i + 1]
            val d = (0 until 6).first { hex.neighbour(a, it) == b }
            sum += wear.paths[hex.edge(a, d)] + wear.paths[hex.edge(b, (d + 3) % 6)]
        }
        return sum
    }

    @Test
    fun `a trip wears its way and charges its walk as it is paid`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        sim.step()
        val gs = sim.groups
        val g = gs.groups.first { it.alive && it.band != null }
        val b = g.band!!
        val (to, way) = gs.somewhereAway(g, sim)
        for (paid in WalkPaid.entries) {
            val worn = gs.wornAlong(way); val next = b.walkOwed; val spare = b.visitOwed
            val km = gs.trip(g, to, sim.weather, 3f, paid)
            assertNotNull(km, "$paid: a way there")
            assertTrue(km > 0f, "$paid: some km of easy going")
            assertTrue(gs.wornAlong(way) > worn, "$paid: the way wears")
            val dNext = b.walkOwed - next; val dSpare = b.visitOwed - spare
            when (paid) {
                WalkPaid.NEXT_STEP -> { assertTrue(dNext > 0f, "charged to the next step"); assertEquals(0f, dSpare) }
                WalkPaid.SPARE_TIME -> { assertTrue(dSpare > 0f, "charged to spare time"); assertEquals(0f, dNext) }
                WalkPaid.BY_CALLER -> { assertEquals(0f, dNext); assertEquals(0f, dSpare) }
            }
        }
    }

    @Test
    fun `a band going whole wears its way and owes its walk`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        sim.step()
        val gs = sim.groups
        val g = gs.groups.first { it.alive && it.band != null && it.adults > 0 }
        val b = g.band!!
        val (to, way) = gs.somewhereAway(g, sim)
        val worn = gs.wornAlong(way); val owed = b.walkOwed
        val went = gs.walkOver(g, to, sim.weather)
        assertNotNull(went)
        assertTrue(gs.wornAlong(way) > worn, "the way wears")
        assertTrue(b.walkOwed > owed, "its grown owe the walk")
    }
}

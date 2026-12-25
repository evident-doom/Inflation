package inflation.ecology

import inflation.world.World
import inflation.world.WorldConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Bands' spread over their ground ([flowSpreads]): each band's time is shared out over its home and the hexes beside it in
 * full, never on the sea or on hexes with no ground, and some bands do spend time beside their home.
 */
class SpreadTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `a band's time is shared over its ground in full and never at sea`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        repeat(8) { sim.step() }
        val gs = sim.groups
        var checked = 0; var spread = 0
        gs.groups.forEachLiveBand { g, b ->
            val h = gs.hw.placeHex[g.place]
            if (b.spreadHex != h.i) return@forEachLiveBand
            checked++
            var sum = 0f
            for (x in b.spread.a) { assertTrue(x >= -1e-6f, "band #${g.id}: a share of its time below 0"); sum += x }
            assertEquals(1f, sum, 1e-3f, "band #${g.id}: its time over its ground")
            for (d in 0 until 6) {
                val q = gs.hex.neighbour(h, d)
                if (q.none || gs.hw.placesOf(q).isEmpty()) assertEquals(0f, b.spread[d], "band #${g.id}: time where there is no ground")
            }
            assertTrue(b.homeTime in 0f..1f)
            if (b.spread.home < 0.99f) spread++
        }
        assertTrue(checked > 0, "no band holds its home")
        assertTrue(spread > 0, "no band spends any time beside its home")
    }
}

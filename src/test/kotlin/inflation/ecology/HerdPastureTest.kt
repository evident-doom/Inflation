package inflation.ecology

import inflation.world.Place
import inflation.world.World
import inflation.world.WorldConfig
import inflation.world.get
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Where a band's herd is kept and grazes ([placeHerd]): kept at camp or at an upland pasture, grazing by day where there is
 * at least as much forage as where it is kept; driven from elsewhere by its herders, who owe the walk.
 */
class HerdPastureTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `a herd is kept at camp or up in the hills, grazes the best near it, and its herders walk for a drive`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        sim.step()
        val gs = sim.groups; val w = sim.weather
        val g = gs.groups.liveBands().first { it.adults > 0 }
        val b = g.band!!
        b.herds.herd[0] = 10f
        val camp = g.place; val home = gs.hw.placeHex[camp]
        val from = (0 until 6).map { gs.hex.neighbour(home, it) }
            .firstOrNull { q -> !q.none && !gs.hw.placesOf(q).isEmpty() && gs.findWay(g, q, home, w) != null }
            ?: error("no hex beside band #${g.id}'s camp with a way home")
        var first = -1; for (qi in gs.hw.placesOf(from)) { first = qi; break }
        b.herds.at = Place(first)
        val walked = b.walkOwed
        gs.placeHerd(g, b, w.date, w)
        val at = b.herds.at
        assertTrue(at == camp || gs.hw.placeElevationM[at.i] >= gs.hw.placeElevationM[camp.i] + UPLAND_M, "kept neither at camp nor up in the hills")
        if (gs.hw.placeHex[at] != from) assertTrue(b.walkOwed > walked, "driven from the next hex and no one walked")
        val graze = b.herds.grazeAt
        assertTrue(!graze.none, "grazes nowhere")
        assertTrue(gs.pastureForage(graze) >= gs.pastureForage(at), "grazes where there is less forage than where it is kept")
    }
}

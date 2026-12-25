package inflation.ecology

import inflation.world.World
import inflation.world.WorldConfig
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A fresh world's people come once its land's year is known ([HexGroups.peopleDue]), and once only. */
class PeopleComeTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `a fresh world runs a year without people, then they come once`() {
        val sim = HexSim(World.generate(cfg))
        assertTrue(sim.groups.groups.isEmpty(), "no bands before the land's year is known")
        var steps = 0
        while (sim.groups.peopleDue && steps < 2 * sim.stepsPerYear) { sim.step(); steps++ }
        assertFalse(sim.groups.peopleDue, "people came within two years")
        assertTrue(steps >= sim.stepsPerYear - 1, "not before about a year: $steps steps")
        assertTrue(sim.fauna.food.mastMade.sum() + sim.fauna.food.seedMade.sum() > 0f, "the land had made mast or seed when they came")
        val first = sim.groups.groups.size
        assertTrue(first > 0, "bands placed")
        repeat(4) { sim.step() }
        assertTrue(sim.groups.groups.size < 2 * first, "placed once: $first, then ${sim.groups.groups.size}")
    }
}

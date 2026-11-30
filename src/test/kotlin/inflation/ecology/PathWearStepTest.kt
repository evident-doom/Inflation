package inflation.ecology

import inflation.world.World
import inflation.world.WorldConfig
import kotlin.test.Test
import kotlin.test.assertEquals

/** Paths grow back over a step of two weeks as over two steps of a week ([PathWear.week], [overWeeks]). */
class PathWearStepTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `a fortnight's regrowth is two weeks' regrowth`() {
        val sim = HexSim(World.generate(cfg))
        val once = PathWear(sim.hex); val twice = PathWear(sim.hex)
        once.paths.fill(0.5f); twice.paths.fill(0.5f)
        once.week(emptyList(), sim.hw, sim.land, 14)
        repeat(2) { twice.week(emptyList(), sim.hw, sim.land, 7) }
        for (i in once.paths.indices) assertEquals(twice.paths[i], once.paths[i], 1e-5f, "border $i")
    }
}

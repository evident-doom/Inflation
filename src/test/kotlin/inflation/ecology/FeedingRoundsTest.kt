package inflation.ecology

import inflation.world.Place
import inflation.world.World
import inflation.world.WorldConfig
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A place's food is shared in two rounds ([eatPlants]): each patch among those whose ground it is, then what each kind still
 * lacks from what is left of them all. The second round has only the time the first left it, so no kind eats more of its
 * plants in the week than its own limits let it ([HexFauna.Grazing.capacity]): its cropping, its gut and its rooting.
 */
class FeedingRoundsTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `no kind eats beyond its own limits over the two rounds`() {
        val sim = HexSim(World.generate(cfg))
        repeat(8) { sim.step() }
        val f = sim.fauna
        val z = HexFauna.Grazing(f.kinds.size)
        var held = 0; var fed = 0
        for (i in 0 until f.n) {
            val p = Place(i)
            z.clear()
            val grass = HexFauna.REACH * sim.land.palatable[i] * sim.land.plants.herb[i]
            f.eatPlants(p, sim.weather, grass, sim.land.plants.browse(p), z)
            for (k in f.kinds.indices) {
                if (!(z.need[k] > 0f)) continue
                fed++
                assertTrue(z.got[k] <= z.capacity[k] * 1.01f + 1e-5f,
                    "place $i, ${f.kinds[k].name}: got %.4f of its need over the two rounds, its limits allow %.4f".format(z.got[k], z.capacity[k]))
                if (z.capacity[k] < 0.999f && z.got[k] > 0.5f * z.capacity[k]) held++
            }
        }
        assertTrue(fed > 0, "no kind fed anywhere")
        assertTrue(held > 0, "no kind was held by its own limits anywhere: the test shows nothing")
    }
}

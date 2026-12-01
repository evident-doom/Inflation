package inflation.ecology

import inflation.Tuning
import inflation.world.Place
import inflation.world.World
import inflation.world.WorldConfig
import inflation.world.get
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A place's food split into patches ([splitPatches]) is all of it, no more and no less, and each kind's feeding is shared
 * out over the patches in full; only the tall ([TALL_KG]) reach the high browse.
 */
class SplitPatchesTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    private fun near(a: Float, b: Float) = abs(a - b) <= 1e-4f * max(1f, max(abs(a), abs(b)))

    @Test
    fun `the patches hold the place's food and each kind's feeding in full`() {
        val settings = mapOf("t.patches" to "1")
        val sim = HexSim(World.generate(cfg), tuning = Tuning(read = { settings[it] }))
        sim.step()
        val f = sim.fauna
        val z = HexFauna.Grazing(f.kinds.size)
        val grass = 0.3f; val browse = 0.2f
        var withShoots = 0
        for (i in 0 until f.n) {
            val p = Place(i)
            assertEquals(Patch.entries, f.splitPatches(p, grass, browse, z))
            assertTrue(near(grass, z.patchG.sum()), "place $i: grass %.5f in the patches of %.5f".format(z.patchG.sum(), grass))
            val b = z.patchB.sum()
            assertTrue(near(browse, b) || b == 0f, "place $i: browse %.5f in the patches of %.5f".format(b, browse))
            if (b > 0f) withShoots++
            assertTrue(near(f.food.fruit[p], z.patchF.sum()), "place $i: fruit")
            assertTrue(near(f.food.mast[p], z.patchM.sum()), "place $i: mast")
            assertTrue(near(f.food.diggable(p), z.patchR.sum()), "place $i: roots")
            for (k in f.kinds.indices) {
                var w = 0f
                for (q in Patch.entries) { assertTrue(z.weight(k, q) >= 0f); w += z.weight(k, q) }
                assertTrue(near(1f, w), "place $i, ${f.kinds[k].name}: its feeding over the patches sums to $w")
                if (f.kinds[k].massKg < TALL_KG) assertEquals(0f, z.weight(k, Patch.CANOPY), "${f.kinds[k].name} reaches the high browse")
            }
        }
        assertTrue(withShoots > 0, "no place has shoots to browse")
    }

    @Test
    fun `without patches the place is one patch`() {
        val sim = HexSim(World.generate(cfg))
        val f = sim.fauna
        val z = HexFauna.Grazing(f.kinds.size)
        assertEquals(WHOLE_PLACE, f.splitPatches(Place(0), 0.3f, 0.2f, z))
        assertEquals(0.3f, z.patchG[Patch.OPEN]); assertEquals(0.2f, z.patchB[Patch.OPEN])
        for (k in f.kinds.indices) assertEquals(1f, z.weight(k, Patch.OPEN))
    }
}

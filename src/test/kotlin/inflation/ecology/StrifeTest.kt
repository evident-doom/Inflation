package inflation.ecology

import inflation.world.World
import inflation.world.WorldConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Strife ([strife]): none while the holders hold all, then by the floaters to a holder ([inflation.Tuning.floaterDeaths]). */
class StrifeTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `floaters fight, holders alone do not`() {
        val f = HexSim(World.generate(cfg)).fauna
        val y = f.years
        assertEquals(0f, f.strife(0.8f, 1f))
        assertEquals(0f, f.strife(1f, 1f))
        // (A fifth more than the holders: the kind loses a fifth of t.floaterDeaths a year.)
        assertEquals(0.2f * f.tuning.floaterDeaths * y, f.strife(1.2f, 1f), 1e-6f)
        // (Twice as many floaters to a holder, twice the deaths: contests go with how hard floaters press.)
        assertTrue(f.strife(1.4f, 1f) > 1.9f * f.strife(1.2f, 1f))
        // (No holders, no ground to fight over.)
        assertEquals(0f, f.strife(1f, 0f))
    }
}

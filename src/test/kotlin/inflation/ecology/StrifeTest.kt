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

    @Test
    fun `territories follow the field lines`() {
        // (Fuller: 3.5 wolves to the 1000 km² with next to no game, 3.3 more for each deer-equivalent a km².)
        assertEquals(0.0035f, Territories.FULLER_WOLVES.holdersKm2(0f), 1e-7f)
        assertEquals((3.5f + 3.3f * 10f) / 1000f, Territories.FULLER_WOLVES.holdersKm2(10f * Territories.DEER_EQUIVALENT_KG), 1e-6f)
        // (Herfindal: twice the prey, 2^0.78 the lynx.)
        val l = Territories.HERFINDAL_LYNX
        assertEquals(l.atRef, l.holdersKm2(l.refPreyKgKm2), 1e-7f)
        assertEquals(l.atRef * Math.pow(2.0, 0.78).toFloat(), l.holdersKm2(2f * l.refPreyKgKm2), 1e-6f)
    }

    @Test
    fun `a hunter holds as much ground as yields its need`() {
        val f = HexSim(World.generate(cfg)).fauna
        val p = inflation.world.Place(0)
        val k = f.kinds.indices.first { f.kinds[it].carnivore }
        f.reckonShared()
        val ym = f.yieldMean!![k]
        ym[p.i] = 1000f
        val need = f.kinds[k].dailyIntakeKg * HexFauna.DAYS_A_YEAR
        assertEquals(f.tuning.securedShare * 1000f / need, f.holdersAt(k, p), 1e-6f)
        // (Twice the yield, twice the holders.)
        ym[p.i] = 2000f
        assertEquals(2f * f.tuning.securedShare * 1000f / need, f.holdersAt(k, p), 1e-6f)
    }

    @Test
    fun `a hungry herd yields its hunters more`() {
        val f = HexSim(World.generate(cfg)).fauna
        val sec = f.tuning.securedShare
        // (Fed in full: the secured share of its yield, as before.)
        assertEquals(1f, f.hungryYield(1f), 1e-6f)
        // (Fed half: half its yield is the weak that die anyway, secured whole.)
        assertEquals((sec + (1f - sec) * 0.5f) / sec, f.hungryYield(0.5f), 1e-5f)
        // (Starving: all of it.)
        assertEquals(1f / sec, f.hungryYield(0f), 1e-5f)
    }

    @Test
    fun `a plant-eater that holds ground keeps twice its usual numbers`() {
        val f = HexSim(World.generate(cfg)).fauna
        val p = inflation.world.Place(0)
        val k = f.kinds.indices.firstOrNull { f.kinds[it].holdsGround && !f.kinds[it].carnivore } ?: return
        assertEquals(HexFauna.PLANT_HOLDERS_TIMES_USUAL * f.usualAt(k, p), f.holdersAt(k, p), 1e-7f)
    }
}

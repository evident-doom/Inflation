package inflation.ecology

import inflation.world.World
import inflation.world.WorldConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Ceremonial work ([ceremonialWork]) on holy ground: a band at home sets its spare stone in a monument, as many days as it
 * wishes and has stone for; the place grows holier and the band better known by the days; what it wished and could not
 * give is returned. With no stone to spare it builds nothing.
 */
class CeremonyTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `a band on holy ground builds a monument of its spare stone, by the days`() {
        val sim = HexSim(World.generate(cfg)).withPeople()
        sim.step()
        val gs = sim.groups
        val g = gs.groups.liveBands().first { it.adults > 0 }
        val b = g.band!!
        val h = gs.hw.placeHex[g.place]
        b.atHome = true; b.houseHex = h; g.fed = 1f
        gs.land.sanctity[g.place.i] += 2f * MONUMENT_HOLY
        val people = g.adults.toFloat()
        fun monument() = gs.bands.built.filter { it.kind == Built.MONUMENT && it.hex == h }.sumOf { it.size.toDouble() }.toFloat()

        val built = monument()

        // No stone to spare: nothing built, nothing wished for.
        b.goods[Material.STONE] = 0f
        assertEquals(0f, gs.ceremonialWork(g, b, h, people, BandTime(100f)))
        assertEquals(built, monument())

        b.goods[Material.STONE] = 1e6f
        val stone = b.goods[Material.STONE]; val holy = gs.land.sanctity[g.place.i]; val renown = b.renown
        val short = gs.ceremonialWork(g, b, h, people, BandTime(100f))
        val days = (stone - b.goods[Material.STONE]) / MONUMENT_STONE
        val wish = MONUMENT_WISH * people * gs.ticks
        assertTrue(days > 0f, "no monument work")
        assertTrue(days <= wish * (1f + 1e-4f), "%.2f days, more than the %.2f it wished".format(days, wish))
        assertEquals(built + days, monument(), 1e-3f * (built + days), "the monument grows by the days")
        assertEquals(holy + days * MONUMENT_SANCTITY, gs.land.sanctity[g.place.i], 1e-3f * holy, "the place grows holier by the days")
        assertEquals(renown + days * CEREMONY_RENOWN, b.renown, 1e-3f * (1f + b.renown))
        assertEquals(wish - days, short, 1e-3f * wish, "what it wished and could not give")
    }
}

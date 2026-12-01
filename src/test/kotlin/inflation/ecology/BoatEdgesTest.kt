package inflation.ecology

import inflation.world.Hex
import inflation.world.LeastEffort
import inflation.world.World
import inflation.world.WorldConfig
import inflation.world.get
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The ways by water a boat opens ([boatEdges]): more skill never takes a way away or makes one dearer, and open water is
 * crossed only where it is no wider than the skill allows ([BOAT_GAP_KM]).
 */
class BoatEdgesTest {
    private val cfg = WorldConfig(seed = 5, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `more skill reaches as much for no more effort, and crosses no wider water than it can`() {
        val sim = HexSim(World.generate(cfg))
        sim.step()
        val gs = sim.groups; val hex = gs.hex
        val travel = Catalogue.travel(Catalogue.HUMAN).ordinal
        // (The land's going closed everywhere, so every crossing by boat is offered.)
        val effort = FloatArray(hex.ground[travel].size) { Float.POSITIVE_INFINITY }
        var byWater = 0
        for (h in hex.all) {
            if (hex.heart[h] < 0) continue
            var before: Map<Hex, Float> = emptyMap()
            for (craft in 1..CRAFT_LEVELS) {
                val le = LeastEffort(hex.size); le.start(h)
                gs.boatEdges(le, h, 0f, craft, travel, effort, sim.weather, Float.MAX_VALUE)
                val now = HashMap<Hex, Float>()
                for (q in le.reached.toHexArray()) if (q != h) now[q] = le.dist(q)
                for ((q, km) in before) {
                    val k = now[q]
                    assertTrue(k != null && k <= km + 1e-3f, "hex ${h.i} to ${q.i}: reached at %.2f with skill ${craft - 1}, %s with $craft".format(km, k))
                }
                val links = gs.seaLinks[h]; val gaps = gs.seaGaps[h]
                for (i in links.indices) {
                    val q = links[i]
                    if (q !in now || (0 until 6).any { hex.neighbour(h, it) == q } || q == gs.land.hydro.down[h] || q in gs.upstream[h]) continue
                    assertTrue(gaps[i] <= BOAT_GAP_KM * craft / CRAFT_LEVELS + 1e-3f,
                        "hex ${h.i} to ${q.i}: %.1f km of open water crossed with skill $craft".format(gaps[i]))
                }
                before = now
            }
            if (before.isNotEmpty()) byWater++
        }
        assertTrue(byWater > 0, "no hex has any way by water")
    }
}

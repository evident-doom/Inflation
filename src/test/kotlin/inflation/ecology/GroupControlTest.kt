package inflation.ecology

import inflation.world.get
import inflation.world.set

import inflation.world.World
import inflation.world.WorldConfig
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertTrue

class GroupControlTest {
    // (Without plateaus: on this small map one turns the first band's ground into a spot with no choice of moves.)
    private val cfg = WorldConfig(seed = 3, widthKm = 300, heightKm = 300, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0, plateauKm = 0.0)
    private val world by lazy { World.generate(cfg) }

    private fun state(sim: HexSim): ByteArray {
        val f = File.createTempFile("hexsim", ".hexs")
        try { HexSnapshot.save(sim, f); return GZIPInputStream(f.inputStream()).use { it.readBytes() } } finally { f.delete() }
    }

    /** A control that always takes the model's choices, and counts what it was asked. */
    private class ModelsWay : GroupControl {
        var moves = 0; var ways = 0
        override fun move(d: MoveDecision): Int { moves++; return d.model }
        override fun ways(g: HexGroup, out: FloatArray) { ways++ }
    }

    @Test
    fun `following under a control that takes the model's choices changes nothing`() {
        val steps = 30
        fun run(control: GroupControl?): ByteArray {
            // (A band: it holds its hex, so the control is asked its ways only.)
            val sim = HexSim(world).withPeople()
            val band = sim.groups.groups.first { it.band != null }
            sim.groups.watched = band.id; sim.groups.control = control
            repeat(steps) { sim.step() }
            return state(sim)
        }
        val ctl = ModelsWay()
        val a = run(null); val b = run(ctl)
        assertTrue(ctl.ways > 0, "the control was asked (${ctl.ways} ways)")
        val diff = (0 until minOf(a.size, b.size)).firstOrNull { a[it] != b[it] } ?: if (a.size == b.size) -1 else minOf(a.size, b.size)
        assertTrue(diff < 0, "the run differs from byte $diff of ${a.size}")
    }

    @Test
    fun `the player's pinned ways are what the band does`() {
        val sim = HexSim(world).withPeople()
        val band = sim.groups.groups.first { it.band != null }
        sim.groups.watched = band.id
        var asked = 0
        sim.groups.control = object : GroupControl {
            override fun move(d: MoveDecision): Int = d.model
            // Twice the hand-written store aim.
            override fun ways(g: HexGroup, out: FloatArray) { asked++; out[FOOD_TYPES] = 10f }
        }
        sim.step()
        assertTrue(asked > 0, "its ways were asked")
        assertTrue(band.band!!.storeAim > 1.9f * STORE_AIM_DAYS, "store aim ${band.band!!.storeAim}")
    }
}

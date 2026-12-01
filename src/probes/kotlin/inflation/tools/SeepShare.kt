package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.HexHydrology
import inflation.world.Place
import inflation.world.Height

/**
 * How the seeps ([HexHydrology.seepShare]) lie over the land: by area, for the low and the high places, the mean distance
 * to a creek ([inflation.world.HexDrinkingWater.streamKm]) and the seep share, by tenths of the land, and the wet ground
 * ([inflation.world.HexPlants.wetGround]) besides. Says whether the seeps follow the creeks, wet hill country against
 * dry plain and high ground.
 *
 * Usage: seep-share (--world NAME | --load FILE | --seed N ...)
 */
fun main(args: Array<String>) {
    val sim = FaunaCheckOptions.parse((args.toList() + listOf("--years", "0")).toTypedArray()).start()
    val land = sim.land; val n = land.n; val hw = land.hw
    for (band in Height.entries) {
        val ps = (0 until n).filter { hw.placeHeight[it] == band }; if (ps.isEmpty()) continue
        val area = ps.sumOf { land.areaKm2[it].toDouble() }
        fun tenths(f: (Int) -> Float): String {
            val s = ps.sortedBy(f); var acc = 0.0; var next = 0.1; val out = StringBuilder()
            for (p in s) { acc += land.areaKm2[p]; while (acc >= next * area && next < 1.0) { out.append("%.3g ".format(f(p))); next += 0.1 } }
            return out.toString()
        }
        val mean = { f: (Int) -> Float -> ps.sumOf { (f(it) * land.areaKm2[it]).toDouble() } / area }
        println("${if (band == Height.LOW) "low" else "high"} places: ${ps.size}, %.0f km²".format(area))
        println("  creek km, tenths of the land: " + tenths { land.drink.streamKm[it] })
        println("  seep share, tenths:           " + tenths { land.hydro.seepShare[it] } + "| mean %.3f (was %.3f)".format(mean { land.hydro.seepShare[it] }, HexHydrology.SEEP_SHARE))
        println("  wet ground, tenths:           " + tenths { land.plants.wetGround(Place(it)) } + "| mean %.3f".format(mean { land.plants.wetGround(Place(it)) }))
    }
}

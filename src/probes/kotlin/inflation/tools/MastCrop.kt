package inflation.tools

import inflation.ecology.fruitSet
import inflation.ecology.HexFood
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.MastTrees
import inflation.world.Place
import kotlin.math.min

/** What makes the trees' mast crop, by kind of country: each factor, land-weighted, over one year. */
fun main(args: Array<String>) {
    val sim = FaunaCheckOptions.parse((args.toList() + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val food = sim.fauna.food; val small = sim.fauna.small; val n = land.n
    val world = land.hw.world
    val share = DoubleArray(n)
    for (p in 0 until n) { val cells = land.hw.placeCells[p]; for (i in cells) share[p] += ((HexFood.foodTreesOf(world.climate, i)?.second ?: 0f) / cells.size).toDouble() }
    val days = sim.clock.days
    val window = DoubleArray(n); val setSum = DoubleArray(n); val treeSum = DoubleArray(n); val crop = DoubleArray(n)
    var counted = 0; var seen = 0
    val years = 12
    val wetSum = DoubleArray(n); val cropSum = DoubleArray(MastTrees.entries.size); var steps = 0
    repeat(years * sim.stepsPerYear + sim.stepsPerYear / 2) {
        sim.step()
        if (food.fruitYears > seen) { seen = food.fruitYears; if (seen > 1) { counted++; for (p in 0 until n) crop[p] += food.treeFruitLastYear[p].toDouble() } }
        steps++; for (t in MastTrees.entries) cropSum[t.ordinal] += sim.weather.mastCrop[t].toDouble()
        for (p in 0 until n) {
            val season = land.plants.gdd[p] / land.plants.annualGdd[p].coerceAtLeast(1f)
            if (season in HexFood.FRUIT_FROM..HexFood.FRUIT_TO) { window[p] += days.toDouble(); wetSum[p] += (days * min(1f, land.plants.moisture[p] / 0.5f)).toDouble(); setSum[p] += (days * small.fruitSet(Place(p))).toDouble(); treeSum[p] += (days * land.plants.tree[p]).toDouble() }
        }
    }
    for (p in 0 until n) { crop[p] /= counted.toDouble(); window[p] /= years + 0.5; setSum[p] /= years + 0.5; treeSum[p] /= years + 0.5 }
    println("crop averaged over $counted whole years; mean mast crop factor over the run: " + MastTrees.entries.joinToString { "${it.name} %.2f".format(cropSum[it.ordinal] / steps) })
    for (p in 0 until n) wetSum[p] /= (years + 0.5)
    println("mast-crop: by country now; land-weighted means over places; " )
    println("country | land % | tree kg/m2 | bearing share | ripening days | pollination set | moisture factor | tree crop g/m2 (before nut share) | same at full set and moisture | mast reaching the ground g/m2 | share of land with tree < 0.5 kg/m2")
    val total = (0 until n).sumOf { land.areaKm2[it].toDouble() }
    for (b in Biome.entries) {
        val ps = (0 until n).filter { land.country.kind[it] == b.ordinal }; if (ps.isEmpty()) continue
        val a = ps.sumOf { land.areaKm2[it].toDouble() }; if (a < 0.02 * total) continue
        fun mean(f: (Int) -> Double) = ps.sumOf { f(it) * land.areaKm2[it] } / a
        val wet = { p: Int -> min(1f, land.plants.moisture[p] / 0.5f).toDouble() }
        val tree = mean { if (window[it] > 0) treeSum[it] / window[it] else land.plants.tree[it].toDouble() }
        val set = mean { if (window[it] > 0) setSum[it] / window[it] else 0.0 }
        println("%s | %.0f | %.2f | %.2f | %.0f | %.2f | %.2f | %.2f | %.2f | %.2f | %.2f".format(b.label, 100 * a / total, tree, mean { share[it] }, mean { window[it] }, set, mean { if (window[it] > 0) wetSum[it] / window[it] else wet(it) }, 1000 * mean { crop[it] },
            1000 * mean { HexFood.FRUIT_SHARE * HexFood.TREE_BEARING * share[it] * (if (window[it] > 0) treeSum[it] / window[it] else 0.0) * window[it] / HexFood.FRUIT_DAYS }, 1000 * mean { food.mastMade[it].toDouble() }, mean { if (land.plants.tree[it] < 0.5f) 1.0 else 0.0 }))
    }
}

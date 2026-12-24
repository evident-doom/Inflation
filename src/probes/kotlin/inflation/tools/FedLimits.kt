package inflation.tools

import inflation.ecology.cropBrowse
import inflation.ecology.cropGrass
import inflation.ecology.grassUnderSnow
import inflation.ecology.gutFill
import inflation.ecology.reachOf
import inflation.ecology.selected
import inflation.ecology.usualAt
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * What holds each plant-eater's feeding where it stands, over the last year, heads-weighted, by season (local months:
 * spring 3-5, summer 6-8, autumn 9-11, winter 12-2) and by how crowded it stands (heads / [inflation.ecology.HexFauna.usualAt]):
 * how fed by food ([inflation.ecology.HexFauna.fedByFood], before reserves), the forage's worth as it picks it
 * ([inflation.world.HexPlants.nourishment], [selected]), its gut fill on that ([gutFill]), the share of its want of grass and of browse it can crop
 * as they stand ([cropGrass], [cropBrowse]), its reach ([reachOf]), the grass under snow it gets at ([grassUnderSnow]),
 * and the share of each of the place's foods the eaters left that week ([inflation.ecology.HexFauna.spareGrass] and its kin
 * against what stood before they fed: grass in reach, browse in reach, fruit, fallen mast, roots to dig): near 0 where
 * they ate it all (food short among them, so its sharers press on it), near 1 where they left nearly all (each held by
 * its own cropping and the forage's worth, whatever their numbers). For telling whether food tightens with numbers,
 * and whether the kinds that share a food compete for it.
 *
 * Usage: fed-limits (--world NAME | --load FILE | --seed N ...) [--years N] [--kinds a,b,...]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val names = opt("--kinds")?.split(",")?.map { it.trim() } ?: listOf("wild boar", "roe deer", "deer", "elk", "aurochs", "wild horse", "gazelle", "onager", "dromedary", "mouflon", "wild goat", "ostrich")
    val rest = args.toMutableList().also { i -> for (o in listOf("--years", "--kinds")) { val j = i.indexOf(o); if (j >= 0) { i.removeAt(j); i.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n
    val ks = names.mapNotNull { nm -> fauna.kinds.indexOfFirst { it.name == nm }.takeIf { it >= 0 } }
    val bins = floatArrayOf(0.5f, 1.5f, 3f, Float.POSITIVE_INFINITY)
    val binNames = listOf("<0.5x", "0.5-1.5x", "1.5-3x", ">3x")
    val seasons = listOf("spring", "summer", "autumn", "winter")
    // [kind][season][bin][0 heads, 1 fed, 2 q, 3 fill, 4 cropG, 5 cropB, 6 reach, 7 under snow, 8..13 grass, browse, fruit, mast, roots, fallen seed left, 14 fallen seed g/m²]
    val acc = Array(ks.size) { Array(4) { Array(bins.size) { DoubleArray(15) } } }
    // (Each place's foods before the week's feeding: grass in reach, browse in reach, fruit, mast, roots to dig.)
    val before = Array(6) { FloatArray(n) }
    val perYear = sim.stepsPerYear; val total = years * perYear
    for (step in 0 until total) {
        val counted = step >= total - perYear
        if (counted) for (p in 0 until n) { val pl = Place(p)
            before[0][p] = land.palatable[p] * land.plants.herb[p]; before[1][p] = land.plants.browse(pl)
            before[2][p] = fauna.food.fruit[p]; before[3][p] = fauna.food.mast[p]; before[4][p] = fauna.food.diggable(pl); before[5][p] = fauna.food.fallenSeed[p] }
        sim.step()
        if (!counted) continue
        val month = sim.weather.date.month
        for ((i, k) in ks.withIndex()) {
            val s = fauna.kinds[k]
            for (p in 0 until n) {
                val pl = Place(p)
                val h = (fauna.adults[k][p] + fauna.young[k][p]).toDouble(); if (h <= 0.0) continue
                val heads = h * land.areaKm2[p]
                val crowd = h / fauna.usualAt(k, pl).coerceAtLeast(1e-9f)
                val b = bins.indexOfFirst { crowd < it }
                val season = ((land.localMonth(pl, month) + 10) % 12) / 3
                val v = acc[i][season][b]
                val q = s.selected(fauna.land.plants.nourishment(pl))
                v[0] += heads; v[1] += heads * fauna.fedByFood[k][p]; v[2] += heads * q; v[3] += heads * gutFill(s, q)
                v[4] += heads * fauna.cropGrass(s, pl); v[5] += heads * fauna.cropBrowse(s, pl); v[6] += heads * fauna.reachOf(s, pl)
                v[7] += heads * grassUnderSnow(s, sim.weather.snowpack[p])
                val spare = floatArrayOf(fauna.spareGrass[p], fauna.spareBrowse[p], fauna.spareFruit[p], fauna.spareMast[p], fauna.spareRoots[p], fauna.spareSeed[p])
                for (f in 0 until 6) v[8 + f] += heads * (if (before[f][p] > 0f) (spare[f] / before[f][p]).coerceIn(0f, 1f) else 1f)
                v[14] += heads * 1000.0 * before[5][p]
            }
        }
    }
    println("fed-limits: last of $years years; per kind, season and crowding (heads / usual): share of heads | fed by food | forage worth picked | gut fill | crop grass | crop browse | reach | grass not under snow | left of the week's grass, browse, fruit, mast, roots, fallen seed | fallen seed g/m²")
    for ((i, k) in ks.withIndex()) {
        val all = acc[i].sumOf { s -> s.sumOf { it[0] } }; if (all <= 0.0) continue
        println(fauna.kinds[k].name + ":")
        for (si in 0 until 4) for (b in bins.indices) { val v = acc[i][si][b]; if (v[0] < 0.005 * all) continue
            println("  %-7s %-9s %4.0f%% | %.2f | %.2f | %.2f | %.2f | %.2f | %.2f | %.2f | %.2f %.2f %.2f %.2f %.2f %.2f | %.2f".format(seasons[si], binNames[b], 100 * v[0] / all,
                v[1] / v[0], v[2] / v[0], v[3] / v[0], v[4] / v[0], v[5] / v[0], v[6] / v[0], v[7] / v[0], v[8] / v[0], v[9] / v[0], v[10] / v[0], v[11] / v[0], v[12] / v[0], v[13] / v[0], v[14] / v[0])) }
    }
}

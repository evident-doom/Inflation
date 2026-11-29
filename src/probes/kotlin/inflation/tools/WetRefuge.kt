package inflation.tools

import inflation.ecology.foragedQuality
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * Whether the wet valley floor ([inflation.world.HexHydrology.wetFloor]) is a refuge the plant-eaters could live on through
 * the dry season: over the last year, by season (local months: spring 3-5, summer 6-8, autumn 9-11, winter 12-2), for the
 * land and, heads-weighted, where each kind stands: the share of the ground that is wet floor and that floods
 * ([inflation.world.HexLand.floodShare], what the feeding's wet patch is sized by), how green the wet floor's turf is
 * ([inflation.world.HexPlants.greenWet]) against the place as a whole ([inflation.world.HexPlants.green]), the forage's worth
 * as the feeding reads it for the whole place ([foragedQuality]), and what the wet floor's grass would be worth if it were
 * read by its own greenness (the place's dry worth plus the rest by the wet turf's greenness, as ripe as the place's).
 *
 * Usage: wet-refuge (--world NAME | --load FILE | --seed N ...) [--years N] [--kinds a,b,...]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val names = opt("--kinds")?.split(",")?.map { it.trim() }
        ?: listOf("aurochs", "hippo", "elephant", "elk", "wild boar", "deer", "gazelle", "onager", "wild horse", "ostrich")
    val rest = args.toMutableList().also { i -> for (o in listOf("--years", "--kinds")) { val j = i.indexOf(o); if (j >= 0) { i.removeAt(j); i.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val pl = land.plants; val hy = land.hydro; val n = land.n
    val ks = names.mapNotNull { nm -> fauna.kinds.indexOfFirst { it.name == nm }.takeIf { it >= 0 } }
    val seasons = listOf("spring", "summer", "autumn", "winter")
    // [row][season][0 weight, 1 wet floor, 2 flood share, 3 green wet, 4 green, 5 place worth, 6 wet floor worth, 7 has wet floor >= 5%]
    // Row 0 is the land (by area), then each kind (by heads).
    val acc = Array(ks.size + 1) { Array(4) { DoubleArray(8) } }
    val perYear = sim.stepsPerYear; val total = years * perYear
    for (step in 0 until total) {
        sim.step()
        if (step < total - perYear) continue
        val month = sim.weather.date.month
        for (p in 0 until n) {
            val place = Place(p)
            val season = ((land.localMonth(place, month) + 10) % 12) / 3
            val wf = hy.wetFloor(place).toDouble()
            val q = fauna.foragedQuality(place).toDouble()
            val dry = pl.dryNourishment(place).toDouble()
            val qWet = dry + (1.0 - dry) * pl.greenWet[p] * (1.0 - pl.maturity(place))
            fun add(v: DoubleArray, w: Double) {
                v[0] += w; v[1] += w * wf; v[2] += w * land.floodShare[p]; v[3] += w * pl.greenWet[p]; v[4] += w * pl.green[p]
                v[5] += w * q; v[6] += w * (if (wf > 0.0) qWet else q); v[7] += w * (if (wf >= 0.05) 1.0 else 0.0)
            }
            add(acc[0][season], land.areaKm2[p].toDouble())
            for ((i, k) in ks.withIndex()) {
                val h = (fauna.adults[k][p] + fauna.young[k][p]).toDouble(); if (h <= 0.0) continue
                add(acc[i + 1][season], h * land.areaKm2[p])
            }
        }
    }
    println("wet-refuge: last of $years years; by season, the land by area, then each kind by heads where it stands:")
    println("  wet floor share | flood share | ground with 5%+ wet floor | green wet turf | green place | worth read for the place | worth of the wet floor's grass")
    for (r in acc.indices) {
        println(if (r == 0) "land:" else fauna.kinds[ks[r - 1]].name + ":")
        for (si in 0 until 4) { val v = acc[r][si]; if (v[0] <= 0.0) continue
            println("  %-7s %.3f | %.3f | %3.0f%% | %.2f | %.2f | %.2f | %.2f".format(seasons[si], v[1] / v[0], v[2] / v[0], 100 * v[7] / v[0],
                v[3] / v[0], v[4] / v[0], v[5] / v[0], v[6] / v[0])) }
    }
}

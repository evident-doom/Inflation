package inflation.tools

import inflation.ecology.forageQuality
import inflation.ecology.wetShareOf
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * What holds the forage on a place's wet ground ([inflation.world.HexPlants.wetGround]) to its worth: over the last year,
 * by season, by heads where each kind stands, the greenness of the dry slopes and of the wet ground, the grass's ripeness
 * ([inflation.world.HexPlants.maturity], one to the place), the leafy share a sward in leaf but not growing would have
 * on the wet ground ([inflation.world.HexPlants.leafyOn]), the cured forage's worth, the worth of forage of each ground's
 * leafiness ([inflation.world.HexPlants.nourishmentOf]), and the kind's share on the wet ground and its forage worth
 * ([forageQuality]). Says whether the wet floor's green is lost to ripeness, to a floor no greener than the slopes, or to
 * the kind keeping off it.
 *
 * Usage: ground-trace (--world NAME | --load FILE | --seed N ...) [--years N] [--kinds a,b,...]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { i -> for (o in listOf("--years", "--kinds")) { val j = i.indexOf(o); if (j >= 0) { i.removeAt(j); i.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n; val kinds = fauna.kinds; val pl = land.plants
    val names = opt("--kinds")?.split(",")?.map { it.trim() } ?: listOf("hippo", "aurochs", "gazelle")
    val ks = names.mapNotNull { nm -> kinds.indexOfFirst { it.name == nm }.takeIf { it >= 0 } }
    val seasons = listOf("spring", "summer", "autumn", "winter")
    // [kind][season][0 heads, 1 green dry, 2 green wet, 3 ripeness, 4 leafy on the wet ground, 5 cured worth, 6 worth dry, 7 worth wet, 8 wet share, 9 wet ground, 10 its worth]
    val acc = Array(kinds.size) { Array(4) { DoubleArray(11) } }
    val perYear = sim.stepsPerYear; val total = years * perYear
    for (step in 0 until total) {
        sim.step()
        if (step < total - perYear) continue
        val month = sim.weather.date.month
        for (k in ks) {
            val s = kinds[k]; val a = fauna.adults[k]; val y = fauna.young[k]
            for (p in 0 until n) {
                val h = ((a[p] + y[p]) * land.areaKm2[p]).toDouble(); if (h <= 0.0) continue
                val q = Place(p); val se = ((land.localMonth(q, month) + 10) % 12) / 3; val v = acc[k][se]
                val gd = pl.greenDryGround(q); val gw = pl.greenWetGround(q)
                val x = doubleArrayOf(1.0, gd.toDouble(), gw.toDouble(), pl.maturity(q).toDouble(), pl.leafyOn(q, true).toDouble(), pl.dryNourishment(q).toDouble(),
                    pl.nourishmentOf(q, pl.leafyOn(q, false)).toDouble(), pl.nourishmentOf(q, pl.leafyOn(q, true)).toDouble(), fauna.wetShareOf(s, q).toDouble(), pl.wetGround(q).toDouble(), fauna.forageQuality(s, q).toDouble())
                for (i in 0 until 11) v[i] += h * x[i]
            }
        }
    }
    println("ground-trace, the last of $years years, by heads where each kind stands: season: green dry/wet | ripeness | leafy on the wet ground | cured worth | worth of forage dry/wet | on the wet ground, of so much | its forage worth")
    for (k in ks) {
        println("  " + kinds[k].name)
        for (se in 0 until 4) { val v = acc[k][se]; val h = v[0]; if (h <= 0.0) continue
            println("    %-6s %.2f/%.2f | %.2f | %.2f | %.2f | %.2f/%.2f | %.2f of %.2f | %.2f".format(seasons[se], v[1] / h, v[2] / h, v[3] / h, v[4] / h, v[5] / h, v[6] / h, v[7] / h, v[8] / h, v[9] / h, v[10] / h)) }
    }
}

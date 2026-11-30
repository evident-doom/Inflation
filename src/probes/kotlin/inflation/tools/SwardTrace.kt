package inflation.tools

import inflation.ecology.FaunaKind
import inflation.ecology.atWater
import inflation.ecology.cropGrass
import inflation.ecology.cropRate
import inflation.ecology.inSight
import inflation.ecology.neighbourPlaces
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * Why a grazer crops so little of its grass where it stands ([cropGrass] = [cropRate] of the sward, kg/m² of palatable
 * herb, times what it dares graze in sight of cover, [inSight], times how near the water is, [atWater]): over the last year,
 * by season (local months: spring 3-5, summer 6-8, autumn 9-11, winter 12-2), by heads where each grazer stands: the sward,
 * and the three parts of its cropping; the sward on the land by area; the best sward and the best cropping among the places
 * a step away (as it moves, [neighbourPlaces]); and of all the grass the kinds there would eat (heads times their daily
 * intake times the grass in their diet), the shares of the kinds asking most. Says whether its swards are thin because all
 * swards are, because it does not stand on the thick ones about it, or because others eat them down.
 *
 * Usage: sward-trace (--world NAME | --load FILE | --seed N ...) [--years N] [--kinds a,b,...]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { i -> for (o in listOf("--years", "--kinds")) { val j = i.indexOf(o); if (j >= 0) { i.removeAt(j); i.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n; val kinds = fauna.kinds
    val names = opt("--kinds")?.split(",")?.map { it.trim() } ?: listOf("gazelle", "wild goat", "mouflon", "onager", "wild horse", "aurochs", "elephant")
    val ks = names.mapNotNull { nm -> kinds.indexOfFirst { it.name == nm }.takeIf { it >= 0 } }
    val grazers = kinds.indices.filter { !kinds[it].carnivore && kinds[it].diet.grass > 0f }
    val seasons = listOf("spring", "summer", "autumn", "winter")
    fun sward(p: Int) = land.palatable[p] * land.plants.herb[p]
    // [kind][season][0 heads, 1 sward, 2 crop of sward, 3 in sight, 4 at water, 5 crop all, 6 best sward a step, 7 best crop a step]
    val acc = Array(kinds.size) { Array(4) { DoubleArray(8) } }
    // [kind][season][grazer]: grass asked there, by heads of the kind
    val ask = Array(kinds.size) { Array(4) { DoubleArray(kinds.size) } }
    val landSw = Array(4) { DoubleArray(2) }
    val perYear = sim.stepsPerYear; val total = years * perYear
    for (step in 0 until total) {
        sim.step()
        if (step < total - perYear) continue
        val month = sim.weather.date.month
        for (p in 0 until n) { val se = ((land.localMonth(Place(p), month) + 10) % 12) / 3; landSw[se][0] += land.areaKm2[p]; landSw[se][1] += land.areaKm2[p] * sward(p) }
        for (k in ks) {
            val s = kinds[k]; val fk = FaunaKind(k); val a = fauna.adults[k]; val y = fauna.young[k]
            for (p in 0 until n) {
                val h = ((a[p] + y[p]) * land.areaKm2[p]).toDouble(); if (h <= 0.0) continue
                val pl = Place(p); val se = ((land.localMonth(pl, month) + 10) % 12) / 3
                val v = acc[k][se]
                v[0] += h; v[1] += h * sward(p); v[2] += h * cropRate(s, sward(p)); v[3] += h * fauna.inSight(s, pl); v[4] += h * fauna.atWater(s, pl); v[5] += h * fauna.cropGrass(s, pl)
                var bestSw = sward(p); var bestCrop = fauna.cropGrass(s, pl)
                fauna.neighbourPlaces(fk, pl) { q -> if (sward(q) > bestSw) bestSw = sward(q); val c = fauna.cropGrass(s, Place(q)); if (c > bestCrop) bestCrop = c }
                v[6] += h * bestSw; v[7] += h * bestCrop
                var all = 0.0; val each = DoubleArray(kinds.size)
                for (g in grazers) { val sg = kinds[g]; val e = ((fauna.adults[g][p] + fauna.young[g][p]) * sg.dailyIntakeKg * sg.diet.grass / sg.diet.plants.coerceAtLeast(1e-6f)).toDouble(); each[g] = e; all += e }
                if (all > 0.0) for (g in grazers) ask[k][se][g] += h * each[g] / all
            }
        }
    }
    println("sward-trace, the last of $years years; sward = palatable herb kg/m²")
    println("  land by area: " + seasons.indices.joinToString(" | ") { se -> "%s %.3f".format(seasons[se], landSw[se][1] / landSw[se][0]) })
    println("  by heads where each stands: season: sward | crop of the sward, in sight, at water = cropGrass | best a step away: sward, cropGrass | the grass asked there, by kind")
    for (k in ks) {
        println("  " + kinds[k].name)
        for (se in 0 until 4) { val v = acc[k][se]; if (v[0] <= 0.0) continue; val w = v[0]
            val top = grazers.sortedByDescending { ask[k][se][it] }.take(4).joinToString(", ") { "%s %.0f%%".format(kinds[it].name, 100 * ask[k][se][it] / w) }
            println("    %-6s %.3f | %.2f x %.2f x %.2f = %.2f | %.3f, %.2f | %s".format(seasons[se], v[1] / w, v[2] / w, v[3] / w, v[4] / w, v[5] / w, v[6] / w, v[7] / w, top)) }
    }
}

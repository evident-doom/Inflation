package inflation.tools

import inflation.ecology.FaunaKind
import inflation.ecology.HexFauna
import inflation.ecology.Niches
import inflation.ecology.catchable
import inflation.ecology.ownKillOdds
import inflation.ecology.preyShelter
import inflation.ecology.youngKg
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * What the residents' hunters see of a kind's young, by month over a year, by its heads: the young's pooled weight
 * ([HexFauna.youngKg], all the cohorts of the years to maturity as one) against this year's newborn's
 * ([HexFauna.Companion.newbornShare]); a grown one's, the pooled young's and a newborn's yearly odds of being killed by them
 * ([ownKillOdds]); and, by hunter, its yearly take of the pooled young against what it would take of newborns at their own
 * weight. Says whether pooling the young hides the small chicks, calves and fawns from the hunters that take them.
 *
 * Usage: young-prey (--world NAME | --load FILE | --seed N ...) [--kind NAME]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val kindName = opt("--kind") ?: "ostrich"
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--kind"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n; val kinds = fauna.kinds
    val k = kinds.indexOfFirst { it.name == kindName }; require(k >= 0) { "no kind $kindName" }
    val s = kinds[k]; val perYear = sim.stepsPerYear
    val hunters = kinds.indices.filter { fauna.killRate[it] != null && it != k }
    val takeYoung = DoubleArray(kinds.size); val takeNew = DoubleArray(kinds.size); val takeGrown = DoubleArray(kinds.size)
    println("young-prey: $kindName, ${s.massKg} kg, ${s.yearsToMaturity} years to maturity; by month, head-weighted, yearly odds")
    println("month  young kg  newborn kg  newborns of young   grown/yr  young/yr  newborn/yr   young heads/grown")
    for (step in 0 until perYear) {
        sim.step()
        val month = sim.weather.date.month
        val yKg = fauna.youngKg(k); val nb = HexFauna.newbornShare(s, month); val nKg = nb * s.massKg
        var w = 0.0; var oa = 0.0; var oy = 0.0; var on = 0.0; var ya = 0.0; var yy = 0.0
        val a = fauna.adults[k]; val y = fauna.young[k]
        for (p in 0 until n) {
            val heads = ((a[p] + y[p]) * land.areaKm2[p]).toDouble(); if (heads <= 0.0) continue
            val pl = Place(p)
            w += heads; ya += a[p] * land.areaKm2[p]; yy += y[p] * land.areaKm2[p]
            oa += heads * fauna.ownKillOdds(s, s.massKg, pl); oy += heads * fauna.ownKillOdds(s, yKg, pl); on += heads * fauna.ownKillOdds(s, nKg, pl)
            val sh = fauna.preyShelter(s, pl); val cover = land.plants.cover(pl)
            for (h in hunters) {
                val r = fauna.killRate[h]!![p]; if (!(r > 0f)) continue
                val m = r * Niches.meets(kinds[h], s)
                takeGrown[h] += a[p] * land.areaKm2[p] * m * fauna.catchable(kinds[h], s, s.massKg, pl, sh, cover)
                takeYoung[h] += y[p] * land.areaKm2[p] * m * fauna.catchable(kinds[h], s, yKg, pl, sh, cover)
                takeNew[h] += y[p] * land.areaKm2[p] * m * fauna.catchable(kinds[h], s, nKg, pl, sh, cover)
            }
        }
        val f = perYear / w.coerceAtLeast(1e-12)
        println("%5d  %8.1f  %10.1f  %17.2f   %8.3f  %8.3f  %10.3f   %8.2f".format(month, yKg, nKg, HexFauna.newbornOfYoung(s, month),
            oa * f, oy * f, on * f, yy / ya.coerceAtLeast(1e-12)))
    }
    println("by hunter, heads killed a year (as the odds stand; the pooled young, and the young were they newborns' weight):")
    for (h in hunters.sortedByDescending { takeNew[it] + takeYoung[it] + takeGrown[it] }) {
        if (takeNew[h] + takeYoung[h] + takeGrown[h] < 1.0) continue
        println("  %-14s grown %8.0f  young %8.0f  as newborns %8.0f".format(kinds[h].name, takeGrown[h], takeYoung[h], takeNew[h]))
    }
}

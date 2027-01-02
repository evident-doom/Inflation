package inflation.tools

import inflation.ecology.Food
import inflation.ecology.PlaceRecord
import inflation.ecology.Store
import inflation.ecology.storeWork
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * A band's year of stores, by calendar month, for the countries holding most people, over [--years] (1 by default),
 * people-weighted: the larder in days of need (all of it, and its seed, which holds stored mast and grain, its dried
 * meat, its roots); the store aim in days ([inflation.ecology.Band.storeAim]) and its parts, the lean days foreseen
 * ([inflation.ecology.Band.leanDays]) and the learned share ([inflation.ecology.Band.storeShare]); the learned will to lay by
 * roots (mast is gathered as roots, [inflation.ecology.storeWay]), seed and meat; mast lying at the band's place, g/m²;
 * the week's work wanted for the stores, days of need ([inflation.ecology.storeWork]); the share of bands holding back to
 * mend worn kit ([inflation.ecology.mendsFirst]); spare person-days a person that week ([inflation.ecology.Band.spareDays]);
 * fed; hunger deaths a 1000 a year (deaths at a place shared among its bands by size). For whether forest bands lay mast
 * by in autumn against the late winter since fallen mast rots in some 50 days (#888; bis1226, 2026-12-26).
 *
 * Then, for temperate forest, the same month by month of each year, with the mast made that year at the
 * bands' places (kg/km²): whether a good mast year's stores carry its bands through the next failed one.
 *
 * Usage: store-year (--load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val sim = FaunaCheckOptions.parse((if ("--years" in args) args.toList() else args.toList() + listOf("--years", "1")).toTypedArray()).start()
    val years = args.indexOf("--years").let { if (it >= 0) args[it + 1].toInt() else 1 }
    val land = sim.land; val gs = sim.groups; val perYear = sim.stepsPerYear
    val nb = Biome.entries.size; val hunger = PlaceRecord.Cause.HUNGER.ordinal
    val rec = PlaceRecord(land.n, sim.fauna.kinds.size).also { sim.fauna.record = it }
    val cols = listOf("larder", "seed", "dried", "roots", "aim", "lean", "share", "wRoot", "wSeed", "wMeat", "mast g", "want", "worn", "spare", "fed", "hung‰")
    // (Per country and month: people-steps, then the columns above times people; hunger deaths in the last.)
    val v = Array(nb) { Array(12) { DoubleArray(1 + cols.size) } }
    // (The same for every month of the run, by country.)
    val each = Array(nb) { Array(years * 12) { DoubleArray(1 + cols.size) } }
    var month = -1; var lastMonth = -1
    val food = sim.fauna.food
    for (step in 0 until years * perYear) {
        sim.step()
        val m = sim.weather.date.month
        if (m != lastMonth) { month = kotlin.math.min(years * 12 - 1, month + 1); lastMonth = m }
        val atPlace = HashMap<Int, Double>()
        for (g in gs.groups) if (g.alive && g.band != null) atPlace.merge(g.place.i, g.size.toDouble(), Double::plus)
        for (g in gs.groups) {
            val b = g.band ?: continue
            if (!g.alive) continue
            val c = land.country.kind[g.place.i]; val n = g.size.toDouble()
            val need = kotlin.math.max(1e-3f, g.dailyNeedKg)
            val dead = rec.people[hunger][g.place.i] * n / (atPlace[g.place.i] ?: n)
            val x = doubleArrayOf((g.larder / need).toDouble(), (g.stores[Store.SEED] / need).toDouble(), (g.stores[Store.DRIED] / need).toDouble(),
                (g.stores[Store.ROOTS] / need).toDouble(), b.storeAim.toDouble(), b.leanDays.toDouble(), b.storeShare.toDouble(),
                b.storeWill(Food.ROOTS).toDouble(), b.storeWill(Food.SEED).toDouble(), b.storeWill(Food.BIG_GAME).toDouble(),
                1000.0 * food.mast[g.place.i], (gs.storeWork(g, b) / need).toDouble(), if (inflation.ecology.mendsFirst(b)) 1.0 else 0.0,
                (b.spareDays / kotlin.math.max(1, g.size)).toDouble(), g.fed.toDouble())
            val r = v[c][m]; r[0] += n; for (k in x.indices) r[1 + k] += n * x[k]; r[cols.size] += dead
            val e = each[c][month]; e[0] += n; for (k in x.indices) e[1 + k] += n * x[k]; e[cols.size] += dead
        }
        rec.clear()
    }
    val stepsPerMonth = perYear / 12.0
    val top = (0 until nb).filter { c -> v[c].sumOf { it[0] } > 0.0 }.sortedByDescending { c -> v[c].sumOf { it[0] } }.take(4)
    println("store-year over $years years: stores in days of need, by calendar month (people-weighted, bands where they stood)")
    for (c in top) {
        println("${Biome.entries[c].label}:")
        println("  mo %9s ".format("ppl") + cols.joinToString(" ") { "%7s".format(it) })
        for (m in 0 until 12) {
            val r = v[c][m]; if (r[0] <= 0.0) continue
            val ppl = r[0] / stepsPerMonth / years
            val hung = 1000.0 * r[cols.size] / (r[0] / perYear)
            println("  %2d %9.0f ".format(m, ppl) + (0 until cols.size - 1).joinToString(" ") { "%7.2f".format(r[1 + it] / r[0]) } + " %7.1f".format(hung))
        }
    }
    val c0 = Biome.TEMPERATE_FOREST.ordinal
    println("${Biome.entries[c0].label}, month by month of the run (the same columns; ppl the people there):")
    println("  yr mo %9s ".format("ppl") + cols.joinToString(" ") { "%7s".format(it) })
    for (k in 0 until years * 12) {
        val r = each[c0][k]; if (r[0] <= 0.0) continue
        val ppl = r[0] / stepsPerMonth
        val hung = 1000.0 * r[cols.size] / (r[0] / perYear)
        println("  %2d %2d %9.0f ".format(k / 12, k % 12, ppl) + (0 until cols.size - 1).joinToString(" ") { "%7.2f".format(r[1 + it] / r[0]) } + " %7.1f".format(hung))
    }
}

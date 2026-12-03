package inflation.tools

import inflation.ecology.SmallHunt
import inflation.ecology.smallDaysPerKg
import inflation.ecology.smallPreyReached
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * Where each resident hunter stands, head-weighted, month by month over a year: how well fed, the small prey it reaches
 * (kg/km²), the party-days a kg of it costs ([smallDaysPerKg]) and so the most a head could eat of it a day hunting all
 * week, against its need a day; and the carrion lying there (kg/km²).
 *
 * Usage: small-rate (--world NAME | --load FILE | --seed N ...) [--kind NAME]
 */
fun main(args: Array<String>) {
    val only = args.indexOf("--kind").takeIf { it >= 0 }?.let { args[it + 1] }
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--kind"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna
    val kinds = fauna.kinds.withIndex().filter { (_, s) -> s.carnivore && (only == null || s.name == only) }
    val acc = HashMap<Pair<Int, Int>, DoubleArray>()
    repeat(sim.stepsPerYear) {
        sim.step()
        val month = sim.weather.date.month
        for ((k, s) in kinds) {
            val party = (if (s.foragingParty > 0) minOf(s.foragingParty, s.groupSize) else s.groupSize).toFloat()
            val v = acc.getOrPut(k to month) { DoubleArray(8) }
            for (p in 0 until land.n) {
                val heads = ((fauna.adults[k][p] + fauna.young[k][p]) * land.areaKm2[p]).toDouble(); if (heads <= 0.0) continue
                val pl = Place(p)
                val perKg = fauna.smallDaysPerKg(s, pl, party).toDouble()
                v[0] += heads; v[1] += heads * fauna.fed[k][p]; v[2] += heads * fauna.small.smallPreyReached(pl, SmallHunt.STALK)
                if (perKg.isFinite()) v[3] += heads * (1.0 / perKg / party)
                v[4] += heads * fauna.small.carrion[p] * 1e6
                if (fauna.fed[k][p] < 0.9f) v[5] += heads
                v[6] += heads * fauna.spent[k][p]; v[7] += heads * fauna.young[k][p] / (fauna.adults[k][p] + fauna.young[k][p])
            }
        }
    }
    println("small-rate: kind month | heads | fed | small prey reached kg/km2 | most kg a head a day | carrion kg/km2 | need kg a head a day | heads fed under 0.9 | body days burnt | young share")
    for ((k, s) in kinds) for (m in 0 until 12) { val v = acc[k to m] ?: continue; val h = v[0].coerceAtLeast(1e-9)
        println("%-14s %2d | %9.0f | %.2f | %7.1f | %5.2f | %6.1f | %5.2f | %4.2f | %5.2f | %4.2f".format(s.name, m + 1, h / 4.3, v[1] / h, v[2] / h, v[3] / h, v[4] / h, s.dailyIntakeKg, v[5] / h, v[6] / h, v[7] / h)) }
}

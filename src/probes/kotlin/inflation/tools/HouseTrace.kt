package inflation.tools

import inflation.ecology.HOUSE_DAYS
import inflation.ecology.Thresholds
import inflation.ecology.handDayKg
import inflation.ecology.houseSaves
import inflation.ecology.keepYears
import inflation.tools.fauna.FaunaCheckOptions

/**
 * What a house is weighed at, by the yearly rain where bands are, over a year (every fourth step): the terms of
 * [inflation.ecology.housePays] and its gates, for the mobile test (houses wanted rarer on dry, poor land).
 *
 * Usage: house-trace (--load FILE | --seed N ...)
 */
fun main(args: Array<String>) {
    val sim = FaunaCheckOptions.parse((args.toList() + listOf("--years", "1")).toTypedArray()).start()
    val hw = sim.hw
    val perYear = sim.stepsPerYear
    val rows = listOf("band-samples", "with a house", "fed 0.9+", "larder stocked", "house would pay", "all gates pass",
        "on a river", "food a hand-day brings, kg", "food a house saves a person a year, kg", "share of time at home",
        "years it expects to keep the place", "building cost in kg (20 days)", "worth / cost (median)")
    val sum = Array(6) { DoubleArray(rows.size) }
    val ratios = Array(6) { ArrayList<Double>() }
    // (Each band-sample's food swing, with what it did: [swing, rain class, on a river, has a house, house pays, time at home].)
    val swings = ArrayList<DoubleArray>()
    for (step in 0 until perYear) {
        sim.step()
        if (step % 4 != 3) continue
        for (g in sim.groups.groups) {
            val b = g.band ?: continue
            if (!g.alive) continue
            val h = hw.placeHex[g.place]
            val rain = (0 until 12).sumOf { m -> hw.precip[m][h.i].toDouble() }
            // (Off a river first, then on one, each by the three rains.)
            val c = (if (rain < 300) 0 else if (rain < 600) 1 else 2) + if (sim.fauna.water.riverWidthM(h) > 0f) 3 else 0
            val years = keepYears(b, perYear.toFloat())
            val cost = HOUSE_DAYS * handDayKg(g, b)
            val worth = houseSaves(b) * b.homeTime * years
            val ratio = (b.houseWill * worth / cost).toDouble()
            val fed = g.fed >= 0.9f
            val stocked = g.larder >= 0.5f * b.storeAim * g.dailyNeedKg
            val pays = ratio >= 1.0
            val v = doubleArrayOf(1.0, if (b.house >= Thresholds.HOUSE_STANDING) 1.0 else 0.0, if (fed) 1.0 else 0.0, if (stocked) 1.0 else 0.0,
                if (pays) 1.0 else 0.0, if (fed && stocked && pays) 1.0 else 0.0, if (sim.fauna.water.riverWidthM(h) > 0f) 1.0 else 0.0,
                handDayKg(g, b).toDouble(), houseSaves(b).toDouble(), b.homeTime.toDouble(), years.toDouble(), cost.toDouble(), 0.0)
            for (i in v.indices) sum[c][i] += v[i]
            ratios[c].add(ratio)
            // (How far its food swings: the spread of its monthly food ([Band.monthSupply]) about its mean, over the months of
            // the year and from year to year together, as a share of the mean.)
            val mean = (0 until 12).sumOf { m -> b.monthSupply[m].toDouble() } / 12
            val spread = (0 until 12).sumOf { m -> val d = b.monthSupply[m] - mean; val y = b.supplySpread(m).toDouble(); d * d + y * y } / 12
            swings.add(doubleArrayOf(kotlin.math.sqrt(spread) / mean.coerceAtLeast(1e-6), (c % 3).toDouble(), (c / 3).toDouble(), v[1], v[4], b.homeTime.toDouble()))
        }
    }
    println("house-trace: by yearly rain <300, 300-600, >600 mm: off a river, then on one")
    for ((i, name) in rows.withIndex()) {
        val cells = (0..5).map { c ->
            val n = sum[c][0].coerceAtLeast(1.0)
            when (i) {
                0 -> "%.0f".format(sum[c][0])
                rows.size - 1 -> "%.2f".format(ratios[c].sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] })
                else -> "%.3f".format(sum[c][i] / n)
            }
        }
        println("  %-42s".format(name) + cells.joinToString("") { " %9s".format(it) })
    }
    swings.sortBy { it[0] }
    println("by food swing, in thirds (steadiest first): median swing, with a house, house would pay, share of time at home, on a river, under 300 mm")
    for (t in 0..2) {
        val part = swings.subList(swings.size * t / 3, swings.size * (t + 1) / 3)
        if (part.isEmpty()) continue
        fun mean(f: (DoubleArray) -> Double) = part.sumOf(f) / part.size
        println("  third %d %6d %.3f %.3f %.3f %.3f %.3f %.3f".format(t + 1, part.size, part[part.size / 2][0],
            mean { it[3] }, mean { it[4] }, mean { it[5] }, mean { it[2] }, mean { if (it[1] == 0.0) 1.0 else 0.0 }))
    }
    println("median swing by rain: " + (0..2).joinToString(" ") { r ->
        "%.3f".format(swings.filter { it[1] == r.toDouble() }.let { if (it.isEmpty()) 0.0 else it[it.size / 2][0] }) })
}

package inflation.tools

import inflation.ecology.Hazards
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * Where and when a plant-eating kind starves: over [--weeks] (a year by default), for each kind of [--kinds] (wild boar by
 * default) and each kind of country as it is now ([inflation.world.HexCountry.kind]) and quarter: heads (head-weeks), mean fed,
 * the share of head-weeks fed under the hunger line ([Hazards.hungerLine]), and the hunger deaths a head a year as the model
 * reckons them from the place's counter and fed ([Hazards.hunger], as [SpentTrace] does), and the same summed over the
 * kind's heads as a share of the year's deaths. The whole-map total the residents' ledger booked is printed to check the sums.
 *
 * Usage: hunger-by-country (--world NAME | --load FILE | --seed N ...) [--weeks N] [--kinds a,b,c]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val rest = args.toMutableList().also { l -> for (o in listOf("--weeks", "--kinds")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land; val n = land.n
    val weeks = opt("--weeks")?.toInt() ?: sim.stepsPerYear
    val names = f.kinds.indices.associateBy { f.kinds[it].name }
    val shown = (opt("--kinds") ?: "wild boar").split(",").mapNotNull { names[it.trim()] }
    val days = sim.clock.days
    val nb = Biome.entries.size
    // [kind][country][quarter]: head-weeks, fed x heads, head-weeks under the line, hunger deaths (grown, then young at [Hazards.YOUNG_HARDER] times the odds), grown head-weeks, young head-weeks
    val acc = Array(f.kinds.size) { Array(nb) { Array(4) { DoubleArray(8) } } }
    val born = Array(f.kinds.size) { DoubleArray(4) }
    val booked = DoubleArray(f.kinds.size)
    repeat(weeks) {
        val qtr = (sim.weather.date.month / 3).coerceIn(0, 3)
        for (k in shown) { val s = f.kinds[k]; val line = Hazards.hungerLine(s)
            for (p in 0 until n) {
                val h = ((f.adults[k][p] + f.young[k][p]) * land.areaKm2[p]).toDouble(); if (!(h > 0.0)) continue
                val a = acc[k][land.country.kind[p]][qtr]; val fd = f.fed[k][p]
                val ha = (f.adults[k][p] * land.areaKm2[p]).toDouble(); val hy = h - ha
                val odds = Hazards.hunger(s, f.spent[k][p], fd, days).toDouble()
                a[0] += h; a[1] += h * fd; if (fd < line) a[2] += h
                a[3] += ha * odds + hy * minOf(0.95, Hazards.YOUNG_HARDER * odds); a[4] += ha; a[5] += hy
                a[6] += ha * odds; a[7] += hy * minOf(0.95, Hazards.YOUNG_HARDER * odds)
            } }
        sim.step()
        for (k in shown) born[k][qtr] += f.bornThisWeek[k]
        for ((key, v) in f.deaths) { val k = names[inflation.ecology.trace.Tally.kindOf(key)] ?: continue
            if (inflation.ecology.trace.Tally.whatOf(key) == "hunger") booked[k] += v }
    }
    val perYear = 365.0 / days
    println("hunger-by-country over $weeks weeks of $days days, by country and quarter (Jan-Mar, Apr-Jun, Jul-Sep, Oct-Dec)")
    println("  per cell: mean heads | fed | share of head-weeks under the hunger line | hunger deaths a head a year as the model reckons them | share of the kind's year of hunger deaths | young share of heads | young share of its hunger deaths")
    for (k in shown) { val s = f.kinds[k]
        val total = acc[k].sumOf { c -> c.sumOf { it[3] } }
        val heads = acc[k].sumOf { c -> c.sumOf { it[0] } } / weeks
        println("%s: %.0f heads on average, modelled hunger deaths %.0f over the run, booked by the ledger %.0f; hunger line %.2f".format(s.name, heads, total, booked[k], Hazards.hungerLine(s)))
        val qHeads = DoubleArray(4) { q -> acc[k].sumOf { it[q][0] } / (weeks / 4.0) }
        println("  whole map by quarter: births %s; mean heads %s; births over mean heads %s; young share of hunger deaths %s".format(
            born[k].joinToString(" ") { "%.0f".format(it) }, qHeads.joinToString(" ") { "%.0f".format(it) },
            (0 until 4).joinToString(" ") { "%.2f".format(if (qHeads[it] > 0) born[k][it] / qHeads[it] else 0.0) },
            (0 until 4).joinToString(" ") { q -> val d = acc[k].sumOf { it[q][3] }; "%.0f%%".format(if (d > 0) 100 * acc[k].sumOf { it[q][7] } / d else 0.0) }))
        println("  constants: youngPerFemale %.1f, firstYearLost %.2f, youngMortality %.2f, backgroundMortality %.2f".format(s.youngPerFemale, s.firstYearLost, s.youngMortality, s.backgroundMortality))
        for (b in Biome.entries) { val c = acc[k][b.ordinal]; val hw = c.sumOf { it[0] }; if (hw <= 0.0) continue
            println("  %s (%.0f%% of the kind's head-weeks, %.0f%% of its hunger deaths)".format(b.label, 100 * hw / acc[k].sumOf { x -> x.sumOf { it[0] } }, if (total > 0) 100 * c.sumOf { it[3] } / total else 0.0))
            for (q in 0 until 4) { val a = c[q]; if (a[0] <= 0.0) { println("    Q${q + 1}  none"); continue }
                println("    Q%d  %9.0f | %.2f | %3.0f%% | %.3f | %4.1f%% | %3.0f%% | %3.0f%%".format(q + 1, a[0] / (weeks / 4.0), a[1] / a[0], 100 * a[2] / a[0], a[3] / a[0] * perYear, if (total > 0) 100 * a[3] / total else 0.0, 100 * a[5] / a[0], if (a[3] > 0) 100 * a[7] / a[3] else 0.0)) } }
    }
}

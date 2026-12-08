package inflation.tools

import inflation.ecology.Hazards
import inflation.ecology.HexSim
import inflation.tools.fauna.FaunaCheckOptions

/**
 * How far a plant-eater's body condition swings over a year, by month, head-weighted over the places: the reserve it
 * carries (against [inflation.ecology.Species.maxFatDays]), the share of heads with none left, the share fed under their
 * hunger line, and the body mass the fat alone would give (1 - [inflation.ecology.Species.mostFatShare] on none, 1 at full
 * reserves). For the question whether body mass could follow fed directly (docs/design/body-size.md): if the reserve is
 * full or empty for most heads most of the year there is little for a mass to follow, and if heads sit at none while
 * fed is under the line, a wasting range under the reserve's floor is where the mass would move.
 *
 * Usage: body-condition (--world NAME | --load FILE | --seed N ...) [--weeks N] [--kinds a,b,c]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val rest = args.toMutableList().also { l -> for (o in listOf("--weeks", "--kinds")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim: HexSim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land; val n = land.n
    val weeks = opt("--weeks")?.toInt() ?: sim.stepsPerYear
    val eaters = f.kinds.indices.filter { val s = f.kinds[it]; !s.carnivore && !s.human }
    val shown = opt("--kinds")?.split(",")?.mapNotNull { nm -> f.kinds.indexOfFirst { it.name == nm }.takeIf { it >= 0 } } ?: eaters
    // [kind][month]: head-weeks, reserve share x head-weeks, head-weeks with under 5% of the most reserve, head-weeks fed under the hunger line, fed x head-weeks
    val acc = Array(f.kinds.size) { Array(12) { DoubleArray(5) } }
    repeat(weeks) {
        sim.step()
        val month = sim.weather.date.month.ordinal.coerceIn(0, 11)
        for (k in shown) { val s = f.kinds[k]; val line = Hazards.hungerLine(s); val a = acc[k][month]
            for (p in 0 until n) {
                val h = ((f.adults[k][p] + f.young[k][p]) * land.areaKm2[p]).toDouble(); if (!(h > 0.0)) continue
                val r = (f.reserve[k][p] / s.maxFatDays.coerceAtLeast(1e-3f)).coerceIn(0f, 1f); val fd = f.fed[k][p]
                a[0] += h; a[1] += h * r; if (r < 0.05f) a[2] += h; if (fd < line) a[3] += h; a[4] += h * fd
            } }
    }
    println("body-condition over $weeks weeks: by month (from the run's first), head-weighted: reserve share of the most / heads with none (<5%) / heads fed under the hunger line / mean fed / mass index by fat alone")
    for (k in shown) {
        val s = f.kinds[k]; if (acc[k].sumOf { it[0] } <= 0.0) continue
        println()
        println("%s (most fat %.0f%% of its body, hunger line %.2f, max reserve %.0f days):".format(s.name, 100 * s.mostFatShare, Hazards.hungerLine(s), s.maxFatDays))
        for (m in 0 until 12) { val a = acc[k][m]; if (a[0] <= 0.0) continue; val r = a[1] / a[0]
            println("  month %2d: reserve %3.0f%%  none %3.0f%%  under line %3.0f%%  fed %.2f  mass index %.3f".format(m, 100 * r, 100 * a[2] / a[0], 100 * a[3] / a[0], a[4] / a[0], 1f - s.mostFatShare * (1f - r))) }
        val all = acc[k].reduce { x, y -> DoubleArray(5) { x[it] + y[it] } }
        val lo = acc[k].filter { it[0] > 0.0 }.minOf { 1f - s.mostFatShare * (1f - it[1] / it[0]) }
        val hi = acc[k].filter { it[0] > 0.0 }.maxOf { 1f - s.mostFatShare * (1f - it[1] / it[0]) }
        println("  year: reserve %.0f%%, none %.0f%%, under line %.0f%%; mass index by month %.3f to %.3f (fat alone)".format(100 * all[1] / all[0], 100 * all[2] / all[0], 100 * all[3] / all[0], lo, hi))
    }
}

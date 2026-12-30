package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Phase

/**
 * Where the bulbs and roots go through the year, by month: for steppe, Mediterranean woodland and temperate forest, the
 * stock standing at each month's start (kg/km²), and what each phase of the step added (+) and took (-) in the month,
 * kg/km² (a phase that adds and takes at a place in one go is booked at its net there: the food stocks' own weekly phase
 * grows and rots them, so its net is growth less rot). For whether the bulbs last the winter, and who takes them before
 * spring (ss1230: bands find almost none from April).
 *
 * Usage: root-seasons (--world NAME | --load FILE | --seed N ...) [--years N]  (the last year is reported)
 */
fun main(args: Array<String>) {
    val years = args.indexOf("--years").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 1
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--years"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val food = sim.fauna.food; val n = land.n
    val shown = listOf(inflation.world.Biome.STEPPE, inflation.world.Biome.MEDITERRANEAN_WOODLAND, inflation.world.Biome.TEMPERATE_FOREST)
    val country = IntArray(n) { shown.indexOf(inflation.world.Biome.entries[land.country.kind[it]]) }
    val area = DoubleArray(shown.size); for (p in 0 until n) if (country[p] >= 0) area[country[p]] += land.areaKm2[p].toDouble()
    val phases = ArrayList<String>()
    // [phase][month][country]: kg added, kg taken
    val added = ArrayList<Array<DoubleArray>>(); val taken = ArrayList<Array<DoubleArray>>()
    val standing = Array(12) { DoubleArray(shown.size) }; val seen = BooleanArray(12)
    var recording = false
    val before = DoubleArray(n)
    fun wrap(list: List<Phase>) {
        @Suppress("UNCHECKED_CAST") val ml = list as MutableList<Phase>
        for (i in ml.indices) {
            val ph = ml[i]
            val idx = phases.indexOf(ph.name).let { if (it >= 0) it else { phases += ph.name; added += Array(12) { DoubleArray(shown.size) }; taken += Array(12) { DoubleArray(shown.size) }; phases.size - 1 } }
            ml[i] = Phase(ph.name) { w ->
                if (recording) for (p in 0 until n) before[p] = food.roots[p].toDouble()
                ph.run(w)
                if (recording) { val m = sim.weather.date.month
                    for (p in 0 until n) { val c = country[p]; if (c < 0) continue
                        val d = (food.roots[p] - before[p]) * land.areaKm2[p] * 1e6   // kg/m² x km² x 1e6 = kg
                        if (d > 0.0) added[idx][m][c] += d else taken[idx][m][c] -= d } }
            }
        }
    }
    wrap(sim.tickPhases); wrap(sim.slowPhases)
    val perYear = sim.stepsPerYear
    for (s in 0 until years * perYear) {
        recording = s >= (years - 1) * perYear
        if (recording) { val m = sim.weather.date.month
            if (!seen[m]) { seen[m] = true; for (p in 0 until n) { val c = country[p]; if (c >= 0) standing[m][c] += food.roots[p] * land.areaKm2[p] * 1e6 } } }
        sim.step()
    }
    println("root-seasons: last of $years years; bulbs and roots, kg/km² of each country: standing at the month's start, then each phase's + added / - taken in the month")
    for ((c, b) in shown.withIndex()) {
        val a = area[c].coerceAtLeast(1.0)
        println()
        println("%s (%.0f km²)".format(b.label, area[c]))
        println("  %-34s %s".format("standing", (0 until 12).joinToString(" ") { "%7.0f".format(standing[it][c] / a) }))
        for (i in phases.indices) {
            val tot = (0 until 12).sumOf { added[i][it][c] + taken[i][it][c] }
            if (tot / a < 1.0) continue
            println("  %-34s %s".format(phases[i], (0 until 12).joinToString(" ") { m -> "%+7.0f".format((added[i][m][c] - taken[i][m][c]) / a) }))
        }
    }
}

package inflation.tools

import inflation.ecology.cropRate
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * How far up its intake curve each plant-eater stands: for each resident kind that takes grass or browse, by quarter of
 * the last year and over the places it holds (head-weighted): the standing herbs the kind can crop (herbs x palatable share,
 * kg/m²) and the browse within reach (kg/m²), each against the kind's half-saturation ([inflation.ecology.Species.cropHalfKgM2]),
 * and the share of its top cropping rate that gives ([inflation.ecology.cropRate], 1 - exp(-S / half)). For kinds that dig
 * roots (diet roots above 0): the roots standing (kg/m²) against the half-saturation of the digging disc (1 / (a h), a = the
 * m² searched a day, h = 0.2 days a kg as in [inflation.ecology.rootingMost]; the constants are repeated here, check them) and
 * the share of the disc's top rate. A share near 1 is a food the kind is not short of by any search cost; well below 1, a
 * thinning that already costs it. Fruit and mast have no curve in the model (a flat take), so they are not shown.
 *
 * Usage: intake-saturation (--world NAME | --load FILE | --seed N ...) [--weeks N] [--kinds a,b,c]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val rest = args.toMutableList().also { l -> for (o in listOf("--weeks", "--kinds")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land; val n = land.n
    val weeks = opt("--weeks")?.toInt() ?: sim.stepsPerYear
    val wanted = opt("--kinds")?.split(",")?.map { it.trim() }?.toSet()
    val eaters = f.kinds.indices.filter { val s = f.kinds[it]; !s.carnivore && !s.human && (wanted == null || s.name in wanted) }
    val searchM2 = inflation.Tuning.config.rootingM2PerDay
    // [kind][quarter]: heads, then heads x (herb S, herb S/half, herb rate, browse S, browse S/half, browse rate, roots S, roots S/half, roots rate)
    val acc = Array(f.kinds.size) { Array(4) { DoubleArray(10) } }
    repeat(weeks) {
        val q = (sim.weather.date.month / 3).coerceIn(0, 3)
        for (k in eaters) { val s = f.kinds[k]; val half = s.cropHalfKgM2.toDouble()
            val a = searchM2 * Math.pow(s.massKg / 90.0, 0.75); val rootHalf = 1.0 / (a * 0.2)
            val digs = s.diet.roots > 0f
            for (p in 0 until n) {
                val h = ((f.adults[k][p] + f.young[k][p]) * land.areaKm2[p]).toDouble(); if (!(h > 0.0)) continue
                val v = acc[k][q]; v[0] += h
                val herb = (land.plants.herb[p] * land.palatable[p]).toDouble(); val br = land.plants.browse(Place(p)).toDouble()
                v[1] += h * herb; v[2] += h * herb / half; v[3] += h * cropRate(s, herb.toFloat())
                v[4] += h * br; v[5] += h * br / half; v[6] += h * cropRate(s, br.toFloat())
                if (digs) { val r = food(f, p); v[7] += h * r; v[8] += h * r / rootHalf; v[9] += h * (r / rootHalf) / (1.0 + r / rootHalf) }
            } }
        sim.step()
    }
    println("intake-saturation over $weeks weeks, head-weighted over the places each kind holds, by quarter (Jan-Mar, Apr-Jun, Jul-Sep, Oct-Dec)")
    println("  per cell: standing kg/m² | standing / half-saturation | share of the top rate    (herbs x palatable; browse in reach; roots for diggers)")
    for (k in eaters) { val s = f.kinds[k]; if (acc[k].all { it[0] <= 0.0 }) continue
        println("%s (half-saturation %.3f kg/m² of grass or browse; digs roots: %s)".format(s.name, s.cropHalfKgM2, s.diet.roots > 0f))
        for (q in 0 until 4) { val v = acc[k][q]; if (v[0] <= 0.0) { println("    Q${q + 1}  none"); continue }
            val h = v[0]
            println("    Q%d  herbs %.3f | %.1f | %.2f    browse %.4f | %.2f | %.2f%s".format(q + 1, v[1] / h, v[2] / h, v[3] / h, v[4] / h, v[5] / h, v[6] / h,
                if (s.diet.roots > 0f) "    roots %.4f | %.2f | %.2f".format(v[7] / h, v[8] / h, v[9] / h) else "")) }
    }
}

private fun food(f: inflation.ecology.HexFauna, p: Int): Double = f.food.roots[p].toDouble()

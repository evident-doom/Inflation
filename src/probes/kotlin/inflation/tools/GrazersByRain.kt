package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.get
import kotlin.math.log10
import kotlin.math.pow

/**
 * Whether the land carries too many plant-eaters in all, or only splits them wrongly between kinds: the plant-eaters'
 * live weight standing, kg/km² of land, by the place's rain in a usual year, against the line the large plant-eaters of
 * the African savannas follow with rain (Coe, Cumming and Phillipson 1976: log10 kg/km² = 1.685 log10 mm - 1.095, from
 * memory, for rain up to some 700 mm; savannas under 700 mm carry some 300-5000 kg/km²). The savannas' figure is high
 * for Eurasia, whose grazers lived on lands without the savannas' many kinds and with winter. Each band also gives its
 * kinds' share of the weight, heaviest first. Mean over [--weeks] (a year by default), by area. And what feeds them: the
 * edible grass and browse the land grows a year ([inflation.world.HexPlants.grassMade], [inflation.world.HexPlants.browseMade]),
 * g/m², against the dryland ranges' 0.3-0.6 g/m² of all they grow per mm of rain (Le Houérou, from memory, as
 * [inflation.world.HexPlants.WUE_KG_PER_MM] has it); and the plant-eaters' yearly need of plants, g/m² of quality-1 forage
 * (their daily intake, [inflation.ecology.Species.dailyIntakeKg], the young at half, at their diet's plant share) against
 * the grass and browse grown: the share of the land's forage they would eat fed in full.
 *
 * Usage: grazers-by-rain (--world NAME | --load FILE | --seed N ...) [--weeks N]
 */
fun main(args: Array<String>) {
    val weeksArg = args.indexOf("--weeks").takeIf { it >= 0 }?.let { args[it + 1].toInt() }
    val rest = args.toMutableList().also { l -> val j = l.indexOf("--weeks"); if (j >= 0) { l.removeAt(j); l.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val f = sim.fauna; val hw = sim.hw; val n = land.n
    val weeks = weeksArg ?: sim.stepsPerYear
    val eaters = f.kinds.indices.filter { val s = f.kinds[it]; !s.carnivore && !s.human && s.diet.animal < s.diet.plants }
    val rainMm = DoubleArray(n) { p -> (0 until 12).sumOf { hw.precip[it][hw.placeHex[p]].toDouble() } }
    val edges = listOf(0.0, 100.0, 200.0, 300.0, 400.0, 500.0, 700.0, 1000.0, Double.MAX_VALUE)
    fun band(r: Double) = edges.indices.last { edges[it] <= r }.coerceAtMost(edges.size - 2)
    val nb = edges.size - 1
    val area = DoubleArray(nb); val rainA = DoubleArray(nb)
    for (p in 0 until n) { val b = band(rainMm[p]); area[b] += land.areaKm2[p].toDouble(); rainA[b] += rainMm[p] * land.areaKm2[p] }
    val kg = Array(nb) { DoubleArray(f.kinds.size) }
    // [band]: grass and browse made (kg/m² a year x km²), the plant-eaters' need of plants and it x fed (g/m² a year x km²).
    val made = Array(nb) { DoubleArray(4) }
    val pl = land.plants
    repeat(weeks) {
        sim.step()
        for (p in 0 until n) { val b = band(rainMm[p]); val a = land.areaKm2[p].toDouble()
            made[b][0] += pl.grassMade[p] * a; made[b][1] += pl.browseMade[p] * a
            for (k in eaters) { val s = f.kinds[k]; val h = f.adults[k][p] + 0.5f * f.young[k][p]; if (!(h > 0f)) continue
                kg[b][k] += (f.adults[k][p] + f.young[k][p]) * a * s.massKg
                val plants = s.diet.plants / s.diet.total
                // (Heads a km² x kg a day x days: kg/km² a year, /1000 for g/m².)
                val need = h * s.dailyIntakeKg * 365.0 * plants / 1000.0 * a
                made[b][2] += need; made[b][3] += need * f.fed[k][p] } }
    }
    println("grazers-by-rain: plant-eaters' live weight, kg/km² of land, mean over $weeks weeks, by rain in a usual year; Coe et al. 1976's savanna line")
    println("  rain mm      land km²   mean mm   kg/km²   Coe line   x line | grass+browse g/m²/yr (per mm) | need g/m²/yr, fed | need/made | kinds' shares of the weight")
    for (b in 0 until nb) {
        if (area[b] <= 0.0) continue
        val mm = rainA[b] / area[b]; val tot = kg[b].sum() / weeks / area[b]
        val coe = 10.0.pow(1.685 * log10(mm.coerceAtLeast(1.0)) - 1.095)
        val shares = eaters.filter { kg[b][it] > 0.0 }.sortedByDescending { kg[b][it] }.take(40)
            .joinToString { "%s %.0f%%".format(f.kinds[it].name, 100 * kg[b][it] / kg[b].sum()) }
        val hi = if (edges[b + 1] == Double.MAX_VALUE) "+" else "-%.0f".format(edges[b + 1])
        val w = weeks * area[b]; val g = 1000 * made[b][0] / w; val br = 1000 * made[b][1] / w; val need = made[b][2] / w
        println("  %5.0f%-6s %10.0f %9.0f %8.0f %10.0f %8.2f | %5.0f+%-4.0f (%.2f) | %5.1f, %.2f | %5.2f | %s".format(edges[b], hi, area[b], mm, tot, coe, tot / coe,
            g, br, (g + br) / mm, need, made[b][3] / made[b][2].coerceAtLeast(1e-12), need / (g + br).coerceAtLeast(1e-9), shares))
    }
}

package inflation.tools

import inflation.ecology.fuelCover
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * What lies to burn in each kind of country, over a year of steps from a save or a fresh world (--years N, 1 by default):
 * the area-weighted means, kg/m², of the trees, the scrub, the grass (and the share of the country's area where it stands
 * cured), the litter on the ground (dead leaves, grass and the animals' dung, which joins it each step), the bones; and the
 * hearth's [fuelCover]; for the year and for its three coldest months by the country's own air. Report only.
 *
 * Usage: fuel-by-country (--load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val o = FaunaCheckOptions.parse((if ("--years" in args) args.toList() else args.toList() + listOf("--years", "1")).toTypedArray())
    val sim = o.start()
    val land = sim.land; val pl = land.plants; val small = sim.fauna.small; val gs = sim.groups
    val nb = Biome.entries.size; val months = 12; val nv = 8
    // per country, month: 0 tree, 1 shrub, 2 herb, 3 cured area, 4 litter, 5 bones, 6 fuelCover, 7 air °C; weights: area×samples
    val v = Array(nb) { Array(months) { DoubleArray(nv) } }; val w = Array(nb) { DoubleArray(months) }
    repeat(o.years * sim.stepsPerYear) {
        sim.step()
        val m = sim.weather.date.month
        for (p in 0 until land.n) { val c = land.country.kind[p]; val a = land.areaKm2[p].toDouble(); val r = v[c][m]
            val pp = inflation.world.Place(p)
            r[0] += a * pl.tree[p]; r[1] += a * pl.shrub[p]; r[2] += a * pl.herb[p]; if (pl.cured[p]) r[3] += a
            r[4] += a * small.litter[p]; r[5] += a * small.bones[p]; r[6] += a * gs.fuelCover(pp); r[7] += a * sim.weather.temperature[p]
            w[c][m] += a } }
    val names = listOf("trees", "scrub", "grass", "cured", "litter", "bones", "fuelCover", "air °C")
    println("fuel by country over ${o.years} years: kg/m² (cured: share of area; fuelCover 0..1), year | three coldest months")
    println("  %-22s | %s".format("country", names.joinToString(" ") { "%9s".format(it) }))
    for (c in (0 until nb).sortedByDescending { w[it].sum() }) { if (w[c].sum() <= 0.0) continue
        val year = DoubleArray(nv) { k -> (0 until months).sumOf { v[c][it][k] } / w[c].sum() }
        val cold = (0 until months).filter { w[c][it] > 0.0 }.sortedBy { v[c][it][7] / w[c][it] }.take(3)
        val cw = cold.sumOf { w[c][it] }
        val win = DoubleArray(nv) { k -> cold.sumOf { v[c][it][k] } / cw }
        println("  %-22s | %s".format(Biome.entries[c].label, year.joinToString(" ") { "%9.3f".format(it) }))
        println("  %-22s | %s".format("  coldest 3 months", win.joinToString(" ") { "%9.3f".format(it) }))
    }
}

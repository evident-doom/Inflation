package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Phase
import inflation.world.Place

/**
 * Where each plant food goes: over the last year, for each food stock (herbs, browse within reach, fruit, fallen mast, roots,
 * grass seed), the tonnes each phase of the step added to it (+) and took from it (-), summed over all places (a phase that
 * both adds and takes at a place is booked by its net change there, a limit: phases are wrapped as they run, as
 * [ForageBudget] does), for the whole map and for the countries holding most of the land. Then each food's gross additions
 * (all the phases' +) and each phase's share of them taken (-), and what is left standing (end minus start). The phase
 * "residents: ..." lumps every resident kind (see DietByKind for who within it); small life, bands, fire and rot are
 * phases of their own, so a food nobody's phase takes shows as a gross addition with no taker.
 *
 * Usage: food-fates (--world NAME | --load FILE | --seed N ...) [--years N]  (the last year is reported)
 */
fun main(args: Array<String>) {
    val years = args.indexOf("--years").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 1
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--years"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val food = sim.fauna.food; val n = land.n
    val foods = listOf("herbs", "browse", "fruit", "mast", "roots", "grass seed")
    fun stock(i: Int, p: Int): Double = when (i) {
        0 -> land.plants.herb[p].toDouble(); 1 -> land.plants.browse(Place(p)).toDouble()
        2 -> food.fruit[p].toDouble(); 3 -> food.mast[p].toDouble(); 4 -> food.roots[p].toDouble(); else -> food.seeds[p].toDouble() }
    val nf = foods.size
    val nb = inflation.world.Biome.entries.size
    val country = IntArray(n) { land.country.kind[it] }
    val phases = ArrayList<String>()
    // [phase][country][food]: tonnes added, tonnes taken (positive numbers)
    val added = ArrayList<Array<Array<DoubleArray>>>(); val taken = ArrayList<Array<Array<DoubleArray>>>()
    var recording = false
    val before = Array(nf) { DoubleArray(n) }
    fun wrap(list: List<Phase>) {
        @Suppress("UNCHECKED_CAST") val ml = list as MutableList<Phase>
        for (i in ml.indices) {
            val ph = ml[i]
            val idx = phases.indexOf(ph.name).let { if (it >= 0) it else { phases += ph.name; added += Array(nb) { DoubleArray(nf) }; taken += Array(nb) { DoubleArray(nf) }; phases.size - 1 } }
            ml[i] = Phase(ph.name) { w ->
                if (recording) for (f in 0 until nf) for (p in 0 until n) before[f][p] = stock(f, p)
                ph.run(w)
                if (recording) for (f in 0 until nf) for (p in 0 until n) {
                    val d = (stock(f, p) - before[f][p]) * land.areaKm2[p] * 1000.0   // kg/m² x km² x 1000 = tonnes
                    if (d > 0.0) added[idx][country[p]][f] += d else taken[idx][country[p]][f] -= d
                }
            }
        }
    }
    wrap(sim.tickPhases); wrap(sim.slowPhases)
    val start = Array(nf) { DoubleArray(nb) }; val end = Array(nf) { DoubleArray(nb) }; val area = DoubleArray(nb)
    val perYear = sim.stepsPerYear
    for (s in 0 until years * perYear) {
        recording = s >= (years - 1) * perYear
        if (s == (years - 1) * perYear) for (p in 0 until n) { area[country[p]] += land.areaKm2[p].toDouble(); for (f in 0 until nf) start[f][country[p]] += stock(f, p) * land.areaKm2[p] * 1000.0 }
        sim.step()
    }
    for (p in 0 until n) for (f in 0 until nf) end[f][country[p]] += stock(f, p) * land.areaKm2[p] * 1000.0
    val land0 = area.sum()
    val shown = listOf(-1) + inflation.world.Biome.entries.indices.filter { area[it] > 0.05 * land0 }.sortedByDescending { area[it] }
    println("food-fates: last of $years years; tonnes a year over the area shown; + added by a phase, - taken by it; standing = end minus start of the year")
    println("  a phase that adds and takes at a place in one go is booked at its net there, so a take hidden inside a larger add shows smaller than it is")
    for (b in shown) {
        val bs = if (b < 0) (0 until nb).toList() else listOf(b)
        val ar = bs.sumOf { area[it] }
        println()
        println((if (b < 0) "whole map" else inflation.world.Biome.entries[b].label) + " (%.1f%% of land, %.0f km²)".format(100 * ar / land0, ar))
        for (f in 0 until nf) {
            val gross = phases.indices.sumOf { i -> bs.sumOf { added[i][it][f] } }
            val tk = phases.indices.sumOf { i -> bs.sumOf { taken[i][it][f] } }
            val st = bs.sumOf { start[f][it] }; val en = bs.sumOf { end[f][it] }
            println("  %s: gross added %.0f t, taken %.0f t (%.0f%% of added), standing %.0f -> %.0f t".format(foods[f], gross, tk, if (gross > 0) 100 * tk / gross else 0.0, st, en))
            for (i in phases.indices) { val a = bs.sumOf { added[i][it][f] }; val t = bs.sumOf { taken[i][it][f] }
                if (a < 1e-3 * gross.coerceAtLeast(1.0) && t < 1e-3 * gross.coerceAtLeast(1.0)) continue
                println("      %-36s +%10.0f  -%10.0f".format(phases[i], a, t)) }
        }
    }
}

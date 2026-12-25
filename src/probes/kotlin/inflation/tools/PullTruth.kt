package inflation.tools

import inflation.ecology.PlaceRecord
import inflation.ecology.bandPeopleByHex
import inflation.ecology.hexFood
import inflation.ecology.hexFoodNow
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Date

/**
 * Whether what draws bands to a kind of country matches what they get there, and who dies of hunger in it: over [--years]
 * (1 by default), by the country where each band stands, people-weighted: the pull's food a head over need at its hex
 * ([hexFoodNow], what its time is drawn by) and the spreading measure's ([hexFood], what buds and starts go by), against
 * how fed it was by eating ([inflation.ecology.HexGroup.fedByFood]); hunger deaths a 1000 a year by local month of the
 * year (from the start) and by how long the band had stood in that country (under a quarter, a quarter to a year, over a
 * year, there at the start: hunger deaths at a place shared among the bands there by their people); and how bands came
 * into it (new bands, bands already alive). For why people go to the steppe and die there (2026-12-25).
 *
 * Usage: pull-truth (--load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val sim = FaunaCheckOptions.parse((if ("--years" in args) args.toList() else args.toList() + listOf("--years", "1")).toTypedArray()).start()
    val years = args.indexOf("--years").let { if (it >= 0) args[it + 1].toInt() else 1 }
    val land = sim.land; val hw = sim.hw; val gs = sim.groups; val perYear = sim.stepsPerYear
    val nb = Biome.entries.size; val hunger = PlaceRecord.Cause.HUNGER.ordinal
    val rec = PlaceRecord(land.n, sim.fauna.kinds.size).also { sim.fauna.record = it }
    // (Per country: people-steps, pull/need x people, spread/need x people, fedByFood x people, hunger deaths.)
    val v = Array(nb) { DoubleArray(5) }
    // (Per country and month: people-steps, hunger deaths.)
    val month = Array(nb) { Array(12) { DoubleArray(2) } }
    // (Per country and stay bin (0 <13 wk, 1 13-52, 2 >52, 3 there at the start): people-steps, hunger deaths.)
    val stay = Array(nb) { Array(4) { DoubleArray(2) } }
    // (Per country: new bands arriving (first seen there), bands moving in from another country.)
    val came = Array(nb) { DoubleArray(2) }
    val since = HashMap<Int, Int>(); val country = HashMap<Int, Int>()
    for (g in gs.groups) if (g.alive && g.band != null) { since[g.id] = -1; country[g.id] = land.country.kind[g.place.i] }
    val stepWeeks = 52.0 / perYear
    for (step in 0 until years * perYear) {
        sim.step()
        val m = (step % perYear) * 12 / perYear
        val people = gs.bandPeopleByHex()
        val atPlace = HashMap<Int, Double>()
        for (g in gs.groups) if (g.alive && g.band != null) atPlace.merge(g.place.i, g.size.toDouble(), Double::plus)
        for (g in gs.groups) {
            if (!g.alive || g.band == null) continue
            val c = land.country.kind[g.place.i]; val n = g.size.toDouble()
            val was = country.put(g.id, c)
            if (was == null) { came[c][0] += 1.0; since[g.id] = step } else if (was != c) { came[c][1] += 1.0; since[g.id] = step }
            val s0 = since[g.id] ?: step
            val bin = if (s0 < 0) 3 else { val wk = (step - s0) * stepWeeks; if (wk < 13) 0 else if (wk < 52) 1 else 2 }
            val h = hw.placeHex[g.place]; val need = g.species.dailyIntakeKg * Date.DAYS_PER_YEAR
            val head = kotlin.math.max(1f, people[h.i])
            val dead = rec.people[hunger][g.place.i] * n / (atPlace[g.place.i] ?: n)
            val r = v[c]; r[0] += n; r[1] += n * gs.hexFoodNow(g.species, h) / head / need; r[2] += n * gs.hexFood(h) / head / need
            r[3] += n * g.fedByFood; r[4] += dead
            month[c][m][0] += n; month[c][m][1] += dead
            stay[c][bin][0] += n; stay[c][bin][1] += dead
        }
        rec.clear()
    }
    val top = (0 until nb).filter { v[it][0] > 0.0 }.sortedByDescending { v[it][0] }.take(6)
    println("pull-truth over $years years, by kind of country where bands stood (people-weighted)")
    println("  %-24s %9s | %9s %9s %8s | %8s | %7s %7s".format("country", "ppl-yrs", "pull/need", "sprd/need", "fedFood", "hunger‰", "new in", "moved in"))
    for (c in top) { val r = v[c]; val py = r[0] / perYear
        println("  %-24s %9.0f | %9.2f %9.2f %8.3f | %8.1f | %7.0f %7.0f".format(Biome.entries[c].label, py, r[1] / r[0], r[2] / r[0], r[3] / r[0],
            1000.0 * r[4] / py, came[c][0], came[c][1])) }
    println("hunger deaths a 1000 a year by month from the start (people-years in brackets for the first)")
    for (c in top) println("  %-24s ".format(Biome.entries[c].label) + (0 until 12).joinToString(" ") { val a = month[c][it]
        if (a[0] > 0) "%6.0f".format(1000.0 * a[1] / (a[0] / perYear)) else "     -" })
    println("hunger deaths a 1000 a year by time the band had stood in the country: under 13 weeks, 13-52, over 52, there at the start | people-years in each")
    for (c in top) println("  %-24s ".format(Biome.entries[c].label) + (0 until 4).joinToString(" ") { val a = stay[c][it]
        if (a[0] > 0) "%7.1f".format(1000.0 * a[1] / (a[0] / perYear)) else "      -" } + " | " + (0 until 4).joinToString(" ") { "%7.0f".format(stay[c][it][0] / perYear) })
}

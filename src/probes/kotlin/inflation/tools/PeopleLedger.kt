package inflation.tools

import inflation.ecology.FoodFrom
import inflation.ecology.HexWater
import inflation.ecology.PlaceRecord
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * How people live in each kind of country, by where their bands stand, over [--years] (1 by default): people-years;
 * deaths a 1000 people a year by cause ([PlaceRecord], counted where they died); how fed (eating alone, [fedByFood], and
 * after reserves), the share of people-weeks fed under half, fat days; what they ate a head a day by source (kg,
 * [inflation.ecology.Band.foodFrom], sampled monthly); and at the band's hex the fish and the shellfish within reach
 * ([HexWater.fishWithin], kg a day, people-weighted), the share of bands with any of each. For why the closed forest holds
 * as many people a km² as the Mediterranean woodland (forest-share, 2026-12-25).
 *
 * Usage: people-ledger (--load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val sim = FaunaCheckOptions.parse((if ("--years" in args) args.toList() else args.toList() + listOf("--years", "1")).toTypedArray()).start()
    val years = args.indexOf("--years").let { if (it >= 0) args[it + 1].toInt() else 1 }
    val land = sim.land; val hw = sim.hw; val perYear = sim.stepsPerYear
    val nb = Biome.entries.size; val nc = PlaceRecord.Cause.entries.size; val nf = FoodFrom.entries.size
    val rec = PlaceRecord(land.n, sim.fauna.kinds.size).also { sim.fauna.record = it }
    // (Per country: people-steps, fedByFood x people, fed x people, people under half fed, fat x people.)
    val v = Array(nb) { DoubleArray(5) }
    val deaths = Array(nb) { DoubleArray(nc) }
    // (Monthly samples: people, foodFrom x people; fish x people, shellfish x people, bands, bands with fish, bands with shellfish.)
    val diet = Array(nb) { DoubleArray(1 + nf) }
    val water = Array(nb) { DoubleArray(6) }
    val sampleEvery = (perYear / 12).coerceAtLeast(1)
    for (step in 0 until years * perYear) {
        sim.step()
        for (c in 0 until nc) { val a = rec.people[c]; for (p in 0 until land.n) if (a[p] != 0f) deaths[land.country.kind[p]][c] += a[p].toDouble() }
        rec.clear()
        val sample = step % sampleEvery == 0
        for (g in sim.groups.groups) {
            val b = g.band ?: continue
            if (!g.alive) continue
            val c = land.country.kind[g.place.i]; val n = g.size.toDouble()
            val r = v[c]; r[0] += n; r[1] += n * g.fedByFood; r[2] += n * g.fed; if (g.fed < 0.5f) r[3] += n; r[4] += n * g.fat
            if (sample) {
                val d = diet[c]; d[0] += n; for (f in FoodFrom.entries) d[1 + f.ordinal] += n * b.foodFrom[f]
                val h = hw.placeHex[g.place]
                val fish = sim.fauna.water.fishWithin(h, 1f, HexWater.Catch.FISH).toDouble()
                val shell = sim.fauna.water.fishWithin(h, 1f, HexWater.Catch.SHELLFISH).toDouble()
                val w = water[c]; w[0] += n * fish; w[1] += n * shell; w[2] += 1.0; if (fish > 0.0) w[3] += 1.0; if (shell > 0.0) w[4] += 1.0
            }
        }
    }
    val top = (0 until nb).filter { v[it][0] > 0.0 }.sortedByDescending { v[it][0] }
    println("people-ledger over $years years, by kind of country where bands stood")
    println("  %-24s %9s | deaths a 1000 a year: %s | %8s %6s %7s %6s".format("country", "ppl-yrs",
        PlaceRecord.Cause.entries.joinToString(" ") { "%7s".format(it.label.take(7)) }, "fedFood", "fed", "<half", "fat d"))
    for (c in top) {
        val r = v[c]; val py = r[0] / perYear
        println("  %-24s %9.0f | %s | %8.3f %6.3f %7.3f %6.1f".format(Biome.entries[c].label, py,
            deaths[c].joinToString(" ") { "%7.2f".format(1000.0 * it / py) }, r[1] / r[0], r[2] / r[0], r[3] / r[0], r[4] / r[0]))
    }
    println("eaten a head a day, kg (monthly samples, people-weighted): " + FoodFrom.entries.joinToString(" ") { it.label } +
        " | within reach of the band's hex, kg a day: fish, shellfish | share of bands with fish, with shellfish")
    for (c in top) {
        val d = diet[c]; if (d[0] <= 0.0) continue; val w = water[c]
        println("  %-24s %s | %8.1f %8.1f | %5.2f %5.2f".format(Biome.entries[c].label,
            (0 until nf).joinToString(" ") { "%6.3f".format(d[1 + it] / d[0]) }, w[0] / d[0], w[1] / d[0], w[3] / w[2], w[4] / w[2]))
    }
}

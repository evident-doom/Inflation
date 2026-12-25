package inflation.tools

import inflation.ecology.DeathCause
import inflation.ecology.dryAfter
import inflation.ecology.fuelCover
import inflation.ecology.placeHazards
import inflation.ecology.thirstOdds
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * The camp's hazards as the model reckons them, at the band's home camp ([placeHazards] at its place), against the same
 * weighed by where its camps lie ([inflation.ecology.Band.spread]: home at its share, each hex beside at its first place,
 * with the fire it would keep there, [inflation.ecology.HexGroups.fireAt], and no house), by country of the home and cause,
 * deaths per 1000 grown a year; and the hearth's fuel cover likewise. Over [--years] of steps (1 by default). Report only.
 *
 * Usage: hazard-spread (--load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val o = FaunaCheckOptions.parse((if ("--years" in args) args.toList() else args.toList() + listOf("--years", "1")).toTypedArray())
    val sim = o.start()
    val gs = sim.groups; val hw = gs.hw; val hex = gs.hex; val land = sim.land
    val nb = Biome.entries.size; val nc = DeathCause.entries.size
    val home = Array(nb) { DoubleArray(nc) }; val spread = Array(nb) { DoubleArray(nc) }
    val people = DoubleArray(nb); val fuelH = DoubleArray(nb); val fuelS = DoubleArray(nb); val steps = sim.stepsPerYear * o.years
    repeat(steps) {
        sim.step()
        for (g in gs.groups) { val b = g.band ?: continue; if (!g.alive || g.size <= 0) continue
            val h = hw.placeHex[g.place]; if (b.spreadHex != h.i) continue
            val c = land.country.kind[g.place.i]; val n = g.size.toDouble(); people[c] += n
            val atHome = DoubleArray(nc)
            gs.placeHazards(g, g.place, sim.weather, g.fed, gs.thirstOdds(g, g.place, g.dry, gs.dryAfter(g, g.place, g.fed)), 0f, b.fire, b.homeShelter()) { k, a, _ -> atHome[k.ordinal] += a.toDouble() }
            val sh = b.spread.home.toDouble(); var wsum = sh
            val mixed = DoubleArray(nc) { atHome[it] * sh }
            var fmix = sh * gs.fuelCover(g.place)
            for (d in 0 until 6) { val s = b.spread[d].toDouble(); if (s <= 0.0) continue
                val q = hex.neighbour(h, d); if (q.none || hw.placesOf(q).isEmpty()) continue
                val p = hw.firstPlaceIn(q); wsum += s; fmix += s * gs.fuelCover(p)
                gs.placeHazards(g, p, sim.weather, g.fed, gs.thirstOdds(g, p, g.dry, gs.dryAfter(g, p, g.fed)), 0f, gs.fireAt(g, b, p), 0f) { k, a, _ -> mixed[k.ordinal] += s * a } }
            for (k in 0 until nc) { home[c][k] += n * atHome[k]; spread[c][k] += n * mixed[k] / wsum }
            fuelH[c] += n * gs.fuelCover(g.place); fuelS[c] += n * fmix / wsum } }
    val perYear = sim.stepsPerYear.toDouble()
    println("hazard spread over ${o.years} years: deaths per 1000 grown a year, reckoned at the home camp -> weighed over the spread's camps; fuel cover likewise")
    for (c in (0 until nb).sortedByDescending { people[it] }) { val n = people[c]; if (n <= 0.0) continue
        val parts = (0 until nc).filter { home[c][it] / n * perYear * 1000 >= 0.05 || spread[c][it] / n * perYear * 1000 >= 0.05 }
            .joinToString(", ") { "%s %.2f -> %.2f".format(DeathCause.entries[it].name.lowercase(), home[c][it] / n * perYear * 1000, spread[c][it] / n * perYear * 1000) }
        println("  %-22s | fuel %.2f -> %.2f | %s".format(Biome.entries[c].label, fuelH[c] / n, fuelS[c] / n, parts)) }
}

package inflation.tools

import inflation.ecology.Catalogue
import inflation.ecology.bandPeopleByHex
import inflation.ecology.fuelCover
import inflation.ecology.hexFoodNow
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Hex

/**
 * What a band would gain by moving its home, against what its spread already reaches: by the country of its home, over
 * [--years] of steps (1 by default), sampled each month. For each band at home: its time away from its home hex
 * ([inflation.ecology.Band.spread]); the camp's conditions (hearth fuel cover, km to water, air °C) at home against the
 * hexes beside weighted by its time there, since the camp's fuel, water, air and hazards are reckoned at home whatever the
 * spread; and food a head now ([hexFoodNow] over the people living there and the band's own) at home, the best hex beside
 * (in reach), and the best hex two out (out of reach, where a home move would bring it), and the share of band-months where
 * that best two out beats the best in reach by 25% or more. Report only.
 *
 * Usage: reach-gain (--load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val o = FaunaCheckOptions.parse((if ("--years" in args) args.toList() else args.toList() + listOf("--years", "1")).toTypedArray())
    val sim = o.start()
    val gs = sim.groups; val hw = gs.hw; val hex = gs.hex; val land = sim.land
    val nb = Biome.entries.size; val nv = 14
    // 0 band-months, 1 away, 2 fuel home, 3 fuel away-weighted, 4 water km home, 5 water away, 6 air home, 7 air away,
    // 8 food/head home, 9 best beside, 10 best two out, 11 two-out beats reach by 25%, 12 weight of away (for means), 13 people
    val v = Array(nb) { DoubleArray(nv) }
    var lastMonth = -1
    repeat(o.years * sim.stepsPerYear) {
        sim.step()
        val m = sim.weather.date.month; if (m == lastMonth) return@repeat; lastMonth = m
        val people = gs.bandPeopleByHex()
        val food = HashMap<Int, Float>()
        fun foodAt(h: Hex) = food.getOrPut(h.i) { gs.hexFoodNow(Catalogue.HUMAN, h) }
        for (g in gs.groups) { val b = g.band ?: continue; if (!g.alive || g.size <= 0) continue
            val h = hw.placeHex[g.place]; if (b.spreadHex != h.i) continue
            val c = land.country.kind[g.place.i]; val r = v[c]; val own = g.size.toFloat()
            r[0] += 1.0; r[13] += own.toDouble()
            val away = 1f - b.spread.home; r[1] += away
            r[2] += gs.fuelCover(g.place); r[4] += land.drink.waterKm[g.place.i]; r[6] += sim.weather.temperature[g.place.i]
            var wsum = 0.0; var fA = 0.0; var wA = 0.0; var aA = 0.0
            val home = foodAt(h) / maxOf(own, people[h.i])
            var bestBeside = 0f
            val seen = hashSetOf(h); val ring1 = hex.nextRing(listOf(h), seen)
            for (d in 0 until 6) { val q = hex.neighbour(h, d); if (q.none || hw.placesOf(q).isEmpty()) continue
                val p = hw.firstPlaceIn(q); val s = b.spread[d].toDouble()
                wsum += s; fA += s * gs.fuelCover(p); wA += s * land.drink.waterKm[p.i]; aA += s * sim.weather.temperature[p.i]
                bestBeside = maxOf(bestBeside, foodAt(q) / (people[q.i] + own)) }
            if (wsum > 0.0) { r[3] += fA / wsum * away; r[5] += wA / wsum * away; r[7] += aA / wsum * away; r[12] += away }
            var bestTwo = 0f
            for (q in hex.nextRing(ring1, seen)) { if (q.none || hw.placesOf(q).isEmpty()) continue; bestTwo = maxOf(bestTwo, foodAt(q) / (people[q.i] + own)) }
            r[8] += home; r[9] += bestBeside; r[10] += bestTwo
            if (bestTwo > 1.25f * maxOf(home, bestBeside)) r[11] += 1.0 } }
    println("reach gain over ${o.years} years, monthly: country | band-months, people a band | away from home | fuel cover home / where away | km to water home / away | air °C home / away | food a head now: home, best beside, best two out | two out beats reach by 25%")
    for (c in (0 until nb).sortedByDescending { v[it][0] }) { val r = v[c]; val n = r[0]; if (n < 12) continue; val wa = r[12].coerceAtLeast(1e-9)
        println("  %-22s | %6.0f %5.1f | %4.0f%% | %5.2f / %5.2f | %5.1f / %5.1f | %5.1f / %5.1f | %7.0f %7.0f %7.0f | %4.0f%%".format(Biome.entries[c].label,
            n, r[13] / n, 100 * r[1] / n, r[2] / n, r[3] / wa, r[4] / n, r[5] / wa, r[6] / n, r[7] / wa, r[8] / n, r[9] / n, r[10] / n, 100 * r[11] / n)) }
}

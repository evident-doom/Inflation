package inflation.tools

import inflation.ecology.Catalogue
import inflation.ecology.hexFood
import inflation.ecology.hexFoodNow
import inflation.ecology.hexSuit
import inflation.ecology.placeFood
import inflation.ecology.GAME_OF_FORAGE
import inflation.ecology.ROOTS_TAKEN
import inflation.world.Place
import inflation.ecology.wantsFood
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * How bands fill each kind of country, from a save as it stands (after [--years] of steps, 0 by default): for each kind of
 * country (of a hex's first place): its land hexes, those with a band and their bands and people; people a held hex; the
 * share of held hexes whose bands want for food ([wantsFood]); the food a budding band weighs ([hexFood], kg a year: game of
 * forage, roots, fish) and the food the drift weighs now ([hexFoodNow]), held hexes against empty; the hexes' suiting
 * ([hexSuit], km²); and for the empty hexes the share beside a held one (where buds go first), and their mean steps to the
 * nearest held hex.
 *
 * Usage: hex-occupancy (--load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val o = FaunaCheckOptions.parse((if ("--years" in args) args.toList() else args.toList() + listOf("--years", "0")).toTypedArray())
    val sim = o.start()
    repeat(o.years * sim.stepsPerYear) { sim.step() }
    val gs = sim.groups; val land = sim.land; val hw = gs.hw; val hex = gs.hex
    val nb = Biome.entries.size
    val people = FloatArray(hex.size); val bands = IntArray(hex.size); val wanting = BooleanArray(hex.size)
    for (g in gs.groups) if (g.alive && g.band != null) { val h = hw.placeHex[g.place].i; people[h] += g.size.toFloat(); bands[h]++; if (wantsFood(g)) wanting[h] = true }
    // (Steps from each hex to the nearest held hex, over land hexes.)
    val dist = IntArray(hex.size) { -1 }; val queue = ArrayDeque<inflation.world.Hex>()
    for (h in hex.all) if (people[h.i] > 0f) { dist[h.i] = 0; queue.addLast(h) }
    while (queue.isNotEmpty()) { val h = queue.removeFirst()
        for (d in 0 until 6) { val q = hex.neighbour(h, d); if (q.none || dist[q.i] >= 0 || hw.placesOf(q).isEmpty()) continue; dist[q.i] = dist[h.i] + 1; queue.addLast(q) } }
    // per country: 0 hexes, 1 held, 2 bands, 3 people, 4 wanting, 5 food held, 6 food empty, 7 now held, 8 now empty, 9 suit held, 10 suit empty, 11 empty beside, 12 dist sum, 13 dist n, 14 empty beside same-country band
    val v = Array(nb) { DoubleArray(15) }
    // per country, held hexes: the bud measure's parts, kg a year: game of forage, roots, fish; and what it leaves out: mast made, seed fallen, fruit made
    val parts = Array(nb) { DoubleArray(6) }
    for (h in hex.all) { val ps = hw.placesOf(h); if (ps.isEmpty()) continue
        val c = land.country.kind[hw.firstPlaceIn(h).i]; val r = v[c]
        val food = gs.hexFood(h).toDouble(); val now = gs.hexFoodNow(Catalogue.HUMAN, h).toDouble(); val suit = gs.hexSuit(Catalogue.HUMAN, h).toDouble()
        r[0] += 1.0
        run { val pp = parts[c]; var game = 0.0; var roots = 0.0; var placed = 0.0
            for (pi in ps) { val m2 = land.areaKm2[pi] * 1e6; game += land.palatable[pi] * (land.plants.herb[pi] + land.plants.shrub[pi]) * m2 * GAME_OF_FORAGE
                roots += sim.fauna.food.roots[pi] * m2 * ROOTS_TAKEN; placed += gs.placeFood(Place(pi))
                pp[3] += sim.fauna.food.mastMade[pi] * m2; pp[4] += sim.fauna.food.seedMade[pi] * m2; pp[5] += sim.fauna.food.fruitMade[pi] * m2 }
            pp[0] += game; pp[1] += roots; pp[2] += food - placed }
        if (people[h.i] > 0f) { r[1] += 1.0; r[2] += bands[h.i].toDouble(); r[3] += people[h.i].toDouble(); if (wanting[h.i]) r[4] += 1.0; r[5] += food; r[7] += now; r[9] += suit }
        else { r[6] += food; r[8] += now; r[10] += suit
            if (dist[h.i] == 1) { r[11] += 1.0
                if ((0 until 6).any { d -> val q = hex.neighbour(h, d); !q.none && people[q.i] > 0f && hw.placesOf(q).isNotEmpty() && land.country.kind[hw.firstPlaceIn(q).i] == c }) r[14] += 1.0 }
            if (dist[h.i] > 0) { r[12] += dist[h.i].toDouble(); r[13] += 1.0 } } }
    println("hex-occupancy after ${o.years} years: country | hexes, held, bands, people | people a held hex | held wanting food | hexFood kg a year held / empty | hexFoodNow held / empty | suit km² held / empty | empty beside a held hex (of them beside one of this country) | mean steps from empty to held")
    for (c in (0 until nb).sortedByDescending { v[it][3] }) { val r = v[c]; if (r[0] < 5.0) continue
        val held = r[1].coerceAtLeast(1.0); val empty = (r[0] - r[1]).coerceAtLeast(1.0)
        println("  %-22s | %5.0f %5.0f %5.0f %6.0f | %5.1f | %3.0f%% | %8.0f / %8.0f | %6.0f / %6.0f | %5.1f / %5.1f | %3.0f%% (%3.0f%%) | %4.1f".format(Biome.entries[c].label,
            r[0], r[1], r[2], r[3], r[3] / held, 100 * r[4] / held, r[5] / held, r[6] / empty, r[7] / held, r[8] / empty, r[9] / held, r[10] / empty,
            100 * r[11] / empty, 100 * r[14] / empty, r[12] / r[13].coerceAtLeast(1.0)))
    }
    println("hex food by part, all hexes, kg a hex a year: country | counted: game of forage, roots, fish | left out: mast made, seed fallen, fruit made")
    for (c in (0 until nb).sortedByDescending { v[it][3] }) { val r = v[c]; if (r[0] < 5.0) continue; val p = parts[c]; val n = r[0]
        println("  %-22s | %8.0f %8.0f %8.0f | %9.0f %8.0f %8.0f".format(Biome.entries[c].label, p[0] / n, p[1] / n, p[2] / n, p[3] / n, p[4] / n, p[5] / n)) }
}

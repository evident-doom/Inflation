package inflation.tools

import inflation.ecology.Catalogue
import inflation.ecology.SeasonFood
import inflation.ecology.hexFoodNow
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * Where bands' homes go, and what drew them, over a run (every step): each camp moved whole to another hex
 * ([inflation.ecology.HexGroups.homeTrace]), as a bud (a band made this step: split off, budded out, seeped) or a drift
 * (a band that was there before: its home following its time, [inflation.ecology.moveCamps]), by the country it left and
 * the country it went to ([inflation.world.HexCountry.kind] of the hexes' first places). For each: moves and people, and
 * the hexes' food as the drift weighs it ([inflation.ecology.hexFoodNow], by food: [SeasonFood]) and the people
 * already living in each (at the step's start), left against taken, means over the moves.
 *
 * Usage: home-moves (--load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val sim = FaunaCheckOptions.parse(args).start()
    val gs = sim.groups; val land = sim.land; val hw = gs.hw
    val nb = Biome.entries.size; val nf = SeasonFood.entries.size
    // per (kind of move, from, to): 0 moves, 1 people, 2 people in from, 3 in to, then food left by food (nf), taken by food (nf), food left and taken in all
    val width = 6 + 2 * nf
    val by = HashMap<Int, DoubleArray>()
    var known = HashSet<Int>(); var peopleAt = FloatArray(0)
    gs.homeTrace = { g, from, to -> synchronized(by) {
        val kind = if (g.id in known) 0 else 1
        val fc = land.country.kind[hw.firstPlaceIn(from).i]; val tc = land.country.kind[hw.firstPlaceIn(to).i]
        val a = by.getOrPut((kind * nb + fc) * nb + tc) { DoubleArray(width) }
        val pf = FloatArray(nf); val pt = FloatArray(nf)
        val fromAll = gs.hexFoodNow(Catalogue.HUMAN, from, pf); val toAll = gs.hexFoodNow(Catalogue.HUMAN, to, pt); a[4 + 2 * nf] += fromAll.toDouble(); a[5 + 2 * nf] += toAll.toDouble()
        a[0] += 1.0; a[1] += g.size.toDouble(); a[2] += peopleAt[from.i].toDouble(); a[3] += peopleAt[to.i].toDouble()
        for (k in 0 until nf) { a[4 + k] += pf[k].toDouble(); a[4 + nf + k] += pt[k].toDouble() }
    } }
    val years = args.indexOf("--years").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 1
    repeat(years * sim.stepsPerYear) {
        known = HashSet<Int>().also { k -> for (g in gs.groups) if (g.alive && g.band != null) k += g.id }
        peopleAt = FloatArray(gs.hex.size).also { p -> for (g in gs.groups) if (g.alive && g.band != null) p[hw.placeHex[g.place].i] += g.size.toFloat() }
        sim.step()
    }
    println("home-moves over $years years: kind, from -> to: moves, people; people living in the hex left / taken; food as the drift weighs it, left -> taken (" +
        SeasonFood.entries.joinToString(", ") { it.name.lowercase() } + ")")
    for (kind in 0..1) for ((key, a) in by.entries.filter { it.key / (nb * nb) == kind }.sortedByDescending { it.value[1] }) {
        if (a[1] < 30.0) continue
        val fc = key / nb % nb; val tc = key % nb; val n = a[0]
        fun tot(off: Int) = (0 until nf).sumOf { a[off + it] } / n
        println("  %-5s %-22s -> %-22s %4.0f %6.0f | %5.1f / %5.1f | %7.0f -> %7.0f (%s)".format(if (kind == 0) "drift" else "bud",
            Biome.entries[fc].label, Biome.entries[tc].label, n, a[1], a[2] / n, a[3] / n, tot(4), tot(4 + nf),
            (0 until nf).joinToString(" ") { "%.0f>%.0f".format(a[4 + it] / n, a[4 + nf + it] / n) }))
    }
}

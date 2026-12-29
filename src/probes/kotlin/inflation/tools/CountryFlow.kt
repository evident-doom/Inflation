package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * Where bands and their people go between kinds of country over a run, every step: for each kind of country (that of the
 * place a band's home is at), the people at the start and the end, and what made the difference:
 * - homes that drifted into another kind of country (bands and people, from where to where, and in which month);
 * - bands that came to be there (budded or split off: bands not there the step before);
 * - bands that ceased (died out or joined another), and their people at the step before;
 * - the rest: births less deaths, and households moving between bands, within bands that stayed.
 * For whether the seasonal spread (docs/design/seasonal-spread.md) moves bands or kills them.
 *
 * Usage: country-flow (--world NAME | --load FILE | --seed N ...) [--years N] [--replicate R]
 */
fun main(args: Array<String>) {
    val o = FaunaCheckOptions.parse(args)
    val sim = o.start()
    val land = sim.land; val perYear = sim.stepsPerYear
    val nb = Biome.entries.size
    data class Seen(val c: Int, val size: Int, val hex: Int)
    fun now(): HashMap<Int, Seen> {
        val m = HashMap<Int, Seen>()
        for (g in sim.groups.groups) if (g.alive && g.band != null) m[g.id] = Seen(land.country.kind[g.place.i], g.size, sim.hw.placeHex[g.place].i)
        return m
    }
    // (Each band made during the run: its country, step, people, whether its hex held no band the step before (budded out),
    // and its parent's country (the band that shrank most nearly by its people that step, if any): for its fate 2 years on.)
    data class Born(val c: Int, val step: Int, val size: Int, val empty: Boolean, val parent: Int)
    val born = HashMap<Int, Born>()
    // ([parent country][bud country] buds into empty hexes, people.)
    val budMatrix = Array(nb) { DoubleArray(nb) }
    // (By country and empty/in place: buds judged 2 years on, alive, and their people then and at the start.)
    val judged = Array(nb) { DoubleArray(2) }; val alive2 = Array(nb) { DoubleArray(2) }; val people0 = Array(nb) { DoubleArray(2) }; val people2 = Array(nb) { DoubleArray(2) }
    var last = now()
    val start = DoubleArray(nb); for (s in last.values) start[s.c] += s.size.toDouble()
    val startBands = DoubleArray(nb); for (s in last.values) startBands[s.c] += 1.0
    // ([from][to] bands and people whose home drifted; [country][month] people drifted out of it.)
    val moveBands = Array(nb) { DoubleArray(nb) }; val movePeople = Array(nb) { DoubleArray(nb) }
    val outByMonth = Array(nb) { DoubleArray(12) }
    val newBands = DoubleArray(nb); val newPeople = DoubleArray(nb)
    val goneBands = DoubleArray(nb); val gonePeople = DoubleArray(nb)
    val rest = DoubleArray(nb)
    val years = o.years
    for (step in 0 until years * perYear) {
        sim.step()
        val month = sim.weather.date.month.coerceIn(0, 11)
        val cur = now()
        val heldHex = HashSet<Int>(); for (s in last.values) heldHex += s.hex
        val shrunk = last.filter { (id, w) -> (cur[id]?.size ?: 0) < w.size }
        for ((id, s) in cur) {
            val was = last[id]
            if (was == null) {
                newBands[s.c] += 1.0; newPeople[s.c] += s.size.toDouble()
                val par = shrunk.minByOrNull { (pid, w) -> kotlin.math.abs((w.size - (cur[pid]?.size ?: 0)) - s.size) }?.value?.c ?: -1
                val empty = s.hex !in heldHex
                born[id] = Born(s.c, step, s.size, empty, par)
                if (empty && par >= 0) budMatrix[par][s.c] += s.size.toDouble()
                continue
            }
            if (was.c != s.c) {
                moveBands[was.c][s.c] += 1.0; movePeople[was.c][s.c] += was.size.toDouble(); outByMonth[was.c][month] += was.size.toDouble()
                rest[s.c] += (s.size - was.size).toDouble()
            } else rest[s.c] += (s.size - was.size).toDouble()
        }
        for ((id, was) in last) if (id !in cur) { goneBands[was.c] += 1.0; gonePeople[was.c] += was.size.toDouble() }
        last = cur
        for ((id, b) in born.entries.toList()) if (step - b.step >= 2 * perYear) {
            val e = if (b.empty) 0 else 1; val now2 = cur[id]
            judged[b.c][e] += 1.0; people0[b.c][e] += b.size.toDouble()
            if (now2 != null) { alive2[b.c][e] += 1.0; people2[b.c][e] += now2.size.toDouble() }
            born.remove(id)
        }
        if ((step + 1) % perYear == 0) {
            val p = DoubleArray(nb); for (s in cur.values) p[s.c] += s.size.toDouble()
            println("year %d people by country: ".format((step + 1) / perYear) + (0 until nb).filter { p[it] > 0 || start[it] > 0 }
                .sortedByDescending { start[it] }.joinToString(", ") { "%s %.0f".format(Biome.entries[it].label, p[it]) })
        }
    }
    val end = DoubleArray(nb); val endBands = DoubleArray(nb); for (s in last.values) { end[s.c] += s.size.toDouble(); endBands[s.c] += 1.0 }
    val shown = (0 until nb).filter { start[it] > 0 || end[it] > 0 }.sortedByDescending { start[it] }
    println("country-flow over $years years: people (bands): start, end; homes drifted in, out; new bands; bands ceased; births less deaths and households moving, within bands")
    for (c in shown) {
        val inP = (0 until nb).sumOf { movePeople[it][c] }; val outP = movePeople[c].sum()
        val inB = (0 until nb).sumOf { moveBands[it][c] }; val outB = moveBands[c].sum()
        println("  %-24s %6.0f (%4.0f) -> %6.0f (%4.0f) | drift in %6.0f (%4.0f) out %6.0f (%4.0f) | new %6.0f (%4.0f) | ceased %6.0f (%4.0f) | within %+7.0f".format(
            Biome.entries[c].label, start[c], startBands[c], end[c], endBands[c], inP, inB, outP, outB, newPeople[c], newBands[c], gonePeople[c], goneBands[c], rest[c]))
    }
    println("homes drifted, people, from (rows) to (columns): " + shown.joinToString(" | ") { Biome.entries[it].label })
    for (c in shown) println("  %-24s ".format(Biome.entries[c].label) + shown.joinToString(" ") { "%6.0f".format(movePeople[c][it]) })
    println("people whose home drifted out, by month (months from the winter solstice):")
    for (c in shown) if (outByMonth[c].sum() > 0) println("  %-24s ".format(Biome.entries[c].label) + outByMonth[c].joinToString(" ") { "%5.0f".format(it) })
    println("bands made, 2 years on (into an empty hex | in a held hex): bands judged, share alive, people then over people at the start (the dead counted 0)")
    for (c in shown) if (judged[c].sum() > 0) println("  %-24s ".format(Biome.entries[c].label) + (0..1).joinToString(" | ") { e ->
        "%4.0f, %3.0f%%, %.2f".format(judged[c][e], 100 * alive2[c][e] / judged[c][e].coerceAtLeast(1.0), people2[c][e] / people0[c][e].coerceAtLeast(1.0)) })
    println("buds into empty hexes, people, parent's country (rows) to bud's (columns): " + shown.joinToString(" | ") { Biome.entries[it].label })
    for (c in shown) println("  %-24s ".format(Biome.entries[c].label) + shown.joinToString(" ") { "%6.0f".format(budMatrix[c][it]) })
}

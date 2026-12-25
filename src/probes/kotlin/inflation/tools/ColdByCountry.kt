package inflation.tools

import inflation.ecology.Tool
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * Why bands die of exposure, by kind of country and month, over [--years] of steps (1 by default): people-weighted, each
 * step after it ran, the air at their camps (mean, night, wind m/s, wet), the fire they kept ([inflation.ecology.Band.fire]),
 * the hearth's wood against its want ([inflation.ecology.Band.hearthWood]), their shelters, houses ([inflation.ecology.Band.homeShelter])
 * and clothes; and the week's odds of dying of exposure ([inflation.ecology.Band.warmth]) as they were, with a whole cooking fire
 * (fire 1), and with a whole fire and thatched shelters (shelter 1.5). Report only.
 *
 * Usage: cold-by-country (--load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val o = FaunaCheckOptions.parse((if ("--years" in args) args.toList() else args.toList() + listOf("--years", "1")).toTypedArray())
    val sim = o.start()
    val gs = sim.groups; val land = sim.land
    val nb = Biome.entries.size; val nv = 13
    // 0 people, 1 air, 2 night, 3 wind, 4 wet, 5 fire, 6 hearthWood, 7 shelter, 8 home, 9 clothes, 10 odds, 11 odds fire 1, 12 odds fire 1 + shelter 1.5
    val v = Array(nb) { Array(12) { DoubleArray(nv) } }
    repeat(o.years * sim.stepsPerYear) {
        sim.step()
        val m = sim.weather.date.month
        for (g in gs.groups) { val b = g.band ?: continue; if (!g.alive || g.size <= 0) continue
            val c = land.country.kind[g.place.i]; val r = v[c][m]; val n = g.size.toDouble()
            val air = gs.airAt(g.place, sim.weather); val home = b.homeShelter()
            r[0] += n; r[1] += n * air.meanC; r[2] += n * air.nightC; r[3] += n * air.windMs; r[4] += n * air.wet
            r[5] += n * b.fire; r[6] += n * b.hearthWood; r[7] += n * b.shelter; r[8] += n * home; r[9] += n * b.has(Tool.CLOTHES)
            r[10] += n * b.warmth(air, b.fire, home, gs.days).odds
            r[11] += n * b.warmth(air, maxOf(1f, b.fire), home, gs.days).odds
            r[12] += n * b.warmth(air, maxOf(1f, b.fire), home, gs.days, maxOf(1.5f, b.shelter)).odds } }
    val names = listOf("people", "air", "night", "wind", "wet", "fire", "hearth", "shelter", "house", "clothes", "odds‰", "fire1‰", "+thatch‰")
    println("cold by country over ${o.years} years, by month (people-weighted means; odds: deaths of exposure a week per 1000)")
    for (c in (0 until nb).sortedByDescending { k -> v[k].sumOf { it[0] } }) { if (v[c].sumOf { it[0] } <= 0.0) continue
        println("  ${Biome.entries[c].label}: " + names.joinToString(" ") { "%8s".format(it) })
        for (m in 0 until 12) { val r = v[c][m]; if (r[0] <= 0.0) continue; val n = r[0]
            println("    month %2d %8.0f ".format(m, n / sim.stepsPerYear * 12 / o.years) + (1 until nv).joinToString(" ") { k -> "%8.2f".format(r[k] / n * (if (k >= 10) 1000 else 1)) }) } }
}

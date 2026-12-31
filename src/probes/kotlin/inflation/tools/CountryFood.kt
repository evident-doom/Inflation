package inflation.tools

import inflation.ecology.Catalogue
import inflation.ecology.climateSuits
import inflation.ecology.suits
import inflation.ecology.usualTether
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Place

/**
 * What each kind of country offers people, from a saved world as it stands: area; people per 1000 km²; the year's
 * fruit, mast and roots made (kg/km² a year, [inflation.ecology.HexFood.fruitMade] and the rest); the herb layer
 * standing and the canopy; the game people can catch (kg/km²); and how the place suits people
 * ([inflation.ecology.startWeight]'s parts: ground, climate, water). Area-weighted means. For why the forest draws
 * people (docs/design/natufian-country.md: closed forest gave less food at ground level).
 *
 * Usage: country-food (--world NAME | --load FILE | --seed N ...) [--years N: steps N years first, 0 by default]
 */
fun main(args: Array<String>) {
    val o = FaunaCheckOptions.parse((if ("--years" in args) args.toList() else args.toList() + listOf("--years", "0")).toTypedArray())
    val sim = o.start()
    repeat(o.years * sim.stepsPerYear) { sim.step() }
    val land = sim.land; val fauna = sim.fauna; val food = fauna.food; val h = Catalogue.HUMAN
    val nb = Biome.entries.size
    // (Per country: area, people, fruit, mast, roots, herb, canopy, game, ground, climate, water.)
    val v = Array(nb) { DoubleArray(13) }
    for (pi in 0 until land.n) {
        val p = Place(pi); val c = land.country.kind[pi]; val a = land.areaKm2[pi].toDouble(); if (a <= 0.0) continue
        val r = v[c]
        r[0] += a
        r[2] += a * food.fruitMade[pi] * 1e6; r[3] += a * food.mastMade[pi] * 1e6; r[4] += a * food.rootsMade[pi] * 1e6
        r[5] += a * land.plants.herb[pi]; r[6] += a * land.plants.canopy(p)
        r[7] += a * sim.groups.preyHere(h, p)
        r[11] += a * food.cereal[pi]; r[12] += a * inflation.ecology.HexFood.GRAIN_SHARE * food.cereal[pi] * land.plants.herb[pi] * 1e6
        r[8] += a * fauna.suits(h, p); r[9] += a * fauna.climateSuits(h, p); r[10] += a * fauna.usualTether(h, p)
    }
    for (g in sim.groups.groups) if (g.alive && g.band != null) v[land.country.kind[g.place.i]][1] += g.size.toDouble()
    val land0 = (0 until nb).sumOf { v[it][0] }
    println("country-food, per kind of country (area-weighted): land share; people per 1000 km²; fruit, mast, roots made kg/km² a year; herb kg/m²; canopy; game people catch kg/km²; suits people: ground, climate, water")
    for (c in (0 until nb).sortedByDescending { v[it][0] }) {
        val r = v[c]; val a = r[0]; if (a <= 0.0) continue
        println("  %-24s %4.0f%% %6.1f | fruit %6.0f mast %6.0f roots %6.0f | herb %.3f canopy %.2f | game %5.0f | cereal %.3f grain %5.0f | ground %.2f climate %.2f water %.2f".format(
            Biome.entries[c].label, 100 * a / land0, 1000 * r[1] / a, r[2] / a, r[3] / a, r[4] / a, r[5] / a, r[6] / a, r[7] / a, r[11] / a, r[12] / a, r[8] / a, r[9] / a, r[10] / a))
    }
}

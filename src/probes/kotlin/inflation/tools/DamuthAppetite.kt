package inflation.tools

import inflation.ecology.madeFor
import inflation.ecology.usualAt
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Place

/**
 * Whether the plant-eaters' usual numbers eat what the land grows: by kind of country now, what it grows a year of each
 * plant food (g/m², [inflation.world.HexPlants.grassMade] ...), and per plant-eater its heads a km² as they stand, at its
 * usual numbers at the place ([inflation.ecology.HexFauna.usualAt]) and at its catalogue / Damuth density alone, with the
 * dry matter a year those heads would eat (g/m²) against what the place grows of its own foods ([madeFor]). Damuth's
 * densities are the field's: at them real plant-eaters eat a real share of the growth, so a small share here means the
 * growth, the intake or the usual numbers are off.
 *
 * Usage: damuth-appetite (--world NAME | --load FILE | --seed N ...) [--weeks N]
 */
fun main(args: Array<String>) {
    val weeks = args.indexOf("--weeks").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 1
    val rest = args.toMutableList().also { l -> val j = l.indexOf("--weeks"); if (j >= 0) { l.removeAt(j); l.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    repeat(weeks) { sim.step() }
    val land = sim.land; val f = sim.fauna; val pl = land.plants; val food = f.food
    val eaters = f.kinds.indices.filter { !f.kinds[it].carnivore && f.kinds[it].diet.plants > 0f }
    val biomes = Biome.entries
    println("damuth-appetite: after $weeks weeks, made known ${pl.madeYears} / ${food.madeYears} years")
    for (b in biomes.indices) {
        val ps = (0 until land.n).filter { land.country.kind[it] == b }
        if (ps.isEmpty()) continue
        val area = ps.sumOf { land.areaKm2[it].toDouble() }
        if (area < 1000.0) continue
        fun mean(v: (Int) -> Double) = ps.sumOf { land.areaKm2[it] * v(it) } / area
        // (Made a year, g/m².)
        val g = mean { pl.grassMade[it] * 1000.0 }; val br = mean { pl.browseMade[it] * 1000.0 }
        val fr = mean { food.fruitMade[it] * 1000.0 }; val ma = mean { food.mastMade[it] * 1000.0 }; val ro = mean { food.rootsMade[it] * 1000.0 }
        val herbStand = mean { pl.herb[it] * land.palatable[it] * 1000.0 }
        println()
        println("${biomes[b].name} ${"%.0f".format(area)} km²: grows a year, g/m²: edible grass %.1f, browse %.1f, fruit %.1f, mast %.1f, roots %.1f; edible herbs standing now %.1f".format(g, br, fr, ma, ro, herbStand))
        println("   kind           heads now  usualAt  catalogue | eats g/m²/yr: now  at usualAt  at 4x usualAt | its foods made  share eaten now / at usualAt")
        var now = 0.0; var atU = 0.0
        for (k in eaters) {
            val s = f.kinds[k]
            val h = mean { (f.adults[k][it] + 0.5f * f.young[k][it]).toDouble() }
            val u = mean { f.usualAt(k, Place(it)).toDouble() }
            val eat = s.dailyIntakeKg * 365.0 * 1e-3
            val made = mean { f.madeFor(s, Place(it)) * 1000.0 }
            now += h * eat; atU += u * eat
            if (h < 1e-3 && u < 1e-3) continue
            println("   %-14s %9.3f %8.3f %9.3f | %8.2f %10.2f %14.2f | %14.1f %10.3f / %.3f".format(s.name, h, u, f.usual[k], h * eat, u * eat, 4 * u * eat, made, h * eat / made, u * eat / made))
        }
        val all = g + br + fr + ma + ro
        println("   all plant-eaters eat %.1f g/m²/yr now, %.1f at their usualAt, %.1f at 4x; the land grows %.1f of their foods: %.0f%% / %.0f%% / %.0f%%".format(now, atU, 4 * atU, all, 100 * now / all, 100 * atU / all, 400 * atU / all))
    }
}

package inflation.tools

import inflation.ecology.holdersAt
import inflation.ecology.preyBiomass
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Place

/**
 * Why each hunter stands where it does, by kind of country as it is now ([inflation.world.HexCountry.kind]), over the
 * last year, sampled every step: its share of its heads there (residents, and packs at the place each stands); its
 * heads/km² over the country; what its territories hold there ([holdersAt]: by the yield of its foods there,
 * [inflation.ecology.HexFauna.yieldMean]), heads/km² over the country, and its heads against that; the share of its heads past it
 * (fighting); how fed it is there; the game of its size there ([preyBiomass], kg/km²); and the yield its territories are
 * sized by, kg/km² a year. Then each country's plant-eaters, kg/km². So: where a hunter is thin, whether it is held by
 * the room its food gives there (heads at the holders) or by something else (heads under them).
 *
 * Usage: hunters-by-country (--world NAME | --load FILE | --seed N ...) [--years N]  (the last year is reported)
 */
fun main(args: Array<String>) {
    val years = args.indexOf("--years").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 1
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--years"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n
    val kinds = fauna.kinds
    val hunters = kinds.indices.filter { kinds[it].carnivore && !kinds[it].human }
    val nb = Biome.entries.size
    // [kind][country]: 0 resident heads, 1 group heads, 2 holders x km², 3 heads past holders, 4 heads x fed, 5 heads x game kg/km², 6 yield x km², 7 game x km²
    val acc = Array(kinds.size) { Array(nb) { DoubleArray(8) } }
    // (Summed over the year's steps, as the heads are: their ratios are the year's means.)
    val area = DoubleArray(nb); val eatersKg = DoubleArray(nb)
    val groupHeads = Array(kinds.size) { DoubleArray(n) }
    val perYear = sim.stepsPerYear; val total = years * perYear
    for (step in 0 until total) {
        sim.step()
        if (step < total - perYear) continue
        for (row in groupHeads) java.util.Arrays.fill(row, 0.0)
        for (g in sim.groups.groups) { if (!g.alive) continue
            val k = kinds.indexOfFirst { it.name == g.species.name }; if (k >= 0) groupHeads[k][g.place.i] += (g.adults + g.young).toDouble() }
        for (p in 0 until n) {
            val b = land.country.kind[p]; val a = land.areaKm2[p].toDouble(); val place = Place(p)
            area[b] += a
            for ((j, s) in kinds.withIndex()) if (!s.carnivore && !s.human) eatersKg[b] += (fauna.adults[j][p] + fauna.young[j][p]) * a * s.massKg
            for (k in hunters) {
                val s = kinds[k]; val v = acc[k][b]
                val game = fauna.preyBiomass(s, place).toDouble()
                val hold = fauna.holdersAt(k, place).toDouble()
                val y = fauna.yieldMean?.get(k)?.get(p)?.takeIf { !it.isNaN() }?.toDouble() ?: 0.0
                v[2] += hold * a; v[6] += y * a; v[7] += game * a
                val h = (fauna.adults[k][p] + fauna.young[k][p]) * a
                v[0] += h; v[1] += groupHeads[k][p]
                val all = h + groupHeads[k][p]; if (all <= 0.0) continue
                if (fauna.adults[k][p] > hold) v[3] += h
                v[4] += h * fauna.fed[k][p]; v[5] += all * game
            }
        }
    }
    val land0 = area.sum()
    val shown = Biome.entries.filter { area[it.ordinal] / land0 >= 0.002 }.sortedByDescending { area[it.ordinal] }
    println("hunters-by-country: last of $years years, means over its steps, by kind of country as it is now")
    println("  country (share of land): plant-eaters kg/km²")
    for (b in shown) println("  %-24s %5.1f%%: %6.0f".format(b.label, 100 * area[b.ordinal] / land0, eatersKg[b.ordinal] / area[b.ordinal]))
    println("  per hunter, by country: share of its heads | heads/km² (of them in packs) | territories hold /km² | heads over that | past it | fed | game of its size kg/km² where it stands | over the country | yield kg/km²/yr")
    for (k in hunters) {
        val s = kinds[k]
        val all = (0 until nb).sumOf { acc[k][it][0] + acc[k][it][1] }; if (all <= 0.0) continue
        println()
        println("${s.name} (field ${s.fieldKm2}/km²):")
        for (b in shown) {
            val bi = b.ordinal; val v = acc[k][bi]; val ar = area[bi]
            val h = v[0] + v[1]
            val dens = h / ar; val hold = v[2] / ar
            println("  %-24s %4.0f%% | %8.4f (%3.0f%%) | %8.4f | %5.2f | %4.0f%% | %4.2f | %7.0f | %7.0f | %6.1f".format(b.label, 100 * h / all, dens,
                if (h > 0.0) 100 * v[1] / h else 0.0, hold, if (hold > 0.0) dens / hold else 0.0,
                if (v[0] > 0.0) 100 * v[3] / v[0] else 0.0, if (v[0] > 0.0) v[4] / v[0] else 0.0,
                if (h > 0.0) v[5] / h else 0.0, v[7] / ar, v[6] / ar))
        }
    }
}

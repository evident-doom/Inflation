package inflation.tools

import inflation.ecology.Activity
import inflation.ecology.Catalogue
import inflation.ecology.Food
import inflation.ecology.FoodFrom
import inflation.ecology.forageHands
import inflation.ecology.huntersShare
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Place

/**
 * How bands hunt in each kind of country, by where their camp stands, over [--years] (1 by default), every step,
 * people-weighted: the ways net's effort on big game ([inflation.ecology.Band.effort]) and the share of hands it sends
 * hunting ([huntersShare]); of the week's days the share given to food and to firewood ([inflation.ecology.Band.daysSpent]);
 * the hunting ground searched (km², [inflation.ecology.Band.huntSeen]) and the game people can take on it (kg/km²,
 * [inflation.ecology.GroupWorld.preyHere]); big game eaten a head a day ([inflation.ecology.Band.foodFrom], a running
 * mean over about a year) and so kg a hunter-day. Then the same by season for the three most peopled kinds. For why
 * steppe bands, among game two to three times as thick, eat no more big game than forest bands (2026-12-27).
 *
 * Usage: hunt-by-country (--world NAME | --load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val years = args.indexOf("--years").let { if (it >= 0) args[it + 1].toInt() else 1 }
    val sim = FaunaCheckOptions.parse((args.toList().filterIndexed { i, a -> a != "--years" && (i == 0 || args[i - 1] != "--years") } + listOf("--years", "0")).toTypedArray()).start()
    val gs = sim.groups; val land = sim.land; val perYear = sim.stepsPerYear
    val nb = Biome.entries.size; val food = Activity.FOOD.ordinal; val wood = Activity.FIREWOOD.ordinal; val all = Activity.entries.size
    // per [season 0..3, or 4 for the year][country]: 0 band-steps, 1 people, 2 effort, 3 hunters share, 4 food days share, 5 wood days share,
    // 6 people with days seen, 7 ground km², 8 game on ground kg/km², 9 people with ground, 10 big game kg a head a day, 11 hunters, 12 big kg x people
    val s = Array(5) { Array(nb) { DoubleArray(13) } }
    for (step in 0 until years * perYear) {
        sim.step()
        val season = sim.weather.date.month.coerceIn(0, 11) / 3
        for (g in gs.groups) {
            val b = g.band ?: continue
            if (!g.alive || g.size <= 0) continue
            val c = land.country.kind[g.place.i]; val n = g.size.toDouble()
            val hunters = huntersShare(b) * forageHands(g)
            val big = b.foodFrom[FoodFrom.BIG_GAME].toDouble()
            for (v in arrayOf(s[season][c], s[4][c])) {
                v[0] += 1.0; v[1] += n; v[2] += n * b.effort[Food.BIG_GAME]; v[3] += n * huntersShare(b)
                val tot = b.daysSpent[all]
                if (tot > 0f) { v[4] += n * b.daysSpent[food] / tot; v[5] += n * b.daysSpent[wood] / tot; v[6] += n }
                b.huntSeen?.let { hg ->
                    var km2 = 0.0; var game = 0.0
                    for (i in 0 until hg.size) { km2 += hg.km2[i]; game += hg.km2[i] * gs.preyHere(Catalogue.HUMAN, Place(hg.place[i])) }
                    if (km2 > 0.0) { v[7] += n * km2; v[8] += n * game / km2; v[9] += n }
                }
                v[10] += n * big; v[11] += hunters; v[12] += big * n
            }
        }
    }
    fun row(label: String, v: DoubleArray) {
        val n = v[1]; if (n <= 0.0) return
        val dn = v[6].coerceAtLeast(1e-9); val gn = v[9].coerceAtLeast(1e-9)
        // (Big game kg a hunter-day: the people's big game a day over the hunters among them.)
        println("  %-24s %7.0f %8.0f | effort %.2f hunters %.2f | days food %.2f wood %.2f | ground %6.0f km² game %6.0f kg/km² | big game %.3f kg a head a day, %.2f kg a hunter-day".format(
            label, v[0] / perYear, n / v[0].coerceAtLeast(1.0), v[2] / n, v[3] / n, v[4] / dn, v[5] / dn, v[7] / gn, v[8] / gn, v[10] / n, v[12] / v[11].coerceAtLeast(1e-9)))
    }
    println("hunt-by-country over $years year(s), by kind of country where bands camped: band-years, people a band | ways' effort on big game, share of hands hunting | share of days on food, firewood | hunting ground and the game people can take on it | big game eaten")
    val order = (0 until nb).sortedByDescending { s[4][it][1] }
    for (c in order) row(Biome.entries[c].label, s[4][c])
    println("by season (months 0-2, 3-5, 6-8, 9-11):")
    for (c in order.take(3)) for (q in 0 until 4) row("${Biome.entries[c].label} ${q * 3}-${q * 3 + 2}", s[q][c])
}

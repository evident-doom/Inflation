package inflation.tools

import inflation.Tuning
import inflation.ecology.trace.Tally
import inflation.ecology.cropRate
import inflation.ecology.cropGrass
import inflation.ecology.cropBrowse
import inflation.ecology.forageQuality
import inflation.ecology.wetShareOf
import inflation.ecology.gutFill
import inflation.ecology.selected
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * Whether the gut model gives the big grazers less than the small out of the same poor forage, as the feeding reads it
 * ([inflation.ecology.forage]). Two parts:
 * - The rule alone, for each plant-eater: the share of its need it meets where forage of the place's worth Q stands in
 *   plenty (what it picks of it, [selected]; the bulk its gut takes of that, [gutFill], against forage of
 *   [Tuning.gutQRef]; so need met = fill x picked / gutQRef, at most 1), and the share of its want it crops where the sward
 *   stands so thick ([cropRate]).
 * - The run, over its last year, by season (local months: spring 3-5, summer 6-8, autumn 9-11, winter 12-2), by heads
 *   where each kind stands: the worth of the forage it grazes ([inflation.ecology.forageQuality]), its share of its grazing
 *   on the wet ground against that ground's share of the place ([inflation.ecology.wetShareOf]), its fed, and its deaths by
 *   hunger against all its deaths.
 * Says whether a big grazer loses the lean season by its gut, or by something else (thin swards, crowding, the land it stands on).
 *
 * Usage: gut-trace (--world NAME | --load FILE | --seed N ...) [--years N] [--kinds a,b,...]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { i -> for (o in listOf("--years", "--kinds")) { val j = i.indexOf(o); if (j >= 0) { i.removeAt(j); i.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n; val kinds = fauna.kinds
    val names = opt("--kinds")?.split(",")?.map { it.trim() }
    val eaters = kinds.indices.filter { !kinds[it].carnivore && kinds[it].diet.grass + kinds[it].diet.browse > 0.3f && (names == null || kinds[it].name in names) }
        .sortedBy { kinds[it].massKg }
    val ref = Tuning.config.gutQRef
    val qs = floatArrayOf(0.3f, 0.45f, 0.6f, 0.75f, 0.9f)
    val swards = floatArrayOf(0.005f, 0.01f, 0.02f, 0.05f, 0.1f)
    println("gut-trace, the rule alone (gutQRef $ref): need met where forage of the place's worth Q stands in plenty | share of its want cropped at a sward of kg/m²")
    println("  kind (kg, pick size, hindgut, fibre)       | Q " + qs.joinToString("  ") { "%.2f".format(it) } + " | sward " + swards.joinToString(" ") { "%.3f".format(it) })
    for (k in eaters) {
        val s = kinds[k]
        val met = qs.map { q -> val p = s.selected(q); minOf(1f, gutFill(s, p) * p / ref) }
        val crop = swards.map { cropRate(s, it) }
        println("  %-12s %5.0f kg %.2f %-5s %.1f | %s | %s".format(s.name, s.massKg, s.pickSize, s.hindgut, s.fibreDigestion,
            met.joinToString("  ") { "%.2f".format(it) }, crop.joinToString("  ") { "%.2f".format(it) }))
    }
    val seasons = listOf("spring", "summer", "autumn", "winter")
    // [kind][season][0 heads, 1 worth, 2 fed, 3 grass cropped, 4 browse cropped, 5 on the wet ground, 6 the wet ground's share]
    val acc = Array(kinds.size) { Array(4) { DoubleArray(7) } }
    val died = Array(kinds.size) { Array(4) { DoubleArray(2) } }
    val perYear = sim.stepsPerYear; val total = years * perYear
    for (step in 0 until total) {
        sim.step()
        if (step < total - perYear) continue
        val month = sim.weather.date.month
        val count = IntArray(4)
        for (k in eaters) {
            val s = kinds[k]; val a = fauna.adults[k]; val y = fauna.young[k]; val fed = fauna.fed[k]
            for (p in 0 until n) {
                val h = ((a[p] + y[p]) * land.areaKm2[p]).toDouble(); if (h <= 0.0) continue
                val pl = Place(p); val season = ((land.localMonth(pl, month) + 10) % 12) / 3; count[season]++
                val v = acc[k][season]; v[0] += h; v[1] += h * fauna.forageQuality(s, pl); v[2] += h * fed[p]; v[3] += h * fauna.cropGrass(s, pl); v[4] += h * fauna.cropBrowse(s, pl)
                v[5] += h * fauna.wetShareOf(s, pl); v[6] += h * land.plants.wetGround(pl)
            }
        }
        // (Deaths go by the season most of the kind's heads stood in this step.)
        for ((key, v) in fauna.deaths) {
            val k = kinds.indexOfFirst { it.name == Tally.kindOf(key) }; if (k !in eaters) continue
            val a = fauna.adults[k]; var best = 0; val bySeason = DoubleArray(4)
            for (p in 0 until n) bySeason[((land.localMonth(Place(p), month) + 10) % 12) / 3] += (a[p] * land.areaKm2[p]).toDouble()
            for (s in 1 until 4) if (bySeason[s] > bySeason[best]) best = s
            died[k][best][1] += v; if (Tally.whatOf(key) == "hunger") died[k][best][0] += v
        }
    }
    println("gut-trace, the run's last year, by heads where each kind stands: season | forage worth | fed | share of its grass and browse want it can crop where they stand (cropGrass, cropBrowse) | on the wet ground, of a place that much wet | hunger share of its deaths (deaths)")
    for (k in eaters) {
        println("  " + kinds[k].name + ": " + seasons.indices.joinToString(" | ") { se -> val v = acc[k][se]; val d = died[k][se]
            if (v[0] <= 0.0) "${seasons[se]} -" else "%s %.2f, fed %.2f, crop %.2f/%.2f, wet %.2f of %.2f, hunger %.0f%% (%.0f)".format(seasons[se], v[1] / v[0], v[2] / v[0], v[3] / v[0], v[4] / v[0], v[5] / v[0], v[6] / v[0], 100 * d[0] / d[1].coerceAtLeast(1e-9), d[1]) })
    }
}

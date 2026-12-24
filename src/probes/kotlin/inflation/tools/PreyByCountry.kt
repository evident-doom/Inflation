package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Place
import java.util.concurrent.atomic.DoubleAdder

/**
 * Who kills a prey kind where, and why, by kind of country ([inflation.world.HexCountry.kind]), over the last year: for prey
 * [--kind], each country's heads of it a km², its fed, the cover and the canopy where it stands (head-weighted), and the
 * share of its heads the resident hunters kill there a year; then each hunter that takes it there: its heads a km², its
 * kills as a share of the prey's heads a year, and, weighted by its kills, the kill odds a try, the meeting share left
 * after the prey is seen ([inflation.ecology.goesOn]), the seen-first odds ([inflation.ecology.seenFirst]), the search
 * image and the catchability ([inflation.ecology.catchable]) as its hunt weighed them ([inflation.ecology.HexFauna.offerTrace]).
 * The kills are its hunt's (parties x days x kills a party-day searching, over the party's time a day searching), before
 * the cap on what a step can take ([inflation.ecology.takenOfGame]). The bands' kills are not counted here.
 *
 * Usage: prey-by-country (--load FILE | --seed N ...) [--years N] [--kind gazelle]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { l -> for (o in listOf("--years", "--kind")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land
    val name = opt("--kind") ?: "gazelle"
    val pk = f.kinds.indexOfFirst { it.name == name }
    require(pk >= 0) { "no kind $name" }
    val nb = Biome.entries.size; val nk = f.kinds.size
    // per (country, hunter): 0 kills, 1 success, 2 met, 3 seen, 4 image, 5 catch (each x kills), 6 young kills
    val by = Array(nb * nk) { Array(7) { DoubleAdder() } }
    var on = false
    f.offerTrace = { k, p, v -> if (on && v[0].toInt() == pk) {
        val kills = (v[3] * v[2] * v[4] / v[5]).toDouble()
        if (kills > 0.0) {
            val a = by[land.country.kind[p] * nk + k]
            a[0].add(kills); a[1].add(kills * v[6]); a[2].add(kills * v[7]); a[3].add(kills * v[17]); a[4].add(kills * v[8]); a[5].add(kills * v[16])
            if (v[1].toInt() == 1) a[6].add(kills)
        } } }
    val area = DoubleArray(nb); for (p in 0 until land.n) area[land.country.kind[p]] += land.areaKm2[p].toDouble()
    // per country, summed over the year's steps: 0 prey heads, 1 x fed, 2 x cover, 3 x canopy; then each hunter's heads
    val heads = Array(nb) { DoubleArray(4) }; val hunters = Array(nb) { DoubleArray(nk) }
    val weeks = years * sim.stepsPerYear
    var counted = 0
    repeat(weeks) { w -> on = w >= weeks - sim.stepsPerYear; sim.step()
        if (on) { counted++
            for (p in 0 until land.n) { val b = land.country.kind[p]; val pl = Place(p); val ar = land.areaKm2[p].toDouble()
                val h = (f.adults[pk][p] + f.young[pk][p]) * ar
                heads[b][0] += h; heads[b][1] += h * f.fed[pk][p]; heads[b][2] += h * land.plants.cover(pl); heads[b][3] += h * land.plants.canopy(pl)
                for (k in 0 until nk) if (f.kinds[k].carnivore) hunters[b][k] += (f.adults[k][p] + f.young[k][p]) * ar } } }
    println("prey-by-country: $name, last of $years years (resident hunters' kills only)")
    println("  country | $name /km² | fed | cover | canopy | killed a year, share of heads || hunter heads/km², kills share of heads a year (young share), kill odds, met share, seen first, image, catchable")
    for (b in (0 until nb).sortedByDescending { heads[it][0] }) {
        val h = heads[b][0] / counted; if (h < 0.002 * heads.sumOf { it[0] } / counted) continue
        val all = (0 until nk).sumOf { by[b * nk + it][0].sum() }
        println("  %-22s | %.2f | %.2f | %.2f | %.2f | %.0f%%".format(Biome.entries[b].label, h / area[b], heads[b][1] / heads[b][0], heads[b][2] / heads[b][0],
            heads[b][3] / heads[b][0], 100 * all / h))
        for (k in (0 until nk).sortedByDescending { by[b * nk + it][0].sum() }) { val a = by[b * nk + k]; val n = a[0].sum(); if (n < 0.01 * all || n <= 0.0) continue
            fun m(j: Int) = a[j].sum() / n
            println("      %-14s %.4f/km², %.1f%% (%.0f%% young), %.3f, %.3f, %.2f, %.2f, %.3f".format(f.kinds[k].name, hunters[b][k] / counted / area[b], 100 * n / h,
                100 * a[6].sum() / n, m(1), m(2), m(3), m(4), m(5)))
        }
    }
}

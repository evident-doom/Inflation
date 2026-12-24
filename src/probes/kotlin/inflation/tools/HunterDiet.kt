package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Place
import java.util.concurrent.atomic.DoubleAdder

/**
 * What a resident hunter lives on where, by kind of country ([inflation.world.HexCountry.kind]), over the last year: for
 * hunter [--kind], each country's heads of it a km², the glades' share of the ground and the canopy where it stands
 * (head-weighted), its kills a head a year in kg, and the share of them made in the glades
 * ([inflation.ecology.HexFauna.offerTrace]); then each game kind it takes there: its share of the kg, the share of its
 * kills made in the glades, and, weighted by the kills, its catchability in the glades and over all patches, its kill
 * odds and seen-first odds. Kills are the hunt's, before the cap on what a step can take ([inflation.ecology.takenOfGame]).
 *
 * Usage: hunter-diet (--load FILE | --seed N ...) [--years N] [--kind cheetah]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { l -> for (o in listOf("--years", "--kind")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land
    val name = opt("--kind") ?: "cheetah"
    val hk = f.kinds.indexOfFirst { it.name == name }
    require(hk >= 0) { "no kind $name" }
    val nb = Biome.entries.size; val nk = f.kinds.size
    // per (country, game): 0 kg, 1 kills, 2 glade kills, 3 glade catch, 4 catch, 5 kill odds, 6 seen first (each x kills)
    val by = Array(nb * nk) { Array(7) { DoubleAdder() } }
    var on = false
    f.offerTrace = { k, p, v -> if (on && k == hk) {
        val kills = (v[3] * v[2] * v[4] / v[5]).toDouble()
        if (kills > 0.0) {
            val a = by[land.country.kind[p] * nk + v[0].toInt()]
            a[0].add(kills * v[14]); a[1].add(kills)
            if (v[21] >= 0f) { a[2].add(kills * v[21]); a[3].add(kills * v[22]) }
            a[4].add(kills * v[16]); a[5].add(kills * v[6]); a[6].add(kills * v[17])
        } } }
    val area = DoubleArray(nb); for (p in 0 until land.n) area[land.country.kind[p]] += land.areaKm2[p].toDouble()
    // per country, summed over the year's steps: 0 hunter heads, 1 x glade share, 2 x canopy
    val heads = Array(nb) { DoubleArray(3) }
    val weeks = years * sim.stepsPerYear
    var counted = 0
    repeat(weeks) { w -> on = w >= weeks - sim.stepsPerYear; sim.step()
        if (on) { counted++
            for (p in 0 until land.n) { val b = land.country.kind[p]; val pl = Place(p)
                val h = (f.adults[hk][p] + f.young[hk][p]) * land.areaKm2[p].toDouble(); if (h <= 0.0) continue
                val t = land.plants.canopy(pl)
                heads[b][0] += h; heads[b][1] += h * land.plants.gladeArea(pl, t); heads[b][2] += h * t } } }
    val all = heads.sumOf { it[0] }
    println("hunter-diet: $name, last of $years years (resident hunt, before the step's cap)")
    println("  country | $name /km² | share of all | glades | canopy | kg killed a head a year | made in glades || game: share of kg, made in glades, catchable in glades, catchable, kill odds, seen first")
    for (b in (0 until nb).sortedByDescending { heads[it][0] }) {
        val h = heads[b][0]; if (h < 0.01 * all) continue
        val kg = (0 until nk).sumOf { by[b * nk + it][0].sum() }; val kills = (0 until nk).sumOf { by[b * nk + it][1].sum() }
        val glade = (0 until nk).sumOf { by[b * nk + it][2].sum() }
        println("  %-22s | %.4f | %.0f%% | %.2f | %.2f | %.0f | %.0f%%".format(Biome.entries[b].label, h / counted / area[b], 100 * h / all, heads[b][1] / h, heads[b][2] / h,
            kg / (h / counted), 100 * glade / kills.coerceAtLeast(1e-9)))
        for (j in (0 until nk).sortedByDescending { by[b * nk + it][0].sum() }) { val a = by[b * nk + j]; val n = a[1].sum(); if (a[0].sum() < 0.02 * kg || n <= 0.0) continue
            fun m(i: Int) = a[i].sum() / n
            println("      %-14s %.0f%%, %.0f%%, %.3f, %.3f, %.3f, %.2f".format(f.kinds[j].name, 100 * a[0].sum() / kg, 100 * m(2), if (a[2].sum() > 0.0) a[3].sum() / n else 0.0,
                m(4), m(5), m(6)))
        }
    }
}

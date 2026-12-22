package inflation.tools

import inflation.ecology.AnimalFood
import inflation.ecology.Catalogue
import inflation.ecology.ateShare
import inflation.ecology.foodYield
import inflation.ecology.gameYield
import inflation.ecology.holdersAt
import inflation.ecology.youngKg
import inflation.ecology.yearlyYield
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import inflation.world.Place

/**
 * The hunters' ledger by biome over a year: what the game there bears in a year (all game, and gazelle and roe apart),
 * against each hunter's heads, the room its territories give it ([holdersAt]), the meat it lives on (heads x need x its
 * meat share, [ateShare]) and the game it kills (kg, from the kills' own book). Says whether the hunters' numbers are
 * held by what the game yields, and how many kg of game each kg of meat eaten costs. Also, by heads, the shares of game,
 * small prey and carrion it has lately lived on ([ateShare]) and the share of its room's yield that is game; and how open
 * and flat its ground is, against the biome's mean, as a stalker from cover finds it.
 *
 * Usage: hunter-ledger (--world NAME | --load FILE | --seed N ...) [--years N]  (the last year is reported)
 */
fun main(args: Array<String>) {
    val years = args.indexOf("--years").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 1
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--years"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val f = sim.fauna; val n = land.n
    val kinds = f.kinds; val nb = Biome.entries.size
    val hunters = kinds.indices.filter { kinds[it].carnivore && kinds[it].diet.meat > 0f && !kinds[it].human }
    val gazelle = kinds.indexOfFirst { it.name == "gazelle" }; val roe = kinds.indexOfFirst { it.name == "roe deer" }
    // Per biome: [0 km²-steps, 1 all game yield, 2 gazelle yield, 3 roe yield, 4 gazelle heads, 5 roe heads, 6 km²-steps x open]
    val bio = Array(nb) { DoubleArray(7) }
    // Per hunter and biome: [0 heads, 1 room, 2 meat eaten kg a year, 3 heads past room, 4-6 heads x ate game/small/carrion,
    // 7 heads x game's share of the room's yield, 8 heads x open]
    val hb = Array(hunters.size) { Array(nb) { DoubleArray(9) } }
    val perYear = sim.stepsPerYear; val total = years * perYear
    var killed0 = DoubleArray(0)
    for (step in 0 until total) {
        sim.step()
        if (step == total - perYear - 1 || (step == 0 && total == perYear)) killed0 = DoubleArray(kinds.size * nb) { f.killedKgByCountry[it].sum() }
        if (step < total - perYear) continue
        for (p in 0 until n) {
            val b = land.country.kind[p]; val a = land.areaKm2[p].toDouble(); val place = Place(p)
            val r = bio[b]; r[0] += a
            // (How open and flat the place is, as a stalker from cover finds it: [inflation.ecology.stalkFromCover].)
            val open = (1f - maxOf(land.plants.cover(place), land.ruggedness[p])).coerceIn(0f, 1f).toDouble()
            r[6] += a * open
            for ((j, ps) in kinds.withIndex()) {
                if (ps.carnivore || ps.human || Catalogue.beastOfPrey(ps)) continue
                val kg = (f.adults[j][p] * ps.massKg + f.young[j][p] * f.youngKg(j)).toDouble() * yearlyYield(ps) * a
                r[1] += kg
                if (j == gazelle) { r[2] += kg; r[4] += (f.adults[j][p] + f.young[j][p]) * a }
                if (j == roe) { r[3] += kg; r[5] += (f.adults[j][p] + f.young[j][p]) * a }
            }
            for ((hi, k) in hunters.withIndex()) {
                val heads = (f.adults[k][p] + f.young[k][p]).toDouble() * a
                if (heads <= 0.0) continue
                val room = f.holdersAt(k, place).toDouble() * a
                val h = hb[hi][b]
                h[0] += heads; h[1] += room
                h[2] += f.adults[k][p] * a * kinds[k].dailyIntakeKg * 365.0 * (kinds[k].diet.meat / kinds[k].diet.animal)
                h[3] += maxOf(0.0, f.adults[k][p] * a - room)
                h[4] += heads * f.ateShare(k, place, AnimalFood.MEAT); h[5] += heads * f.ateShare(k, place, AnimalFood.SMALL_PREY)
                h[6] += heads * f.ateShare(k, place, AnimalFood.CARRION)
                val fy = f.foodYield(kinds[k], place)
                h[8] += heads * open
                if (fy > 0f) h[7] += heads * (f.ateShare(k, place, AnimalFood.MEAT) * f.gameYield(kinds[k], place, true) / fy)
            }
        }
    }
    val killed = DoubleArray(kinds.size * nb) { f.killedKgByCountry[it].sum() - killed0.getOrElse(it) { 0.0 } }
    println("hunter-ledger over the last year of $years; per km² as yearly means; yields and kills kg a km² a year")
    for (b in Biome.entries) {
        val r = bio[b.ordinal]; if (r[0] <= 0.0) continue
        val km2 = r[0] / perYear
        var eatenAll = 0.0; var killedAll = 0.0
        val lines = ArrayList<String>()
        for ((hi, k) in hunters.withIndex()) {
            val h = hb[hi][b.ordinal]; if (h[0] <= 0.0) continue
            val kk = killed[k * nb + b.ordinal] / km2
            val eaten = h[2] / r[0]
            eatenAll += eaten; killedAll += kk
            lines += "   %-14s heads %7.4f  room %7.4f  past room %5.2f  meat eaten %6.1f  killed %6.1f  killed/eaten %5.2f  ate game/small/carrion %.2f/%.2f/%.2f  room's game %.2f  open %.2f".format(
                kinds[k].name, h[0] / r[0], h[1] / r[0], h[3] / h[0].coerceAtLeast(1e-9), eaten, kk, if (eaten > 0) kk / eaten else 0.0,
                h[4] / h[0], h[5] / h[0], h[6] / h[0], h[7] / h[0], h[8] / h[0])
        }
        if (killedAll < 1e-3 && eatenAll < 1e-3) continue
        println("%s: %.0f km², open %.2f, game bears %.1f (gazelle %.1f at %.2f a km², roe %.1f at %.2f a km²); hunters eat %.1f of game meat, kill %.1f = %.2f of what the game bears".format(
            b.name, km2, r[6] / r[0], r[1] / r[0], r[2] / r[0], r[4] / r[0], r[3] / r[0], r[5] / r[0], eatenAll, killedAll, killedAll / (r[1] / r[0]).coerceAtLeast(1e-9)))
        lines.forEach(::println)
    }
}

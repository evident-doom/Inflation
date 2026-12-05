package inflation.tools

import inflation.ecology.CATCH
import inflation.ecology.EATING_RATE
import inflation.ecology.newbornKg
import inflation.ecology.newbornOf
import inflation.ecology.birthMonthAt
import inflation.ecology.Niches
import inflation.ecology.olderYoungKg
import inflation.ecology.SEARCHING
import inflation.ecology.SEARCH_DAYS
import inflation.ecology.SEARCH_HALF
import inflation.ecology.SIGHT_COVER
import inflation.ecology.STALK_DAYS
import inflation.ecology.SURPRISE
import inflation.ecology.VIGILANCE
import inflation.ecology.BEST_SHARE
import inflation.ecology.bestFirst
import inflation.ecology.eatsBestOnly
import inflation.ecology.catchable
import inflation.ecology.dangerDays
import inflation.ecology.handlingDays
import inflation.ecology.preyShelter
import inflation.ecology.scavengedShare
import inflation.ecology.seenFirst
import inflation.ecology.sightAt
import inflation.ecology.smallDaysPerKg
import inflation.ecology.Catalogue
import inflation.ecology.FaunaKind
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place
import kotlin.math.max
import kotlin.math.min

/**
 * A resident hunter's game as it weighs it, at the places it stands thickest, after [--weeks] steps: each grown or young
 * kind's heads a km², its kills a party-day of searching, the days each kill takes, what it is worth and so its kg a
 * party-day, the party's rate over the kinds it takes, against small game's rate and the party's need a day. Mirrors
 * [inflation.ecology.huntResidents] (no kept herds, no packs).
 *
 * With --hungry, at the places where most of its heads are fed under 0.9 instead; with --prey NAME, where that kind of
 * game stands thickest (among the places the hunter is at all).
 *
 * Usage: hunt-offers (--world NAME | --load FILE | --seed N ...) --kind NAME [--weeks N] [--places N] [--hungry] [--prey NAME]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val name = opt("--kind") ?: error("--kind")
    val weeks = opt("--weeks")?.toInt() ?: 4
    val nPlaces = opt("--places")?.toInt() ?: 5
    val hungry = "--hungry" in args
    val preyName = opt("--prey")
    val rest = args.toMutableList().also { l -> l.remove("--hungry"); for (o in listOf("--kind", "--weeks", "--places", "--prey")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    repeat(weeks) { sim.step() }
    val land = sim.land; val f = sim.fauna
    val k = f.kinds.indexOfFirst { it.name == name }
    val hunter = f.kinds[k]
    val kk = FaunaKind(k)
    val days = f.days
    val partyHeads = (if (hunter.foragingParty > 0) minOf(hunter.foragingParty, hunter.groupSize) else hunter.groupSize).toFloat()
    val byPrey = preyName?.let { n -> f.kinds.indexOfFirst { it.name == n }.also { require(it >= 0) { "no kind $n" } } }
    val places = (0 until land.n).filter { (!hungry || f.fed[k][it] < 0.9f) && (byPrey == null || f.adults[k][it] > 1e-4f) }
        .sortedByDescending { if (byPrey != null) f.adults[byPrey][it] * land.areaKm2[it] else f.adults[k][it] * land.areaKm2[it] }.take(nPlaces)
    // (Where its heads stand by how fed: under 0.5, 0.5-0.9, 0.9 and over.)
    val byFed = DoubleArray(3)
    for (i in 0 until land.n) { val h = ((f.adults[k][i] + f.young[k][i]) * land.areaKm2[i]).toDouble(); val fd = f.fed[k][i]; byFed[if (fd < 0.5f) 0 else if (fd < 0.9f) 1 else 2] += h }
    println("heads fed under 0.5: %.0f, 0.5-0.9: %.0f, 0.9 and over: %.0f".format(byFed[0], byFed[1], byFed[2]))
    println("hunt-offers: $name, party $partyHeads, need ${hunter.dailyIntakeKg * partyHeads} kg a party-day, after $weeks weeks, month ${sim.weather.date.month + 1}")
    for (pi in places) {
        val p = Place(pi)
        val area = land.areaKm2[pi]
        val seen = sightAt(land, p, sim.weather)
        val swept = min(area * f.clock.ticks, hunter.dailyTravelKm * days * 2f * hunter.senseKm * SEARCHING * seen)
        val cover = land.plants.cover(p)
        val open = VIGILANCE * (1f - cover) * (1f - hunter.stalking)
        val clear = 0.5f + 0.5f * seen / (1f - SIGHT_COVER * cover).coerceAtLeast(0.1f)
        val partyKg = partyHeads * hunter.massKg
        val eats = 1f / (partyKg * EATING_RATE)
        val lost = f.scavengedShare(kk, p)
        val most = max(partyHeads * hunter.dailyIntakeKg * days, partyKg * EATING_RATE * days)
        val small = 1f / f.smallDaysPerKg(hunter, p, partyHeads)
        val rivals = f.kinds.indices.filter { it != k && f.kinds[it].carnivore && f.adults[it][pi] > 1e-4f }.joinToString { "%s %.3f".format(f.kinds[it].name, f.adults[it][pi]) }
        println("place $pi ${land.country.kind[pi]}: ${"%.3f".format(f.adults[k][pi])} grown/km² (young ${"%.3f".format(f.young[k][pi])}), body days burnt ${"%.1f".format(f.spent[k][pi])}, hunters there: $rivals")
        println("   fed ${"%.2f".format(f.fed[k][pi])}, area ${"%.0f".format(area)} km², swept ${"%.0f".format(swept)} km² a step, cover ${"%.2f".format(cover)}, sight ${"%.2f".format(seen)}, seenFirst-open ${"%.2f".format(open * clear)}, scavenged ${"%.2f".format(lost)}, small ${"%.2f".format(small)} kg a party-day")
        println("   prey            part  heads/km²    kg  catch success  met  kills/pd  days/kill  worth  kg/pd")
        data class O(val label: String, val rate: Float, val time: Float, val worth: Float, val timeB: Float, val worthB: Float)
        val os = ArrayList<O>()
        for ((j, s) in f.kinds.withIndex()) {
            if (j == k || Catalogue.beastOfPrey(s)) continue
            val sh = f.preyShelter(s, p)
            val nb = f.newbornOf(j, p)
            fun offer(part: String, d: Float, kg: Float, groupHeads: Float, alone: Boolean) {
                if (d <= 0f) return
                val c = f.catchable(hunter, s, kg, p, sh, cover)
                val success = CATCH * SURPRISE * c
                if (!(success > 0f)) return
                val met = Niches.meets(hunter, s) * (if (alone) 1f else (1f - seenFirst(open, clear, null, s)) / groupHeads.coerceAtLeast(1f))
                val meets = d * swept * met / days
                val known = meets * SEARCH_DAYS.toFloat()
                val r = meets * success * known / (known + SEARCH_HALF)
                val meat1 = min(kg * (1f - lost), most)
                val worth = meat1 * bestFirst(meat1 / kg)
                val getting = handlingDays(hunter, kg) + STALK_DAYS / success.coerceIn(1e-3f, 1f) + dangerDays(hunter, s, kg, partyHeads)
                val time = getting + meat1 * eats
                val best = min(meat1, kg * BEST_SHARE)
                if (d > 1e-4f) println("   %-14s %-5s %9.3f %6.1f %6.2f %6.3f %5.3f %9.4f %9.2f %6.1f %6.2f".format(s.name, part, d, kg, c, success, met, r, time, worth, worth / time))
                if (r > 0f) os += O("${s.name} $part", r, time, worth, getting + best * eats, best * bestFirst(best / kg))
            }
            offer("grown", f.adults[j][pi], s.massKg, s.groupSize.toFloat(), false)
            offer("new", nb * f.young[j][pi], f.newbornKg(j, p), s.groupSize.toFloat(), s.liesOut && inflation.monthsFrom(f.birthMonthAt(s, p), sim.weather.date.month) < inflation.ecology.Species.LIE_OUT_MONTHS)
            offer("older", (1f - nb) * f.young[j][pi], f.olderYoungKg(j, p), s.groupSize.toFloat(), false)
        }
        fun diet(w: (O) -> Float, t: (O) -> Float): Triple<Float, Float, List<String>> {
            var gain = 0f; var spentRate = 1f; val used = ArrayList<String>()
            for (o in os.sortedByDescending { w(it) / t(it) }) {
                if (w(o) / t(o) <= gain / spentRate) break
                gain += o.rate * w(o); spentRate += o.rate * t(o); used += o.label
            }
            return Triple(gain / spentRate, 1f / spentRate, used)
        }
        val whole = diet({ it.worth }, { it.time }); val bestOnly = diet({ it.worthB }, { it.timeB })
        val leaves = eatsBestOnly(whole.first, bestOnly.first)
        val (rateKg, searching, used) = if (leaves) bestOnly else whole
        println("   => game ${"%.2f".format(rateKg)} kg a party-day (eating kills out ${"%.2f".format(whole.first)}, the best only ${"%.2f".format(bestOnly.first)}: ${if (leaves) "best only" else "out"}; small ${"%.2f".format(small)}, need ${"%.2f".format(hunter.dailyIntakeKg * partyHeads)}), searching ${"%.2f".format(searching)} of its hunting days; takes ${used.joinToString()}")
    }
}

package inflation.tools

import inflation.ecology.partyHeads
import inflation.ecology.SmallHunt
import inflation.ecology.smallPreyReached
import inflation.world.Place
import inflation.tools.fauna.FaunaCheckOptions
import java.util.concurrent.atomic.DoubleAdder

/**
 * Why a resident hunter on thin game does or does not turn to small prey: over the last year, for hunter [--hunter], by the
 * heads a km² of its main game [--game] at the place, weighted by its parties: the rate its game hunt expected (kg a
 * party-day, as a share of the party's need), the rate it got (what it ate over the party-days it hunted), the small-prey
 * rate that hunt was ranked against, the share of the week's party-days the game hunt took, the share of hunts given up for
 * small prey, and of its small-prey meals the kg asked and got (as shares of the party's week's need) and the party-days left.
 *
 * Usage: small-prey-trace (--load FILE | --seed N ...) [--years N] [--hunter cheetah] [--game gazelle]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { l -> for (o in listOf("--years", "--hunter", "--game")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land
    val hk = f.kinds.indexOfFirst { it.name == (opt("--hunter") ?: "cheetah") }
    val gk = f.kinds.indexOfFirst { it.name == (opt("--game") ?: "gazelle") }
    val s = f.kinds[hk]; val party = partyHeads(s); val days = f.days.toFloat()
    val needDay = party * s.dailyIntakeKg
    val bins = floatArrayOf(0.5f, 1f, 2f, 5f, 10f, 20f, 50f, Float.MAX_VALUE)
    fun bin(p: Int): Int { val g = f.adults[gk][p] + f.young[gk][p]; return bins.indexOfFirst { g < it } }
    // per bin: 0 parties(hunts), 1 parties x expected/need, 2 parties x minRate/need, 3 party-days hunted, 4 kg eaten,
    // 5 parties given up (intake < minRate), 6 parties x days(week); small: 7 parties, 8 asked kg, 9 got kg, 10 parties x days left, 11 no days left
    val acc = Array(bins.size) { Array(12) { DoubleAdder() } }
    var on = false
    // by month: 0 parties, 1 asked kg, 2 got kg, 3 parties x reached kg/km², 4 parties x rodents' share of reached, 5 parties with rodents asleep, 6 parties x days left
    val mon = Array(12) { Array(7) { DoubleAdder() } }
    f.huntTrace = { k, p, intake, minRate, d, parties, ate -> if (on && k == hk) { val a = acc[bin(p)]
        a[0].add(parties.toDouble()); a[1].add((parties * intake / needDay).toDouble()); a[2].add((parties * minRate / needDay).toDouble())
        a[3].add((parties * d).toDouble()); a[4].add(ate.toDouble()); if (d <= 0f) a[5].add(parties.toDouble()); a[6].add((parties * days).toDouble()) } }
    f.smallTrace = { k, p, asked, got, left, _ -> if (on && k == hk) { val a = acc[bin(p)]
        val parties = f.adults[k][p] * land.areaKm2[p] / party; val m2 = land.areaM2[p]
        a[7].add(parties.toDouble()); if (left > 0f) { a[8].add((asked * m2).toDouble()); a[9].add((got * m2).toDouble()) }; a[10].add((parties * left).toDouble()); if (left <= 0f) a[11].add(parties.toDouble())
        val sl = f.small; val pl = Place(p); val reached = sl.smallPreyReached(pl, SmallHunt.STALK); val m = sim.weather.date.month; val b = mon[m]
        val t = sim.weather.temperature[p]; val asleep = t > 30f && land.hydro.soil[p] < 10f && sl.annualRain[p] < 300f
        b[0].add(parties.toDouble()); if (left > 0f) { b[1].add((asked * m2).toDouble()); b[2].add((got * m2).toDouble()) }; b[3].add((parties * reached).toDouble())
        b[4].add((parties * (if (reached > 0f) sl.rodents[p] / reached else 0f)).toDouble()); if (asleep) b[5].add(parties.toDouble()); b[6].add((parties * left).toDouble()) } }
    val weeks = years * sim.stepsPerYear
    repeat(weeks) { w -> on = w >= weeks - sim.stepsPerYear; sim.step() }
    println("small-prey-trace: ${s.name} on ${f.kinds[gk].name}, last of $years years; party ${party} heads, need ${"%.1f".format(needDay)} kg a party-day; rates as shares of the party's need a day")
    println("  ${f.kinds[gk].name}/km² | hunts (party-weeks) | expected | small rate ranked against | got a day hunted | week hunted | hunts given up || small meals | asked/week need | got/asked | days left | no days left")
    var lo = 0f
    for ((i, a) in acc.withIndex()) { val h = a[0].sum(); val hi = bins[i]
        val label = if (hi == Float.MAX_VALUE) "%g+".format(lo) else "%g-%g".format(lo, hi); lo = hi
        if (h <= 0.0) continue
        val hunted = a[3].sum(); val sm = a[7].sum()
        println("  %-7s | %8.0f | %.2f | %.2f | %.2f | %.2f | %.2f || %8.0f | %.2f | %.2f | %.2f | %.2f".format(label, h, a[1].sum() / h, a[2].sum() / h,
            if (hunted > 0) a[4].sum() / hunted / needDay else 0.0, hunted / a[6].sum(), a[5].sum() / h,
            sm, if (sm > 0) a[8].sum() / (sm * needDay * days) else 0.0, if (a[8].sum() > 0) a[9].sum() / a[8].sum() else 0.0,
            if (sm > 0) a[10].sum() / sm else 0.0, if (sm > 0) a[11].sum() / sm else 0.0))
    }
    println("  by month: small meals | got/asked | small reached kg/km² | rodents' share of reached | meals with rodents asleep | days left")
    for (m in 0 until 12) { val b = mon[m]; val h = b[0].sum(); if (h <= 0.0) continue
        println("  %2d | %8.0f | %.2f | %.0f | %.2f | %.2f | %.2f".format(m, h, if (b[1].sum() > 0) b[2].sum() / b[1].sum() else 0.0, b[3].sum() / h, b[4].sum() / h, b[5].sum() / h, b[6].sum() / h)) }
}

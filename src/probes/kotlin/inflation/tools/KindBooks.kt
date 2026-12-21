package inflation.tools

import inflation.ecology.trace.Tally
import inflation.tools.fauna.FaunaCheckOptions

/**
 * Whether a resident kind's books close: over [--weeks] (a year by default), each week the kind's heads (grown and young,
 * summed over places) at the week's start, the births ([inflation.ecology.HexFauna.bornThisWeek]) and the deaths by cause
 * as the residents' ledger books them ([inflation.ecology.HexFauna.deaths]), and at the end: heads at the start + births -
 * deaths against heads at the end, and the gap. Heads count those dispersing ([inflation.ecology.HexFauna.dispersing]); deaths
 * count the groups' kills of the kind and its deaths in meetings, which come off the residents but are booked in the week's stats. A gap is heads that came or went by a way the ledger does not book (moving
 * in or out of the map's kept herds, hunters' kills booked elsewhere, faded-out places) or a ledger that disagrees.
 *
 * Usage: kind-books (--world NAME | --load FILE | --seed N ...) [--weeks N] [--kinds a,b,c]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val rest = args.toMutableList().also { l -> for (o in listOf("--weeks", "--kinds")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land; val n = land.n
    val weeks = opt("--weeks")?.toInt() ?: sim.stepsPerYear
    val names = f.kinds.indices.associateBy { f.kinds[it].name }
    val shown = (opt("--kinds") ?: "wild boar").split(",").mapNotNull { names[it.trim()] }
    fun heads(k: Int): DoubleArray { var a = 0.0; var y = 0.0
        for (p in 0 until n) { a += (f.adults[k][p] * land.areaKm2[p]).toDouble(); y += (f.young[k][p] * land.areaKm2[p]).toDouble() }
        // (Those dispersing are in a pool by hex, outside the settled grown and young: counted with the grown.)
        a += f.dispersing?.get(k)?.sum()?.toDouble() ?: 0.0
        return doubleArrayOf(a, y) }
    val start = shown.associateWith { heads(it) }
    val born = DoubleArray(f.kinds.size)
    val byCause = shown.associateWith { HashMap<String, Double>() }
    val series = shown.associateWith { ArrayList<String>() }
    repeat(weeks) { w ->
        val before = shown.associateWith { heads(it) }
        sim.step()
        for (k in shown) born[k] += f.bornThisWeek[k]
        val weekDead = shown.associateWith { 0.0 }.toMutableMap()
        for ((key, v) in f.deaths) { val k = names[Tally.kindOf(key)] ?: continue; if (k !in byCause) continue
            byCause.getValue(k).merge(Tally.whatOf(key), v, Double::plus); weekDead[k] = weekDead.getValue(k) + v }
        // (Kills by groups, people's bands and packs, come off the residents but are booked in the week's kills, and those
        // killed in meetings in the week's deaths: [inflation.ecology.trace.WeekStats].)
        for (k in shown) { val sp = f.kinds[k]
            val killed = (f.stats.kills[sp] ?: 0).toDouble()
            if (killed > 0.0) { byCause.getValue(k).merge("killed by groups", killed, Double::plus); weekDead[k] = weekDead.getValue(k) + killed } }
        for ((key, v) in f.stats.deaths) { val k = names[Tally.kindOf(key)] ?: continue; if (k !in byCause) continue
            byCause.getValue(k).merge("met: " + Tally.whatOf(key), v.toDouble(), Double::plus); weekDead[k] = weekDead.getValue(k) + v }
        for (k in shown) { val b = before.getValue(k); series.getValue(k).add("  week %2d: grown %9.0f young %9.0f, births %9.0f, deaths %9.0f".format(w + 1, b[0], b[1], f.bornThisWeek[k], weekDead.getValue(k))) }
    }
    println("kind-books over $weeks weeks: heads at the start, births, deaths by cause (ledger), heads at the end")
    for (k in shown) { val s = f.kinds[k]; val st = start.getValue(k); val en = heads(k)
        val dead = byCause.getValue(k).values.sum()
        val gap = (en[0] + en[1]) - (st[0] + st[1] + born[k] - dead)
        println()
        println("%s: start %.0f (grown %.0f, young %.0f), end %.0f (grown %.0f, young %.0f), births %.0f, deaths %.0f; start + births - deaths = %.0f, gap (end minus that) %.0f = %.1f%% of the start".format(
            s.name, st[0] + st[1], st[0], st[1], en[0] + en[1], en[0], en[1], born[k], dead, st[0] + st[1] + born[k] - dead, gap, 100 * gap / (st[0] + st[1])))
        for ((what, v) in byCause.getValue(k).entries.sortedByDescending { it.value }) println("   %-28s %10.0f %5.1f%%".format(what, v, 100 * v / dead))
        series.getValue(k).forEach { println(it) }
    }
}

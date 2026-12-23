package inflation.tools

import inflation.ecology.HexFood
import inflation.ecology.partyHeads
import inflation.ecology.tether
import inflation.ecology.unbitten
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.DoubleAdder

/**
 * What a resident hunter's hungry weeks are short of: over the last year, for hunter [--hunter], its weeks at each place
 * binned by how fed they left it (game, small prey and carrion over its animal need), weighted by its feeding heads
 * (grown and half the young): the share of its head-weeks; what it got of game, small prey and carrion, as shares of the
 * need; the share of the week's party-days it hunted; the game rate its hunt expected, as a share of the family's need a
 * party-day (grown and half the young); its reach ([inflation.ecology.reachOf]) and the parts of it (the water tether, the
 * biting insects, crags); its young a grown head; its game [--game] a km²; the winter share (Dec-Mar).
 *
 * Usage: hungry-weeks (--load FILE | --seed N ...) [--years N] [--hunter cheetah] [--game gazelle]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { l -> for (o in listOf("--years", "--hunter", "--game")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land
    val hk = f.kinds.indexOfFirst { it.name == (opt("--hunter") ?: "cheetah") }
    val gk = f.kinds.indexOfFirst { it.name == (opt("--game") ?: "gazelle") }
    val s = f.kinds[hk]; val party = partyHeads(s)
    val edges = floatArrayOf(0.25f, 0.5f, 0.75f, 0.9f, 0.99f, Float.MAX_VALUE)
    val names = listOf("0-0.25", "0.25-0.5", "0.5-0.75", "0.75-0.9", "0.9-0.99", "0.99+")
    // per bin: 0 heads, 1 game, 2 small, 3 carrion (x heads, shares of need), 4 hunted share, 5 expected/need, 6 with a hunt,
    // 7 reach, 8 tether, 9 unbitten, 10 access, 11 young a grown, 12 game a km², 13 winter, 14 cubs-present heads
    val acc = Array(edges.size) { Array(15) { DoubleAdder() } }
    val intakeAt = ConcurrentHashMap<Int, Float>()
    var on = false
    f.huntTrace = { k, p, intake, _, _, _, _ -> if (on && k == hk) intakeAt.merge(p, intake) { a, b -> maxOf(a, b) } }
    f.feedTrace = { k, p, need, meat, small, carrion, hunted, reach -> if (on && k == hk && need > 0f) {
        val pl = Place(p); val ad = f.adults[k][p]; val yo = f.young[k][p]
        val heads = ((ad + 0.5f * yo) * land.areaKm2[p]).toDouble()
        if (heads > 0.0) {
            val fed = (meat + small + carrion) / need; val a = acc[edges.indexOfFirst { fed < it }]
            val parties = ad * land.areaKm2[p] / party; val days = f.days.toFloat()
            a[0].add(heads); a[1].add(heads * meat / need); a[2].add(heads * small / need); a[3].add(heads * carrion / need)
            if (parties > 0f) a[4].add(heads * hunted / days)
            intakeAt[p]?.let { r -> val needDay = need * land.areaM2[p] / parties / days; if (needDay > 0f) { a[5].add(heads * r / needDay); a[6].add(heads) } }
            a[7].add(heads * reach); a[8].add(heads * f.tether(s, pl)); a[9].add(heads * f.unbitten(pl)); a[10].add(heads * HexFood.access(s, land.crag[p]))
            if (ad > 0f) a[11].add(heads * yo / ad); a[12].add(heads * (f.adults[gk][p] + f.young[gk][p]))
            val m = sim.weather.date.month; if (m == 11 || m <= 2) a[13].add(heads)
        } } }
    val weeks = years * sim.stepsPerYear
    repeat(weeks) { w -> on = w >= weeks - sim.stepsPerYear; intakeAt.clear(); sim.step() }
    println("hungry-weeks: ${s.name}, last of $years years, its weeks by how fed (animal food over need), weighted by feeding heads")
    println("  fed | head-weeks | game | small | carrion | week hunted | expected/family need a party-day (with a hunt) | reach | tether | unbitten | crags | young a grown | ${f.kinds[gk].name}/km² | winter")
    val all = acc.sumOf { it[0].sum() }
    for ((i, a) in acc.withIndex()) { val h = a[0].sum(); if (h <= 0.0) continue
        fun m(j: Int) = a[j].sum() / h
        val wh = a[6].sum()
        println("  %-9s | %.3f | %.2f | %.2f | %.2f | %.2f | %.2f (%.2f) | %.2f | %.2f | %.2f | %.2f | %.2f | %.2f | %.2f".format(names[i], h / all,
            m(1), m(2), m(3), m(4), if (wh > 0) a[5].sum() / wh else 0.0, wh / h, m(7), m(8), m(9), m(10), m(11), m(12), m(13)))
    }
}

package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import java.util.concurrent.atomic.DoubleAdder

/**
 * Where a resident hunter's hunting days go, over the last year: for hunter [--hunter], each offer its hunt took up
 * ([inflation.ecology.huntResidents]), weighted by the kills it made of it (parties x days hunted x kills a party-day
 * searching, over the party's time a day searching). Overall: kills a party-day of hunting, and the days a kill splits
 * into searching, stalks, handling, danger and eating. By game kind and part (grown, young): its share of the kills,
 * its kg and the kg eaten, the kill odds of a try, the tries a party-day searching (meetings it hunts on), the meeting
 * share left after it is seen ([inflation.ecology.goesOn] over the group), the seen-first odds, the search image, the
 * catchability, the game a km², and its days a kill (stalks, handling, danger, eating).
 *
 * Usage: kill-days (--load FILE | --seed N ...) [--years N] [--hunter cheetah]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { l -> for (o in listOf("--years", "--hunter")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna
    val hk = f.kinds.indexOfFirst { it.name == (opt("--hunter") ?: "cheetah") }
    val parts = listOf("grown", "young", "kept grown", "kept young")
    // per (kind, part): 0 kills, 1 kg, 2 eaten kg, 3 success, 4 tries a party-day, 5 met, 6 seen, 7 image, 8 catch, 9 dens,
    // 10 stalk, 11 handling, 12 danger, 13 eating days (each x kills)
    val by = HashMap<Pair<Int, Int>, Array<DoubleAdder>>()
    // overall: 0 party-days hunted, 1 kills, 2 searching party-days, 3 stalk, 4 handling, 5 danger, 6 eating (party-days)
    val tot = Array(7) { DoubleAdder() }
    var on = false
    f.offerTrace = { k, _, v -> if (on && k == hk) {
        val d = v[2]; val parties = v[3]; val rate = v[4]; val spentRate = v[5]
        val pd = (parties * d).toDouble()
        val kills = pd * rate / spentRate
        val key = Pair(v[0].toInt(), v[1].toInt())
        val a = synchronized(by) { by.getOrPut(key) { Array(14) { DoubleAdder() } } }
        a[0].add(kills); a[1].add(kills * v[14]); a[2].add(kills * v[13]); a[3].add(kills * v[6])
        a[4].add(kills * rate / (v[6] * v[8]).coerceAtLeast(1e-9f)); a[5].add(kills * v[7]); a[6].add(kills * v[17]); a[7].add(kills * v[8])
        a[8].add(kills * v[16]); a[9].add(kills * v[15]); a[10].add(kills * v[10]); a[11].add(kills * v[9]); a[12].add(kills * v[11]); a[13].add(kills * v[12])
        tot[1].add(kills); tot[3].add(kills * v[10]); tot[4].add(kills * v[9]); tot[5].add(kills * v[11]); tot[6].add(kills * v[12])
        // (The party-days and the searching share once a call: its first offer carries them.)
        if (v[20] == 0f) { tot[0].add(pd); tot[2].add(pd / spentRate) }
        } }
    val weeks = years * sim.stepsPerYear
    repeat(weeks) { w -> on = w >= weeks - sim.stepsPerYear; sim.step() }
    val s = f.kinds[hk]
    val kills = tot[1].sum(); val pd = tot[0].sum()
    println("kill-days: ${s.name} (${s.massKg} kg, party ${s.groupSize}), last of $years years")
    println("  party-days hunted %.0f, kills %.0f, kills a party-day hunting %.2f, days a kill %.2f".format(pd, kills, kills / pd, pd / kills))
    println("  a kill's days: searching %.2f | stalks %.2f | handling %.2f | danger %.3f | eating %.2f".format(
        tot[2].sum() / kills, tot[3].sum() / kills, tot[4].sum() / kills, tot[5].sum() / kills, tot[6].sum() / kills))
    println("  game | part | kill share | kg | eaten kg | kill odds a try | tries a party-day searching | met share | seen first | image | catchable | game/km² | stalk d | handling d | danger d | eating d")
    for ((key, a) in by.entries.sortedByDescending { it.value[0].sum() }) { val n = a[0].sum(); if (n <= 0.0 || n / kills < 0.005) continue
        fun m(j: Int) = a[j].sum() / n
        println("  %-10s | %-10s | %.3f | %.1f | %.1f | %.2f | %.2f | %.3f | %.2f | %.2f | %.2f | %.2f | %.2f | %.2f | %.3f | %.2f".format(
            f.kinds[key.first].name, parts[key.second], n / kills, m(1), m(2), m(3), m(4), m(5), m(6), m(7), m(8), m(9), m(10), m(11), m(12), m(13)))
    }
}

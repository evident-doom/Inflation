package inflation.tools

import inflation.ecology.HexFauna
import inflation.ecology.trace.Tally
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * What holds each resident hunter where it is, over [--years]: its heads, how well fed, where its food came from (game,
 * small prey, carrion and bones, as shares of its need: [HexFauna.hunterBudget]), the share of its parties' days it spent
 * hunting to get its game, and what killed it, a head a year by cause. A hunter far from its food's limit spends few of
 * its days hunting and dies of anything but hunger; one at its limit hunts all week and starves.
 *
 * Usage: hunter-budget (--world NAME | --load FILE | --seed N ...) [--years N]
 */
fun main(args: Array<String>) {
    val years = args.indexOf("--years").takeIf { it >= 0 }?.let { args[it + 1].toInt() } ?: 1
    val rest = args.toMutableList().also { i -> val j = i.indexOf("--years"); if (j >= 0) { i.removeAt(j); i.removeAt(j) } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n
    val kinds = fauna.kinds; val nk = kinds.size
    val hunters = kinds.indices.filter { kinds[it].carnivore }
    val byName = kinds.withIndex().associate { (k, s) -> s.name to k }
    val budget = DoubleArray(HexFauna.BUDGET * nk)
    val headSteps = DoubleArray(nk); val fedW = DoubleArray(nk)
    val deaths = Array(nk) { HashMap<String, Double>() }
    for (a in fauna.hunterBudget) a.reset()
    val steps = years * sim.stepsPerYear
    repeat(steps) {
        sim.step()
        for ((i, a) in fauna.hunterBudget.withIndex()) budget[i] += a.sumThenReset()
        for ((key, v) in fauna.deaths) { val k = byName[Tally.kindOf(key)] ?: continue; deaths[k].merge(Tally.whatOf(key), v, Double::plus) }
        for (k in hunters) for (p in 0 until n) {
            val h = ((fauna.adults[k][p] + fauna.young[k][p]) * land.areaKm2[p]).toDouble(); if (h <= 0.0) continue
            headSteps[k] += h; fedW[k] += h * fauna.fed[k][p]
        }
    }
    println("hunter-budget: over $years years, resident hunters")
    println("kind              heads    fed | need from: game  small carrion+bones | days hunting | deaths a head a year: all, the five most")
    for (k in hunters) {
        val s = kinds[k]; val o = HexFauna.BUDGET * k
        val heads = headSteps[k] / steps; if (heads <= 0.0) continue
        val need = budget[o].coerceAtLeast(1e-9)
        val dk = deaths[k].mapValues { it.value / heads / years }
        val top = dk.entries.sortedByDescending { it.value }.take(5).joinToString(", ") { "%s %.2f".format(it.key, it.value) }
        println("%-14s %8.0f  %.2f |      %5.2f  %5.2f   %5.2f        |    %5.2f     | %.2f: %s".format(s.name, heads, fedW[k] / headSteps[k],
            budget[o + 1] / need, budget[o + 2] / need, budget[o + 3] / need, budget[o + 4] / budget[o + 5].coerceAtLeast(1e-9), dk.values.sum(), top))
    }
    // (Packs and bands as they ate, from the groups' ledger: what their hunting got of their need.)
    val gs = sim.groups
    val packs = gs.kinds.filter { !it.human && gs.count(it) > 0 }
    if (packs.isNotEmpty()) println("packs now: " + packs.joinToString(", ") { "%s %d".format(it.name, gs.count(it)) })
}

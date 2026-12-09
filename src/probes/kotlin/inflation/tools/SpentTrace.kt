package inflation.tools

import inflation.ecology.Hazards
import inflation.tools.fauna.FaunaCheckOptions

/**
 * Whether the burnt-protein counter ([inflation.ecology.HexFauna.spent]) has run past what kills ([Hazards.starveDays]) for
 * chronically lean plant-eaters, so that hunger kills no more of them ([Hazards.starvedRise] is 0 once the share is 1).
 * Each week of [--weeks] (a year by default), for each kind and each place with heads: the week's hunger odds as the model
 * reckons them ([Hazards.hunger] at the place's [spent] and fed), and as they would be for animals with nothing burnt yet
 * (spent 0) at the same fed, weighted by heads; the share of heads whose place's counter stands past [starveDays] x 1.5 (the
 * share every animal has died by, [Hazards.STARVE_SPREAD]); and the kind's hunger deaths as the residents' ledger booked them.
 * So: the deaths the counter lets through, against those a fresh animal of the same feeding would suffer.
 *
 * Usage: spent-trace (--world NAME | --load FILE | --seed N ...) [--weeks N] [--kinds a,b,c]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val rest = args.toMutableList().also { l -> for (o in listOf("--weeks", "--kinds")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val f = sim.fauna; val land = sim.land; val n = land.n
    val weeks = opt("--weeks")?.toInt() ?: sim.stepsPerYear
    val eaters = f.kinds.indices.filter { val s = f.kinds[it]; !s.carnivore && !s.human }
    val shown = opt("--kinds")?.split(",")?.mapNotNull { nm -> f.kinds.indexOfFirst { it.name == nm }.takeIf { it >= 0 } } ?: eaters
    val names = f.kinds.indices.associateBy { f.kinds[it].name }
    // [kind]: head-weeks, head-weeks past 1.5 starve days, mean spent x heads, odds x heads (model), odds x heads (fresh), head-weeks fed under 0.6, ledgered hunger deaths
    val acc = Array(f.kinds.size) { DoubleArray(7) }
    val days = sim.clock.days
    repeat(weeks) {
        for (k in shown) { val s = f.kinds[k]; val sd = Hazards.starveDays(s); val a = acc[k]
            for (p in 0 until n) {
                val h = ((f.adults[k][p] + f.young[k][p]) * land.areaKm2[p]).toDouble(); if (!(h > 0.0)) continue
                val fd = f.fed[k][p]; val sp = f.spent[k][p]
                a[0] += h; if (sp > 1.5f * sd) a[1] += h; a[2] += h * sp / sd
                a[3] += h * Hazards.hunger(s, sp, fd, days); a[4] += h * Hazards.hunger(s, 0f, fd, days)
                if (fd < Hazards.hungerLine(s)) a[5] += h
            } }
        sim.step()
        for ((key, v) in f.deaths) { val k = names[inflation.ecology.trace.Tally.kindOf(key)] ?: continue
            if (inflation.ecology.trace.Tally.whatOf(key) == "hunger") acc[k][6] += v }
    }
    println("spent-trace over $weeks weeks of $days days: per kind, head-weighted: spent against starve days / share of heads past 1.5 starve days / hunger odds a head a year as the model has them and for a fresh animal (spent 0) at the same fed / share of head-weeks fed under the hunger line / hunger deaths a head a year booked")
    val perYear = 365.0 / days
    for (k in shown) { val s = f.kinds[k]; val a = acc[k]; if (a[0] <= 0.0) continue
        val meanHeads = a[0] / weeks
        println("%-14s spent %6.1f x starve days (%.0f d), past 1.5: %3.0f%%; hunger a head a year: model %.4f, fresh %.4f; fed under line %3.0f%%; booked deaths %.4f".format(
            s.name, a[2] / a[0], Hazards.starveDays(s), 100 * a[1] / a[0], a[3] / a[0] * perYear, a[4] / a[0] * perYear, 100 * a[5] / a[0], a[6] / meanHeads / (weeks * days) * 365.0)) }
}

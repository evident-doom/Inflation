package inflation.tools

import inflation.ecology.HexSim
import inflation.ecology.trace.Tally
import inflation.tools.fauna.FaunaCheckOptions
import kotlin.math.ln

/**
 * What holds each kind: which of its births and deaths answer to its own numbers. A cause's share of the deaths does not
 * say it: a death that takes the same share a head at any density only lowers the growth rate, and the level is set by the
 * causes whose rates a head rise (or births fall) with density, however small their share.
 *
 * So a press: from the same save, run [--weeks] (a year by default) twice with a kind's heads (grown, young and those
 * dispersing) scaled by [--low] and by [--high] at the start, and compare its rates a head a year, cause by cause.
 * The response of each is (rate at high - rate at low) / ln(high / low): a head's yearly rate per e-fold of density.
 * A death cause with a positive response, or births with a negative one, regulates; the net (births - deaths) response is
 * the kind's regulation as a whole (negative: held; near 0: nothing in a year answers to its numbers). Its share of the
 * net is how much of the holding each cause does. The run also gives each other kind's heads at the end, high against
 * low: who answers to this kind (its hunters, its competitors).
 *
 * With --joint, the kinds listed are scaled together in one pair of runs (say all the grazers), so food shared between
 * them shows where one kind alone would not.
 *
 * One year is the short-term response: hunters' territories follow their game's mean over time and plants carry the
 * grazing on, so slow feedbacks show only in part.
 *
 * Usage: regulation (--world NAME | --load FILE ...) [--weeks N] [--kinds a,b,c] [--low 0.7] [--high 1.4] [--joint]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val joint = "--joint" in args
    val low = opt("--low")?.toFloat() ?: 0.7f
    val high = opt("--high")?.toFloat() ?: 1.4f
    require(low > 0f && high > low) { "--low must be above 0 and --high above it" }
    val rest = args.toMutableList().also { l ->
        for (o in listOf("--weeks", "--kinds", "--low", "--high")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } }
        l.remove("--joint")
    }
    val options = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray())
    val first = options.start()
    val weeks = opt("--weeks")?.toInt() ?: first.stepsPerYear
    val perYear = first.stepsPerYear.toDouble() / weeks
    val names = first.fauna.kinds.map { it.name }
    fun heads(sim: HexSim, k: Int): Double { val f = sim.fauna; var h = 0.0
        for (p in 0 until sim.land.n) h += (f.adults[k][p] + f.young[k][p]) * sim.land.areaKm2[p]
        return h + (f.dispersing?.get(k)?.sum() ?: 0f) }
    val residents = first.fauna.kinds.indices.filter { !first.fauna.kinds[it].human && heads(first, it) > 0.0 }
    val chosen = opt("--kinds")?.split(",")?.map { nm -> names.indexOf(nm).also { require(it >= 0) { "no kind $nm; the kinds are $names" } } } ?: residents
    var reuse: HexSim? = first

    /** One arm's books: for each kind, head-weeks, births, deaths by cause, fed x head-weeks, and its heads at the end. */
    class Arm(n: Int) {
        val headWeeks = DoubleArray(n); val births = DoubleArray(n); val fedWeeks = DoubleArray(n); val end = DoubleArray(n)
        val deaths = Array(n) { HashMap<String, Double>() }
    }
    fun run(scaled: List<Int>, factor: Float): Arm {
        val sim = reuse ?: options.start(); reuse = null
        val f = sim.fauna; val n = f.kinds.size; val area = sim.land.areaKm2
        for (k in scaled) {
            for (p in 0 until sim.land.n) { f.adults[k][p] *= factor; f.young[k][p] *= factor }
            f.dispersing?.get(k)?.let { pool -> for (i in pool.indices) pool[i] *= factor }
        }
        val arm = Arm(n)
        val byName = f.kinds.indices.associateBy { f.kinds[it].name }
        repeat(weeks) {
            for (k in residents) { var h = 0.0; var fd = 0.0
                for (p in 0 until sim.land.n) { val x = ((f.adults[k][p] + f.young[k][p]) * area[p]).toDouble(); h += x; fd += x * f.fed[k][p] }
                arm.headWeeks[k] += h; arm.fedWeeks[k] += fd }
            sim.step()
            for (k in residents) arm.births[k] += f.bornThisWeek[k]
            for ((key, v) in f.deaths) { val k = byName[Tally.kindOf(key)] ?: continue; arm.deaths[k].merge(Tally.whatOf(key), v, Double::plus) }
        }
        for (k in residents) arm.end[k] = heads(sim, k)
        return arm
    }

    val e = ln(high.toDouble() / low)
    println("regulation over $weeks weeks: each kind's rates a head a year with its heads scaled by $low and by $high at the start;" +
        " response = (rate at $high - rate at $low) / ln($high/$low). Deaths with a positive response, births with a negative one, hold it.")
    fun report(k: Int, lo: Arm, hi: Arm) {
        val s = names[k]
        if (lo.headWeeks[k] <= 0.0 || hi.headWeeks[k] <= 0.0) { println("\n$s: none in one arm"); return }
        fun rate(a: Arm, x: Double) = x / a.headWeeks[k] * weeks * perYear
        val bLo = rate(lo, lo.births[k]); val bHi = rate(hi, hi.births[k])
        val causes = (lo.deaths[k].keys + hi.deaths[k].keys).toSortedSet()
        val dLo = causes.associateWith { rate(lo, lo.deaths[k][it] ?: 0.0) }; val dHi = causes.associateWith { rate(hi, hi.deaths[k][it] ?: 0.0) }
        val totLo = dLo.values.sum(); val totHi = dHi.values.sum()
        val net = ((bHi - totHi) - (bLo - totLo)) / e
        println()
        println("%s: heads a mean %.0f / %.0f, fed %.2f / %.2f, births a head a year %.3f / %.3f (response %+.3f), deaths %.3f / %.3f; net response %+.3f%s".format(
            s, lo.headWeeks[k] / weeks, hi.headWeeks[k] / weeks, lo.fedWeeks[k] / lo.headWeeks[k], hi.fedWeeks[k] / hi.headWeeks[k],
            bLo, bHi, (bHi - bLo) / e, totLo, totHi, net, if (net < 0.0) "" else "  (NOT held within the run)"))
        val rows = buildList {
            add(Triple("births (fewer)", -(bHi - bLo) / e, bLo))
            for (c in causes) add(Triple(c, (dHi[c]!! - dLo[c]!!) / e, dLo[c]!!))
        }.sortedByDescending { it.second }
        for ((c, r, base) in rows) if (base > 1e-4 || kotlin.math.abs(r) > 1e-4)
            println("   %-30s rate at low %.4f, response %+.4f, %5.0f%% of the holding".format(c, base, r, if (net < 0.0) 100.0 * r / -net else Double.NaN))
        val others = residents.filter { it != k && lo.end[it] > 0.0 }.map { it to (hi.end[it] / lo.end[it] - 1.0) }
            .sortedByDescending { kotlin.math.abs(it.second) }.take(6)
        println("   others at the end, high against low: " + others.joinToString(", ") { (o, d) -> "%s %+.1f%%".format(names[o], 100 * d) })
    }
    if (joint) {
        val lo = run(chosen, low); val hi = run(chosen, high)
        println("(scaled together: ${chosen.joinToString { names[it] }})")
        for (k in chosen) report(k, lo, hi)
    } else for (k in chosen) {
        val lo = run(listOf(k), low); val hi = run(listOf(k), high)
        report(k, lo, hi)
    }
}

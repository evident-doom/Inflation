package inflation.tools

import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome
import java.util.concurrent.atomic.DoubleAdder

/**
 * A resident kind's year by kind of country ([inflation.world.HexCountry.kind], as each place is when the run begins), for
 * where it stands thin against where it stands thick: each country's heads a km² (grown and young, and those dispersing in
 * a hex's pool, on its places by area), and the change in its heads over each phase of the step, a head a year: births
 * ([inflation.ecology.HexFauna.bornTrace]); the deaths of the births-and-deaths phase (its change less the births: hunger,
 * cold, sickness, age and the rest, [inflation.ecology.breedAndDie]); the grazing phase's (the resident hunters' kills,
 * [inflation.ecology.huntResidents]); the moving phase's (net heads come in or gone out, to the pool and from it, so to
 * other countries: [inflation.ecology.HexFauna.phases]); and the groups' phases' (packs' and people's kills, and any
 * other). The net is the change of its heads over the year. So: whether a country is thin for its births, its deaths or
 * its emigrants.
 *
 * Usage: kind-budget (--load FILE | --seed N ...) [--years N] [--kind gazelle]  (the last year is reported)
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 1
    val rest = args.toMutableList().also { l -> for (o in listOf("--years", "--kind")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    var hook: ((String) -> Unit)? = null
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    sim.afterPhase = { phase -> hook?.invoke(phase) }
    val land = sim.land; val fauna = sim.fauna; val n = land.n
    val name = opt("--kind") ?: "gazelle"
    val k = fauna.kinds.indexOfFirst { it.name == name }
    require(k >= 0) { "no kind $name" }
    val nb = Biome.entries.size
    val country = IntArray(n) { land.country.kind[it] }
    val area = DoubleArray(nb); for (p in 0 until n) area[country[p]] += land.areaKm2[p].toDouble()
    val hexArea = FloatArray(fauna.hex.size); for (p in 0 until n) hexArea[fauna.hw.placeHex[p].i] += land.areaKm2[p]
    fun totals(into: DoubleArray) {
        into.fill(0.0)
        val a = fauna.adults[k]; val y = fauna.young[k]; val pool = fauna.dispersing?.get(k)
        for (p in 0 until n) { val km2 = land.areaKm2[p].toDouble(); var h = (a[p] + y[p]) * km2
            if (pool != null) { val x = fauna.hw.placeHex[p].i; if (hexArea[x] > 0f) h += pool[x] * km2 / hexArea[x] }
            into[country[p]] += h }
    }
    val births = Array(nb) { DoubleAdder() }
    var on = false
    fauna.bornTrace = { kk, p, born -> if (on && kk == k) births[country[p]].add(born.toDouble()) }
    val last = DoubleArray(nb); val now = DoubleArray(nb)
    val byPhase = LinkedHashMap<String, DoubleArray>()
    val heads = DoubleArray(nb); var counted = 0
    totals(last)
    hook = { phase -> totals(now); if (on) { val d = byPhase.getOrPut(phase) { DoubleArray(nb) }; for (b in 0 until nb) d[b] += now[b] - last[b] }; now.copyInto(last) }
    val weeks = years * sim.stepsPerYear
    repeat(weeks) { w ->
        on = w >= weeks - sim.stepsPerYear
        sim.step()
        if (on) { counted++; totals(now); for (b in 0 until nb) heads[b] += now[b] }
    }
    val groupPhases = byPhase.keys.filter { !it.startsWith("residents:") && it !in setOf("food stocks", "water life", "soil and small life") }
    println("kind-budget: $name, last of $years years; by country as the run began: heads/km², then each a head a year: births | deaths in births-and-deaths | grazing (resident hunters' kills) | moving (net in) | groups' phases (packs, people) | other | net")
    println("  (groups' phases: ${groupPhases.filter { p -> (0 until nb).any { kotlin.math.abs(byPhase[p]!![it]) > 0.5 } }.joinToString(", ")})")
    for (b in (0 until nb).sortedByDescending { heads[it] }) {
        val h = heads[b] / counted; if (h < 0.002 * heads.sum() / counted) continue
        fun ph(name: String) = (byPhase[name]?.get(b) ?: 0.0) / h
        val born = births[b].sum() / h
        val breed = ph("residents: births, deaths"); val graze = ph("residents: grazing"); val move = ph("residents: moving")
        val groups = groupPhases.sumOf { ph(it) }
        val net = byPhase.values.sumOf { it[b] } / h
        val other = net - breed - graze - move - groups
        println("  %-22s %.2f/km² | %+.2f | %+.2f | %+.2f | %+.2f | %+.2f | %+.2f | %+.2f".format(Biome.entries[b].label, h / area[b], born, breed - born, graze, move, groups, other, net))
    }
}

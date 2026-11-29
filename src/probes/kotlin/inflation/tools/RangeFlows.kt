package inflation.tools

import inflation.ecology.FaunaKind
import inflation.ecology.PhaseWatch
import inflation.ecology.neighbourPlaces
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * Where the heads of the thin land about each resident hunter's range go, over years, not one ([RangeGaps] saw the land next
 * door gain a fifth over a year and yet stay at a third of its room for decades). The places are classed once, as the run
 * begins, by steps from the places the kind holds (0.01 a km² or more): held, next door, 2-3 steps, 4 or more; and the
 * classes are kept. Each quarter it prints the grown, the young and the kind's dispersers waiting in a hex's pool (on the
 * hex's places, by area) on each class's places, and the share of the land next door and farther that holds 0.01 or more
 * by then. So a gain within the year that is lost again shows its season, and land that fills shows as it fills.
 *
 * Usage: range-flows (--world NAME | --load FILE | --seed N ...) [--years N] [--kinds a,b,...]
 */
fun main(args: Array<String>) {
    fun opt(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args[it + 1] }
    val years = opt("--years")?.toInt() ?: 5
    val rest = args.toMutableList().also { i -> for (o in listOf("--years", "--kinds")) { val j = i.indexOf(o); if (j >= 0) { i.removeAt(j); i.removeAt(j) } } }
    // (Set before the world is built, which builds its phases watched: [PhaseWatch].)
    var hook: ((String) -> Unit)? = null
    PhaseWatch.after = { phase -> hook?.invoke(phase) }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    val land = sim.land; val fauna = sim.fauna; val n = land.n
    val kinds = fauna.kinds
    val names = opt("--kinds")?.split(",")?.map { it.trim() }
    val hunters = kinds.indices.filter { kinds[it].carnivore && !kinds[it].human && (names == null || kinds[it].name in names) }
    val classes = listOf("held", "next door", "2-3 steps", "4+ steps")
    val cls = Array(kinds.size) { IntArray(n) }
    for (k in hunters) {
        val fk = FaunaKind(k); val a = fauna.adults[k]; val y = fauna.young[k]; val d = cls[k]
        d.fill(Int.MAX_VALUE)
        var frontier = ArrayList<Int>()
        for (p in 0 until n) if (a[p] + y[p] >= 0.01f) { d[p] = 0; frontier.add(p) }
        var step = 0
        while (frontier.isNotEmpty() && step < 4) {
            step++
            val next = ArrayList<Int>()
            for (p in frontier) fauna.neighbourPlaces(fk, Place(p)) { q -> if (d[q] == Int.MAX_VALUE) { d[q] = step; next.add(q) } }
            frontier = next
        }
        for (p in 0 until n) d[p] = when (d[p]) { 0 -> 0; 1 -> 1; 2, 3 -> 2; else -> 3 }
    }
    val area = land.areaKm2
    // A hex's land, for its pool by area.
    val hexArea = FloatArray(fauna.hex.size)
    for (p in 0 until n) hexArea[fauna.hw.placeHex[p].i] += area[p]
    fun report(label: String) {
        println("== $label")
        for (k in hunters) {
            val a = fauna.adults[k]; val y = fauna.young[k]; val pool = fauna.dispersing?.get(k)
            val g = DoubleArray(4); val yo = DoubleArray(4); val po = DoubleArray(4); val km = DoubleArray(4); val full = DoubleArray(4)
            for (p in 0 until n) {
                val c = cls[k][p]; val km2 = area[p].toDouble()
                g[c] += a[p] * km2; yo[c] += y[p] * km2; km[c] += km2
                if (a[p] + y[p] >= 0.01f) full[c] += km2
                if (pool != null) { val h = fauna.hw.placeHex[p].i; if (hexArea[h] > 0f) po[c] += pool[h] * km2 / hexArea[h] }
            }
            println("  %-14s ".format(kinds[k].name) + classes.indices.joinToString(" | ") { c ->
                "%s %.0f+%.0f young, pool %.0f, %.0f%% at 0.01".format(classes[c], g[c], yo[c], po[c], 100 * full[c] / km[c].coerceAtLeast(1e-9)) })
        }
    }
    // Each class's grown, young and pool now ([0..3] grown, [4..7] young, [8..11] pool), and their change over each phase, summed over a year.
    fun totals(k: Int, into: DoubleArray) {
        into.fill(0.0)
        val a = fauna.adults[k]; val y = fauna.young[k]; val pool = fauna.dispersing?.get(k)
        for (p in 0 until n) {
            val c = cls[k][p]; val km2 = area[p].toDouble()
            into[c] += a[p] * km2; into[4 + c] += y[p] * km2
            if (pool != null) { val h = fauna.hw.placeHex[p].i; if (hexArea[h] > 0f) into[8 + c] += pool[h] * km2 / hexArea[h] }
        }
    }
    val last = Array(kinds.size) { DoubleArray(12) }; val now = DoubleArray(12)
    val byPhase = Array(kinds.size) { LinkedHashMap<String, DoubleArray>() }
    for (k in hunters) totals(k, last[k])
    fun phaseReport(year: Int) {
        println("== year $year: change over the year by phase, heads, by the class of the places as the run began; grown / young / pool")
        for (k in hunters) {
            println("  " + kinds[k].name)
            for ((ph, d) in byPhase[k]) {
                if ((0 until 12).all { kotlin.math.abs(d[it]) < 0.5 }) continue
                println("    %-34s ".format(ph) + classes.indices.joinToString(" | ") { c -> "%s %+.0f / %+.0f / %+.0f".format(classes[c], d[c], d[4 + c], d[8 + c]) })
            }
            byPhase[k].clear()
        }
    }
    hook = { phase ->
        for (k in hunters) {
            totals(k, now)
            val d = byPhase[k].getOrPut(phase) { DoubleArray(12) }
            for (i in 0 until 12) d[i] += now[i] - last[k][i]
            now.copyInto(last[k])
        }
    }
    val perYear = sim.stepsPerYear; val quarter = maxOf(1, perYear / 4)
    report("start, ${sim.weather.date}")
    for (step in 1..years * perYear) {
        sim.step()
        if (step % quarter == 0) report("year ${(step - 1) / perYear + 1} quarter ${((step - 1) % perYear) / quarter + 1}, ${sim.weather.date}")
        if (step % perYear == 0) phaseReport(step / perYear)
    }
    // What the dispersers' ground costs to keep ([inflation.ecology.disperse]): its entries, and the hexes they hold.
    val ground = fauna.dispersalGround
    var hexes = 0L; for (g in ground.values) hexes += g.hexes.size
    println("dispersal ground: %d entries, %d hexes, some %.0f MB".format(ground.size, hexes, hexes * 12.0 / 1e6))
}

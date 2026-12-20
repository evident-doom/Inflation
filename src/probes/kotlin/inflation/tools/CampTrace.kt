package inflation.tools

import inflation.ecology.Reckoned
import inflation.ecology.ReckonTerm
import inflation.ecology.RECKON_JUDGED
import inflation.ecology.RECKON_SUMS
import inflation.ecology.Thresholds
import inflation.ecology.bandLiving
import inflation.ecology.livesFixed
import inflation.ecology.bandPeopleByHex
import inflation.ecology.hexFoodNow
import inflation.ecology.housesAt
import inflation.ecology.houseSaves
import inflation.ecology.moveDays
import inflation.ecology.pinnedHome
import inflation.ecology.shuns
import inflation.ecology.storesFetched
import inflation.ecology.SPREAD_SOFTNESS
import inflation.ecology.SeasonFood
import inflation.ecology.FoodFrom
import inflation.ecology.trace.Tally
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Biome

/**
 * Who lives settled and who moves, by kind of country, over a year (every step): for the Natufian balance (settled base
 * camps in woodland and edge country by water, mobile bands on the steppe). For each kind of country where bands camp:
 * band-years, people; the share of band-steps living fixed ([inflation.ecology.livesFixed]: a house lived in, fresh sowing,
 * a palisade), with a standing house, settled as the census has it ([inflation.ecology.bandLiving]: at home or half a year
 * at the camp), on a river; camp shifts within the hex a band-year (fouling, the only reason a camp shifts there), moves to
 * another hex a band-year; and the same moves for bands living fixed and not. Then by food swing in thirds; and, with
 * planTrace=true in the config, why planning bands went or stayed.
 *
 * Usage: camp-trace (--world NAME | --load FILE | --seed N ...)
 */
fun main(args: Array<String>) {
    val sim = FaunaCheckOptions.parse((args.toList() + listOf("--years", "1")).toTypedArray()).start()
    val hw = sim.hw; val land = sim.land; val perYear = sim.stepsPerYear
    val nb = Biome.entries.size
    // (Per kind of country: band-steps, people-steps, fixed, house, settled, river, shifts, hex moves, fixed steps' shifts+moves, loose steps' shifts+moves.)
    val s = Array(nb) { DoubleArray(12) }
    // (Time away from the home hex, people-weighted: per kind of country, fixed and loose apart: people, people x away.)
    val away = Array(nb) { DoubleArray(4) }
    // (Time away by month: [month][country][fixed people, x away, loose people, x away].)
    val awayM = Array(12) { Array(nb) { DoubleArray(4) } }
    // (Once a month, for loose bands at home in their spread, people-weighted, by country: people, move-walk cost, stores cost,
    // houses cost, ln best food a head beside over home's, open hexes beside, away the target asks, away now, home food a head
    // over need, hexes beside of another kind of country, hexes beside crowded more than home a head, best beside's own country is steppe.)
    val why = Array(nb) { DoubleArray(12) }
    // (The pull's foods at loose bands' home hexes, people-weighted: [country][season of 4 (3 months each)][SeasonFood]; and
    // bands' food by where it came from, [country][FoodFrom], people-weighted, at the year's end.)
    val pull = Array(nb) { Array(4) { DoubleArray(SeasonFood.entries.size) } }
    val diet = Array(nb) { DoubleArray(FoodFrom.entries.size) }
    val sampleEvery = (perYear / 12).coerceAtLeast(1)
    val lastHex = HashMap<Int, Int>()
    val lastPlace = HashMap<Int, Int>(); var placeMoves = 0.0; var bandSteps = 0.0
    // (Per band: steps, steps fixed, shifts, moves, swing.)
    val perBand = HashMap<Int, DoubleArray>()
    for (b0 in sim.groups.groups) b0.band?.shiftsUncounted = 0
    for (step in 0 until perYear) {
        sim.step()
        val month = sim.weather.date.month.coerceIn(0, 11)
        if (step % sampleEvery == 0) whyHome(sim.groups, why, Array(nb) { pull[it][month / 3] })
        for (g in sim.groups.groups) {
            val b = g.band ?: continue
            if (!g.alive) continue
            val h = hw.placeHex[g.place]
            val c = land.country.kind[g.place.i]
            val fixed = b.livesFixed()
            val moved = lastHex.put(g.id, h.i)?.let { if (it != h.i) 1.0 else 0.0 } ?: 0.0
            lastPlace.put(g.id, g.place.i)?.let { if (it != g.place.i) placeMoves += 1.0 }; bandSteps += 1.0
            val shifts = b.shiftsUncounted.toDouble(); b.shiftsUncounted = 0
            val v = s[c]
            if (b.spreadHex == h.i) { val a = away[c]; val o = if (fixed) 0 else 2; a[o] += g.size.toDouble(); a[o + 1] += g.size * (1.0 - b.spread.home)
                val m = awayM[month][c]; m[o] += g.size.toDouble(); m[o + 1] += g.size * (1.0 - b.spread.home) }
            v[0] += 1.0; v[1] += g.size.toDouble(); if (fixed) v[2] += 1.0; if (b.house >= Thresholds.HOUSE_STANDING) v[3] += 1.0
            if (sim.groups.bandLiving(b) == Tally.Living.SETTLED) v[4] += 1.0
            if (sim.fauna.water.riverWidthM(h) > 0f) v[5] += 1.0
            v[6] += shifts; v[7] += moved
            if (fixed) { v[8] += 1.0; v[9] += shifts + moved } else { v[10] += 1.0; v[11] += shifts + moved }
            val p = perBand.getOrPut(g.id) { DoubleArray(5) }
            p[0] += 1.0; if (fixed) p[1] += 1.0; p[2] += shifts; p[3] += moved
            if (step == perYear - 1) {
                for (f in FoodFrom.entries) diet[c][f.ordinal] += g.size * b.foodFrom[f].toDouble()
                val mean = (0 until 12).sumOf { m -> b.monthSupply[m].toDouble() } / 12
                val spread = (0 until 12).sumOf { m -> val d = b.monthSupply[m] - mean; val y = b.supplySpread(m).toDouble(); d * d + y * y } / 12
                p[4] = kotlin.math.sqrt(spread) / mean.coerceAtLeast(1e-6)
            }
        }
    }
    val y = perYear.toDouble()
    println("camp-trace: by kind of country where bands camped, one year, every step")
    println("  %-24s %8s %8s %7s %7s %8s %7s %8s %8s %9s %9s".format("country", "band-yrs", "people", "fixed", "house", "settled", "river",
        "shifts/y", "moves/y", "fixed m/y", "loose m/y"))
    val all = DoubleArray(12)
    for (bi in (0 until nb).sortedByDescending { s[it][0] }) {
        val v = s[bi]; if (v[0] <= 0.0) continue
        for (i in v.indices) all[i] += v[i]
        row(Biome.entries[bi].label, v, y)
    }
    row("all", all, y)
    println("time away from the home hex, share (bands living fixed / not): " + (0 until nb).filter { away[it][0] + away[it][2] > 0 }.sortedByDescending { away[it][0] + away[it][2] }.joinToString(", ") { val a = away[it]; "%s %.2f / %.2f".format(Biome.entries[it].label, a[1] / a[0].coerceAtLeast(1e-9), a[3] / a[2].coerceAtLeast(1e-9)) })
    val top = (0 until nb).filter { away[it][0] + away[it][2] > 0 }.sortedByDescending { away[it][0] + away[it][2] }.take(4)
    println("time away by month (bands living fixed / not), months from the year's start:")
    for (bi in top) println("  %-24s ".format(Biome.entries[bi].label) + (0 until 12).joinToString(" ") { m -> val a = awayM[m][bi]
        "%.2f/%.2f".format(a[1] / a[0].coerceAtLeast(1e-9), a[3] / a[2].coerceAtLeast(1e-9)) })
    println("what holds loose bands home, monthly samples, people-weighted: walk cost, stores cost, houses cost, ln(best food a head beside / home), open hexes beside, away asked, away now, home food a head / need, beside of other country, beside poorer a head")
    for (bi in top) { val w = why[bi]; val n = w[0].coerceAtLeast(1e-9); if (w[0] <= 0.0) continue
        println("  %-24s %.3f %.3f %.3f %+.3f %.2f %.2f %.2f %.2f %.2f %.2f".format(Biome.entries[bi].label, w[1] / n, w[2] / n, w[3] / n, w[4] / n, w[5] / n, w[6] / n, w[7] / n, w[8] / n, w[9] / n, w[10] / n)) }
    println("the pull's foods at loose bands' homes, shares by season (months 0-2, 3-5, 6-8, 9-11): " + SeasonFood.entries.joinToString(" ") { it.name.lowercase() })
    for (bi in top) println("  %-24s ".format(Biome.entries[bi].label) + (0 until 4).joinToString("  |  ") { q -> val v = pull[bi][q]; val t = v.sum().coerceAtLeast(1e-9)
        v.joinToString(" ") { "%.2f".format(it / t) } })
    println("bands' food by where it came from, shares: " + FoodFrom.entries.joinToString(" ") { it.label })
    for (bi in top) { val v = diet[bi]; val t = v.sum().coerceAtLeast(1e-9); println("  %-24s ".format(Biome.entries[bi].label) + v.joinToString(" ") { "%.2f".format(it / t) }) }
    // (Whole-year bands only, by food swing, steadiest third first.)
    val whole = perBand.values.filter { it[0] >= perYear - 0.5 && it[4] > 0.0 }.sortedBy { it[4] }
    println("by food swing, thirds of bands there all year (steadiest first): bands, median swing, share of steps fixed, shifts a year, hex moves a year")
    for (t in 0..2) {
        val part = whole.subList(whole.size * t / 3, whole.size * (t + 1) / 3); if (part.isEmpty()) continue
        println("  third %d %6d %.3f %.3f %.2f %.2f".format(t + 1, part.size, part[part.size / 2][4], part.sumOf { it[1] / it[0] } / part.size,
            part.sumOf { it[2] } / part.size, part.sumOf { it[3] } / part.size))
    }
    // (How spread the bands' camp moves a year are: shifts and hex moves together, for bands there all year.)
    val mv = whole.map { it[2] + it[3] }.sorted()
    if (mv.isNotEmpty()) println("camp moves a year, bands there all year: none %.0f%%, median %.1f, 90th pct %.1f, most %.1f".format(
        100.0 * mv.count { it == 0.0 } / mv.size, mv[mv.size / 2], mv[mv.size * 9 / 10], mv.last()))
    println("place changes a band-year (any place, same hex or not): %.2f".format(placeMoves / bandSteps.coerceAtLeast(1.0) * y))
    val rc = sim.groups.planner.reckonCounts
    if ((0 until Reckoned.entries.size).any { rc[it] > 0 }) {
        val r = LongArray(rc.length()) { rc[it] }
        val weeks = Reckoned.entries.sumOf { r[it.ordinal] }.coerceAtLeast(1).toDouble()
        val judged = r[RECKON_JUDGED].coerceAtLeast(1).toDouble()
        println("planning bands' weighed weeks by why they went or stayed: " + Reckoned.entries.joinToString(", ") { "%s %.1f%%".format(it.label, 100.0 * r[it.ordinal] / weeks) })
        println("  judged a case in %.0f%% of weeks; its parts' mean, shares of a week: ".format(100.0 * r[RECKON_JUDGED] / weeks) +
            ReckonTerm.entries.joinToString(", ") { "%s %+.3f".format(it.label, r[RECKON_SUMS + it.ordinal] / 1e4 / judged) })
    }
}

private fun row(name: String, v: DoubleArray, y: Double) {
    val n = v[0]
    println("  %-24s %8.0f %8.0f %7.2f %7.2f %8.2f %7.2f %8.2f %8.2f %9.2f %9.2f".format(name, n / y, v[1] / y, v[2] / n, v[3] / n, v[4] / n, v[5] / n,
        v[6] / n * y, v[7] / n * y, if (v[8] > 0) v[9] / v[8] * y else 0.0, if (v[10] > 0) v[11] / v[10] * y else 0.0))
}

/** For loose bands at home in their spread, by country: what [inflation.ecology.flowSpreads] weighs (see [why] above). */
private fun whyHome(gs: inflation.ecology.HexGroups, why: Array<DoubleArray>, pull: Array<DoubleArray>) = with(gs) {
    val parts = FloatArray(SeasonFood.entries.size)
    val people = bandPeopleByHex()
    val food = HashMap<Int, Float>()
    fun foodAt(g: inflation.ecology.HexGroup, h: inflation.world.Hex) = food.getOrPut(h.i) { hexFoodNow(g.species, h) }
    for (g in groups) {
        val b = g.band ?: continue
        if (!g.alive || b.livesFixed() || pinnedHome(b)) continue
        val h = hw.placeHex[g.place]; if (b.spreadHex != h.i) continue
        val c = land.country.kind[g.place.i]
        val w = why[c]; val n = g.size.toDouble()
        parts.fill(0f); val unused = hexFoodNow(g.species, h, parts); check(unused >= 0f); for (k in parts.indices) pull[c][k] += n * parts[k] / kotlin.math.max(1f, people[h.i])
        val walk = 2f * moveDays(g, hex.hexKm.toFloat()) / (inflation.DAYS_PER_WEEK * tuning.bandFlowWeeks)
        val stores = storesFetched(g, b)
        val houses = if (b.atHome) b.house * houseSaves(b) / (g.species.dailyIntakeKg * inflation.world.Date.DAYS_PER_YEAR) else 0f
        val here = foodAt(g, h) / kotlin.math.max(1f, people[h.i])
        val houseYear = houseSaves(b) / (g.species.dailyIntakeKg * inflation.world.Date.DAYS_PER_YEAR)
        var best = Float.NEGATIVE_INFINITY; var open = 0; var other = 0; var poorer = 0; var tsum = 0f
        for (d in 0 until 6) {
            val q = hex.neighbour(h, d)
            if (q.none || hw.placesOf(q).isEmpty() || shuns(g, q)) continue
            open++
            val qc = land.country.kind[hw.placesOf(q)[0]]; if (qc != c) other++
            val roofed = if (b.keptFrom(q)) 0f else housesAt(g, q)
            val cost = kotlin.math.ln(kotlin.math.max(0.1f, 1f + walk + stores + houses - roofed * houseYear))
            val there = foodAt(g, q) / (people[q.i] + g.size)
            if (there < here) poorer++
            if (there > 0f && here > 0f) best = kotlin.math.max(best, kotlin.math.ln(there / here))
            tsum += if (there <= 0f) 0f else if (here <= 0f) kotlin.math.exp(30f) else kotlin.math.exp(kotlin.math.min(30f, (kotlin.math.ln(there / here) - cost) / SPREAD_SOFTNESS))
        }
        w[0] += n; w[1] += n * walk; w[2] += n * stores; w[3] += n * houses
        if (best.isFinite()) w[4] += n * best
        w[5] += n * open; w[6] += n * (tsum / (1f + tsum)); w[7] += n * (1f - b.spread.home)
        w[8] += n * (here / (g.species.dailyIntakeKg * inflation.world.Date.DAYS_PER_YEAR)); w[9] += n * other; w[10] += n * poorer
    }
}

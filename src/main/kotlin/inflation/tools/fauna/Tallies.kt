package inflation.tools.fauna

import inflation.weeksIn
import inflation.ecology.trace.Famine
import inflation.ecology.trace.PackHunger
import inflation.EnumFloats
import inflation.enumFloats
import inflation.world.Hex
import inflation.ecology.set
import inflation.ecology.get
import inflation.ecology.ADULT_YEARS
import inflation.ecology.trace.Tally
import inflation.ecology.campWeeksAt
import inflation.ecology.peopleCrowding
import inflation.ecology.hygieneAt
import inflation.ecology.catching
import inflation.ecology.ByBeast
import inflation.ecology.Catalogue
import inflation.ecology.trace.TallyKey
import inflation.ecology.Thresholds
import inflation.ecology.DeathCause
import inflation.ecology.trace.WeekStats
import inflation.ecology.Band
import inflation.ecology.FavourKind
import inflation.ecology.Built
import inflation.ecology.FoodFrom
import inflation.ecology.HerdFlow
import inflation.ecology.HexGroup
import inflation.ecology.HexSim
import inflation.ecology.Skill
import inflation.ecology.Species
import inflation.ecology.Tool
import inflation.ecology.Material
import inflation.ecology.Structure
import inflation.ecology.TRADED
import inflation.ecology.SOURCE_RINGS_KM
import inflation.ecology.nearestSourceKm
import inflation.ecology.worthDaysPerKg
import inflation.ecology.Tradition
import inflation.ecology.bandLiving
import inflation.ecology.boldness
import inflation.ecology.houseFoodAYear
import inflation.ecology.HouseAir
import inflation.ecology.HouseWorth
import inflation.ecology.houseLivesAYear
import inflation.ecology.HexWater.Companion.WEIR_RUN_SHARE
import inflation.ecology.WEIR_DAYS_PER_M
import inflation.ecology.WEIR_MAX_M
import inflation.ecology.WEIR_TEND_DAYS_PER_M
import inflation.ecology.WEIR_WOOD_KG_PER_M
import java.util.TreeMap
import kotlin.math.max
import kotlin.math.min
import inflation.world.get
import inflation.world.set
import inflation.world.Place
import inflation.world.Date

/** Deaths and births by "kind:cause" over the run, from the model's weekly ledgers. */
class DeathTally(private val sim: HexSim) {
    /** Deaths over the run by "kind:cause" (births as "kind:+born"). */
    val causes = TreeMap<TallyKey, Double>()
    /** [causes] as it stood when this year began. */
    private var before: Map<TallyKey, Double> = emptyMap()

    fun startYear() { before = causes.toMap() }

    fun week() {
        val fauna = sim.fauna; val groups = sim.groups
        for ((key, v) in fauna.deaths) causes.merge(key, v, Double::plus)
        for ((key, v) in groups.stats.deaths) causes.merge(key, v.toDouble(), Double::plus)
        for ((s, v) in groups.stats.kills) causes.merge(Tally.of(s.name, Tally.HUNTED), v.toDouble(), Double::plus)
        for ((s, v) in groups.stats.births) causes.merge(Tally.of(s.name, Tally.BORN), v.toDouble(), Double::plus)
    }

    /** What [key] came to this year. */
    fun thisYear(key: TallyKey) = (causes[key] ?: 0.0) - (before[key] ?: 0.0)

    fun printHuntersBornAndDied() {
        println("     hunters this year, born / died: " + sim.groups.kinds.filter { it.carnivore }.joinToString(", ") { s ->
            val born = thisYear(Tally.of(s.name, Tally.BORN))
            val died = causes.entries.filter { it.key.startsWith(Tally.of(s)) && !it.key.text.endsWith(Tally.BORN) }.sumOf { it.value - (before[it.key] ?: 0.0) }
            "%s %.0f / %.0f".format(s.name, born, died)
        })
    }

    /** This year's deaths of the residents, all kinds together, by cause. */
    fun printResidentDeathsThisYear() {
        val residentNames = sim.fauna.kinds.map { it.name }.toSet()
        val year = HashMap<String, Double>()
        for ((key, v) in causes) if (Tally.kindOf(key) in residentNames && Tally.whatOf(key) != Tally.BORN) year.merge(Tally.whatOf(key), v - (before[key] ?: 0.0), Double::plus)
        println("     resident deaths this year: " + year.entries.sortedByDescending { it.value }.filter { it.value >= 1.0 }
            .joinToString(", ") { "%s %.0f".format(it.key, it.value) })
    }

    fun printRunDeaths() {
        println("deaths over the run, by cause:")
        for (s in sim.fauna.kinds + sim.groups.kinds) {
            val c = causes.entries.filter { Tally.kindOf(it.key) == s.name && !it.key.text.endsWith(Tally.BORN) }
                .map { Tally.whatOf(it.key) to it.value }.sortedByDescending { it.second }
            val all = c.sumOf { it.second }.coerceAtLeast(1.0)
            println("  %-12s ".format(s.name) + c.filter { 100 * it.second / all >= 0.5 }.joinToString(", ") { (k, v) -> "$k %.0f%%".format(100 * v / all) })
        }
    }
}

/** The hunting and feeding tallies the groups keep ([WeekStats.hunting]), by year; and the grain people reaped. */
class HuntTally(private val sim: HexSim) {
    /** This year's tallies, and the hunters' fed sums and group-weeks, by kind. */
    val year = TreeMap<TallyKey, Int>()
    /** This year's meeting and culture tallies ([inflation.ecology.trace.Met]), summed over its weeks. */
    val meetingsYear = TreeMap<TallyKey, Int>()
    private val fedSum = HashMap<String, Double>()
    private val groupWeeks = HashMap<String, Int>()
    /** The tallies of the last whole year, and of this one so far. */
    val lastYear = HashMap<TallyKey, Int>()
    private val now = HashMap<TallyKey, Int>()
    /** Grain reaped by people in the last whole year, and in this one so far, t. */
    var grainReapedLastYear = 0.0; private set
    private var grainReapedNow = 0.0

    fun startYear() { year.clear(); meetingsYear.clear(); fedSum.clear(); groupWeeks.clear() }

    fun week() {
        val groups = sim.groups
        grainReapedNow += (groups.stats.hunting[Tally.of(Catalogue.HUMAN, Tally.OfKind.GRAIN_REAPED)] ?: 0) / 1000.0
        for ((key, v) in groups.stats.hunting) year.merge(key, v, Int::plus)
        for ((key, v) in groups.stats.hunting) now.merge(key, v, Int::plus)
        for ((key, v) in groups.stats.meetings) meetingsYear.merge(key, v, Int::plus)
        for (g in groups.groups) if (g.alive && g.species.carnivore) {
            fedSum.merge(g.species.name, g.fed.toDouble(), Double::plus)
            groupWeeks.merge(g.species.name, 1, Int::plus)
        }
    }

    fun endYear() {
        grainReapedLastYear = grainReapedNow; grainReapedNow = 0.0
        lastYear.clear(); lastYear.putAll(now); now.clear()
    }

    /** How the hunting went, per hunting party per week. */
    fun printHunting() {
        println("     hunting, per party a week (kills of residents / fed): " +
            sim.groups.kinds.filter { it.carnivore }.joinToString(", ") { s ->
            val gw = (groupWeeks[s.name] ?: 0).coerceAtLeast(1).toDouble()
            "%s %.2f / %.2f".format(s.name, (year[Tally.of(s, Tally.OfKind.KILLS_OF_RESIDENTS)] ?: 0) / gw, (fedSum[s.name] ?: 0.0) / gw)
        })
    }

    /** Where people's hides came from this year: kg a person from resident game, small pelts and their herds. */
    fun printPeoplesHides() {
        val heads = sim.groups.groups.filter { it.alive && it.species.human }.sumOf { it.size }.coerceAtLeast(1)
        fun kg(source: Tally.HideSource) = (year[Tally.hide(source)] ?: 0) / 1000.0 / heads
        println("     people's hides (kg a person this year: resident game / small pelts / herds): %.2f / %.2f / %.2f"
            .format(kg(Tally.HideSource.RESIDENTS), kg(Tally.HideSource.SMALL_PELTS), kg(Tally.HideSource.HERDS)))
    }

    /**
     * What each hunting kind's diet asked for and what each part brought, as shares of what it asked (what each eats
     * comes from what pays best; meat includes fish).
     */
    fun printHuntersFood() {
        println("     hunters' food (meat / small prey / carrion / plants, as shares of what they need): " +
            sim.groups.kinds.filter { it.carnivore }.joinToString(", ") { s ->
            val asked = (year[Tally.diet(s, Tally.DietPart.ASKED)] ?: 0).toDouble().coerceAtLeast(1.0)
            fun part(k: Tally.DietPart) = 100.0 * (year[Tally.diet(s, k)] ?: 0) / asked
            "%s %.0f/%.0f/%.0f/%.0f%%".format(s.name, part(Tally.DietPart.MEAT), part(Tally.DietPart.SMALL_PREY), part(Tally.DietPart.CARRION), part(Tally.DietPart.PLANTS))
        })
    }
}

/** How far groups go: km moved this year by kind; and where each resident kind is in January against July. */
class MovementTally(private val sim: HexSim) {
    val movedKm = HashMap<Species, Double>()
    /** Each resident kind's heads by hex in the year's first week, and its heads-weighted mean height then (m). */
    private var janResidents: Array<DoubleArray>? = null
    private var janHeight = DoubleArray(0)
    /** Each resident kind's January to July: the share of its heads in other hexes, in other [CELL_KM] cells, and its mean heights. */
    private val residentsMoved = HashMap<String, DoubleArray>()
    /**
     * Each resident kind's adults' heads-weighted mean height (m) in each month's first week. Adults only: the young born in
     * spring, more on some ground than other, would move the mean without any animal moving.
     */
    private var adultHeight = Array(sim.fauna.kinds.size) { DoubleArray(12) { Double.NaN } }

    /** Each resident kind's heads in each month's first week, for the height the flow took them per head ([HexFauna.climbed]). */
    private var monthHeads = Array(sim.fauna.kinds.size) { DoubleArray(12) }

    fun startYear() {
        residentsMoved.clear(); adultHeight = Array(sim.fauna.kinds.size) { DoubleArray(12) { Double.NaN } }
        monthHeads = Array(sim.fauna.kinds.size) { DoubleArray(12) }; for (c in sim.fauna.climbed) c.fill(0.0)
    }

    fun week(w: Int) {
        val groups = sim.groups; val hex = sim.hex
        if (w == 0) movedKm.clear()
        for (gr in groups.groups) if (gr.alive && gr.path.size > 1) movedKm.merge(gr.species, (gr.path.size - 1) * hex.hexKm, Double::plus)
        val date = sim.weather.date
        if (date.dayOfMonth <= sim.cfg.daysPerStep) {
            if (date.month == 0) residentsByHex().let { (byHex, height) -> janResidents = byHex; janHeight = height }
            if (date.month == 6) janResidents?.let { jan -> compareResidents(jan, residentsByHex()) }
            adultHeights(date.month)
        }
    }

    private fun adultHeights(month: Int) {
        val fauna = sim.fauna; val hw = sim.hw; val land = sim.land
        for (k in fauna.kinds.indices) {
            var m = 0.0; var heads = 0.0
            var all = 0.0
            for (p in 0 until fauna.n) {
                val v = (fauna.adults[k][p] * land.areaKm2[p]).toDouble(); m += v * hw.placeElevationM[p]; heads += v
                all += v + fauna.young[k][p] * land.areaKm2[p]
            }
            adultHeight[k][month] = if (heads > 0.0) m / heads else Double.NaN
            monthHeads[k][month] = all
        }
    }

    /** Each resident kind's heads by hex, and its heads-weighted mean height (m). */
    private fun residentsByHex(): Pair<Array<DoubleArray>, DoubleArray> {
        val fauna = sim.fauna; val hw = sim.hw; val land = sim.land
        val height = DoubleArray(fauna.kinds.size)
        val byHex = Array(fauna.kinds.size) { k ->
            val out = DoubleArray(sim.hex.size); var m = 0.0; var heads = 0.0
            for (p in 0 until fauna.n) {
                val v = ((fauna.adults[k][p] + fauna.young[k][p]) * land.areaKm2[p]).toDouble()
                out[hw.placeHex[p]] += v; m += v * hw.placeElevationM[p]; heads += v
            }
            height[k] = if (heads > 0.0) m / heads else 0.0
            out
        }
        return byHex to height
    }

    private fun compareResidents(jan: Array<DoubleArray>, now: Pair<Array<DoubleArray>, DoubleArray>) {
        val hex = sim.hex
        for ((k, s) in sim.fauna.kinds.withIndex()) {
            val a = jan[k]; val b = now.first[k]
            val ta = a.sum(); val tb = b.sum()
            if (ta <= 0.0 || tb <= 0.0) continue
            var byHex = 0.0
            val cellA = HashMap<Long, Double>(); val cellB = HashMap<Long, Double>()
            for (h in a.indices) {
                if (a[h] <= 0.0 && b[h] <= 0.0) continue
                byHex += kotlin.math.abs(a[h] / ta - b[h] / tb)
                val (x, y) = hex.centreKm(Hex(h))
                val cell = (x / CELL_KM).toLong() * 100_000 + (y / CELL_KM).toLong()
                cellA.merge(cell, a[h] / ta, Double::plus); cellB.merge(cell, b[h] / tb, Double::plus)
            }
            val byCell = (cellA.keys + cellB.keys).sumOf { kotlin.math.abs((cellA[it] ?: 0.0) - (cellB[it] ?: 0.0)) }
            residentsMoved[s.name] = doubleArrayOf(byHex / 2, byCell / 2, janHeight[k], now.second[k])
        }
    }

    /** How far the residents are in July from where they were in January. */
    fun printSeasons() {
        if (residentsMoved.isNotEmpty()) println("     residents' January to July (share of heads in other hexes / other ${CELL_KM.toInt()} km cells, mean height m): " +
            residentsMoved.entries.joinToString(", ") { (k, v) -> "%s %.0f%% / %.0f%%, %.0f to %.0f".format(k, 100 * v[0], 100 * v[1], v[2], v[3]) })
        if (adultHeight.any { h -> h.any { !it.isNaN() } }) println("     residents' adults' mean height by month, January to December (m): " +
            sim.fauna.kinds.indices.filter { k -> adultHeight[k].any { !it.isNaN() } }.joinToString("; ") { k ->
                sim.fauna.kinds[k].name + " " + adultHeight[k].joinToString(" ") { if (it.isNaN()) "-" else "%.0f".format(it) } })
        val climbed = sim.fauna.climbed
        if (climbed.any { c -> c.any { it != 0.0 } }) println("     residents' climb by their moving, January to December (m a head in the month): " +
            sim.fauna.kinds.indices.filter { k -> climbed[k].any { it != 0.0 } }.joinToString("; ") { k ->
                sim.fauna.kinds[k].name + " " + (0 until 12).joinToString(" ") { m -> val h = monthHeads[k][m]
                    if (h > 0.0) "%+.0f".format(climbed[k][m] / h) else "-" } })
    }

    companion object {
        /** Cell size for where residents are, km: about a band's reach in a few days. */
        const val CELL_KM = 50.0
    }
}

/** People week by week, for the bands' line and the comparison with the ethnographic record. */
/** How near a band's camp must lie to a source of good stone, salt or obsidian to count as at the sources, for the census of wealth (km as the crow flies). */
private const val WEALTH_SOURCE_KM = 50f

class PeopleTally(private val sim: HexSim, private val stepsPerYear: Int) {
    private var bandWeeks = 0.0
    private var bandHeads = 0.0
    private var childWeeks = 0.0
    private var adultWeeks = 0.0
    /** People-weeks sick of each illness this year, for the bouts a 1000 a year ([printAgainstTheRecord]). */
    private val sickWeeks = DoubleArray(inflation.ecology.Illness.entries.size)
    /** The flux's inputs as the census week finds each band, by its heads: camp weeks of fouling, crowding, hygiene, catching (a week's). */
    private val fluxIn = DoubleArray(4)
    private var motherWeeks = 0.0
    private var moves = 0
    /** Hexes each band walked this year, and its last camp. */
    private val walked = HashMap<Int, HashSet<Hex>>(); private val lastCamp = HashMap<Int, Hex>()
    /** Hexes each band worked this year: those it walked and the ring round each camp its gatherers go out into. */
    private val worked = HashMap<Int, HashSet<Hex>>()
    /** Camp moves and band-weeks since last read, of bands without houses [0] and with [1]. */
    private val movesHouse = LongArray(2); private val bandWeeksHouse = LongArray(2)
    /** People-weeks of bands by the yearly rain where they live (under 300 mm, 300-600, over 600), and of them those camped away from their home hex ([inflation.ecology.Band.spread]). */
    private val spreadHeads = DoubleArray(3); private val spreadAway = DoubleArray(3)
    /** Each hex's yearly rain, mm, worked out when first wanted. */
    private val yearRain by lazy { FloatArray(sim.hex.size) { h -> (0 until 12).sumOf { m -> sim.hw.precip[m][h].toDouble() }.toFloat() } }
    private fun rainClass(h: inflation.world.Hex) = yearRain[h.i].let { if (it < 300f) 0 else if (it < 600f) 1 else 2 }
    /** Appointments due and kept since last read: of bands in their appointment's month, how many are at its hex. */
    private var apptDue = 0L; private var apptKept = 0L
    /**
     * The spring run's fish that came up past each hex bound for the river above it, kg, summed over the run so far
     * ([HexWater.passingAt]), and the band-weeks camped at each hex in it; and the same for the last whole run.
     */
    private var runPassed = DoubleArray(sim.hex.size); private var runCamped = IntArray(sim.hex.size)
    private var lastPassed = DoubleArray(0); private var lastCamped = IntArray(0)
    /** Summed over the band-weeks camped at each hex in the run ([runCamped]): the bands' weir pull ([Band.weirPull]) and their timber, kg. */
    private var runPull = DoubleArray(sim.hex.size); private var runWood = DoubleArray(sim.hex.size)
    private var lastPull = DoubleArray(0); private var lastWood = DoubleArray(0)
    private var runWeeks = 0; private var lastRunWeeks = 0

    fun startYear() {
        bandWeeks = 0.0; bandHeads = 0.0; childWeeks = 0.0; adultWeeks = 0.0; motherWeeks = 0.0; moves = 0
        walked.clear(); worked.clear(); lastCamp.clear()
        sickWeeks.fill(0.0); fluxIn.fill(0.0)
    }

    fun week() {
        val groups = sim.groups; val hw = sim.hw
        for (g in groups.groups) {
            val b = g.band ?: continue
            if (!g.alive) continue
            val i = if (b.house >= Thresholds.HOUSE_STANDING) 1 else 0
            bandWeeksHouse[i]++
            if (b.campWeeks == 0) movesHouse[i]++
        }
        for (g in groups.groups) {
            val b = g.band ?: continue
            val ap = b.appointment
            if (!g.alive || ap == null || ap.month != sim.weather.date.month) continue
            apptDue++
            if (hw.placeHex[g.place] == ap.hex) apptKept++
        }
        for (g in groups.groups) if (g.alive && g.band != null) {
            bandWeeks++; bandHeads += g.size; childWeeks += g.young; adultWeeks += g.adults; motherWeeks += (g.adults - g.band!!.elders) / 2.0
            for (d in inflation.ecology.Illness.entries) sickWeeks[d.ordinal] += g.size * (g.band?.sick?.get(d) ?: 0f).toDouble()
            val h = hw.placeHex[g.place]
            g.band?.let { b ->
                val cw = groups.campWeeksAt(h); val crowd = groups.peopleCrowding(g); val hy = groups.hygieneAt(b, h)
                val c = groups.catching(inflation.ecology.Illness.FLUX, b, g.place, sim.weather.temperature[g.place], crowd, cw, hy, sim.weather)
                fluxIn[0] += g.size * cw.toDouble(); fluxIn[1] += g.size * crowd.toDouble(); fluxIn[2] += g.size * hy.toDouble(); fluxIn[3] += g.size * c.toDouble()
            }
            for (q in g.path) walked.getOrPut(g.id) { HashSet() } += q
            // (The ring round camp, as the band's foraging has it, [GroupFood]: land hexes next to the camp's.)
            worked.getOrPut(g.id) { HashSet() }.let { w -> w += h; for (q in g.path) w += q
                for (d in 0 until 6) { val n = sim.hex.neighbour(h, d); if (!n.none && !hw.placeNear(g.place, n).none) w += n } }
            lastCamp.put(g.id, h)?.let { if (it != h) moves++ }
            // (A camp shifted within its hex is a camp move too, as foragers' moves of a few km mostly are.)
            g.band?.let { b ->
                // (Its time away from its home hex, as its spread has it: [inflation.ecology.flowSpreads].)
                if (b.spreadHex == h.i) { val r = rainClass(h); spreadHeads[r] += g.size.toDouble(); spreadAway[r] += g.size * (1.0 - b.spread.home) }
                moves += b.shiftsUncounted
                movesHouse[if (b.house >= Thresholds.HOUSE_STANDING) 1 else 0] += b.shiftsUncounted.toLong()
                b.shiftsUncounted = 0
            }
        }
        runWeek()
    }

    /** This week's spring run past each hex, and the bands camped in its way ([runPassed]); a run ended keeps its sums. */
    private fun runWeek() {
        val water = sim.groups.fauna.water
        var any = false
        for (h in sim.hex.all) { val kg = water.passingAt(h); if (kg > 0f) { runPassed[h.i] += kg.toDouble(); any = true } }
        if (any) {
            runWeeks++
            for (g in sim.groups.groups) {
                val b = g.band ?: continue
                if (!g.alive) continue
                val i = sim.hw.placeHex[g.place].i
                runCamped[i]++; runPull[i] += b.weirPull.toDouble(); runWood[i] += b.goods[Material.WOOD].toDouble()
            }
        } else if (runWeeks > 0) {
            lastPassed = runPassed; lastCamped = runCamped; lastPull = runPull; lastWood = runWood; lastRunWeeks = runWeeks
            runPassed = DoubleArray(sim.hex.size); runCamped = IntArray(sim.hex.size); runWeeks = 0
            runPull = DoubleArray(sim.hex.size); runWood = DoubleArray(sim.hex.size)
        }
    }

    /**
     * The 20 hexes the most of the last whole spring run came up past, bound for the river above: the tonnes that passed, what
     * a weir across the river there (up to [WEIR_MAX_M]) would have stopped of them ([HexWater.WEIR_RUN_SHARE]) a week of the run,
     * the days and timber to build it and the days a week to tend it ([WEIR_DAYS_PER_M], [WEIR_WOOD_KG_PER_M],
     * [WEIR_TEND_DAYS_PER_M]), the weirs whole and begun there, the band-weeks camped there and within 20 km during the run,
     * and those bands' mean weir pull and timber. Where, if anywhere, a weir could feed a band, and what keeps bands from one.
     */
    fun printRunSites() {
        if (lastRunWeeks == 0) return
        val water = sim.groups.fauna.water; val hex = sim.hex
        val top = sim.hex.all.filter { lastPassed[it.i] > 0.0 }.sortedByDescending { lastPassed[it.i] }.take(20)
        val camps = sim.hex.all.filter { lastCamped[it.i] > 0 }
        val whole = sim.groups.bands.built.filter { it.kind == Built.WEIR && it.done }.groupingBy { it.hex }.eachCount()
        val begunM = sim.groups.bands.built.filter { it.kind == Built.WEIR && !it.done }.groupBy { it.hex }.mapValues { (_, l) -> l.sumOf { (it.built * it.size).toDouble() } }
        val sizes = sim.groups.groups.filter { it.alive && it.band != null }.map { it.size.toDouble() }
        println("     spring run, last whole run (%d weeks), %d hexes it passed; mean band %.0f people; most passed: ".format(lastRunWeeks,
            sim.hex.all.count { lastPassed[it.i] > 0.0 }, if (sizes.isEmpty()) 0.0 else sizes.average()) + top.joinToString("; ") { h ->
            val width = water.riverWidthM(h); val len = minOf(width, WEIR_MAX_M)
            val stops = if (width > 0f) WEIR_RUN_SHARE * len / width * lastPassed[h.i] / lastRunWeeks else 0.0
            val near = camps.filter { hex.distanceKm(it, h) <= 20.0 }.sumOf { lastCamped[it.i] }
            val weeks = lastCamped[h.i].coerceAtLeast(1)
            "%.1f t passed, river %.0f m, weir stops %.0f kg/wk, builds in %.0f days and %.1f t wood, tends %.0f days/wk, %d whole there, %.0f m begun, band-weeks there %d (weir pull %.2f, wood %.0f kg), within 20 km %d".format(
                lastPassed[h.i] / 1000.0, width, stops, len * WEIR_DAYS_PER_M, len * WEIR_WOOD_KG_PER_M / 1000.0, len * WEIR_TEND_DAYS_PER_M * 7.0,
                whole[h] ?: 0, begunM[h] ?: 0.0, lastCamped[h.i], lastPull[h.i] / weeks, lastWood[h.i] / weeks, near)
        })
    }

    /** Camp moves a year of bands with houses or without, since last read. */
    private fun movesWith(houses: Boolean): Double {
        val i = if (houses) 1 else 0
        val v = movesHouse[i] * stepsPerYear.toDouble() / bandWeeksHouse[i].coerceAtLeast(1)
        movesHouse[i] = 0
        bandWeeksHouse[i] = 0
        return v
    }
    private fun keptShare(): Double { val v = 100.0 * apptKept / apptDue.coerceAtLeast(1); apptDue = 0; apptKept = 0; return v }
    private fun headsOf(l: List<HexGroup>): Double = l.sumOf { it.size.toDouble() }.coerceAtLeast(1.0)

    /** Bands: their skills, the tools they know and how full their kit is, how long they keep camp, their larders, houses, goods, ties. */
    fun printBands() {
        val bands = sim.groups.groups.filter { it.alive && it.band != null }
        if (bands.isEmpty()) return
        val bs = bands.map { it.band!! }
        println("     bands: " + skillsAndKit(bands, bs) + houses(bands, bs) + goods(bands, bs) + gatherings(bands, bs))
        println("     favours between bands (a favour is a week of the helped band's need): " + debts(bs))
        println("     wealth, a person (mean; Gini across bands; the tenth best-off bands' share of all): " + wealth(bands))
        println("     who holds the credit (bands by net favours: the tenth most owed, the middle, the tenth most owing; since the last census): " + creditors(bands))
        println("     bands by km from the nearest source of each good as the crow flies (share of bands; kg an adult held; days a kg as they reckon it): " + bySource(bands))
        println("     bands by fish within reach of their camp, thirds from least to most: " + fishing(bands) + weirs(bands))
    }

    /**
     * Bands in thirds by the fish within reach of their camps ([HexWater.fishWithin] at full skill, kg a week): the fish, their
     * skills at fishing, small game and hunting, their nets, where their food came from over about a year ([Band.foodFrom],
     * kg a person a day), how fish paid against the least their gatherers took up ([Band.fishPull]), and how a whole weir
     * there would have this week ([Band.weirPull]). Whether bands where fish is plenty specialise in it.
     */
    private fun fishing(bands: List<HexGroup>): String {
        val water = sim.groups.fauna.water; val hw = sim.hw
        val sorted = bands.mapNotNull { g -> g.band?.let { b -> water.fishWithin(hw.placeHex[g.place]) to b } }.sortedBy { it.first }
        val n = sorted.size
        return (0 until 3).joinToString(" | ") { k ->
            val third = sorted.subList(k * n / 3, (k + 1) * n / 3)
            if (third.isEmpty()) "none" else {
                fun mean(f: (Band) -> Float) = third.map { f(it.second).toDouble() }.average()
                "fish %.0f kg/wk: skill fish %.2f, small game %.2f, hunt %.2f, nets %.2f; food a person a day %s; fish pull %.2f, weir pull %.2f".format(
                    third.map { it.first.toDouble() }.average(), mean { it.skills[Skill.FISH] }, mean { it.skills[Skill.SMALL_GAME] },
                    mean { it.skills[Skill.HUNT] }, mean { it.kit[Tool.NET] },
                    FoodFrom.entries.joinToString(", ") { f -> "%s %.2f".format(f.label, mean { it.foodFrom[f] }) }, mean { it.fishPull }, mean { it.weirPull })
            }
        }
    }

    /** Weirs ([Built.WEIR]): how many stand whole and how many are begun, their length as far as it stands, and the bands camped at a hex with one. */
    private fun weirs(bands: List<HexGroup>): String {
        val built = sim.groups.bands.built.filter { it.kind == Built.WEIR }
        val whole = built.filter { it.done }; val begun = built.filter { !it.done }
        val at = built.map { it.hex }.toSet()
        return " | weirs %d whole (%.0f m standing), %d begun (%.0f m); bands camped at one %d".format(whole.size, whole.sumOf { (it.built * it.size).toDouble() },
            begun.size, begun.sumOf { (it.built * it.size).toDouble() }, bands.count { sim.hw.placeHex[it.place] in at })
    }

    /** The resident kinds that follow people: their boldness of people, by heads, and the boldest place's. */
    private fun residentBoldness(): String {
        val f = sim.fauna; val land = sim.land
        return f.kinds.withIndex().filter { it.value.followsPeople }.joinToString("") { (k, s) ->
            var heads = 0.0; var bold = 0.0; var most = 0f
            for (p in 0 until land.n) { val h = f.adults[k][p] * land.areaKm2[p]; heads += h; bold += h * f.bold[k][p]; if (h > 0f) most = maxOf(most, f.bold[k][p]) }
            ", %s' boldness %.2f (most %.2f)".format(s.name, if (heads > 0.0) bold / heads else 0.0, most)
        }
    }

    /** How much of the land has grinding rock ([inflation.world.HexLand.groundStone]) at all, by area, and how many bands live on it. */
    private fun groundStoneAt(bands: List<HexGroup>): String {
        val land = sim.land
        var area = 0.0; var stone = 0.0
        for (p in 0 until land.n) { area += land.areaKm2[p]; if (land.groundStone[p] > 0f) stone += land.areaKm2[p] }
        return " | ground stone on %.1f%% of land, under %.0f%% of bands".format(100.0 * stone / area.coerceAtLeast(1e-9),
            100.0 * bands.count { land.groundStone[it.place.i] > 0f } / bands.size.coerceAtLeast(1))
    }

    private fun skillsAndKit(bands: List<HexGroup>, bs: List<Band>): String {
        val groups = sim.groups; val hex = sim.hex
        return "skills " + Skill.entries.joinToString(", ") { f -> "%s %.2f".format(f.name.lowercase(), bs.map { it.skills[f] }.average()) } +
            " | tools known (kit, made) " + Tool.entries.joinToString(", ") { t -> "%s %.0f%% (%.2f, %.2f)".format(t.name.lowercase(),
                100.0 * bs.count { it.knows[t] } / bs.size, bs.map { it.kit[t] }.average(),
                bs.sumOf { (it.kit[t] * it.made[t]).toDouble() } / bs.sumOf { it.kit[t].toDouble() }.coerceAtLeast(1e-9)) } +
            " | spare tool sets held " + Tool.entries.joinToString(", ") { t -> "%s %.0f in %d bands".format(t.name.lowercase(),
                bs.sumOf { it.spare[t].toDouble() }, bs.count { it.spare[t] > 0.01f }) } +
            groundStoneAt(bands) +
            " | customs " + Tradition.entries.joinToString(", ") { t -> "%s %.0f%%".format(t.name.lowercase(), 100.0 * bs.count { it.holds(t) } / bs.size) } +
            " | elders %.0f%% of adults, children inbred %.3f".format(100.0 * bs.sumOf { it.elders } / bands.sumOf { it.adults }.coerceAtLeast(1),
                bs.map { it.inbred.toDouble() }.average()) +
            " | caches %d".format(bs.count { !it.cachePlace.none }) +
            " | dogs %.0f (%s) in %d bands, fed %.2f, wolf packs' boldness %.2f".format(bs.sumOf { it.dogs.kept.sum().toDouble() },
                Catalogue.all.filter { s -> bs.sumOf { it.dogs.kept[s.index].toDouble() } >= 0.5 }.joinToString(", ") { s -> "%s %.0f".format(s.name, bs.sumOf { it.dogs.kept[s.index].toDouble() }) },
                bs.count { it.dogs.kept.sum() >= 1f },
                bs.filter { it.dogs.kept.sum() >= 1f }.map { it.dogs.dogFed.toDouble() }.average(),
                groups.groups.filter { it.alive && it.species.followsPeople && !it.species.human }.map { boldness(it).toDouble() }.average()) +
            residentBoldness() +
            " | country known %.0f km²".format(bs.map { b -> b.known.sumOf { java.lang.Long.bitCount(it) }.toDouble() }.average() * hex.areaKm2) +
            " | camp weeks %.1f, larder days %.0f".format(bs.map { it.campWeeks }.average(),
                bands.map { it.larder / it.dailyNeedKg.coerceAtLeast(1e-3f) }.average())
    }

    /**
     * Houses, camp moves with and without them (clearing those counts), and houses by the rain where bands are (the
     * mobile test wants them rarer on dry, poor land).
     */
    private fun houses(bands: List<HexGroup>, bs: List<Band>): String {
        val hw = sim.hw
        return " | houses: %.0f%% of bands have them (%.0f%% at home), camps moved a year %.1f with houses vs %.1f without".format(
                100.0 * bs.count { it.house >= Thresholds.HOUSE_STANDING } / bs.size.coerceAtLeast(1),
                100.0 * bs.count { it.atHome } / bs.size.coerceAtLeast(1),
                movesWith(true), movesWith(false)) +
            " | with houses by yearly rain: " + listOf(0f to 300f, 300f to 600f, 600f to 1e9f).joinToString(", ") { (lo, hi) ->
                val inRain = bands.filter { val h = hw.placeHex[it.place]; val r = (0 until 12).sumOf { m -> hw.precip[m][h].toDouble() }; r >= lo && r < hi }
                "%s %.0f%% of %d".format(if (hi > 1e8f) ">600 mm" else "%.0f-%.0f mm".format(lo, hi),
                    100.0 * inRain.count { it.band!!.house >= Thresholds.HOUSE_STANDING } / inRain.size.coerceAtLeast(1), inRain.size) } +
            designs(bands, bs) + away()
    }

    /** The share of people-weeks bands spent camped away from their home hex, by the yearly rain where they live (clearing those sums). */
    private fun away(): String {
        val all = spreadHeads.sum()
        val out = " | away from home by yearly rain: " + listOf("0-300 mm", "300-600 mm", ">600 mm").withIndex().joinToString(", ") { (i, l) ->
            "%s %.0f%%".format(l, 100.0 * spreadAway[i] / spreadHeads[i].coerceAtLeast(1.0)) } + ", all %.0f%% of people-weeks".format(100.0 * spreadAway.sum() / all.coerceAtLeast(1.0))
        spreadHeads.fill(0.0); spreadAway.fill(0.0)
        return out
    }

    /**
     * Finished houses by how they were built (by the room they give), the bands that know each way, and for the bands at home
     * this week: how much more food keeping warm takes them ([Band.warmth]) and how many ran into heat debt, and how much the
     * ground's warmth through sunken walls adds on average (whether the designs differ where bands live).
     */
    private fun designs(bands: List<HexGroup>, bs: List<Band>): String {
        val room = DoubleArray(Skill.entries.size)
        for (s in sim.groups.bands.built) if (s.kind == Built.HOUSES && s.done) room[s.design.coerceAtLeast(0)] += (s.built * s.size).toDouble()
        val all = room.sum().coerceAtLeast(1e-9)
        val groups = sim.groups; val weather = sim.weather
        val home = bands.mapNotNull { g -> g.band?.takeIf { it.atHome }?.let { b -> Triple(weather.temperature[g.place.i], b, b.warmth(groups.airAt(g.place, weather), b.fire, b.homeShelter(), groups.days)) } }
        return " | finished houses by design " + Skill.BUILDING_WAYS.joinToString(", ") { w -> "%s %.0f%%".format(w.name.lowercase(), 100.0 * room[w.ordinal] / all) } +
            " (%.0f places of room); known by ".format(room.sum()) + Skill.BUILDING_WAYS.joinToString(", ") { w ->
                "%s %.0f%%".format(w.name.lowercase(), 100.0 * bs.count { it.knowsSkill[w] } / bs.size.coerceAtLeast(1)) } +
            " | at home %d: keeping warm takes %.0f%% more food, in heat debt %.0f%%, the ground's warmth adds %.2f °C".format(home.size,
                100.0 * (home.map { it.third.extra.toDouble() }.average().takeIf { it.isFinite() } ?: 0.0),
                100.0 * home.count { it.third.debt > 0f } / home.size.coerceAtLeast(1),
                home.map { (c, b) -> (b.homeShelter() * b.homeEarth * maxOf(0f, b.homeGroundC - c)).toDouble() }.average().takeIf { it.isFinite() } ?: 0.0) +
            worth(bands)
    }

    /**
     * What a whole house would be worth to each band where it is now, a grown person a year, averaged over the bands: the
     * lives it would save ([houseLivesAYear]) and the food ([houseFoodAYear], also as a share of the year's need).
     */
    private fun worth(bands: List<HexGroup>): String {
        val groups = sim.groups; val weather = sim.weather
        val lives = bands.mapNotNull { g -> g.band?.let { b -> groups.houseLivesAYear(b, g.place, weather).toDouble() } }
        val food = bands.mapNotNull { g -> g.band?.let { b -> groups.houseFoodAYear(g, b, g.place, weather).toDouble() } }
        val need = bands.firstOrNull()?.species?.dailyIntakeKg?.times(Date.DAYS_PER_YEAR)?.toDouble() ?: 1.0
        fun List<Double>.mean() = if (isEmpty()) 0.0 else average()
        val bs = bands.mapNotNull { it.band }
        val livedLives = bs.map { it.houseLives.toDouble() }; val livedFood = bs.map { it.houseFood.toDouble() }
        return " | a house would be worth a person a year, at usual temperatures: lives %.4f, food %.0f kg (%.1f%% of need); as the bands lived the year: lives %.4f, food %.0f kg (%.1f%% of need), bands where it saves a life per 100 person-years or more %.0f%%, or 1%% of need %.0f%%".format(
            lives.mean(), food.mean(), 100.0 * food.mean() / need, livedLives.mean(), livedFood.mean(), 100.0 * livedFood.mean() / need,
            100.0 * livedLives.count { it >= 0.01 } / bs.size.coerceAtLeast(1), 100.0 * livedFood.count { it >= 0.01 * need } / bs.size.coerceAtLeast(1)) +
            houseParts()
    }

    /**
     * What a whole house would have done for bands' weeks since the last census, part by part ([HouseWorth]), a person a
     * year, and by the week's air ([HouseAir]): what houses' worth is made of, and what a brush shelter already does.
     */
    private fun houseParts(): String {
        val by = sim.groups.bands.houseWorth
        val all = enumFloats<HouseWorth>().also { a -> for (w in by) for (x in HouseWorth.entries) a[x] += w[x] }
        fun a(w: EnumFloats<HouseWorth>, x: HouseWorth) = w[x].toDouble() / w[HouseWorth.PEOPLE_WEEKS].toDouble().coerceAtLeast(1.0) * stepsPerYear
        return "; since last, a person a year: lives from exposure %.4f (against the shelters they had), from beasts %.4f, from raids %.4f; ".format(
                a(all, HouseWorth.EXPOSURE), a(all, HouseWorth.STALKED), a(all, HouseWorth.RAIDS)) +
            "for comparison a whole brush shelter against none %.4f, a whole house against no cover %.4f; ".format(a(all, HouseWorth.SHELTER_EXPOSURE), a(all, HouseWorth.BARE_EXPOSURE)) +
            "food from keeping warm %.1f kg, stores kept %.1f kg, kept from raiders %.1f kg, in lives from hunger %.4f, grown people's body protein days spared %.3f; days given back to the cold, were all days at work out %.2f, at crafts %.2f; under a roof %.1f%% of person-weeks".format(
                a(all, HouseWorth.WARM_KG), a(all, HouseWorth.KEPT_KG), a(all, HouseWorth.RAID_KG), a(all, HouseWorth.HUNGER), a(all, HouseWorth.PROTEIN_DAYS), a(all, HouseWorth.WORK_DAYS), a(all, HouseWorth.CRAFT_DAYS),
                100.0 * all[HouseWorth.ROOFED_WEEKS] / all[HouseWorth.PEOPLE_WEEKS].toDouble().coerceAtLeast(1.0)) +
            " | by the week's air: " + HouseAir.entries.joinToString(", ") { c -> val w = by[c.ordinal]
                "%s %.0f%% of person-weeks, exposure %.4f, shelter against none %.4f, house against no cover %.4f, warm %.1f kg, work days %.2f".format(c.label,
                    100.0 * w[HouseWorth.PEOPLE_WEEKS] / all[HouseWorth.PEOPLE_WEEKS].toDouble().coerceAtLeast(1.0), a(w, HouseWorth.EXPOSURE),
                    a(w, HouseWorth.SHELTER_EXPOSURE), a(w, HouseWorth.BARE_EXPOSURE), a(w, HouseWorth.WARM_KG), a(w, HouseWorth.WORK_DAYS)) }
                .also { for (w in by) w.fill(0f) }
    }

    /** What became of kept animals since the last census ([HerdFlow]): heads in and out by cause, and the shares herded and fed. */
    private fun herdFlows(): String {
        val f = sim.groups.bands.herdFlows
        val kg = f[HerdFlow.KG].coerceAtLeast(1e-6f)
        return "; since last: born %.0f, died %.0f, ran off %.0f, taken by beasts %.0f, strayed unwatched %.0f, eaten of the increase %.0f, eaten down for not paying %.0f, eaten for hunger %.0f, gone wild with bands that died out %.0f, milk %.0f t; herded %.2f, fed %.2f, in herds that pay %.2f (a herder's day against a lean month's foraging day: under 0.5 %.2f, 0.5-1 %.2f, 1-2 %.2f, 2 or more %.2f); herds ended %.0f while paying, %.0f not paying, %.0f with their band; of the eaten, culled above what the leanest month could herd %.0f, eaten beyond the increase towards the herd that adds most %.0f; on the hoof, in herds above the leanest month's herders %.2f, in paying herds kept from growing by the leanest month's herders %.2f, by a bigger herd adding no more %.2f".format(
            f[HerdFlow.BORN], f[HerdFlow.DIED], f[HerdFlow.RAN_OFF], f[HerdFlow.TAKEN], f[HerdFlow.STRAYED], f[HerdFlow.EATEN], f[HerdFlow.EATEN_UNPAID], f[HerdFlow.EATEN_HUNGRY], f[HerdFlow.FREED], f[HerdFlow.MILK_KG] / 1000f,
            f[HerdFlow.KG_TENDED] / kg, f[HerdFlow.KG_FED] / kg, f[HerdFlow.KG_PAYS] / kg,
            f[HerdFlow.KG_WORTH_HALF] / kg, f[HerdFlow.KG_WORTH_UNDER] / kg, f[HerdFlow.KG_WORTH_OVER] / kg, f[HerdFlow.KG_WORTH_TWICE] / kg, f[HerdFlow.ENDED], f[HerdFlow.ENDED_UNPAID], f[HerdFlow.ENDED_FREED],
            f[HerdFlow.EATEN_OVER], f[HerdFlow.EATEN_BEST], f[HerdFlow.KG_OVER] / kg, f[HerdFlow.KG_HELD_ROOM] / kg, f[HerdFlow.KG_HELD_BEST] / kg)
            .also { f.fill(0f) } + kindFlows()
    }

    /**
     * The same by kind ([Bands.kindFlows]), for kinds caught, kept or let go since the last census: young caught and kept, herds
     * begun from none so, head born, strayed unwatched, eaten down for not paying, herds ended paying and not; and
     * on the hoof, the share in herds that pay, the yearly increase and what a herder's day brings against a lean month's
     * foraging, each a mean by kg.
     */
    private fun kindFlows(): String {
        val bands = sim.groups.bands; val kinds = sim.fauna.kinds
        val parts = kinds.indices.mapNotNull { k ->
            val f = bands.kindFlows[k]; val young = bands.keptYoung.getAndSet(k, 0); val begun = bands.herdsBegun.getAndSet(k, 0)
            val line = if (young == 0 && f[HerdFlow.KG] <= 0f && f[HerdFlow.TAKEN] <= 0f && f[HerdFlow.ENDED] + f[HerdFlow.ENDED_UNPAID] + f[HerdFlow.ENDED_PET] + f[HerdFlow.ENDED_FREED] <= 0f) null
            else {
                val kg = f[HerdFlow.KG].coerceAtLeast(1e-6f)
                "%s: young kept %d, herds begun %d, born %.0f, ran off %.0f, taken by beasts %.0f, strayed unwatched %.0f, eaten down for not paying %.0f, ended %.0f paying / %.0f not / %.0f as pets, as pets %.2f, in herds that pay %.2f, increase %.2f a year, a herder's day %.2f of a lean month's foraging".format(
                    kinds[k].name, young, begun, f[HerdFlow.BORN], f[HerdFlow.RAN_OFF], f[HerdFlow.TAKEN], f[HerdFlow.STRAYED], f[HerdFlow.EATEN_UNPAID], f[HerdFlow.ENDED], f[HerdFlow.ENDED_UNPAID], f[HerdFlow.ENDED_PET],
                    f[HerdFlow.KG_PET] / kg, f[HerdFlow.KG_PAYS] / kg, f[HerdFlow.INCREASE_KG] / kg, f[HerdFlow.WORTH_KG] / f[HerdFlow.KG_WORTH_KNOWN].coerceAtLeast(1e-6f))
            }
            f.fill(0f)
            line
        }
        return " | kept herds by kind since last: " + parts.joinToString("; ").ifEmpty { "none" }
    }

    /**
     * Kept herds lost to beasts of prey since the last census ([HexFauna.keptTakenBy], [Herd.takenSince]): heads taken by
     * each beast; and by band, of the living bands that kept a herd, how many lost any, and the heads lost a year per 100
     * head kept (median, 90th and 99th centile, most), with the share of all heads lost borne by the tenth of keepers that
     * lost the most. Bands that died out since are not in it.
     */
    private fun herdLosses(bs: List<Band>): String {
        val by = sim.fauna.keptTakenBy.entries.map { it.key to it.value.sumThenReset() }.filter { it.second > 0.0 }
            .sortedWith(compareByDescending<Pair<Species, Double>> { it.second }.thenBy { it.first.id }).joinToString(", ") { (s, v) -> "%s %.0f".format(s.name, v) }.ifEmpty { "none" }
        val keepers = bs.filter { it.herds.heldSince > 0f }
        val rates = keepers.map { 100.0 * it.herds.takenSince / it.herds.heldSince }.sorted()
        val lost = keepers.map { it.herds.takenSince.toDouble() }.sortedDescending()
        val all = lost.sum()
        fun at(q: Double) = if (rates.isEmpty()) 0.0 else rates[((rates.size - 1) * q).toInt()]
        val top = if (all > 0.0) lost.take(maxOf(1, lost.size / 10)).sum() / all else 0.0
        val losing = keepers.count { it.herds.takenSince > 0f }
        for (b in bs) { b.herds.takenSince = 0f; b.herds.heldSince = 0f }
        return " | kept herds taken by beasts since last, by the beast: %s; by band: %d keeping, %d lost any, heads lost a year per 100 kept: median %.2f, 90%% %.2f, 99%% %.2f, most %.1f; the tenth losing most bore %.0f%% of the heads lost".format(
            by, keepers.size, losing, at(0.5), at(0.9), at(0.99), rates.lastOrNull() ?: 0.0, 100.0 * top)
    }

    /** The heads of kind [k] band [b] keeps, grown and young. */
    private fun heads(b: Band, k: Int) = b.herds.herd.getOrElse(k) { 0f } + b.herds.herdYoung.getOrElse(k) { 0f }

    /**
     * Wealth as possession and standing apart (docs/design/trade.md, "What flows back"): what each band holds now (food in
     * days of its need, goods, kept herds by weight, dogs, ornaments, the share of its people its houses in use shelter, and
     * the halls, weirs, wells and pens it uses), and its standing (renown, credit net of debt in favours, fame), each a
     * person, with how unequal it is across bands and how it stands at the sources (within [WEALTH_SOURCE_KM] of good
     * stone, salt or obsidian) against away from them. Possession only: a structure counts for the band using it this week.
     */
    private fun wealth(bands: List<HexGroup>): String {
        val groups = sim.groups; val hw = sim.hw; val fauna = sim.fauna
        val inUse = HashMap<Int, ArrayList<Structure>>()
        for (st in groups.bands.built) if (st.user >= 0) inUse.getOrPut(st.user) { ArrayList() } += st
        val traded = TRADED.filter { it == Material.STONE || it == Material.SALT || it == Material.OBSIDIAN }
        class W(val g: HexGroup, val people: Double, val v: DoubleArray, val atSource: Boolean)
        val names = listOf("food, days", "goods kg", "herds kg", "dogs", "ornaments", "ornament worth, days", "sheltered", "halls", "weirs m", "wells m", "pens",
            "renown", "credit", "fame")
        val standingFrom = names.indexOf("renown")
        val ws = bands.mapNotNull { g ->
            val b = g.band ?: return@mapNotNull null
            val people = g.size.toDouble().coerceAtLeast(1.0)
            val mine = inUse[g.id].orEmpty()
            fun sized(k: Built) = mine.filter { it.kind == k }.sumOf { (it.size * it.built).toDouble() }
            val v = doubleArrayOf(
                g.larder / g.dailyNeedKg.coerceAtLeast(1e-3f).toDouble() * people,
                b.goods.sum().toDouble(),
                fauna.kinds.indices.sumOf { k -> heads(b, k) * fauna.kinds[k].massKg.toDouble() },
                b.dogs.kept.sum().toDouble(),
                b.ornaments.toDouble(),
                b.ornamentWorth.toDouble(),
                min(people, sized(Built.HOUSES)),
                mine.count { it.kind == Built.HALL }.toDouble(),
                sized(Built.WEIR), sized(Built.WELL), sized(Built.PEN),
                b.renown.toDouble() * people,
                b.favours.values.sumOf { it.toDouble() } * people,
                (groups.bands.fameOf[g.id] ?: 0f).toDouble() * people)
            val h = hw.placeHex[g.place]
            W(g, people, v, traded.any { m -> groups.nearestSourceKm(h, m) < WEALTH_SOURCE_KM })
        }
        if (ws.isEmpty()) return "no bands"
        fun perPerson(l: List<W>, i: Int) = l.sumOf { it.v[i] } / l.sumOf { it.people }.coerceAtLeast(1.0)
        fun gini(i: Int): Double {
            val xs = ws.map { max(0.0, it.v[i] / it.people) }.sorted(); val n = xs.size; val sum = xs.sum()
            if (sum <= 0.0 || n < 2) return 0.0
            return xs.withIndex().sumOf { (k, x) -> (2.0 * (k + 1) - n - 1) * x } / (n * sum)
        }
        fun topTenth(i: Int): Double {
            val xs = ws.map { max(0.0, it.v[i]) }.sortedDescending(); val sum = xs.sum()
            return if (sum <= 0.0) 0.0 else 100.0 * xs.take((xs.size / 10).coerceAtLeast(1)).sum() / sum
        }
        val near = ws.filter { it.atSource }; val far = ws.filter { !it.atSource }
        fun part(range: IntRange) = range.joinToString(", ") { i -> "%s %.2f; %.2f; %.0f%%".format(names[i], perPerson(ws, i), gini(i), topTenth(i)) }
        return "held: " + part(0 until standingFrom) + " | standing, a band weighted by its people: " + part(standingFrom until names.size) +
            " | within %.0f km of good stone, salt or obsidian (%.0f%% of bands) against further: ".format(WEALTH_SOURCE_KM, 100.0 * near.size / ws.size) +
            names.indices.joinToString(", ") { i -> "%s %.2f/%.2f".format(names[i], perPerson(near, i), perPerson(far, i)) }
    }

    /**
     * Who holds the credit (art design, step 2 A/B: credit gathered more with art): bands ranked by their net favours
     * ([Band.favours]) into the tenth most owed, the middle and the tenth most owing, and for each: bands, people a band, net
     * favours a band, the share within [WEALTH_SOURCE_KM] of good stone, salt or obsidian, the share settled, renown, goods kg
     * and ornament worth a person, the worth of ornaments made a person since the last census ([Band.ornamentsMadeWorth]),
     * and the favours earned a band since then by what they were for ([FavourKind]), new credit against debts settled
     * ([Band.favoursMade], [Band.favoursSettled]). Then the counts start again. Report only.
     */
    private fun creditors(bands: List<HexGroup>): String {
        val groups = sim.groups; val hw = sim.hw
        val traded = TRADED.filter { it == Material.STONE || it == Material.SALT || it == Material.OBSIDIAN }
        val ranked = bands.filter { it.band != null }.sortedByDescending { g -> g.band?.favours?.values?.sumOf { it.toDouble() } ?: 0.0 }
        val tenth = (ranked.size / 10).coerceAtLeast(1)
        val parts = listOf("most owed" to ranked.take(tenth), "middle" to ranked.drop(tenth).dropLast(tenth), "most owing" to ranked.takeLast(tenth))
        val out = parts.filter { it.second.isNotEmpty() }.joinToString(" | ") { (name, l) ->
            val n = l.size.toDouble(); val people = l.sumOf { it.size.toDouble() }.coerceAtLeast(1.0)
            val bs = l.mapNotNull { it.band }
            fun kinds(a: (Band) -> FloatArray) = FavourKind.entries.joinToString(", ") { k -> "%s %.2f".format(k.label, bs.sumOf { a(it)[k.ordinal].toDouble() } / n) }
            "%s: %d bands, %.0f people a band, net favours %.2f, within %.0f km %.0f%%, settled %.0f%%, renown %.1f, goods %.0f kg, ornament worth %.1f, made %.2f a person; earned new credit %s; settled debts %s".format(
                name, l.size, people / n, bs.sumOf { b -> b.favours.values.sumOf { it.toDouble() } } / n, WEALTH_SOURCE_KM,
                100.0 * l.count { g -> traded.any { m -> groups.nearestSourceKm(hw.placeHex[g.place], m) < WEALTH_SOURCE_KM } } / n,
                100.0 * bs.count { groups.bandLiving(it) == Tally.Living.SETTLED } / n,
                bs.sumOf { it.renown.toDouble() } / n, bs.sumOf { it.goods.sum().toDouble() } / people, bs.sumOf { it.ornamentWorth.toDouble() } / people,
                bs.sumOf { it.ornamentsMadeWorth.toDouble() } / people, kinds { it.favoursMade }, kinds { it.favoursSettled })
        }
        for (g in bands) g.band?.let { b -> b.favoursMade.fill(0f); b.favoursSettled.fill(0f); b.ornamentsMadeWorth = 0f }
        return out
    }

    /**
     * Who owes whom ([Band.favours]): the share of bands owed favours and owing them, the favours owed in all and a band, how
     * much of it the tenth most owed are owed (credit gathering in few hands, or not), how many bands each deals with in
     * favours, and the largest single debt.
     */
    private fun debts(bs: List<Band>): String {
        val owedTo = bs.map { b -> b.favours.values.sumOf { v -> max(0f, v).toDouble() } }.sortedDescending()
        val all = owedTo.sum()
        val top = owedTo.take((bs.size / 10).coerceAtLeast(1)).sum()
        val largest = bs.maxOfOrNull { b -> b.favours.values.maxOfOrNull { it } ?: 0f } ?: 0f
        return "owed to %.0f%% of bands, owing %.0f%%; owed in all %.1f (%.2f a band), the tenth most owed are owed %.0f%% of it; partners a band %.2f; largest debt %.2f".format(
            100.0 * bs.count { b -> b.favours.values.any { it > 0f } } / bs.size.coerceAtLeast(1),
            100.0 * bs.count { b -> b.favours.values.any { it < 0f } } / bs.size.coerceAtLeast(1),
            all, all / bs.size.coerceAtLeast(1), 100.0 * top / all.coerceAtLeast(1e-9), bs.map { it.favours.size }.average(), largest)
    }

    /**
     * What bands hold of each traded good ([TRADED]) by how far their camp lies from its nearest source ([nearestSourceKm],
     * in [SOURCE_RINGS_KM]), and what a kg is worth to them ([worthDaysPerKg]): the falloff with distance from the source
     * the record shows for obsidian and shell (docs/design/trade.md).
     */
    private fun bySource(bands: List<HexGroup>): String {
        val groups = sim.groups; val hw = sim.hw; val weather = sim.weather
        val rings = SOURCE_RINGS_KM
        fun ringName(i: Int) = if (i < rings.size) "<%.0f".format(rings[i]) else ">%.0f".format(rings.last())
        return TRADED.joinToString(" | ") { m ->
            val n = IntArray(rings.size + 1); val adults = DoubleArray(rings.size + 1); val kg = DoubleArray(rings.size + 1); val worth = DoubleArray(rings.size + 1)
            for (g in bands) {
                val b = g.band ?: continue
                val km = groups.nearestSourceKm(hw.placeHex[g.place], m)
                val i = rings.indexOfFirst { km < it }.let { if (it < 0) rings.size else it }
                n[i]++; adults[i] += g.adults.toDouble(); kg[i] += b.goods[m].toDouble(); worth[i] += groups.worthDaysPerKg(g, b, m, weather).toDouble()
            }
            m.name.lowercase() + " " + n.indices.filter { n[it] > 0 }.joinToString(", ") { i ->
                "%s %.0f%%: %.2f, %.2f".format(ringName(i), 100.0 * n[i] / bands.size, kg[i] / adults[i].coerceAtLeast(1.0), worth[i] / n[i])
            }
        }
    }

    /** What bands hold a grown person (what a camp move must carry or leave), kept herds, ornaments and shell, grave goods. */
    private fun goods(bands: List<HexGroup>, bs: List<Band>): String {
        val hw = sim.hw; val land = sim.land; val fauna = sim.fauna
        val adults = bands.sumOf { it.adults }.coerceAtLeast(1).toDouble()
        return " | held an adult: food %.1f kg, goods %.1f kg (".format(bands.sumOf { it.larder.toDouble() } / adults,
                bs.sumOf { it.goods.sum().toDouble() } / adults) +
            Material.entries.joinToString(", ") { m -> "%s %.1f".format(m.name.lowercase(), bs.sumOf { it.goods[m].toDouble() } / adults) } + ")" +
            " | kept herds: " + fauna.kinds.indices.filter { k -> bs.any { heads(it, k) >= 1f } }.joinToString(", ") { k ->
                val keepers = bs.filter { heads(it, k) >= 1f }
                "%s %.0f head (%.0f of them young) in %d bands, %d of them mobile (tame %.2f)".format(fauna.kinds[k].name, keepers.sumOf { heads(it, k).toDouble() },
                    keepers.sumOf { it.herds.herdYoung.getOrElse(k) { 0f }.toDouble() }, keepers.size, keepers.count { sim.groups.bandLiving(it) == Tally.Living.MOBILE }, keepers.map { it.herds.herdTame[k].toDouble() }.average()) }.ifEmpty { "none" } +
            herdFlows() + herdLosses(bs) +
            " | ornaments %.1f a person (%.0f%% of shell), shell beads a person inland %.2f, by the sea %.2f; graves with goods %d (richest hold %.0f%% of goods)".format(
                bs.sumOf { it.ornaments.toDouble() } / headsOf(bands),
                100.0 * bs.sumOf { it.exotic.toDouble() } / bs.sumOf { it.ornaments.toDouble() }.coerceAtLeast(1e-9),
                bands.filter { !hw.coast[hw.placeHex[it.place]] }.let { l -> l.sumOf { it.band!!.exotic.toDouble() } / headsOf(l) },
                bands.filter { hw.coast[hw.placeHex[it.place]] }.let { l -> l.sumOf { it.band!!.exotic.toDouble() } / headsOf(l) },
                land.graveGoods.count { it >= 1f },
                land.graveGoods.sortedDescending().let { gs ->
                    100.0 * gs.take((gs.count { it >= 1f } / 10).coerceAtLeast(1)).sum() / gs.sum().coerceAtLeast(1e-9f) })
    }

    /**
     * Raids and palisades, appointments (clearing those counts), burial places, and ties and gatherings: bands camped
     * with two or more others in the same hex.
     */
    private fun gatherings(bands: List<HexGroup>, bs: List<Band>): String {
        val hw = sim.hw; val land = sim.land
        return " | raids on homes, palisades %.0f%% of bands, homes known %.1f a band".format(
                100.0 * bs.count { it.palisade >= 0.2f } / bs.size.coerceAtLeast(1), bs.map { it.knownHomes.size }.average()) +
            " | appointments %.0f%% of bands, kept %.0f%% of band-weeks due this year; burial places %d; largest gathering %d bands".format(
                100.0 * bs.count { it.appointment != null } / bs.size.coerceAtLeast(1),
                keptShare(),
                land.burials.count { it >= 1f }, bands.groupBy { hw.placeHex[it.place] }.values.maxOfOrNull { it.size } ?: 0) +
            " | ties %.1f a band (close %.1f), gathered %.0f%%".format(bs.map { it.ties.size }.average(),
                bs.map { b -> b.ties.values.count { it > 0.3f } }.average(),
                100.0 * bands.groupBy { hw.placeHex[it.place] }.values.filter { it.size >= 3 }.sumOf { it.size } / bands.size.coerceAtLeast(1))
    }

    /** Children's deaths by cause, and people against what the ethnographic and archaeological record shows of foragers (ranges in brackets). */
    fun printAgainstTheRecord(deaths: DeathTally, hunting: HuntTally) {
        if (bandWeeks <= 0) return
        val weeks = stepsPerYear.toDouble()
        fun yearly(cause: String) = deaths.thisYear(Tally.of(Catalogue.HUMAN.name, cause))
        val causes = deaths.causes
        val died = causes.keys.filter { it.startsWith(Tally.of(Catalogue.HUMAN)) && !it.text.endsWith(Tally.BORN) && !it.text.endsWith(":" + Tally.HUNTED) }.sumOf { yearly(Tally.whatOf(it)) }
        val childDied = (hunting.year[Tally.of(Catalogue.HUMAN, Tally.OfKind.CHILDREN_DIED)] ?: 0).toDouble()
        val children = childWeeks / weeks; val adults = adultWeeks / weeks
        val childQ = childDied / children.coerceAtLeast(1.0)
        val adultQ = ((died - childDied).coerceAtLeast(0.0)) / adults.coerceAtLeast(1.0)
        val meat = (hunting.year[Tally.of(Catalogue.HUMAN, Tally.OfKind.MEAT_EATEN)] ?: 0).toDouble()
        val plants = (hunting.year[Tally.of(Catalogue.HUMAN, Tally.OfKind.PLANTS_EATEN)] ?: 0).toDouble()
        val violent = yearly(DeathCause.RAIDS.label) +
            causes.keys.filter { it.text.startsWith(Tally.of(Catalogue.HUMAN).text + ByBeast.How.KILLED_BY.words) }.sumOf { yearly(Tally.whatOf(it)) }
        val bandsSeen = walked.size.coerceAtLeast(1)
        run {
            val all = sim.groups.stats.childDeaths.entries.groupingBy { it.key.label }.fold(0.0) { s, e -> s + e.value.sumThenReset() }
                .filter { it.value > 0.0 }.toSortedMap()
            val total = all.values.sum().coerceAtLeast(1e-9)
            println("     children's deaths by cause this year (expected from the odds, share): " + all.entries.sortedByDescending { it.value }
                .joinToString(", ") { "%s %.0f%%".format(it.key, 100 * it.value / total) })
        }
        run {
            // (The grown ones' share: per 1000 grown a year, from the week's hazards; raids, hunts and fights are not among them.)
            val all = sim.groups.stats.grownHazardDeaths.entries.groupingBy { it.key.label }.fold(0.0) { s, e -> s + e.value.sumThenReset() }
                .filter { it.value > 0.0 }
            val per = 1000.0 / (adultWeeks / weeks).coerceAtLeast(1.0)
            println("     grown ones' deaths by cause this year (expected from the week's hazards, per 1000 grown; raids and hunts apart): " +
                all.entries.sortedByDescending { it.value }.take(10).joinToString(", ") { "%s %.1f".format(it.key, it.value * per) } +
                " | raids %.1f, by beasts %.1f".format(yearly(DeathCause.RAIDS.label) * per,
                    causes.keys.filter { it.text.startsWith(Tally.of(Catalogue.HUMAN).text + ByBeast.How.KILLED_BY.words) }.sumOf { yearly(Tally.whatOf(it)) } * per))
        }
        run {
            // (Bands starving, their protein burnt FAMINE_SPENT days or more: deaths per 1000 a year by age and cause, from the
            // odds. The famine-by-age check: the young's and the elders' above the prime's, illness at least as many as hunger.)
            val f = sim.groups.stats.famine.map { it.sumThenReset() }
            fun v(k: Famine) = f[k.ordinal]
            fun per(d: Double, years: Famine) = 1000.0 * d / v(years).coerceAtLeast(1e-9)
            val grownAll = v(Famine.GROWN_HUNGER) + v(Famine.GROWN_ILLNESS) + v(Famine.GROWN_OTHER)
            val primeYears = (v(Famine.YEARS_GROWN) - v(Famine.YEARS_ELDERS)).coerceAtLeast(1e-9)
            println(("     deaths in starving bands (protein burnt %.0f d and over; per 1000 a year, from the odds; %.0f people-years): " +
                "grown hunger %.1f, illness %.1f, other %.1f; young hunger %.1f, illness %.1f, other %.1f; elders all %.1f, prime all %.1f").format(
                inflation.ecology.FAMINE_SPENT, v(Famine.YEARS_GROWN) + v(Famine.YEARS_YOUNG),
                per(v(Famine.GROWN_HUNGER), Famine.YEARS_GROWN), per(v(Famine.GROWN_ILLNESS), Famine.YEARS_GROWN), per(v(Famine.GROWN_OTHER), Famine.YEARS_GROWN),
                per(v(Famine.YOUNG_HUNGER), Famine.YEARS_YOUNG), per(v(Famine.YOUNG_ILLNESS), Famine.YEARS_YOUNG), per(v(Famine.YOUNG_OTHER), Famine.YEARS_YOUNG),
                per(v(Famine.ELDERS_ALL), Famine.YEARS_ELDERS), 1000.0 * (grownAll - v(Famine.ELDERS_ALL)) / primeYears))
        }
        run {
            // (Beasts in groups by how fed over the step with their fat drawn on: share of grown head-years, mean fed, fed with
            // fat, fat days, protein burnt as the step began, and hunger deaths per 1000 a year, grown and young, from the odds.)
            val names = arrayOf("under half", "half to 0.9", "0.9 and over")
            for ((sp, arr) in sim.groups.stats.packHunger.entries.sortedBy { it.key.name }) {
                val v = arr.map { it.sumThenReset() }
                fun at(b: Int, e: PackHunger) = v[PackHunger.at(b, e)]
                val all = (0 until PackHunger.BUCKETS).sumOf { at(it, PackHunger.HEAD_YEARS) }
                if (all <= 0.0) continue
                println("     %s by how fed over the step, fat drawn on (share of grown head-years: fed, with fat, fat d, protein burnt d at start; hunger deaths per 1000 a year grown, young; homeless, no kill of its own in the step; kills expected a step; %.0f grown head-years): ".format(sp.name, all) +
                    (0 until PackHunger.BUCKETS).joinToString(", ") { b ->
                        val y = at(b, PackHunger.HEAD_YEARS).coerceAtLeast(1e-9); val yy = at(b, PackHunger.YOUNG_YEARS).coerceAtLeast(1e-9)
                        "%s %.1f%%: %.3f, %.3f, %.1f, %.2f; %.1f, %.1f; %.0f%%, %.0f%%; %.2f".format(names[b], 100.0 * at(b, PackHunger.HEAD_YEARS) / all,
                            at(b, PackHunger.FED) / y, at(b, PackHunger.ON_FAT) / y, at(b, PackHunger.FAT_DAYS) / y, at(b, PackHunger.SPENT_DAYS) / y,
                            1000.0 * at(b, PackHunger.GROWN_HUNGER) / y, 1000.0 * at(b, PackHunger.YOUNG_HUNGER) / yy,
                            100.0 * at(b, PackHunger.HOMELESS_YEARS) / y, 100.0 * at(b, PackHunger.NO_KILL_YEARS) / y, at(b, PackHunger.KILLS_EXPECTED) / y) })
                println("     %s's forage passes by how fed (stopped fed, out of days, out of passes; passes, work days, owed from the step before, handling, searching, kills expected in the first pass): ".format(sp.name) +
                    (0 until PackHunger.BUCKETS).joinToString(", ") { b ->
                        val y = at(b, PackHunger.HEAD_YEARS).coerceAtLeast(1e-9)
                        "%s: %.0f%%, %.0f%%, %.0f%%; %.1f, %.1f, %.1f, %.1f, %.1f, %.2f".format(names[b],
                            100.0 * at(b, PackHunger.STOP_FED) / y, 100.0 * at(b, PackHunger.STOP_DAYS) / y, 100.0 * at(b, PackHunger.STOP_PASSES) / y,
                            at(b, PackHunger.PASSES) / y, at(b, PackHunger.WORK_DAYS) / y, at(b, PackHunger.OWED_DAYS) / y, at(b, PackHunger.BUSY_DAYS) / y,
                            at(b, PackHunger.SEARCH_DAYS) / y, at(b, PackHunger.KILLS_FIRST_PASS) / y) })
                println("     %s's handling by how fed (big-game kills a step, kg a kill, days handling them, days a kill; days handling other foods; eating days scavengers gave back): ".format(sp.name) +
                    (0 until PackHunger.BUCKETS).joinToString(", ") { b ->
                        val y = at(b, PackHunger.HEAD_YEARS).coerceAtLeast(1e-9); val k = at(b, PackHunger.GAME_KILLS)
                        "%s: %.2f, %.0f, %.1f, %.1f; %.1f; %.1f".format(names[b], k / y, at(b, PackHunger.GAME_KG) / k.coerceAtLeast(1e-9),
                            at(b, PackHunger.GAME_DAYS) / y, at(b, PackHunger.GAME_DAYS) / k.coerceAtLeast(1e-9), at(b, PackHunger.OTHER_DAYS) / y,
                            at(b, PackHunger.SCAVENGED_DAYS) / y) })
                println("     %s's small foods by how fed (days handling, kg expected, kg got, a step: small game; carrion; bones): ".format(sp.name) +
                    (0 until PackHunger.BUCKETS).joinToString(", ") { b ->
                        val y = at(b, PackHunger.HEAD_YEARS).coerceAtLeast(1e-9)
                        fun t(d: PackHunger, e: PackHunger, g: PackHunger) = "%.1f, %.1f, %.1f".format(at(b, d) / y, at(b, e) / y, at(b, g) / y)
                        "%s: %s; %s; %s".format(names[b], t(PackHunger.SMALL_DAYS, PackHunger.SMALL_EXP, PackHunger.SMALL_GOT),
                            t(PackHunger.CARRION_DAYS, PackHunger.CARRION_EXP, PackHunger.CARRION_GOT), t(PackHunger.BONE_DAYS, PackHunger.BONE_EXP, PackHunger.BONE_GOT)) })
            }
        }
        val hex = sim.hex
        // (Bouts a 1000 a year: the people-weeks sick over the weeks a bout lasts, per person-year. Shigellosis 0.6-107 a 1000 a
        // year in population-based studies, Ram et al. 2008.)
        println("     illness this year (sick share of people, bouts a 1000 people a year): " + inflation.ecology.Illness.entries.joinToString(", ") { il ->
            val heads = bandHeads.coerceAtLeast(1.0)
            val share = sickWeeks[il.ordinal] / heads
            "%s %.1f%% (%.0f)".format(il.label, 100.0 * share, 1000.0 * share * weeksIn(inflation.DAYS_PER_YEAR) / il.weeks) } +
            " [shigellosis 0.6-107 bouts a 1000 a year]")
        run {
            // (What the flux comes of, as each census week finds the bands, by heads: the step-length check, gap813.)
            val heads = bandHeads.coerceAtLeast(1.0)
            println("     the flux's inputs as the census week finds them (by heads): camp weeks of fouling %.2f, crowding %.3f, hygiene %.3f, a week's catching %.5f"
                .format(fluxIn[0] / heads, fluxIn[1] / heads, fluxIn[2] / heads, fluxIn[3] / heads))
        }
        println("     people against the record: band size %.0f [15-50, most 20-35] | people per km² %.3f [foragers 0.01-0.4; Mediterranean 0.05-0.2] | camps moved a year %.1f [5-60, median about 15] | camp hexes a year %.0f km², with the ring round camp the gatherers work %.0f km² [ground used a year 200-2500] | plant share of food %.0f%% [Mediterranean 40-60%%] | births a woman over her bearing years %.1f [foragers 3.5-7.9, mean 5.6; Hadza 6.2, !Kung 4.3-4.7] | children reaching 15 %.0f%% [about 55-65%%] | years left at 15 %.0f [about 35-40] | violent deaths %.0f%% [2-15%%]".format(
            bandHeads / bandWeeks, bandHeads / weeks / sim.land.areaKm2.sum(), moves.toDouble() / bandsSeen,
            walked.values.map { it.size }.average() * hex.areaKm2,
            worked.values.map { it.size }.average() * hex.areaKm2, 100 * plants / (meat + plants).coerceAtLeast(1.0),
            ADULT_YEARS * yearly(Tally.BORN) / (motherWeeks / weeks).coerceAtLeast(1.0), 100 * Math.pow((1 - childQ).coerceIn(0.0, 1.0), 15.0),
            1 / adultQ.coerceAtLeast(1e-3), 100 * violent / died.coerceAtLeast(1.0)))
    }
}

/** How much small life swings from year to year in one place (not the map's total, where out-of-step places smooth each other out). */
class LocalSwings(private val sim: HexSim, private val stepsPerYear: Int) {
    /** Sample places: every so many places with some plant cover. */
    private val places = sim.land.let { land ->
        (0 until land.n step (land.n / 60).coerceAtLeast(1)).filter { land.plants.herb[it] + land.plants.shrub[it] > 0.05f }.take(40) }
    private val sum = Array(places.size) { FloatArray(5) }
    /** Each place's yearly means: rodents, hares, foxes, owls, game birds. */
    private val years = Array(places.size) { ArrayList<FloatArray>() }
    private var weeks = 0

    fun week() {
        val sl = sim.fauna.small
        for ((j, sp) in places.withIndex()) {
            sum[j][0] += sl.rodents[sp]
            sum[j][1] += sl.hares[sp]
            sum[j][2] += sl.foxes[sp]
            sum[j][3] += sl.owls[sp]
            sum[j][4] += sl.birds[sp]
        }
        weeks++
        if (weeks == stepsPerYear) { for (j in places.indices) { years[j] += sum[j].map { it / weeks }.toFloatArray(); sum[j].fill(0f) }; weeks = 0 }
    }

    fun print() {
        val names = listOf("rodents", "hares", "foxes", "owls", "game birds")
        println("local swings at %d places (median over places of the largest year against the smallest / share of place-years with none): "
            .format(places.size) + names.indices.joinToString(", ") { c ->
            val ratios = years.mapNotNull { ys ->
                val v = ys.drop(1).map { it[c] }
                val mx = v.maxOrNull() ?: 0f
                val mn = v.minOrNull() ?: 0f
                if (mx > 0f) (if (mn > 0f) mx / mn else Float.POSITIVE_INFINITY) else null
            }.sorted()
            val empty = years.sumOf { ys -> ys.drop(1).count { it[c] <= 0.001f } }.toDouble() / years.sumOf { (it.size - 1).coerceAtLeast(0) }.coerceAtLeast(1)
            "%s %.1fx / %.0f%%".format(names[c], if (ratios.isEmpty()) 0f else ratios[ratios.size / 2], 100 * empty)
        })
    }
}

package inflation.tools.fauna

import inflation.ecology.ReckonTerm
import inflation.ecology.RECKON_SUMS
import inflation.ecology.RECKON_JUDGED
import inflation.ecology.Reckoned
import inflation.ecology.HexGroup
import inflation.ecology.HexFood.FieldFate
import inflation.ecology.set
import inflation.ecology.get
import inflation.world.Hex
import inflation.ecology.Catalogue
import inflation.ecology.trace.Met
import inflation.ecology.Band
import inflation.ecology.withKinds
import inflation.ecology.campFuel
import inflation.ecology.fuelCover
import inflation.ecology.Livelihood
import inflation.ecology.pressure
import inflation.ecology.hexSuit
import inflation.ecology.bandPeopleByHex
import inflation.ecology.hexFood
import inflation.ecology.FaunaKind
import inflation.world.Season
import inflation.ecology.trace.Tally
import inflation.ecology.trace.TallyKey
import inflation.ecology.MoveTerm
import inflation.ecology.MOVE_TRACE_WEEKS
import inflation.ecology.MOVE_TRACE_MOVES
import inflation.ecology.MOVE_TRACE_SUMS
import inflation.ecology.MOVE_TRACE_LEADS
import inflation.world.get
import inflation.ecology.Skill
import inflation.ecology.Species
import inflation.ecology.Store
import inflation.world.Biome
import inflation.world.Date
import kotlin.math.abs
import java.util.Random
import inflation.world.set
import inflation.world.Place
import inflation.ecology.seedCornIn
import inflation.ecology.bandLiving
import inflation.ecology.birthSpacing
import kotlin.math.max

// The census of the bands: their spread, the game and ground about their camps, their choices, farming, skills, food over the year, the lean year, their known homes, and the hurricane test.

/** How many groups, how big, and how much of the land they cover. */
fun Census.printGroupSpread() {
    val live = groups.groups.filter { it.alive }
    val landHexes = hex.all.count { hw.land[it] > 0.5f }
    println("     bands (groups, mean size, hexes held of $landHexes land hexes): " +
        groups.kinds.joinToString(", ") { s ->
        val gs = live.filter { it.species == s }
        "%s %d / %.0f / %.1f%%".format(s.name, gs.size, if (gs.isEmpty()) 0.0 else gs.sumOf { it.size }.toDouble() / gs.size,
            100.0 * gs.map { hw.placeHex[it.place] }.distinct().size / landHexes)
    })
    // (How much of the land fit for foragers people cover: of the land hexes whose ground suits people over at least
    // [FORAGE_LAND] of their area, those that are a band's home, and those within one and two hexes of one.)
    groups.kinds.firstOrNull { it.human }?.let { people ->
        val forage = hex.all.filter { h -> hw.land[h] > 0.5f && groups.hexSuit(people, h) >= inflation.ecology.FORAGE_LAND * hex.areaKm2.toFloat() }
        val homes = live.filter { it.band != null }.map { hw.placeHex[it.place] }.toHashSet()
        val near1 = HashSet(homes); for (h in homes) for (d in 0 until 6) { val q = hex.neighbour(h, d); if (!q.none) near1 += q }
        val near2 = HashSet(near1); for (h in near1) for (d in 0 until 6) { val q = hex.neighbour(h, d); if (!q.none) near2 += q }
        val n = forage.size.coerceAtLeast(1).toDouble()
        println("     land fit for foragers held (%d of %d land hexes): a band's home %.1f%%, within a hex of one %.1f%%, within two %.1f%%"
            .format(forage.size, landHexes, 100.0 * forage.count { it in homes } / n, 100.0 * forage.count { it in near1 } / n,
                100.0 * forage.count { it in near2 } / n))
        // (Whether people's numbers follow their ground: the land hexes in four equal lots by the food it gives them ([hexFood]), each lot's share held, people in a held hex and people per km² over the lot; and how far mothers' reserves
        // let them conceive, [reserveFertility]. Foragers' density spans two orders of magnitude and more with the ground.)
        val ppl = groups.bandPeopleByHex()
        val fit = hex.all.filter { hw.land[it] > 0.5f }.associateWith { groups.hexFood(it) }
        val byFit = fit.keys.sortedBy { fit.getValue(it) }
        if (byFit.size >= 4) println("     people by the food their ground gives them (land hexes in quarters, poorest first: food kg/km² a year, held, people a held hex, people/km²): " +
            (0 until 4).joinToString("; ") { q ->
                val lot = byFit.subList(q * byFit.size / 4, (q + 1) * byFit.size / 4)
                val held = lot.count { ppl[it.i] > 0f }; val heads = lot.sumOf { ppl[it.i].toDouble() }
                "%.0f, %.0f%%, %.0f, %.3f".format(lot.sumOf { fit.getValue(it).toDouble() } / (lot.size * hex.areaKm2), 100.0 * held / lot.size,
                    heads / held.coerceAtLeast(1), heads / (lot.size * hex.areaKm2))
            } + "; mothers' reserves let them conceive %.0f%%".format(100.0 * live.filter { it.band != null && it.species == people }
                .let { bs -> bs.sumOf { inflation.ecology.reserveFertility(people, it.fat).toDouble() * it.size } / bs.sumOf { it.size }.coerceAtLeast(1) }))
    }
    val dispersers = fauna.kinds.filter { it in Catalogue.residentRivals }
    // (Whether the dispersers are where the hunting is: what their hexes are worth to the kind, against the settled's.)
    val pool = fauna.dispersing
    if (dispersers.isNotEmpty() && pool != null) println("     dispersing (heads, hexes with a tenth of a head or more, worth of their hexes / of the settled's): " + dispersers.joinToString(", ") { s ->
        val k = fauna.slot(s); val p = pool[k.i]
        if (k.none || p == null) return@joinToString "${s.name} none"
        val v = fauna.worth[k]; val a = fauna.adults[k]
        var heads = 0.0; var hexes = 0; var poolW = 0.0; var settled = 0.0; var settledW = 0.0
        for (h in hex.all) {
            var w = 0f; var there = 0f
            for (q in hw.placesOf(h)) { if (v[q] > w) w = v[q]; there += a[q] * fauna.land.areaKm2[q] }
            heads += p[h]; poolW += p[h] * w; settled += there; settledW += there * w
            if (p[h] >= 0.1f) hexes++
        }
        "%s %.0f / %d / %.2f".format(s.name, heads, hexes, if (heads > 0.0 && settledW > 0.0) (poolW / heads) / (settledW / settled) else 0.0)
    })
    // (How hard people press each hunting kind where it lives, and how much of its land they press hard.)
    run {
        val hunters = fauna.kinds.withIndex().filter { it.value.carnivore }
        println("     people's pressure on the hunters (head-weighted where they are / share of land past a quarter / killed by people lately, heads): " +
            hunters.joinToString(", ") { (i, s) ->
                val k = FaunaKind(i); val a = fauna.adults[k]; val y = fauna.young[k]
                var heads = 0.0; var pressed = 0.0; var land = 0.0; var hard = 0.0; var killed = 0.0
                val persecuted = fauna.persecuted?.get(i)
                for (p in fauna.land.places) {
                    val area = fauna.land.areaKm2[p]; val there = (a[p] + y[p]) * area; val pr = fauna.pressure(k, p)
                    heads += there; pressed += there * pr; land += area; if (pr > 0.25f) hard += area
                    if (persecuted != null) killed += persecuted[p] * area
                }
                "%s %.2f / %.0f%% / %.0f".format(s.name, if (heads > 0.0) pressed / heads else 0.0, 100.0 * hard / land.coerceAtLeast(1.0), killed)
            })
    }
}

/** How often each kind's groups weighed their choices, and how often that came to moving (clears the counts). */
/**
 * The hurricane test's year (when storms or recruiters are set: see [inflation.ecology.HexHurricane]): bands that ended a move
 * at a recruiter, those that took recruits and the people they took, from [metYear]; and how far the bands are now from the
 * nearest recruiter and the groups from the nearest storm, in hexes.
 */
fun Census.printHurricaneTest(metYear: Map<TallyKey, Int>) {
    val storms = groups.hurricanes; val sites = groups.recruiters
    if (storms == null && sites == null) return
    fun met(m: Met) = metYear[m.key] ?: 0
    fun spread(list: List<inflation.ecology.HexGroup>, of: inflation.ecology.HexHurricane): String {
        val n = IntArray(5)
        for (g in list) {
            val h = hw.placeHex[g.place]; val at = of.nearest(h)
            val d = if (at.none) Double.POSITIVE_INFINITY else hex.crowFliesKm(h, at) / hex.hexKm
            n[when { d < 0.5 -> 0; d < 1.5 -> 1; d < 3.5 -> 2; d < 10.5 -> 3; else -> 4 }]++
        }
        return n.joinToString(" / ")
    }
    val bands = groups.groups.filter { it.alive && it.band != null }
    val all = groups.groups.filter { it.alive }
    println("     hurricane test's year: bands at a recruiter %d, bands that took recruits %d, people recruited %d".format(
        met(Met.BANDS_AT_A_RECRUITER), met(Met.BANDS_RECRUITED), met(Met.PEOPLE_RECRUITED)) +
        (storms?.let { "; storms killed bands %d arriving and %d on their way, %d people".format(
            met(Met.BANDS_STRUCK_ARRIVING), met(Met.BANDS_STRUCK_CROSSING), met(Met.PEOPLE_KILLED_BY_STORMS)) } ?: "") +
        (storms?.let { "; band-weeks warned of a storm at camp %d, of them reached safety %d, no safe place in reach %d; bands killed with their camp struck %d (warned the week before %d, a safe place in reach then %d), walked into it %d".format(
            met(Met.BANDS_WARNED_OF_PERIL), met(Met.BANDS_WARNED_REACHED_SAFETY), met(Met.BANDS_WARNED_NO_SAFE_PLACE),
            met(Met.STORM_DEAD_CAMP_STRUCK), met(Met.STORM_DEAD_WARNED_BEFORE), met(Met.STORM_DEAD_SAFE_BEFORE), met(Met.STORM_DEAD_WALKED_IN)) } ?: "") +
        (sites?.let { "; bands now by hexes to the nearest recruiter (same / 1 / 2-3 / 4-10 / farther): " + spread(bands, it) } ?: "") +
        (storms?.let { "; groups now by hexes to the nearest storm (same / 1 / 2-3 / 4-10 / farther): " + spread(all, it) } ?: ""))
}

/**
 * Whether bands wear down the ground about their camps: for each band, its camp place's plant food ([campPlants]'s kinds),
 * game ([preyHere]) and wood cover ([fuelCover]) against the mean of the land places of its kind of country this
 * week, by how long it has kept that camp. Report only: whether the ground a band lives on tells it to move.
 */
/**
 * Whether bands' hunting thins the big game about them (Olli 2026-11-12: can people at these densities move big game
 * numbers at all?): the plant-eaters' weight a km² (grown and young at [YOUNG_WEIGHT]) and the game people can catch a
 * km² ([preyHere]) on the land places of each kind of country with bands, by hexes to the nearest band's camp: its own,
 * the ring round it, two or three out, and further. Now, area-weighted. Report only.
 */
private fun Census.printGameByBands() {
    val dist = HashMap<Hex, Int>()
    var front = groups.groups.filter { it.alive && it.band != null }.map { hw.placeHex[it.place] }.distinct()
    for (h in front) dist[h] = 0
    for (d in 1..3) {
        val next = ArrayList<Hex>()
        for (h in front) for (k in 0 until 6) { val q = hex.neighbour(h, k); if (!q.none && q !in dist) { dist[q] = d; next += q } }
        front = next
    }
    fun ring(d: Int?) = when (d) { 0 -> 0; 1 -> 1; 2, 3 -> 2; else -> 3 }
    val kinds = Biome.entries.size
    val area = Array(kinds) { DoubleArray(4) }; val herb = Array(kinds) { DoubleArray(4) }; val game = Array(kinds) { DoubleArray(4) }
    val people = Catalogue.HUMAN
    val fauna = groups.fauna
    for (p in 0 until land.n) {
        val h = hw.placeHex[p]; if (hw.land[h] < 0.5f) continue
        val c = groups.biomeOfPlace[p]; val r = ring(dist[h]); val a = land.areaKm2[p].toDouble()
        var w = 0.0
        for ((k, sp) in fauna.kinds.withKinds()) if (!sp.carnivore) w += (fauna.adults[k][p] + fauna.youngShare[k.i] * fauna.young[k][p]) * sp.massKg.toDouble()
        area[c][r] += a; herb[c][r] += w * a; game[c][r] += groups.preyHere(people, Place(p)).toDouble() * a
    }
    val shown = Biome.entries.filter { area[it.ordinal][0] > 0.0 }
    println("     big game by hexes from the nearest band's camp, now (plant-eaters kg/km2 / game people can catch kg/km2, km2; same / ring / 2-3 / further): " +
        shown.joinToString(", ") { b -> val c = b.ordinal
            b.label + " " + (0 until 4).joinToString(" | ") { r ->
                val a = area[c][r]; if (a <= 0.0) "-" else "%.0f / %.0f, %.0f".format(herb[c][r] / a, game[c][r] / a, a) } })
}

private fun Census.printCampGround() {
    val n = land.n
    val kinds = Biome.entries.size
    val people = Catalogue.HUMAN
    val plantSum = DoubleArray(kinds); val gameSum = DoubleArray(kinds); val woodSum = DoubleArray(kinds); val places = IntArray(kinds)
    fun plants(p: Int) = (groups.fauna.food.fruit[p] + groups.rootsFound(Place(p)) + groups.fauna.food.seeds[p] + groups.fauna.food.grain[p]).toDouble()
    for (p in 0 until n) if (hw.land[hw.placeHex[p]] >= 0.5f) {
        val c = groups.biomeOfPlace[p]
        plantSum[c] += plants(p); gameSum[c] += groups.preyHere(people, Place(p)).toDouble(); woodSum[c] += groups.fuelCover(Place(p)).toDouble(); places[c]++
    }
    val bins = intArrayOf(13, 52, 156, Int.MAX_VALUE); val labels = listOf("under 13 weeks", "13-52", "52-156", "156 or more")
    val count = IntArray(bins.size); val plant = DoubleArray(bins.size); val game = DoubleArray(bins.size); val wood = DoubleArray(bins.size)
    fun ratio(v: Double, sum: Double, k: Int) = if (k == 0 || sum <= 0.0) 1.0 else v / (sum / k)
    for (g in groups.groups) {
        val b = g.band ?: continue
        if (!g.alive) continue
        val p = g.place.i; val c = groups.biomeOfPlace[p]
        val k = bins.indexOfFirst { b.campWeeks < it }
        count[k]++
        plant[k] += ratio(plants(p), plantSum[c], places[c])
        game[k] += ratio(groups.preyHere(people, g.place).toDouble(), gameSum[c], places[c])
        wood[k] += ratio(groups.campFuel(g).toDouble(), woodSum[c], places[c])
    }
    println("     camps' ground by weeks at the camp (bands; plant food / game / wood cover at the camp's place against its country's mean this week): " +
        labels.indices.joinToString(", ") { k ->
            val m = count[k].coerceAtLeast(1)
            "%s %d: %.2f / %.2f / %.2f".format(labels[k], count[k], plant[k] / m, game[k] / m, wood[k] / m)
        })
}

fun Census.printChoices() {
    printMast()
    printFallenSeed()
    printCampGround()
    printGameByBands()
    println("     choices a week per group (stayed without weighing / weighed and stayed / moved): " + groups.kinds.joinToString(", ") { s ->
        val c = IntArray(3) { groups.planner.planCounts.getAndSet(s.index * 3 + it, 0) }
        val all = c.sum().coerceAtLeast(1)
        "%s %.0f/%.0f/%.0f%%".format(s.name, 100.0 * c[0] / all, 100.0 * c[1] / all, 100.0 * c[2] / all)
    })
    val banded = groups.kinds.filter { groups.planner.exploreCounts[it.index * 4] > 0 }
    if (banded.isNotEmpty()) println("     bands' moves, share of band-weeks (its best choice would move / moved / moved only by its will to explore's draw): " +
        banded.joinToString(", ") { s ->
            val c = IntArray(4) { groups.planner.exploreCounts.getAndSet(s.index * 4 + it, 0) }
            val all = c[0].coerceAtLeast(1)
            "%s %.1f/%.1f/%.1f%%".format(s.name, 100.0 * c[1] / all, 100.0 * c[2] / all, 100.0 * c[3] / all)
        })
    // (planTrace=true only: [bookReckoned].)
    val rc = groups.planner.reckonCounts
    if ((0 until Reckoned.entries.size).any { rc[it] > 0 }) {
        val r = LongArray(rc.length()) { rc.getAndSet(it, 0) }
        val weeks = Reckoned.entries.sumOf { r[it.ordinal] }.coerceAtLeast(1).toDouble()
        val judged = r[RECKON_JUDGED].coerceAtLeast(1).toDouble()
        println("     planning bands' camp moves, since the last census (share of their weighed weeks by why they went or stayed; " +
            "where they judged a case for leaving, %.0f%% of weeks, its parts' mean in shares of a week): ".format(100.0 * r[RECKON_JUDGED] / weeks) +
            Reckoned.entries.joinToString(", ") { "%s %.1f%%".format(it.label, 100.0 * r[it.ordinal] / weeks) } + "; " +
            ReckonTerm.entries.joinToString(", ") { "%s %+.3f".format(it.label, r[RECKON_SUMS + it.ordinal] / 1e4 / judged) })
    }
    // (moveTrace=true only: [GroupPlanner.bookMove].)
    val mc = groups.planner.moveCounts
    if (mc[MOVE_TRACE_WEEKS] > 0) {
        val m = LongArray(mc.length()) { mc.getAndSet(it, 0) }
        val moves = m[MOVE_TRACE_MOVES].coerceAtLeast(1).toDouble()
        println("     bands' moves by the hand-written score: %.1f%% of band-weeks; on them, each part of the score where it went less staying's, mean (the moves it did most for): ".format(
            100.0 * m[MOVE_TRACE_MOVES] / m[MOVE_TRACE_WEEKS]) + MoveTerm.entries.joinToString(", ") { t ->
            "%s %+.3f (%.0f%%)".format(t.label, m[MOVE_TRACE_SUMS + t.ordinal] / 1e4 / moves, 100.0 * m[MOVE_TRACE_LEADS + t.ordinal] / moves) })
    }
}

/** Kills robbed over the year, from [metYear] (the year's meeting tallies summed over its weeks): by and from each hunting kind, kills and kg. Report only. */
/** The year's farming counts from [metYear]: bands that sowed, sowed pulses, built pens, and band-weeks spreading dung on their fields. */
fun Census.printFarming(metYear: Map<TallyKey, Int>) {
    fun met(m: Met) = metYear[m.key] ?: 0
    println("     farming over the year: band-weeks sowing %d, of them with pulses %d; pens built (band-weeks) %d; band-weeks manuring fields %d".format(
        met(Met.BANDS_SOWED), met(Met.BANDS_SOWED_PULSES), met(Met.BANDS_BUILT_PENS), met(Met.BANDS_MANURED_FIELDS)))
    val f = groups.fauna.food
    val fields = (0 until land.n).filter { f.field[it] > 0f || f.fieldGrain[it] > 0f }
    println("     fields now: %d places, of them beyond the wild cereals' ground %d, sown in spring %d".format(
        fields.size, fields.count { f.cereal[it] <= 0f }, fields.count { f.springSown(Place(it)) }))
}

fun Census.printKillsStolen(metYear: Map<TallyKey, Int>) {
    fun met(m: Met.Of, s: Species) = metYear[m.tally(s.name)] ?: 0
    println("     kills stolen over the year (by: kills, kg / from: kills, kg): " + fauna.kinds.filter { it.carnivore }.joinToString(", ") { s ->
        "%s %d, %d / %d, %d".format(s.name, met(Met.Of.KILLS_STOLEN_BY, s), met(Met.Of.KG_STOLEN_BY, s), met(Met.Of.KILLS_STOLEN_FROM, s), met(Met.Of.KG_STOLEN_FROM, s))
    })
}

/**
 * Ways of working (how many bands know each, how well, how neighbours' toolkits differ from distant bands'), and
 * cereals; [grainReaped] t in the last year.
 */
fun Census.printSkillsAndCereals(grainReaped: Double) {
    val gs = groups.groups.filter { it.alive && it.band != null }
    val bs = gs.map { it.band!! }
    // (Skills a band holds are part of its customs; neighbours share them, distant bands differ.)
    if (bs.isNotEmpty()) println("ways of working (bands knowing, their mean level/holders): " + Skill.entries.joinToString(", ") { s ->
        val k = bs.filter { it.knowsSkill[s] }
        "%s %.0f%% %.2f/%.1f".format(s.name.lowercase().replace('_', ' '), 100.0 * k.size / bs.size,
            if (k.isEmpty()) 0.0 else k.map { it.skills[s].toDouble() }.average(),
            if (k.isEmpty()) 0.0 else k.map { it.holders[s].toDouble() }.average()) })
    // How different neighbours' toolkits are against distant bands' (levels of every way, 0 where unknown).
    if (gs.size > 2) {
        val r = Random(7); var nearD = 0.0; var nearN = 0; var farD = 0.0; var farN = 0
        repeat(4000) {
            val x = gs[r.nextInt(gs.size)]; val y = gs[r.nextInt(gs.size)]
            if (x !== y) {
                val km = hex.crowFliesKm(hw.placeHex[x.place], hw.placeHex[y.place])
                val bx = x.band!!; val by = y.band!!
                val d = Skill.entries.sumOf { s ->
                    val i = s
                    abs((if (bx.knowsSkill[i]) bx.skills[i] else 0f) - (if (by.knowsSkill[i]) by.skills[i] else 0f)).toDouble()
                } / Skill.entries.size
                if (km < 100.0) { nearD += d; nearN++ } else if (km > 300.0) { farD += d; farN++ }
            }
        }
        println("     toolkits: mean difference between bands within 100 km %.3f, beyond 300 km %.3f".format(nearD / nearN.coerceAtLeast(1),
            farD / farN.coerceAtLeast(1)))
    }
    val f = fauna.food
    val stands = (0 until land.n).count { f.cereal[it] > 0.01f }
    val fields = (0 until land.n).filter { f.field[it] > 0f || f.fieldGrain[it] > 0f }
    val atHome = groups.groups.filter { it.alive && it.band?.atHome == true }
    println("cereals: wild stands in %d places; places with sown fields (sown or ripe) %d, the share of their ears that hold their grain: most %.2f, mean %.2f, this year's fields bearing %.2f of rested ground, worn ground %.1f km²; grain reaped by people %.0f t in the last year; stored grain %.0f t (bands at home %.0f t); grain standing %.0f t, ripened in the last year %.0f t; bands at home on cereal ground %d of %d".format(
        stands, fields.size, fields.maxOfOrNull { f.fieldDomestic[it] } ?: 0f,
        if (fields.isEmpty()) 0.0 else fields.map { f.fieldDomestic[it].toDouble() }.average(),
        fields.filter { f.field[it] > 0f }.map { f.cropSoil(Place(it)).toDouble() }.average().takeIf { it.isFinite() } ?: 1.0,
        (0 until land.n).sumOf { f.fieldWorn[it] * land.areaKm2[it].toDouble() }, grainReaped,
        gs.sumOf { it.stores[Store.SEED].toDouble() } / 1000,
        atHome.sumOf { it.stores[Store.SEED].toDouble() } / 1000,
        (0 until land.n).sumOf { (f.grain[it] + f.fieldGrain[it]) * land.areaKm2[it] * 1e6 } / 1000, f.grainRipenedLastYear,
        atHome.count { f.cereal[it.place] > 0f }, atHome.size))
    // (Where the ears that hold their grain are kept: in the fields standing, by weight, and in the bands' seed corn and other grain.)
    val sown = (0 until land.n).filter { f.field[it] > 0f }
    val sownKg = sown.sumOf { f.field[it] * land.areaKm2[it] * 1e6 }
    val bands = groups.groups.mapNotNull { g -> g.band?.takeIf { g.alive }?.let { b -> Triple(b, b.seedCornIn(g), g.stores[Store.SEED] - b.seedCornIn(g)) } }
    val cornSum = bands.sumOf { it.second.toDouble() }
    val wild = bands.sumOf { it.third.toDouble() }
    println("cereals seed: sown and standing in %d places, %.1f t, of it from ears that hold their grain %.2f, pulses %.2f (by weight); bands holding seed corn %d of %d, %.1f t, of it from ears that hold their grain %.2f, pulses %.2f; their other grain %.1f t, %.2f".format(
        sown.size, sownKg / 1000, if (sownKg > 0) sown.sumOf { f.fieldDomestic[it] * f.field[it] * land.areaKm2[it] * 1e6 } / sownKg else 0.0,
        if (sownKg > 0) sown.sumOf { f.fieldPulse[it] * f.field[it] * land.areaKm2[it] * 1e6 } / sownKg else 0.0,
        bands.count { it.second > 0f }, bands.size, cornSum / 1000, if (cornSum > 0) bands.sumOf { it.first.seedDomestic * it.second.toDouble() } / cornSum else 0.0,
        if (cornSum > 0) bands.sumOf { it.first.seedPulse * it.second.toDouble() } / cornSum else 0.0,
        wild / 1000, if (wild > 0) bands.sumOf { it.first.grainDomestic * it.third.toDouble() } / wild else 0.0))
    // (Where the sown fields' grain went in the last whole year; what bands reaped of it is in the bands' grain line.)
    fun t(k: FieldFate) = f.fieldFateLastYear[k.ordinal]
    println("cereals fields, last year (t): seed whose crop is spent %.1f; in full it ripens to %.1f, its water and ground let %.1f, ripened %.1f (short of grass %.1f); shed from the ear %.1f; ground cleared for fields %.1f km²".format(
        t(FieldFate.SEED), t(FieldFate.FULL), t(FieldFate.EXPECTED), t(FieldFate.RIPENED), t(FieldFate.EXPECTED) - t(FieldFate.RIPENED), t(FieldFate.SHED),
        (0 until land.n).sumOf { f.cleared[it] * land.areaKm2[it].toDouble() }))
    // (What spaces births: gruel to wean on, and children carried on the band's moves; people-weighted.)
    println("births by how bands live (people; share of weanlings weaned on gruel; camp moves a year; births against a band without weaning food): " + Tally.Living.entries.joinToString(", ") { way ->
        val ofWay = groups.groups.filter { g -> g.alive && g.band?.let { groups.bandLiving(it) == way } == true }
        val people = ofWay.sumOf { it.size.toDouble() }.coerceAtLeast(1.0)
        fun mean(v: (inflation.ecology.Band) -> Float) = ofWay.sumOf { g -> g.band?.let { v(it).toDouble() * g.size } ?: 0.0 } / people
        "%s %d: %.2f; %.1f; %.2f".format(way.label, ofWay.sumOf { it.size }, mean { it.weaningFood },
            mean { groups.stepsPerYear / max(it.stayWeeks, it.campWeeks + 1f) }, mean { groups.birthSpacing(it) })
    })
}

/** How unequal the land is for people: food to be had in each land hex (plant foods, game, fish). */
fun Census.printFoodUnevenness() {
    val value = DoubleArray(hex.size)
    val f = fauna.food
    for (pl in 0 until land.n) {
        val h = hw.placeHex[pl]; val a = land.areaKm2[pl].toDouble()
        value[h] += (f.fruit[pl] + f.roots[pl] + f.mast[pl] + f.seeds[pl] + f.finds[pl]) * 1e6 * a
        for (k in fauna.kinds.indices) value[h] += 0.1 * fauna.adults[k][pl] * fauna.kinds[k].massKg * a
    }
    for (h in hex.all) if (hw.land[h] > 0f) value[h] += fauna.water.fishWithin(h).toDouble()
    val v = hex.all.filter { hw.land[it] > 0.5f }.map { value[it] }.sorted()
    if (v.isEmpty()) return
    val total = v.sum().coerceAtLeast(1e-9)
    var cum = 0.0; var area = 0.0
    for (x in v) { cum += x; area += cum }
    val gini = 1.0 - 2.0 * (area / (v.size * total)) + 1.0 / v.size
    val top = v.takeLast((v.size / 20).coerceAtLeast(1)).sum() / total
    println("food for people across the land: unevenness (Gini) %.2f, richest 5%% of hexes hold %.0f%% of it, median hex %.0f t".format(gini,
        100 * top, v[v.size / 2] / 1000))
}

/**
 * Bands by the food quarter of their hex ([inflation.ecology.foodQuarterOf]) over the year just ended: whether what they
 * forage, how well they are fed, and their births and deaths answer to how rich the ground is. Report only.
 */
fun Census.printFoodQuarters(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    val qAll = Tally.FoodQuarter.entries.sumOf { (lastYear[Tally.bandsFoodQ(it, Tally.Bands.PEOPLE_WEEKS)] ?: 0).toDouble() }.coerceAtLeast(1.0)
    println("     bands by the food quarter of their hex, last year (share of people-weeks; foraged of what was wanted, need-kg a person a day foraged, fed and fat days at the step's end, means; births and deaths per 1000 people a year; top causes per 1000): " +
        Tally.FoodQuarter.entries.joinToString("; ") { q ->
            fun v(k: Tally.Bands) = (lastYear[Tally.bandsFoodQ(q, k)] ?: 0).toDouble()
            val pw = v(Tally.Bands.PEOPLE_WEEKS)
            val years = (pw / stepsPerYear).coerceAtLeast(1e-9)
            val prefix = Tally.bandsFoodQDied(q)
            val died = lastYear.filterKeys { it.startsWith(prefix) }
            val top = died.entries.sortedByDescending { it.value }.take(5).joinToString(", ") { (k, n) ->
                "%s %.1f".format(Tally.diedOf(k), 1000 * n / years) }
            val got = v(Tally.Bands.MEAT) + v(Tally.Bands.PLANTS)
            "%s %.0f%%: foraged %.0f%% of want, %.2f kg, fed %.2f, fat %.1f d; born %.1f, died %.1f (%s)".format(q.label, 100 * pw / qAll,
                100 * got / v(Tally.Bands.ASKED).coerceAtLeast(1.0), got / (years * inflation.world.Date.DAYS_PER_YEAR).coerceAtLeast(1e-9),
                v(Tally.Bands.FED) / 1000 / pw.coerceAtLeast(1.0), v(Tally.Bands.FAT) / 10 / v(Tally.Bands.BAND_WEEKS).coerceAtLeast(1.0),
                1000 * v(Tally.Bands.BORN) / years, 1000 * died.values.sum() / years, top)
        })
    // (By season: what was foraged against what was wanted, and the share each source brought of it.)
    println("     bands' foraging by food quarter and season, last year (foraged of want %; shares of what was foraged %: " +
        Tally.QuarterFood.entries.drop(1).joinToString("/") { it.label } + "): " + Tally.FoodQuarter.entries.joinToString("; ") { q ->
            q.label + ": " + inflation.world.Season.entries.joinToString(", ") { sea ->
                fun v(f: Tally.QuarterFood) = (lastYear[Tally.bandsFoodQSeason(q, sea, f)] ?: 0).toDouble()
                val got = Tally.QuarterFood.entries.drop(1).sumOf { v(it) }
                "%s %.0f%% (%s)".format(sea.name.lowercase(), 100 * got / v(Tally.QuarterFood.ASKED).coerceAtLeast(1.0),
                    Tally.QuarterFood.entries.drop(1).joinToString("/") { "%.0f".format(100 * v(it) / got.coerceAtLeast(1.0)) })
            }
        })
    // (By the kind of country and the month, for the countries most people live in: what each month's foraging rests on.)
    println("     bands' foraging by kind of country and month, last year (foraged of want %; need-kg a band-month asked, thousands; then what each source brought, % of want: " +
        Tally.QuarterFood.entries.drop(1).joinToString("/") { it.label } + "): " + listOf(inflation.world.Biome.STEPPE, inflation.world.Biome.MEDITERRANEAN_WOODLAND,
            inflation.world.Biome.TEMPERATE_FOREST).joinToString("; ") { c ->
            c.name.lowercase() + ": " + (0 until 12).joinToString(", ") { mo ->
                fun v(f: Tally.QuarterFood) = (lastYear[Tally.bandsInMonth(c, mo, f)] ?: 0).toDouble()
                val asked = v(Tally.QuarterFood.ASKED).coerceAtLeast(1.0)
                "%d %.0f%% (%s)".format(mo + 1, 100 * Tally.QuarterFood.entries.drop(1).sumOf { v(it) } / asked,
                    Tally.QuarterFood.entries.drop(1).joinToString("/") { "%.0f".format(100 * v(it) / asked) })
            }
        })
}

/**
 * The bad-year census (Olli 2026-11-14: do cold and dry years bring hunger, as the record has for farmers more than
 * foragers?): bands by kind of country and by way of life over the year just ended, each with the food got against the
 * food wanted, the crop's share of it, how well fed, the fat held, births and deaths of hunger and of all causes. Printed
 * every year, so a run's worst year in each country can be set against its usual one. Report only.
 */
fun Census.printLeanYear(lastYear: Map<TallyKey, Int>, stepsPerYear: Int) {
    fun row(label: String, v: (Tally.Bands) -> Double): String {
        val pw = v(Tally.Bands.PEOPLE_WEEKS); val years = (pw / stepsPerYear).coerceAtLeast(1e-9)
        val got = v(Tally.Bands.MEAT) + v(Tally.Bands.PLANTS) + v(Tally.Bands.FISH)
        return "%s %.0f: got %.0f%% of want, crop %.1f%%, fed %.3f, fat %.1f d, born %.1f, hunger %.2f, died %.1f".format(label, years,
            100 * got / v(Tally.Bands.ASKED).coerceAtLeast(1.0), 100 * v(Tally.Bands.CROP) / got.coerceAtLeast(1.0),
            v(Tally.Bands.FED_LEAN) / 100 / pw.coerceAtLeast(1.0), v(Tally.Bands.FAT) / 10 / v(Tally.Bands.BAND_WEEKS).coerceAtLeast(1.0),
            1000 * v(Tally.Bands.BORN) / years, 1000 * v(Tally.Bands.HUNGER_DIED) / years, 1000 * v(Tally.Bands.DIED) / years) +
            // (The hands' days left once the food was got: by the kind of country only.)
            (if (v(Tally.Bands.HAND_TENTHS) > 0.0) ", spare after food %.0f%%".format(100 * v(Tally.Bands.SPARE_TENTHS) / v(Tally.Bands.HAND_TENTHS)) else "")
    }
    val cs = lastYear.keys.mapNotNull { Tally.bandsCountry(it, Tally.Bands.BAND_WEEKS) }.distinct().sortedBy { it.label }
    println("     lean year by country (people-years: food got of want, crop share of it, fed, fat at the week's end, births, hunger and all deaths per 1000 a year): " +
        cs.joinToString("; ") { c -> row(c.label) { (lastYear[Tally.bandsIn(c, it)] ?: 0).toDouble() } })
    println("     lean year by way of life (the same): " + inflation.ecology.Livelihood.entries.joinToString("; ") { l ->
        row(l.name.lowercase()) { (lastYear[Tally.bandsLivelihood(l, it)] ?: 0).toDouble() } })
}

/**
 * The homes each living band knows of ([inflation.ecology.Band.homes]): how many (mean, tenth, median, ninetieth
 * percentile, most), against the bands alive; the share of them whose band is no longer alive; and how far they lie
 * from the knower (median km, and the share beyond 100 and 300 km). Olli 2026-11-12: "each band knows 1100 homes?"
 */
fun Census.printKnownHomes() {
    val alive = groups.groups.filter { it.alive }.mapNotNull { g -> g.band?.let { g to it } }
    val ids = alive.mapTo(HashSet()) { it.first.id }
    val counts = alive.map { it.second.homes.size }.sorted()
    if (counts.isEmpty()) return
    fun q(f: Double) = counts[((counts.size - 1) * f).toInt()]
    var all = 0L; var dead = 0L; var far100 = 0L; var far300 = 0L; val km = ArrayList<Float>()
    for ((g, b) in alive) { val here = hw.placeHex[g.place]
        for ((id, k) in b.homes) { val h = k.hex; all++; if (id !in ids) dead++
            val d = hex.crowFliesKm(here, h).toFloat(); if (d > 100f) far100++; if (d > 300f) far300++; if (km.size < 2_000_000) km += d } }
    km.sort()
    println("known homes per band (bands alive %d): mean %.0f, p10 %d, median %d, p90 %d, most %d; of bands no longer alive %.0f%%; km from the knower median %.0f, beyond 100 km %.0f%%, beyond 300 km %.0f%%".format(
        alive.size, counts.average(), q(0.1), q(0.5), q(0.9), counts.last(), 100.0 * dead / all.coerceAtLeast(1),
        if (km.isEmpty()) 0f else km[km.size / 2], 100.0 * far100 / all.coerceAtLeast(1), 100.0 * far300 / all.coerceAtLeast(1)))
    // (How sure: the km a home may be off as held ([inflation.ecology.KnownHome.off]) and how far off it truly is, of homes whose
    // band is alive and housed; how lately seen, years; and how far the housed bands are talked of ([inflation.ecology.Bands.fameOf]).)
    val houseOf = groups.bands.houseOf
    var offHeld = 0.0; var offTrue = 0.0; var nTrue = 0L; var age = 0.0; var nAge = 0L
    val day = sim.weather.date.absoluteDay
    for ((_, b) in alive) for ((id, k) in b.homes) {
        val h = k.hex
        offHeld += if (k.off.isNaN()) 0f else k.off
        houseOf[id]?.let { t -> offTrue += hex.crowFliesKm(h, t); nTrue++ }
        k.seen.takeIf { it != inflation.ecology.KnownHome.UNSEEN }?.let { age += (day - it).toDouble() / inflation.world.Date.DAYS_PER_YEAR; nAge++ }
    }
    val fame = groups.bands.fameOf.values.sorted()
    fun f(x: Double) = if (fame.isEmpty()) 0f else fame[((fame.size - 1) * x).toInt()]
    println("     known homes: may be off %.1f km as held, %.1f km off in truth (homes of housed bands); last seen %.1f years before; fame of %d housed bands median %.2f, p90 %.2f, most %.2f, %.0f%% at 1 or more (told of twice as far)".format(
        offHeld / all.coerceAtLeast(1), offTrue / nTrue.coerceAtLeast(1), age / nAge.coerceAtLeast(1), fame.size, f(0.5), f(0.9), f(1.0),
        100.0 * fame.count { it >= 1f } / fame.size.coerceAtLeast(1)))
    val why = groups.bands.famedFor
    println("     housed bands famed for (% of them): " + inflation.ecology.FAMED_FOR.withIndex().joinToString(", ") { (i, w) ->
        "%s %.0f%%".format(w, 100.0 * (why.getOrNull(i) ?: 0) / fame.size.coerceAtLeast(1)) })
    // (And how near the homes known lie: the share within 50 km.)
    println("     known homes within 50 km of the knower: %.0f%%".format(100.0 * km.count { it <= 50f } / km.size.coerceAtLeast(1)))
}

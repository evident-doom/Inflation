package inflation.ecology

import inflation.ecology.trace.*
import inflation.Par
import inflation.Part
import inflation.world.Phase
import inflation.world.Hex
import inflation.world.HexArray
import inflation.world.HexList
import inflation.world.hexArray
import inflation.world.toHexArray
import inflation.world.Place
import inflation.world.get
import inflation.world.set

import inflation.gaussianF
import inflation.KindStock
import inflation.StockName
import inflation.ecology.HexSmallLife.DeadPool
import inflation.Books
import inflation.Stocks
import inflation.Kg
import inflation.KgM2
import inflation.Tuning
import inflation.store.MovedInto
import inflation.wrapMonth
import inflation.saturate
import inflation.monthsFrom
import kotlin.math.roundToLong

import inflation.world.Date
import inflation.world.HexLand
import inflation.world.HexMap
import inflation.world.HexWorld
import inflation.world.Weather
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.min
import kotlin.random.Random
import inflation.ecology.HexFeatures as Feature
import inflation.world.Biome
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How each group chooses where to go this week ([plan]): the places it can reach for the effort it will spend
 * ([searchReach]), what it knows and expects of each ([PlaceTerms], [fillFeatures]), the hand-written score ([scorePlace])
 * or its kind's learned policy, and the deaths a place would cost ([deathsAt]). It keeps what the choosing reads across
 * the week's groups: each place's worth to each kind, what a group may expect where it has not looked, the strongest
 * hunter in each place, and the searches groups of a kind share. What it asks of the groups and their world goes
 * through [gs].
 */
internal class GroupPlanner(internal val gs: HexGroups) {

    /** A week's plan: the [place] a group heads for and the hexes of its [path] there. */
    class Plan(val place: Place, val path: HexArray) { operator fun component1() = place; operator fun component2() = path }

    /**
     * Where [g] goes this week: the reachable place it likes best, and the hexes it passes on the way.
     * Reach is a few hexes when content; a forced march when hungry, cold, or heading for its season's
     * place. Hunters keep to their ground unless starving.
     */
    @Part("choosing: plan one group")
    internal fun plan(g: HexGroup, weather: Weather, date: Date, predatorKg: FloatArray): Plan {
        // (For the census: the least peril among the places it weighs, [HexGroup.safestPeril]; unknown until it weighs any.)
        g.safestPeril = Float.NaN
        g.footprint = null
        return planInner(g, weather, date, predatorKg)
    }

    /**
     * The step of a band that holds its home hex ([staysHome]) and that no network drives: it weighs nothing and camps on its
     * hex's low ground (its only ground where the hex is not split), never leaving the hex. When to camp on the high ground
     * by the hand-written rules (the summer's pasture, the winter's cold) is left for later (docs/design/band-movement-removal.md).
     * A band whose ways a network sets goes through [plan] instead, held to its own hex, and camps on the same low ground: the
     * planner gives its ways' network its camp's terms ([HexPolicy.planned]) and the training its weeks and draws to learn from
     * (2026-11-08: through here, no band's weeks or ways were recorded). Until people's net major 11 a people's network chose
     * there between the hex's low and high ground.
     */
    internal fun stayPlan(g: HexGroup): Plan {
        val h = gs.hw.placeHex[g.place]
        g.safestPeril = Float.NaN; g.drawn = false; g.weighed = false; g.plan = null; g.band?.planLoads = Float.NaN
        planCounts.incrementAndGet(g.species.index * 3)
        return Plan(gs.hw.firstPlaceIn(h), hexArray(1) { h })
    }

    private fun planInner(g: HexGroup, weather: Weather, date: Date, predatorKg: FloatArray): Plan {
        val buf = scratch.get()
        val c = lookAround(g, weather, date, predatorKg, buf)
        val policy = gs.policyFor(g)
        // (moveTrace: a band choosing by the hand-written score books what moved it, [bookMove].)
        val traced = gs.diagnostics.moveTrace && g.band != null && policy == null
        if (traced) buf.stayParts.fill(0f)
        // planDiag=kind: once a month, one group's reasons, for the place it chose and the best-placed step toward its season's place.
        val diag = c.goal >= 0 && date.dayOfMonth <= gs.days && PLAN_REASONS.wants(g.id.toLong(), of = g.species.name)
        val seen = if (g.id == gs.watched || diag) ArrayList<Pair<Int, Float>>() else null
        buf.candPlaces.clear(); buf.laterPlace.clear(); buf.explPlaces.clear()
        // (A band leaving its camp's hex caches or leaves what it cannot carry: the lives that costs it through the year ahead
        // count with each place it would move camp to, [Band.leavingDying]. Nor does a band warned of a deadly peril at its camp
        // weigh what leaving costs: facing sure death it drops everything (Olli 2026-11-07, stacked minds); parts689: 5 of the
        // 33 bands killed with free ground in reach stayed for it.)
        val campHex = g.band?.campPlace?.takeIf { !it.none }?.let { gs.hw.placeHex[it] } ?: Hex.NONE
        val w = Choosing(c, policy, traced, seen, capture = gs.control != null && g.id == gs.watched, campHex, leavingCost(g.band, campHex, c.here))
        weighReached(w)
        weighLater(w)
        return settle(w, diag)
    }

    /**
     * Whether [g]'s band is owed a move this week from its camp in [here] in [month]: its appointment falls this month or next
     * and it is not there, it is set on a raid, or it leaves a camp after a death ([Band.unluckyHex]). Such a band is restless;
     * a [Mind.PLANS] band moves for it ([plannedMove]).
     */
    private fun owed(g: HexGroup, here: Hex, month: Int) = g.band?.let { b -> b.appointment.let { ap -> ap != null && ap.hex != here && monthsFrom(month, ap.month) <= 1 } ||
        b.unluckyHex == here || b.raid != null } ?: false

    /**
     * What [g] knows as it plans its week ([PlanContext]): how far it will go and why, the hexes in its reach by least effort
     * ([searchReach]) and the way out of a peril at its camp ([searchWayOut]), its season's place, the homes it keeps off, and
     * for a band the rarer materials it lacks and where it remembers them.
     */
    private fun lookAround(g: HexGroup, weather: Weather, date: Date, predatorKg: FloatArray, buf: Scratch): PlanContext {
        val s = g.species
        val here = gs.hw.placeHex[g.place]
        // What it sees of the others: in its own hex and the six around, which its week's ranging covers.
        // Beyond, it goes by what it expects (see [expect]).
        val sensed = hexArray(7) { if (it == 0) here else gs.hex.neighbour(here, it - 1) }
        // How far it will shift its ground this week. Most of a week's walking is within its range
        // (grazing, patrolling); the net shift is a couple of days' going when content, more on a trek
        // when hungry, cold or snowed in.
        val thirsty = g.dry > 0.5f * s.daysWithoutWater
        // The place a band remembers doing best at this time of year: while it is far off, the band is on its way.
        val month = wrapMonth(date.month + if (date.dayOfMonth > Date.DAYS_PER_MONTH / 2) 1 else 0)
        val goal = g.band?.seasonPlace?.get(month) ?: -1
        val goalQ = g.band?.seasonQ?.get(month) ?: 0f
        // Far out of its country, it treks.
        val astray = gs.bearings.strength(gs.kindSlot[s.index], here) > ASTRAY
        // (A band whose appointment falls this month or next, and is not there, sets off: it is restless.)
        val dueSoon = owed(g, here, month)
        // (And any group that foresees a deadly peril where it is flees as far as it can: [Peril]. Facing sure death, anything
        // living grasps the slightest chance (Olli 2026-11-05); stormwhy679: 85% of the band-weeks warned of a storm at camp had
        // no place free of it within a content week's reach.)
        val restless = gs.restless(g, weather, thirsty, astray, dueSoon) || gs.perilAhead(here) > 0f
        // (A band goes at the pace of its slowest: the old, the sick and the lamed hold it back.)
        val weak = slowShare(g, gs.tuning.weakSlow)
        // (A step of several ticks reaches as far as their shifts would ([Tuning.stepReach]).)
        val reach = (if (restless) s.maxDailyTravelKm else s.dailyTravelKm) * SHIFT_DAYS * gs.stepShift * (1f - WEAK_SLOW * weak) *
            (if (s.human) 1f / (1f + COVER_GOING * gs.land.plants.cover(g.place)) else 1f)
        val kind = gs.kindSlot[s.index]
        // Least effort to each hex within reach.
        // (A band that holds its home hex searches no other hex: it weighs its own low and high ground only, [staysHome]. Its
        // reach stays what it would be, for the terms that are reckoned against it: at 0 they came out 0/0.)
        // (A starving band that foresees its deaths searches its week's reach for a new home ([flees]).)
        searchReach(g, here, if (gs.staysHome(g) && !gs.flees(g)) 0f else reach, weather, buf)
        // (Warned of a peril at its camp: which way is out, beyond its week's reach too, [searchWayOut].)
        buf.wayOut = null
        if (gs.perilAhead(here) > 0f) searchWayOut(g, here, reach, weather, buf)
        val season = 2 * Math.PI * (date.dayOfYear - Date.START_DAY) / Date.DAYS_PER_YEAR
        val goalHex = if (goal >= 0) gs.hw.placeHex[goal] else Hex.NONE
        // (How far off by the going, near it: [goalKm].)
        val fromHere = if (goal >= 0) gs.goalKm(g, goalHex, here, weather) else 0.0
        val keepOff = g.band?.let { keepOffHexes(it) }
        // A band: how far it lacks each of the rarer materials, and the remembered place with the most of what it lacks.
        val lacked = g.band?.let { b -> FloatArray(PlaceMemory.RARE.size) { k -> gs.lacking(g, b, PlaceMemory.RARE[k]) } }
        var lackedHex = Hex.NONE; var lackedQ = 0f
        if (lacked != null) { val mem = g.memory
            for (i in 0 until PlaceMemory.MEMORY_SLOTS) if (!mem.hex[i].none) for (k in lacked.indices) {
                val q = lacked[k] * mem.foundAt(i, k)
                if (q > lackedQ) { lackedQ = q; lackedHex = mem.hex[i] }
            } }
        return PlanContext(g, kind, here, sensed, month, goal, goalQ, fromHere, reach, thirsty, restless, season, keepOff,
            weather, date, goalHex, predatorKg, buf, lacked, lackedHex, lackedQ, if (!lackedHex.none) gs.goalKm(g, lackedHex, here, weather) else 0.0)
    }

    /**
     * The hexes band [b] keeps off this week, sorted: the known homes of bands it is not close to ([Regard.closeOf]), and the
     * place raiders drove it from, while it fears them ([Band.keptFrom]).
     */
    private fun keepOffHexes(b: Band): HexArray {
        // (A band knows of a thousand homes and is close to a few dozen bands: the close ones' ids are sorted once and
        // searched, not looked up in its ties a home at a time. Close as [Regard.closeOf] has it: not max(0, tie) <= 0.)
        val close = IntArray(b.ties.size); var nClose = 0
        for ((id, t) in b.ties) if (!(max(0f, t) <= 0f)) close[nClose++] = id
        close.sort(0, nClose)
        // (The homes' hexes are worked out again only when its homes or the bands it is close to have changed.)
        val cached = b.keepOffHomes
        val homes = if (cached != null && b.keepOffVersion == b.homesVersion && b.keepOffClose.size == nClose &&
            java.util.Arrays.equals(b.keepOffClose, 0, nClose, close, 0, nClose)) cached else {
            val off = HexList(8)
            for ((id, home) in b.homes) if (java.util.Arrays.binarySearch(close, 0, nClose, id) < 0) off.add(home.hex)
            off.toHexArray().also { it.sort(); b.keepOffHomes = it; b.keepOffVersion = b.homesVersion; b.keepOffClose = close.copyOf(nClose) }
        }
        return if (b.keptFrom(b.drivenFrom)) { val off = HexList(homes.size + 1); for (h in homes) off.add(h); off.add(b.drivenFrom); off.toHexArray().also { it.sort() } }
        else homes
    }

    /**
     * The place [w]'s group goes, from its weighing: the network's choice, else the best by the hand-written score, then a
     * band's draw by its will to explore, a band holding its home hex on its low ground, or the control window's choice; with
     * the census's counts, a band's camp terms for its ways, and the traces. [diag]: planDiag prints its reasons.
     */
    private fun settle(w: Choosing, diag: Boolean): Plan {
        val c = w.c; val g = c.g; val s = g.species; val here = c.here; val buf = c.buf; val policy = w.policy
        val candPlaces = buf.candPlaces; val candFeats = buf.candFeats
        var best = w.best
        g.drawn = false; g.weighed = true
        if (policy != null && candPlaces.size > 0) {
            val nc = candPlaces.size
            best = Place(candPlaces[policy.choose(g, Array(nc) { candFeats[it] }, buf.candScores.copyOf(nc), gs.policyRandom(g.id, c.date.absoluteDay))])
        }
        // (A choice the policy drew by chance to learn from stands; every other band draws by its will to explore, in training worlds as outside them.)
        val chosen = best
        if (w.traced) bookMove(chosen != g.place, buf)
        g.band?.planLoads = Float.NaN
        if (w.explores && !g.drawn) best = if (g.band?.mind?.gate == MoveGate.RECKONED) planned(g, policy, buf, best, owed(g, here, c.month), here, c.date)
            else if (g.weighed) explored(g, policy, buf, best, c.date) else best
        // (A band that holds its home hex camps on its low ground by the hand-written rule, as one with no network does ([stayPlan]):
        // since people's net major 11 no network chooses its camp; the planner ran, held to the hex, for its camp's terms, which its
        // ways read (below). docs/design/band-movement-removal.md, Phase 6.)
        if (gs.staysHome(g)) best = gs.hw.firstPlaceIn(here)
        // (A starving band that foresees its deaths moves its home where it foresees itself best fed, less those it foresees
        // dying there, if that is clearly better than at home ([flees], [FLEE_GAIN]): a hand-written rule, as budding is.)
        if (gs.staysHome(g) && gs.flees(g)) best = fledTo(g, buf, here, best)
        // (For the census: whether the band would have moved by its best choice, and whether it moved by its draw.)
        if (g.band != null) {
            val k = s.index * 4
            exploreCounts.incrementAndGet(k)
            if (chosen != g.place) exploreCounts.incrementAndGet(k + 1)
            if (best != g.place) exploreCounts.incrementAndGet(k + 2)
            if (best != g.place && chosen == g.place) exploreCounts.incrementAndGet(k + 3)
        }
        // The hexes passed on the way to [p], by the cheapest chain.
        fun pathTo(p: Int): HexArray {
            val chain = ArrayList<Hex>(); var h = gs.hw.placeHex[p]
            while (true) { chain += h; if (h == here) break; h = buf.via[h].takeIf { !it.none } ?: break }
            chain.reverse(); return chain.toHexArray()
        }
        if (w.capture) best = Place(gs.askControl(g, c.weather, c.date, policy, buf.candPlaces, buf.candFeats, buf.candScores, best.i,
            c.restless, c.reach, c.goal) { pathTo(it) })
        // (For the census: what it foresaw of the week's deaths where it goes and where it might have gone, [recordWarning].)
        if (w.explores && gs.stats.bandSplits) g.band?.let { gs.recordWarning(g, it, buf, best) }
        // (A band's ways read its camp's terms, the place features of the place it goes to: see [HexGroup.plan].)
        if (g.band != null) {
            var k = -1
            if (policy != null) for (i in 0 until candPlaces.size) if (candPlaces[i] == best.i) { k = i; break }
            g.plan = if (k >= 0) policy?.planned(g, candFeats[k]) else null
        }
        val seen = w.seen
        if (seen != null && g.id == gs.watched) logWatched(c, seen, best, policy != null)
        if (diag && seen != null) printPlanDiag(c, seen, best)
        gs.groupWatch?.chose(this, c, best, policy != null)
        planCounts.incrementAndGet(s.index * 3 + (if (!g.weighed) 0 else if (best == g.place) 1 else 2))
        return Plan(best, pathTo(best.i))
    }

    /** Where starving band [g] at [here] moves its home ([flees]): the place weighed best fed less its dying, if clearly better than [home]'s best. */
    private fun fledTo(g: HexGroup, buf: Scratch, here: Hex, home: Place): Place {
        var homeFed = Float.NEGATIVE_INFINITY; var best = -1; var bestWorth = Float.NEGATIVE_INFINITY
        for (k in 0 until buf.explPlaces.size) {
            val p = buf.explPlaces[k]; val worth = buf.explFed[k] - buf.explDying[k]
            if (worth.isNaN()) continue
            if (gs.hw.placeHex[p] == here) { if (worth > homeFed) homeFed = worth }
            else if (worth > bestWorth) { bestWorth = worth; best = p }
        }
        return if (best >= 0 && bestWorth >= (if (homeFed.isFinite()) homeFed else 0f) + FLEE_GAIN) Place(best) else home
    }

    /** How many places' hand-written scores have come out not a number this run (see [tellNotANumber]). */
    @Transient internal val notANumber = java.util.concurrent.atomic.AtomicInteger()

    /**
     * What a group weighing its places this week brings to each of them: worked out once in [lookAround], read by
     * [scorePlace], [fillFeatures], [deathsAt] and the diagnostics. [buf] is the thread's scratch: the reach search's
     * hexes and the place being weighed ([at]).
     */
    internal class PlanContext(val g: HexGroup, val kind: Int, val here: Hex, val sensed: HexArray, val month: Int, val goal: Int, val goalQ: Float,
        val fromHere: Double, val reach: Float, val thirsty: Boolean, val restless: Boolean,
        /** The time of year as an angle, 0 at the year's start ([Date.START_DAY]). */
        val season: Double, val keepOff: HexArray?,
        val weather: Weather, val date: Date,
        /** The hex of its season's place ([goal]), else [Hex.NONE]. */
        val goalHex: Hex, val predatorKg: FloatArray, val buf: Scratch,
        /** For a band, how far it lacks each rarer material ([PlaceMemory.RARE]); the remembered hex with the most of what it lacks, how much, and how far off (km). */
        val lacked: FloatArray?, val lackedHex: Hex, val lackedQ: Float, val lackedFrom: Double) {
        /** Reused for each place it weighs: see [deathsAt]. */
        val odds = Odds()
        /** The place being weighed, as it knows it. */
        val at get() = buf.at
    }

    /**
     * What a group knows of the place it is weighing ([PlanContext.at]), filled in by [weighReached] hex by hex and place by
     * place: the going there ([d], km), how far it would then be from its goal ([toGoal], km), the kind's
     * sense of better country that way ([pull]), the game it knows of ([prey]), its own kind's crowding ([crowded]),
     * the hunters about ([hunters], kg per km²) and how fed it foresees it would be ([fed]).
     */
    internal class PlaceLook {
        var d = 0f; var toGoal = 0.0; var pull = 0f
        var prey = 0f; var crowded = 0f; var hunters = 0f; var fed = 0f
        /** The share of it that would die going there and in the week there: [deathsAt], the crossings and the perils foreseen ([perilDeaths]), not the leaving. */
        var dying = 0f
    }

    /** The odds of the hazards at a place, summed ([deathsAt]). */
    internal class Odds : HazardSink {
        var adult = 0f; var young = 0f
        override fun add(cause: DeathCause, adult: Float, young: Float) { this.adult += adult; this.young += young }
    }

    /** The week's start: the strongest party in each place. */
    internal fun takeStock() {
        // The strongest hunting party in each place, and its kind: weaker hunters keep out of its way.
        topStrength.fill(0f); topKind.fill(-1)
        for (g in gs.groups) if (g.alive) {
            val st = gs.strength(g)
            if (st > topStrength[g.place]) { topStrength[g.place] = st; topKind[g.place] = g.species.index }
        }
        // (The resident beasts of prey hold the ground too, as a stand-in band of them does at the meetings ([ResidentParties]):
        // a hex with a band's worth of a kind is held by one of its bands, so that weaker bands and beasts keep out of its way
        // (every kind that holds ground since 2026-12-05; before, wolves and lions alone).)
        val f = gs.fauna
        for (s in Catalogue.residentRivals) {
            val k = f.slot(s); if (k.none) continue
            val st = residentStrength(s)
            for (h in gs.hex.all) {
                var heads = 0f
                for (q in gs.hw.placesOf(h)) heads += (f.adults[k][q] + f.young[k][q]) * gs.land.areaKm2[q]
                if (heads < ResidentParties.MIN_BANDS * s.groupSize) continue
                for (q in gs.hw.placesOf(h)) if (st > topStrength[q]) { topStrength[q] = st; topKind[q] = s.index }
            }
        }
        // (The residents' rivals keep out of its way too, next week as they move: [HexFauna.strongest].)
        topStrength.copyInto(gs.fauna.strongest)
    }

    /** Before the groups choose: each place's worth to each kind this week ([valuePlaces]); last week's searches and efforts let go. */
    @Part("choosing: valuing places for hunters")
    internal fun beginChoosing(predatorKg: FloatArray, month: Int, weather: Weather) {
        valuePlaces(predatorKg, month)
        reachCache.clear(); stepEffort.clear()
        // (Each band's going by water for the step, read once here, so every search in it sees the same: [Band.craft].)
        for (g in gs.groups) if (g.alive) g.band?.let { it.craft = craftLevel(it) }
        // (The week's crossing efforts are worked out here, once for each way of going and height band the groups have, not by
        // whichever group asks first: that one held the others up while it worked, and they stood waiting in the planning.)
        val done = HashSet<Int>()
        for (g in gs.groups) if (g.alive) {
            val travel = Catalogue.travel(g.species).ordinal; val height = gs.hw.placeHeight[g.place]
            if (done.add(travel * 64 + height.ordinal)) stepEffort(travel, height, weather)
        }
    }

    private fun valuePlaces(predatorKg: FloatArray, month: Int) {
        for (a in gs.headsHere) a.fill(0)
        // (A kind not among the planner's, such as people when t.people is off but a save holds bands, has no slot.)
        for (g in gs.groups) if (g.alive) { val k = gs.kindSlot[g.species.index]; if (k >= 0) gs.headsHere[k][g.place] += g.size }
        // (What may be expected changes slowly: it is reckoned once a month.)
        if (month != expectMonth) { expect(predatorKg); expectMonth = month }
        Par.forEach("choosing: value places", gs.n) { p -> for ((k, s) in gs.kinds.withIndex()) placeValue[k][p] = gs.bandPlaceValue(s, Place(p)) }
    }

    /**
     * What a group may expect of the others where it has not looked: each kind as thick as it usually is
     * on ground that suits it, by how well a place suits it; hunters as thick as they usually are.
     */
    private fun expect(predatorKg: FloatArray) {
        var land2 = 0.0; var kg = 0.0
        for (p in 0 until gs.n) { land2 += gs.land.areaKm2[p]; kg += predatorKg[p] }
        val huntersNow = (kg / land2.coerceAtLeast(1.0)).toFloat()
        usualHuntersKm2 = if (usualHuntersKm2 <= 0f) huntersNow else usualHuntersKm2 + (huntersNow - usualHuntersKm2) / USUAL_MONTHS
        for (k in gs.kinds.indices) {
            val e = expectHeads[k]
            Par.forEach("choosing: area", gs.n) { p -> e[p] = gs.land.areaKm2[p] }
            val suitArea = e.sumOf { it.toDouble() }
            var heads = 0L; for (p in 0 until gs.n) heads += gs.headsHere[k][p]
            val now = (heads / suitArea.coerceAtLeast(1.0)).toFloat()
            usualDensity[k] = if (usualDensity[k] <= 0f) now else usualDensity[k] + (now - usualDensity[k]) / USUAL_MONTHS
            val d = usualDensity[k]
            Par.forEach("choosing: expected shares", gs.n) { p -> e[p] *= d }
        }
    }

    /** Per thread: least effort to each hex, the hex it was reached from, the hexes reached, the queue. */
    internal class Scratch(size: Int) {
        val dist = FloatArray(size) { Float.MAX_VALUE }; val via = HexArray(size)
        val reached = HexList()
        /** The candidates weighed for a policy: places, their features (arrays reused from week to week), hand-written scores. */
        val candPlaces = IntList(); val candFeats = ArrayList<FloatArray>(); var candScores = FloatArray(64)
        /** For a band, every place weighed ([exploreChoice]): the place, its whole hand-written score, and the survival steps it would cost. */
        /**
         * For a group warned of a peril at its camp: the least effort (km of going) from each hex it can reach this week to
         * the nearest ground free of every peril, found out to [WAY_OUT_WEEKS] weeks of its reach ([searchWayOut]); null
         * when its camp is in no peril, or no free ground lies that near. [wayOutReach]: its reach this week; [wayOutAhead]: the
         * peril at its camp ([HexGroups.perilAhead]).
         */
        var wayOut: HashMap<Int, Float>? = null; var wayOutReach = 0f; var wayOutAhead = 0f
        val explPlaces = IntList(); var explScores = FloatArray(64); var explDeaths = FloatArray(64)
        /** And for the census ([recordWarning]): the share of it it foresaw dead there this week ([deathsAt]), and how fed. */
        var explDying = FloatArray(64); var explFed = FloatArray(64)
        /** moveTrace: the parts of the place being weighed, of the best so far and of staying ([MoveTerm]). */
        val moveParts = FloatArray(MoveTerm.entries.size); val bestParts = FloatArray(MoveTerm.entries.size); val stayParts = FloatArray(MoveTerm.entries.size)
        fun explore(p: Place, score: Float, deaths: Float, dying: Float, fed: Float) {
            val k = explPlaces.size
            if (k == explScores.size) { explScores = explScores.copyOf(2 * k); explDeaths = explDeaths.copyOf(2 * k)
                explDying = explDying.copyOf(2 * k); explFed = explFed.copyOf(2 * k) }
            explPlaces += p.i; explScores[k] = score; explDeaths[k] = deaths; explDying[k] = dying; explFed[k] = fed
        }
        /** The place being weighed: what the hand-written score and the features both read of it. */
        val terms = PlaceTerms()
        val at = PlaceLook()
        /**
         * The places weighed by the hand-written score whose deaths are left till after ([weighLater]): each place, its
         * hex, the going there, the game and crowding it knows of there, and its score without its deaths (and with
         * its noise and temper).
         */
        val laterPlace = IntList(); var laterD = FloatArray(64); var laterPrey = FloatArray(64); var laterFed = FloatArray(64)
        var laterScore = FloatArray(64); var laterBeside = FloatArray(64); var laterUpper = FloatArray(64)
        fun later(p: Place, d: Float, prey: Float, fed: Float, score: Float, beside: Float) {
            val k = laterPlace.size
            if (k == laterD.size) { val m = 2 * k; laterD = laterD.copyOf(m); laterPrey = laterPrey.copyOf(m); laterFed = laterFed.copyOf(m)
                laterScore = laterScore.copyOf(m); laterBeside = laterBeside.copyOf(m); laterUpper = laterUpper.copyOf(m) }
            laterPlace += p.i; laterD[k] = d; laterPrey[k] = prey; laterFed[k] = fed; laterScore[k] = score; laterBeside[k] = beside; laterUpper[k] = score + beside
        }
    }

    /**
     * The raw quantities of a place that the hand-written score ([scorePlace]) and a learned policy's features
     * ([fillFeatures]) both weigh, worked out once for each place weighed; each scales them its own way.
     */
    internal class PlaceTerms {
        /** The cold or heat felt there now ([discomfort]), and what the place drains from the group ([drain]). */
        var discomfort = 0f; var drain = 0f
        /** The cold or heat coming there, in degrees beyond the kind's comfort (unscaled). */
        var aheadC = 0f
        /** How far drinking water lies, km (for people, including what they can dig for). */
        var waterKm = 0f
        /** How well the place's country suits the kind, as a log. */
    }

    /** A growable list of ints, in the order added. */
    internal class IntList {
        var items = IntArray(64); var size = 0
        operator fun plusAssign(v: Int) { if (size == items.size) items = items.copyOf(2 * size); items[size++] = v }
        operator fun get(i: Int) = items[i]
        fun clear() { size = 0 }
        fun toIntArray() = items.copyOf(size)
    }

    private val scratch = ThreadLocal.withInitial { Scratch(gs.hex.size) }

    /** This step's searches of the ground ([reachOf]), by kind, height band and hex: let go when the groups next choose. */
    @Transient internal val reachCache = ConcurrentHashMap<Long, Reach>()

    /**
     * This week's effort of each crossing (hex × 6 + direction) for a kind's way of going and the height
     * band it walks in: the crossing's own effort, harder through lying snow, easier along a worn path.
     * The same for every group of those, so worked out once a week for each (see [planInner]); +∞ where
     * there is no way across.
     */
    @Transient internal val stepEffort = ConcurrentHashMap<Int, FloatArray>()


    /**
     * What each place offers each kind this week, worked out once for all its groups: the game it can
     * catch there, and for bands the plant food and the camp too ([placeValue]).
     */
    internal val placeValue by lazy { Array(gs.kinds.size) { FloatArray(gs.n) } }

    /** Heads of each kind a place may be expected to hold, by how well it suits the kind: what a group goes by where it has not looked. */
    internal val expectHeads by lazy { Array(gs.kinds.size) { FloatArray(gs.n) } }

    /** The month [expectHeads] was reckoned for. */
    private var expectMonth = -1

    /** Each kind's heads per km² of ground that suits it fully, as it usually is (kept over about a year). */
    val usualDensity = FloatArray(gs.kinds.size)

    /** Hunters' weight per km² of land, kg, as it usually is (kept over about a year). */
    var usualHuntersKm2 = 0f

    /** Strongest hunting party in each place last week, and its kind's index (-1 for none). */
    internal val topStrength = FloatArray(gs.n)

    internal val topKind = IntArray(gs.n) { -1 }

    /** Choices made in planning, by kind: stayed without weighing ([HexGroup.weighed]), weighed and stayed, weighed and moved. */
    val planCounts = AtomicIntegerArray(64 * 3)
    /**
     * Bands' weeks by kind, for the census: weeks weighed, those its best choice (the hand-written score's or its network's)
     * would have moved it, those it moved, and those it moved only by its will to explore's draw ([explored]), the best
     * staying put. Not saved: the census's, cleared as it prints.
     */
    @Transient val exploreCounts = AtomicIntegerArray(64 * 4)

    /**
     * moveTrace: bands' weeks weighed by the hand-written score ([MOVE_TRACE_WEEKS]), those it moved them ([MOVE_TRACE_MOVES]), and on its
     * moves, each part of the score of the place it chose less staying's, summed, 1/10000 ([MOVE_TRACE_SUMS]), and the moves each
     * part did the most for ([MOVE_TRACE_LEADS]). Not saved: the census's, cleared as it prints.
     */
    @Transient val moveCounts = java.util.concurrent.atomic.AtomicLongArray(2 + 2 * MoveTerm.entries.size)

    /**
     * planTrace: planning bands' weeks by why they went or stayed ([Reckoned]), the weeks they judged a case for leaving
     * ([RECKON_JUDGED]), and its parts summed, 1/10000 of a week ([RECKON_SUMS], [ReckonTerm]). Not saved: the census's, cleared as it prints.
     */
    @Transient val reckonCounts = java.util.concurrent.atomic.AtomicLongArray(Reckoned.entries.size + 1 + ReckonTerm.entries.size)

}

/**
 * The parts of the hand-written score of a place ([GroupPlanner.scorePlace]), as moveTrace books them: its food, the cold
 * and drain there, what is coming (and its own kind of country), water and snow, the walk, the days a camp's move takes,
 * the season's round or place, the bearing, staying put (and the camp's cost), the band's other pulls (and the hungry
 * leaving ground), the deaths there in survival steps, and the noise and temper beside.
 */
enum class MoveTerm(val label: String) {
    FOOD("food"), COLD("cold and drain"), FORECAST("coming weather"), WATER("water and snow"), WALK("walk"), MOVE_DAYS("move days"),
    SEASON("season's place"), BEARING("bearing"), STAY("staying"), BAND("band pulls"), DEATHS("deaths"), BESIDE("noise and temper")
}
internal const val MOVE_TRACE_WEEKS = 0
internal const val MOVE_TRACE_MOVES = 1
internal const val MOVE_TRACE_SUMS = 2
internal val MOVE_TRACE_LEADS = MOVE_TRACE_SUMS + MoveTerm.entries.size

/**
 * What each place input of the movement nets reads as 1 (a scale, not a limit: the input is the amount over it). Changing
 * one changes what trained nets see, so it is a net version change ([inflation.learning.NetVersion]).
 */
internal object InputScale {
    const val USUAL_C = 20f
    const val AHEAD_C = 10f
    const val ANCESTOR_DEAD = 10f
    const val OWN_SIZE_LN = 2f
    /** The deaths foreseen at a place, ln(1 + survival steps), against this: about 1 for a band of 30 that would all die ([HexFeatures.DEATHS_FORESEEN]). */
    const val DEATH_STEPS_LN = 5f
    const val SICKNESS_PER_DEATH = 10f
    const val TREES_FULL = 10f
    const val SHRUBS_FULL = 2f
    const val GRASS_FULL = 0.5f
    const val DUNG_PER = 1e4f
    const val GRAZING_FULL = 1000f
}

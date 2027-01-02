package inflation.ecology

import inflation.ecology.trace.*
import inflation.Part
import inflation.EnumFloats
import inflation.enumFloats
import inflation.world.Hex
import inflation.world.Place
import inflation.world.get
import inflation.world.set
import inflation.ecology.HexSmallLife.DeadPool
import inflation.Kg
import inflation.KgM2
import inflation.min
import inflation.world.Date
import kotlin.math.max
import kotlin.math.min
import inflation.world.Weather
import kotlin.math.sqrt

// Bands' camps: moving camp at the pace of the slowest, what they carry and cache, and the fouling of a camp kept long.

/**
 * How much more ground a reaper covers with a sickle than by hand ([CUT_M2_PER_HOUR]): hafted sickles of shell or wood cut
 * 0.32-0.63 m² a minute with carrying the stems, some 20-38 m² an hour, and 400 m² of wheat took 15 hours (Häg 2024, EXARC
 * 2024/4; Mazzucco et al. 2022 as cited there), some 25 against 8 by hand: 2. (It was 0.3 on all the days of seed, unsourced.)
 * Baskets: [BASKET_GAIN]. (Grinding stones make more of seed, at a cost in days: [GRIND_DAYS_PER_KG].)
 */
internal const val SICKLE_GAIN = 2f
/**
 * Person-days to grind a kilo of grain or seed to meal on grinding stones (a saddle quern), days of 6 hours: Delwen Samuel
 * ground 1.2 kg of emmer on a replica Egyptian saddle quern in just under two hours, some 0.6 kg an hour, 1.6 hours a kilo
 * (as reported at barberrylake.com/grind, secondary; her estimate for a household's daily milling, about three hours a
 * day), 0.27 days; 0.25 taken. Grinding was among the longest of the daily chores where grain was the staple, and the
 * stones save no other work.
 */
internal const val GRIND_DAYS_PER_KG = 0.25f
internal const val BASKET_GAIN = 0.3f
/**
 * Moving camp: an unloaded adult's walking pace over rough ground, km/h (on roads people walk about 5); a walking child's
 * pace against an adult's, as the square root of its leg length (Froude scaling; legs about 0.55 an adult's at six
 * years); hours a band walks in a day of moving camp (an estimate: no source found).
 */
internal const val WALK_KMH = 4f
internal const val CHILD_PACE = 0.74f
internal const val MOVE_HOURS = 6f
/**
 * Weeks a band expects to keep a camp before it has kept any (foragers moved camp some 5 to 60 times a year, Kelly 1995,
 * from memory: about 4 weeks a camp near the middle), and the share of the gap each move closes in its running mean.
 */
internal const val STAY_WEEKS_START = 4f
internal const val STAY_LEARN = 0.2f
/** Share of [g]'s people who hold it back on the move: the old, the hurt and lamed, the sick. */
internal fun weakShare(g: HexGroup) = g.band?.let { b -> ((b.elders + (b.hurt + b.lame) * g.adults + b.sick.sum() * g.size) / g.size.coerceAtLeast(1)).coerceIn(0f, 1f) } ?: 0f

/**
 * Share of [g] that holds it back on the move: its people's old, hurt and sick ([weakShare]), and, of any group, the weak
 * of hunger ([Hazards.weakness], at [weakSlow] of it, [inflation.Tuning.weakSlow]): a starving herd or pack goes slower.
 */
internal fun slowShare(g: HexGroup, weakSlow: Float) = 1f - (1f - weakShare(g)) * (1f - weakSlow * Hazards.weakness(g.species, g.fed, g.fat))

/**
 * Km [g]'s band covers in a day of moving camp: at the pace of its slowest, its adults under their loads ([carriedKg],
 * [loadedKmh]) or its walking children if it has any, held back by its weak ([weakShare]) and by thick cover where it camps.
 */
internal fun GroupWorld.campKmADay(g: HexGroup): Float {
    val b = g.band
    val adults = if (b != null) loadedKmh(g.species.massKg, carriedKg(g, b)) else WALK_KMH
    return MOVE_HOURS * min(adults, if (g.young > 0) CHILD_PACE * WALK_KMH else adults) * (1f - WEAK_SLOW * slowShare(g, tuning.weakSlow)) /
        (1f + COVER_GOING * land.plants.cover(g.place))
}

/** Days [g]'s band takes to move its camp [km], all its people walking (and its adults back for each load past the first): they are not at work. */
internal fun GroupWorld.moveDays(g: HexGroup, km: Float) = km * (g.band?.let { relayWalks(it) } ?: 1f) / campKmADay(g)

/**
 * What an adult carries in a load when the camp moves, food and goods together, kg: !Kung women carried about 15 kg
 * besides a child (Lee 1979, from memory: to check).
 */
internal const val CARRY_KG = 15f
/** Extra yearly deaths among children in a camp kept for a year or more: 0.4 of the first guess (0.02), with [FLUX_RATE] to the record. */
internal const val CAMP_FOULING = 0.008f
/** People whose camping fouls a hex by a week of camping each week: a band of a camp's size, as fouling went by a band's weeks before it went by the place. */
internal const val FOUL_PEOPLE = 50f
/**
 * People camped in a hex at which its ground can foul fully ([fullyFouledWeeks]): a village. Fewer foul it as far as their
 * share, so that sickness from fouling grows with how many live together and not with the years alone (Olli, 10 Nov 2026:
 * a band of a few dozen on its own hex no longer suffers a packed village's flux, and people on open land grow faster than
 * people crowded together). An estimate.
 */
internal const val FOUL_FULL_PEOPLE = 200f
/**
 * Weeks of fouling a hex nobody camps at clears each week. Most gut sicknesses die in the soil within about 20 days and nearly all
 * within 70 to 100 (faecal coliforms, Salmonella, enteroviruses, Entamoeba cysts; roundworm eggs keep for months: survival table
 * at 20-30 °C, PMC7158167): an estimate from those, a year's fouling gone in about a season.
 */
internal const val FOUL_CLEAR = 4f
/**
 * Weeks of camping (by [FOUL_PEOPLE] people) whose fouling one unburied body adds to the ground where it lies, a child's in
 * proportion to its weight: flies, the smell and the water fouled while it rots, and the scavengers that drag it about. In the
 * warmth a body left in the open is mostly bone within two to four weeks; an estimate from that, no figure found.
 */
internal const val CORPSE_FOUL_WEEKS = 4f
/** How much of its standing a midden nobody tends loses a year (it is no longer kept apart from the camp): an estimate. */
internal const val MIDDEN_WEAR = 0.3f
/** Whether [g]'s band [b] has come to a new camp this week (or has none yet), where no shelter of its stands. */
internal fun GroupWorld.movedCamp(g: HexGroup, b: Band) = b.campPlace.none || hw.placeHex[g.place] != hw.placeHex[b.campPlace]

/** The country [g]'s band comes to know this week: what it walks, and what it sees round about from the high points on its way, its scouts further still. */
@Part("people: learn country")
internal fun HexGroups.learnCountry(g: HexGroup, b: Band, weather: Weather) {
    // It comes to know the country it walks, and what it sees round about.
    // From the high points on its way it sees as far as the line of sight and the weather allow;
    // its scouts range further still.
    var lookKm = 0f
    for (h in g.path) {
        val q = hw.placeNear(g.place, h).takeIf { !it.none } ?: continue
        lookKm = max(lookKm, land.bestViewKm[q] * sight(q, weather) / (1f - SIGHT_COVER * land.plants.cover(q)).coerceAtLeast(0.1f))
    }
    val scouts = b.scoutShare * g.adults
    fun scoutRings(scouts: Float) = if (scouts >= 2f) SCOUT_RINGS else if (scouts >= 1f) SCOUT_RINGS / 2 else 0
    val rings = min(SIGHT_RINGS, max(1, (lookKm / hex.hexKm).toInt())) + scoutRings(scouts)
    dialUse?.amount(DialSite.SCOUTS_TOLD, b.will[BandWay.SCOUTS], scoutRings(scouts).toFloat(), scoutRings(SCOUT_SHARE * g.adults).toFloat())
    // (Every hex within [rings] of the way walked, found ring by ring from the whole path at once.)
    val seen = HashSet<Hex>()
    var ring: List<Hex> = g.path.filter { seen.add(it) }
    for (h in ring) b.learn(h, hex.size)
    for (r in 1..rings) {
        ring = hex.nextRing(ring, seen)
        for (q in ring) b.learn(q, hex.size)
    }
}

/**
 * How much care band [b] takes over its caches, 1 at its will's default and up to 2: a cache dug with more care takes as much
 * more time a kg, and as much less of it is dug up by beasts or found by other bands. (Read from its will now, not as it was
 * when the cache was dug; ways change slowly. The proportions are a choice: no source sets them.)
 */
internal fun cacheCare(b: Band) = max(1f, b.cacheWill)

/**
 * The kg of [m] [b]'s [people] take along first on a camp move: what mending the tools they know and take along needs
 * over the weeks they keep a camp ([Band.stayWeeks]), as each wears ([Tool.wearPerYear]); and of the materials found only
 * where they crop out (good stone, salt, ochre), what they keep of them ([KEEP_YEARS] of [YEAR_NEED]), since what is left
 * behind is not to be had again on the way. (Not grinding stone: too heavy to take first, like the grinding stones themselves.)
 */
private fun GroupWorld.mendingKg(b: Band, m: Material, people: Float) = if (m == Material.GROUND_STONE) 0f else
    people * (b.stayWeeks / ticksPerYear * Tool.entries.sumOf { t -> if (b.knows[t] && !t.heavy) ((t.recipe[m] ?: 0f) * t.wearPerYear).toDouble() else 0.0 }.toFloat() +
        KEEP_YEARS * YEAR_NEED[m])

/** The kg of goods [g]'s band [b] takes along on a camp move before its food: what it has of what it takes first ([mendingKg]). */
internal fun GroupWorld.mendingStockKg(g: HexGroup, b: Band) = Material.entries.sumOf { m -> min(b.goods[m], mendingKg(b, m, g.adults.toFloat())).toDouble() }.toFloat()

/** The kg of its stores [g]'s band [b] cannot carry in its loads ([carryKg], [carryLoads]) beside its mending stock: what it caches or leaves when it moves camp. */
internal fun GroupWorld.leftBehindKg(g: HexGroup, b: Band): Float {
    val carried = storesCarried(g, b)
    return Store.entries.sumOf { ((g.stores[it] - carried[it]) * g.storeKgPer[it]).toDouble() }.toFloat()
}

/** The share of its stores [g]'s band [b] cannot carry on a camp move ([leftBehindKg]): 0 where it carries them all. */
internal fun GroupWorld.leftBehindShare(g: HexGroup, b: Band): Float {
    val total = g.larder
    return if (total <= 0f) 0f else max(0f, 1f - storesCarried(g, b).sum() / total)
}

/** The kg of food [g]'s band [b] has room for on a camp move, in its loads beside its mending stock. */
internal fun GroupWorld.foodRoomKg(g: HexGroup, b: Band) = max(0f, carryKg(g, b) * carryLoads(b) - mendingStockKg(g, b))

/**
 * What of its stores [g]'s band [b] carries on a camp move, by kind, as [HexGroup.stores] counts them: what keeps longest
 * first ([CARRY_ORDER]), each kind as far as its weight ([HexGroup.storeKgPer]) leaves room ([foodRoomKg]). What it cannot
 * carry is cached or left.
 */
internal fun GroupWorld.storesCarried(g: HexGroup, b: Band): EnumFloats<Store> {
    val carried = enumFloats<Store>()
    var room = foodRoomKg(g, b)
    for (st in CARRY_ORDER) {
        val kgPer = g.storeKgPer[st].coerceAtLeast(1e-6f)
        val x = min(g.stores[st], room / kgPer)
        carried[st] = x; room = max(0f, room - x * kgPer)
    }
    return carried
}

/**
 * The food [g]'s band [b] can carry on a camp move, as its stores count it: what it carries ([storesCarried]) where it
 * cannot carry all of them; else as much as its room would hold of food weighing what its stores weigh on the mean. For
 * the forecast's moves ([yearAhead], [storesAlive]).
 */
internal fun GroupWorld.foodCarried(g: HexGroup, b: Band): Float {
    val room = foodRoomKg(g, b)
    val carried = storesCarried(g, b)
    var worth = 0f; var kg = 0f
    for (st in Store.entries) { worth += carried[st]; kg += carried[st] * g.storeKgPer[st] }
    return if (worth < g.larder) worth else if (kg > 0f) room * worth / kg else room
}

/** The order a band packs its stores in on a camp move ([storesCarried]): what keeps longest first, the reverse of [EAT_ORDER]. */
internal val CARRY_ORDER = EAT_ORDER.reversed()

/** What [g]'s band can carry in one load, kg: its adults' loads, more with baskets and bags. */
internal fun carryKg(g: HexGroup, b: Band) = CARRY_KG * max(1, g.adults) * (1f + BASKET_GAIN * b.has(Tool.BASKET))

/**
 * Loads of [carryKg] each of [b]'s adults takes on a camp move, its choice ([BandWay.CARRY_LOADS]; a [Mind.PLANS] band's as
 * it reckoned them for this move, [relayLoads]): under one, a lighter load and a faster walk; above one, they carry a load
 * ahead, go back for the next and so on (relays).
 */
internal fun carryLoads(b: Band) = if (b.mind.gate == MoveGate.RECKONED && !b.planLoads.isNaN()) b.planLoads else b.will[BandWay.CARRY_LOADS]

/** Times [b]'s adults walk the way of a camp move: once, and there and back again for each load past the first. */
internal fun relayWalks(b: Band) = 1f + 2f * max(0f, carryLoads(b) - 1f)

/** What [g]'s band [b] carries a walker on each leg of a camp move, kg: its food first, then its goods, as far as its loads take them. */
internal fun carriedKg(g: HexGroup, b: Band) = min(g.larder + b.goods.sum(), carryKg(g, b) * carryLoads(b)) / (max(1, g.adults) * max(1f, carryLoads(b)))

/**
 * Walking pace of an adult carrying [loadKg], km/h: as fast as costs the same effort as walking unloaded ([WALK_KMH]),
 * by Pandolf et al. (1977) on level ground, for a body of [massKg] (W): 1.5 W + 2 (W + L) (L / W)^2 + 1.5 (W + L) v^2.
 */
internal fun loadedKmh(massKg: Float, loadKg: Float): Float {
    val v0 = WALK_KMH / 3.6f
    val wl = massKg + loadKg
    return 3.6f * sqrt(max(0f, (1.5f * massKg * v0 * v0 - 2f * wl * (loadKg / massKg) * (loadKg / massKg)) / (1.5f * wl)))
}

/**
 * [g]'s band at its camp in place [p] (hex [h]): moving camp caches what it cannot carry and leaves
 * the grinding stones; a cache keeps, but not perfectly, and back at it the band takes up what it
 * has room for.
 */
@Part("people: camp and cache")
internal fun HexGroups.campAndCache(g: HexGroup, b: Band, p: Place, h: Hex, weather: Weather, date: Date, time: BandTime) {
    if (b.campPlace.none || h != hw.placeHex[b.campPlace]) {
        // Moving camp: it packs what keeps longest first ([storesCarried]); food that cannot be carried is cached at the old camp (an older cache is given
        // up to the mice), and the grinding stones are left behind.
        if (!b.campPlace.none) {
            // (Some goods are taken first: see [mendingKg].)
            b.movedCamp = true
            val carried = storesCarried(g, b)
            dialUse?.amount(DialSite.CARRY_LOADS, carryLoads(b), carryKg(g, b) * carryLoads(b), carryKg(g, b))
            val total = g.larder
            if (total > carried.sum()) {
                // (It chooses how much of what it cannot carry to cache, as far as its time to dig and cover the pits goes;
                // the rest is left where it lies. Above the default it caches all of it with more care, see [cacheCare]:
                // the pits deeper and better hidden, at as much more time for each kg.)
                val leftKg = leftBehindKg(g, b)
                val care = cacheCare(b)
                fun cachedAt(will: Float, care: Float) =
                    min(min(1f, will), if (leftKg > 0f) time.leftFor(Activity.CACHING) * CACHE_KG_A_DAY / care / leftKg else 0f)
                val cached = cachedAt(b.cacheWill, care)
                dialUse?.amount(DialSite.CACHING, b.cacheWill, cached * care, cachedAt(1f, 1f))
                time.spend(Activity.CACHING, cached * leftKg * care / CACHE_KG_A_DAY)
                if (cached > 0f) dropCache(b)
                var abandoned = 0f
                // (Not food it got or lost as the forecast counts it, [foresee]: what moving costs it is foreseen on its own.)
                val leftWorth = total - carried.sum()
                b.leftBehind += leftWorth
                b.larderMoved(g, LarderMove.LEFT, -leftWorth)
                for (i in Store.entries) {
                    val x = g.stores[i] - carried[i]
                    g.stores[i] -= x
                    if (cached > 0f) { b.cache[i] = x * cached; b.cacheKgPer[i] = g.storeKgPer[i] }
                    abandoned += x * (1f - cached) * g.storeKgPer[i]
                }
                if (cached > 0f) b.cachePlace = b.campPlace
                if (abandoned > 0f) small.deposit(DeadPool.LITTER, b.campPlace, Kg(abandoned))
            }
            for (t in Tool.entries) if (t.heavy) b.kit[t] = 0f
            b.stayWeeks += overTicks(STAY_LEARN) * (b.campWeeks + ticks - b.stayWeeks)
            // Its goods: what it takes first ([mendingKg]), then the rest in what room its loads have left after the food, each
            // kind alike; what does not fit is left at the old camp (and goes back to the ground).
            val people = g.adults.toFloat()
            val spare = Material.entries.sumOf { m -> max(0f, b.goods[m] - mendingKg(b, m, people)).toDouble() }.toFloat()
            val room = max(0f, foodRoomKg(g, b) - Store.entries.sumOf { (g.stores[it] * g.storeKgPer[it]).toDouble() }.toFloat())
            if (spare > room) {
                val left = 1f - room / spare
                var rots = 0f
                for (m in Material.entries) { val x = max(0f, b.goods[m] - mendingKg(b, m, people)) * left; b.goods[m] -= x; if (m in ROTS) rots += x }
                if (rots > 0f) small.deposit(DeadPool.LITTER, b.campPlace, Kg(rots))
            }
        }
        b.campWeeks = 0; b.groundFrom = 0
    } else b.campWeeks += ticks
    b.campPlace = p
    // A cache keeps, but not perfectly; back at it, the band takes up what it has room for.
    if (!b.cachePlace.none) {
        // (A cache spoils as stores do, by the week's weather where it lies and as well as its meat was smoked
        // and salted, and mice and badgers get into it too; boar, bears and hyenas dig
        // it up where they are about.)
        run {
            val cp = b.cachePlace
            val diggers = small.rodents[cp] / CACHE_RODENTS_HALF + small.foxes[cp] / CACHE_FOXES_HALF +
                cacheDiggers.sumOf { (fauna.adults[it][cp] / 0.5f).toDouble() }.toFloat()
            val dug = min(0.5f, CACHE_DUG * min(1f, diggers) * years) / cacheCare(b)
            if (dug > 0f) {
                var lost = 0f
                for (i in Store.entries) {
                    val x = b.cache[i] * dug
                    b.cache[i] -= x
                    lost += x * b.cacheKgPer[i]
                }
                // (What they dig up and scatter is food for them and the scavengers after them.)
                small.deposit(DeadPool.CARRION, cp, Kg(lost))
            }
        }
        val gnawed = overTicks(CACHE_SPOIL)
        val spoilt = spoil(b.cache, weather.temperature[b.cachePlace], driedKeep = driedKeep(b), kgPer = b.cacheKgPer, plantKeep = skillKeep(b)) + gnawed * b.cacheMass()
        for (i in Store.entries) b.cache[i] *= 1f - gnawed
        small.deposit(DeadPool.LITTER, b.cachePlace, Kg(spoilt))
        if (hw.placeHex[b.cachePlace] == h) {
            val room = max(0f, carryKg(g, b) - g.larder)
            val take = min(b.cacheKg, room)
            b.takeFromCache(g, take)
            if (take > 0f) stats.meeting(Met.BANDS_BACK_AT_A_CACHE)
        }
        if (b.cacheKg < 1f) dropCache(b)
    }
}

/** What [b] cannot carry is left behind at place [p] (and goes back to the ground); at a camp it keeps, it stacks building stone and timber beyond that. */
@Part("people: leave excess")
internal fun GroupWorld.leaveExcess(b: Band, p: Place, people: Float, area: Float) {
    val gd = b.goods
    for (m in Material.entries) {
        val over = gd[m] - carried(b, m, people)
        if (over > 0f) {
            gd[m] -= over
            if (m in ROTS) small.deposit(DeadPool.LITTER, p, KgM2(over / area))
        }
    }
}

/** Gives up a band's cache: what is in it goes back to the ground. */
internal fun GroupWorld.dropCache(b: Band) {
    if (!b.cachePlace.none) small.deposit(DeadPool.LITTER, b.cachePlace, Kg(b.cacheMass()))
    b.cache.fill(0f); b.cachePlace = Place.NONE
}

/** The materials that rot back into the ground when left (stone, salt, ochre and shell stay as they are). */
internal val ROTS = setOf(Material.WOOD, Material.HIDE, Material.BONE, Material.SINEW, Material.FIBRE, Material.RESIN)
/** The kg of [b]'s goods that came from living things (those that rot), for the books. */
internal fun Band.livingGoods(): Float { var sum = 0f; for (m in ROTS) sum += goods[m]; return sum }
/** Moves [kg] of the cache (in the same mix of stores) into [to]'s stores. */
internal fun Band.takeFromCache(to: HexGroup, kg: Float) {
    val share = if (cacheKg > 0f) kg / cacheKg else 0f
    for (i in Store.entries) { val x = cache[i] * share; cache[i] -= x; addFood(to.stores, to.storeKgPer, i, x, x * cacheKgPer[i]) }
}

/** The kg [Band.cache] weighs (see [addFood]). */
internal fun Band.cacheMass() = massOf(cache, cacheKgPer)

/** Share of a cache lost each week to damp, mice and thieves. */
internal const val CACHE_SPOIL = 0.02f
/**
 * Extra yearly deaths among children of a camp kept long: refuse, flies and fouled water, by the weeks of fouling [campWeeks]
 * the ground of hex [h] holds ([campWeeksAt]) and how far the band or the hex's midden keeps it clean ([hygieneAt]).
 */
internal fun HexGroups.campFouling(g: HexGroup, h: Hex = hw.placeHex[g.place], campWeeks: Int = campWeeksAt(h)): Float {
    val b = g.band ?: return 0f
    return CAMP_FOULING * tuning.campFouling * fouled(campWeeks) * hygieneAt(b, h) * (1f - 0.3f * b.medicine)
}

/** How fouled a camp kept [campWeeks] weeks is, 0..1: not at all for its first two months, fully after a year more ([fullyFouledWeeks]). */
internal fun GroupWorld.fouled(campWeeks: Int) = min(1f, max(0f, campWeeks - ticksPerYear / 6f) / ticksPerYear)

/** The camp weeks at which [fouled] reaches 1 (two months and a year): the most fouling the ground holds ([foulGround]). Change it with [fouled]. */
internal fun GroupWorld.fullyFouledWeeks() = ticksPerYear * 7f / 6f

/** The weeks of camping whose fouling the ground of hex [h] holds ([Bands.fouledWeeks]). */
internal fun HexGroups.campWeeksAt(h: Hex) = bands.fouledWeeks[h].toInt()

/**
 * How much of what fouling spreads [b] suffers at hex [h] (1: all of it): spared as far as it keeps its own camp clean, or
 * as far as the hex's midden keeps the refuse apart, whichever spares it more. The midden is any band's to use, whatever its
 * customs and whoever keeps it.
 */
internal fun HexGroups.hygieneAt(b: Band, h: Hex) = min(b.hygiene, 1f - (1f - HYGIENE_GUARD) * bands.midden[h])

/**
 * Once a step: the people camped at each hex foul its ground ([FOUL_PEOPLE] of them a week of camping each week, a tick), and a hex
 * nobody camps at clears ([FOUL_CLEAR]); never beyond fully fouled ([fouled]). Bands keeping their camps clean
 * ([Tradition.HYGIENE]) keep the hex's midden as far as they did the work, people for people; untended, it wears
 * ([MIDDEN_WEAR]). (A world saved before the ground held its fouling starts from the weeks its bands have kept their camps.)
 */
@Part("people: foul ground")
internal fun HexGroups.foulGround() {
    // (And the ground worn round the camps in each place by all its bands: [GroupWorld.groundEaten], [GroupWorld.groundBurnt].)
    groundEaten.fill(0f); groundBurnt.fill(0f)
    for (g in groups) { val b = g.band ?: continue
        if (g.alive && g.size > 0) { groundEaten[g.place.i] += plantsEatenHere(g, b); groundBurnt[g.place.i] += woodBurntHere(g, b) }
    }
    val weeks = bands.fouledWeeks; val midden = bands.midden
    if (!bands.groundSeen) {
        bands.groundSeen = true
        if (weeks.all { it == 0f }) for (g in groups) { val b = g.band ?: continue
            if (g.alive) { val h = hw.placeHex[g.place]; weeks[h.i] = max(weeks[h.i], b.campWeeks.toFloat()) } }
    }
    val people = FloatArray(hex.size); val kept = FloatArray(hex.size); val camps = IntArray(hex.size)
    // (The hexes where some band is tied to its spot: a house it lives in, fresh sowing, a palisade.)
    val tied = BooleanArray(hex.size)
    for (g in groups) { val b = g.band ?: continue
        if (!g.alive) continue
        val h = hw.placeHex[g.place].i
        people[h] += g.size.toFloat(); camps[h]++
        if (b.holds(Tradition.HYGIENE)) kept[h] += g.size * b.cleaned
        if (b.livesFixed()) tied[h] = true
    }
    // (Light bands sharing a hex camp apart, kilometres from each other, each fouling its own ground: the fouling that
    // tells is a camp's, its people the hex's over its bands. Bands tied to a spot camp together, a village, and foul it all.)
    val camp = FloatArray(hex.size) { h -> if (camps[h] > 1 && !tied[h]) people[h] / camps[h] else people[h] }
    val most = fullyFouledWeeks()
    for (h in 0 until hex.size) {
        // (A step of several ticks fouls and clears as many weeks' worth.)
        // (The most a hex's ground fouls is as many people camp there as [FOUL_FULL_PEOPLE], fully; a band alone on its hex fouls
        // only its share of that: refuse and fouled water gather by the people, not by the years alone. Above the hex's
        // ceiling, as where people have left, it clears.)
        val cap = most * min(1f, camp[h] / FOUL_FULL_PEOPLE)
        weeks[h] = if (people[h] > 0f && weeks[h] < cap) min(cap, weeks[h] + camp[h] / FOUL_PEOPLE * ticks) else max(min(weeks[h], cap), weeks[h] - FOUL_CLEAR * ticks)
        val tended = if (people[h] > 0f) kept[h] / people[h] else 0f
        midden[h] = max(tended, midden[h] * (1f - MIDDEN_WEAR * years))
    }
    shiftCamps(weeks, camp, tied, ticks)
}

/**
 * Camp shifts within the hex, for bands, which hold their home hex: where bands camp at a hex
 * ([people]) and none of them is tied to its spot ([tied]: [Band.livesFixed]), they move their camp to fresh ground within
 * the hex once its fouling ([weeks], this step's added) would begin to tell ([fouled]: two months' camping). That is the
 * normal case for foragers, a move of a few kilometres: it clears the hex's fouling (the refuse, flies and fouled water,
 * and the flux that comes of them, [catching]) and the ground worn round the camp ([Band.groundWeeks]). The band keeps its
 * stores, goods and cache and its light huts (left and put up anew within the hour, not charged), but its huts' thatching
 * only as far as hides carried along cover them ([thatchLost]); so a hex where some band keeps a thatched camp waits to
 * shift until its ground is fully fouled. It
 * and its weeks in the hex go on ([Band.campWeeks], [Band.stayWeeks]: the time it has held this country, which houses and
 * sowing wait on). (Bands tied to a spot stay on it, and their ground fouls as before.) Counted for the census as a camp move ([Band.shiftsUncounted]).
 */
private fun HexGroups.shiftCamps(weeks: FloatArray, people: FloatArray, tied: BooleanArray, ticks: Int) {
    // ([people]: those of a camp at each hex, as [foulGround] has them.)
    val onset = ticksPerYear / 6f
    val shifted = BooleanArray(hex.size)
    // (The fresh ground keeps this step's own fouling: never cleared to nothing while people camp there, so a save taken
    // just after every band shifted is not read as one from before the ground held its fouling, [foulGround].)
    // (A small band's ground fouls only to its share of the full, [FOUL_FULL_PEOPLE]: it shifts once near that, if sooner.)
    val most = fullyFouledWeeks()
    // (A band in a thatched camp would lose the thatching: the hex waits until it is fully fouled, [THATCH_KEEP].)
    val thatched = BooleanArray(hex.size)
    for (g in groups) { val b = g.band ?: continue; if (g.alive && thatchLost(g, b) > THATCH_KEEP) thatched[hw.placeHex[g.place].i] = true }
    for (h in 0 until hex.size) if (people[h] > 0f && !tied[h] && weeks[h] >= min(onset, 0.9f * most * min(1f, people[h] / FOUL_FULL_PEOPLE)) &&
        (!thatched[h] || weeks[h] >= 0.9f * most * min(1f, people[h] / FOUL_FULL_PEOPLE))) {
        weeks[h] = min(fullyFouledWeeks(), people[h] / FOUL_PEOPLE * ticks); shifted[h] = true }
    for (g in groups) { val b = g.band ?: continue
        if (!g.alive || !shifted[hw.placeHex[g.place].i]) continue
        b.shiftsUncounted++
        b.groundFrom = b.campWeeks; b.shelter -= thatchLost(g, b)
        stats.meeting(Met.BANDS_SHIFTED_CAMP)
        note(g) { "shifted its camp to fresh ground in its hex" }
    }
    // (And a band shifts on its own once the ground it has worn round its camp costs it more walking than a shift would
    // ([wearDays], [CAMP_SHIFT_DAYS]): the fouling stays the hex's, but its wood and plant food are fresh again.)
    for (g in groups) { val b = g.band ?: continue
        if (!g.alive || b.livesFixed() || shifted[hw.placeHex[g.place].i] || b.groundWeeks <= 0) continue
        val adults = max(1, g.adults).toFloat(); val lost = thatchLost(g, b)
        if (wearDays(g, b) * b.groundWeeks < WEAR_SHIFT * (CAMP_SHIFT_DAYS * adults + shelterWork(b, adults, b.shelter - lost, b.shelter))) continue
        b.groundFrom = b.campWeeks; b.shelter -= lost
        b.shiftsUncounted++
        stats.meeting(Met.BANDS_SHIFTED_CAMP)
        note(g) { "shifted its camp off the ground it had worn" }
    }
}

/**
 * The thatching [g]'s band [b] leaves on a shift of camp ([Band.shelter] above a light hut, 1): all but what the hides it
 * carries cover, as tent covers ([COVER_HIDE_KG] a person).
 */
internal fun thatchLost(g: HexGroup, b: Band): Float {
    val thatch = max(0f, b.shelter - 1f)
    if (thatch <= 0f || g.size <= 0) return 0f
    return thatch * (1f - min(1f, b.goods[Material.HIDE] / (COVER_HIDE_KG * g.size)))
}

/**
 * Tanned hide a person's share of a tent cover takes, kg: a Plains tipi of some 12-14 buffalo hides for a family of about
 * eight (from memory), at a few kg a tanned hide. (An estimate.)
 */
internal const val COVER_HIDE_KG = 8f
/** The thatching a band would lose ([thatchLost]) beyond which its hex does not shift for fouling until fully fouled: half a whole thatch (an estimate). */
internal const val THATCH_KEEP = 0.5f

/**
 * The person-days a week (a tick) [g]'s hands lose to the ground worn round its camp ([Band.groundWeeks]): the firewood
 * fetched further ([fuelWorn]) and the plant food carried home from past the ground eaten out ([eatenOutKm2]), out as far
 * as its radius.
 */
internal fun GroupWorld.wearDays(g: HexGroup, b: Band): Float {
    val hands = max(1, g.adults); val per = g.size.toFloat() / hands; val week = days.toFloat() / ticks
    val fresh = campFuelFresh(g)
    val fuel = (fuelShare(fresh * fuelWorn(g, fresh), per) - fuelShare(fresh, per)) * week * hands
    val cleared = kotlin.math.sqrt(eatenOutKm2(g, b, g.place) / kotlin.math.PI.toFloat())
    val walk = b.foodFrom[FoodFrom.PLANTS] * g.size * week * carryDaysPerKg(cleared, GATHER_LOAD_KG)
    return fuel + walk
}

/** The days of every grown hand a shift of camp to fresh ground a few km off takes, striking it and carrying it, besides thatching anew what it leaves ([thatchLost], [shelterWork]) (an estimate). */
internal const val CAMP_SHIFT_DAYS = 1f
/**
 * A band shifts once the days its worn ground costs a week, times its weeks on that ground, reach this many shifts' days
 * ([CAMP_SHIFT_DAYS]): where the wear grows as the square root of the weeks (the cleared ring's radius), the stay that costs the
 * least a week, shift and wear together, ends there.
 */
internal const val WEAR_SHIFT = 3f

/** How much a band would rather leave its camp than stay: the camp fouled (less where it or the midden keeps it clean), against the graves of its dead. */
internal fun HexGroups.stayCost(g: HexGroup, b: Band): Float {
    val h = hw.placeHex[g.place]
    var c = FOUL_AVOID * fouled(campWeeksAt(h)) * hygieneAt(b, h)
    if (b.holds(Tradition.BURIAL) && b.campWeeks > 4) c -= BURIAL_STAY
    return c
}

/**
 * Caches: yearly share dug up where diggers are thick; rodents and foxes (kg/km²) at which they
 * count fully; chance a band passing a hex finds another's cache there; share it takes.
 */
internal const val CACHE_DUG = 2f
internal const val CACHE_RODENTS_HALF = 200f
internal const val CACHE_FOXES_HALF = 20f
internal const val CACHE_FIND = 0.15f
internal const val CACHE_TAKE = 0.6f
/**
 * Bands passing through another band's cache may find it and carry off what they can, unless they
 * are close to its owners: the more it lies in the open and the more they see, the likelier. The
 * owners hold it against the takers when they learn of it.
 */
@Part("people: rob caches")
internal fun HexGroups.robCaches(weather: Weather) {
    val caches = HashMap<Hex, ArrayList<HexGroup>>()
    for (g in groups) {
        val b = g.band ?: continue
        if (g.alive && !b.cachePlace.none && b.cacheKg > 1f) caches.getOrPut(hw.placeHex[b.cachePlace]) { ArrayList() } += g
    }
    if (caches.isEmpty()) return
    for (g in groups) {
        val b = g.band ?: continue
        if (!g.alive) continue
        for (h in g.path) {
            val owners = caches[h] ?: continue
            for (o in owners) {
                val ob = o.band ?: continue
                if (o === g || ob.cacheKg <= 1f) continue
                val r = Regard(b, o.id, ob, map = hex)
                if (r.friend) continue
                if (!drawn(DialSite.SCOUTS_FIND_CACHE, b.will[BandWay.SCOUTS], rnd.nextFloat(), CACHE_FIND * sight(ob.cachePlace, weather) * (1f + b.scoutShare * 5f) / cacheCare(ob))
                    { CACHE_FIND * sight(ob.cachePlace, weather) * (1f + SCOUT_SHARE * 5f) / cacheCare(ob) }) continue
                // (Found, it is the band's choice whether to take from it: by its readiness, and the less so the less wary it is of
                // the owners, as with coming to blows; see [Regard.fightChance].)
                if (!drawn(DialSite.ROB_TAKE, b.robWill, rnd.nextFloat(), r.fightChance(min(1f, b.robWill)), cut = b.robWill > 1f) { r.wariness }) continue
                val takeShare = CACHE_TAKE * max(1f, b.robWill)
                dialUse?.amount(DialSite.ROB_SHARE, b.robWill, takeShare, CACHE_TAKE, cut = b.robWill < 1f)
                val room = max(0f, carryKg(g, b) - g.larder)
                val take = min(ob.cacheKg * min(1f, takeShare), room)
                if (take <= 0f) continue
                ob.takeFromCache(g, take)
                ob.wronged(g.id, b, 0.5f)
                stats.meeting(Met.CACHES_ROBBED)
                note(g) { "found and took %.0f kg from band #%d's cache".format(take, o.id) }; note(o) { "its cache was robbed by band #%d".format(g.id) }
            }
        }
    }
}

/**
 * The materials bands give each other for their use (trade on); what a person uses of each in a
 * year, kg (not measured: a full kit's wear, a year's curing, a year's tanning); how many years'
 * worth a band keeps before it gives of it.
 */
val TRADED = listOf(Material.STONE, Material.SALT, Material.OCHRE, Material.GROUND_STONE, Material.OBSIDIAN)
/** (Grinding stone is not used up a little a year but made into a set at once: what a person's share of a set takes.) */
val YEAR_NEED = enumFloats<Material> { when (it) { Material.STONE -> 1f; Material.SALT -> 4f; Material.OCHRE -> 0.2f; Material.GROUND_STONE -> 15f; Material.OBSIDIAN -> 0.2f; else -> 0f } }
internal const val KEEP_YEARS = 1f

/**
 * Whether band [b] lives fixed to its camp: in its houses, with a crop sown in the year, or behind a palisade. Such a band
 * cannot shift its camp about its place.
 */
internal fun Band.livesFixed() = atHome || (sownKg > 0f && sinceSowed < 1f) || palisade > 0f

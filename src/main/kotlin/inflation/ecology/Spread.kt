package inflation.ecology

import inflation.DAYS_PER_WEEK
import inflation.Par
import inflation.Part
import inflation.world.Place
import inflation.world.Weather
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.sqrt

// Bands' spread over their ground (docs/design/band-flow.md, step 1): the share of a band's time camped at its home hex and at
// each of the six beside it, flowing each step toward where food a head draws it, at a pace the step's length does not change.

/**
 * A share for a band's home hex ([home]) and for each of the six hexes beside it, by its direction from home
 * ([inflation.world.HexMap.neighbour]; directions stay numbers, as all the map's geometry does): its time camped over its
 * ground ([Band.spread]), and what of each its gatherers work ([spreadParts]). A value class over the plain array: as a
 * field it compiles to the array itself, so a saved [Band.spread] keeps its layout.
 */
@JvmInline value class HexRing(val a: FloatArray) {
    /** The home hex's share. */
    var home: Float
        get() = a[0]
        set(v) { a[0] = v }
    /** The share of the hex beside home in direction [d]. */
    @Suppress("NOTHING_TO_INLINE") inline operator fun get(d: Int) = a[1 + d]
    @Suppress("NOTHING_TO_INLINE") inline operator fun set(d: Int, v: Float) { a[1 + d] = v }
    fun sum() = a.sum()
    /** All at home. */
    fun allHome() { a.fill(0f); home = 1f }
    /** Each share closes on [target]'s, taken as shares of its whole, by [share] of the way. */
    fun closeOn(target: HexRing, share: Float) { val sum = target.sum(); for (k in a.indices) a[k] += (target.a[k] / sum - a[k]) * share }
    /** Takes [o]'s shares. */
    fun setTo(o: HexRing) { o.a.copyInto(a) }
    /** The largest share beside home and its direction ([HexRing.get]); -1 if none is above 0. */
    fun mostBeside(): Int { var d = -1; var most = 0f; for (k in 0 until 6) if (this[k] > most) { most = this[k]; d = k }; return d }
    companion object {
        /** All 0. */
        fun none() = HexRing(FloatArray(7))
        /** All at home. */
        fun atHome() = none().also { it.home = 1f }
    }
}

/**
 * How sharply a band's spread follows food a head ([flowSpreads]): a hex beside whose food a head is e^[SPREAD_SOFTNESS]
 * times the home's, over what moving camp there costs, draws e times the home's share of its time. Soft, so a band
 * splits its time between places nearly as good rather than going all to the best. An estimate, to tune.
 */
internal const val SPREAD_SOFTNESS = 0.1f

/**
 * Each step, the spread of each band that holds its home hex ([staysHome]) closes on where food a head now draws it, by
 * the share 1 - e^(-days / [inflation.Tuning.bandFlowWeeks] weeks): the same over a year whatever the step's length.
 * - Where it draws it: each hex beside by its food a head now ([hexFoodNow], over the people of the bands living there and
 *   the band's own) against its home's, less what a stay there costs ([spreadCost]) and takes over a camp at home ([stayDrain]): a share of the time e^((ln ratio -
 *   ln(1 + cost)) / [SPREAD_SOFTNESS]) of the home's. Not hexes it keeps from ([shuns]), at sea or with no ground.
 * - Its houses at home draw it home by what they save it there ([spreadCost]): a pull, not a lock, so hunger can still
 *   take it out about its ground. Standing houses free for it in a hex beside draw it there by as much ([housesAt]). A band tied to a spot by fresh sowing or a palisade ([pinnedHome]) is drawn wholly home.
 * - A band out on a party, or that has come to live in another hex, starts wholly at home there.
 * Its foraging reads the spread ([spreadParts]), and what houses are worth to it reads its time at home ([Band.homeTime],
 * [housePays]). Moving a band's home is left to [moveCamps] and the budding as before.
 */
@Part("people: spread over the ground")
internal fun HexGroups.flowSpreads(weather: inflation.world.Weather) {
    val people = bandPeopleByHex()
    // (Each hex's food now for people, worked out once a step, when first wanted: bands' reads of one hex race only to write the same number.)
    val food = FloatArray(hex.size) { Float.NaN }
    fun foodAt(g: HexGroup, h: inflation.world.Hex): Float { var f = food[h.i]; if (f.isNaN()) { f = hexFoodNow(g.species, h); food[h.i] = f }; return f }
    val closes = 1f - exp(-days / (DAYS_PER_WEEK * tuning.bandFlowWeeks))
    val year = 1f - exp(-days / inflation.world.Date.DAYS_PER_YEAR.toFloat())
    val lasts = 1f - exp(-days / LASTING_DAYS)
    val today = weather.date.absoluteDay
    val gs = groups
    Par.forEach("people: spread over the ground", gs.size) { i ->
        val g = gs[i]; val b = g.band
        if (b != null && g.alive && staysHome(g)) {
            val h = hw.placeHex[g.place]
            if (b.spreadHex != h.i) { b.spread.allHome(); b.lasting.allHome(); b.spreadHex = h.i; b.houseKgDay = Long.MIN_VALUE }
            // (What houses at its camp would save it, worked out afresh each month: [housePays], and the pull of those it has.)
            if (today - b.houseKgDay >= inflation.world.Date.DAYS_PER_MONTH) { b.houseKgYear = houseFoodAYear(g, b, g.place, weather); b.houseKgDay = today }
            val target = HexRing.atHome()
            if (!pinnedHome(b)) {
                val here = foodAt(g, h) / max(1f, people[h.i])
                val away = spreadCost(g, b)
                val houseYear = houseSaves(b) / (g.species.dailyIntakeKg * inflation.world.Date.DAYS_PER_YEAR)
                // (And what a camp there would take of it against one at home ([stayDrain]): keeping warm in its air, and the
                // days its hearth's wood would take of its hands. Its houses are left to [spreadCost].)
                val perHand = g.size.toFloat() / forageHands(g)
                val drainHome = stayDrain(g, b, g.place, weather, perHand)
                for (d in 0 until 6) {
                    val q = hex.neighbour(h, d)
                    if (q.none || hw.placesOf(q).isEmpty() || shuns(g, q)) continue
                    // (Standing houses free for it there, its own left behind among them, draw it there by what they would save
                    // it, as its houses at home hold it: so a band whose home drifted off its houses is drawn back by them over
                    // the seasons, not moved back in a month. Not where it fears raiders, [Band.keptFrom].)
                    val roofed = if (b.keptFrom(q)) 0f else housesAt(g, q)
                    val cost = ln(max(0.1f, 1f + away - roofed * houseYear)) + stayDrain(g, b, hw.firstPlaceIn(q), weather, perHand) - drainHome
                    val there = foodAt(g, q) / (people[q.i] + g.size)
                    // (No food at home: any hex beside with food draws it as strongly as the spread allows, not just as much as home.)
                    target[d] = if (there <= 0f) 0f else if (here <= 0f) exp(30f)
                        else exp(min(30f, (ln(there / here) - cost) / SPREAD_SOFTNESS))
                }
            }
            b.spread.closeOn(target, closes)
            b.homeTime += (b.spread.home - b.homeTime) * year
            b.lasting.closeOn(b.spread, lasts)
        }
    }
}

/**
 * What a camp of [g]'s band [b] at place [p] takes of its food, as a log share ([flowSpreads] weighs a hex beside by it
 * against home): the food keeping warm takes in its air under brush shelters, with the fire it keeps ([warmthNeed]); and
 * the share of its hands' days its hearth's wood would take there ([fuelShare], [perHand] mouths a hand), days not spent
 * foraging. (docs/design/camp-spread.md: what the band meets away is reckoned where it is, so the pull sees it too.)
 */
internal fun GroupWorld.stayDrain(g: HexGroup, b: Band, p: Place, weather: Weather, perHand: Float): Float =
    ln(warmthNeed(b.warmth(airAt(p, weather), b.fire, 0f, days), b.fire)) - ln(max(0.05f, 1f - fuelShare(fuelCover(p), perHand)))

/**
 * What a stay in a hex beside costs [g]'s band [b], as a share of what its food there must beat its home's by: the days it
 * walks there and back with its camp ([moveDays], a hex's width each way) over the days of a stay
 * ([inflation.Tuning.bandFlowWeeks]); and, living in its houses ([Band.atHome]), the share of its need they save it while
 * there ([houseSaves] as far as they stand); and its stores ([storesFetched]). Not the stores it could not carry
 * ([leftBehindShare]), as a whole camp move leaves them: spread over its ground, the band keeps its stores at its home camp
 * and comes and goes (Olli 2026-11-23: a hard loss on leaving belongs to the discrete model).
 */
internal fun GroupWorld.spreadCost(g: HexGroup, b: Band) =
    2f * moveDays(g, hex.hexKm.toFloat()) / (DAYS_PER_WEEK * tuning.bandFlowWeeks) + storesFetched(g, b) +
        (if (b.atHome) b.house * houseSaves(b) / (g.species.dailyIntakeKg * inflation.world.Date.DAYS_PER_YEAR) else 0f)

/**
 * What living on its stores costs [g]'s band [b] at a camp in a hex beside, as a share of the stay's food: its stores stay at
 * its home camp, and what of the stay's need they would meet (its larder over the stay's need, up to all of it) is carried
 * out a hex's width, there and back for each load ([GATHER_LOAD_KG], more with baskets, at [DAY_WALK_KM] a day), in the
 * days of foraging those walks take ([handDayKg]). A band wintering on its stores is held home by them; one living from
 * hand to mouth is not. (In place of losing what it could not carry, the discrete model's rule.)
 */
internal fun GroupWorld.storesFetched(g: HexGroup, b: Band): Float {
    val stay = DAYS_PER_WEEK * tuning.bandFlowWeeks
    val share = min(1f, g.larder / (g.dailyNeedKg * stay).coerceAtLeast(1e-3f))
    if (share <= 0f) return 0f
    val daysPerKg = carryDaysPerKg(hex.hexKm.toFloat(), GATHER_LOAD_KG * (1f + BASKET_GAIN * b.has(Tool.BASKET)))
    return share * daysPerKg * handDayKg(g, b)
}

/** The food a day of one of [g]'s band [b]'s hands at foraging brings, kg: its yield this week ([Band.yieldNow], days of its people's need a day of all its hands), else a day's need a hand. */
internal fun handDayKg(g: HexGroup, b: Band): Float {
    val yieldDay = b.yieldNow.takeIf { it.isFinite() && it > 0f } ?: 1f
    return yieldDay * g.dailyNeedKg / max(1, g.adults)
}

/** Whether band [b] is held wholly at home: its fresh sowing to tend ([Band.sinceSowed]) or its palisade. (Not its houses: they pull, [spreadCost].) */
internal fun pinnedHome(b: Band) = (b.sownKg > 0f && b.sinceSowed < 1f) || b.palisade > 0f

/** The food a whole house saves each of [b]'s people a year, kg: as it lived its weeks ([Band.houseFood]), or keeping warm at the place's usual cold if more ([Band.houseKgYear]). */
internal fun houseSaves(b: Band) = max(b.houseFood, b.houseKgYear.takeIf { it.isFinite() } ?: 0f)

/**
 * Whether houses at its camp (place [p]) pay [g]'s band [b], at its keenness [will] ([BandWay.HOUSES], 1 the scaffold's):
 * what they would save each of its people over the years it expects to keep the place ([keepYears]), while it is at home
 * ([Band.homeTime]: a band out about its ground half the year has half the use of them), against the food its hands would
 * have brought in the days building takes ([HOUSE_DAYS] a person, at its foraging's yield, [handDayKg]). The food they
 * save: keeping warm, stores kept from spoiling and mice, less to raiders ([Band.houseFood] as it lived, or the warmth at
 * the place's usual cold, [Band.houseKgYear]). In place of building after a fixed half year at a camp
 * (docs/design/band-flow.md, step 3).
 */
internal fun GroupWorld.housePays(g: HexGroup, b: Band, will: Float): Boolean {
    // (As the planning kind weighs them ([planDays]): the food a whole house would have saved it a person a year as it lived
    // its weeks ([Band.houseFood]), or at the place's usual cold if more ([Band.houseKgYear]).)
    val saved = houseSaves(b)
    if (!(saved > 0f)) return false
    val worth = saved * b.homeTime * keepYears(b, ticksPerYear)
    return will * worth >= HOUSE_DAYS * handDayKg(g, b)
}

/**
 * How much of each hex of its ground [b]'s gatherers work this step, as shares of a camp's own hex ([ForageOffers]): of
 * [ring] its home hex's spread (then each hex beside, by direction) as [Band.spread] has its camps.
 * A camp works its own hex whole and each hex beside it at [ring] ([RING_REACH] as the band's range has it): from home, the
 * six beside; from a hex beside, home, the two beside both, and three hexes further out, which are counted as that hex's
 * own ground (the ground the band forages is the seven hexes). With every camp at home: 1 at home and [ring] beside, as
 * before the spread. Into [part]; into [off] the share of each that is worked from a camp in another hex (walked out to).
 */
internal fun spreadParts(b: Band, ring: Float, part: HexRing, off: HexRing) {
    val s = b.spread
    var away = 0f; for (d in 0 until 6) away += s[d]
    part.home = s.home + ring * away
    off.home = if (part.home > 0f) ring * away / part.home else 0f
    for (d in 0 until 6) {
        val own = s[d]
        val from = ring * (3f * own + s.home + s[(d + 5) % 6] + s[(d + 1) % 6])
        part[d] = own + from
        off[d] = if (part[d] > 0f) from / part[d] else 0f
    }
}

/**
 * Days over which a band's lasting spread ([Band.lasting]) follows its spread: about half a year, so that the home's drift,
 * a split and a joining ([moveCamps], [becomeOne]) read where its time lies over the seasons, not a step's
 * swing (docs/design/band-flow.md, part 4).
 */
internal const val LASTING_DAYS = 180f
/** Of a band's lasting time, the share in one hex beside past which its home moves there ([moveCamps]): most of it, and more than at home. */
internal const val DRIFT_SHARE = 0.5f
/**
 * Of a band's lasting time, the share in one hex beside past which those who camp there become a band of their own with
 * that hex for home ([moveCamps]), if they and those left are each a band that can live alone ([SMALL_BAND]). An
 * estimate: well below [DRIFT_SHARE] and well below what two bands must share to become one ([JOIN_OVERLAP]), so a split
 * pair does not join again at once.
 */
internal const val SPLIT_SHARE = 0.3f
/**
 * How much of their lasting time two bands with homes apart must spend on the same ground ([overlap]) to become one
 * ([becomeOne]), alike and close enough as bands at home together must be. An estimate, well above [SPLIT_SHARE].
 */
internal const val JOIN_OVERLAP = 0.6f

/**
 * [ring], shares about home hex [from], as shares about hex [to] beside it: what lies beyond [to]'s ring is dropped and the
 * rest made whole again (all home if nothing is left). For a band whose home moves ([moveCamps]).
 */
internal fun GroupWorld.recentred(ring: HexRing, from: inflation.world.Hex, to: inflation.world.Hex): HexRing {
    val out = HexRing.none()
    fun put(h: inflation.world.Hex, v: Float) {
        if (h == to) { out.home += v; return }
        for (d in 0 until 6) if (hex.neighbour(to, d) == h) { out[d] += v; return }
    }
    put(from, ring.home)
    for (d in 0 until 6) { val q = hex.neighbour(from, d); if (!q.none) put(q, ring[d]) }
    val sum = out.sum()
    if (sum > 0f) for (k in out.a.indices) out.a[k] /= sum else out.allHome()
    return out
}

/** The lasting share of its time ([Band.lasting]) band [g]'s [b] spends in hex [h]: by its ring about its home; all at home if its spread is not yet of this home. */
internal fun GroupWorld.lastingIn(g: HexGroup, b: Band, h: inflation.world.Hex): Float {
    val home = hw.placeHex[g.place]
    val r = if (b.spreadHex == home.i) b.lasting else HexRing.atHome()
    if (h == home) return r.home
    for (d in 0 until 6) if (hex.neighbour(home, d) == h) return r[d]
    return 0f
}

/**
 * How much of their lasting time ([Band.lasting]) bands [a] and [c] spend on the same ground, 0 to 1: over the hexes of
 * [a]'s ring, the smaller of the two's shares there (docs/design/band-flow.md: their time together, as shares of each one's).
 */
internal fun GroupWorld.overlap(a: HexGroup, ab: Band, c: HexGroup, cb: Band): Float {
    val home = hw.placeHex[a.place]
    var o = min(lastingIn(a, ab, home), lastingIn(c, cb, home))
    for (d in 0 until 6) { val q = hex.neighbour(home, d); if (!q.none) o += min(lastingIn(a, ab, q), lastingIn(c, cb, q)) }
    return o
}

/**
 * The least share of a band's time in a hex beside for its camp there to be reckoned apart ([camps]): under it the camp is
 * left out and the rest weigh the more. A cost limit (2-4 camps a band), not a model term.
 */
internal const val CAMP_LEAST = 0.05f

/** Where a band's camps lie this step ([camps]): place indices, the home camp's first, and the share of its time at each, summing to 1. */
internal class Camps(val places: IntArray, val shares: FloatArray) {
    val size get() = places.size
    fun place(k: Int) = Place(places[k])
    companion object { fun only(p: Place) = Camps(intArrayOf(p.i), floatArrayOf(1f)) }
}

/**
 * Where [g]'s camps lie this step, as its spread has its time ([Band.spread]): its home camp's place at the home's share, and
 * each hex beside at its first place (its low ground) at its share, leaving out those under [CAMP_LEAST]. A group not
 * spread over its ground (an animal, a band out on a party or new to its hex) camps only where it is. What the camp meets
 * (the hearth's fuel, the air, water and the week's hazards) is reckoned over these by share (docs/design/camp-spread.md):
 * a band away half its time meets half its weeks at the camps it keeps away.
 */
internal fun GroupWorld.camps(g: HexGroup): Camps {
    val b = g.band ?: return Camps.only(g.place)
    val h = hw.placeHex[g.place]
    if (!staysHome(g) || b.spreadHex != h.i) return Camps.only(g.place)
    val ps = arrayListOf(g.place.i); val ss = arrayListOf(max(0f, b.spread.home))
    for (d in 0 until 6) {
        val s = b.spread[d]; if (s < CAMP_LEAST) continue
        val q = hex.neighbour(h, d); if (q.none || hw.placesOf(q).isEmpty()) continue
        ps += hw.firstPlaceIn(q).i; ss += s
    }
    val sum = ss.sum()
    if (ps.size == 1 || sum <= 0f) return Camps.only(g.place)
    return Camps(ps.toIntArray(), FloatArray(ss.size) { ss[it] / sum })
}

/**
 * The hearth's fuel cover about [g]'s camps ([fuelCover] at each, by its share of the time: [camps]), as the wood it has
 * burnt since it came to this camp has thinned what lies near it ([fuelWorn]).
 */
internal fun GroupWorld.campFuel(g: HexGroup, c: Camps = camps(g)): Float { val f = campFuelFresh(g, c); return f * fuelWorn(g, f) }

/** The hearth's fuel cover about [g]'s camps as a band new to them would find it ([campFuel] before [fuelWorn]). */
internal fun GroupWorld.campFuelFresh(g: HexGroup, c: Camps = camps(g)): Float {
    var f = 0f; for (k in 0 until c.size) f += c.shares[k] * fuelCover(c.place(k)); return f
}

/**
 * How much slower [g]'s firewood comes, 0..1 (1 at a new camp), for the weeks it has kept its camp on this ground ([Band.groundWeeks],
 * which a move or a shift of camp in the hex starts again): what its hearths have burnt there ([HEARTH_WOOD], [NIGHT_WOOD]) has cleared the wood easy to
 * pick up ([EASY_FUEL] of the cover's worth, [cover]) out to a ring round the camp, and each trip walks out past it and
 * back, against a day's usual walk for wood ([WOOD_WALK_KM]). Thin cover and a big band clear it sooner, and other bands
 * camped in the same place thin what lies past it.
 */
internal fun GroupWorld.fuelWorn(g: HexGroup, cover: Float): Float {
    val b = g.band ?: return 1f
    if (cover <= 0f || g.size <= 0) return 1f
    val burnt = woodBurntHere(g, b); val easy = EASY_FUEL * 3f * cover
    val clearedKm = sqrt(burnt / (PI.toFloat() * easy)) / 1000f
    // (Past its own ring, the other camps in the place have cleared their share of the easy wood too ([groundBurnt]): what
    // is left lies the thinner, at least a twentieth.)
    val p = g.place
    val left = max(0.05f, 1f - max(0f, groundBurnt[p.i] - burnt) / (easy * land.m2(p)))
    return left / (1f + 2f * clearedKm / WOOD_WALK_KM)
}

/** The wood [g]'s hearths have burnt on this ground, kg ([Band.groundWeeks], [HEARTH_WOOD], [NIGHT_WOOD]). */
internal fun GroupWorld.woodBurntHere(g: HexGroup, b: Band) = b.groundWeeks * g.size * (HEARTH_WOOD * days.toFloat() / ticks + NIGHT_WOOD)

/**
 * The week's cold for [g]'s band [b] over its camps ([camps]), each at its own air, by its share: at its home camp its houses
 * as far as they shelter it ([house]: whole where it lives in them), away from them its brush shelters only; the fire it
 * keeps ([fire]) at each. Mixed camp by camp, not at a mean air, since the cold kills unevenly.
 */
internal fun GroupWorld.campWarmth(g: HexGroup, b: Band, weather: Weather, fire: Float = b.fire,
    house: Float = if (b.atHome) b.house else 0f, c: Camps = camps(g)): Warmth {
    if (c.size == 1) return b.warmth(airAt(c.place(0), weather), fire, house, days)
    var extra = 0f; var odds = 0f; var debt = 0f; var pace = 0f; var campPace = 0f
    for (k in 0 until c.size) {
        val s = c.shares[k]; val w = b.warmth(airAt(c.place(k), weather), fire, if (k == 0) house else 0f, days)
        extra += s * w.extra; odds += s * w.odds; debt += s * w.debt; pace += s * w.pace; campPace += s * w.campPace
    }
    return Warmth(extra, odds, debt, pace, campPace)
}

/** The water [g]'s people sweat away this week over its camps ([camps]), litres a person a day. */
internal fun GroupWorld.campSweat(g: HexGroup, weather: Weather, c: Camps = camps(g)): Float {
    var l = 0f; for (k in 0 until c.size) l += c.shares[k] * BodyHeat.sweatLitres(airAt(c.place(k), weather)); return l
}

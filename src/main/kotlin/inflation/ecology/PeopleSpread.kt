package inflation.ecology

import inflation.ecology.trace.*
import inflation.Part
import inflation.world.Hex
import inflation.world.Weather
import inflation.world.Place
import inflation.world.Date
import inflation.world.SPRING_C
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * How people spread over the land, bands holding their home hex ([staysHome]): not by treks, but as a band's
 * daughters settle where there is room within a few days' walk ([findHome]), as households drift year by year from a hex
 * crowded for what it offers to a roomier one beside it ([spreadYear]), and as a band tied to no spot moves to a hex
 * beside that gives more food a head now ([moveCamps]). One measure for all three: a hex's people against how well its ground suits
 * people ([hexSuit]: its places' suitable area, km²), its crowding.
 *
 * Why (Olli, 10 Nov 2026): with daughters taking only an empty hex beside the parent's, people spread only from the edge
 * of each patch of held hexes; a world's people levelled off where its start left them, a world started with more bands
 * higher (overpop698: x0.5 0.03-0.05 per km², x4 0.10-0.12 after 300 years). The spread of farming went on at about a
 * kilometre a year (Ammerman and Cavalli-Sforza 1971, from memory: to check), by many short moves, not by long ones.
 * The rates below are estimates, to be measured against that.
 */

/** How far by the going a daughter band weighs for its home: three days' walk ([DAY_WALK_KM]), what kin know. Before, three rings of hexes. */
internal const val SPREAD_KM = 3f * DAY_WALK_KM
/** How much less a hex a day's walk further off is worth to a daughter band than one nearer: the further, the less known. */
internal const val SPREAD_RING_KEEP = 0.7f
/** The fewest grown people who leave together: a household or two. */
internal const val SEEP_ADULTS = 3


/**
 * Of a band past its easy size ([HexGroups.easySize]), the chance a year that those it holds beyond it leave ([discord]).
 * Forager households move between camps every few weeks (Lee 1979, Woodburn 1982, from memory); a year's single draw at
 * this chance keeps the band near its easy size whatever its growth. An estimate.
 */
internal const val DISCORD_LEAVE = 0.5f

/**
 * Land fit for foragers, for the census: a hex whose ground suits people ([hexSuit]) over at least this share of its area.
 * Olli (10 Nov 2026): all such land should hold people at least sparsely, the status quo from which farming builds
 * denser numbers. An estimate.
 */
internal const val FORAGE_LAND = 0.2f

/**
 * Whether band [g] wants for food: its people's reserves fell below [FERTILE_RESERVE] of full at some step of its year
 * ([Band.fatLow]; read once a year they missed the lean months, fit699e), where its mothers
 * conceive the less ([reserveFertility]). Only then do its buds leave its hex ([findHome]) and its households move off
 * ([spreadYear]). Foragers spread to new country as their own grows short in its worst season, not because the next
 * valley holds fewer people (Binford 2001, Kelly 2013, from memory: density follows what the leanest season gives). So a
 * hex fills to what its food carries, many bands on rich ground and one thin band on poor, before people move on.
 * (The band's lean days, [Band.leanDays], were tried first: they count the seasons' shortfall before the larder pays, so
 * nearly every band had them, fit699d.)
 */
internal fun wantsFood(g: HexGroup) = (g.band?.fatLow ?: (g.fat / g.species.maxFatDays.coerceAtLeast(1f))) < FERTILE_RESERVE

/** How well hex [h]'s ground suits [s]: its places' area weighted by how they suit the kind ([HexFauna.startWeight]), km². */
internal fun HexGroups.hexSuit(s: Species, h: Hex): Float {
    var w = 0f
    for (pi in hw.placesOf(h)) w += fauna.startWeight(s, Place(pi))
    return w
}

/**
 * Share of the palatable forage standing on the ground (grass and browse) that comes to people as game a year: grazers and
 * browsers make some few per cent of their forage into flesh a year, and hunters take a fraction of that (an estimate, of
 * the order of secondary production in grassland, Coe et al. 1976, from memory, and a hunter's take of a fifth).
 */
internal const val GAME_OF_FORAGE = 0.01f
/** Share of the roots in the ground that people dig a year where they live on them (an estimate). */
internal const val ROOTS_TAKEN = 0.1f
/**
 * Share of the fish a band could catch at most step by step ([HexWater.fishWithin]) that it lands over a year: small, as
 * the model's bands eat next to no fish (diet censuses since 2026-10-22; Olli 2026-11-10). An estimate.
 */
internal const val FISH_TAKEN = 0.03f

/**
 * Share of the year's mast ([HexFood.mastMade]) and fallen grass seed ([HexFood.seedMade]) a band gathers and lays up, as
 * [placeFood] counts them: the storable staples that carry a band through the lean months, as acorns, nuts and wild cereals
 * carried the Natufians (docs/design/natufian-country.md). Fitted (ho1224, the held hexes of temperate forest at year 30
 * of w1218) so that mast stands to the game of forage in the measure as it does to meat in what bands eat there, 17.7% to
 * 42% of their food: an estimate, to tune.
 */
internal const val STORED_TAKEN = 0.09f

/**
 * What place [p] gives people a year, kg of food: game off its forage ([GAME_OF_FORAGE]), roots dug from its ground
 * ([ROOTS_TAKEN]), and the mast and grass seed a band lays up ([STORED_TAKEN]). Fresh fruit, which keeps only dried and
 * comes in its season, is left out. (Left out too, the mast and seed, the measure ranked the forest's hexes over the
 * Mediterranean woodland's, 1.3-2 times, though the woodland makes 1.7 times the forest's mast a km² and several times its
 * seed, and so bands started and budded into the forest: ho1224.) (Forager density follows the land's productivity and,
 * where it is cold, its waters: Binford 2001, Kelly 2013, from memory.) A measure for where people start and spread to,
 * against how many hold it; not food anyone eats. A new world has made no mast or seed yet ([HexFood.madeYears] 0), and
 * starts on the rest.
 */
internal fun HexGroups.placeFood(p: Place): Float {
    val m2 = land.areaKm2[p.i] * 1e6f
    val forage = land.palatable[p.i] * (land.plants.herb[p.i] + land.plants.shrub[p.i]) * m2
    val food = fauna.food
    return forage * GAME_OF_FORAGE + food.roots[p.i] * m2 * ROOTS_TAKEN + (food.mastMade[p.i] + food.seedMade[p.i]) * m2 * STORED_TAKEN
}

/** What hex [h] gives people a year, kg of food: its places' ([placeFood]) and the fish of its waters ([FISH_TAKEN]). */
internal fun HexGroups.hexFood(h: Hex): Float {
    var kg = 0f
    for (pi in hw.placesOf(h)) kg += placeFood(Place(pi))
    return kg + hexFish(h)
}

/** The fish and shellfish within reach of hex [h] that people land a year, kg ([FISH_TAKEN]); not the spring run, which comes in its season. */
private fun HexGroups.hexFish(h: Hex): Float {
    val fish = fauna.water.fishWithin(h, 1f, HexWater.Catch.FISH) + fauna.water.fishWithin(h, 1f, HexWater.Catch.SHELLFISH)
    return fish * Date.DAYS_PER_YEAR / days * FISH_TAKEN
}

/** The foods [hexFoodNow] counts, for a probe's breakdown of it. */
internal enum class SeasonFood { GAME, ROOTS, FRUIT, MAST, SEED, FINDS, FISH }

/**
 * Of each food standing in a place this week, the share a band camped there takes over a stay
 * ([inflation.Tuning.bandFlowWeeks]), for how its time is drawn over its ground ([hexFoodNow]). Ripe fruit, grass seed and
 * small finds go within weeks; mast lies for months and piles up; the root stock is the work of years; game and fish
 * breed back. Fitted (camp1219, w1218-2 at year 30, temperate forest) so that the foods' shares of the pull at loose bands'
 * homes over the year come near their shares of what bands eat (big game about a third, fish a fifth, mast a fifth,
 * small finds, fruit, seed and roots the rest; docs/design/seasonal-spread.md): estimates, to tune.
 */
internal const val GAME_TAKEN_STAY = 0.015f
internal const val ROOTS_TAKEN_STAY = 1.3e-4f
internal const val FRUIT_TAKEN_STAY = 0.0036f
internal const val MAST_TAKEN_STAY = 6.8e-4f
internal const val SEED_TAKEN_STAY = 0.018f
internal const val FINDS_TAKEN_STAY = 0.18f
/** Of the fish a band lands a year ([hexFish]), the share counted for a stay in [hexFoodNow] (as [GAME_TAKEN_STAY]), over the stays of a year. */
internal const val FISH_TAKEN_STAY = 0.24f

/**
 * What hex [h] gives people of kind [s] now, as a year of it at this week's rate, in units of food's worth
 * ([Nourishment]: a kg of each food by its energy), at what a stay takes of each ([GAME_TAKEN_STAY] and the rest): over
 * each place's area as it suits them ([HexFauna.startWeight]), the game standing that they can catch
 * ([GroupWorld.preyHere], as hunted down or grown back), the roots they can dig this week ([HexFood.diggable]: none in
 * frozen ground, less in baked), the ripe fruit, fallen mast, ripe grass seed and small finds standing this week, so these
 * follow their seasons; and its fish. For how a band's time is drawn over its ground ([flowSpreads]): unlike [hexFood], it sees the game a band
 * has hunted out and the foods of the season. Into [parts], if given, each food's share ([SeasonFood]), added to.
 */
internal fun HexGroups.hexFoodNow(s: Species, h: Hex, parts: FloatArray? = null): Float {
    val food = fauna.food
    val stays = Date.DAYS_PER_YEAR / (inflation.DAYS_PER_WEEK * tuning.bandFlowWeeks)
    var game = 0f; var roots = 0f; var fruit = 0f; var mast = 0f; var seed = 0f; var finds = 0f
    for (pi in hw.placesOf(h)) {
        val p = Place(pi)
        // (Weighed by how the place suits people to live on, [HexFauna.startWeight]: its ground, its worst month's cold or
        // heat and its water. move736: on food alone, bands moved to game-rich dry and open country and died there of
        // exposure and thirst.)
        val w = fauna.startWeight(s, p); if (w <= 0f) continue
        val km2 = 1e6f * w
        game += preyHere(s, p) * w
        roots += food.diggable(p) * km2
        fruit += food.fruit[pi] * km2; mast += food.peopleMast(Place(pi)) * km2; seed += food.seeds[pi] * km2; finds += food.finds[pi] * km2
    }
    val g = game * GAME_TAKEN_STAY * stays * Nourishment.PREY
    val r = roots * ROOTS_TAKEN_STAY * stays * Nourishment.ROOTS
    val f = fruit * FRUIT_TAKEN_STAY * stays * Nourishment.FRUIT
    val m = mast * MAST_TAKEN_STAY * stays * Nourishment.MAST
    val sd = seed * SEED_TAKEN_STAY * stays * Nourishment.GRAIN
    val fi = finds * FINDS_TAKEN_STAY * stays * Nourishment.FINDS
    val fish = hexFish(h) * FISH_TAKEN_STAY * Nourishment.FISH
    if (parts != null) {
        parts[SeasonFood.GAME.ordinal] += g; parts[SeasonFood.ROOTS.ordinal] += r; parts[SeasonFood.FRUIT.ordinal] += f
        parts[SeasonFood.MAST.ordinal] += m; parts[SeasonFood.SEED.ordinal] += sd; parts[SeasonFood.FINDS.ordinal] += fi
        parts[SeasonFood.FISH.ordinal] += fish
    }
    return g + r + f + m + sd + fi + fish
}

/** The people of the bands living in each hex, by the hex's index, those in [also] counted too (bands made this step). */
internal fun HexGroups.bandPeopleByHex(also: List<HexGroup> = emptyList()): FloatArray {
    val people = FloatArray(hex.size)
    for (g in groups) if (g.alive && g.band != null) people[hw.placeHex[g.place].i] += g.size.toFloat()
    for (g in also) if (g.alive && g.band != null) people[hw.placeHex[g.place].i] += g.size.toFloat()
    return people
}

/** Whether any band living in each hex wants for food ([wantsFood]), by the hex's index: its ground is full. */
internal fun HexGroups.hexesWanting(): BooleanArray {
    val w = BooleanArray(hex.size)
    for (g in groups) if (g.alive && g.band != null && wantsFood(g)) w[hw.placeHex[g.place].i] = true
    return w
}

/**
 * Where band [n], just split off its parent ([splitOff], at the parent's place), makes its home when bands hold their
 * home hex ([staysHome]): split off a village, in the village while its ground feeds them; else an empty hex beside its parent's if there is one (the richest of them), so settlement spreads at
 * its edge (night705: without it, buds stayed home, the held share fell from 7% to 5-6% and bands grew to 40-46);
 * else the nearest hex whose ground still feeds the people on it. Either way not a hex of a kind where people have grown fewer
 * by the lore ([fareShuns], [PeopleFare]: an empty steppe hex looked rich by its grass and drew buds to die there), save as a last resort.
 * Before (sink1228): the empty hex by its food alone. It stays in its parent's hex unless
 * some band there wants for food ([wantsFood]: its people's reserves fell low at some step of its year); else it goes to
 * the nearest day's walk of going, within [SPREAD_KM], holding a hex where no band wants, and in it to the hex with the most
 * food a head once it is there ([hexFood]). Forager groups split off within or beside their home range and move on only
 * as it grows short (Binford 2001, Kelly 2013, from memory), so a rich hex fills with several bands before its buds go,
 * and a poor one sends them on with one. Where every hex within reach wants, it goes where food a head is most, as
 * before (an ideal free distribution: Fretwell and Lucas 1970). People spread by such budding a few hexes at a time,
 * never on a trek. (It carries what it took from its parent: the move itself is charged at its first camp there,
 * [campAndCache], as any band's leaving; it walks there by the ground, [moveCamp].) The rule before (2026-11-10, fit699h-dens704): always the most food a head,
 * held or empty alike, which while food never ran short sent every bud to an empty hex: one band a hex.
 */
internal fun HexGroups.findHome(n: HexGroup, born: List<HexGroup>, weather: Weather) {
    val from = hw.placeHex[n.place]
    // (A band split off a village, its parent at home in its houses here, stays in its village as a group of its own while no
    // band here wants for food: villages grew by their people staying on, house by house (Kuijt 2000; Flannery 2002, from
    // memory), where a roaming band's bud takes up the range next door. Olli, 12 Nov 2026: bands gather into villages.)
    val nb = n.band
    if (nb != null && nb.houseHex == from && nb.house > 0.05f && !hexesWanting()[from.i]) { stats.meeting(Met.BANDS_STAYED_IN_THEIR_VILLAGE); return }
    val people = bandPeopleByHex(born)
    // (First an empty hex beside its parent's, the one whose ground gives most: daughters take up the range next door.)
    var empty = Hex.NONE; var emptyFood = 0f
    for (d in 0 until 6) {
        val q = hex.neighbour(from, d)
        if (q.none || hw.placesOf(q).isEmpty() || people[q.i] > 0f || shuns(n, q) || fareShuns(from, q)) continue
        val f = hexFood(q)
        if (f > emptyFood) { emptyFood = f; empty = q }
    }
    // (Every move by the ground, wearing the way: [moveCamp]. With no way there it does not go.)
    if (!empty.none && moveCamp(n, empty, weather)) { homeLeft(n); stats.meeting(Met.BANDS_BUDDED_OUT); return }
    val wanting = hexesWanting()
    if (!wanting[from.i]) { stats.meeting(Met.BANDS_BUDDED_IN_PLACE); return }
    val own = n.size.toFloat()
    var best = Place.NONE
    val bestV = hexFood(from) / (people[from.i] + own)
    // (Failing a day's walk that feeds, the most food a head over all of them.)
    var fallback = Place.NONE; var fallbackV = bestV
    // (Day's walk by day's walk of the going from its parent's hex, as its move goes ([moveCamp]): not across a strait.)
    val reach = searchedAtLeast(n, from, SPREAD_KM, weather)
    var keep = 1f
    for (r in 1..(SPREAD_KM / DAY_WALK_KM).roundToInt()) {
        keep *= SPREAD_RING_KEEP
        var ringV = 0f
        reach.forEachWithin(r * DAY_WALK_KM) { h, km ->
            if (h == from || km <= (r - 1) * DAY_WALK_KM || hw.placesOf(h).isEmpty() || shuns(n, h)) return@forEachWithin
            val v = hexFood(h) / (people[h.i] + own)
            if (!wanting[h.i] && v > ringV && !fareShuns(from, h)) { ringV = v; best = hw.firstPlaceIn(h) }
            if (keep * v > fallbackV) { fallbackV = keep * v; fallback = hw.firstPlaceIn(h) }
        }
        if (!best.none) break
    }
    if (best.none) best = fallback
    if (best.none || !moveCamp(n, hw.placeHex[best], weather)) { stats.meeting(Met.BANDS_BUDDED_IN_PLACE); return }
    homeLeft(n)
    stats.meeting(Met.BANDS_BUDDED_OUT)
}

/**
 * Once a year (the step that holds the year's first month start, whatever its length): bands that hold their home hex
 * split along their fortunes ([splitByFortune]) or by discord past their easy size ([discord]). (Households no longer seep
 * by a yearly draw into a roomier hex beside: those who camp lastingly there become a band of their own, [moveCamps].)
 * Returns the bands made, to be added to the groups.
 */
@Part("people: spread")
internal fun HexGroups.spreadYear(date: Date, weather: Weather): List<HexGroup> {
    val made = ArrayList<HexGroup>()
    val people = bandPeopleByHex()
    val wanting = hexesWanting()
    val bandsIn = HashMap<Int, ArrayList<HexGroup>>()
    for (g in groups) if (g.alive && g.band != null) bandsIn.getOrPut(hw.placeHex[g.place].i) { ArrayList() } += g
    for (g in groups.toList()) {
        val b = g.band ?: continue
        if (!g.alive || !staysHome(g)) continue
        if (!splitByFortune(g, b, bandsIn, made)) discord(g, b, date, weather, people, wanting, bandsIn, made)
    }
    // (The year's lowest reserves start afresh once read: [Band.fatLow]. The buds of the year to come read it as they part.)
    for (g in groups) g.band?.let { b -> b.fatLow = g.fat / g.species.maxFatDays.coerceAtLeast(1f) }
    // (The lore of how people fare in each kind of hex fades a year's worth: [fadeFare].)
    fadeFare()
    return made
}

/**
 * At each month's start, bands that hold their home hex ([staysHome]) answer where their time has lain over the seasons
 * ([Band.lasting], docs/design/band-flow.md part 4), in place of moving whole for food only when hungry and tied to nothing
 * (the rule before, which left houses only ever spreading: a band with houses never moved). Of the hex beside where most
 * of its lasting time lies:
 * - past [DRIFT_SHARE] of it, and more than at home: its home drifts there ([moveCamp], walking over), its spread re-centred
 *   on it ([recentred]). Its houses stay where they stand and weather away unused.
 * - else past [SPLIT_SHARE]: those who camp there, that share of its people, become a band of their own with that hex for
 *   home ([splitOff]), if they and those left can each live alone ([SMALL_BAND] grown); the leavers take their share of
 *   goods and stores, keep their ties and carry its customs, as any split.
 * None of it in the place's cold months (usual temperature below [SPRING_C]): a band winters where it has sheltered.
 * Houses, stores and fields at home pull its spread home ([spreadCost], [pinnedHome]), so they hold a band by what leaving
 * them costs, not by a lock; standing houses free for it beside pull it there ([flowSpreads]: before, a band off its houses
 * was moved back to them within a month and drifted off again, some 300 times a year each on w1202, flow4-shoals-ab).
 * Returns the bands made.
 */
@Part("people: camps moved")
internal fun HexGroups.moveCamps(weather: Weather): List<HexGroup> {
    val made = ArrayList<HexGroup>()
    for (g in groups.toList()) {
        val b = g.band ?: continue
        if (!g.alive || !staysHome(g)) continue
        val from = hw.placeHex[g.place]
        if (b.spreadHex != from.i) continue
        // (Not in its place's cold months: it winters where it has thatched its huts or lives in its houses, and leaving them then
        // left its people in the open. flow825-ab: drifting and splitting in any month, exposure deaths rose 0 -> 4.6 per 1000
        // on w1202-1. Olli's rule: housed bands don't leave their houses, above all in winter.)
        if (weather.usualTemperature(weather.date.month, g.place) < SPRING_C) continue
        val l = b.lasting
        val d = l.mostBeside()
        if (d < 0) continue
        val q = hex.neighbour(from, d)
        // (Nor into a kind of hex where people grow fewer by the lore ([fareShuns]): it may forage there in its season, but does
        // not make it home. kindfare1229: homes drifting with their round carried 10-19 thousand people into the steppe over 20
        // years, against some 2 thousand by budding.)
        if (q.none || hw.placesOf(q).isEmpty() || shuns(g, q) || fareShuns(from, q)) continue
        val share = l[d]
        if (share >= DRIFT_SHARE && share > l.home) {
            if (!moveCamp(g, q, weather)) continue
            b.spread.setTo(recentred(b.spread, from, q)); b.lasting.setTo(recentred(l, from, q))
            b.spreadHex = q.i; b.houseKgDay = Long.MIN_VALUE
            stats.meeting(Met.BANDS_RELOCATED)
            note(g) { "its home followed most of its time to the hex beside" }
        } else if (share >= SPLIT_SHARE) {
            val adults = Math.round(g.adults * share)
            if (adults < SMALL_BAND || g.adults - adults < SMALL_BAND || wayKm(g, from, q, weather) == null) continue
            val young = g.young * adults / g.adults
            g.adults -= adults; g.young -= young
            val n = splitOff(g, adults, young)
            moveCamp(n, q, weather)
            homeLeft(n)
            // (Those who camped there are gone: the band's time there starts afresh from nothing.)
            b.spread[d] = 0f; b.lasting[d] = 0f
            renormal(b.spread); renormal(b.lasting)
            made += n
            stats.meeting(Met.BANDS_SPLIT); stats.meeting(Met.HOUSEHOLDS_SEEPED)
            note(g) { "those camped lastingly in the hex beside became a band of their own there: %d grown".format(adults) }
        }
    }
    return made
}

/** [r]'s shares made whole again (all home if none is left). */
private fun renormal(r: HexRing) { val s = r.sum(); if (s > 0f) for (k in r.a.indices) r.a[k] /= s else r.allHome() }

/** A band leaving its parent's hex does not take its parent's houses as its home: they are the parent's. */
/**
 * Starving band [g] ([flees]) has gone from hex [from] to make its home where it foresaw food ([GroupPlanner]): its people's
 * time starts afresh at the new home, its houses are left behind ([homeLeft]); what it cannot carry it caches at the old camp
 * as any camp move does ([campAndCache]).
 */
internal fun GroupWorld.fledHome(g: HexGroup, b: Band, from: Hex) {
    if (b.spreadHex != from.i) return
    val to = hw.placeHex[g.place]
    b.spread.allHome(); b.lasting.allHome(); b.spreadHex = to.i; b.houseKgDay = Long.MIN_VALUE
    if (b.houseHex != to) { b.houseHex = Hex.NONE; b.house = 0f; b.atHome = false }
    stats.meeting(Met.BANDS_FLED_HUNGER)
}

private fun HexGroups.homeLeft(n: HexGroup) {
    val b = n.band ?: return
    if (b.houseHex != hw.placeHex[n.place]) { b.houseHex = Hex.NONE; b.house = 0f; b.atHome = false }
}

/**
 * Once a year, band [g] past its easy size ([HexGroups.easySize]) quarrels, and at [DISCORD_LEAVE] those beyond it leave
 * (Olli, 11 Nov 2026: band size is not all food; group dynamics split bands). Enough to live alone ([SMALL_BAND] grown) go
 * as a band of their own and settle as any daughter band ([findHome]: an empty hex beside first). Fewer, a household or
 * two ([SEEP_ADULTS] at least), join the band of the same mind in its hex or one beside, whose people do not want for food
 * ([wantsFood]), with the most room under its own easy size; with none, the band splits in two camps that can each live
 * alone, [SMALL_BAND] grown going (discord711: with none taking them in, bands stayed up to a small band past their easy
 * size and drifted from 27 to 35-38 people over 60 years); too small for that, they stay. Fed or not: households leave a camp
 * over quarrels, not only hunger. [people] and [bandsIn] are kept up to date; bands made go to [made]. Returns whether
 * anyone left.
 */
@IgnorableReturnValue private fun HexGroups.discord(g: HexGroup, b: Band, date: Date, weather: Weather, people: FloatArray, wanting: BooleanArray,
                              bandsIn: HashMap<Int, ArrayList<HexGroup>>, made: MutableList<HexGroup>): Boolean {
    val over = g.size - easySize(g)
    // (A band grown small again, below its kind's easy size, needs its way no longer: it lapses a step at a time.)
    if (b.disputeWay != DisputeWay.LEAVING && g.size < g.species.maxGroupSize / 2 && rnd.nextFloat() < DISPUTE_LAPSE) {
        b.disputeWay = DisputeWay.entries[b.disputeWay.ordinal - 1]; stats.meeting(Met.BANDS_LET_A_DISPUTE_WAY_LAPSE)
    }
    if (over <= 0 || rnd.nextFloat() >= DISCORD_LEAVE) return false
    val adults = min(over * g.adults / g.size, g.adults - SMALL_BAND)
    if (adults < SEEP_ADULTS) return false
    val young = g.young * adults / g.adults
    val h = hw.placeHex[g.place]
    // (Where leaving is dear, tied to its spot or with no empty hex beside, the band may take up the next way of settling
    // quarrels; its people leave this time all the same.)
    if (b.disputeWay != DisputeWay.HEADMAN && (b.livesFixed() || (0 until 6).none { d -> hex.neighbour(h, d).let { q ->
            !q.none && hw.placesOf(q).isNotEmpty() && people[q.i] <= 0f } }) && rnd.nextFloat() < DISPUTE_TAKE_UP) {
        b.disputeWay = DisputeWay.entries[b.disputeWay.ordinal + 1]; stats.meeting(Met.BANDS_TOOK_UP_A_DISPUTE_WAY)
    }
    // (A camp of their own: those beyond the easy size if they are enough to live alone; else, with no camp nearby to take
    // them in (below), [SMALL_BAND] of them, those who side with them going along, if as many stay.)
    fun ownCamp(going: Int): Boolean {
        val goingYoung = g.young * going / g.adults
        g.adults -= going; g.young -= goingYoung
        val n = splitOff(g, going, goingYoung)
        findHome(n, made, weather)
        val to = hw.placeHex[n.place]
        people[h.i] -= n.size; people[to.i] += n.size
        bandsIn.getOrPut(to.i) { ArrayList() } += n
        made += n
        stats.meeting(Met.BANDS_SPLIT_BY_DISCORD)
        return true
    }
    if (adults >= SMALL_BAND) return ownCamp(adults)
    // (Too few to live alone: the camp nearby with most room for them.)
    var into: HexGroup? = null; var room = adults + young - 1
    for (d in -1 until 6) {
        val q = if (d < 0) h else hex.neighbour(h, d)
        // (Only a camp they can walk over to, by the ground: [joinOver].)
        if (q.none || wanting[q.i] || bandsIn[q.i].isNullOrEmpty() || (q != h && wayKm(g, h, q, weather) == null)) continue
        for (o in bandsIn[q.i].orEmpty()) {
            val ob = o.band ?: continue
            if (o === g || !o.alive || ob.mind != b.mind || !staysHome(o)) continue
            val r = easySize(o) - o.size
            if (r > room) { room = r; into = o }
        }
    }
    val o = into ?: return if (g.adults >= 2 * SMALL_BAND) ownCamp(SMALL_BAND) else false
    g.adults -= adults; g.young -= young
    val n = splitOff(g, adults, young)
    people[h.i] -= n.size; people[hw.placeHex[o.place].i] += n.size
    if (joinOver(o, n, weather, stepOf(date))) stats.meeting(Met.HOUSEHOLDS_LEFT_IN_DISCORD)
    else { people[hw.placeHex[o.place].i] -= n.size; people[h.i] += n.size; made += n }
    return true
}

/**
 * Once a year, band [g] whose fortunes lie apart past [UNEVEN_SPLIT] ([Band.unevenness]) splits along them: the group is the
 * smallest unit and holds its property alike (Olli 2026-11-11), so its poorer half goes its own way as a band of its own, at
 * the same camp, and inequality now lies between the two. Each takes its share by heads, then the poorer gives the richer
 * the unevenness of its share of the stores, seed corn and herds, so that a head of the richer holds 1 + u of the mean
 * and one of the poorer 1 - u. Both start even. Wealth keeps them apart after ([becomeOne], [WEALTH_APART]). A band too
 * small to make two that live alone ([SMALL_BAND] grown each) stays as it is. Returns whether it split.
 */
private fun HexGroups.splitByFortune(g: HexGroup, b: Band, bandsIn: HashMap<Int, ArrayList<HexGroup>>, made: MutableList<HexGroup>): Boolean {
    val u = b.unevenness
    if (u < UNEVEN_SPLIT || g.adults < 2 * SMALL_BAND) return false
    val adults = g.adults / 2; val young = g.young * adults / g.adults
    g.adults -= adults; g.young -= young
    val n = splitOff(g, adults, young)
    val nb = n.band ?: return true
    // (The poorer half gives back [u] of its share: of its food, its seed corn and its herd.)
    moveFood(n, g, n.larder * u)
    val corn = nb.seedCorn * u; nb.seedCorn -= corn; b.seedCorn += corn
    val nBred = nb.herds.bred()
    for (k in 0 until min(nb.herds.herd.size, b.herds.herd.size)) {
        val x = nb.herds.herd[k] * u
        if (x <= 0f) continue
        nb.herds.herd[k] -= x; b.herds.addBred(k, x, nBred[k])
    }
    b.unevenness = 0f; nb.unevenness = 0f
    bandsIn.getOrPut(hw.placeHex[n.place].i) { ArrayList() } += n
    made += n
    stats.meeting(Met.BANDS_SPLIT_ALONG_FORTUNES)
    return true
}

/**
 * The unevenness past which a band splits along its fortunes ([splitByFortune]), and how much more food a head one band at home
 * must keep than another ([keptDays]) for the two to stay apart rather than become one ([becomeOne]). Estimates: no source
 * gives when people living together part over wealth; set so that a split at [UNEVEN_SPLIT] (a head of the richer keeping
 * (1 + 0.3) / (1 - 0.3), near twice, the poorer's) stays apart.
 */
internal const val UNEVEN_SPLIT = 0.3f
internal const val WEALTH_APART = 1.5f

/** Whether band [g] keeps off hex [h]: it was driven from it, and still fears those who drove it off ([Band.keptFrom]). */
internal fun shuns(g: HexGroup, h: Hex) = g.band?.keptFrom(h) == true

/**
 * The share of its households a band driven from its home ([driveOff]) sends to kin elsewhere ([scatterBeaten]). An estimate:
 * the beaten scatter, and many take refuge with kin and allies rather than stay with the band (Chagnon on the Yanomamo,
 * Meggitt 1977 on the Mae Enga, from memory: to check).
 */
internal const val DEFEAT_SCATTER = 0.3f

/**
 * The bands driven from their homes in this step's raids ([HexGroups.beaten]), when bands hold their home hex ([staysHome])
 * (docs/design/vacating-a-hex.md, Olli 2026-11-11). Before, a band beaten at home lost its houses but stayed in the hex,
 * beside those who beat it. Now, for each one still alive:
 * - [DEFEAT_SCATTER] of its households, in parties of [SEEP_ADULTS] grown people with their share of the young, go to the
 *   nearest kin band within a day's walk ([kinReachKm]) that is not of the raiders' line, and join it ([mergeAndPair]);
 * - the rest moves its camp to the empty hex beside that lies farthest from the raiders' home (the one whose ground gives
 *   most, of those as far), never back to one it shuns ([shuns]);
 * - with no empty hex beside, or too few left to live alone ([SMALL_BAND]), the whole band joins that kin band if it has
 *   room; failing all, it stays.
 * The hex it left is kept off by its line while the feud lasts ([Band.keptFrom]); the raiders take it up only as their own
 * buds and households would any empty hex ([findHome], [spreadYear]). Returns the parties made, to be added to the groups.
 */
@Part("people: the beaten scatter")
internal fun HexGroups.scatterBeaten(date: Date, weather: Weather): List<HexGroup> {
    val made = ArrayList<HexGroup>()
    if (beaten.isEmpty()) return made
    val list = beaten.toList(); beaten.clear()
    for ((o, byHex) in list) {
        val ob = o.band ?: continue
        if (!o.alive || !staysHome(o)) continue
        val people = bandPeopleByHex(made)
        val h = hw.placeHex[o.place]
        // (The kin band to take refuge with: the nearest of most kinship, not of the raiders' line, with room for them.)
        val raiders = ob.drivenBy
        var host: HexGroup? = null; var hostKin = -1f
        // (Among the bands it can walk to ([kinReachKm], by the ground), the nearer by the going the likelier.)
        val most = kinReachKm(); val reach = reachOf(o, h, most, weather)
        val near = HashMap<Hex, Float>()
        for (i in 0 until reach.hexes.size) if (reach.dist[i] <= most) near[reach.hexes[i]] = reach.dist[i]
        for (k in groups) {
            if (k === o || !k.alive) continue
            val km = near[hw.placeHex[k.place]] ?: continue
            val kb = k.band ?: continue
            if (kb.mainLineage() == raiders || kb.mind != ob.mind || k.size + SEEP_ADULTS > maxSize(k)) continue
            val kin = kinPull(ob, kb, km)
            if (kin > hostKin) { hostKin = kin; host = k }
        }
        // (The hex to move to: empty, beside, farthest from the raiders' home; of those as far, the one whose ground gives most.)
        var to = Hex.NONE; var toKm = -1.0; var toFood = 0f
        for (d in 0 until 6) {
            val q = hex.neighbour(h, d)
            if (q.none || hw.placesOf(q).isEmpty() || people[q.i] > 0f || shuns(o, q) || wayKm(o, h, q, weather) == null) continue
            val km = goalKm(o, byHex, q, weather); val f = hexFood(q)
            if (km > toKm + 1e-6 || (km > toKm - 1e-6 && f > toFood)) { to = q; toKm = km; toFood = f }
        }
        val parties = if (host == null) 0 else (o.adults * DEFEAT_SCATTER / SEEP_ADULTS).toInt()
        if (to.none || o.adults - parties * SEEP_ADULTS < SMALL_BAND) {
            val k = host
            if (k != null && k.size + o.size <= maxSize(k)) {
                if (!joinOver(k, o, weather, stepOf(date))) continue
                stats.meeting(Met.BEATEN_BANDS_JOINED_KIN)
                note(o) { "driven from its home, joined kin band #%d".format(k.id) }
            }
            continue
        }
        val k = host
        if (k != null) repeat(parties) {
            val young = o.young * SEEP_ADULTS / o.adults
            o.adults -= SEEP_ADULTS; o.young -= young
            val n = splitOff(o, SEEP_ADULTS, young)
            moveCamp(n, hw.placeHex[k.place], weather)
            made += n
            stats.meeting(Met.BEATEN_HOUSEHOLDS_TO_KIN)
        }
        moveCamp(o, to, weather)
        stats.meeting(Met.BEATEN_BANDS_MOVED_AWAY)
        note(o) { "driven from its home, moved to hex %d".format(to.i) }
    }
    return made
}

/**
 * The [Tally.FoodQuarter] of hex [h]: where its food ([hexFood]) falls among the land hexes', the cuts reckoned once a year
 * ([HexGroups.foodCuts], the census's own quarters). Report only: nothing chooses by it.
 */
internal fun HexGroups.foodQuarterOf(h: Hex): Tally.FoodQuarter {
    val cuts = foodCuts ?: run {
        val food = hex.all.filter { hw.land[it.i] > 0.5f }.map { hexFood(it) }.sorted()
        if (food.size < 4) FloatArray(3) { Float.MAX_VALUE } else FloatArray(3) { k -> food[(k + 1) * food.size / 4] }
    }.also { foodCuts = it }
    val f = hexFood(h)
    return Tally.FoodQuarter.entries[cuts.count { f >= it }]
}

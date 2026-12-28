package inflation.ecology

import inflation.ecology.trace.*
import inflation.enumFloats
import inflation.Part
import inflation.Books
import inflation.ecology.HexSmallLife.DeadPool
import inflation.Kg
import inflation.KgM2
import inflation.world.get
import inflation.world.Place
import inflation.world.set
import inflation.world.Weather
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random

// Kills: the odds a hunting party has of each kind on its ground, the hunt, herds raided, carcasses scavenged, and the shares of a kill.


/**
 * The ground hunting party [g] searches for game this week with [km2] of search (see [searchKm2]): the places on its
 * way, each its share of the search as far as the place goes; and where a place is too small for its share (a lion's
 * week sweeps several hexes' worth), the rest spread evenly over the places it can cross into about its way, each as
 * far as it goes. (A party ranges round where it goes, not only through it; what is left over after that is the same
 * ground searched again, which finds no more game.) The places nearest in height to its own.
 */
internal fun GroupWorld.huntGround(g: HexGroup, km2: Float): HuntGround {
    // (A band's ground is for its meetings only, [bandGround]: it hunts along its way.)
    val path = g.path; val area = land.areaKm2
    // (Over a step of several ticks, ground searched one week has game on it again the next: a place holds as much
    // search as its area each tick.)
    val laps = ticks
    var places = IntArray(path.size + 6); var swept = FloatArray(path.size + 6); var m = 0
    fun indexOf(p: Int): Int { for (i in 0 until m) if (places[i] == p) return i; return -1 }
    fun add(p: Int, s: Float) {
        if (m == places.size) { places = places.copyOf(2 * m); swept = swept.copyOf(2 * m) }
        places[m] = p; swept[m] = s; m++
    }
    val share = km2 / path.size.coerceAtLeast(1)
    var over = 0f
    for (h in path) {
        val p = hw.placeNear(g.place, h).takeIf { !it.none } ?: continue
        val i = indexOf(p.i)
        val had = if (i >= 0) swept[i] else 0f
        val s = min(area[p] * laps, had + share)
        over += had + share - s
        if (i >= 0) swept[i] = s else add(p.i, s)
    }
    val onWay = m
    if (over > 0f) {
        val cross = hex.crossings[Catalogue.travel(g.species).ordinal]
        for (h in path) for (d in 0 until 6) {
            val nh = hex.neighbour(h, d); if (nh.none || !cross[hex.edge(h, d)].isFinite() || nh in path) continue
            val q = hw.placeNear(g.place, nh).takeIf { !it.none } ?: continue
            if (indexOf(q.i) < 0) add(q.i, 0f)
        }
        // (Evenly over the places about, those too small for their share filled and the rest shared again among the others.)
        var open = m - onWay
        while (over > 1e-3f && open > 0) {
            val each = over / open; open = 0
            for (i in onWay until m) {
                val room = area[places[i]] * laps - swept[i]; if (room <= 0f) continue
                val s = min(room, each); swept[i] += s; over -= s
                if (s < room) open++
            }
        }
    }
    return HuntGround(places.copyOf(m), swept.copyOf(m))
}

/** The places of a hunting party's week's ground ([huntGround]), and the km² of each it searches. */
internal class HuntGround(val place: IntArray, val km2: FloatArray) { val size get() = place.size }

/**
 * The kills, of [heads] there, that [unchecked] kills over the step would come to with the game falling as it is taken:
 * each day takes its share of what is left, at most half of it a tick, so heads (1 - exp(-min(unchecked / heads,
 * ln 2 days / [tickDays]))). The same at any step length (plan section 52.B.2); it was the unchecked kills up to half of
 * what was there a step, whatever the step's length.
 */
internal fun takenOfGame(unchecked: Float, heads: Float, days: Int, tickDays: Int): Float {
    if (heads <= 0f || unchecked <= 0f) return 0f
    return heads * (1f - kotlin.math.exp(-min(unchecked / heads, 0.6931472f * days / tickDays)))
}

/**
 * [forage]'s odds that [w]'s party comes on and kills each kind present in each place of its hunting ground, per animal
 * there, into [ForageWeek.odds]; the stalks a kill takes into [ForageWeek.stalks], and the bands come on unseen per
 * animal into [ForageWeek.met]; and the game worth stalking there. Prey resting while the hunter is about lie up in
 * cover and are found less; a band's weapons, dogs and hunting skill change the odds that a stalk ends in a kill
 * ([killChance]). Residents go about in their kind's usual bands: a band is come on as one, and may see the hunters
 * first and keep out of their way ([seenFirst]); one try at it, for a band chased scatters. And game it seldom comes on
 * it does not look for (prey switching, see [SEARCH_HALF]). (What depends on the kind alone is reckoned once a kind,
 * what depends on the place alone once a place.)
 */
@Part("foraging: hunting odds")
internal fun GroupWorld.huntingOdds(w: ForageWeek) {
    val g = w.g; val s = g.species; val band = g.band; val nk = w.nk
    val adults = fauna.adults; val young = fauna.young
    val edge = FloatArray(nk); val image = FloatArray(nk); val meets = FloatArray(nk); val view = View()
    for (k in 0 until nk) {
        val ps = fauna.kinds[k]
        edge[k] = band?.huntEdge(ps, tuning) ?: 1f
        image[k] = g.metLately(ps.index, w.today).let { it / (it + SEARCH_HALF) }
        meets[k] = Niches.meets(s, ps)
    }
    // (By patch, as the resident hunters hunt, docs/design/woodland-predation.md: each kind met where it fed, as the party
    // searches the glades, the wood and the wet floor by their ground and its liking for them, at each
    // patch's odds; [huntResidents].)
    var pv = PatchView(); val catchQ = FloatArray(nk * HUNT_PATCHES); val shareQ = FloatArray(nk * HUNT_PATCHES)
    // (A band's dogs lend its hunters a nose among the trees, [DOG_NOSE]: the game they find there against what they would by
    // their own senses, [sightAmongTrees].)
    val dogScent = max(s.scent, DOG_NOSE * (band?.dogs?.dogShare ?: 0f))
    fun nose(q: HuntPatch) = if (dogScent <= s.scent) 1f else
        sightAmongTrees(s, pv.trees[q], dogScent) / sightAmongTrees(s, pv.trees[q], s.scent).coerceAtLeast(1e-3f)
    for (j in 0 until w.ground.size) {
        w.gameFrom[j] = w.games
        val p = w.ground.place[j]; val pl = Place(p)
        openness(s, pl, w.weather, view)
        pv = fauna.patchView(pl, pv)
        for (k in 0 until nk) {
            if (adults[k][p] + young[k][p] <= 0f) continue
            val ps = fauna.kinds[k]
            if (ps === s) continue
            fauna.preyShares(k, pl, pv); pv.shares.a.copyInto(shareQ, k * HUNT_PATCHES)
            val gr = fauna.groundShelterOf(ps, pl)
            for (q in HuntPatch.entries) { val sh = pv.shares[q]; if (sh <= 0f) continue
                val c = fauna.catchableIn(s, ps, ps.massKg, pl, gr, pv, q); catchQ[k * HUNT_PATCHES + q.ordinal] = c * nose(q) }
        }
        fauna.splitSearch(s, pv)
        for (k in 0 until nk) {
            if (adults[k][p] + young[k][p] <= 0f) continue
            val ps = fauna.kinds[k]; val i = j * nk + k
            // (No hunter hunts its own kind as game.)
            if (ps === s) continue
            var met = 0f; var hit = 0f
            // (A band's hunters wait for drinkers at the water, [WATER_BLIND].)
            val blind = if (band != null) 1f - WATER_BLIND * fauna.metAtWater(ps, pl) else 1f
            for (q in HuntPatch.entries) {
                val sh = shareQ[k * HUNT_PATCHES + q.ordinal]; if (sh <= 0f || !pv.has(q)) continue
                val mq = pv.search[q] * sh / pv.area[q]
                val open = VIGILANCE * (1f - pv.cover[q]) * openTo(s) * blind
                val m = mq * goesOn(seenFirst(open, view.clear, band, ps, s, ps.groupSize.toFloat()), s, ps)
                met += m; hit += m * killChance(catchQ[k * HUNT_PATCHES + q.ordinal], edge[k])
            }
            val success = if (met > 0f) hit / met else 0f
            w.met[i] = meets[k] * met / ps.groupSize
            w.odds[i] = success * w.met[i] * image[k]
            w.stalks[i] = 1f / success.coerceIn(1e-3f, 1f)
            if (!(w.odds[i] <= 0f) && k != w.avoid) w.gameAt[w.games++] = i
        }
    }
    w.gameFrom[w.ground.size] = w.games
}

/**
 * The small game's skins are kept too, as far as [b] has time to scrape and dry them: many small pelts sewn
 * together (hare, fox, marmot) clothe as well as a few big hides. [pelts] kg were set aside from the small game
 * caught, in the [time] it has to spare; returns the kg left unskinned, for the scavengers.
 */
internal fun GroupWorld.skinSmallGame(b: Band, time: BandTime, pelts: Float): Float {
    // (Knives scrape and cut them the faster: [knifeCut].)
    val perKg = SKIN_DAYS / knifeCut(b)
    val skinDays = min(time.leftFor(Activity.SKINS), perKg * pelts)
    b.goods[Material.HIDE] += skinDays / perKg
    time.spend(Activity.SKINS, skinDays)
    b.toolWork[ToolWork.CUT_WEEK] += skinDays
    stats.tally(Tally.hide(Tally.HideSource.SMALL_PELTS), (1000f * skinDays / perKg).roundToInt())
    return max(0f, pelts - skinDays / perKg)
}

/** Tallies the hide in the [took] kg of hide, bone and sinew a band took from kills of [ps] (none if no band), by [source]; returns [took]. */
internal fun GroupWorld.tallyHide(source: Tally.HideSource, ps: Species, took: Float?): Float {
    if (took == null || took <= 0f) return 0f
    val p = ps.products
    stats.tally(Tally.hide(source), (1000f * took * p.hide / (p.hide + p.bone + p.sinew)).roundToInt())
    return took
}

/** What one of [forage]'s takes brought: kilos of food, and party-days spent on it beyond the take itself. */
internal class Haul { var kg = 0f; var busy = 0f; var mass = 0f; var fat = 0f
    /** Of a hunt of game in the wild, the hunters the kills are expected to cost ([foughtBack]). */
    var fought = 0f }

/**
 * [forage]'s hunt of kind [k] at place [p]: [expected] kills on average, each worth [kgEach] to the party.
 * Returns the kills (0: none, and nothing done); [out] gets the meat. A band at home may keep young it catches.
 */
@Part("foraging: hunt a game")
internal fun HexGroups.huntGame(g: HexGroup, k: Int, p: Place, expected: Float, kgEach: Float, spareYoung: Boolean, rnd: kotlin.random.Random, out: Haul, tries: Float = 1f): Int {
    val s = g.species; val band = g.band
    val ps = fauna.kinds[k]
    val area = land.areaKm2[p]
    GroundCheck.place(p, 6)
    val settled = fauna.adults[k][p] + fauna.young[k][p]
    val dens = settled
    out.fought = 0f
    // (Of what is there as it falls, at most half of it a tick: [takenOfGame].)
    val taken = takenOfGame(expected, dens * area, days, fauna.clock.tickDays)
    if (diagnostics.huntSteps && band == null) { diag(s, HuntStep.HUNT_CALLS, 1f); diag(s, HuntStep.HUNT_UNCHECKED, expected); diag(s, HuntStep.HUNT_TAKEN, taken)
        if (taken >= 0.1f * dens * area) diag(s, HuntStep.HUNT_DEPLETING, 1f) }
    var kills1 = poisson(taken, rnd)
    kills1 = min(kills1, (dens * area).toInt())
    if (kills1 <= 0) return kills1
    // (No more of any are killed than are there.)
    var ny = if (settled > 0f) min(if (spareYoung) 0 else (kills1 * fauna.young[k][p] / settled).toInt(), (fauna.young[k][p] * area).toInt()) else 0
    val na = min(kills1 - ny, (fauna.adults[k][p] * area).toInt())
    kills1 = na + ny
    if (kills1 <= 0) return kills1
    // A band may keep young it catches, to raise by its camp and drive along when it moves.
    if (band != null && ny > 0 && k < band.herds.herd.size) {
        // (A kind is kept by the worst of Diamond's criteria, since it fails as stock on any one, as [herdKind] chooses.)
        val keepable = ps.domestication.min()
        val kept = binomial(ny, min(1f, CAPTURE * band.keepWill * keepable), rnd)
        dialUse?.amount(DialSite.KEEP_CAPTURE, band.keepWill, min(1f, CAPTURE * band.keepWill * keepable),
            min(1f, CAPTURE * keepable), cut = CAPTURE * band.keepWill * keepable > 1f)
        if (kept > 0) {
            // (Raised by hand from young, they come to the camp as tame as a herd's, [RAISED_TAME], whatever their kind: how
            // well a kind keeps on foot shows in how many stray, [straying].)
            val young = band.herds.youngHerd(); val had = band.herds.herd[k] + young[k]
            band.herds.herdTame[k] = (band.herds.herdTame[k] * had + RAISED_TAME * kept) / (had + kept)
            // (A herd begun so is kept as pets till they have grown, or sooner as their temper shows: [Herd.herdPet], [petYears].)
            if (had < 0.5f) {
                bands.herdsBegun.incrementAndGet(k)
                if (band.herds.herdPet.size != band.herds.herd.size) band.herds.herdPet = FloatArray(band.herds.herd.size)
                band.herds.herdPet[k] = petYears(ps)
            }
            bands.keptYoung.addAndGet(k, kept)
            // (Caught wild, they are not herded stock and do not breed: [Herd.herdBred].)
            band.herds.addBred(k, kept.toFloat(), 0f, young = true); ny -= kept
            fauna.young[k][p] = max(0f, fauna.young[k][p] - kept / area)
            stats.meeting(Met.YOUNG_ANIMALS_KEPT, kept)
        }
    }
    fauna.young[k][p] = max(0f, fauna.young[k][p] - ny / area); fauna.adults[k][p] = max(0f, fauna.adults[k][p] - na / area)
    // (The share of the settled it killed, kept for the residents' odds of being hunted, see [HexFauna.huntedOdds].)
    if (settled > 0f) fauna.groupKilled[k][p] += (na + ny) / (settled * area)
    // (A band that kills a beast of prey presses its kind off the ground about: [persecutedBy].)
    if (band != null) fauna.persecutedBy(k, p, (na + ny).toFloat())
    val ym = fauna.youngKg(k); val young = min(ym, kgEach)
    val grown = na
    // (Each try may cost a hunter, [tries] a kill, grown prey the more: those kept alive were taken too.)
    out.fought = tries * (grown * foughtBack(s, ps, ps.massKg) + (kills1 - grown) * foughtBack(s, ps, ym))
    out.kg = grown * kgEach + ny * young
    out.fat = grown * fatOfKill(k, p, kgEach, band)
    // (Hides, bone and sinew come out of what the hunters leave of the carcasses.)
    val leftA = grown * leftOver(ps, kgEach, band)
    small.deposit(DeadPool.CARRION, p, KgM2((leftA + ny * (ym - young) - tallyHide(Tally.HideSource.RESIDENTS, ps, band?.skin(ps, grown.toFloat(), leftA))) / (area * 1e6f)))
    band?.let { it.practise(Skill.HUNT); it.practise(Skill.TRACK); it.practise(Skill.STALK); it.practise(Skill.BUTCHER) }
    stats.killed(ps, kills1)
    note(g) { "killed %d %s".format(kills1, ps.name) }
    fauna.killed(p, Kg(kills1 * ps.massKg))
    stats.keep(Tally.of(s, Tally.OfKind.KILLS_OF_RESIDENTS), kills1)
    if (s.human) stats.keep(Tally.of(ps, Tally.OfKind.KILLED_BY_PEOPLE), kills1)
    diag(ps, HuntStep.RESIDENT_KILLS, kills1.toFloat())
    return kills1
}

/**
 * The fat of a kill of a grown [k] at [p], kg, worth [kgEach] to [band]: the animal's fat ([HexFauna.fatShare]), as much of it
 * as its butchers take (all of it at [MEAT_MOST]) and as the party takes of the carcass. None for a beast: to it a kill is
 * whole prey, fat and all ([Nourishment.PREY]).
 */
internal fun HexGroups.fatOfKill(k: Int, p: Place, kgEach: Float, band: Band?): Float {
    if (band == null || kgEach <= 0f) return 0f
    val ps = fauna.kinds[k]
    val body = fauna.fatShare(k, p) * ps.massKg * min(1f, meatShare(band) / MEAT_MOST)
    return min(kgEach, body * min(1f, kgEach / (ps.massKg * creditShare(band)).coerceAtLeast(1e-6f)))
}

/** [forage]'s scavenging of [expected] kg at place [p] by [g], over [sweep] km²: what it found, kg. */
internal fun HexGroups.scavenge(g: HexGroup, p: Place, expected: Float, sweep: Float, rnd: kotlin.random.Random, foundShare: Float = 0f): Float {
    val band = g.band
    val got = small.scavengeIn(p, Kg(expected), min(land.areaKm2[p], sweep), foundShare).v
    // A band at a carcass may meet its owner: lions or hyenas back at their kill. Driving
    // them off is done with a crowd and a din, but now and then someone is mauled.
    if (band != null && got > 1f) {
        val beasts = monthBeastKg[p] / land.areaKm2[p]
        if (rnd.nextFloat() < SCAVENGE_RISK * beasts / (beasts + 3f)) {
            band.wounded(1f, g.adults)
            stats.meeting(Met.BANDS_MAULED_AT_A_CARCASS)
        }
    }
    return got
}

/**
 * The odds that a try at [ps] weighing [massKg] costs hunter [s] one of its own, kill or not: cornered or wounded, the
 * prey turns on the hunters closing in (a boar's tusks, an aurochs' horns, an elk's hooves, a bear's or a lion's claws), the more the
 * better it defends itself ([Species.defence]) and the heavier it is against the hunter. The same for every hunter, beast
 * or band, settled or roaming. A kill's odds are these over its kill odds a try: a hunter that fails 92 tries in 100 at a
 * grown boar meets its tusks in all of them. (Counted on the kills alone, failing was safe, and a cheetah weighed a grown
 * boar's danger at 0.6 days a kill, as cheap as a gazelle's stalks: kd1223.) ([FOUGHT_BACK] is an estimate: no field figure per kill was found. The Hiwi lose about 3 a
 * thousand a year to all accidents together, hunting among them (Hill et al. 2007).)
 */
internal fun foughtBack(s: Species, ps: Species, massKg: Float): Float {
    val r = massKg / s.massKg
    return FOUGHT_BACK * ps.defence * r / (1f + r)
}

/**
 * The hunters a try at [ps] can cost, most per try at a prey of full [Species.defence] far heavier than the hunter (an
 * estimate). At 0.005 a kill bands lost 4 a thousand a year to their game (danger589), more than the Hiwi lose to all
 * accidents together; a quarter of it, 0.00125 a kill, to about 1 a thousand (0.4 a thousand by fv1223, 9 a year of 23,300).
 * Counted a try, 0.00125 lost them 130-134 a year (pt1223): 0.068 of it keeps their losses where they were.
 */
internal const val FOUGHT_BACK = 0.000085f

/**
 * What the risk of [foughtBack] costs a party of [heads] of [s] a try, in days of the party's work: the life lost, as the
 * days the dead had left to work (a generation at most, [GENERATION_YEARS]; a beast, as long as its kind usually lives on),
 * shared over the party. Hunters weigh their game by it, as by the days a kill takes, over the tries a kill takes.
 */
internal fun dangerDays(s: Species, ps: Species, massKg: Float, heads: Float): Float =
    foughtBack(s, ps, massKg) * inflation.world.Date.DAYS_PER_YEAR * min(GENERATION_YEARS, 1f / s.backgroundMortality.coerceAtLeast(1e-3f)) / heads.coerceAtLeast(1f)

/**
 * [g]'s hunters that its game killed this week: [expected] on average, and some more wounded ([WOUNDED_PER_DEAD]); the
 * dead are left where they fell.
 */
internal fun HexGroups.preyFoughtBack(g: HexGroup, expected: Float, rnd: Random) {
    if (!(expected > 0f)) return
    g.band?.wounded(WOUNDED_PER_DEAD * expected, g.adults)
    val lost = min(poisson(expected, rnd), g.adults)
    if (lost <= 0) return
    adultsDied(g, lost, rnd)
    stats.deaths.merge(Tally.of(g.species, DeathCause.PREY_FOUGHT_BACK), lost, Int::plus)
    if (g.species.human) stats.adultDeaths.merge(Tally.of(g.species, DeathCause.PREY_FOUGHT_BACK), lost, Int::plus)
    g.band?.let {
        stats.tally(Tally.bandsLivingDied(bandLiving(it), DeathCause.PREY_FOUGHT_BACK), lost)
        stats.tally(Tally.bandsMindDied(it.mind, DeathCause.PREY_FOUGHT_BACK), lost)
    }
    small.deposit(DeadPool.CARRION, g.place, Kg(lost * g.species.massKg))
    note(g) { "lost %d to game that fought back".format(lost) }
}

/** Chance a band scavenging a carcass where hunters are thick has one of its people mauled by them. */
internal const val SCAVENGE_RISK = 0.01f

/** Share of a carcass a hunter takes as food: a band as its butchers' skill allows (all the fat and marrow, at best). */
internal fun meatShare(band: Band?) = if (band == null) MEAT_SHARE else min(MEAT_MOST, MEAT_SHARE * band.edge(Skill.BUTCHER))

/**
 * Share of a kill's weight that counts towards a hunter's need: all of it for a beast, whose need is reckoned in the weight
 * of the prey it kills, the parts it leaves included ([Allometry.dailyIntakeKg]); for a band, what its butchers make of it.
 */
internal fun creditShare(band: Band?) = if (band == null) 1f else meatShare(band)

/**
 * For the books: [credit] kg added to [hunter]'s meat in hand (taken off when below zero) from a kill of [kg] that left
 * [carrion] kg; a beast holds only [meatShare] of what it is credited, so the rest of a kill credited whole goes nowhere.
 */
internal fun GroupWorld.bookKill(hunter: HexGroup, credit: Float, kg: Float, carrion: Float) {
    land.books?.leak(Books.Stuff.MATTER, "hunters' kills credited at more or less than they weigh (kills taken from another kind)",
        (credit * meatShare(hunter.band) / creditShare(hunter.band) + carrion - kg).toDouble())
}

/** What is left of a kill of [ps] as carrion when the hunter took [kgEach] of it towards its need. */
internal fun leftOver(ps: Species, kgEach: Float, band: Band?) = max(0f, ps.massKg - kgEach * meatShare(band) / creditShare(band))

internal const val MEAT_MOST = 0.7f

/** Share of the ground a party searches for small game at place [p] over which it finds it: less in standing cover ([SMALL_HIDE]). */
internal fun GroupWorld.smallSeen(p: Place) = 1f - SMALL_HIDE * land.plants.groundCover(p)

/**
 * How readily [s] catches small game it comes on, 0..1: the smaller and nimbler the hunter, the better; cover hides the prey from all but stalkers.
 * (People do not run it down: they snare, net, trap and dig it out, which their skill and kit count in ([Band.snares]), so their weight does not
 * count against them.)
 */
internal fun smallCatch(s: Species) = SMALL_CATCH * (if (s.human) 1f else min(1f, SMALL_HUNTER_KG / s.massKg))

/**
 * The share of a band's meetings with game of kind [ps] at [p] that its hunters make waiting at the water, from a blind and
 * mostly by night, where the game sees them first only 1 - [WATER_BLIND] as often: the kind's trips to water a day
 * ([waterTrips]: none for kinds that live on the water in their food while it is green, and fewer as it dries the more), as
 * many of them as come to the [BLIND_SPOTS] spots its hunters watch ([inflation.world.HexDrinkingWater.gathered]). At a
 * waterhole in dry country all the game round it comes to the hunters there; along a river kilometres long, or in a wet
 * forest where the game drinks where it stands, few of them do. (Hadza hunters shoot most of their game from blinds at
 * the few waterholes left late in the dry season, mostly by night: Marlowe 2010, from memory; Olli 2026-12-28.)
 */
internal fun HexFauna.metAtWater(ps: Species, p: Place): Float =
    min(1f, waterTrips(ps, p)) * land.drink.gathered(p, BLIND_SPOTS)

/** [metAtWater]: the spots where game drinks that a band's hunters watch from blinds, a few of them at a time (an estimate). */
internal const val BLIND_SPOTS = 2f

/** [metAtWater]: how much less often game drinking at a hole sees a band's hunters waiting there first than out on the ground. An estimate. */
internal const val WATER_BLIND = 0.8f

/**
 * The odds that game of kind [ps], [heads] of it come on together, sees [hunter] first and keeps out of its way: likelier
 * in the [open] (the less cover, and against a courser than a stalker, [openTo]) and in [clear] weather ([openness]), by
 * the game's own watch against the hunter ([preyWatch]), and against [band]s for game bred to fear people over the
 * millennia.
 */
internal fun seenFirst(open: Float, clear: Float, band: Band?, ps: Species, hunter: Species, heads: Float): Float {
    val fear = if (band != null) 0.5f + ps.fearOfPeople else 1f
    return min(0.95f, open * fear * clear * preyWatch(ps, hunter, heads))
}

/**
 * The share of its meetings with game [ps] a [hunter] hunts on, the game seeing it first at odds [seen] ([seenFirst]):
 * all those it comes on unseen, and of those that see it and run, as many as it can still run down from their head
 * start, by how much faster it is ([runEdge]). Seen, a hunter has lost its approach but not its legs: a cheetah seen
 * walking up still sprints at a gazelle and may win (from memory, not checked: cheetahs often sprint at gazelle that
 * have seen them), while a leopard, a wolf or a man, slower than a gazelle or a roe, does not. (Before, a meeting the
 * game saw first was a clean escape whatever the hunter: cheetahs starved as the gazelle watched more, px1222, and fell
 * four-fifths under twice the steppe leopards, fr1223. By the run part of a hunt, 1 - [Species.stalking], wolves kept
 * seven-tenths of the gazelle that saw them and halved them on the steppe, fs1223.)
 */
internal fun goesOn(seen: Float, hunter: Species, ps: Species): Float = 1f - seen * (1f - runEdge(hunter, ps))

/** How much of a head start [hunter] makes up on [ps] in a sprint, 0..1: 1 - the prey's speed over its own ([Species.speedKmh]), none if the prey is as fast. */
internal fun runEdge(hunter: Species, ps: Species): Float =
    if (hunter.speedKmh > 0f) (1f - ps.speedKmh / hunter.speedKmh).coerceIn(0f, 1f) else 0f

/**
 * How well [heads] of game [ps] come on together watch for [hunter], against one of a kind whose senses match the
 * hunter's: its senses against the hunter's, as two groups' meetings go ([Species.senseKm], [HexMeetings]), 1 for equal
 * senses, and the more eyes, the better ([EYES]). (Before, a gazelle saw a hunter first as seldom as a boar, and a herd
 * of twelve no sooner than one: gy1222.)
 */
internal fun preyWatch(ps: Species, hunter: Species, heads: Float): Float =
    2f * ps.senseKm / (ps.senseKm + hunter.senseKm) * heads.coerceAtLeast(1f).pow(EYES)

/** [seenFirst]'s parts: how open the ground is to a hunter of its way ([open]), and how clear the weather and cover leave the view ([clear]). */
internal class View { var open = 0f; var clear = 0f }

/** [seenFirst]'s parts at place [p] for hunter [s], into [out]. */
internal fun GroupWorld.openness(s: Species, p: Place, weather: Weather, out: View) {
    val cover = land.plants.cover(p)
    out.open = VIGILANCE * (1f - cover) * openTo(s)
    out.clear = 0.5f + 0.5f * sight(p, weather) / (1f - SIGHT_COVER * cover).coerceAtLeast(0.1f)
}

/**
 * The odds that one try at a band of game ends in a kill, once the hunter has come on it unseen: as [catchable] as it
 * is there, and by a band's [edge] over it ([Band.huntEdge]; 1 for a beast of prey).
 */
internal fun killChance(catchable: Float, edge: Float): Float = CATCH * SURPRISE * catchable * edge

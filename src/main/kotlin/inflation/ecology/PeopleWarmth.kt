package inflation.ecology

import inflation.ecology.trace.*
import inflation.Part
import inflation.world.Hex
import inflation.world.Place
import inflation.world.get
import inflation.world.set
import inflation.Books
import inflation.Kg
import inflation.min
import inflation.world.LifeForm
import kotlin.math.max
import kotlin.math.min
import inflation.world.Weather
import kotlin.math.exp

// Bands' warmth: shelters and houses, the hearth's firewood, the night's fire and watch.

/**
 * At any camp a band first puts up brush shelters, quickly (and leaves them when it moves on: [moved], come to a new camp).
 * It does so as soon as its week is planned, in the days the plan gives them, before the foraging can eat into them
 * ([planWeek]); and again with what its chores leave ([bandWeek]). (Built only after the foraging and the other chores, its
 * few held days would be the first a week's overrun took, and bands would sleep in the open at a new camp.) It builds as far as it aims ([aim]: its
 * ways', or more where its week's survival pass would thatch them, [survivalDays]): a light hut first, then its thatching.
 */
@Part("people: put up shelter")
internal fun putUpShelter(b: Band, people: Float, time: BandTime, moved: Boolean = false, aim: Float = b.shelterWill) {
    if (moved) b.shelter = 0f
    val to = min(SHELTER_MOST, aim)
    val left = time.leftFor(Activity.SHELTER)
    if (to > b.shelter && left > 0f && people > 0f) {
        val built = shelterReach(b, people, b.shelter, to, left)
        time.spend(Activity.SHELTER, shelterWork(b, people, b.shelter, built))
        b.shelter = built
        b.practise(Skill.WOODWORK, 0.2f * PRACTICE)
    }
    time.release(Activity.SHELTER)
}

/**
 * Person-days [b]'s [people] take to bring their shelters from [from] to [to]: up to 1, a light hut of poles and brush or
 * leaves ([SHELTER_DAYS] a whole one), which keeps off the wind and rain and holds the bedding; beyond, up to
 * [SHELTER_MOST], its thatching, thick enough to hold the warmth in ([THATCH_DAYS] a whole one, [BodyHeat]). Those are a
 * start band's figures at woodwork: the more practised build faster, the less slower ([Band.lapse]).
 */
internal fun shelterWork(b: Band, people: Float, from: Float, to: Float): Float {
    if (to <= from || people <= 0f) return 0f
    val hut = max(0f, min(1f, to) - min(1f, from)); val thatch = max(0f, max(1f, to) - max(1f, from))
    return people * (hut * SHELTER_DAYS + thatch * THATCH_DAYS) * b.lapse(Skill.WOODWORK)
}

/** How far [days] person-days of [b]'s [people] bring their shelters from [from] towards [to] ([shelterWork] the other way). */
internal fun shelterReach(b: Band, people: Float, from: Float, to: Float, days: Float): Float {
    if (to <= from || people <= 0f || days <= 0f) return max(from, 0f)
    val per = people * b.lapse(Skill.WOODWORK)
    var s = from; var d = days
    if (s < 1f) {
        val hut = min(1f, to) - s; val need = hut * SHELTER_DAYS * per
        if (d < need) return s + d / (SHELTER_DAYS * per)
        s += hut; d -= need
    }
    return if (to > s) s + min(to - s, d / (THATCH_DAYS * per)) else s
}

/** A fire through the night burns wood: where there is little, the night goes dark. Returns the wood burnt, kg. */
@Part("people: night fire")
internal fun burnNightFire(b: Band, people: Float): Float {
    val wood = b.goods
    val want = NIGHT_WOOD * people * b.nightFire * b.stepTicks
    val got = min(want, wood[Material.WOOD])
    wood[Material.WOOD] -= got
    b.nightWood = if (want > 0f) got / want else 1f
    return got
}

/** Weeks [b] keeps a camp before it builds houses there: sooner the keener it is ([BandWay.HOUSES]). */
internal fun GroupWorld.houseAfterWeeks(b: Band) = HOUSE_AFTER_YEARS * ticksPerYear / b.houseWill.coerceAtLeast(0.1f)

/**
 * The hearth's firewood for the week, fetched by [hands] before they forage: dead wood from the trees and scrub
 * round its camps ([camps], each by the band's time there), quick to gather where they are thick and slow where they are few, for everyone in the band.
 * It fetches in the [given] person-days its week's plan gives it ([planWeek]), but never more than [FUEL_MOST] of
 * its days ([fuelMost]), and its fire burns all it fetches ([Band.hearthWood], [fireOf]). Returns the days each hand took.
 */
internal fun GroupWorld.fetchFuel(g: HexGroup, b: Band, hands: Int, given: Float): Float {
    val c = camps(g)
    val cover = campFuel(g, c)
    if (g.size <= 0 || hands <= 0 || cover <= 0f) { b.hearthWood = if (g.size <= 0) 1f else 0f; return 0f }
    val spent = min(given, fuelMost(g, hands))
    b.hearthWood = fireOf(g, spent)
    // (Wood's worth got at each camp, by its share of the band's time there ([camps]); at each, taken from each fuel by its
    // share of the cover: the litter at [GROUND_FUEL] of wood's worth a kg.)
    // The trees' and scrub's part is the dead wood left in the ring round the camp ([HexSmallLife.ringWood]).
    val litter = fauna.small.litter; val left = fauna.small.ringWood
    var burnt = 0.0
    for (k in 0 until c.size) {
        val p = c.place(k)
        fauna.small.ringBands[p.i] += c.shares[k]
        val tree = land.plants.tree[p]; val shrub = land.plants.shrub[p]; val ground = GROUND_FUEL * dryLitter(p)
        val woody = (tree + shrub) * left[p.i]
        val all = woody + ground
        if (all <= 0f) continue
        val got = spent * c.shares[k] * FUEL_A_DAY * fuelCover(p)
        val m2 = land.m2(p)
        val fromGround = min(litter[p], Kg(got * ground / all / GROUND_FUEL).perM2(m2).v)
        litter[p] -= fromGround
        // (The wood comes off the ring's dead wood, as a share of its untouched level ([DEAD_WOOD_SHARE]) over the ground the
        // bands camped here share, [RING_KM2] a band; its mass off the trees and scrub, of which the dead wood is part.)
        val wood = got * woody / all
        val area = min(m2, RING_KM2 * 1e6f * max(c.shares[k], fauna.small.ringBandsLast[p.i]))
        val untouched = DEAD_WOOD_SHARE * (tree + shrub) * area
        if (untouched > 0f) left[p.i] = max(0f, left[p.i] - wood / untouched)
        val woodM2 = if (tree + shrub > 0f) wood / (tree + shrub) else 0f
        burnt += (land.plants.consume(p, LifeForm.TREE, Kg(woodM2 * tree).perM2(m2)).v +
            land.plants.consume(p, LifeForm.SHRUB, Kg(woodM2 * shrub).perM2(m2)).v + fromGround) * m2.toDouble()
    }
    land.books?.flow(Books.Stuff.MATTER, "burnt", -burnt)
    return spent / hands
}

/** The most person-days [g]'s [hands] give the hearth's firewood in a week: [FUEL_MOST] of their days, where there is wood. */
internal fun GroupWorld.fuelMost(g: HexGroup, hands: Int) = if (g.size <= 0 || campFuel(g) <= 0f) 0f else FUEL_MOST * days * hands

/**
 * The fire [personDays] of firewood keep for [g]'s people this week ([Band.fire]): the wood a person a day, in whole cooking
 * fires ([HEARTH_WOOD]); a bigger fire warms them more ([BodyHeat.fireC], [Band.houseWarmC]).
 */
internal fun GroupWorld.fireOf(g: HexGroup, personDays: Float) =
    if (g.size <= 0) 0f else personDays * FUEL_A_DAY * campFuel(g) / (HEARTH_WOOD * days * g.size)

/** The person-days [g]'s [hands] would give the hearth's firewood for a whole cooking fire this week ([HEARTH_WOOD], [fetchFuel]). */
internal fun GroupWorld.fuelAsk(g: HexGroup, hands: Int): Float {
    val cover = campFuel(g)
    return if (HEARTH_WOOD * g.size <= 0f || cover <= 0f) 0f else fuelShare(cover, g.size.toFloat() / hands) * days * hands
}

/**
 * How thickly what burns lies about place [p], 0 (none) to 1 (enough to fetch [FUEL_A_DAY] of wood's worth a person-day):
 * the dead wood of the trees and scrub, and the dry litter on the ground ([dryLitter]: dead grass and leaves and the
 * animals' dung) at [GROUND_FUEL] of wood's worth a kg. (Wood alone, before 25 Dec 2026, left the bands of thin-wooded
 * country 29% of their days on firewood against 7% in forest, and hungry: fu1225, docs/design/steppe-fuels.md.)
 */
internal fun GroupWorld.fuelCover(p: Place) =
    min(1f, ((land.plants.tree[p] + land.plants.shrub[p]) * fauna.small.ringWood[p.i] + GROUND_FUEL * dryLitter(p)) / 3f)

/**
 * The litter at place [p] dry enough to burn this step, kg/m²: as far as the step's rain left it dry, none under snow
 * ([HexSmallLife.litterDry]). (By the soil's water, wet whenever the soil was half full, the steppe's litter lay wet all
 * its rainy winter, when fires are wanted most: fl1225.)
 */
internal fun GroupWorld.dryLitter(p: Place) = fauna.small.litter[p.i] * fauna.small.litterDry[p.i]

/**
 * The share of its hands' days a band gives to the hearth's firewood at wood cover [cover] ([fuelCover]), [perHand]
 * mouths to each hand that fetches it: what the hearth wants, but never more than [FUEL_MOST] ([fetchFuel], and the
 * camp's worth in [HexGroups.campFactor]).
 */
internal fun fuelShare(cover: Float, perHand: Float) = if (cover <= 0f) 0f else min(FUEL_MOST, HEARTH_WOOD * perHand / (FUEL_A_DAY * cover))

/** The share of the hearth's want those days ([fuelShare]) bring in: its fire burns only as far as that goes ([Band.hearthWood]). */
internal fun hearthShare(cover: Float, perHand: Float) =
    if (perHand <= 0f) 1f else if (cover <= 0f) 0f else min(1f, fuelShare(cover, perHand) * FUEL_A_DAY * cover / (HEARTH_WOOD * perHand))

/**
 * What keeping warm takes of a group of kind [s]'s week's need at place [p], at [t] °C (the week's own unless given): an
 * animal's by the cold it feels through its coat ([coldNeed]); band [b]'s by its people's body heat ([Band.warmth]) with a
 * fire of [fire] and at its house or not ([home]), and more again for raw meals where there is no fire ([RAW_COST]). The
 * week's own ([HexGroup.warmth]) and a place weighed ahead ([HexGroups.drain]) alike.
 */
internal fun HexGroups.warmthNeed(s: Species, b: Band?, p: Place, weather: Weather, fire: Float, home: Float, t: Float = weather.temperature[p]) =
    if (b == null) coldNeed(s, t, weather.date.month, tuning)
    else warmthNeed(b.warmth(airAt(p, weather, t), fire, home, days), fire)

/**
 * For the viewer's Plan tab: [buildHouse]'s gates for band [b] (group [g]) at its camp, each as label and value, whether it
 * passes, and the houses standing in its hex, how far built and who uses them ([Structure.user]).
 */
internal fun HexGroups.houseGates(g: HexGroup, b: Band): List<Pair<String, String>> {
    val h = hw.placeHex[g.place]
    fun mark(ok: Boolean) = if (ok) "passes" else "FAILS"
    val need = g.dailyNeedKg.coerceAtLeast(1e-3f)
    val sheltered = housesAt(g, h)
    val out = arrayListOf(
        "gate: camp kept long enough" to "%d of %.0f steps needed (half a year / its readiness to build, %.2f): %s".format(
            b.campWeeks, houseAfterWeeks(b), b.houseWill, mark(b.campWeeks >= houseAfterWeeks(b))),
        "gate: fed" to "%.0f%% of 90%%: %s".format(100 * g.fed, mark(g.fed >= 0.9f)),
        "gate: stores" to "larder %.0f of %.0f days (half its store aim, %.2f of %.0f days): %s".format(
            g.larder / need, 0.5f * b.storeAim, b.storeShare, b.storeAimAt1, mark(g.larder >= 0.5f * b.storeAim * need)),
        "gate: not yet housed" to "houses here shelter %.0f%% of its grown people: %s".format(100 * sheltered, mark(sheltered < 1f)))
    val here = bands.built.filter { it.kind == Built.HOUSES && it.hex == h }
    if (here.isEmpty()) out += "houses standing here" to "none"
    for (s in here) out += "a house here" to "%s, %.0f%% standing, room for %.0f; %s".format(if (s.done) "whole once" else "begun", 100 * s.built, s.size,
        when (s.user) { -1 -> "nobody uses it"; g.id -> "this band uses it"; else -> "band #${s.user} uses it" })
    return out
}

/** A band's need for its week's [w] (its body heat) with a fire of [fire]: see [warmthNeed]. */
internal fun GroupWorld.warmthNeed(w: Warmth, fire: Float) = (1f + tuning.coldCost * w.extra) * (1f + RAW_COST * (1f - min(1f, fire)))

/**
 * Houses: [g]'s band, having kept its camp a while, builds stone-footed houses there with the [time] days to spare, as
 * far as its stone and timber go: houses for those of its [people] the houses there it may use do not shelter. (What it
 * builds stands in the world, anyone's to use once it leaves: see [Structure].) With no [time] it builds nothing, and
 * returns the person-days it would have liked (else 0).
 */
@IgnorableReturnValue
@Part("people: build house")
internal fun HexGroups.buildHouse(g: HexGroup, b: Band, p: Place, h: Hex, people: Float, time: BandTime?): Float {
    val gd = b.goods
    val left = time?.leftFor(Activity.HOUSES) ?: Float.MAX_VALUE
    // (Only where the camp keeps it well fed and its stores filled, and where houses would pay for their building over the
    // years it keeps the place, for the time it is at home ([housePays]; a band holding its home hex, [staysHome]); else, as
    // before the spread, after it has kept its camp a while ([houseAfterWeeks]).)
    fun pays(will: Float) = if (staysHome(g)) housePays(g, b, will) else b.campWeeks >= HOUSE_AFTER_YEARS * ticksPerYear / will.coerceAtLeast(0.1f)
    if (time != null) dialUse?.let { u -> if (left > 0f && people > 0f && g.fed >= 0.9f) {
        val longEnough = pays(b.houseWill)
        val stocked = g.larder >= 0.5f * b.storeAim * g.dailyNeedKg
        u.choice(DialSite.HOUSES, b.houseWill, longEnough && stocked, pays(1f) && stocked, cut = b.houseWill < 0.1f)
        u.choice(DialSite.STORE_HOUSES, b.storeShare, longEnough && stocked, longEnough && g.larder >= 0.5f * b.storeAimAt1 * g.dailyNeedKg)
    } }
    if (left <= 0f || people <= 0f || g.fed < 0.9f || g.larder < 0.5f * b.storeAim * g.dailyNeedKg || !pays(b.houseWill)) return 0f
    val sheltered = housesAt(g, h)
    if (sheltered >= 1f) return 0f
    // It builds the way it knows that its stone, timber and clay go furthest with, as keen as it is on each (or goes on with
    // what it began).
    val clay = land.drink.water[p] >= Thresholds.WET || land.drink.waterKm[p] < 3f
    val begun = bands.built.firstOrNull { it.kind == Built.HOUSES && it.hex == h && it.user == g.id && it.built < 1f }
    val size = begun?.size ?: (people * (1f - sheltered))
    // (Each way weighed by how far this week's stone, timber and days take it, and by the band's keenness on it: [buildWay].)
    val known = Skill.BUILDING_WAYS.filter { b.knowsSkill[it] && (it != Skill.MUDBRICK || clay) }
    fun reach(w: Skill): Float {
        val (st, wd, dd) = houseNeeds(w)
        return minOf(left / (dd * size), gd[Material.STONE] / max(1e-3f, st * size), gd[Material.WOOD] / (wd * size))
    }
    val way = begun?.let { Skill.entries[it.design] } ?: known.maxByOrNull { w -> reach(w) * b.will[buildWay(w)] } ?: Skill.STONE_FOOTING
    if (time != null && begun == null) dialUse?.let { u ->
        val at1 = known.maxByOrNull { w -> reach(w) } ?: Skill.STONE_FOOTING
        for (w in known) u.choice(DialSite.BUILD_WAY, b.will[buildWay(w)], way == w, at1 == w, dial = buildWay(w).slot)
    }
    val (stoneEach, woodEach, daysEach) = houseNeeds(way)
    val daysNow = daysEach * size * b.lapse(way)
    var built = min(1f - (begun?.built ?: 0f), left / daysNow)
    built = minOf(built, if (stoneEach > 0f) gd[Material.STONE] / (stoneEach * size) else 1f, gd[Material.WOOD] / (woodEach * size))
    built = max(0f, built)
    if (time == null) return built * daysNow
    val s = begun ?: buildingAt(g, Built.HOUSES, h, way.ordinal, size)
    gd[Material.STONE] -= built * stoneEach * size; gd[Material.WOOD] -= built * woodEach * size
    buildOn(s, built); time.spend(Activity.HOUSES, built * daysNow)
    if (built > 0f) b.practise(way)
    if (built > 0f) stats.meeting(Met.BANDS_BUILT_HOUSES)
    return 0f
}

/**
 * A hall: a band at home whose houses stand whole, in a hex where more people live at home than a roaming band holds, builds
 * them a hall, or mends the one that stands, with the [time] days to spare and as far as its stone and timber go: a building
 * of the village's, not the band's, where its people gather (the communal buildings of Jerf el Ahmar and Wadi Faynan 16;
 * Adler and Wilshusen 1990: such buildings grow with the community). It is anyone's at home in its hex and lets them live
 * together the easier ([HexGroups.settledEase]). With no [time] it builds nothing, and returns the person-days it would have liked.
 */
@IgnorableReturnValue
@Part("people: build hall")
internal fun HexGroups.buildHall(g: HexGroup, b: Band, h: Hex, time: BandTime?): Float {
    if (!b.atHome || b.houseHex != h || b.house < 1f - 1e-3f || hallAt(h) >= 1f) return 0f
    val served = bands.homePeople.getOrElse(h.i) { 0f }
    if (served <= g.species.maxGroupSize) return 0f
    val left = time?.leftFor(Activity.HOUSES) ?: Float.MAX_VALUE
    if (left <= 0f) return 0f
    val gd = b.goods
    val begun = bands.built.firstOrNull { it.kind == Built.HALL && it.hex == h && it.built < 1f }
    val size = begun?.size ?: served
    val days = HALL_DAYS * size * b.lapse(Domain.BUILDING)
    val built = minOf(1f - (begun?.built ?: 0f), left / days, gd[Material.STONE] / (HALL_STONE * size), gd[Material.WOOD] / (HALL_WOOD * size)).coerceAtLeast(0f)
    if (time == null) return built * days
    if (built <= 0f) return 0f
    val s = begun ?: Structure(Built.HALL, h, -1, g.id, size).also { bands.built += it }
    gd[Material.STONE] -= built * HALL_STONE * size; gd[Material.WOOD] -= built * HALL_WOOD * size
    buildOn(s, built); time.spend(Activity.HOUSES, built * days)
    return 0f
}

/**
 * A hall's person-days, stone and timber, kg, for each person it gathers: a tenth of a house's days and a third of its stone
 * and timber, as a roofed space shared by all rather than a home for each (estimates; no figure found).
 */
internal const val HALL_DAYS = 2f
internal const val HALL_STONE = 50f
internal const val HALL_WOOD = 20f

/**
 * Houses: person-days of work for one person's share of a hamlet (digging, walls, roof); weeks at a
 * camp before a band starts to build; share a year a left house weathers away; how much warmer a
 * full house keeps its people, °C; how much less its pits let stores spoil; share of the stored
 * grain, nuts and roots mice take a week from full pits; how much harder a band at home is to raid;
 * how strongly its houses draw a band back.
 */
internal const val HOUSE_DAYS = 20f
/**
 * Stone and timber for one person's share of a stone-footed house, kg; person-days for one person's share of a brush
 * shelter (a debris hut for about five takes a novice an afternoon, from memory); how much warmer a hut thatched whole keeps
 * those in it, by their own warmth, °C (an estimate; what else it does against the cold: [BodyHeat]).
 */
internal const val HOUSE_STONE = 150f
internal const val HOUSE_WOOD = 60f
internal const val SHELTER_DAYS = 0.1f
internal const val SHELTER_C = 3f
/**
 * Person-days for one person's share of thatching a hut whole, thick enough to hold the warmth in: a 2.5 m dome of cane
 * ribs thatched with grass took one man seven days, five of them gathering the grass (Primitive Technology, "Grass Hut",
 * 2016, one build): some 2 for each of the three or four it sleeps. (A light hut: a Ju/'hoansi shade hut went up in about
 * half an hour for four people, bushguide101.com; a Baka leaf hut in about an hour, a group's work, as recalled on a garden
 * exhibit's page: a tenth of a day each or less, [SHELTER_DAYS].) The most a band's shelters reach: a light hut, thatched.
 */
internal const val THATCH_DAYS = 2f
internal const val SHELTER_MOST = 2f
internal const val HOUSE_AFTER_YEARS = 0.5f
internal const val HOUSE_DECAY = 0.3f
/**
 * Firewood a person a day that keeps a house's air 1 °C warmer than outside, kg: its walls and roof hold the hearth's
 * warmth. Houses with hearths or stoves in the Himalaya burn 1.4 kg a person a day in summer and 4.3 in winter at
 * Lahaul, 3200 m (Rawat, Vishvakarma and Todaria 2009, Biomass and Bioenergy 33: 1547), and about 2 in the heating
 * season in the Western Pamirs (Mislimshoeva et al. 2014, Mountain Research and Development 34(2)): 0.1-0.2 kg a degree
 * over what cooking takes, for a winter some 15-25 °C below the warmth kept (a reckoning here; the sources give no
 * temperatures). Two reconstructed Viking Age houses with a central hearth kept 10 °C over the outside air on the mean
 * through two winters (Christensen 2013, EXARC Journal 2013/3): at this, 1.5 kg a person a day.
 */
internal const val FIRE_HOUSE_KG_C = 0.15f
internal const val PIT_KEEP = 0.5f
internal const val MICE = 0.01f
internal const val HOUSE_DEFENCE = 0.5f
internal const val HOME_PULL = 0.15f

/**
 * A band's fire: practised bands carry embers when they move and light it again at once; the
 * unpractised may fail at the hand drill for days, and learn as they go.
 */
@Part("people: keep fire")
internal fun GroupWorld.keepFire(g: HexGroup, b: Band) {
    val skill = b.skills[Skill.FIRE]
    // (Last week's fire, as far as it was lit: a bigger one is still one fire.)
    b.fire = min(1f, b.fire)
    if (g.path.size > 1 && rnd.nextFloat() >= skill) b.fire = 0f
    if (b.fire >= 1f) return
    // Each day it tries; the first day it succeeds it has fire for the rest of the week.
    val pDay = FIRE_FLOOR + (1f - FIRE_FLOOR) * skill * skill
    var day = 0
    while (day < days && rnd.nextFloat() >= pDay) day++
    b.fire = 1f - day.toFloat() / days
    b.practise(Skill.FIRE, FIRE_PRACTICE * (if (day < days) 1f else 0.3f))
}

/**
 * Survival floors: each foraging skill's success untrained against a master's (gathering the obvious
 * fruit and shellfish is easy; a novice's snares and lines catch little; big game falls to the
 * practised); a novice's daily chance to get a fire going, and how fast trying teaches it (what a fire does
 * against the cold: [BodyHeat]); how much more food raw meals take for the same energy.
 */
internal const val FIRE_FLOOR = 0.1f
internal const val FIRE_PRACTICE = 0.1f
internal const val RAW_COST = 0.3f
/** Stone and timber (kg a person) and person-days a person's share of a house takes, built [way]. */
fun houseNeeds(way: Skill) = when (way) {
    Skill.PIT_HOUSE -> Triple(HOUSE_STONE / 3f, HOUSE_WOOD, HOUSE_DAYS)
    Skill.MUDBRICK -> Triple(0f, HOUSE_WOOD / 2f, HOUSE_DAYS * 1.5f)
    else -> Triple(HOUSE_STONE, HOUSE_WOOD, HOUSE_DAYS)
}

/**
 * How deep a house built [way] is sunk into the ground, m: a pit house about a metre, a stone-footed hut half sunk (as the
 * Natufian houses at Mallaha), a mudbrick house stands on the ground. (Estimates.)
 */
fun sunkenM(way: Skill) = when (way) { Skill.PIT_HOUSE -> 1f; Skill.MUDBRICK -> 0f; else -> 0.5f }

/**
 * The share of the gap between the ground's year-round warmth and the air's that a house built [way] brings inside through its
 * sunken walls: the year's swing of the soil's warmth falls off with depth as exp(-depth / [SOIL_DAMPING_M]).
 */
fun earthGain(way: Skill) = 1f - exp(-sunkenM(way) / SOIL_DAMPING_M)

/**
 * How well the walls of a house built [way] keep beasts of prey out at night, 0..1: stone-footed and mudbrick walls whole; a
 * pit house, whose roof of brush and earth comes down to the ground, [PIT_WALLS] of that. (Lions break into thatched houses
 * and makeshift huts to take those asleep inside, Packer et al. 2005, Nature 436: 927; the shares are estimates.)
 */
fun wallGuard(way: Skill) = if (way == Skill.PIT_HOUSE) PIT_WALLS else 1f
internal const val PIT_WALLS = 0.5f

/**
 * The share of their working time [adults] keep at work when they keep [watchHours] of watch a night between them: each hour
 * awake comes out of someone's sleep, and a short night costs the next day's work about [SLEEP_PACE] of the hours lost against
 * a night's [SLEEP_HOURS] (an estimate). No cap: a band that watches all night all of it works ever less.
 */
fun watchPace(watchHours: Float, adults: Int) = max(0f, 1f - SLEEP_PACE * watchHours / (max(1, adults) * SLEEP_HOURS))
/**
 * Night watch: hours awake a night at the scaffold's 1 (one awake at a time through about ten hours of dark); a night's sleep,
 * h; the share of the hours lost the next day's work loses (estimates); the share of the loss to beasts at night a watch of
 * [WATCH_HOURS] keeps off, each more of it the same share of what is left ([shareOfWill]) (an estimate: in Kenya bomas lost
 * fewer livestock at night the more people were in them, while herders by day made no difference, Woodroffe et al. 2007, via
 * Conservation Evidence).
 */
internal const val WATCH_HOURS = 10f
internal const val SLEEP_HOURS = 8f
internal const val SLEEP_PACE = 0.5f
internal const val WATCH_GUARD = 0.4f

/**
 * The depth over which the soil's yearly swing of warmth falls to 1/e, m: sqrt(2 κ / ω) for a moist soil's thermal diffusivity
 * κ of about 5e-7 m²/s and the year's ω (heat conduction in soil, e.g. Hillel 1998, Environmental Soil Physics; κ an estimate
 * for a moist loam).
 */
internal const val SOIL_DAMPING_M = 2.2f

/** Firewood a fire through the night burns in a week (a tick), kg a person. */
internal const val NIGHT_WOOD = 3f
/**
 * Firewood a whole cooking fire burns, kg a person a day (1.4 in summer in houses at Lahaul, 3200 m, where little goes to
 * warmth, Rawat et al. 2009, as [FIRE_HOUSE_KG_C]; more warms them more, [BodyHeat.fireC]); dead wood one person gathers in
 * a day where trees or scrub are thick, kg (head-loads of 20-30 kg, from memory).
 */
internal const val HEARTH_WOOD = 1f
internal const val FUEL_A_DAY = 25f
/**
 * What a kg of the litter on the ground ([dryLitter]) is worth to the hearth's cover against a kg of dead wood standing in
 * trees and scrub ([fuelCover]): dung pats and dry grass give somewhat less heat (dung about 15 MJ/kg against wood's 18,
 * from memory) and burn faster, but lie loose on open ground, picked up as one walks, where dead wood must be found among
 * the trees, broken and carried. (Dung eked out wood in an Epipalaeolithic firepit at Abu Hureyra: Smith et al. 2022, PLoS
 * ONE.) Set from fuel1229 (2026-12-29, on the drives): 0.5 before left steppe bands 17-22% of their days on fuel against
 * the forest's 8%, and the steppe 8.5% of people; 1.0 gave 11.5%, 1.5 gave 12.8%, steppe hunger 1.3 -> 1.1%, people
 * +1.0 / +3.6 / 0.0%, the forest 64.7 -> 59.8%.
 */
internal const val GROUND_FUEL = 1.5f
/**
 * The fallen dead wood lying untouched in woods and scrub, against their living woody biomass: where the yearly shedding
 * of twigs and branches, about 3% of the woody biomass ([WOOD_FALL]), meets the rot, [DEAD_WOOD_ROT] a year (estimates:
 * small dead wood lasts some 5-15 years in temperate woods; docs/design/dead-wood.md).
 */
internal const val WOOD_FALL = 0.03f
internal const val DEAD_WOOD_ROT = 0.1f
internal const val DEAD_WOOD_SHARE = WOOD_FALL / DEAD_WOOD_ROT
/**
 * The ground a band fetches its firewood from round its camp, km²: 1.5-2 km out and back in a morning, about an eighth
 * of a hex (an estimate). Bands camped in one place share the rings of all of them ([HexSmallLife.ringWood]).
 */
internal const val RING_KM2 = 10f
/** Most of its days a band gives to firewood before it goes without (an estimate). */
internal const val FUEL_MOST = 0.5f

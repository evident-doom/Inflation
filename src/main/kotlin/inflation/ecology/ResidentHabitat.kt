package inflation.ecology

import inflation.ecology.HexFauna.Companion.ASH_DEATHS
import inflation.ecology.HexFauna.Companion.ASH_HARM_MM
import inflation.ecology.HexFauna.Companion.BREED_SHIFT_GAIN
import inflation.ecology.HexFauna.Companion.DAYS_A_YEAR
import inflation.ecology.HexFauna.Companion.FIRE_ADULT
import inflation.ecology.HexFauna.Companion.FIRE_YOUNG
import inflation.ecology.HexFauna.Companion.FIRE_PEOPLE
import inflation.ecology.HexFauna.Companion.FIRE_PEOPLE_YOUNG
import inflation.ecology.HexFauna.Companion.FLOOD_ADULT
import inflation.ecology.HexFauna.Companion.FLOOD_DROWN_M
import inflation.ecology.HexFauna.Companion.FLOOD_YOUNG
import inflation.ecology.HexFauna.Companion.HABITAT
import inflation.ecology.HexFauna.Companion.HIBERNATE_C
import inflation.ecology.HexFauna.Companion.HIDING_LEAST
import inflation.ecology.HexFauna.Companion.holdsByPrey
import inflation.ecology.HexFauna.Companion.PLANT_HOLDERS_TIMES_USUAL
import inflation.ecology.HexFauna.Companion.REACH
import inflation.ecology.HexFauna.Companion.SMALL_HUNTER_SUPPORT
import inflation.ecology.HexFauna.Companion.SNOW_DEATHS
import inflation.ecology.HexFauna.Companion.TERRITORY_LEAST
import inflation.ecology.HexFauna.Companion.USUAL_FOOD_LEAST
import inflation.ecology.HexFauna.Companion.USUAL_FOOD_MOST
import inflation.ecology.HexFauna.Companion.WATER_LAG_DAYS
import inflation.world.Place
import inflation.world.get
import inflation.world.set
import inflation.wrapMonth
import inflation.KgM2
import inflation.min
import inflation.world.HexLand
import inflation.world.Weather
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import java.util.concurrent.ConcurrentHashMap
import inflation.Tuning
import kotlin.math.pow

// The residents and their country: how the climate, the ground and the water suit each kind, its winter sleep and breeding season, and the calamities of fire, flood and snow.

/**
 * How well the climate of place [p] suits [s] over the year, 0..1: 1 where every month's normal
 * temperature is within what its coat bears, falling off with each degree beyond.
 */
fun HexFauna.climateSuits(s: Species, p: Place): Float {
    var worst = 0f
    for (m in 0 until 12) worst = max(worst, s.discomfortC(feltNormalC(s, p, m), m))
    return exp(-worst / 5f)
}

/**
 * A share [perTick] that befalls or is taken up each tick (a week's), over the step's ticks: 1 - (1 - p)^ticks; itself at
 * one tick a step.
 */
internal fun HexFauna.overTicks(perTick: Float) = clock.share(perTick)

/** How well the normal temperatures of month [m] and the next at place [p] suit [s]'s coat, 0..1. */
fun HexFauna.monthFit(s: Species, p: Place, m: Int): Float {
    val m1 = wrapMonth(m + 1)
    return exp(-(s.discomfortC(feltNormalC(s, p, m), m) + s.discomfortC(feltNormalC(s, p, m1), m1)) / 10f)
}

internal fun HexFauna.stepWater(weather: Weather) {
    val m = weather.date.month
    val k = 1f - exp(-days / WATER_LAG_DAYS)
    for (p in land.places) {
        val w = waterC[p]
        waterC[p] = if (w.isNaN()) waterNormalC[m][p] else w + (max(0f, weather.temperature[p]) - w) * k
    }
}

/**
 * The temperature [s] feels at place [p] with the air at [t] °C: a kind bound to water (hippos)
 * lies in it through the cold, as far as open water is at hand; ice shelters nothing. A kind that cannot sweat feels
 * the heat more in the open ([sunLoadC]).
 */
fun HexFauna.feltC(s: Species, p: Place, t: Float): Float =
    (if (s.maxWaterKm.isInfinite()) t else refugeC(s, t, waterC[p], tether(s, p))) + sunLoadC(s, p, t)

/**
 * The heat a kind that cannot sweat ([Species.sweats]) takes on at place [p] in warm air of [t] °C, °C on what it feels:
 * up to [NO_SWEAT_C] in the open sun with no water at hand, none in full cover or by a wallow, and none until the air
 * warms past [SUN_FROM_C], fully by ten degrees above. A pig cools only in shade and mud: on the open steppe of a hot
 * summer it overheats where an oak wood or a marsh keeps it (boar wallow and lie up in thickets by day; from memory).
 */
fun HexFauna.sunLoadC(s: Species, p: Place, t: Float): Float {
    if (s.sweats || t <= SUN_FROM_C) return 0f
    val open = 1f - land.plants.cover(p); val dry = 1f - min(1f, land.drink.animalWater(p))
    return NO_SWEAT_C * open * dry * ((t - SUN_FROM_C) / 10f).coerceAtMost(1f)
}

/** [sunLoadC]: the most a kind that cannot sweat feels on top of the air in the open sun with no water at hand, °C; an estimate. */
const val NO_SWEAT_C = 8f
/** [sunLoadC]: the air, °C, from which the sun's heat tells on a kind that cannot sweat. */
const val SUN_FROM_C = 20f

/** [feltC] in month [m] of an ordinary year, from the normals. */
fun HexFauna.feltNormalC(s: Species, p: Place, m: Int): Float =
    (if (s.maxWaterKm.isInfinite()) hw.placeTemp(p, m) else refugeC(s, hw.placeTemp(p, m), waterNormalC[m][p], usualTether(s, p))) +
        sunLoadC(s, p, hw.placeTemp(p, m))

private fun HexFauna.refugeC(s: Species, t: Float, water: Float, share: Float): Float =
    if (water.isNaN() || water <= 0f || water <= t) t else t + share * (water - t)

/** Share of [s]'s diet that is plants. */
fun HexFauna.plantShare(s: Species): Float {
    val d = s.diet
    val all = d.total
    return if (all <= 0f) 1f else d.plants / all
}

/** Whether kind [k] is asleep in its winter den in place [p] this week (see [sleepOrWake]). */
fun HexFauna.asleep(k: FaunaKind, p: Place) = sleeping[k]?.get(p) ?: false

/**
 * Sleeping is a way through a lean winter, not a rule of the calendar: kinds that can hibernate lie up in their dens
 * where it is cold and they went hungry last week, with fat to sleep on, and sleep on while the cold lasts and their
 * fat holds out. Well fed, they stay awake.
 */
internal fun HexFauna.sleepOrWake(weather: Weather) {
    for ((k, z) in sleeping.withIndex()) {
        if (z == null) continue
        val f = fed[k]; val r = reserve[k]
        for (p in land.places) z[p] = weather.temperature[p] < HIBERNATE_C && r[p] > 0f && (z[p] || f[p] < Thresholds.HUNGRY)
    }
}

/**
 * Once a year: in each place, a kind's births move a month earlier or later where that puts them
 * in better-fed months for the mothers and the young (the birth month and the two after it).
 */
internal fun HexFauna.shiftBreeding() {
    for (k in kindIds) {
        val fm = fedByMonth[k]; val start = birthStart[k]
        for (p in land.places) {
            if (adults[k][p] <= 0f) continue
            fun window(m0: Int) = (0 until 3).sumOf { fm[p.i * 12 + wrapMonth(m0 + it)].toDouble() }
            val m = start[p.i].toInt()
            val now = window(m); val earlier = window(m - 1); val later = window(m + 1)
            if (earlier > now + BREED_SHIFT_GAIN && earlier >= later) start[p.i] = wrapMonth(m - 1).toByte()
            else if (later > now + BREED_SHIFT_GAIN) start[p.i] = wrapMonth(m + 1).toByte()
        }
    }
}

/**
 * Shares of [s]'s adults and young ([young]) that die this week in place [p] of fire, flood and
 * deep snow: fire catches the slow and the young on the share of the place that burns; a high
 * flood drowns some on the floodplain, as far as they graze it ([floodplainFor]; not the kinds that live in the water); snow far deeper
 * than a kind can dig through starves and exhausts it.
 */
fun HexFauna.calamities(s: Species, p: Place, weather: Weather, young: Boolean): Calamities {
    // (People see a grass fire coming and step round it or onto burnt ground, and set their own with the wind: few die of
    // them, against a share of the slow and the young beasts caught. Read as the beasts', a band lost some 0.7 of its people
    // to each fire it set to burn off the grass about its camp, 5-8 a 1000 a year: fire-ab2, glade-long, 2026-11-19.)
    val fire = land.fire.stepBurning[p] * (if (s.human) (if (young) FIRE_PEOPLE_YOUNG else FIRE_PEOPLE) else if (young) FIRE_YOUNG else FIRE_ADULT)
    val flood = if (s.maxWaterKm.isFinite() || land.hydro.flood[p] <= FLOOD_DROWN_M) 0f
        else floodplainFor(s, p) * (if (young) FLOOD_YOUNG else FLOOD_ADULT)
    val over = weather.snowpack[p] / s.snowLimitMm
    val snow = if (over <= 2f) 0f else min(0.1f, SNOW_DEATHS * (over - 2f)) * (if (young) 3f else 1f)
    // Grazing in fresh ash wears teeth and poisons with fluorine: counted with the snow, as a smothered winter.
    val ash = if (land.plants.ash[p] < ASH_HARM_MM) 0f else min(0.1f, ASH_DEATHS * land.plants.ash[p] / 50f) * (if (young) 2f else 1f)
    // (Snow and ash smother week by week: over a step of several ticks their shares compound; fire is the step's burning already.)
    return Calamities(fire, flood, overTicks(snow + ash))
}

/**
 * How well place [p] suits [s] by the ground it prefers, about 0.2..2.5: ibex the crags, roe deer
 * cover, boar wet thickets, aurochs open ground; 1 for a kind with no preference.
 */
fun HexFauna.suits(s: Species, p: Place): Float {
    val h = s.habitat
    val wet = land.floodShare[p]
    // (A kind keeps to the part of the place it likes, the groves or the glades: it suits as the mean over them, [HexPlants.overCover].)
    val byCover = land.plants.overCover(p) { exp(HABITAT * h.cover * (it - 0.5f)) } * exp(HABITAT * h.wet * (wet - 0.2f))
    if (h.rugged == 0f) return byCover
    // (The ground it likes is a share of the place: the valley floors of a rough hex for a plains kind,
    // its crags for a wild goat; it suits as the mean over its ground, see [HexLand.ruggedSpread].)
    val fits = ruggedFitOf ?: ruggedFitTable()
    val fit = fits.get(s.index) ?: ruggedFit(h.rugged).also { fits.set(s.index, it) }
    return byCover * fit[p]
}

internal fun HexFauna.ruggedFit(rugged: Float): FloatArray = (ruggedFits ?: ruggedFitMap()).getOrPut(rugged) {
    val q = land.ruggedSpread
    FloatArray(n) { p -> var v = 0f; for (k in q.indices) v += exp(HABITAT * rugged * (q[k][p] - 0.3f)); v / q.size }
}

/**
 * Share of place [p]'s food that [s] can use for its water: grazers that must drink every day or
 * two graze out from water and back, and leave the far country to those that live on the water
 * in their food (gazelle, oryx, camels). Kinds bound to water (hippos) use only what lies by it.
 */
fun HexFauna.tether(s: Species, p: Place): Float =
    tetherAt(s, p, if (s.maxWaterKm.isFinite()) land.drink.deep[p] else land.drink.animalWater(p), land.drink.animalWaterKm(p))

/** [tether] in an ordinary year: from the lasting water around, not this week's. */
fun HexFauna.usualTether(s: Species, p: Place): Float = tetherAt(s, p, if (s.maxWaterKm.isFinite()) usualDeep(p) else land.drink.nearRiver[p] + land.drink.nearLake[p] + land.drink.nearSpring[p],
    land.drink.waterKmMean[p])

/** [usualTether]'s deep water for the kinds bound to it: the fresh lakes, and the rivers big enough to lie in ([HexDrinkingWater.deep]). */
private fun HexFauna.usualDeep(p: Place) =
    min(1f, (if (land.hydro.meanFlow[hw.placeHex[p]] >= inflation.world.HexDrinkingWater.DEEP_RIVER_M3S) land.drink.nearRiver[p] else 0f) + land.drink.nearLake[p])

private fun HexFauna.tetherAt(s: Species, p: Place, water: Float, waterKm: Float): Float {
    if (s.maxWaterKm.isFinite()) return min(1f, water)
    val reachKm = s.dailyTravelKm * s.daysWithoutWater / 4f * (1f + 10f * s.waterFromFood * s.waterFromFood)
    val r = waterKm / reachKm
    return 1f / (1f + r * r)
}

/**
 * What place [p] offers kind [s] to live on, on [foodFor]'s scale: its plant food, and for the residents' hunters
 * the game, small prey and carrion there too, each by its share of the diet. (Game counts as plant food would
 * where it is [PREY_HALF] kg per km² against [Thresholds.FOOD_HALF], so that both weigh alike in the kind's bearings.)
 */
fun HexFauna.fareFor(s: Species, p: Place): Float {
    if (!s.carnivore) return foodFor(s, p)
    val d = s.diet
    val plants = d.plants; val animal = d.animal
    if (plants + animal <= 0f) return 0f
    val kg = (d.meat * (preyNow?.get(slot(s))?.get(p) ?: game(s, p)) + d.smallPrey * small.smallPreyKg(p) + d.carrion * KgM2(small.carrion[p]).perKm2.v) / animal.coerceAtLeast(1e-6f)
    return (animal * kg * Thresholds.FOOD_HALF / PREY_HALF + plants * foodFor(s, p)) / (plants + animal)
}

/**
 * Food for [s] in place [p] from its diet, as standing plants, kg/m²: grass from herbs, and the
 * browse (shoots), fruit, mast and roots stocks (counted as the standing plants that would give as much
 * in a week); less on cliffs it cannot climb.
 */
fun HexFauna.foodFor(s: Species, p: Place): Float {
    val d = s.diet
    val total = d.plants
    if (total <= 0f) return 0f
    val plants = land.palatable[p] * d.grass * land.plants.herb[p] +
        (d.browse * land.plants.browse(p) + d.fruit * food.fruit[p] + d.mast * food.mast[p] + d.seed * food.fallenSeed[p] + d.roots * food.diggable(p)) / REACH
    return plants / total * HexFood.access(s, land.crag[p])
}

/**
 * What place [p] grows a year of [s]'s plant food, kg/m² a year, by its diet: the palatable herbs for its grazing, the
 * shoots in reach for its browsing, the fruit, mast and the roots it can dig ([inflation.world.HexPlants.grassMade],
 * [HexFood.fruitMade]); less on cliffs it cannot climb. On one scale for every kind, as [foodFor] is not (it counts
 * browse, fruit, mast and roots standing at [HexFauna.REACH] times their weight).
 */
fun HexFauna.madeFor(s: Species, p: Place): Float {
    val d = s.diet
    val total = d.plants
    if (total <= 0f) return 0f
    val pl = land.plants
    val made = d.grass * pl.grassMade[p] + d.browse * pl.browseMade[p] + d.fruit * food.fruitMade[p] + d.mast * food.mastMade[p] + d.seed * food.seedMade[p] + d.roots * food.rootsMade[p]
    return made / total * HexFood.access(s, land.crag[p])
}

/** Whether a year of what places grow has been gathered ([madeFor]). */
fun HexFauna.madeKnown() = land.plants.madeYears >= HexFauna.MADE_YEAR && food.madeYears >= HexFauna.MADE_YEAR

/** How much a newcomer of [s], resident or group, is drawn to place [p]: its ground, the climate and water in an ordinary year, by its area. */
fun HexFauna.startWeight(s: Species, p: Place) = land.areaKm2[p] * suits(s, p) * climateSuits(s, p) * usualTether(s, p)

/**
 * The density at place [p] at which kind [k] holds all the ground there is, heads per km²: for a hunter, as many as the
 * food it lives on there lately holds ([huntersFood], [gameMean]): at [inflation.Tuning.gameSupport] of its weight in hunters for a hunter
 * of game (territories shrink where game is rich and spread where it is thin: wolves' numbers follow their prey's
 * biomass, Fuller 1989, lions' theirs, Hayward et al. 2007), at [SMALL_HUNTER_SUPPORT] for one living on small prey
 * and carrion; for every other kind its [usual] density, by its food and cover.
 */
internal fun HexFauna.usualAt(k: Int, p: Place): Float {
    val g = gameMean[k]
    if (g.isEmpty()) return usual[k] * foodScale(k, p) * hidingShare(k, p)
    val m = g[p.i]
    val support = kinds[k].preySupport ?: if (holdsByPrey(kinds[k])) tuning.gameSupport else SMALL_HUNTER_SUPPORT
    return if (m.isNaN()) usual[k] else max(TERRITORY_LEAST, support * m / kinds[k].massKg)
}

/**
 * How many of kind [k], a hunter or a plant-eater that holds ground, the territories at place [p] hold, heads per km²:
 * past them the floaters fight ([strife]). A hunter's ground is as big as it needs for its foods there to yield its
 * year's need ([Species.dailyIntakeKg]), of which a holder secures [inflation.Tuning.securedShare] against its
 * neighbours, the other hunters and the weather ([yieldMean], [foodYield]: as Jetz et al. 2004, Science 306:266, size
 * home ranges by need over the food's supply). (Before: by the family's field line to its prey, Fuller's for wolves,
 * Herfindal's for lynx, twice the usual numbers for the rest, which stood below what the food held: hunters fed in full
 * died of rivals, never of hunger, hb1202. By the week's food alone, they ate out the game living on small prey,
 * terp1203. The lines stay as checks: [Species.territories].) A plant-eater that holds ground (the bear,
 * [Species.holdsGround]) keeps [PLANT_HOLDERS_TIMES_USUAL] times its usual numbers: its week's plants fed it in full
 * wherever it stood, and held by its food alone bears rose 50-70 times and ate the boar out of the woods (terr1202).
 * What holds bears in the field, the seasonal mast and berries, is to come.
 */
internal fun HexFauna.holdersAt(k: Int, p: Place): Float {
    if (!kinds[k].carnivore) return PLANT_HOLDERS_TIMES_USUAL * usualAt(k, p)
    val y = yieldMean?.get(k)?.get(p.i) ?: Float.NaN
    if (y.isNaN()) return PLANT_HOLDERS_TIMES_USUAL * usualAt(k, p)
    val fromYield = max(TERRITORY_LEAST, tuning.securedShare * y / (kinds[k].dailyIntakeKg * DAYS_A_YEAR))
    // And as many as the grown standing here show it feeds: while they eat [FED_ROOM] of their need or more over the
    // year, there is room for all and more, and no one fights for it (Cubaynes et al. 2014: wolves kill wolves as their
    // numbers rise against their prey). By the yield alone, leopards fed in full at 1.4 times it died of rivals, and the
    // hunters stood at their field lines over roe ten times the record's, rt1223 (Olli 2026-12-23).
    val grown = adults[k][p]
    return if (grown > 0f) max(fromYield, grown * fedYear(k, p) / FED_ROOM) else fromYield
}

/** Kind [k]'s mean over the months of how well fed it has been at place [p] ([HexFauna.fedByMonth]). */
internal fun HexFauna.fedYear(k: Int, p: Place): Float {
    val fm = fedByMonth[k]; val i = p.i * 12
    var sum = 0f; for (m in 0 until 12) sum += fm[i + m]
    return sum / 12f
}

/**
 * How well fed over the year the grown hunters at a place must be for there to be room for them all ([holdersAt]): at it
 * the place holds just them, above it more. A round figure: a hunter short a twentieth of its need is near enough fed.
 */
internal const val FED_ROOM = 0.95f

/**
 * The heads a km² kind [k] makes room for at place [p] as it moves, settles and leaves ([appeal], [disperse],
 * [leaveShare]): a hunter's territories ([holdersAt]), the room it fights over, any other kind's usual numbers
 * ([usualAt]). (Before, the hunters went by their usual numbers here too and fought by their territories: the lean
 * land, where the territories held three times the usual, stood empty, and half and more of the leopards, jackals
 * and cheetahs floated on the rich ground and died of rivals, bal6_1203.)
 */
internal fun HexFauna.roomAt(k: Int, p: Place): Float = if (kinds[k].carnivore) holdersAt(k, p) else usualAt(k, p)

/**
 * What a resident mother of [s] must eat before she spares food for her young ([breeding]): a plant-eater her own hunger
 * line ([Hazards.hungerLine]), below which she burns her body; a hunter [HexFauna.HUNGER_FROM] as before. (From
 * [HexFauna.HUNGER_FROM], below the plant-eaters' own line, they bred while starving: at 10-30 times the field's most,
 * fed 0.4-0.5, bal13_1204.)
 */
internal fun breedingLine(s: Species): Float = if (s.carnivore) HexFauna.HUNGER_FROM else Hazards.hungerLine(s)

/**
 * The heads a km² kind [k]'s crowding at place [p] is reckoned against ([Hazards.crowding], crowded at [HexFauna.CROWDED]
 * times it): a hunter's territories ([roomAt]); a plant-eater's, the heads whose year's intake is what the place grows of
 * its foods a year ([madeFor]), over [HexFauna.CROWDED]: so it is crowded, and its plagues bite, where it and those that
 * share its parasites ([sharersKm2]) eat all that grows. Below that its food holds it, as the herds eat the sward down
 * ([graze]). (Against its usual numbers, Damuth's for its size: the herds spent 71-74% of their head-weeks crowded and
 * plagues were 13-37% of their deaths while they ate 10% of what the steppe grew, bal12_1204, damuth-appetite.) Its usual
 * numbers until a year of what grows is known.
 */
internal fun HexFauna.crowdRoomAt(k: Int, p: Place): Float {
    val s = kinds[k]
    if (s.carnivore || s.diet.plants <= 0f || !madeKnown()) return roomAt(k, p)
    return max(TERRITORY_LEAST, madeFor(s, p) * 1e6f / (s.dailyIntakeKg * DAYS_A_YEAR * HexFauna.CROWDED))
}

/**
 * How many times its [usual] numbers place [p] holds of plant-eater [k]: its food there ([foodMean]) against its
 * food over the country it lives in ([foodRef]), to the power [Tuning.usualByFood], within [USUAL_FOOD_LEAST] and
 * [USUAL_FOOD_MOST]. Damuth's densities are means over the country a kind lives in, rich and poor ground together;
 * here rich ground holds more and poor less, as many over all. 1 for every other kind, and until the means are reckoned.
 */
internal fun HexFauna.foodScale(k: Int, p: Place): Float {
    val power = tuning.usualByFood; val m = foodMean[k]
    if (power <= 0f || m.isEmpty()) return 1f
    // (Against the kind's own country's food. A yardstick of what each place grows, t.usualMade, was dropped 2026-11-30:
    // madeab1125 took boar, bear and roe to under half and gazelle and ostrich to nothing.)
    val f = m[p.i]; val r = foodRef[k]
    if (f.isNaN() || !(r > 0f)) return 1f
    return (f / r).pow(power).coerceIn(USUAL_FOOD_LEAST, USUAL_FOOD_MOST)
}

/**
 * The share of place [p] that plant-eater [k] can live on, if it is one that hides in thickets ([Niches.Shelter.THICKET])
 * or escapes up crags ([Niches.Shelter.CRAG]): the ground its shelter covers there ([preyShelter]: the scrub and woods,
 * the cliffs and broken ground, and the reeds and water for those that take to them), as far as [Tuning.coverReach]
 * times it, at least [HIDING_LEAST]. A place's cover is a mean over its ground: at a third, a boar, a deer or an elk
 * lies up in the third that is thicket and feeds out from it, and the open rest is not its country; counted as all of
 * it, the boar held the steppe as thick as the oak woods (cover 0.56 where they stood on the steppe, shrubs 1 kg/m²).
 * So with the crags: without them the wild goat, a cliff kind, stood at 5-13 a km² on the flat steppe and in the woods
 * (eval 2026-11-19), its liking for broken ground counted only where the residents were first set down ([suits]).
 * 1 for every other kind.
 */
internal fun HexFauna.hidingShare(k: Int, p: Place): Float {
    val reach = tuning.coverReach; val s = kinds[k]
    if (s.carnivore || reach <= 0f || Niches.Shelter.THICKET !in s.shelters && Niches.Shelter.CRAG !in s.shelters) return 1f
    return (reach * preyShelter(s, p)).coerceIn(HIDING_LEAST, 1f)
}

/** Reckons [foodRef] from [foodMean] ([foodScale]). */
internal fun HexFauna.reckonFoodRef() {
    val w = foodRefWeights ?: Array(kinds.size) { k -> if (foodMean[k].isEmpty()) FloatArray(0) else FloatArray(n) { p -> val pl = Place(p); land.areaKm2[p] * climateSuits(kinds[k], pl) * usualTether(kinds[k], pl) } }
        .also { foodRefWeights = it }
    for (k in kinds.indices) {
        val m = foodMean[k]; val wk = w[k]
        if (m.isEmpty()) continue
        var sw = 0.0; var swf = 0.0
        for (p in 0 until n) { val f = m[p]; if (f.isNaN()) continue; sw += wk[p]; swf += wk[p] * f }
        foodRef[k] = if (sw > 0.0) (swf / sw).toFloat() else 0f
    }
}

/** [ruggedFits], made once (a loaded world has none until first asked). */
@Synchronized internal fun HexFauna.ruggedFitMap(): ConcurrentHashMap<Float, FloatArray> = ruggedFits ?: ConcurrentHashMap<Float, FloatArray>().also { ruggedFits = it }

/** [ruggedFitOf], made once. */
@Synchronized internal fun HexFauna.ruggedFitTable(): java.util.concurrent.atomic.AtomicReferenceArray<FloatArray> =
    ruggedFitOf ?: java.util.concurrent.atomic.AtomicReferenceArray<FloatArray>(Catalogue.all.size).also { ruggedFitOf = it }

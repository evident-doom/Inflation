package inflation.ecology

import inflation.ecology.trace.*
import inflation.Trace
import inflation.world.Place
import inflation.world.get
import inflation.world.set

import inflation.world.Date
import inflation.Tuning
import inflation.monthsFrom
import inflation.Config
import inflation.world.Weather
import inflation.world.HexLand
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// The numbers the bands on the hexes live by.

/** Days of going a tick's (6 days') net shift amounts to, at the usual pace or a trek's; a longer step reaches further ([GroupWorld.stepShift]). */
internal const val SHIFT_DAYS = 2f
/** Snow depth that doubles the effort of going, mm. */
internal const val SNOW_EFFORT_MM = 150f
/** How much more than its needs an animal eats, at most, when food is plentiful and its reserves are short; share of that surplus laid on as reserves. */
internal const val SURPLUS_EAT = 0.3f
internal const val FAT_EFFICIENCY = 0.6f
/** A newborn's weight against its mother's, paid from her reserves. */
internal const val NEWBORN_SHARE = 0.08f
/**
 * The food a mother gives in milk to nurse a young to weaning, against her own weight: a quarter. A wild sow weans her
 * piglets at some 8-10 kg after three months, about a tenth of her weight each, out of milk worth some two to three times
 * the food that gain holds, the piglets rooting for part of their own from a few weeks (from memory of the record): a
 * litter of five costs her some two months of food on top of her own. A hind or a doe nursing one calf or fawn, a week or two.
 */
internal const val MILK_SHARE = 0.25f
/**
 * The food a wild mother gives in milk to nurse her year's young to weaning, against her own weight, shared among them:
 * her own weight. A gazelle's fawn, a mare's foal or a ewe's lamb is weaned at some 35-50% of its mother's weight, a roe's
 * twins at some 40% each, a wild sow's litter of five at 8-10 kg apiece, out of milk worth some two to three times the food
 * that gain holds, the young taking part of their own as they grow (from memory of the record): about her weight a year
 * whether she bears one or five. (At [MILK_SHARE] a young whatever the litter, the sow's rule, a gazelle's fawn cost nine
 * days of her food and her fat paid it however she was fed: births at 0.82-0.97 of the most where the herds stood at
 * 4-25 times the field's densities fed 0.4-0.55 in spring, bal15_1205, birth-limits.) People keep [MILK_SHARE].
 */
internal const val MILK_LITTER = 1f
/** The months a mother nurses over, days: what she spares of her food over them goes to her young ([breeding]). */
internal const val NURSING_DAYS = 90f
/** A young of [s], in days of its mother's food: what she gives of her reserves or her food to bear it and nurse it to weaning. */
fun youngDays(s: Species) = (NEWBORN_SHARE + milkShare(s)) * s.massKg / s.dailyIntakeKg
/** The food a mother of [s] gives in milk to nurse a young of hers to weaning, against her own weight ([MILK_LITTER], people [MILK_SHARE]). */
fun milkShare(s: Species) = if (s.human) MILK_SHARE else MILK_LITTER / max(1f, s.youngPerFemale)

/**
 * What a mother fed [fed] over [days] can give her young of the week's food: what she ate above her hunger [line], days of
 * food: [HexFauna.HUNGER_FROM], or a resident plant-eater's own ([Hazards.hungerLine] in its season: below it she is
 * burning her body, and spares nothing).
 */
fun spareDays(fed: Float, days: Int, line: Float = HexFauna.HUNGER_FROM) = max(0f, fed - line) * days

/**
 * What a mother of [s] fed [fed] spares for [young] of hers over their nursing, days of food: what she eats above the
 * hunger line over the nursing months ([NURSING_DAYS]), as many of them as [young] are of her year's ([Species.youngPerFemale]),
 * and at least this step's [days]. (The step's alone, a litter of five cost a sow a fortnight's fat and she bore it in any year.)
 */
fun nursingSpare(s: Species, young: Float, fed: Float, days: Int, line: Float = HexFauna.HUNGER_FROM): Float =
    spareDays(fed, 1, line) * max(days.toFloat(), NURSING_DAYS * min(1f, young / s.youngPerFemale.coerceAtLeast(1e-3f)))

/**
 * How fast young that found [fed] of their want by eating this week grow up, as a share of their kind's rate
 * (1 / [Species.yearsToMaturity] a year): on what they eat beyond their upkeep, their resting need
 * (1 / [Allometry.FIELD_OVER_BASAL] of a free-living animal's intake), as a mother nurses on what she eats beyond hers
 * ([nursingSpare]); at the kind's rate fed [full] ([inflation.Tuning.youngGrowthFull]). Under density the field's young
 * grow slowly and breed late (Rum red deer hinds first calving at 2 at low density, at 3-4 at high: Clutton-Brock), and
 * the young, not the grown, are what a herd's numbers turn on (Gaillard et al. 1998). Before, they grew up whatever
 * they ate: places under half fed raised 75-90% of the young a grown one of the well fed (fed-and-growing, bal18_1205).
 * Slow, they stay young and die as the young die. (Not people's children, whose growing the bands' choices do not
 * reckon with.)
 */
fun growingShare(fed: Float, full: Float): Float {
    val upkeep = 1f / Allometry.FIELD_OVER_BASAL
    return ((fed - upkeep) / (full - upkeep).coerceAtLeast(1e-3f)).coerceIn(0f, 1f)
}

/**
 * The share of her young due this step a mother of [s] bears, [young] of them in full: she builds and nurses them first
 * out of the food she eats beyond the hunger line over their nursing ([nursingSpare]), the rest out of her reserves of
 * [fat] days, and rears only those she can. So a well-fed sow rears her whole litter, and a lean one after a poor mast a few.
 * Of what she spares of her food, only [brought] reaches her young: all of it for a plant-eater, whose milk is made of
 * it; for a hunter, as much as it can bring them ([HexFauna.broughtShare]).
 */
fun breeding(s: Species, young: Float, fat: Float, fed: Float, days: Int, line: Float = HexFauna.HUNGER_FROM, brought: Float = 1f): Float {
    val cost = young * youngDays(s)
    return if (cost > 0f) min(1f, (brought * nursingSpare(s, young, fed, days, line) + fat) / cost) else 1f
}

/**
 * The young a mother of [s] is due in a step, its [share] of her season ([seasonShare]), fed [protein] of her need for
 * it: mothers short of protein bear and suckle fewer. How many she bears of them is [breeding]'s. The one rule for
 * residents and groups. (Breeding ranges, only so many mothers breeding where they crowd past so many times their usual
 * numbers, were off since nosick1128 and huntab1128 and are gone: food, the hunters and their own kind hold them.)
 */
fun youngDue(s: Species, protein: Float, share: Float): Float = s.youngPerFemale * protein * share

/**
 * The share of her season a mother of [s] whose season starts in month [start] bears in the step of [days] from [date]:
 * none out of season; else a step's share of the season ([Date.DAYS_PER_MONTH] days a month, so a month of four or five
 * weekly steps counts alike), no more than the [left] of it she has not borne this year, and in the season's last step
 * all she has left. The one rule for residents and groups.
 */
fun seasonShare(s: Species, start: Int, left: Float, date: Date, days: Int): Float {
    val within = seasonDays(s, start, date, days)
    if (within <= 0) return 0f
    // (A step that reaches past the season's end bears all she has left; else the season's days it holds.)
    val last = monthsFrom(start, date.plusDays(days).month) >= s.birthMonths
    return if (last) left else min(left, within / (s.birthMonths * Date.DAYS_PER_MONTH.toFloat()))
}

/**
 * The days of the step of [days] from [date] that fall in [s]'s birth season beginning in month [start]: counted day by
 * day of the step, not by the month it starts in, so a step longer than a month neither skips a season nor bears through
 * months outside it.
 */
fun seasonDays(s: Species, start: Int, date: Date, days: Int): Int = seasonDays(start, s.birthMonths, date, days)

/** The days of the step of [days] from [date] in a season of [months] months beginning in month [start] ([seasonDays]). */
fun seasonDays(start: Int, months: Int, date: Date, days: Int): Int {
    var n = 0; var d = 0
    while (d < days) {
        val at = date.plusDays(d); val run = min(days - d, Date.DAYS_PER_MONTH - (at.dayOfMonth - 1))
        if (monthsFrom(start, at.month) < months) n += run
        d += run
    }
    return n
}

/** The month a mother of [s] whose season starts in month [start] starts her year again: the middle of the months outside it. */
fun offSeason(s: Species, start: Int) = (start + s.birthMonths + (12 - s.birthMonths) / 2) % 12

/** Days of reserves a mother of [s] fed [fed] over [days] gives up for [young] young: what her spare food did not build. */
fun fromReserves(s: Species, young: Float, fed: Float, days: Int, line: Float = HexFauna.HUNGER_FROM) = max(0f, young * youngDays(s) - nursingSpare(s, young, fed, days, line))
/** Share of its fill above which a group lays on reserves rather than drawing on them (a week's food is never exactly what it needs). */
internal const val WELL_FED = 0.9f
/**
 * How far browse stretches to make up for grass under snow: to (1 + this) times its usual share; and how far a fed
 * hunter lays on fat from each of its foods. A shortfall is otherwise made up as far as the gut holds (grass, browse)
 * or the place has the food (fruit, roots, prey, carrion).
 */
internal const val SWITCH = 1f
/**
 * Hunters of other kinds: strength ratio from which the stronger robs a kill (with this chance), and the
 * chance a much stronger party kills an adult of the other, or one of its young.
 * (Kills of young were 0.1 and of grown 0.01: then other hunters took some 30% of the lynx's kit deaths and 45% of its
 * grown ones, a fifth of the wolves' deaths were pups killed by leopards and lions, and lions took 39% of the leopard cubs
 * killed, against the record's few: Swanepoel et al. 2014 had three quarters of leopard cub deaths at the hands of their own
 * kind and a few by lions and hyenas; lynx kits die mostly of hunger and disease, the grown at people's hands, wolves
 * killing few (from memory, not checked). Lowered to 0.03 and 0.004 (lynx1221, ig1221).)
 */
internal const val THEFT_RATIO = 1.3f
internal const val THEFT = 0.5f
internal const val INTRAGUILD_KILL = 0.004f
internal const val INTRAGUILD_KILL_YOUNG = 0.03f
/** As [INTRAGUILD_KILL] where people are one side, killing or killed: kept at the old 0.01, as people's losses to beasts and their kills of them were fitted to it. */
internal const val PEOPLE_KILL = 0.01f
/** The share of a much stronger party's chances at young in hiding that come to nothing ([youngHidden]); an estimate, not checked. */
internal const val YOUNG_HIDDEN = 0.5f
/** How much a hunting party is put off a place held by a much stronger party of another kind. */
internal const val AVOID_STRONGER = 0.3f
/** How much of a courser's success thick cover takes away (a cheetah in a wood runs into trees). */
internal const val COURSING_COVER = 0.7f
/**
 * Paths: share of the way to fully worn one passage of a group of [PATH_MASS_KG] or more wears;
 * weekly share plants take back at the greenest (less on bare ground); weight of a group that wears
 * a path at the full rate, kg; how much a fully worn path eases the going on middling ground (more
 * on broken); how much likelier hunters meet game, or people, on a busy path (they wait there).
 */
internal const val PATH_WEAR = 0.05f
internal const val PATH_FADE = 0.03f
internal const val PATH_MASS_KG = 3000f
/**
 * How much a week of a band living in a hex wears each of its six borders, as a share of what a through going wears
 * ([PATH_WEAR]), before its weight ([PATH_MASS_KG]): a band of 25 wears its borders toward about half worn,
 * where plants regrow at the usual pace ([PATH_FADE]), within a few months; a guess, unmeasured.
 */
internal const val CAMP_WEAR = 0.05f
internal const val PATH_EASE = 0.5f
internal const val AMBUSH = 1f
/**
 * Sea crossings: most hexes of open sea between two coasts that count as a strait; effort of each km swum
 * against a km walked; share of a swimming group that drowns on a strait as wide as all it can swim (young
 * twice that).
 */
internal const val SEA_HEXES = 2
internal const val SWIM_EFFORT = 10f
internal const val DROWN = 0.05f
/** What a band takes a sign it cannot read to be: a middling value, neither good nor bad. */
internal const val SIGN_GUESS = 0.3f
/**
 * How much harder thick cover makes people's going; share of what the camp's own hex gives that each hex
 * round it gives a band's gatherers at the usual range.
 */
internal const val COVER_GOING = 0.5f
internal const val RING_REACH = 0.15f
/** How much the old, the sick and the lamed slow a band's going (all of it so: this share slower). */
internal const val WEAK_SLOW = 0.6f
/** Hunting is worked region by region in squares this wide, km (wider than any party's week, see [hunt]). */
internal const val HUNT_BLOCK_KM = 150f
/** Parties that kept near home this week are worked in squares this wide, km (see [hunt]). */
internal const val HUNT_FINE_KM = 50f
/** How much the best shelter takes off a hunter's chance; how likely a group that senses danger first slips away. */
internal const val SHELTER_EFFECT = 0.7f
internal const val AVOID_SKILL = 0.6f
/** People: plant food counted against game by weight (it is easier to come by, but not all is worth gathering); how much a safe camp site adds. */
internal const val PLANT_FOOD_WEIGHT = 0.5f
internal const val CAMP_SAFETY = 0.5f
/** Days of food a band has stored when the world begins. */
internal const val START_LARDER_DAYS = 30f
/**
 * Founding bands' dress for their country ([HexGroups.dressForCountry]): from a half kit where the coldest month is
 * [FOUNDER_WARM_C] °C or milder to a whole one where it is [FOUNDER_COLD_C] or colder, and sewing that much nearer mastery
 * by [FOUNDER_COLD_SEWING] (estimates: people of cold countries wear whole, tailored outfits, as the Inuit's of caribou
 * hide; the bounds are a guess). No band is founded where the warmest month is under [FOUNDER_TREELINE_C], the alpine
 * meadow's bound ([inflation.world.Biomes]).
 */
internal const val FOUNDER_WARM_C = 10f
internal const val FOUNDER_COLD_C = -5f
internal const val FOUNDER_COLD_SEWING = 0.5f
internal const val FOUNDER_TREELINE_C = 10f

/**
 * How founding bands' numbers follow the food their ground gives a km² ([HexGroups] startFood): 1 in proportion, 0 not at
 * all. At 0.5 forest starts with some 1.6 times steppe's people and 3 times semi-desert's (their food 2.5 and 10 times
 * apart), near the forager record's log-linear rise with productivity (Zhu et al. 2021). Fitted to that, not sourced.
 */
internal const val START_FOOD_POWER = 0.5f
/**
 * The spread of people's bands' sizes when the world begins, as the sd of their log: foragers' residential camps run from about
 * half to about twice the usual size, a dozen to fifty or so about a mean of 25-30 (Kelly 1995; Marlowe 2005; both from memory,
 * to check), which a lognormal of sd 0.4 spans in nine bands of ten (an estimate fitted to that range).
 */
internal const val START_BAND_SPREAD = 0.4f
/** Share of its larder a band gives one that is going hungry, when they meet. */
internal const val BAND_GIFT = 0.3f
/** Chance a band burns off the dry grass around its camp in a dry-season week (a tick; over a longer step [GroupWorld.overTicks]), to bring up green grass that draws game. */
internal const val BURN_OFF = 0.1f
/** How much a camp fire through the night keeps lions and hyenas from taking people. */
internal const val CAMPFIRE = 0.7f
/** Soil water below which a place is in a dry spell, mm; rain ahead that promises relief, mm a week. */
internal const val DRY_SOIL_MM = 40f
internal const val RAIN_AHEAD_MM = 20f
/** Prey, kg per km² weighed by catchability, at which a place is half as good as it gets for a hunter. */
internal const val PREY_HALF = 200f
/** planDiag=kind: once a month, the reasons of one in 97 of that kind's groups for the place it chose, on stderr. */
internal val PLAN_REASONS = Trace(Config.Key.PLAN_DIAG, "plan reasons", share = 1f / 97, byKind = true)
/** Strength of the pull to better country beyond which a group treks rather than drifts. */
internal const val ASTRAY = 0.5f
/**
 * How much farther ground counts against nearer when a band's forebears chose its seasonal places: a place at
 * the edge of the range is worth 1/(1 + this) of one at home.
 */
internal const val SEASON_DISTANCE = 0.25f
internal const val STAY = 0.05f
/** Share of a remembered season's place's worth kept each week the band is elsewhere (about a tenth lost a year). */
internal const val MEMORY_FADE = 0.998f
/** How much a hungry group is put off ground it has hunted out lately. */
internal const val HUNGRY_LEAVE = 0.5f
/** Chance a chase at a fully catchable quarry succeeds. */
internal const val CATCH = 0.35f
/**
 * Time making a kill takes, days (the last rush, pulling it down, dragging it off); time each stalk or chase takes, whether
 * or not it ends in a kill (about an hour of a day: stalks of tens of minutes, chases of a minute or two, from memory);
 * and eating at this many kg a day per kg of hunter.
 */
internal const val HANDLING_DAYS = 0.3f
/**
 * The days a kill of [kg] takes hunter [s] ([HANDLING_DAYS] for game of its own weight or more), less for smaller game in
 * proportion: a wolf kills a fawn it finds lying in the grass in minutes, not the hours it takes to pull down a hind.
 * (At a third of a day for any kill, a kilo or so of newborn fawn was worth less to a wolf than a grown roe, and wolves
 * passed the fawns by while there were grown ones about.)
 */
internal fun handlingDays(s: Species, kg: Float) = HANDLING_DAYS * min(1f, kg / s.massKg.coerceAtLeast(1f))
internal const val STALK_DAYS = 0.04f
internal const val EATING_RATE = 0.15f
/**
 * How fast a beast eats meat at a kill, kg a day per kg of its own: 2, a fifth of its weight in about 2.4 hours, the meal
 * and a rest by the kill (an estimate: from memory, not checked, a beast of prey gorges a fifth or so of its weight at a
 * sitting within about an hour, a cheetah family eats a gazelle in under an hour). The days a meal keeps it from hunting
 * go by this; what its gut takes in a week goes by [EATING_RATE], and the digesting lies in the hours it does not hunt.
 * (At [EATING_RATE] for both, a cheetah family spent 0.73-0.77 days of hunting on each gazelle and half of each kill's
 * days eating, and went hungry for want of days: kd1223.) People keep [EATING_RATE]: they butcher, carry, cook and chew.
 */
internal const val MEAL_RATE = 2f
/** Share of the time a hunting party on the move is searching, and sensing prey on either side as far as its kind senses. */
internal const val SEARCHING = 0.3f

/**
 * A warm-blooded animal below its comfortable range burns more to keep warm: [COLD_COST] more food
 * for each 10 °C of cold it feels beyond what its coat keeps off, at most [COLD_MAX] times its need.
 * (People's, by their body heat: [BodyHeat].)
 */
fun coldNeed(s: Species, felt: Float, month: Int, tuning: Tuning): Float = min(COLD_MAX, 1f + COLD_COST * tuning.coldCost * s.coldC(felt, month) / 10f)
internal const val COLD_COST = 0.1f
internal const val COLD_MAX = 1.6f

/**
 * What the week's going costs [g] in food, as a share of a week's need: each km of net shift (the
 * hexes passed) costs [WALK_COST] of a day's food. (Mammals spend about 2-3 J per kg per m walking,
 * a little under a hundredth of a day's energy per km, whatever their size; the walking within its
 * usual range is part of the day's need already.)
 */
fun HexGroups.walkCost(g: HexGroup): Float = WALK_COST * max(0, g.path.size - 1) * hex.hexKm.toFloat() / days *
    // (People pushing through thick woods and scrub go slower and tire more than in the open.)
    (if (g.species.human) 1f + COVER_GOING * land.plants.cover(g.place) else 1f) +
    // (Gatherers going further than usual walk the difference out and back each day; keeping nearer, they walk less.)
    (g.band?.let { b -> dialed(DialSite.GATHER_WALK, b.gatherRange, WALK_COST * GATHER_WALK_KM * (b.gatherRange - 1f) * 0.5f) { 0f } } ?: 0f) +
    // (And the height it gained on the way costs as the level walk it equals, see [climbKmPerM].)
    WALK_COST * climbKmPerM(g.species.massKg) * g.climbedM / days
internal const val WALK_COST = 0.011f

/**
 * The km of level walking that a metre climbed costs as much as, for an animal of [massKg]: lifting its body takes
 * about [CLIMB_J_PER_KG_M] per kg per m gained whatever its size (g over the muscles' ~30% efficiency; Taylor, Caldwell
 * & Rowntree 1972), walking on the level 10.7 M^-0.316 J per kg per m (Taylor, Heglund & Maloiy 1982). So a metre up is
 * about 13 m of level going for a 100 kg animal, 12 m for a person (Naismith's rule has about 8), 6 m for a 10 kg one.
 * Going down is taken as free: on the gentle slopes of a week's going it costs no more than the level.
 */
fun climbKmPerM(massKg: Float): Float = CLIMB_J_PER_KG_M / (10.7f * massKg.pow(-0.316f)) / 1000f
internal const val CLIMB_J_PER_KG_M = 33f

/**
 * How far a group sees this week against a clear day in the open, 0..1: rain, snow and fog cut the
 * view (half in [SIGHT_RAIN_MM] of rain or snow a week), so does the haze over hot ground, and thick
 * cover hides game from all but those close by.
 */
fun GroupWorld.sight(p: Place, weather: Weather): Float = sightAt(land, p, weather)

/** [GroupWorld.sight] at place [p] of [land], for any hunter there (a band's party or a resident's). */
fun sightAt(land: HexLand, p: Place, weather: Weather): Float {
    val wet = 1f / (1f + weather.tickPrecipitation(p) / SIGHT_RAIN_MM)
    val haze = if (weather.temperature[p] > SIGHT_HAZE_C) 0.8f else 1f
    return wet * haze * (1f - SIGHT_COVER * land.plants.cover(p))
}
internal const val SIGHT_RAIN_MM = 60f
internal const val SIGHT_HAZE_C = 32f
internal const val SIGHT_COVER = 0.5f
/**
 * Country: what a band sees of the land from the high points on its way (the line of sight from
 * them, as far as the weather lets it see), at most [SIGHT_RINGS] rings of hexes; and how many more
 * rings scouts range when it sends a share of its people ahead of the camp ([SCOUT_RINGS] when two
 * or more go).
 */
internal const val SIGHT_RINGS = 4
internal const val SCOUT_RINGS = 3
/** The scaffold's share of a band's adults out scouting rather than foraging. */
internal const val SCOUT_SHARE = 0.05f
/**
 * Optimal foraging: how far to each side of its way a hunter finds small game, km; the share of
 * small game met that a hunter of [SMALL_HUNTER_KG] or less catches (bigger ones are clumsier with
 * it); days to catch a kilo of it (many tries for each vole or hare); days to pick a kilo of fruit
 * or dig one of roots; how much longer bones take to crack and eat than meat.
 */
internal const val SMALL_SENSE_KM = 0.02f
internal const val SMALL_CATCH = 0.3f
internal const val SMALL_HUNTER_KG = 15f
internal const val SMALL_HANDLING_DAYS_PER_KG = 0.3f
/**
 * How far to each side of its way a beast finds small game, as a share of how far it sees or winds big game
 * ([Species.senseKm]): a vole rustling or a hare in its form is met much closer than a herd, at some 200 m for a jackal or
 * a leopard (foxes hear voles under the snow some tens of metres off, from memory). People find it at [SMALL_SENSE_KM]
 * whatever their senses, by snares, nets and digging ([smallSenseKm]). (At people's 20 m, jackals could not feed on the
 * small prey there was and fell to a twentieth, srate1203; at a fortieth of their senses, they starved in the lean
 * seasons all the same, sense1203.)
 */
internal const val SMALL_SENSE_SHARE = 0.05f
/**
 * A beast's days to catch and eat a kilo of small game, shared by its hands ([smallSenseKm]'s kin): it pounces and bolts
 * a vole where people set and check snares and skin and cook it ([SMALL_HANDLING_DAYS_PER_KG]). With eating
 * ([SMALL_EATING]) at most some 2 kg a head a day, about the need of a hunter of Carbone et al.'s 21.5 kg (1999), above
 * which none lives on small prey. (At 0.2, once hungry hunters made up their need from small prey before poor game,
 * lr1221, the 22 kg wolf could live on it at 1.6 times its need: half its food was small prey, against a quarter in its
 * diet, and wolves stood at 0.08 a km² of forest. At 0.3 its diet came back, with jackals and lynx as they were; at 0.38
 * the leopard fell to a third, wh1221, wg1221. At 0.3 in bal1203 jackal pairs could not feed their pups, before much else changed.)
 */
internal const val BEAST_SMALL_HANDLING_DAYS_PER_KG = 0.3f
/** [SMALL_HANDLING_DAYS_PER_KG] for people, [BEAST_SMALL_HANDLING_DAYS_PER_KG] for a beast. */
internal fun smallHandlingDaysPerKg(s: Species) = if (s.human) SMALL_HANDLING_DAYS_PER_KG else BEAST_SMALL_HANDLING_DAYS_PER_KG
/** How far to each side of its way [s] finds small game, km: [SMALL_SENSE_KM] for people, its senses' [SMALL_SENSE_SHARE] for a beast. */
internal fun smallSenseKm(s: Species) = if (s.human) SMALL_SENSE_KM else s.senseKm * SMALL_SENSE_SHARE
/**
 * Share of the small game a hunter would find on bare ground that full ground cover hides from it ([HexPlants.groundCover]):
 * burnt ground shows its burrows and tracks (Bird, Bird & Parker 2005, Hum. Ecol. 33:443: Martu burning raises the
 * returns on burrowed small prey; the size here is an estimate).
 */
internal const val SMALL_HIDE = 0.5f
internal const val PLANT_HANDLING_DAYS_PER_KG = 0.15f
internal const val BONE_DAYS = 3f
/**
 * Digging roots and searching out small finds take this many times as long a kilo as picking fruit; days of
 * all hands to reap, thresh and grind a kilo of grass seed by hand; to catch and clean a kilo of fish.
 * (Grass seed: 0.5 days of 6 working hours is 0.33 kg an hour bare-handed, some 0.6 with sickle and grinder; gathering
 * fallen wild cereal grain in northern Israel gave 0.18-0.58 kg of dehusked grain an hour, 0.34 on average: Kislev,
 * Weiss & Hartman 2004, PNAS 101:2692. Reaping a dense stand with a sickle is faster, unmeasured here.)
 */
internal const val ROOT_DIGGING = 2f
/**
 * Ground a band's gatherer searches for roots and bulbs in a day, m². Roots must be found before they are dug, so
 * thin ground takes longer a kilo: Holling's disc equation, days a kilo = digging + 1 / (search x density). Fitted to one
 * pair of figures. Naive foragers in the southern Cape took about two hours to 2,000 kcal: half of 26 events got there
 * within two hours (Singels et al. 2015, PeerJ PrePrints 3:e1573). The ground held 52-160 kg/ha of edible underground
 * organs, fresh (Singels 2013), at about 1.9 kcal/g. The digging time here alone gives some 1,400 kcal/h, so the search
 * takes the rest: about 190 m² searched an hour, or 1,100 m² over a 6-hour day. This is an approximation. Skilled foragers
 * search faster than naive ones, and the fit rests on the digging time being right. Fallen mast, counted in the same stock,
 * is easier to find than bulbs.
 */
internal const val ROOT_SEARCH_M2_PER_DAY = 1100f
/**
 * The share of [ROOT_SEARCH_M2_PER_DAY] a gatherer searches where nothing of the bulbs and tubers shows above ground
 * ([rootSearchM2]): they are found by their leaves and flowers. The Cape's figures were taken in the season the geophytes
 * are in leaf; with the leaves gone, wild onions, tulips and foxtail lilies on the steppe, or the Cape's corms, are found only
 * where they are remembered or by a dry stalk, and are dug in spring when they show (from memory of the record; an estimate).
 * In the model, they were dug mostly in winter and gone by April (ss1230).
 */
internal const val LEAFLESS_ROOT_SEARCH = 0.25f
/** Ground a gatherer searches for bulbs and roots at [p] in a day, m²: [ROOT_SEARCH_M2_PER_DAY] as their leaves show, the herbs' greenness standing for them. */
internal fun HexLand.rootSearchM2(p: inflation.world.Place): Float =
    ROOT_SEARCH_M2_PER_DAY * (LEAFLESS_ROOT_SEARCH + (1f - LEAFLESS_ROOT_SEARCH) * plants.green[p].coerceIn(0f, 1f))
/**
 * Ground a band's gatherer scans for fruit on the bush, mast under the trees and ripe seed heads in a day, m²: as for roots
 * ([ROOT_SEARCH_M2_PER_DAY]), the thinner the food the longer a kilo, but fruit and nuts are seen, not dug for. An estimate,
 * no measured figure found: some 2 km/h while searching (half the walking pace, [WALK_KM_PER_HOUR]) over a 6-hour day
 * and a swath of some 5 m in which a bush's fruit or a scatter of acorns is seen, 60,000 m². Field returns with travel
 * and processing run several times below those in the patch (mongongo 1,600-5,200 kcal/h on site, 460-910 with travel
 * and processing: Blurton Jones, Hawkes & Draper 1994), but most of that gap is the walk to the groves ([GATHER_LOAD_KG])
 * and the cracking; the search itself costs little where fruit or mast is thick.
 */
internal const val PLANT_SIGHT_M2_PER_DAY = 60_000f
/**
 * The share of the mast that is bitter and must be leached before it is eaten: the acorns of most oaks, and wild bitter
 * almonds, against beech nuts, hazel nuts, pine nuts and sweet acorns. An estimate, no measured share found.
 */
internal const val MAST_BITTER = 0.7f
/**
 * Days of a band's hands to pound and leach a dry kg of bitter mast, at a start band's skill, on top of gathering and
 * shelling it ([BAND_FRUIT_DAYS_PER_KG]). From two small trials, weak sources: the whole process came to some 364 kcal/h
 * (Garza, a hobby trial of 100 acorns), or about 11 h a kg of kernel at 4.0 kcal/g (Kievman et al. 2025); gathering and
 * shelling took some 4 h a kg of kernel (Low Tech Institute 2017), leaving about 7 h, 1.2 days of 6 hours. Acorn processing
 * takes much more labour for its food than most plant foods (Basgall 1987, as cited by Glassow; no figure).
 */
internal const val MAST_LEACH_DAYS_PER_KG = 1.2f
/**
 * Reaping grain ([reapDaysPerKg]):
 * - [CUT_M2_PER_HOUR]: ground a reaper covers an hour by hand, uprooting or snapping off the ears: uprooting einkorn 10 m² an
 *   hour and bread wheat 5, a deer's jaw 9 (Häg 2024, "An experimental investigation of alternative Neolithic harvesting
 *   tools", EXARC 2024/4). 8. With a sickle ([SICKLE_GAIN]) some 25.
 * - [THRESH_DAYS_PER_KG]: threshing, winnowing and cleaning a kilo. A flail threshes some 8 bushels of wheat a day, 20-27 kg an
 *   hour (McConnell 1911 and Atack & Passell 1994, as cited in Wikipedia's "Threshing"), 0.007 days of 6 hours a kilo; hand
 *   threshing of sorghum and millet some 75 hours a hectare (van Heemst, WUR). Winnowing and cleaning, and parching and
 *   pounding the hulled wheats out of their husks, were not found: 0.05, some seven times the flail's rate, an allowance for
 *   them (unsourced).
 * - [REF_STAND_KG_M2]: the stand at which bands reaped wild cereal in a traced year (stand trace, main 93d43621, m5-1 and
 *   m5-3: kg-weighted medians 0.0019 and 0.0028 kg/m², 2026-11-04). At it cutting takes some 3 days a kilo even with a
 *   sickle: the stands of the record were hundreds of kg/ha (Harlan took some 2 kg an hour in dense wild einkorn, from
 *   memory), the model's were some 20-30: wild cereals now stand as dense patches ([HexFood.WILD_STAND_GRAIN]), and this is
 *   only the stand against which a band's seed days are priced.
 * - Grass seed ([smallSeedDaysPerKg]): beaten into baskets, parched and winnowed, small seeds return some 300-1,000 kcal/h,
 *   about 600 after they are found (Gremillion 2004, and Simms 1987 as consistent with it, both as cited in a review of the
 *   Eastern Agricultural Complex; secondary): some 0.17 kg an hour, about 1 day a kilo, of it grinding [GRIND_DAYS_PER_KG],
 *   so [SMALL_SEED_DAYS_PER_KG] 0.75, where it stands at its traced median over the place, [REF_SEED_STAND_KG_M2]
 *   (0.00012-0.00020 kg/m²); the beating share of it [REAP_CUT_SHARE] goes by the ground covered.
 * (Before, a kilo of grain took 0.5 days × t.plantHandling, a sixth of it cutting priced against [REF_STAND_KG_M2]: threshing
 * some 15 times the rate above and cutting a thick field some 25 times too fast.)
 */
internal const val CUT_M2_PER_HOUR = 8f
internal const val THRESH_DAYS_PER_KG = 0.05f
/**
 * Of [THRESH_DAYS_PER_KG], what is done as the crop comes in: threshing at the flail's rate (0.007 days a kilo, above). The rest,
 * the cleaning and the pounding of hulled wheats out of their husks, waits till the grain is eaten ([CROP_DEHUSK_DAYS_PER_KG]): hulled
 * wheats were stored as spikelets and dehusked a little at a time through the year (Hillman 1984 on Turkish village
 * practice, from memory, unchecked), so a crop left standing in the field need wait for the reaping alone.
 */
internal const val THRESH_AT_HARVEST_DAYS_PER_KG = 0.007f
/** Person-days a kilo of a band's own crop takes in cleaning and dehusking as it is eaten ([THRESH_AT_HARVEST_DAYS_PER_KG]). */
internal const val CROP_DEHUSK_DAYS_PER_KG = THRESH_DAYS_PER_KG - THRESH_AT_HARVEST_DAYS_PER_KG
internal const val REF_STAND_KG_M2 = 0.0023f
internal const val REF_SEED_STAND_KG_M2 = 0.00016f
internal const val REAP_CUT_SHARE = 0.17f
internal const val SMALL_SEED_DAYS_PER_KG = 0.75f
internal const val FISH_HANDLING_DAYS_PER_KG = 0.3f
/**
 * Days of a band's hands to pick a kilo of wild fruit (dry matter), at a start band's skill: berries one by one off the
 * bush. Hadza berry patches give 1,045 kcal/h (Salvadora persica) to 2,089 kcal/h (Cordia gharaf), !Kung Grewia 434 g of
 * fresh berries an hour, some 500-740 kcal/h (Blurton Jones, Hawkes & Draper 1994, J Anthropol Res 50: 217-248, citing
 * Hawkes, O'Connell & Blurton Jones). At [Nourishment.FRUIT] and a 6-hour day this gives a start band with full baskets
 * about 1,600 kcal/h and a master about 2,300: the top of the Hadza range, an approximation. (The [PLANT_HANDLING_DAYS_PER_KG]
 * that fruit took before, 0.15, was halved from 0.3 to fit the plant share of food when every food was weighed by the kg,
 * and was not looked at again when foods came to be weighed by their energy: some 6,900 kcal/h, 3-14 times the record.)
 */
internal const val BAND_FRUIT_DAYS_PER_KG = 0.45f
/** The share of a kg of mast's days that is gathering it, the rest leaching its bitter share: how a band choosing its camp counts it ([HexGroups.rootsFound]). */
internal const val MAST_GATHERED = BAND_FRUIT_DAYS_PER_KG / (BAND_FRUIT_DAYS_PER_KG + MAST_BITTER * MAST_LEACH_DAYS_PER_KG)
/**
 * Days of a band's hands to gather a kilo of shellfish meat off the shore at low tide: Meriam reef-flat collecting gives
 * 1,492 ± 173 kcal/h (Bliege Bird, Smith & Bird 2001, Behav Ecol Sociobiol 50: 9-19), at [Nourishment.FISH] and a 6-hour
 * day about 0.12 days a kilo. Collecting needs no tool, and its returns go by the collector's size, not by experience
 * (Bliege Bird & Bird 2002, Human Nature 13: 239-267), so no skill slows it.
 */
internal const val SHELLFISH_DAYS_PER_KG = 0.12f
/**
 * Gatherers walk out to the food and carry it home a load at a time, so food further off takes longer a kilo: the walk
 * there and back over the load (the marginal value theorem at its simplest). Walking speed, km/h, and a gatherer's load,
 * fresh kg: 4 km/h and a !Kung mother's 12 kg of mongongo nuts, Lee's usual loads being 10-15 kg (Blurton Jones, Hawkes &
 * Draper 1994, J Anthropol Res 50: 217-248, pp. 228-232).
 */
internal const val WALK_KM_PER_HOUR = 4f

/**
 * A day's walk, km of easy going: [WALK_KM_PER_HOUR] over a working day ([Activity.WORK_HOURS]). The one measure of what a
 * walk costs in days ([walkDays]) and of the people's distances (a day out and back, two days, four: [CONTACT_KM],
 * [HOMES_KM]), so that they stay in step. (How far a whole band moves its camp in a step, with its children and its
 * loads, is slower: its kind's [Species.dailyTravelKm], [GroupPlanner].)
 */
internal const val DAY_WALK_KM = WALK_KM_PER_HOUR * Activity.WORK_HOURS
/** How far a band's inherited seasonal places may lie from where it starts, km of going: eight days' walk ([DAY_WALK_KM]), a season's round. Before, 200 km. */
internal const val SEASON_RANGE_KM = 8.0 * DAY_WALK_KM
/**
 * A hunter's load of a kill carried to camp, kg as carried: Hadza carcasses of zebra, wildebeest and hartebeest size
 * (some 115-340 kg alive) take 7-10 carriers, smaller ones one to three (Bunn, in Breathing Life into Fossils, ch. 15):
 * some 20-35 kg each. An approximation.
 */
internal const val MEAT_LOAD_KG = 25f
/**
 * How far out a band's party reckons a kill or a carcass lies, to carry it home, km: about half a day's range of a band's
 * people (its kind's [Species.dailyTravelKm], 10 km). Before, read from that figure for each kind; only bands carry.
 */
internal const val KILL_CARRY_KM = 5f
internal const val GATHER_LOAD_KG = 12f
/**
 * Dry matter's share of a kg of each plant food as carried, by which [GATHER_LOAD_KG] holds less of the plant stocks'
 * dry kilos. Fruit: !Kung Grewia's 434 g fresh an hour at 500-740 kcal/h (Blurton Jones, Hawkes & Draper 1994) is some
 * 1.2-1.7 kcal/g fresh, against Hadza berries' 3.2 dry ([Nourishment.FRUIT]): about 0.45. Roots and seed are guesses
 * (tubers mostly water; grain about a tenth): unsourced. Small finds are reckoned as found.
 */
internal const val FRUIT_DRY = 0.45f
internal const val ROOTS_DRY = 0.3f
internal const val SEED_DRY = 0.9f
fun dryShare(t: Food) = when (t) {
    Food.FRUIT -> FRUIT_DRY; Food.ROOTS -> ROOTS_DRY; Food.SEED, Food.GRAIN -> SEED_DRY; else -> 1f
}
/** Times a party plans its week's foraging over: if others took what it planned on, it looks again at what is left. */
internal const val FORAGE_PASSES = 3
/** [FORAGE_PASSES], or as t.foragePasses sets it (a diagnostic of long steps, review in the variable-step plan). */
internal val GroupWorld.foragePasses get() = tuning.foragePasses

/** Ground a hunting party of kind [s] sweeps in a week, km² (shared over the hexes it passes): its going, by the width it senses. */
fun GroupWorld.sweptKm2(s: Species) = s.dailyTravelKm * days * 2f * s.senseKm * SEARCHING
/**
 * Ground hunting party [g] searches in a week about place [p], km² (shared over the hexes it passes): [sweptKm2], a
 * bigger party fanning out over more of it (as the square root of its numbers against its kind's usual party), a band's
 * trackers reading sign further off, and less of it seen when rain, haze or cover hide game ([sight]).
 */
fun GroupWorld.searchKm2(g: HexGroup, p: Place, weather: Weather) = sweptKm2(g.species) * (g.band?.edge(Skill.TRACK) ?: 1f) *
    sqrt(max(1, g.adults).toFloat() / g.species.groupSize) * sight(p, weather)
/** Share of a kill's weight that is eaten. */
internal const val MEAT_SHARE = 0.6f
internal const val HOME_ADVANTAGE = 1.5f
/**
 * How watchful game is for coursing hunters in fully open country (times the other odds and its watch, [preyWatch], at most 0.95 in all), and how a
 * chase goes when they come on it unseen, against [CATCH].
 */
internal const val VIGILANCE = 0.86f
internal const val SURPRISE = 1.03f
/**
 * [preyWatch]: how much better a herd watches than one of it, as the heads come on together to this power. An estimate:
 * herds detect a coming predator sooner than lone animals, while each watches less (Pulliam 1973, Elgar 1989, from
 * memory), so detection rises with the herd, but less than in proportion. At 0.3, twelve watch 2.1 times as well as one.
 * (0.25 with [STALK_UNSEEN] 0.7 left the gazelle of world 2 falling 3-4% a year; 0.35 / 0.6 boomed them past main by
 * 70% in world 1, where the cheetahs crashed to a third, and 0.45 / 0.5 all but ended the cheetahs, pv1222, px1222, pm1222.)
 */
internal const val EYES = 0.3f
/**
 * [openTo]: the share of its approach a hunter that stalks wholly ([Species.stalking] 1) makes unseen. An estimate:
 * gazelle spot most stalking cheetahs before the rush, and a cheetah seen early gives up (FitzGibbon 1989, from memory).
 * (A stalker was never seen first before: the gazelle's watch told nothing against leopards and lynx, which took a third
 * of the gazelle the beasts killed, gk1222.)
 */
internal const val STALK_UNSEEN = 0.65f

/** How open hunter [s]'s approach is to the game's eyes, 0..1: a courser's wholly, a stalker's as far as it is seen ([STALK_UNSEEN]). */
internal fun openTo(s: Species) = 1f - STALK_UNSEEN * s.stalking
/**
 * Prey switching (a search image): a hungry hunter chases game of a kind with a chance that grows with how often
 * it has come on that kind lately, m / (m + [SEARCH_HALF]), m counting meetings that fade over [SEARCH_DAYS] (to 1/e).
 * Hunters keep to the game they meet often and pass up what has grown rare, as predators with other prey do in the
 * field (the sigmoid, type III, response that lets scarce prey recover); a new hunter starts at [SEARCH_HALF] of every kind.
 * 180: the image halves at a meeting a day. (At 3, one meeting in 60 days, it never bit: the steppe's hunters met
 * 40-200 gazelle a party-day and held them in full, and even roe at 0.04 a km² at 0.73-0.96, ho1222. At 180 deer and
 * boar rose a fifth and the gazelle fell less, sh1222. People may well hunt longer for it, Olli 2026-12-22.)
 */
internal const val SEARCH_HALF = 180f
internal const val SEARCH_DAYS = 180.0
/** Body mass below which an animal can hide in thick cover, kg, and how much of a hunter's chance cover takes away. */
internal const val HIDING_KG = 70f
internal const val HIDING = 0.8f
/** How much dark or moonlit nights change a stalker's chances. */
internal const val MOON_DARK = 0.3f
/** Young up to this weight now, kg, are taken by eagles: as the young of hoofed kinds up to some 80 kg grown were at three tenths of their weight; now the first weeks' piglets and calves of the bigger kinds too, as they are light ([HexFauna.youngShare]). */
internal const val EAGLE_PREY_KG = 24f
/** Young up to this weight now, kg, foxes and the small carnivores take ([foxesOnYoung]): the newborn of roe deer, gazelle, sheep and goats and piglets, in their first weeks. */
internal const val FOX_PREY_KG = 6f
/** Strength ratio beyond which the weaker party gives way without a fight. */
internal const val FIGHT_RATIO = 1.5f

/**
 * Carrion: the most of what lies on the ground searched that a scavenger by trade finds (the rest is
 * not found in time, or others get it); and the share of carrion in a kind's diet that makes it one
 * (striped hyenas): kinds that eat less of it find less, as far as their share falls short (a wolf,
 * at 0.15, finds under a third as much).
 */
internal const val CARRION_FOUND = 0.5f
internal const val SCAVENGER_CARRION = 0.5f
/**
 * How fast a scavenger by trade that searches all of a place in a tick comes on a carcass lying there, a day: about one in
 * five days, against carrion rotting at [HexSmallLife.CARRION_ROT] (0.2 a day at 15 °C), so it gets about half of what dies
 * in its ground. An estimate: at 0.4 (cf4-769) weekly leopards took 13-16% of their need as carrion against 5-7% when each
 * week's carcasses lay fresh at its end, and lions and lynx fell 8-10%.
 */
internal const val CARRION_FIND_RATE = 0.2f


/** Months over which a group's sense of how thick each kind usually is follows the change (about a year). */
internal const val USUAL_MONTHS = 12f

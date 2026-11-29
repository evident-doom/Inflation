package inflation

/**
 * The settings a balancing run can change without rebuilding (t.NAME=value in the config file, see [Config]): one
 * instance for a run, built from the config at the edge ([config]) and handed down through the world's parts
 * (`HexLand.tuning`), so that a test can build another. The first group are multipliers on an existing parameter
 * (1 leaves it as it is); the rest are the parameters themselves.
 */
class Tuning(
    private val read: (String) -> String? = Config::tuning,
    /** The run's plain settings (not t.NAME) that change what the model does, as [Config] reads them. */
    private val setting: (Config.Key) -> String? = Config::string,
) {
    private fun f(name: String, default: Float) = read("t.$name")?.toFloat() ?: default
    private fun d(name: String, default: Double) = read("t.$name")?.toDouble() ?: default
    private fun i(name: String, default: Int) = read("t.$name")?.toInt() ?: default

    /**
     * Time to pick or dig a kilo of plant food (not grain or seed: [inflation.ecology.reapDaysPerKg]), against [inflation.ecology.PLANT_HANDLING_DAYS_PER_KG] and its kin:
     * 1, the record's in-patch rates. (It was 1.6 from 2026-11-04, fitted to bring gatherers' returns down while acorns were
     * picked as berries and the day's walk out was charged by the full load; both since fixed, 2026-11-10.)
     */
    val plantHandling = f("plantHandling", 1f)
    /** Chance a much stronger hunter kills another kind's young, against [inflation.ecology.INTRAGUILD_KILL_YOUNG]. */
    val intraguildYoung = f("intraguildYoung", 1f)
    /** People's deaths of age and ordinary illness, of children, of thirst, and from camp fouling, against their present rates. */
    val humanOther = f("humanOther", 1f)
    val humanYoung = f("humanYoung", 1f)
    val humanThirst = f("humanThirst", 1f)
    val campFouling = f("campFouling", 1f)
    /** Marsh fever among people camped by marshes, against [inflation.ecology.MARSH_FEVER]. */
    val marshFever = f("marshFever", 1f)
    /** People's births against their present rate ([inflation.ecology.HUMAN_BIRTHS]). */
    val humanBirths = f("humanBirths", 1f)
    /** The number of bands people start with, against the usual (a world started afresh; 4, 16, 64: how much more the land could carry than its people start at). */
    val peopleStart = f("peopleStart", 1f)
    /**
     * The number of cheetahs a world started afresh begins with, against the usual (the density the long runs settled at,
     * which was far below the field's: a start of few is limited by chance alone). A start-time setting only.
     */
    val cheetahStart = f("cheetahStart", 1f).also { require(it > 0f) { "t.cheetahStart is $it: a positive multiple" } }
    /** The size of the bands people start in, against the usual, the same people in fewer, larger bands (2: half as many bands, twice the size). */
    val peopleBand = f("peopleBand", 1f).also { require(it > 0f) { "t.peopleBand is $it: a band's size is a positive multiple" } }
    /**
     * The day of the year a world started afresh begins on, against the spring equinox ([START_DAY], 90, when snow still
     * lies in the mountains); 0 is the winter solstice, 30 days to a month. A save carries its own date.
     */
    val startDay = i("startDay", START_DAY).also { require(it in 0 until DAYS_PER_YEAR) { "t.startDay is $it: a day of the year, 0-359" } }
    /**
     * Days a step of the slow parts covers (the residents, small life, water life and the groups), while the weather, the
     * water and the plants keep their tick ([inflation.world.WorldConfig.daysPerStep], 6) through it: a whole number of
     * ticks that divide the 360-day year (a step may cross a month's end: month-keyed parts take the month it starts in);
     * 0 for one tick. The variable-step plan, design/2026-11-07-variable-step-plan.md in the project files.
     */
    val stepDays = i("stepDays", 0).also { require(it == 0 || (it > 0 && DAYS_PER_YEAR % it == 0)) { "t.stepDays is $it: 0, or days that divide a 360-day year" } }
    /**
     * How far a group's net shift over a step of several ticks reaches, as the ticks raised to this power: the reach of one
     * tick's shift ([inflation.ecology.SHIFT_DAYS]) times ticks^stepReach. 1, as far as that many ticks' shifts end to end (a
     * march held to one bearing); 0.5, as far as that many shifts on bearings that do not hold (a wander); 0, one tick's shift
     * for the whole step. No effect at one tick a step.
     */
    /**
     * How far a beast's party hunts past its want to lay fat on, as its gut and fat room allow (1), or not at all (0: the fat
     * it laid on came only of its last kill's overshoot, which a longer step all but loses). [inflation.ecology.ForageWeek].
     */
    /** How many times a group's party may look again at what is left in a step, still hungry ([inflation.ecology.FORAGE_PASSES], 3). */
    val foragePasses = i("foragePasses", 3).also { require(it >= 1) { "t.foragePasses is $it: 1 or more" } }
    /**
     * Days over which residents too thin to hold on at a place (under [inflation.ecology.HexFauna.EXTINCT] a km²) fade there, to
     * 1/e; 0: set to none once a step, as before (which takes more the shorter the step).
     */
    val thinFadeDays = f("thinFadeDays", 30f).also { require(it >= 0f) { "t.thinFadeDays is $it: 0 or more" } }
    /** How far a beast's party hunts past its want to lay fat on, as gut and fat room allow (1, since fataim722), or not (0). */
    val packFatAim = f("packFatAim", 1f).also { require(it in 0f..1f) { "t.packFatAim is $it: 0-1" } }
    /**
     * Days the residents and small life take at a time inside a step of several ticks (Olli chose 12 days 2026-11-12,
     * resdays760: about 20% faster at 60 days): 0, or one tick, for each tick; else a
     * whole number of ticks, the step's last span shorter where it does not divide the step. They take the first tick's
     * weather and date for the span.
     */
    val residentDays = i("residentDays", 12).also { require(it >= 0) { "t.residentDays is $it: 0 or a positive number of days" } }
    /**
     * A beast's days to eat a kilo of its kill against [inflation.ecology.EATING_RATE]'s: the days its feeding keeps it from
     * hunting, now charged past a step's end ([inflation.ecology.HexGroup.huntOwed]). 0.7 brought weekly leopards back to where
     * they were before that charge (retune736), but left cheetahs and leopards out of hunting time in a fifth of their weeks
     * (chdiag774); 0.35 cuts that to 1-2%, and over 10 years cheetahs hold (36 -> 199 at y10), leopards +13%, the rest within 2% (eat775).
     */
    val packEating = f("packEating", 0.35f).also { require(it > 0f) { "t.packEating is $it: a positive multiple" } }
    val stepReach = f("stepReach", 0.5f).also { require(it in 0f..1f) { "t.stepReach is $it: 0-1" } }
    /**
     * A world begun once farming is known: the share of people's bands that start as villages on the best farm ground
     * (houses standing, grain stored and sown, the ways of living in houses known: [inflation.ecology.startVillages]); 0, none.
     */
    val startSettled = f("startSettled", 0f).also { require(it in 0f..1f) { "t.startSettled is $it: a share of the bands, 0-1" } }
    /**
     * People a village begun by [startSettled] holds at the start, gathered from the bands nearest its site, each band its own
     * group in it ([inflation.ecology.startVillages]); 0, each village one band where it stood.
     */
    val startVillagePeople = f("startVillagePeople", 0f).also { require(it >= 0f) { "t.startVillagePeople is $it: people, 0 or more" } }
    /**
     * A world begun once herding is known: the share of people's mobile bands that start with a tame herd, those whose camps best
     * feed one ([inflation.ecology.startHerders]); 0, none. (Villages started by [startSettled] start with a herd as well.)
     */
    val startHerders = f("startHerders", 0f).also { require(it in 0f..1f) { "t.startHerders is $it: a share of the bands, 0-1" } }
    /**
     * A world begun in a later era: the ways every band knows from the start beyond the founders' own, and how well, as
     * SKILL:level,... (0-1; [inflation.ecology.Skill] names), raised to at least that level ([inflation.ecology.startKnowledge]).
     * Read as text here, checked by the ecology.
     */
    val startSkills: String? = read("t.startSkills")
    /** The tools every band knows and holds from the start, as TOOL:share,... (share of its people kitted, 0-1; [inflation.ecology.Tool] names). */
    val startTools: String? = read("t.startTools")
    /**
     * The share of the grain that villages started by [startSettled] keep and sow that is of ears that hold their grain
     * (domestic): 1 fully domesticated, lower for the cultivation of wild cereals before domestication.
     */
    val startDomestic = f("startDomestic", 1f).also { require(it in 0f..1f) { "t.startDomestic is $it: a share, 0-1" } }
    /**
     * The share of people's founding bands that start with the planning kind's mind ([inflation.ecology.Mind.PLANS]): they
     * choose from the week's menu of activities, and their camp and days follow from what they hold; 0, none.
     */
    val planners = f("planners", 0f).also { require(it in 0f..1f) { "t.planners is $it: a share of the bands, 0-1" } }
    /**
     * How far bands share their days out by the returns they have seen ([inflation.ecology.cropAgainstForage]): what a day of
     * their own crop brought them against a day's foraging in their leanest month; 0, not at all (the ways' dials alone), 1 wholly.
     */
    val learnDays = f("learnDays", 0f).also { require(it in 0f..1f) { "t.learnDays is $it: 0-1" } }
    /** Diagnostic: the planning kind's slots over its own, for the slot-by-slot A/B (as text; [inflation.ecology.Mind] reads and checks it). */
    val plannerSlots: String? = read("t.plannerSlots")
    /** Diagnostic: the nets' bands' slots over their own, as [plannerSlots] (as text; [inflation.ecology.Mind] reads and checks it). */
    val foragerSlots: String? = read("t.foragerSlots")
    /** Scouting parties ([inflation.ecology.tendParties]): bands with food to spare send some of their people out to scout and come back; off unless set (under test). */
    val parties = read("t.parties")?.toBooleanStrict() ?: false
    /** Worn ground ([inflation.ecology.WornGround]): what bands take near where they live makes the next kilo and load of wood dearer; off unless set (under test). */
    val wornGround = read("t.wornGround")?.toBooleanStrict() ?: false
    /**
     * Bands hold their home hex ([inflation.ecology.staysHome]): a band chooses no place, it camps on its hex's low ground; a
     * band tied to no spot shifts its camp within the hex when the ground would foul; it meets its neighbours, and its
     * dealings with them wear the ways; a raid is fought at the target's home without the band walking there; a band that
     * splits off takes a free hex beside its parent's; a world starts with one band to a hex, the best country first
     * (docs/design/band-movement-removal.md). Off unless set (under test).
     */
    val bandsStay = read("t.bandsStay")?.toBooleanStrict() ?: true
    /**
     * With [bandsStay]: weeks over which a band's spread over its ground ([inflation.ecology.flowSpreads]) closes on where
     * food a head now draws it, the time constant of the flow (docs/design/band-flow.md): about the weeks foragers kept a
     * camp, some 4 near the middle of 5 to 60 moves a year (Kelly 1995, from memory). To become a ways dial.
     */
    val bandFlowWeeks = f("bandFlowWeeks", 4f).also { require(it > 0f) { "t.bandFlowWeeks is $it: it must be above 0" } }
    /**
     * With [bandsStay]: how many times a year two bands in hexes side by side meet ([inflation.ecology.neighboursMeet]: friends
     * and kin, news of the country, gifts, words, customs), half as often for each hex further apart, out to five. Weekly
     * between neighbours, a week of the model's calendar (6 days: 60 a year; Olli, 8 Nov 2026).
     */
    val neighbourMeetings = f("neighbourMeetings", 60f).also { require(it >= 0f) { "t.neighbourMeetings is $it: 0 or more" } }
    /**
     * For test: the strategy every pack holding its ground settles its contacts by ([inflation.ecology.engage]),
     * its stance on each part of its ground, as `lair:DEFEND,core:GIVE_WAY_TO_STRONGER,fringe:YIELD,outside:YIELD` (stances
     * DEFEND, GIVE_WAY_TO_STRONGER, YIELD, AMBUSH, HIDE_AND_SCOUT, ATTACK; a part left out keeps GIVE_WAY_TO_STRONGER). Unset:
     * the animals' rule everywhere, as at any meeting.
     */
    val packStrategy: String? = read("t.packStrategy")
    /**
     * For test: the strategy every band that holds its home hex settles its meetings by, as [packStrategy]
     * (its lair its camp's hex, its core the hexes about). Two bands that are friends both ways greet whatever their
     * strategies, but at a raid. Unset: the people's own rules, as at any meeting.
     */
    val bandStrategy: String? = read("t.bandStrategy")
    /** The food cost of keeping warm, against [inflation.ecology.COLD_COST]. */
    val coldCost = f("coldCost", 1f)

    // Plants.
    /** Nourishment of dry or dormant forage against fresh growth (dry grass is about 45-55% digestible against 65-75% for young growth, from memory). */
    val dryValue = f("dryValue", 0.65f)
    /**
     * Nourishment of cured grass leached to straw where it stands ([inflation.world.HexPlants.hayFresh] 0), against fresh
     * growth: weathering takes its energy as well as its protein. Zebu cattle on Sahelian pasture ate a diet of about 7.8-8.6 MJ
     * ME/kg OM early in the dry season and under 7.1 at its end, eating a fifth less of it (Schlecht, Sangaré & Becker 1999,
     * J Agric Sci 133:69): the cured forage worth some 0.83-0.91 of itself after a dry season, by when [hayWeathering] has
     * left about half of it fresh; so straw at about 0.44-0.54 (cattle pick the best of it, so the stand is worse than
     * what they ate).
     */
    val strawValue = f("strawValue", 0.5f).also { require(it <= dryValue) { "t.strawValue is $it: no more than t.dryValue ($dryValue)" } }
    /** Experiment knobs: the warmth at which plants start to grow, °C, and the span over which they reach full growth, °C. */
    val growFromC = f("growFrom", 2f)
    val growSpanC = f("growSpan", 13f)
    /**
     * How fast cured grass weathers where it stands, a year: the share of the standing dead that falls
     * into the litter (about 0.12-0.2 a month for grasses in the CENTURY model's fall rate, from memory),
     * and the rate at which what stands loses its protein toward straw's (crude protein of cured grass
     * falling from about 6% to 3% over a dry season of four to five months, from memory). 0: no weathering.
     */
    val hayWeathering = f("hayWeathering", 1.8f)
    /**
     * How much faster the dead herbs fall and rot under the trees' crowns, as times [hayWeathering] per share of crowns
     * ([inflation.world.HexPlants.canopy]): the woodland floor's forbs and sedges do not stand as hay but die back into the
     * litter, the trees' fallen leaves over them. Bobek et al. 1972 (Acta Theriol 17:187, deciduous Niepołomice Forest):
     * in winter "leaves, grasses and herbs ... are lacking", herbs 0.2 g dry/m² in early spring against 17-35 in summer.
     * 0: as the open sward. At 4 (litterab1128) closed forest's edible herbs fell to 4-8 g/m² in Jan-Jun from 20, its
     * plant-eaters to 1.4 t/km² from 2.6 (Bialowieza's species peaks add to ~1.9 t), people a third fewer and hungrier.
     */
    val shadeLitter = f("shadeLitter", 4f)
    /**
     * Share of the herbs a place loses a step for each unit of trampling over it (see
     * [inflation.world.HexPlants.trample]). (Shrubs and trees lose only their seedlings, see [inflation.world.HexPlants.tread].)
     */
    val trampleHerb = f("trampleHerb", 0.005f)
    /** How fast the leaves of the shoots fall in the cold, a year: about two-thirds gone over a four-month winter, the twigs and buds left (0: they last as twigs do). */
    val leafFall = f("leafFall", 4f)
    /** The floor of the share of each place's plants something can eat ([inflation.world.HexLand.palatable]). */
    val palatableFloor = f("palatableFloor", 0.5f)
    /** Fires started per km² per year in hot, dry, fuel-rich ground. */
    val ignitionsPerKm2Year = f("ignitions", 0.01f)

    // Plant-eaters and the hunters that live as residents.
    /**
     * Residents: how many times their usual numbers can each hold a breeding range. At 1.5 roe deer levelled off at
     * about 20-25 a km² of their forest, the high end of what is seen, but the plant-eaters were held by this rather than by
     * food and the hunters. At 3, with the crowd sickness on the hungry only and the bears holding ground, food binds them
     * by year 35-45 without a crash, most in the field's range (bearlong1126, limitslong1126); at 4-5 aurochs and bears ran
     * on and the others fell (spaceab1126). 100: off in effect, so food and the hunters hold them (nosick1128: with this
     * and [crowdSickness] off nothing ran away, hunger took the crowd deaths one for one; Olli 2026-11-28).
     */
    val breedSpacing = f("breedSpacing", 100f)
    /** Hunters, resident and in packs: [breedSpacing] for them (plant-eaters keep [breedSpacing]). 100, off, since huntab1128: freeing them changed little; rivals and want of ground hold them. */
    val hunterBreedSpacing = f("hunterBreedSpacing", 100f)
    /**
     * Residents: how far a plant-eater's usual numbers at a place follow its food there against its food over the country
     * it lives in ([inflation.ecology.HexFauna.foodScale]), as a power: 0 the same everywhere (Damuth's rule by its size alone), 1 in proportion.
     */
    val usualByFood = f("usualByFood", 1f)
    /**
     * Residents: the plant food a place grows a year, kg/m² ([inflation.ecology.HexFauna.madeFor]), at which a plant-eater
     * has its usual numbers (Damuth's rule by its size): one yardstick for every kind, so poor country holds fewer of
     * every kind ([inflation.ecology.HexFauna.foodScale], as far as [usualByFood]). 0: against the food over the kind's
     * own country instead, so a dry-country kind averages Damuth's numbers however little grows there.
     */
    val usualMade = f("usualMade", 0f)
    /**
     * Residents: the share of a year's growth of grass and browse eaten at which plant-eaters have picked off half the
     * leafy part of a place's forage ([inflation.ecology.foragedQuality]): the more of them feed there, the poorer what each
     * finds. 0: the forage is as good however many eat it.
     */
    val leafTake = f("leafTake", 0f)
    /**
     * Resident plant-eaters: the share of their sickness of crowding ([inflation.ecology.Hazards.crowdBackstop],
     * [inflation.ecology.Hazards.crowdDisease]) the well fed still take; the underfed take as much more as before
     * ([inflation.ecology.HexFauna.MALNOURISHED] times how short they are). 1: as before; toward 0, crowding kills through
     * hunger, so food (and the hunters) rather than a density set by size hold the numbers.
     */
    // (0: the crowd sickness takes only plant-eaters short of food below their hunger line, as far as they are thin
    // ([inflation.ecology.Hazards.hungerLine]): lineab1126, bearlong1126.)
    val crowdWellFed = f("crowdWellFed", 0f)
    /**
     * Resident plant-eaters: their sickness of crowding past [inflation.ecology.HexFauna.CROWDED] times their usual numbers
     * ([inflation.ecology.Hazards.crowdBackstop]) as a share of its rate. 1: as before; 0: none, so only food, the hunters,
     * the weather and the plagues hold them (the default since nosick1128, see [breedSpacing]).
     */
    val crowdSickness = f("crowdSickness", 0f)
    /** Resident hunters: [crowdSickness] for them (plant-eaters keep [crowdSickness]). 1: as before; 0 since huntab1128 (null: rivals hold them). */
    val hunterCrowdSickness = f("hunterCrowdSickness", 0f)
    /**
     * Resident hunters: their own kind's killing over ground past their usual numbers ([inflation.ecology.strife]) as a
     * share of its rate. 1: as before; 0: none, so their food and their rivals of other kinds hold them.
     */
    val hunterStrife = f("hunterStrife", 1f)
    /**
     * Resident hunters: the ground their prey holds for them ([inflation.ecology.HexFauna.usualAt]) as so many single
     * species' worth. The support per kg of prey is a single species' (wolves, Fuller 1989; lions, Hayward et al. 2007),
     * but each hunter here stands for a whole family (Olli 2026-11-26/28): "lion" lions and tigers, "wolf" wolves and
     * dholes, "lynx" lynx, caracal and jungle cat. 1: one species.
     */
    val hunterFamily = f("hunterFamily", 1f)
    /** Eagles: the room for those that nest in trees or on the ground, 0..1 a place ([inflation.ecology.HexSmallLife.eagleRoom]); 0: the golden eagles of the crags alone. */
    val eagleNests = f("eagleNests", 1f)
    /**
     * Resident hunters: the big scavengers' kg a km² about a kill (each by its share of carrion in its diet and its weight
     * against the hunter's, [inflation.ecology.scavengedShare]) at which they take half their most of it. At 2 the boar of
     * any wood (some 9 a km², a twentieth carrion) took near half of every leopard's and lion's kill; leopards lose some
     * 5-10% of theirs, cheetahs 10-14% to hyenas and lions (from memory).
     */
    val bigScavengedHalf = f("bigScavengedHalf", 100f)
    /**
     * Packs: extra yearly deaths among those without ground of their own (fights, injuries and hunger on others' ground).
     * Was 0.4. Leopards in southern Africa's protected areas (Swanepoel et al. 2014, Oryx): subadults, the dispersing age,
     * lived 0.86 of a year, adults 0.88; so the dispersers' extra is at most some 0.1.
     */
    val homelessDeaths = f("homelessDeaths", 0.1f)
    /**
     * Residents: eggs in a nest on the ground taken a year, as a share of them, for each kg/km² of nest robbers
     * ([inflation.ecology.hatching], each robbing kind by its small-prey share; the small life's foxes all of theirs). Was
     * NEST_ROB_RATE: set so that some three nests in four are lost over an ostrich's 42 days where jackals, hyenas and foxes
     * stand at their field numbers (some 10 kg/km² so weighed: jackals 10 kg/km² at half, hyenas 2 at a quarter, foxes 5).
     * Most ostrich nests are robbed before they hatch, by Egyptian vultures, hyenas and jackals (Bertram 1992, The Ostrich
     * Communal Nesting System; from memory, not checked); the vultures, ravens and monitor lizards are not counted here.
     */
    val nestRobRate = f("nestRobRate", 1.2f)
    /**
     * Residents: where the plant-eaters at a place ask more grass or browse than there is, how far the kinds that crop thin
     * pickings best (small and wide-ranging ones, [inflation.ecology.Species.cropHalfKgM2]) get more of what they asked,
     * as a power of their edge on a 100 kg kind's. 0: each gets the same share of what it asked.
     */
    val swardEdge = f("swardEdge", 1f)
    /**
     * Residents: the forage quality (against fresh green growth, 1) at which a plant-eater's gut just holds its need
     * ([inflation.ecology.forage]); on better it fills its need and lays on fat, on worse it goes short. At 0.8 only the
     * leafiest weeks fill it, and plant-eaters stood about 0.75 fed the year round at any numbers (2026-11-25).
     */
    val gutQRef = f("gutQRef", 0.8f)
    /** Residents: the feeding time a runner of the open plains loses in full cover, watching for stalkers ([inflation.ecology.inSight]); an estimate. */
    val coverWatch = f("coverWatch", 0.8f)
    /**
     * Residents: how each plant-eater reckons its danger at a place ([inflation.ecology.huntedOdds]). 0: by its weight
     * alone, as the hunters there take game of its size; 1: as they catch its own kind there ([inflation.ecology.catchable]:
     * its shelter (crags, thickets, trees, water), its speed against theirs, how far it sees them coming), so that each
     * kind knows which ground keeps it safe, and leaves the ground where its kind is killed (Olli 2026-11-28).
     */
    val ownDanger = f("ownDanger", 0f)
    /**
     * Residents: the share of its feeding time a plant-eater gives to watching, per its yearly odds of being killed there
     * as it has known them lately ([inflation.ecology.watching]), at most [inflation.ecology.WATCH_MOST]. Elk spent about
     * twice the time on watch where wolves came back (some 10% to 20-25% of feeding time, Laundré et al. 2001, from memory),
     * where wolves took perhaps a tenth of them a year: about 1. 0: none.
     */
    val watchCost = f("watchCost", 0f)
    /**
     * Residents: how far a plant-eater weighs places by its inborn liking for their ground ([inflation.ecology.suits]: the
     * crags for a wild goat, cover for roe, open ground for aurochs and the runners of the plains), as a power of it on
     * what it would grow by there. Animals know which ground is best for them without first being killed on the rest
     * (Olli 2026-11-28); the liking was read only where they were first set down, and through the breeding-range cap.
     * 0: none. At 0.5 (likeab1128) goat, gazelle, onager and mouflon left the temperate forest for their own ground, roe
     * doubled there, and plant-eaters fell to 0.55-0.68 of their weight in the forest; elk and aurochs about halved.
     */
    val groundLiking = f("groundLiking", 0.2f)
    /**
     * Residents: the share of a place a plant-eater that hides in thickets lives on, as so many times the share its shelter
     * covers ([inflation.ecology.HexFauna.hidingShare]): 1 the covered ground alone, more as it feeds out into the open
     * round it (an estimate); 0 all of every place.
     */
    val coverReach = f("coverReach", 1f)
    /**
     * Residents: the share of a place a plant-eater of the open (one that outruns its stalkers and shuns cover) lives on, as so
     * many times its open share, 1 - cover ([inflation.ecology.HexFauna.hidingShare]); 0 all of every place (as before).
     */
    val openReach = f("openReach", 0f)
    /**
     * Residents: 1 shares each place's food out patch by patch, the glade's open ground, the wood's floor, the floodplain's wet
     * floor and the high browse in the crowns ([inflation.ecology.splitPatches]), each kind feeding in each by its liking for
     * the ground and its food there, its liking for each ground taken to this power (above 1, each keeps the more to its own
     * ground); 0 shares it as one (as before).
     */
    val patches = f("patches", 0f)
    /**
     * Residents: how far hunger takes the defence off game the hunters test ([inflation.ecology.condition]): at fed f, game
     * keeps 1 - weakCatch x (1 - f) of its kind's defence, so the hunters take most where hunger would have; 0, none.
     */
    val weakCatch = f("weakCatch", 1f)
    /**
     * Residents: weeks between their moves (up and down the slopes, and spilling to the hexes about): the plant-eaters
     * flow a step each move, the hunters shift and spill what that many weeks' would ([inflation.ecology.HexFauna.spill]).
     * Three: moving every week (in up to nine passes) cost a quarter of the week's time. Against that, moving every three
     * weeks in one step costs a seventh as much; the residents follow the seasons up and down the slopes about half as far
     * (red deer 32 m against 58 m), and after three years elk, red and roe deer are 5-15% more and wild boar 2-5% fewer.
     */
    val residentMoveWeeks = i("residentMoveWeeks", 3).also { require(it >= 1) { "t.residentMoveWeeks is $it: residents move at most every week" } }
    /**
     * Residents: the share of its usual numbers below which a kind's animals at a place are too thin to keep apart; they
     * gather into the neighbouring place where most of their thinly spread kind are ([inflation.ecology.HexFauna.gatherThin]).
     * 0: none. For the step's cost: fewer places hold each kind.
     */
    val residentFloor = f("residentFloor", 0.01f)
    /**
     * Rooting residents: the ground an animal of 90 kg searches for roots and bulbs in a day, m² ([inflation.ecology.rootingMost]):
     * an estimate from the ground wild boar turn over (8-11% of an oak forest's floor a year at a few boar a km²).
     */
    val rootingM2PerDay = f("rootingM2PerDay", 100f).also { require(it > 0f) { "t.rootingM2PerDay is $it: it must be above 0" } }
    /**
     * Wolves and lions settled with roaming packs (docs/design/roaming-packs.md, [inflation.ecology.Catalogue.roamingResidents]):
     * their settled's usual numbers, in packs of their usual size a hex; the times those numbers past which they fight their own
     * kind ([inflation.Tuning.hunterStrifeCrowd] for other resident hunters); and the share of their young growing up that
     * leave wherever they are born ([inflation.ecology.HexFauna.leaveShare]). For calibrating them against packs.
     */
    val roamerUsual = f("roamerUsual", 1f)
    val roamerStrifeCrowd = f("roamerStrifeCrowd", 2f)
    val roamerLeaveBase = f("roamerLeaveBase", 0.5f)
    /**
     * Resident hunters (but wolves and lions, [roamerStrifeCrowd]): the times their usual numbers ([inflation.ecology.HexFauna.usualAt],
     * what one species' prey support holds) their territories hold, past which they fight their own kind and kill its young
     * ([inflation.ecology.strife]): the ceiling rivals set on them. Was STRIFE_CROWD.
     */
    val hunterStrifeCrowd = f("hunterStrifeCrowd", 2f)
    /**
     * The times its usual numbers past which a plant-eating kind that holds ground ([inflation.ecology.Species.holdsGround]:
     * the brown bear) fights its own kind and kills its young, as the resident hunters do past [inflation.Tuning.hunterStrifeCrowd];
     * 0, none. At 2 the bears stand at some 0.4 of their numbers before and the plant-eaters they held down rise (bearab1126).
     */
    val holderStrifeCrowd = f("holderStrifeCrowd", 2f)
    /**
     * Protein in cured grass and in straw, against fresh growth (see [inflation.ecology.HexFauna.PROTEIN_NEED]): cured grass
     * and straw keep some of their energy but lose most of their protein (about 4% crude protein against 16% green, though grazers
     * pick the best of it and get about 6%; 3% of straw); and the young's deaths a year from want of protein, at none.
     */
    val proteinDryGrass = f("proteinDryGrass", 0.375f)
    val proteinStraw = f("proteinStraw", 0.2f)
    val youngProteinDeaths = f("youngProteinDeaths", 0.25f)
    /** Rodents' deaths a year from all causes but predators, cold, snow and hunger. */
    val rodentDeath = f("rodentDeath", 1.2f)

    // Groups' choices of where to go.
    /** How strongly a group follows its sense of better country, per reach moved along it. */
    val bearingPull = f("bearingPull", 0.5f)
    /** Country an animal knows around it, km; how fast the draw of a place fades with distance, km (see [inflation.ecology.HexBearings]). */
    val nearKm = d("nearKm", 60.0)
    val fadeKm = d("fadeKm", 50.0)
    /**
     * Packs tied to their dens: months from the births a pack with young hunts near its den; how near, km. Not
     * measured: wolves and hyenas keep to dens for two to three months, lions to their cubs' lairs about as long.
     */
    val denMonths = i("denMonths", 3)
    val denKm = f("denKm", 15f)

    // The hurricane test (see [inflation.ecology.HexHurricane]); off by default.
    /** How many storms roam the land (0 = none). */
    val hurricanes = i("hurricane", 0)
    /** How far a storm goes a week, hexes (a part of a hex is carried over). */
    val hurricaneSpeed = f("hurricaneSpeed", 1f)
    /** How many hexes around a storm's own it strikes. */
    val hurricaneRadius = i("hurricaneRadius", 0)
    /** 1: a group struck dies; 0: the storm kills no one (to see where groups stand without them dying). */
    val hurricaneKills = i("hurricaneKills", 1)
    /** 1: groups are told which hexes the storms will strike; 0: they are not (the storms kill as before). */
    val hurricaneSeen = i("hurricaneSeen", 1)
    /** How many weeks ahead the storms' paths are worked out and told. */
    val hurricaneWarn = i("hurricaneWarn", 6)

    // The recruiter test (see [inflation.ecology.HexGroups.recruit]); off by default; meant to be used with the hurricanes.
    /** How many recruiters roam the land (0 = none). */
    val recruiters = i("recruiters", 0)
    /** How far a recruiter goes a week, hexes (0: it stays where it was set down). */
    val recruiterSpeed = f("recruiterSpeed", 0f)
    /** The share of its grown people a band gains at a recruiter, at least two, once a year. */
    val recruiterShare = f("recruiterShare", 0.15f)
    /** Days of its need the band's food stores are filled up to at a recruiter (0: not filled). */
    val recruiterFood = f("recruiterFood", 0f)
    /** How strongly a recruiter draws a band that may take recruits, in the appointment's pull (1 = as full as an appointment's). */
    val recruiterPull = f("recruiterPull", 2f)
    /** 1: bands feel the draw of the recruiters; 0: they do not (the recruiters give as before). */
    val recruiterSeen = i("recruiterSeen", 1)

    // Bands' rites (see [rounds]).
    /** A band takes up no rite at a site within this of where it is, km (half a range across): a rite is somewhere it goes. */
    val roundArrivedKm = d("roundArrived", 50.0)
    /**
     * How strongly the place a band remembers doing best at this time of year draws it: per unit of
     * progress toward it (1 by default).
     */
    val seasonPull = f("seasonPull", 1f)
    /**
     * The widest hold on its rites a founding band can have, by lineage, as its traditions are: a custom it keeps
     * and passes on (it does not draw the band's moves). Not measured: wide on purpose.
     */
    val riteFounderMax = f("riteMax", 3f)

    // Bands' goods.
    /** A tool of poor stone: how much worse it serves (its edge against one of good stone), and how much faster it wears. Not measured. */
    val poorStoneEdge = f("poorStoneEdge", 0.75f)
    val poorStoneWear = f("poorStoneWear", 1f)
    /**
     * A tool made by unskilled hands ([inflation.ecology.Band.makeQuality] 0, against 1 at a start band's skill): how much
     * worse it serves, and how much faster it wears. A beginner (the skill's floor, 0.3 of a master) makes at about half a
     * start band's quality. Not measured.
     */
    val poorMakeEdge = f("poorMakeEdge", 0.7f)
    val poorMakeWear = f("poorMakeWear", 1f)
    /**
     * How much slower people work wholly without sodium ([inflation.ecology.SODIUM_A_PERSON_DAY], [inflation.ecology.saltPace]).
     * Not measured: salt hunger among farmers and plant gatherers is well known, its toll here a guess.
     */
    val saltLack = f("saltLack", 0.15f)
    /**
     * Sodium in a litre of sweat, kg ([inflation.ecology.BodyHeat.sweatLitres]): 0.46 g, 20 mmol/L. Outdoor workers used to
     * the heat on a Western diet sweat 45 mmol/L, 64 before the summer (Bates and Miller 2008, J Occup Med Toxicol 3:4);
     * acclimatisation and a low-salt diet lower it further, how far for people who never had salt is not measured: 20 is a
     * guess between. Peoples of hot countries ate some 2-6 g of salt a day (Ladell 1957; Orr and Gilks 1931, as cited in
     * Institute of Medicine 1993, Nutritional Needs in Hot Environments, ch. 17), 0.8-2.4 g of sodium; at 20 mmol/L a day's
     * work and rest at a mean of 28 °C sheds about 0.9 g. 0 is the old rule (the bare 23 mg a day).
     */
    val sweatSodium = f("sweatSodium", 0.46e-3f)
    /**
     * How many fewer young plant-eaters, wild and kept, bear wholly without sodium ([inflation.ecology.saltBreeding]). Not
     * measured: sodium-short livestock grow and breed worse and chew bones and soil; its toll here a guess. 0 is the old rule.
     */
    val grazerSaltLack = f("grazerSaltLack", 0.3f)
    /**
     * Famine by age (design "Famine deaths by age", 2026-11-13): a band carries one body state, the days of protein its
     * people have burnt ([inflation.ecology.HexGroup.spent]); each age reads it times its share of the burden (how food is
     * shared: the young fed first, elders yielding) over its reserve against a grown one's (how long its body holds out).
     * The record (Mokyr and O Grada on Ireland; reviews of famine and age): death rates highest under five and among the
     * old, most famine deaths illness rather than starvation itself. No source gives these numbers: all four are stand-ins,
     * to be fitted. The prime grown bear the rest, so the band's burden is conserved ([inflation.ecology.ageTilts]).
     */
    val youngShare = f("youngShare", 0.8f)
    val elderShare = f("elderShare", 1.5f)
    val youngReserve = f("youngReserve", 0.6f)
    val elderReserve = f("elderReserve", 0.8f)
    /**
     * How much deadlier illness is to the starving: its odds times 1 + this x the share of their starve days burnt, over
     * the step ([inflation.ecology.famineIllness]). In Ireland 1845-50 fever and dysentery killed some 50-60% of the famine's
     * dead and starvation itself 3-9% (Mokyr and O Grada, Table 5). A stand-in, to be fitted to that.
     */
    val famineIllness = f("famineIllness", 2f)
    /**
     * How far inland the sea's spray keeps plant forage in sodium, km: it falls off as e^(-km / this)
     * ([inflation.ecology.forageSodium]). A guess fitted to ungulates' salt licks lying mostly beyond 500 km of the coast
     * (Maro and Dudley 2022). No place on a 1000 x 2000 km test world is then short; about 9% on an 8000 x 2000 one.
     */
    val marineKm = f("marineKm", 300f)
    /**
     * Rain a year beyond which it leaches sodium from soil and forage, mm: at twice it half is left
     * ([inflation.ecology.leached]). A guess: dry and Mediterranean country keeps its salts, wet uplands and rainforest lose
     * them. 0 leaches none (the old rule).
     */
    val leachMm = f("leachMm", 1000f)
    /**
     * How far bands foresee the work they will lose for the salt they will lack, once the salt they hold runs out
     * ([inflation.ecology.foreseenSaltPace]): in their year ahead, and so in what training judges them by. 1 in full, 0 not
     * at all (the old rule).
     */
    val saltForeseen = f("saltForeseen", 1f)
    /**
     * Salt by its season and its making (1; 0 the old rule): a pan's crust is scraped only in a month that dries more than it
     * rains, and sea salt is made in such a month at [inflation.ecology.SEA_SALT_A_DAY], not picked up all year at the pan's rate.
     */
    val saltSeasons = f("saltSeasons", 1f)
    /**
     * Goods given at meetings make favours by the days they spared the taker (1; 0 the old rule: only food does), as
     * [inflation.ecology.gaveGoods] reckons them.
     */
    val goodsFavours = f("goodsFavours", 1f)
    /** Bands short of good stone, salt or ochre go to ask a band they know holds more than it needs (1; 0 none: they wait for meetings), as [inflation.ecology.askForGoods] has it. */
    val askForGoods = f("askForGoods", 1f)
    /**
     * Years of need of good stone, salt and ochre a band takes in beyond its own keep, to give on to bands further from the
     * source (1; 0 the old rule: only its own keep), as [inflation.ecology.lackGoods] reckons it.
     */
    val passOnYears = f("passOnYears", 1f)
    /** Obsidian is got where it crops out and knapped before flint (1; 0 none is got, the old rule), as [inflation.ecology.gatherMaterials] has it. */
    val obsidian = f("obsidian", 1f)
    /** A band that owes favours to a band lacking goods gives it no less than it owes, of what it can spare (1; 0 the old rule: favours returned in food only), as [inflation.ecology.goodsRepaid] has it. */
    val callInFavours = f("callInFavours", 1f)
    /** The favours a gift earns are logarithmic in its worth, small gifts adding little (1; 0 the old rule: its weeks of need), as [inflation.ecology.favoursOfGift] has it. */
    val logFavours = f("logFavours", 1f)
    /** Ornaments are made of finer kinds by skilled hands, worth their days, and count by worth in standing and gifts (1; 0 the old rule: all alike), as [inflation.ecology.makeOrnaments] has it. */
    val craftWorth = f("craftWorth", 1f)
    /** Finery: the fine ornaments need a master's hands, are made for worth beyond the plain ones of leisure only, and wear out (1; 0 made up to a count, as by any hands skilled enough), as [inflation.ecology.fineryLeft] has it. */
    val finery = f("finery", 1f)
    /**
     * Art as goods of perceived worth: fine crafts of wood, hide, fibre and bone from leisure, a piece worth more to a taker the
     * stranger its style, and debts paid in ornaments (1; 0 none of it), as [inflation.ecology.perceivedWorth] has it.
     */
    val art = f("art", 1f)
    /** A band short of days for its houses and hall calls on the bands near it that owe it, to build for it, fed at its feast (1; 0 none), as [inflation.ecology.callInLabour] has it. */
    val labourFavours = f("labourFavours", 1f)
    /** Ceremonial work of leisure and lent days: a monument at holy home ground, else the houses adorned (1; 0 none), as [inflation.ecology.ceremonialWork] has it. */
    val ceremony = f("ceremony", 1f)
    /** How much less salted meat and fish spoil. */
    val saltKeep = f("saltKeep", 0.7f)

    // The run's switches: plain keys, not tuning (t.NAME), that change what the model does.
    /** Bands keep rites, sites through the year, as customs ([inflation.ecology.riteWeek]); rounds=false leaves them out. */
    val rounds = setting(Config.Key.ROUNDS)?.toBooleanStrict() ?: true
    /** People live in the world; people=false leaves them out, for comparison runs. */
    val people = setting(Config.Key.PEOPLE)?.toBooleanStrict() ?: true
    /**
     * A long climate shock ([inflation.world.Weather.shock]): climateShock=startYear,years,degrees,rainShare (for example
     * 20,1200,-4,0.7 for something like the Younger Dryas); null when unset.
     */
    val climateShock: List<Double>? = setting(Config.Key.CLIMATE_SHOCK)?.split(",")?.map { it.trim().toDouble() }
    /** Each year's chance of an extra severe winter or drought year (weather.stressYears), so training worlds meet hard years often; 0 when unset. */
    val weatherStressYears = (setting(Config.Key.WEATHER_STRESS_YEARS)?.toFloat() ?: 0f).toDouble()

    companion object {
        /** The run's settings, as the config file gives them. */
        val config by lazy { Tuning() }

        /** The settings that differ from the defaults, for the check's header. */
        fun changed(): String = Config.set("t.")
    }
}

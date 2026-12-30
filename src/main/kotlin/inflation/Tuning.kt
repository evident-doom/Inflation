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
     * Kinds taken out of a world carried on from a save (or a fresh one) before it runs, by name, comma-separated (e.g.
     * wolf,lion; people for the bands): every head of them, resident or in a group, gone at the start, for an ablation
     * study of what each kind does to the rest. Empty: none.
     */
    /**
     * The share of each plant food's stock the residents can get at, for ablating or severely limiting a food source:
     * name=share pairs, comma separated, the names grass, browse, fruit, mast and roots, shares 0 to 1 (mast=0 ablates the
     * mast, roots=0.1 leaves a tenth of the roots to be dug). Unnamed foods are whole, as the model was.
     */
    val foodAccess: Map<PlantFood, Float> = (read("t.foodAccess")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        ?.associate { e -> val kv = e.split('='); require(kv.size == 2) { "t.foodAccess: '$e' is not name=share" }
            val food = PlantFood.entries.firstOrNull { it.name.equals(kv[0].trim(), ignoreCase = true) } ?: error("t.foodAccess: no food '${kv[0]}'; the foods are ${PlantFood.entries.map { it.name.lowercase() }}")
            food to kv[1].trim().toFloat() } ?: emptyMap()).also { m ->
        require(m.values.all { it in 0f..1f }) { "t.foodAccess: shares must be between 0 and 1" } }
    val absentKinds: Set<String> = read("t.absentKinds")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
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
    /** How many times a group's party may look again at what is left in a step, still hungry ([inflation.ecology.FORAGE_PASSES], 3). */
    val foragePasses = i("foragePasses", 3).also { require(it >= 1) { "t.foragePasses is $it: 1 or more" } }
    /**
     * Days over which residents too thin to hold on at a place (under [inflation.ecology.HexFauna.EXTINCT] a km²) fade there, to
     * 1/e; 0: set to none once a step, as before (which takes more the shorter the step).
     */
    val thinFadeDays = f("thinFadeDays", 30f).also { require(it >= 0f) { "t.thinFadeDays is $it: 0 or more" } }
    /**
     * Days the residents and small life take at a time inside a step of several ticks (Olli chose 12 days 2026-11-12,
     * resdays760: about 20% faster at 60 days): 0, or one tick, for each tick; else a
     * whole number of ticks, the step's last span shorter where it does not divide the step. They take the first tick's
     * weather and date for the span.
     */
    val residentDays = i("residentDays", 12).also { require(it >= 0) { "t.residentDays is $it: 0 or a positive number of days" } }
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
    val planners = f("planners", 1f).also { require(it in 0f..1f) { "t.planners is $it: a share of the bands, 0-1" } }
    /** Diagnostic: the planning kind's slots over its own, for the slot-by-slot A/B (as text; [inflation.ecology.Mind] reads and checks it). */
    val plannerSlots: String? = read("t.plannerSlots")
    /** Diagnostic: the nets' bands' slots over their own, as [plannerSlots] (as text; [inflation.ecology.Mind] reads and checks it). */
    val foragerSlots: String? = read("t.foragerSlots")
    /**
     * Weeks over which a band's spread over its ground ([inflation.ecology.flowSpreads]) closes on where
     * food a head now draws it, the time constant of the flow (docs/design/band-flow.md): about the weeks foragers kept a
     * camp, some 4 near the middle of 5 to 60 moves a year (Kelly 1995, from memory). To become a ways dial.
     */
    val bandFlowWeeks = f("bandFlowWeeks", 4f).also { require(it > 0f) { "t.bandFlowWeeks is $it: it must be above 0" } }
    /**
     * How many times a year two bands in hexes side by side meet ([inflation.ecology.neighboursMeet]: friends
     * and kin, news of the country, gifts, words, customs), half as often for each hex further apart, out to five. Weekly
     * between neighbours, a week of the model's calendar (6 days: 60 a year; Olli, 8 Nov 2026).
     */
    val neighbourMeetings = f("neighbourMeetings", 60f).also { require(it >= 0f) { "t.neighbourMeetings is $it: 0 or more" } }
    /**
     * For test: the strategy every band that holds its home hex settles its meetings by ([inflation.ecology.engage]), its
     * stance on each part of its ground, as `lair:DEFEND,core:GIVE_WAY_TO_STRONGER,fringe:YIELD,outside:YIELD` (stances
     * DEFEND, GIVE_WAY_TO_STRONGER, YIELD, AMBUSH, HIDE_AND_SCOUT, ATTACK; a part left out keeps GIVE_WAY_TO_STRONGER; its
     * lair its camp's hex, its core the hexes about). Two bands that are friends both ways greet whatever their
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
     * Residents: how far a plant-eater's usual numbers at a place follow its food there against its food over the country
     * it lives in ([inflation.ecology.HexFauna.foodScale]), as a power: 0 the same everywhere (Damuth's rule by its size alone), 1 in proportion.
     */
    val usualByFood = f("usualByFood", 1f)
    /**
     * Residents: how often a plague breaks out in a crowd in good condition, against one short of food
     * ([inflation.ecology.Hazards.crowdStarts]; the underfed [inflation.ecology.HexFauna.MALNOURISHED] times as readily as
     * they are short, by their condition, [inflation.ecology.Hazards.condition]). 1: as readily fed or not; 0: plagues break
     * out only where a crowd is short of food below its hunger line and thin ([inflation.ecology.Hazards.hungerLine]):
     * lineab1126, bearlong1126. 0.25: with jackals at a real rate of small game, roe and gazelle stood at 25-50 a km², fed,
     * held by nothing (sense1203); at 0.25, still 20-35 (bal1203); at 0.5, roe 22-26 and gazelle 25-28, held by their food, their hunters
     * filled after a few hours' search a week (bal3_1203, hunt-offers); 1: roe 17-24, gazelle 8-15, but the plant-eaters spent
     * 71-73% of their head-weeks crowded and plagues were up to a third of their deaths (bal8_1204, with the hunters filling
     * the land their territories hold); 0.5 again, the hunters now holding more.
     */
    val crowdWellFed = f("crowdWellFed", 0.5f)
    /**
     * Resident hunters of game: kg of a hunter its territories hold for each kg of the game of its size there
     * ([inflation.ecology.HexFauna.usualAt], [inflation.ecology.preyBiomass]). 0.002: the wolves' fit, some 3.3 wolves to the
     * 1000 km² for each deer-equivalent a km² (Fuller 1989; lions in the same range, Hayward et al. 2007; from memory).
     * 0.009: Carbone and Gittleman's (2002) one rule for every carnivore kind, some 90 kg for 10,000 kg of its prey, which the
     * hunters of small prey and carrion and the lynx already go by ([inflation.ecology.HexFauna.SMALL_HUNTER_SUPPORT]).
     */
    val gameSupport = f("gameSupport", 0.002f)
    /**
     * The share of the yearly yield of its foods on its ground a hunter's holder secures for itself, against its neighbours,
     * the other hunters and the weather ([inflation.ecology.HexFauna.holdersAt]): what sizes its territory, its year's need
     * over this share of the yield. 0.3 puts wolves on deer near Fuller's line (3.3 wolves to the 1000 km² for each 60 kg of
     * deer a km², a wolf eating some 740 kg a year, deer yielding 0.14 of their weight a year); 0.2: at 0.3 leopards, wolves
     * and hyenas stood at 2-3 times their numbers before (bal1203); 0.15: at 0.2 leopards stood at 3 times, held by rivals (bal2_1203);
     * 0.19: once yield left out the young lost before hunters (bal23_1206), 0.15 let the hunters fall to a 200:1 ratio and
     * onager 6x over; 0.19 keeps them where they were, 0.22 thins the gazelle.
     */
    val securedShare = f("securedShare", 0.19f).also { require(it > 0f) { "t.securedShare is $it: it must be more than 0" } }
    /**
     * Resident hunters: the times what their territories hold ([inflation.ecology.roomAt]) of their kind at a place
     * at which its pull on them halves ([inflation.ecology.appeal]), as they move and as their dispersers drift. 4, against
     * their usual numbers: as the plagues' crowding ([inflation.ecology.HexFauna.CROWDED]), so a rich place drew them past
     * their rivals' ceiling (twice usual) and the thinner land about drained into it (range-gaps 2026-11-29: lynx and lions
     * on a third of the room next door, a hundredth of it farther off). 1, against their territories: a place's pull halves
     * as its holders fill it, so the floaters go on to the ground none hold (at 4 against the usual, half and more of the
     * leopards, jackals and cheetahs floated on rich ground, the lean land empty, bal6_1203). Lower: a place held by its
     * kind is worth the less to a newcomer.
     */
    val hunterCrowded = f("hunterCrowded", 1f)
    /**
     * Dispersing hunters ([inflation.ecology.disperse]): their dispersal length, the scale of nearness their settling weighs,
     * in widths of a home range where they leave (the square root of the km² a [inflation.ecology.Species.groupSize] holds at
     * [inflation.ecology.HexFauna.usualAt]). 7: mammals' median dispersal, some 7 home-range widths across kinds (Bowman,
     * Jaeger and Fahrig 2002, from memory). So where game is thin and ranges wide they go far, as the place sets it.
     */
    val dispersalRanges = f("dispersalRanges", 7f)
    /**
     * Dispersing hunters ([inflation.ecology.disperse]): the days they take to settle on ground none of their kind hold, the
     * time to look over the ground they go about; where their kind holds it, they take their [inflation.ecology.Species.dispersalDays]
     * (a lion's year or so to win a pride), in between by the share of it empty. 30: an estimate, a few weeks' search.
     * (days1129: lions at 300 days everywhere lost a quarter of their dead homeless, on 20% of their land.)
     */
    val dispersalSearchDays = f("dispersalSearchDays", 30f)
    /**
     * Resident hunters: the big scavengers' kg a km² about a kill (each by its share of carrion in its diet and its weight
     * against the hunter's, [inflation.ecology.scavengedShare]) at which they take half their most of it. At 2 the boar of
     * any wood (some 9 a km², a twentieth carrion) took near half of every leopard's and lion's kill; leopards lose some
     * 5-10% of theirs, cheetahs 10-14% to hyenas and lions (from memory).
     */
    val bigScavengedHalf = f("bigScavengedHalf", 100f)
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
     * its shelter (crags, thickets, trees, water), its speed against theirs, how far it sees them coming) and the hours
     * they are both about ([inflation.ecology.Niches.meets]), so that each kind knows which ground keeps it safe, and
     * leaves the ground where its kind is killed (Olli 2026-11-28). On by default since 2026-12-01: fear goes by the
     * same terms as the kills.
     */
    val ownDanger = f("ownDanger", 1f)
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
     * Residents: each place's food is shared out patch by patch, the glade's open ground, the wood's floor, the floodplain's
     * wet floor and the high browse in the crowns ([inflation.ecology.splitPatches]), each kind feeding in each by its liking
     * for the ground and its food there; this is the power its liking for each ground is taken to (1 as it is, above 1 each
     * keeps the more to its own ground, toward 0 the less).
     */
    val patches = f("patches", 1f).also { require(it > 0f) { "t.patches is $it: a positive power" } }
    /**
     * Residents: how far hunger takes the defence off game the hunters test ([inflation.ecology.condition]): at fed f, game
     * keeps 1 - weakCatch x (1 - f) of its kind's defence, so the hunters take most where hunger would have; 0, none.
     */
    val weakCatch = f("weakCatch", 1f)
    /**
     * Animals (not people): the share of their want, by eating, at which the young grow up at their kind's rate
     * ([inflation.ecology.growingShare]); less fed, they grow on what they eat beyond their upkeep.
     */
    /** Animals: share of their defence against hunters a weak one loses, at weakness 1 ([inflation.ecology.Hazards.weakness]). */
    val weakEscape = f("weakEscape", 0.5f)
    /** Animals and bands: share of their going a weak one loses, at weakness 1 ([inflation.ecology.Hazards.weakness]). */
    val weakSlow = f("weakSlow", 0.5f)
    /** Animals: how much more of the cold a weak one dies, at weakness 1 ([inflation.ecology.Hazards.weakness]). */
    val weakCold = f("weakCold", 1f)
    val youngGrowthFull = f("youngGrowthFull", 1f).also { require(it > 0.5f) { "t.youngGrowthFull is $it: above the upkeep, 0.4" } }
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
     * The share of the trees' crop that is soft fruit (rowan, wild cherry, hawthorn, juniper, wild pear, olive, fig) rather than
     * acorns, beechnuts and other mast: it goes to the fruit stock, as the shrubs' berries do. An approximate share, not
     * sourced (from memory: oaks, beeches, hazels, chestnuts and pines make most of a forest's tree crop by weight); 0 as the model was.
     */
    val treeFruitShare = f("treeFruitShare", 0.15f).also { require(it in 0f..1f) { "t.treeFruitShare is $it: it must be between 0 and 1" } }
    /**
     * How patchy the food stands: the spread (coefficient of variation) of the density of the patches of grass, browse, fruit and
     * mast within a place at rest, and of the roots ([rootsSpread]: the Cape's bulbs lay mostly under 200 kg/ha with hotspots over
     * 3,000, Singels 2013); and how much more patchy a place grows with the share of its food the residents took lately
     * ([patchWear], at 1 the spread doubles when they take it all). 0 = an even stand as the model was. Estimates, to tune.
     */
    val patchSpread = f("patchSpread", 0.6f).also { require(it >= 0f) { "t.patchSpread is $it: it must not be negative" } }
    val rootsSpread = f("rootsSpread", 2f).also { require(it >= 0f) { "t.rootsSpread is $it: it must not be negative" } }
    val patchWear = f("patchWear", 1f).also { require(it >= 0f) { "t.patchWear is $it: it must not be negative" } }
    /** The ground an animal of 90 kg searches for fruit and mast lying on it in a day, m² (rooting is [rootingM2PerDay]): walking and nosing over it, not digging. An estimate to tune. */
    val pickM2PerDay = f("pickM2PerDay", 500f).also { require(it > 0f) { "t.pickM2PerDay is $it: it must be above 0" } }
    /**
     * Rooting residents: the ground an animal of 90 kg searches for roots, bulbs, grubs and nests in a day, m²
     * ([inflation.ecology.rootingMost]). 200, fitted: with the grubs held to this search, boar stand at some 2-4 a km² of the
     * temperate forest (the field's 2.2-4.3, Białowieża) and find a sixth of their food as small animals; at 50 they died out
     * or nearly (boarsweep1216). Some 4 times what they turn over (8-11% of an oak forest's floor a year at a few boar a km²,
     * some 50 m² a boar a day): they smell out where to dig. Before, grubs were without limit, and at 100 boar stood at 18 a km².
     */
    val rootingM2PerDay = f("rootingM2PerDay", 200f).also { require(it > 0f) { "t.rootingM2PerDay is $it: it must be above 0" } }
    /** The roots and bulbs a place can hold, as a share of the palatable herbs' weight (0.03: the Cape's bulbs, a high mean; the sources are in HexFood). */
    val rootsShare = f("rootsShare", 0.03f).also { require(it >= 0f) { "t.rootsShare is $it: it must not be negative" } }
    /** The most root diggers (voles, mole-rats, squirrels, porcupines) a place holds, kg/km2, on plenty of roots and open ground (300: the sources are in HexSmallLife). */
    val diggerMost = f("diggerMost", 300f).also { require(it >= 0f) { "t.diggerMost is $it: it must not be negative" } }
    /**
     * How animals dig roots: [rootsPick] is how strongly they search the rich clumps (bulb beds, tuber patches) rather than the
     * ground evenly: the time on a patch goes with its density to this power (0 = evenly, as the model was; 1 = in proportion to
     * the density), the total search the same. [rootsGiveUp] is the density, kg/m², below which a patch is not worth the digging (a
     * giving-up density): what stands under it stays, so thin ground gives nothing and the intake curve bends sharply with the
     * stock. Both estimates, to tune; 0 as the model was.
     */
    /**
     * How strongly the small animals follow the year's rain: their young, and the room the place gives them, go with the rain of
     * the last months against the place's usual, to this power (0 = as before, the same every year; 0.5 = a wet year of half as much again brings a fifth more
     * young, a dry year of half the rain a third fewer). It is what makes rodents, hares, hyrax, reptiles, amphibians and the birds
     * boom and crash from year to year, most in the dry country where the rain swings most. An estimate to tune.
     */
    val yearEffect = f("yearEffect", 0.5f).also { require(it >= 0f) { "t.yearEffect is $it: it must not be negative" } }
    val rootsPick = f("rootsPick", 0f).also { require(it >= 0f) { "t.rootsPick is $it: it must not be negative" } }
    val rootsGiveUp = f("rootsGiveUp", 0f).also { require(it >= 0f) { "t.rootsGiveUp is $it: it must not be negative" } }
    /**
     * The share of the trees' mast crop that is sound when it falls: the rest the acorn and nut weevils, moth larvae and the
     * crop's own failures took on the tree, and it goes to the litter. Some 70% of acorns under natural Ukrainian oak stands were
     * damaged in two years of counts (Forestry Studies 2023, doi 10.2478/fsmu-2023-0002); 0.5 allows for sound acorns among the
     * damaged and for beech and hazel, less struck. 1 until 2026-12-30.
     */
    val mastKept = f("mastKept", 0.5f).also { require(it in 0f..1f) { "t.mastKept is $it: it must be between 0 and 1" } }
    /**
     * The kinds that hold ground ([inflation.ecology.Catalogue.residentRivals]): the share of their young growing up that leave
     * wherever they are born, to disperse ([inflation.ecology.HexFauna.leaveShare]). (A tenth: at a half and a quarter, wolves, lynx and
     * jackals stood a third to a half under main, the young they lost on the way not made up, drift1206, tune1206.)
     */
    val dispersalLeaveBase = f("dispersalLeaveBase", 0.1f)
    /**
     * [inflation.ecology.HexFauna.strife]: deaths a year among a ground-holding kind for each floater to a holder, the young
     * [inflation.ecology.HexFauna.STRIFE_YOUNG] times as many. Intraspecific killing is some 40-65% of natural adult deaths in
     * protected wolves (Yellowstone, Denali), natural deaths some 0.2-0.25 a year: from memory, not checked.
     */
    val floaterDeaths = f("floaterDeaths", 0.6f).also { require(it >= 0f) { "t.floaterDeaths is $it: it must be 0 or more" } }
    /**
     * Protein in cured grass and in straw, against fresh growth (see [inflation.ecology.HexFauna.PROTEIN_NEED]): cured grass
     * and straw keep some of their energy but lose most of their protein (about 4% crude protein against 16% green, though grazers
     * pick the best of it and get about 6%; 3% of straw); and the young's deaths a year from want of protein, at none.
     */
    val proteinDryGrass = f("proteinDryGrass", 0.375f)
    val proteinStraw = f("proteinStraw", 0.2f)
    val youngProteinDeaths = f("youngProteinDeaths", 0.25f)
    /** Rodents' deaths a year from all causes but predators, cold, snow and hunger (0.6: rodent1201, R2; at 1.2 the map held some 37 kt, under the field range). */
    val rodentDeath = f("rodentDeath", 0.6f)

    // Groups' choices of where to go.
    /** How strongly a group follows its sense of better country, per reach moved along it. */
    val bearingPull = f("bearingPull", 0.5f)
    /** Country an animal knows around it, km; how fast the draw of a place fades with distance, km (see [inflation.ecology.HexBearings]). */
    val nearKm = d("nearKm", 60.0)
    val fadeKm = d("fadeKm", 50.0)
    /**
     * Hunters' young in the den: months from the births a litter is kept hidden in its den or lair, where most chances of
     * coming on it come to nothing ([inflation.ecology.YOUNG_HIDDEN]). Not measured: wolves and hyenas keep to dens for two to
     * three months, lions to their cubs' lairs about as long.
     */
    val denMonths = i("denMonths", 3)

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
     * Goods given at meetings make favours by the days they spared the taker (1; 0 the old rule: only food does), as
     * [inflation.ecology.gaveGoods] reckons them.
     */
    val goodsFavours = f("goodsFavours", 1f)
    /**
     * Years of need of good stone, salt and ochre a band takes in beyond its own keep, to give on to bands further from the
     * source (1; 0 the old rule: only its own keep), as [inflation.ecology.lackGoods] reckons it.
     */
    val passOnYears = f("passOnYears", 1f)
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

/** The plant foods the residents eat from the places' stocks ([Tuning.foodAccess]). */
enum class PlantFood { GRASS, BROWSE, FRUIT, MAST, ROOTS, SEED }

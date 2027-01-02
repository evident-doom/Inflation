package inflation.ecology

import inflation.ecology.trace.*
import inflation.enumFloats
import inflation.enumBools
import inflation.enumInts
import inflation.weightedMean
import inflation.world.Hex
import inflation.world.HexArray
import inflation.world.toHexArray
import inflation.world.Place
import inflation.world.get
import inflation.world.set

import inflation.ecology.HexSmallLife.DeadPool
import inflation.Books

import inflation.Kg
import inflation.KgM2
import inflation.min
import inflation.Tuning
import inflation.binomial
import inflation.world.HexLand
import kotlin.random.Random
import inflation.wrapMonth
import inflation.monthsFrom
import inflation.Config
import inflation.store.MovedInto

import inflation.world.Date
import inflation.world.LifeForm
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.min
import inflation.world.Biome
import inflation.world.Weather
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.sin

/** A band's appointment: the hex where it means to be in [month] of the year. */
class Appointment(val hex: Hex, val month: Int)
/** A raid a band is set on: the home [hex] of band [on] it means to fall on, given up after [weeks] more weeks. */
class Raid(val hex: Hex, val on: Int, val weeks: Int)
/** A hex a band shuns for [weeks] more weeks after a death there ([Tradition.LEAVE_DEAD]). */
class Unlucky(val hex: Hex, val weeks: Int)

/**
 * What a band is: its skills, making skills, tools (0..1 of a full kit each), the tools it knows, its goods, and how long it has kept its camp.
 * [kinds] is the number of resident kinds ([HexFauna.kinds]), for the animals it keeps; [totems] of them, the first, the
 * kinds it may keep as its totem ([HexFauna.totemKinds]).
 */
/**
 * A home of another band that a band knows of ([Band.homes]): its [hex] as the band believes; whose it is, the band's main
 * lineage ([lineage], -1 not known); the day (absolute) someone last saw it standing at first hand ([seen], [UNSEEN] for
 * none: told on, the day goes with it, so that a home no one has seen for [HOMES_HEARD_YEARS] is forgotten,
 * [HexGroups.cultureWeek]); and how far (km) it may lie from where the band believes ([off]: 0 seen at first hand, the more
 * the further off it was told of, [HEARSAY_OFF]; NaN not known, from a save made before it was kept).
 */
class KnownHome(var hex: Hex, var lineage: Int = -1, var seen: Long = UNSEEN, var off: Float = Float.NaN) {
    fun copy() = KnownHome(hex, lineage, seen, off)
    companion object { const val UNSEEN = Long.MIN_VALUE }
}

/** What a band saw of another the last time it saw it ([Band.sightings]): its [strength] then and the [day] (absolute). */
class SeenBand(var strength: Float, var day: Long) {
    fun copy() = SeenBand(strength, day)
}

/** What a band knew of other bands as saves made before [Band.homes] and [Band.sightings] held it: a map by id for each part. */
class OlderBandMaps {
    val knownHomes = HashMap<Int, Hex>()
    val knownLineage = HashMap<Int, Int>()
    val homeSeen = HashMap<Int, Long>()
    val homeOff = HashMap<Int, Float>()
    val seenStrength = HashMap<Int, Float>()
    val seenDay = HashMap<Int, Long>()
}

class Band(kinds: Int, totems: Int = kinds) : inflation.store.FromOlderSave<OlderBandMaps> {
    /** For loading a saved band (its saved arrays replace these), so that its unsaved fields start as a new band's do. */
    @Suppress("unused") private constructor() : this(0)
    /** Its know-how, 0..1 for each [Skill] (untaught 0), and which variants it knows of. */
    val skills = enumFloats<Skill> { it.start }
    val knowsSkill = enumBools<Skill> { it.known }
    /** How many of its adults are practised in each skill (-1 until first counted), and the week each was last used. */
    val holders = enumFloats<Skill> { -1f }
    val lastUsed = enumInts<Skill>()
    /** The place it remembers doing best in each month (-1 for none), and how well (0..1). */
    val seasonPlace = IntArray(12) { -1 }
    val seasonQ = FloatArray(12)
    /**
     * The food it got in each month over the last years, as a share of its need before keeping warm, net of its larder: above
     * 1 in a month it laid food by, below in one it lived off its larder or lost it ([foresee], [addSupply]).
     */
    val monthSupply = FloatArray(12) { 1f }
    /** The mean square of each month's [monthSupply] over the same years (NaN till a month is seen): how its years differ ([supplySpread]). */
    val monthSupplySq = FloatArray(12) { Float.NaN }
    /** The month whose weeks it is adding up (-1 for none yet), their supply summed and how many ([addSupply]). */
    var supplyMonth = -1
    var supplySum = 0f
    var supplyWeeks = 0
    /**
     * Its weeks over the last [SUPPLY_YEARS] years, by the year (a ring) and the week of the year, as [foresee] counts them
     * ([recordWeek]): the food it got as a share of its need before keeping warm, net of its larder (NaN for a week not seen);
     * what keeping warm took then, times that need; whether it moved camp. For reckoning its stores ([storesAlive]).
     */
    val weekSupply = FloatArray(SUPPLY_YEARS * WEEKS_KEPT) { Float.NaN }
    val weekWarmth = FloatArray(SUPPLY_YEARS * WEEKS_KEPT) { 1f }
    val weekMoved = BooleanArray(SUPPLY_YEARS * WEEKS_KEPT)
    /**
     * Its foraging's yield over the same weeks ([recordWeek]): the days of its people's need a day of all its hands' foraging
     * brought that week (NaN for a week not seen). What a camp yields, not what the band took in: it does not fall when the
     * band stops at enough, nor rise with gifts or its larder. For the reckoned move ([campWork]).
     */
    val weekYield = FloatArray(SUPPLY_YEARS * WEEKS_KEPT) { Float.NaN }
    /** This week's yield as [weekYield] counts it, set when it plans its week ([planWeek]). */
    @Transient var yieldNow = Float.NaN
    /** The food it has with it at a rite's gathering away from its camp, what it can still give there ([HexGroups.gatherAtRite]): kg. */
    var riteFood = Float.POSITIVE_INFINITY
    /** The person-days of walking its visits to neighbours beyond its own ground still ask, given from its customs' time ([HexGroups.neighboursMeet], [keepCustoms]). */
    var visitOwed = 0f
    /** Person-days its people worked and walked for bands it owed ([callInLabour]), paid from the rest its weeks leave it only, after every chore. */
    var labourOwed = 0f
    /** The share of those days its customs' time gave last: as far as it goes visiting beyond its ground ([HexGroups.neighboursMeet]). */
    var visitShare = 1f
    /** The ticks of the step it is living through ([inflation.world.StepClock.ticks]), set as its week begins ([bandWeek]): for [practise]. */
    @Transient var stepTicks = 1
    /**
     * How well it goes by water this step, in [CRAFT_LEVELS] steps of [boating] (0: not at all), set as the groups begin to
     * choose ([GroupPlanner.beginChoosing]), so every search of the ground in the step sees the same ([reachOf]).
     */
    @Transient var craft = 0
    /** Whether its camp lies by water a boat could use, as of its last week ([learnBoats]): only there does it make boats or hit on their ways. */
    @Transient var byBoatWater = false
    /** What it ate last step from each source ([FoodFrom] order), kg a person a day, for the doom trace ([traceDoomed]); null until it has eaten. */
    @Transient var stepFood: FloatArray? = null
    /** Its larder at last week's [foresee], days of its people's need before keeping warm (NaN for not yet seen). */
    var larderSeen = Float.NaN
    /** The share of this week's need its fat met ([feedOnReserves]): not food it got, for [foresee]. */
    @Transient var fatFed = 0f
    /** The food it cached or left at its old camp on a move this week ([campAndCache]): the forecast foresees moves on their own ([foresee]). */
    @Transient var leftBehind = 0f
    /** Whether it moved camp this week ([campAndCache]), for its record of weeks ([recordWeek]). */
    @Transient var movedCamp = false
    /** Camp shifts within its hex ([shiftCamps]) the census has not yet counted as camp moves; it reads and clears them. */
    @Transient var shiftsUncounted = 0
    /**
     * Person-days its people spent walking this step that its next step's days pay before other work ([planWeek]): raiders
     * going to a raid and back, visitors to appointments, kin and feasts, carriers of goods asked for, a camp moved, herders
     * driving their herd ([WalkPaid.NEXT_STEP], [walkOver], [placeHerd]). Saved, so that a loaded world carries on as the one
     * that ran on. (Its other owed days are paid otherwise: [visitOwed] from its customs' time left, [burialOwed] and
     * [riteOwed] as customs, [labourOwed] from its rest after every chore.)
     */
    @field:inflation.store.WasNamed("raidWalkOwed") var walkOwed = 0f
    /**
     * For the census around camp moves ([moveCensus]): its last [MOVE_WEEKS] weeks' share of the need it ate and its larder
     * (days), a ring from [recentAt]; the weeks since its last move (-1 for none seen), and how fed it was in the weeks before it.
     */
    @Transient val recentFed = FloatArray(MOVE_WEEKS) { Float.NaN }
    @Transient val recentLarder = FloatArray(MOVE_WEEKS) { Float.NaN }
    /** The same for what a day of all its hands' foraging brought ([Tally.WorkRate.YIELD]), NaN for a week without. */
    @Transient val recentYield = FloatArray(MOVE_WEEKS) { Float.NaN }
    @Transient var recentAt = 0
    @Transient var sinceMove = -1
    @Transient var fedBeforeMove = Float.NaN
    /**
     * For the census of hungry bands that moved against those that stayed ([moveCensus]): the cohort it is followed in
     * ([Tally.HungryCohort] ordinal, -1 for none) and the weeks since it entered it.
     */
    @Transient var hungryCohort = -1
    /**
     * For the census by how often bands move ([moveCensus]): its camp moves lately, a running count over about
     * [MOVES_LATELY_WEEKS] weeks; and this week's split of it and the season ([Tally.MovedLately] ordinal × seasons + season), -1 before any.
     */
    @Transient var movesLately = 0f
    @Transient var leanKey = -1
    @Transient var hungryWeek = 0
    /**
     * The share of its people a camp move would cost through the year ahead by the food it cannot carry ([leftBehindShare]:
     * cached or left at the old camp), as [foreseenSurvival] foresaw at the end of last week: alive with its larder, less alive
     * with what it carries. (A cache it may come back to is counted lost: whether it will is not foreseen.) Worked out with the
     * week's forecast, not afresh for each choice of place: afresh, it took a third more of a step (calib461h). Saved, so the
     * first week after a load does not see leaving as free.
     */
    var leavingDying = 0f
    /**
     * What a camp move would cost a [Mind.PLANS] band at its houses of them, weeks of its food a week it keeps a camp
     * ([houseLeft]), as [foreseenSurvival] reckoned it at the end of last week; 0 for any other band.
     */
    var leavingHouse = 0f
    /** forecastTrace=true: its year ahead as foreseen, and what came, while it is followed ([traceForecast]); whether it has been. */
    @Transient internal var forecastTrace: ForecastTrace? = null
    @Transient var forecastTraced = false
    /** What moved food into its larder (below 0, out) this week by [LarderMove], kg ([larderMoved]): for the census, at [foresee]. */
    @Transient val larderFlow = FloatArray(LarderMove.entries.size)
    /** Its hands' days this week by [Activity] as [bandWeek] left them, and last its hands' days in all: for the census, at [foresee]. */
    @Transient val daysSpent = FloatArray(Activity.entries.size + 1)
    /** Its week's work as [bandWeek] left it, by [Tally.WorkRate]: for the census, at [foresee] (NaN for not seen). */
    @Transient val workRate = FloatArray(Tally.WorkRate.entries.size) { Float.NaN }
    /** What it foresaw of the week's deaths as it chose its place, and its reserves, in each of the last [WARN_WEEKS] weeks, a ring from [warnAt] ([Warn]): for the census ([bookWarning]; NaN for not seen). */
    @Transient val warn = FloatArray(WARN_WEEKS * Warn.entries.size) { Float.NaN }
    @Transient var warnAt = 0
    /** The same by kind of store ([Store], [StoreFlow]), its own worth: for the census, at [foresee] ([storeMoved]). */
    @Transient val storeFlow = FloatArray(Store.entries.size * StoreFlow.entries.size)
    /**
     * The share of its hands' days left in each month once its fire, shelters and food are held ([BandTime.vital]), a mean
     * over the years (below 0 till it has planned a week then): what its leanest month could give its herders ([keepHerds]).
     */
    val freeShare = FloatArray(12) { -1f }

    /**
     * Adds a step's food in month [m] ([got], as [monthSupply] counts it): the steps of a month are added up, and once it
     * is over its mean goes into its month's [monthSupply] and [monthSupplySq], a year at a time, taking [SUPPLY_YEAR] of
     * the way to it whatever the step's length (a step of several months adds to each, [HexGroups.foresee]).
     */
    fun addSupply(m: Int, got: Float) {
        if (m != supplyMonth) {
            val was = supplyMonth
            if (was >= 0 && supplyWeeks > 0) {
                val mean = supplySum / supplyWeeks
                if (monthSupplySq[was].isNaN()) monthSupplySq[was] = monthSupply[was] * monthSupply[was]
                monthSupply[was] += SUPPLY_YEAR * (mean - monthSupply[was])
                monthSupplySq[was] += SUPPLY_YEAR * (mean * mean - monthSupplySq[was])
            }
            supplyMonth = m; supplySum = 0f; supplyWeeks = 0
        }
        supplySum += got; supplyWeeks++
    }

    /** How far month [m]'s food has gone from year to year ([monthSupply]): a standard deviation, 0 till seen. */
    fun supplySpread(m: Int): Float {
        val sq = monthSupplySq[m]
        return if (sq.isNaN()) 0f else sqrt(max(0f, sq - monthSupply[m] * monthSupply[m]))
    }
    /** Share of its people sick with each [Illness] now, and share spared for having had it. */
    val sick = enumFloats<Illness>()
    val immune = enumFloats<Illness> { it.endemic }
    /**
     * Its wounded: the share of its adults nursing a wound, broken bone or sprain (they do little,
     * and a wound may fester and kill), and the share lamed for life by one that healed badly.
     */
    var hurt = 0f
    var lame = 0f
    /** For the training of its ways: what bound in the season its recorded draw covers (see [Binding]); null where none is recorded. */
    @Transient var binding: FloatArray? = null
    /** Share of the work its customs ask that it got done last week: a clean camp ([Tradition.HYGIENE]), the sick and hurt nursed ([Tradition.MEDICINE]). */
    var cleaned = 1f
    var nursed = 1f
    /** How much a band keeping its camp clean spares itself of what fouling spreads, as far as it did the work (1: not at all). */
    val hygiene get() = if (holds(Tradition.HYGIENE)) 1f - (1f - HYGIENE_GUARD) * cleaned else 1f
    /** How far its medicine reaches this week, 0..1: none without the custom, and only as far as the sick and hurt were nursed. */
    val medicine get() = if (holds(Tradition.MEDICINE)) nursed else 0f
    /** People taken by beasts of prey lately, per head (fading by a tenth a week). */
    var beastLoss = 0f
    /** What it knows of itself and of the bands about it, as of the start of the week ([bandInputs]): the people networks' view of the band. */
    @Transient var state = FloatArray(0)
    /** Its working hands, against all its adults: the hurt and the lamed do less. */
    val ableShare get() = (1f - HURT_HANDS * hurt - LAME_HANDS * lame).coerceIn(0.3f, 1f)
    /** Its weeks so far, and its adults last week (to see how many it lost). */
    var weeks = 0
    var lastAdults = 0
    val kit = enumFloats<Tool>()
    val knows = enumBools<Tool> { it.known }
    val goods = enumFloats<Material>()
    /**
     * Finished tools it holds beyond its own kit to give, in person's sets ([makeSpares]): made by a band that makes them
     * well, given at meetings to bands whose kit of them falls short (all made well, of good material).
     */
    val spare = enumFloats<Tool>()
    /**
     * Of each tool in its kit, the share made well (see [TRADED]): stone tools of good
     * knapping stone rather than of whatever stone is at hand, clothes of hide tanned with ochre.
     */
    val fine = enumFloats<Tool> { if (it == Tool.CLOTHES) 0f else 1f }
    /** Of each stone tool in its kit, the share made of obsidian ([makeTools]): it serves the better for it ([OBSIDIAN_EDGE]). */
    val glassy = enumFloats<Tool>()
    /**
     * Of each tool in its kit, how well it was made, 0..1: the skill of the hands that made it against a start band's
     * ([makeQuality]). Poorly made tools serve worse and wear faster ([wearOfMake], [serveOfMake]); a band that has just
     * learned of a tool can make it, but it takes years of practice to make it well. (The kit a band starts with was
     * made well.)
     */
    val made = enumFloats<Tool> { 1f }
    /** Of its dried meat and fish, the share salted (with trade on). */
    var salted = 0f
    /** Of its dried meat and fish, how long on the whole it was dried for, against drying at the scaffold's 1 (the longer, the better it keeps: [driedKeep]). */
    var dryDepth = 1f
    /** How far insects have got into its dried meat and fish and its seed, 0 to 1 ([infest]): the longer kept through warm weather, the worse. */
    var pests = 0f
    /** Of the protein it ate last week, the share beyond what could feed it ([Nourishment.PROTEIN_MOST]): what it knows lean food is worth. */
    var leanLost = 0f
    /** Of its people's sodium need last week, the share that neither its food, salted meat nor its salt met ([saltPace]): what it knows it lacks. */
    var sodiumShort = 0f
    /** The nearest salt it knows of ([HexGroups.saltKnown]), or [Hex.NONE], as reckoned from hex [saltFrom] ([Hex.NONE]: not yet). */
    @Transient var saltAt = Hex.NONE
    @Transient var saltFrom = Hex.NONE
    /**
     * Its perseverance, 0..1 ("sisu"): how far its people keep working when cold and hunger are against them ([Sisu]),
     * at the price of the heat debt and the food it costs. Its lineage's, a little changed at each split.
     */
    var sisu = 0.5f
    /**
     * The share of its working time its people work this week for the cold, out in the weather ([Warmth.pace]) and at their
     * crafts at camp ([Warmth.campPace]), and for hunger ([Sisu.hungerPace]); set as the week starts.
     */
    @Transient var coldPace = 1f
    @Transient var campPace = 1f
    @Transient var hungerPace = 1f
    /** The share of its working time its people work for the sleep its night watch takes ([watchPace]); set as the week starts. */
    @Transient var sleepPace = 1f
    /** The share of its working time its people work for the sodium they lacked last week ([saltPace]); set as the week starts. */
    @Transient var saltPace = 1f
    /** The sweat each of its grown people sheds a day where it is this week, litres ([BodyHeat.sweatLitres]): the sodium it carries out is in its need ([inflation.Tuning.sweatSodium]); set as the week starts. */
    @Transient var sweatLitres = 0f
    /**
     * Of its people's sodium need last week, the share its food alone left short, before its salt made it up; and the salt
     * that would make that up a step, kg ([saltPace]): what its salt held must cover, for its foresight ([foreseenSaltPace]).
     * Set as it eats, and saved like [sodiumShort]: foresight reads them before the next meal.
     */
    var sodiumWant = 0f
    var saltWantStep = 0f
    /**
     * For the salt census only ([bookSalt]): the salt that went each way since the week's booking ([SaltFlow]), kg; the
     * person-days spent gathering it; and what it held at the last booking (NaN: none yet).
     */
    @Transient val saltFlow = FloatArray(SaltFlow.entries.size)
    @Transient var saltDays = 0f
    @Transient var saltSeen = Float.NaN
    /** The share of its people's time at work [where] that is work this week ([Sisu], [watchPace]). */
    fun paceAt(where: Workplace) = when (where) {
        Workplace.OUT -> coldPace * hungerPace * sleepPace * saltPace
        Workplace.CAMP -> campPace * hungerPace * sleepPace * saltPace
        Workplace.NONE -> 1f
    }
    /** [paceAt] each [Activity]'s workplace, by its ordinal (for [BandTime]). */
    fun paces() = enumFloats<Activity> { paceAt(it.where) }
    /** Its name among the bands for the useful gifts it has given (fading a fifth a year; with trade on). */
    var renown = 0f
    /**
     * Its leader's standing ([Standing.kt]): won by what the leader does for others, fading as renown does, levelled where
     * the band holds [Tradition.LEVELLING], passed down at a leader's death in the share its wealth is held unevenly. In
     * favours' units. The leader stays with the band an offshoot leaves; of two joining, the greater leads.
     */
    var lead = 0f
    /** How many leaders in a row have passed their standing down ([leaderMayDie]): 0 where it was won by the one leading now. */
    var leadHeirs = 0
    /**
     * For the census, since its last print: the standing its leaders won by each [LeadFrom], lost to their deaths, levelled,
     * how many died and how many of them passed their standing down. Report only, not carried.
     */
    @Transient val leadWon = FloatArray(LeadFrom.entries.size)
    @Transient var leadLost = 0f
    @Transient var leadLevelled = 0f
    @Transient var leadersDied = 0
    @Transient var leadPassed = 0
    /** The standing of a leader who died this week, for its grave ([graveGoodsOf]); 0 when none did. */
    @Transient var leaderDied = 0f
    /** For the census, since its last print, by [Grave]: graves dug, those with goods in them, and the ornaments laid in. */
    @Transient val graves = IntArray(Grave.entries.size)
    @Transient val gravesWithGoods = IntArray(Grave.entries.size)
    @Transient val graveGoodsLaid = FloatArray(Grave.entries.size)
    var campWeeks = 0
    /**
     * [campWeeks] when it last shifted its camp to fresh ground in the hex ([shiftCamps]; 0 since it came): the weeks on this
     * ground ([groundWeeks]) are the weeks since. (A save made before it was kept reads all its weeks in the hex as on one
     * ground, until its next shift.)
     */
    var groundFrom = 0
    /** Weeks it has camped on this ground: since it came to the hex or last shifted its camp in it ([groundFrom]). */
    val groundWeeks get() = max(0, campWeeks - groundFrom)
    /** Weeks it has lately kept a camp before moving on, a running mean ([STAY_LEARN]): over how long a move pays back its walk. */
    var stayWeeks = STAY_WEEKS_START
    /**
     * The weeks a planning band reckons it keeps a camp, over which it pays for what leaving gives up ([reckonedWalk],
     * [houseLeft], its case for leaving): [stayWeeks], or the weeks it has kept this one if more. ([stayWeeks] learns only on
     * a move, so a band long at one camp would still reckon its first short stays and weigh every loss many times over.)
     */
    fun plannedStay() = max(stayWeeks, campWeeks + 1f)
    /**
     * What a whole house would have been worth to it where it was, a person a year, as it lived its weeks (a running mean over
     * about a year, [houseWorthWeek]): the lives it would have saved (cold, exposure, raids) and the food, kg of need (keeping
     * warm, stores kept from spoiling, less to raiders, less to mice taken off). (Nothing weighs a house by it yet: the census reports it.)
     */
    var houseLives = 0f
    var houseFood = 0f
    /** This week's share of them so far, not yet a person's: lives and kg ([houseWorthWeek]). */
    var houseLivesWeek = 0f
    var houseFoodWeek = 0f
    /** Its food over about a year by where it came from ([FoodFrom]), kg a person a day (a running mean, [HexGroups.recordFood]). */
    val foodFrom = enumFloats<FoodFrom>()
    /** Over about a year, the share of its weanlings it could wean on gruel ([gruel], [WEANING_SHARE]; a running mean, at its meals). */
    var weaningFood = 0f
    /** Over about a year, how well its mothers' bodies keep ahead of what nursing asks: fed, in flesh and with days to spare once the food is got ([mothersEaseOf]; a running mean, [keepAndSpoil]). */
    var mothersEase = 0f
    /**
     * Over about a year, how its fishing paid against the least paying food its gatherers took up, as fish's yield a day of
     * handling over itself and that least yield: above 1/2 fish was worth taking up, 0 no fish in reach ([Offers.pull]).
     */
    var fishPull = 0f
    /** This week, how fish from a whole weir across the river by its camp would have pulled against that least yield ([Offers.pullAt]): above 1/2 one would pay; 0 no river or no fish passing. */
    var weirPull = 0f
    /**
     * What a whole weir across the river by its camps would have taken a year as it lived its weeks, kg of its need, and the
     * person-days a year its traps would have wanted ([weirDays]): running means over about a year, for [Mind.PLANS] bands'
     * reckoning of a weir ([planRates]). (Kept in a save: a planning band reckons by them, and a reloaded one must reckon as
     * one that ran on.)
     */
    var weirFood = 0f
    var weirTend = 0f
    /**
     * What its tools served a year as it lived its weeks ([ToolWork]): its person-days at gathering plant food and of them
     * at seed and grain; running means over about a year, for
     * [Mind.PLANS] bands' reckoning of their tools ([toolRates]). (Kept in a save: a planning band reckons by them, and a reloaded one must
     * reckon as one that ran on.)
     */
    val toolWork = enumFloats<ToolWork>()
    /**
     * Its last week's plan: the share of its days it held for each activity ([BandTime.plan]), as its networks read it
     * ([BandInputs.HELD]) before the next week's plan is made. (Not kept in a save: one week builds it again.)
     */
    @Transient val heldShare = enumFloats<Activity>()
    /** This week, the tools a [Mind.PLANS] band reckons worth making ([toolRates]): it makes and mends those alone, beside the clothes the survival pass gives days. */
    @Transient val toolPays = enumBools<Tool> { false }
    /** Over about a year of its weeks at home, the share of its hands' days a well there would have spared it against digging soaks or carrying its water home ([wellSpares]). */
    var waterShort = 0f
    var campPlace = Place.NONE
    /**
     * Its spread over its ground ([flowSpreads], docs/design/band-flow.md): the share of its time camped at its home hex
     * and at each hex beside it ([HexRing]), summing to 1; for the hex [spreadHex] (its index), and all at home again once
     * it lives elsewhere.
     */
    val spread = HexRing.atHome()
    var spreadHex = -1
    /** Its [spread], a running mean over about half a year ([LASTING_DAYS]): where its time lies over the seasons, which its home's drift, its splitting and joining read ([moveCamps], [becomeOne]). */
    val lasting = HexRing.atHome()
    /** The share of its time it has camped at its home hex ([spread]), a running mean over about a year: what a house there is worth to it ([housePays]). */
    var homeTime = 1f
    /** The food a year houses at its camp would save each of its people ([houseFoodAYear]), kg, worked out at most monthly ([flowSpreads]) on the day [houseKgDay]; NaN until then. */
    @Transient var houseKgYear = Float.NaN
    @Transient var houseKgDay = Long.MIN_VALUE
    /** Food it left in a cache at an old camp, kg, and where (-1 for none). */
    val cache = enumFloats<Store>()
    val cacheKg get() = cache.sum()
    /** The kg each kind in the cache weighs for each kg of its worth (see [addFood]). */
    val cacheKgPer = enumFloats<Store> { 1f }
    var cachePlace = Place.NONE
    /**
     * Its choices: how much of its foreseen want it aims to keep in store (the scaffold's 1; a learned policy sets its own).
     * Days of food it aims to keep: that share of [STORE_AIM_DAYS] against bad weeks and of the days its food fell short over
     * the last years' months ([leanDays]), to carry it through the lean months.
     */
    var storeShare = 1f
    /**
     * Days of its food it must hold now to come through a bad year ahead, month by month as it got food in each month over
     * the last years ([monthSupply]), less as far as its years have differed ([supplySpread]), against what keeping warm
     * takes then ([warmthNeed]): the most its shortfalls add up to by any month, less what the months of plenty before it lay
     * by ([YearAhead.leanDays]); [foreseenSurvival] reckons it.
     */
    var leanDays = 0f
    /** The lowest its people's reserves fell since the year's spreading, a share of full ([wantsFood]; [spreadYear] starts it afresh). */
    var fatLow = 1f
    /**
     * How unevenly fortune lies among its people, 0 (all alike) to 1, a Gini-like share: the group is the smallest unit (Olli
     * 2026-11-11), so what households would hold apart is this one number. It grows with the food the band keeps back
     * ([keptDays]: stores, seed corn, herds) and is levelled by sharing ([unevenYear]). Nothing reads it yet but the census.
     */
    var unevenness = 0f
    val storeAim get() = storeShare * storeAimAt1
    /** [storeAim] at the scaffold's [storeShare]. */
    val storeAimAt1 get() = STORE_AIM_DAYS + leanDays
    /**
     * Its appointment: the hex where it means to be in a month of the year, kept by a moon count
     * (with sky lore, to the month; without, a month either way), -1 for none; taken up from its
     * graves and meeting places, or from bands it meets.
     */
    var appointment: Appointment? = null
    val appointHex get() = appointment?.hex ?: Hex.NONE
    /**
     * Its houses: round, half-sunken huts of stone and brush at hex [houseHex], built 0..1 (enough
     * for all its people at 1), with storage pits; they weather away while it is elsewhere. At home
     * ([atHome]) they keep it warm, its stores keep better (though mice get into them) and it is
     * harder to raid.
     */
    var houseHex = Hex.NONE
    var house = 0f
    /**
     * Where it was last driven from its houses by raiders, and their people (main lineage): while it holds its grudge
     * against them a feud's worth ([keptFrom]), it does not take up houses there again and keeps off the place.
     */
    var drivenFrom = Hex.NONE
    var drivenBy = -1
    /** Whether the raiders who drove it from [h] keep it from taking up houses there: as long as its grudge against them is a feud. */
    fun keptFrom(h: Hex) = h == drivenFrom && drivenBy >= 0 && grudge[drivenBy] > FEUD
    /**
     * At home: how far its houses' sunken walls bring the ground's warmth in ([earthGain], over the houses that shelter it), and
     * the ground's warmth there, the year's mean air temperature, °C. They keep it warmer in the cold the deeper they are sunk.
     */
    var homeEarth = 0f
    var homeGroundC = 0f
    /** At home: how well its houses' walls keep beasts of prey out at night ([wallGuard], over the houses that shelter it), 0..1. */
    var homeWalls = 0f
    /**
     * The homes of other bands it knows of (by band id): where each is, whose it is, when someone last saw it standing and how
     * sure it is where ([KnownHome]). Each home is learnt and forgotten whole ([forgetHome]). Before, four maps by id kept the
     * four, removed together by hand ([fromOlderSave] reads them from a save made then).
     */
    val homes = HashMap<Int, KnownHome>()
    /** Bumped wherever [homes] changes, so that what is worked out from it ([keepOffHomes]) is worked out again only then. */
    @Transient var homesVersion = 0
    /** The hexes of the known homes of bands this band is not close to, sorted, as of [keepOffVersion] and the close bands [keepOffClose] ([GroupPlanner.keepOffHexes]). */
    @Transient var keepOffHomes: HexArray? = null
    @Transient var keepOffVersion = -1
    @Transient var keepOffClose = IntArray(0)

    /** A save made before [homes] and [sightings] holds them as maps by id, one for each part ([OlderBandMaps]). */
    override fun olderShape() = OlderBandMaps()

    /** The records read from [old]'s maps in their order, so that [homes] and [sightings] are laid out as the maps were. */
    override fun fromOlderSave(old: OlderBandMaps) {
        for ((id, h) in old.knownHomes) homes[id] = KnownHome(h, old.knownLineage[id] ?: -1, old.homeSeen[id] ?: KnownHome.UNSEEN, old.homeOff[id] ?: Float.NaN)
        homesVersion++
        for ((id, s) in old.seenStrength) sightings[id] = SeenBand(s, old.seenDay[id] ?: continue)
    }

    /** It forgets the home of band [id] ([homes]). */
    fun forgetHome(id: Int) { homes.remove(id); homesVersion++ }
    /** A raid it is set on, if any. */
    var raid: Raid? = null
    val raidHex get() = raid?.hex ?: Hex.NONE
    /** A palisade of posts and brush round its houses, 0..1; weeks since it was last raided. */
    var palisade = 0f
    var sinceRaided = 1000
    /**
     * Its ornaments (beads of bone and shell, carved pendants, figurines), as a count, and how many of
     * them are of sea shell (gifts travel along ties, so shell from the shore reaches far inland).
     */
    var ornaments = 0f
    var exotic = 0f
    /** Person-days of building pledged it for its next week's houses and hall, by the band that sent the people ([callInLabour]); settled at the next call ([settleLabour]). */
    val labourFrom = HashMap<Int, Float>()
    /** The share of the pledged days ([labourFrom]) its building used ([BandTime.reclaim]); NaN: not yet built with. */
    var labourUsed = Float.NaN
    /** The person-days its house and hall building asked for last week and did not get ([callInLabour]). */
    var buildShort = 0f
    /** The person-days of skilled work in its ornaments ([makeCrafted]): what they are worth, as wealth held and worn. */
    var ornamentWorth = 0f
    /** The worth of [n] of its ornaments, in their share. */
    fun ornamentWorthOf(n: Float) = if (ornaments > 0f) ornamentWorth * min(1f, n / ornaments) else 0f
    /**
     * Of its ornaments, how many are of wood, hide and fibre ([OrnamentKind.soft]), which wear out faster ([SOFT_WEAR]); and
     * in whose style its ornaments were made ([artMix], trait x [STYLE_VARIANTS] + variant: each trait's share of their worth in
     * each variant, summing to 1, or all 0 for none yet), from which their strangeness to another band is read ([artStrangeness];
     * [Art.kt]). Pieces keep their makers' style as they are given on; a band's own work is in its own style.
     */
    var soft = 0f
    /**
     * For the census, since its last print ([inflation.tools.fauna.Tallies.printBands]): favours it earned by each [FavourKind],
     * new credit beyond what it owed the taker ([favoursMade]) and what settled its own debts ([favoursSettled]); and the
     * person-days of worth of the ornaments it made ([ornamentsMadeWorth]). Report only, not carried.
     */
    @Transient val favoursMade = FloatArray(FavourKind.entries.size)
    @Transient val favoursSettled = FloatArray(FavourKind.entries.size)
    @Transient var ornamentsMadeWorth = 0f
    val artMix = FloatArray(STYLE_TRAITS * STYLE_VARIANTS)
    /** Takes [n] of its ornaments, shell, soft pieces and worth among them in their shares; returns the shell ones taken. */
    @IgnorableReturnValue fun takeOrnaments(n: Float): Float {
        val share = if (ornaments > 0f) exotic / ornaments else 0f
        val shell = n * share
        if (soft > 0f) soft = max(0f, soft - n * (if (ornaments > 0f) min(1f, soft / ornaments) else 0f))
        ornamentWorth = max(0f, ornamentWorth - ornamentWorthOf(n))
        ornaments -= n; exotic -= shell; soft = min(soft, max(0f, ornaments))
        return shell
    }
    /** The herd it keeps ([ContractKind.HERDING]; saves from before it was split out kept its fields on the band). */
    @field:MovedInto("herd", "herdTame", "herdGrew", "herdPet", "herdYoung", "herdTaken") val herds = Herd(kinds)
    /**
     * Of the grain in its stores, what it reaped from sown fields and keeps to sow first, its seed corn (as its stores count
     * it; eaten last, so no more than its grain: [seedCornIn]), and the share of that from ears that hold their grain;
     * and of the rest, gathered from wild stands, the share from ears that hold their grain.
     */
    var seedCorn = 0f
    /** Where it sowed this year's crop ([Place.NONE] for nowhere) and the kg it sowed there: what it would lose by leaving (HexGroups.cropPull). */
    var sownPlace = Place.NONE
    var sownKg = 0f
    /** Of this year's crop, the kg it has still to bring in to have back as much as it sowed: kept to sow again, not ground ([HexGroups.harvestCrop]). */
    var seedKept = 0f
    /** Years since it last sowed ([HexGroups.sowGrain]), counted at its customs' week: a band with a crop sown within the year farms. */
    var sinceSowed = 0f
    /** Its people killed in raids a person a year, as it has lived them: a running sum fading over a year ([HexGroups.cultureWeek]). */
    var raidDeathRate = 0f
    var seedDomestic = 0f
    var grainDomestic = 0f
    /** Of its seed corn ([seedCorn]), the share that is pulses ([HexFood.fieldPulse]). */
    var seedPulse = 0f
    /**
     * The seed corn it means to sow next ([HexGroups.sowTarget], in its stores' units), kept back from its meals ([seedKeep]):
     * reckoned afresh each week.
     */
    var seedTarget = 0f
    /**
     * Person-days of grinding its people owe for the crop grain they ate last step ([GRIND_DAYS_PER_KG] with grinding stones):
     * ground as it is eaten, not as it is reaped, so given first of the next step's days, as the water dug for is ([planWeek]).
     */
    var grindOwed = 0f
    /** Its ways ([BandWay]), as [setWays] sets them each week from its ways' outputs: 1 each for the scaffold's way. Read through the names below. */
    val will = enumFloats<BandWay> { 1f }
    /** Its choices: how much of its stored grain it sows in autumn at its home (the scaffold: some, once it has houses). */
    val sowWill get() = will[BandWay.SOWING]
    /** How far a band with worn kit holds back from laying food by, to mend first (0 not at all, all of it from the scaffold's 1 up). */
    val mendFirst get() = will[BandWay.MENDING_FIRST].coerceIn(0f, 1f)
    /**
     * Share of a full kit below which it counts a tool worn ([worn]): [MEND_BELOW] up to the scaffold's 1, and above it more of the
     * same, mending first ever sooner (each unit of will above 1 the same share of the rest of the way to a full kit: [shareOfWill]).
     */
    val mendBelow get() = shareOfWill(max(1f, will[BandWay.MENDING_FIRST]), MEND_BELOW)
    /**
     * Its choices against the dangers (1 for each gives the scaffold's way):
     * - how far from camp its gatherers go, against today's reach: further brings more food and
     *   more ground to watch (beasts take more where the gatherers are spread thin);
     * - how closely it watches its children: adults kept by them cost hands, children left alone are
     *   easy pickings;
     * - how faithfully it keeps a fire through the night (wood to gather; the fire keeps beasts off);
     * - how readily it keeps away from bands with sickness among them (0: not at all), losing their
     *   company, news and partners.
     */
    val gatherRange get() = will[BandWay.GATHERING_RANGE]
    val childWatch get() = will[BandWay.WATCHING_CHILDREN]
    val nightFire get() = will[BandWay.NIGHT_FIRE]
    val shunSick get() = 0.5f * will[BandWay.SHUNNING_THE_SICK]
    /** How keen it is to go into country it does not know (1: the usual wariness of strange ground; 2: drawn to it). */
    val explore get() = will[BandWay.EXPLORING]
    /** The fire as it guards the camp at night: kept only as faithfully as the band chooses (a bigger fire above 1, guarding less for each log more). */
    val nightGuard get() = min(1f, fire) * moreOfWill(nightFire) * nightWood
    /** Share of the night's firewood it had this week. */
    var nightWood = 1f
    /** The hearth's firewood it fetched this week, a person a day in whole cooking fires ([fireOf]): its fire burns only as far as that goes. */
    var hearthWood = 1f
    /** Its choices: how ready it is to go raiding, and to fortify (1 the scaffold's). */
    val raidWill get() = will[BandWay.RAIDS]
    val fortifyWill get() = will[BandWay.PALISADES]
    /**
     * Its choices in dealings with other bands and with its own camp (each 1 for the scaffold's way;
     * 0 never, 2 twice as readily or as much):
     * - how much it gives: food to hungry bands it meets or that come to it, ornaments to friends;
     * - how readily it takes from a cache of another band it comes upon;
     * - how much of what it cannot carry it caches on leaving camp (the rest is left to rot);
     * - how much of its fresh meat and fish it dries with spare time;
     * - how readily it keeps young animals it catches or that follow its camp;
     * - how fully it puts up brush shelters at a new camp;
     * - how keen it is to set food before other bands and to make an appointment to meet again
     *   (above 1 even a band without the custom does; below, even one with it holds back);
     * - how readily it burns off dry grass round its camp.
     */
    val giveWill get() = will[BandWay.GIVING]
    val robWill get() = will[BandWay.TAKING_FROM_CACHES]
    val cacheWill get() = will[BandWay.CACHING]
    val dryWill get() = will[BandWay.DRYING]
    val keepWill get() = will[BandWay.KEEPING_YOUNG_ANIMALS]
    val shelterWill get() = will[BandWay.SHELTERS]
    val feastWill get() = will[BandWay.FEASTING]
    val appointWill get() = will[BandWay.APPOINTMENTS]
    val burnWill get() = will[BandWay.BURNING_OFF]
    /**
     * How keenly it lays food [t] by when it works for its stores (1 the scaffold's, as it would eat it; 0 none of its store
     * work for it, 2 twice as keen): weighed against what else it could gather, what rots and how soon is for it to learn.
     */
    fun storeWill(t: Food) = will[storeWay(t)]
    /**
     * How keenly it acts on a custom: a band that holds it as its will (1 at the default, twice as much at 2, not at all at 0),
     * one that does not only as far as its will goes above the default.
     */
    fun byCustom(holds: Boolean, will: Float) = max(0f, will - (if (holds) 0f else 1f))
    /**
     * How keenly it feasts others ([byCustom] of [Tradition.FEASTS] by its [feastWill]): at a meeting, on a big kill, and in
     * going where others are to feast them ([GroupPlanner.feastDraw]). How big a roaming band grows and how easily a settled
     * one lives together go by the custom itself, held or not ([mobileMost], [settledEase]): what holding it does to a people.
     */
    val feastKeen get() = byCustom(holds(Tradition.FEASTS), feastWill)

    /** Whether it holds hex [h] as its own: its houses, its dead, its appointment place. */
    fun claims(h: Hex, memory: PlaceMemory) = h == houseHex || h == appointHex || memory.deadAt(h) > 0f
    /** A hex it shuns after a death there, if any ([Tradition.LEAVE_DEAD]). */
    var unlucky: Unlucky? = null
    val unluckyHex get() = unlucky?.hex ?: Hex.NONE
    /** Brush shelters at its present camp, 0..1 (left behind when it moves on). */
    var shelter = 0f
    /** Its choices: how ready it is to build (1 the scaffold's: after [HOUSE_AFTER_YEARS] of a year at a camp that feeds it well). */
    val houseWill get() = will[BandWay.HOUSES]
    var atHome = false
    /** Its choices: the share of its adults out scouting rather than foraging. */
    val scoutShare get() = SCOUT_SHARE * will[BandWay.SCOUTS]
    /** Hours a night its people keep watch by turns: [WATCH_HOURS] at the scaffold's 1 (one awake at a time through the dark), as many more as its way asks. */
    val watchHours get() = WATCH_HOURS * max(0f, will[BandWay.NIGHT_WATCH])
    /** Its choices: how it ranks making each tool ([Tool]) with its spare time (the scaffold: the most worn first). */
    val makeFirst = enumFloats<Tool> { 1f }
    /**
     * How it stands with each band it has met (by the band's id), -1..1: raised by meeting in peace,
     * gifts, feasts and marriages, lowered by raids; fading unless renewed. In the order the ties were made: sums over them
     * ([wearToward]) follow it, and a hash table's own order follows its history (a loaded one is laid out afresh), so a
     * saved world carried on would add them up in another order and drift from the one that ran on.
     */
    val ties = LinkedHashMap<Int, Float>()
    /**
     * The step this band last met each other band (by group id), for how fresh a meeting is ([meetingFresh]), and whether
     * they have ever met, for the sicknesses strangers bring ([strangersAt]). Bands no longer alive are forgotten each week
     * ([forgetGone]): ids are never given again, and the map is only looked up, so this changes nothing but its size.
     */
    val lastMet = HashMap<Int, Int>()
    /** It forgets, in [lastMet], the bands not among [living] (by group id): they are dead or merged, and will never be met again. */
    fun forgetGone(living: Set<Int>) { if (lastMet.isNotEmpty()) lastMet.keys.retainAll(living) }
    /**
     * What it saw of each other band (by group id), the last time it saw it, at a meeting, a fight or watching unseen
     * ([noteSeen]): its strength then ([HexGroups.strength]) and the day ([SeenBand]). Forgotten after [SEEN_DAYS]. What its
     * stance toward that band weighs ([bandStance]) and its people's network reads ([BandInputs.SEEN]).
     */
    val sightings = HashMap<Int, SeenBand>()

    /** It saw band [id] on [day], of strength [strength] ([sightings]). */
    fun saw(id: Int, strength: Float, day: Long) {
        val s = sightings[id]
        if (s == null) sightings[id] = SeenBand(strength, day) else { s.strength = strength; s.day = day }
    }

    /** The strength it last saw band [id] at, if it saw it within [SEEN_DAYS] of [today]; else null. */
    fun seen(id: Int, today: Long): Float? {
        val s = sightings[id] ?: return null
        return if (today - s.day > SEEN_DAYS) null else s.strength
    }

    /** It forgets the bands it last saw more than [SEEN_DAYS] before [now]. */
    fun forgetSeen(now: Long) {
        val it = sightings.values.iterator()
        while (it.hasNext()) if (now - it.next().day > SEEN_DAYS) it.remove()
    }
    /**
     * What the bands it met lately told it their camps yielded ([tellYield]): each one's recent foraging yield ([recentYield])
     * and the week it was told ([newsAt], counted from the first week of year 0), the last [NEWS_KEPT]. A [Mind.PLANS] band
     * judges a fresh camp by them ([usualWork]).
     */
    val newsYield = FloatArray(NEWS_KEPT) { Float.NaN }
    val newsAt = LongArray(NEWS_KEPT)
    var newsNext = 0
    /** The loads a [Mind.PLANS] band's adults take on this week's camp move, as it chose them ([relayLoads]; NaN: as its ways have it, [carryLoads]). */
    @Transient var planLoads = Float.NaN
    fun tie(other: Int) = ties[other] ?: 0f
    /**
     * Band [by] (group [byId]) did it a wrong of [weight] (1: it raided it): its grudge against their people rises by [weight]
     * times [GRUDGE], and its tie to that band falls by [weight] times [TIE_RAID]. The one rule for every wrong: a raid, a
     * raid slipped away from, a raid stood against, a cache robbed, a sacrilege.
     */
    fun wronged(byId: Int, by: Band, weight: Float) { grudge[by.mainLineage()] += weight * GRUDGE; befriend(byId, -weight * TIE_RAID) }
    /** Band [by] made amends ([share] of its grudge against their people forgiven): kin by marriage, help in need. */
    fun amends(by: Band, share: Float) { grudge[by.mainLineage()] *= 1f - share }
    fun befriend(other: Int, by: Float) { ties[other] = (tie(other) + by * (if (by > 0f) 1f - tie(other) else 1f + tie(other))).coerceIn(-1f, 1f) }
    /**
     * Favours: what each band it has dealt with owes it (above 0) or it is owed by it (below 0), in
     * favours, an abstract unit of help: food that met a week of the helped band's needs is one favour
     * to it. Help given raises the balance, help received lowers it; it is settled only by help in
     * return, and lapses only when the other band is gone (see [helped]).
     */
    val favours = HashMap<Int, Float>()
    /** Whether its [favours] are on the log scale ([favoursOfGift], [ledgerOnScale]); a band from a save made before it holds weeks. */
    var favoursLog = false
    /** Favours it owes band [other] (0 if none). */
    fun owesTo(other: Int) = max(0f, -(favours[other] ?: 0f))
    /** Its choices: how fully it returns the favours it owes when a band it owes is hungry (1 the scaffold's: as far as the other's need goes; 0 not at all). */
    val repayWill get() = will[BandWay.REPAYING]
    /** Person-days its people had to spare this week, after getting and keeping food. */
    var spareDays = 0f
    /** The food its days at rest saved it last week, kg of its need ([restedDays]): what it reckons it need not forage for this week. */
    var restSaved = 0f
    /** Its week's time, as planned when it foraged ([BandTime]; null till then, and once the week's chores are done). */
    @Transient var week: BandTime? = null
    /** The share of its hands' days left spare, as a running mean over about a season ([SPARE_WEEKS]), once [spareSeen]: for the census only. */
    @Transient var spareMean = 0f
    @Transient var spareSeen = false
    /** How making clothes went this week ([makeTools]; null where it wanted none): for the census only. */
    @Transient var clothesMade: Tally.ClothesMade? = null
    /**
     * What its week's survival pass reckoned with ([survivalDays]), for the census only: the fire, the week's exposure odds,
     * the share of its hands' days left after the walk, and the share of the shelter it asked that it held first (below 0
     * where it asked none).
     */
    @Transient var planFire = 0f
    @Transient var planOdds = 0f
    @Transient var planLeft = 0f
    @Transient var planShelterFirst = -1f
    /** The shelters its week's survival pass would put up ([survivalDays]): what it builds to first ([putUpShelter]). Set as the week is planned. */
    @Transient var shelterAim = 0f
    /** The air and cover its survival pass reckoned the week's exposure with (for warmDiag only: [bookSqueeze]). */
    @Transient var planAir: Air? = null
    @Transient var planCover: Cover? = null
    @Transient var planSisu = 0f
    /** People-days its plan held for food and what foraging spent; held for shelter and what was left it when it built (warmDiag only). */
    @Transient var diagFoodHeld = 0f
    @Transient var diagFoodSpent = 0f
    @Transient var diagShelterHeld = 0f
    @Transient var diagShelterLeft = 0f
    /** What a whole house would have done for its week, part by part ([HouseWorth]), for the census only ([bookSqueeze]). */
    @Transient val houseWeek = enumFloats<HouseWorth>()
    /** The share of its herd its herders kept this week, as its week's plan gave them days ([herdDays]; 1 till it plans). */
    @Transient var herded = 1f
    /** What a day's foraging brings it, kg of its need, month by month: a mean over the years (below 0 till it has foraged then; [herdWorth]). */
    val forageReturn = FloatArray(Date.MONTHS_PER_YEAR) { -1f }
    /**
     * What its own crop has brought it, kg of its need, and the person-days it took (sowing, reaping and threshing, and the
     * dehusking and grinding it owes as it is eaten), each a sum with older years fading ([CROP_RETURN_YEARS]): [cropReturn].
     */
    var cropWorthSeen = 0f
    var cropDaysSeen = 0f
    /** Person-days drying and skinning would have liked last week: what they ask of this week's plan (they follow the catch). */
    var dryAsk = 0f
    var skinAsk = 0f
    /** Fresh meat and fish it dried last week, kg of its need: what its hunters reckon a kill's surplus can be kept by ([killKeeps]). */
    var driedLast = 0f
    /** Fresh meat in its stores this week beyond what it can eat before it rots, kg of its need: set before a feast on the kill ([feastOnKills]). */
    @Transient var feastMeat = 0f
    /**
     * For the viewer only, nothing in the model reads them: the ground its hunters searched in its last week of foraging
     * ([huntGround]: places and km² of each), and the share of each hex round its camp its gatherers worked ([DialSite.GATHER_RING]
     * as dialled: [RING_REACH] by its [gatherRange]). Not saved.
     */
    @Transient internal var huntSeen: HuntGround? = null
    @Transient var ringSeen = 0f
    /**
     * Its choices: how much of its effort goes to each kind of food ([FOOD_TYPES]: big game, small
     * game, carrion, bones, fruit, roots, grass seed, small finds, fish), 1 the scaffold's, with no most. Big game's
     * sets how many of its hands go hunting ([HUNTERS_SHARE] of them at 1, see [huntersShare]).
     */
    val effort = FoodEfforts()
    /** Sets its ways to the scaffold's: every effort, its store aim, its tools' order and every [BandWay] at 1 (what a ways network's 0 gives). */
    fun scaffoldWays() { effort.fill(1f); storeShare = 1f; makeFirst.fill(1f); will.fill(1f) }
    /**
     * Hides, bone and sinew from [n] of the game it killed, what each kind yields (see [Species.products]), out of the
     * [left] kg of the carcasses not eaten; returns the kg taken.
     */
    fun skin(s: Species, n: Float, left: Float): Float {
        val p = s.products; val each = p.hide + p.bone + p.sinew
        if (n <= 0f || each <= 0f || left <= 0f) return 0f
        val share = min(1f, left / (n * each))
        goods[Material.HIDE] += n * p.hide * share
        goods[Material.BONE] += n * p.bone * share
        goods[Material.SINEW] += n * p.sinew * share
        return n * each * share
    }
    /**
     * Its customs ([Tradition]), its words for things ([Language]), its descent (a share for each
     * founding lineage), how inbred its children are, its grudges against each lineage's people.
     */
    val traditions = enumBools<Tradition>()
    /**
     * What it has seen held about it, for its marks ([Tradition.mark]): of the bands it met lately, each as far as it understood
     * them, how many held each tradition ([heard]) of how many in all ([heardOf]); fading over [HEARD_YEARS] ([HexGroups.cultureWeek]).
     */
    val heard = enumFloats<Tradition>()
    var heardOf = 0f
    /** Counts band [o], understood as far as [u], among those it has met lately ([heard], [heardTotem]). */
    fun hear(o: Band, u: Float) {
        for (t in Tradition.entries) if (o.holds(t)) heard[t] += u
        heardOf += u
        val i = totemSlot(o.keptTotem)
        if (i < heardTotem.size) heardTotem[i] += u
        if (o.holds(Tradition.BURIAL)) heardBurial[o.burialWay] += u
        for (t in 0 until STYLE_TRAITS) heardStyle[t * STYLE_VARIANTS + o.style[t]] += u
        o.shownLivelihood?.let { heardLivelihood[it] += u }
    }
    /**
     * The share of the bands it met lately, itself counted as one, that hold [t] as [held] (for its marks: [conformist]).
     */
    fun heardShare(t: Tradition, held: Boolean): Float {
        val n = if (held) heard[t] else heardOf - heard[t]
        return (n + (if (holds(t) == held) 1f else 0f)) / (heardOf + 1f)
    }
    /**
     * The resident kind its people do not hunt or eat (its totem; [FaunaKind.NONE] for none), and whether it has one yet
     * (a band from a save made before totems takes its lineage's at its first week: see [ensureMarks]). Of the bands it met
     * lately, how many kept each kind as theirs, the last for none ([heardTotem], fading as [heard]). Years left that the bands
     * of its totem who meet it know it ate of it ([totemBroken]; see [keptTotem]).
     */
    var totem = FaunaKind.NONE
    /** Whether it has its totem and burial way yet ([ensureMarks]). */
    var marksChosen = false
    var heardTotem = FloatArray(totems + 1)
    var totemBroken = 0f
    /** Its totem as the bands it meets see it: none while it is known to have eaten of it. */
    val keptTotem get() = if (totemBroken > 0f) FaunaKind.NONE else totem
    /** [k]'s place in [heardTotem]: none the last. */
    fun totemSlot(k: FaunaKind) = if (k.none) heardTotem.size - 1 else k.i
    /** The share of the bands it met lately, itself counted as one, that keep [k] as their totem (for [conformist]). */
    fun heardTotemShare(k: FaunaKind): Float {
        val i = totemSlot(k)
        return ((if (i < heardTotem.size) heardTotem[i] else 0f) + (if (totem == k) 1f else 0f)) / (heardOf + 1f)
    }
    /**
     * Where it lays its dead, if it buries them ([Tradition.BURIAL]); of the burying bands it met lately, how many laid them
     * each way ([heardBurial], fading as [heard]); and the person-days its burials still ask of it ([burialOwed]: digging, and
     * carrying the dead to its ancestors, done as its customs' time allows: [GroupWorld.keepCustoms]).
     */
    var burialWay = BurialWay.AT_CAMP
    /** How it settles its quarrels ([DisputeWay]): what size it holds together to. */
    var disputeWay = DisputeWay.LEAVING
    val heardBurial = enumFloats<BurialWay>()
    var burialOwed = 0f
    /** The share of the burying bands it met lately, itself counted as one, that lay their dead as [w] (for [conformist]). */
    fun heardBurialShare(w: BurialWay) = (heardBurial[w] + (if (burialWay == w) 1f else 0f)) / (heardBurial.sum() + 1f)
    /**
     * Its style ([STYLE_TRAITS] marks of no use, each one of [STYLE_VARIANTS] variants: the shape of its points, the pattern
     * of its beads, the weave of its baskets, how it paints itself), drawn for its founding lineage ([styleAt]) and copied
     * from the bands it meets, the more readily the more of them it has seen hold it ([conformist], [CultureMeetings]); now
     * and then a band changes one of its own ([STYLE_DRIFT]). Nothing reads it but the observer: styles are what an
     * archaeologist draws cultures by. [heardStyle]: of the bands it met lately, how many held each variant of each trait
     * (trait x [STYLE_VARIANTS] + variant), fading as [heard]. [styleChosen]: drawn yet (a band of a world saved before styles
     * draws its own when it next reckons its marks, [ensureMarks]).
     */
    val style = IntArray(STYLE_TRAITS)
    val heardStyle = FloatArray(STYLE_TRAITS * STYLE_VARIANTS)
    var styleChosen = false
    /** The share of the bands it met lately, itself counted as one, that hold variant [v] of style trait [t] (for [conformist]). */
    fun heardStyleShare(t: Int, v: Int): Float {
        var all = 0f
        for (k in 0 until STYLE_VARIANTS) all += heardStyle[t * STYLE_VARIANTS + k]
        return (heardStyle[t * STYLE_VARIANTS + v] + (if (style[t] == v) 1f else 0f)) / (all + 1f)
    }
    /**
     * Gives a band without its marks yet ([marksChosen]) its lineage's totem (among the first [totems] resident kinds,
     * [HexFauna.totemKinds]) and burial way, and room to hear of every one.
     */
    fun ensureMarks(totems: Int) {
        if (heardTotem.size != totems + 1) heardTotem = FloatArray(totems + 1)
        if (!livelihoodChosen) { heldLivelihood = livelihood(); livelihoodHold = livelihoodHoldAt(mainLineage()); livelihoodChosen = true }
        if (!styleChosen) { val l = mainLineage(); for (t in 0 until STYLE_TRAITS) style[t] = styleAt(l, t); styleChosen = true }
        if (marksChosen) return
        totem = totemAt(mainLineage(), totems); burialWay = burialWayAt(mainLineage()); marksChosen = true
    }
    /**
     * The way of life it holds itself to: what its people say they are ("we are foragers"), which need not be how it lives
     * now ([livelihood]). Founders hold foraging, villages and herders started with the world farming and herding; a band
     * from a save made before it holds how it lives at its first week ([ensureMarks], [livelihoodChosen]). [livelihoodHold]: how
     * firmly, 0 to 1, the same for a lineage's founders ([livelihoodHoldAt]). [livedOther]: years it has lived otherwise since
     * it last lived as it holds; once they pass [livelihoodHold] times [LIVELIHOOD_YEARS] it comes to hold how it lives
     * ([HexGroups.cultureWeek]): a band that holds loosely takes to a new way at once, one that holds firmly only after a
     * generation of living it.
     */
    var heldLivelihood = Livelihood.FORAGING
    var livelihoodHold = 0f
    var livedOther = 0f
    var livelihoodChosen = false
    /**
     * Its way of life as the bands it meets see it: the one it holds while it lives so, none while it lives otherwise (as a
     * band that ate of its totem is seen to keep none: [keptTotem]). Of the bands it met lately, how many showed each
     * ([heardLivelihood], fading as [heard]).
     */
    val shownLivelihood: Livelihood? get() = heldLivelihood.takeIf { livelihood() == it }
    val heardLivelihood = enumFloats<Livelihood>()
    /** The share of the bands it met lately, itself counted as one, that showed [l] as their way of life (for [conformist]). */
    fun heardLivelihoodShare(l: Livelihood) = (heardLivelihood[l] + (if (heldLivelihood == l) 1f else 0f)) / (heardOf + 1f)
    val words = IntArray(Language.CONCEPTS)
    val lineage = FloatArray(LINEAGES)
    var inbred = 0.02f
    val grudge = FloatArray(LINEAGES)
    /** Of its adults, the elders: past bearing children, helping their daughters raise theirs. */
    var elders = 0
    /**
     * Of its adults not yet elders, how many are in the second and third of the three equal spans of
     * adult life (the rest are in the first): adults age through them in turn, so becoming an elder
     * comes at a fairly steady age, not at random.
     */
    val ageStage = AgeSpans.none()
    /** The dogs it keeps ([ContractKind.COMPANION]; saves from before they were split out kept their fields on the band). */
    @field:MovedInto("kept", "dogShare") val dogs = Dogs(Catalogue.all.size)
    /** The country it knows, a bit for each hex: walked, seen from where it walked, or told of by bands it understands. */
    var known = LongArray(0)

    fun knows(h: Hex) = h.i / 64 < known.size && (known[h.i / 64] ushr (h.i % 64)) and 1L == 1L
    fun learn(h: Hex, size: Int) {
        if (known.size * 64 < size) known = known.copyOf((size + 63) / 64)
        val w = known[h.i / 64]; val now = w or (1L shl (h.i % 64))
        if (now != w) { known[h.i / 64] = now; knownStamp++ }
    }
    /** Hex [h] fades from the country it knows. */
    fun forget(h: Hex) { if (knows(h)) { known[h.i / 64] = known[h.i / 64] and (1L shl (h.i % 64)).inv(); knownStamp++ } }
    /** Counts the changes to [known] ([learn], [forget], merging): what a reckoning from the known country checks it against ([KnownSources]). */
    @Transient internal var knownStamp = 0
    /** The sources of the traded goods it knows, as of a [knownStamp] ([HexGroups.knownSources]). Not saved. */
    @Transient internal var knownSources: KnownSources? = null

    /**
     * Its rites: for each month, the place it holds sacred then (-1: none) — the graves of its dead, where
     * bands gather, far landmarks it walked to or was told of (see [riteWeek]). Handed down whole to bands
     * that split off, taken up from bands met, now and then let go: customs that mark a band's line. They
     * do not draw its moves: a trip to a rite's site will be an action the band chooses.
     */
    val rite = IntArray(12) { -1 }
    /** How strongly its people hold to their rites (0: not at all; see [inflation.Tuning.riteFounderMax]). */
    var riteStrength = 0f
    /**
     * The person-days its rites still ask of it ([riteOwed]: [RITE_DAYS] an adult for each rite held, done as its customs'
     * time allows after its burials, [GroupWorld.keepCustoms], in the rite's month only), and the month, counted from the world's start, it last held
     * one ([riteHeld]), so that a rite is owed once in its month.
     */
    var riteOwed = 0f
    var riteHeld = -1L
    /** The site of the rite its days are owed to ([riteOwed]), held once they are given; -1: none under way. */
    var riteDue = -1
    /** The month, counted from the world's start, it last held a rite to the end (-1: never). */
    var riteKept = -1L
    /** Whether its people walk to the site for the rite under way: a far site ([CONTACT_KM] on) at most once a year and not in a lean month, else it holds the rite at its camp ([HexGroups.riteWeek]). */
    var riteTrip = true
    /** The year it last walked to a far rite site ([riteTrip]); -1: never. */
    var farRiteYear = -1L
    /**
     * What the rite under way asked of it at its month's start ([riteAsked], person-days), and the days of that month it
     * gave to neither its needs nor its customs ([riteSpare]): what it could have given the rite and gave to other work.
     */
    var riteAsked = 0f
    var riteSpare = 0f
    /**
     * Its belief is its rites as a whole: the years it has kept them ([beliefYears], its weight: the older, the more strain
     * it bears), and the strain of rites it held back from ([strain]: up to one a rite cut short, as far as the days it
     * did not give went to other work than its needs; easing in weeks it eats its fill): one of the quarrels that split a
     * band, the more the nearer it is to what the belief bears ([strainBorne]; see [HexGroups.maxSize]).
     */
    var beliefYears = 0f
    var strain = 0f
    /**
     * The omen it remembers ([GroupWorld.omen]): the place, month and year of a salient event and how many times what it
     * is used to it was ([omenWeight], fading); -1: none. And its usual deaths a week a head ([deathsUsual], over about a year).
     * And its spells of want: the steps on end it has lived on its reserves so far ([wantSteps]), one just ended and not yet
     * reckoned ([wantBroke], 0: none), and how long such a spell usually is for it ([wantUsual], half the last, half before).
     */
    var omenPlace = -1
    var omenMonth = 0
    var omenYear = 0L
    var omenWeight = 0f
    var deathsUsual = 0f
    var wantSteps = 0
    var wantBroke = 0
    var wantUsual = 0f
    /** How it chooses ([Mind]: the forager's way or the planning kind's, slot by slot). Handed down whole at a split; a band never joins one of the other mind at a meeting. */
    var mind = Mind.NETS
    /**
     * The shares of its people that foresaw each [ForeseenBin] of deaths ([HexGroup.foreseen]) in each of the last
     * [FORESEEN_WEEKS] weeks, a ring of weeks from [foreseenAt] ([ForeseenBin.entries] a week; all 0 for a week before it
     * foresaw): the census books its deaths against what its people foresaw in the year before them ([bookCalibration]).
     * A band that joins it brings its own, blended by adults ([absorb]): its people die by what they foresaw, not by what
     * the band they joined did. (Before, a joining band's were lost, and starving bands are the ones that join others.)
     */
    val foreseenShares = FloatArray(FORESEEN_WEEKS * ForeseenBin.entries.size)
    var foreseenAt = 0
    /** The strain its belief bears before part of the band breaks from it. */
    fun strainBorne() = STRAIN_SPLIT * (1f + beliefYears / BELIEF_AGE_YEARS)
    /** Gives up its belief: its rites, its hold on them and what they asked of it (the part of a band that broke away). */
    fun dropBelief() {
        rite.fill(-1); riteStrength = 0f; beliefYears = 0f; strain = 0f; riteOwed = 0f; riteAsked = 0f; riteSpare = 0f; riteDue = -1; omenPlace = -1; omenWeight = 0f
    }

    fun holds(t: Tradition) = traditions[t]
    fun mainLineage(): Int { var best = 0; for (i in lineage.indices) if (lineage[i] > lineage[best]) best = i; return best }

    /**
     * A band splitting off it, [o] (made fresh), with [adults] of its adults; [stay] adults remain with it,
     * and the two share out by heads at [share] (the new band's): the new band takes along everything
     * it knew and believed, its descent and its grudges, a share of its goods, ornaments, kept animals,
     * elders and ages, and its practised people go one way or the other (drawn from [r]); [copied] has the
     * new band before anything is shared out (its customs drift as they are handed down). Each field's
     * rule is in [CARRY].
     */
    /** Word between two bands of where each did better this month: the poorer memory takes the better one's place. */
    fun shareSeasons(o: Band) {
        for (m in 0 until 12) {
            if (o.seasonQ[m] > seasonQ[m] + 0.1f && o.seasonPlace[m] >= 0) {
                seasonPlace[m] = o.seasonPlace[m]
                seasonQ[m] = 0.5f * (seasonQ[m] + o.seasonQ[m])
            }
            else if (seasonQ[m] > o.seasonQ[m] + 0.1f && seasonPlace[m] >= 0) {
                o.seasonPlace[m] = seasonPlace[m]
                o.seasonQ[m] = 0.5f * (seasonQ[m] + o.seasonQ[m])
            }
        }
    }

    /**
     * The rest of what [splitInto] copies to the new band [o] ([OnSplit.COPIED] in [CARRY]), apart to keep [splitInto] under the
     * JIT's method size: its running means of how long it keeps a camp, its weanlings' food, its water and its days' returns,
     * what it saw of other bands, and last week's lean food and salt.
     */
    private fun copyRest(o: Band) {
        o.stayWeeks = stayWeeks; o.weaningFood = weaningFood; o.mothersEase = mothersEase; o.waterShort = waterShort; o.leanLost = leanLost; o.sodiumShort = sodiumShort
        for ((id, s) in sightings) o.sightings[id] = s.copy()
        forageReturn.copyInto(o.forageReturn); o.cropWorthSeen = cropWorthSeen; o.cropDaysSeen = cropDaysSeen
    }

    fun splitInto(o: Band, adults: Int, stay: Int, share: Float, r: Random, copied: (Band) -> Unit) {
        o.ties.clear(); o.ties.putAll(ties); o.appointment = appointment
        o.houseHex = houseHex; o.house = house; o.drivenFrom = drivenFrom; o.drivenBy = drivenBy; o.homeEarth = homeEarth; o.homeWalls = homeWalls; o.homeGroundC = homeGroundC; o.palisade = palisade
        o.houseLives = houseLives; o.houseFood = houseFood; foodFrom.copyInto(o.foodFrom); o.fishPull = fishPull; o.weirFood = weirFood; o.weirTend = weirTend; toolWork.copyInto(o.toolWork); heldShare.copyInto(o.heldShare); monthSupply.copyInto(o.monthSupply); monthSupplySq.copyInto(o.monthSupplySq); o.supplyMonth = supplyMonth; o.supplySum = supplySum; o.supplyWeeks = supplyWeeks; o.larderSeen = larderSeen; weekSupply.copyInto(o.weekSupply); weekYield.copyInto(o.weekYield); weekWarmth.copyInto(o.weekWarmth); weekMoved.copyInto(o.weekMoved); freeShare.copyInto(o.freeShare); o.leanDays = leanDays; o.fatLow = fatLow; o.unevenness = unevenness
        o.seedDomestic = seedDomestic; o.seedPulse = seedPulse; o.grainDomestic = grainDomestic; o.seedCorn = seedCorn * share; seedCorn -= o.seedCorn; o.sinceRaided = sinceRaided; o.sisu = sisu
        for ((id, k) in homes) o.homes[id] = k.copy()
        o.homesVersion++; o.lastMet.putAll(lastMet); newsYield.copyInto(o.newsYield); newsAt.copyInto(o.newsAt); o.newsNext = newsNext
        skills.copyInto(o.skills)
        knowsSkill.copyInto(o.knowsSkill)
        sick.copyInto(o.sick)
        immune.copyInto(o.immune)
        o.hurt = hurt
        o.lame = lame
        holders.copyInto(o.holders)
        lastUsed.copyInto(o.lastUsed)
        seasonPlace.copyInto(o.seasonPlace); seasonQ.copyInto(o.seasonQ)
        o.weeks = weeks
        plants.copyInto(o.plants)
        o.fire = fire
        kit.copyInto(o.kit)
        knows.copyInto(o.knows)
        fine.copyInto(o.fine); glassy.copyInto(o.glassy); o.favoursLog = favoursLog
        made.copyInto(o.made)
        o.salted = salted; o.dryDepth = dryDepth; o.pests = pests
        o.sodiumWant = sodiumWant; o.saltWantStep = saltWantStep * share; saltWantStep -= o.saltWantStep
        o.renown = renown
        rite.copyInto(o.rite); o.riteStrength = riteStrength; o.riteHeld = riteHeld; o.riteKept = riteKept; o.farRiteYear = farRiteYear; o.beliefYears = beliefYears; o.strain = strain
        o.omenPlace = omenPlace; o.omenMonth = omenMonth; o.omenYear = omenYear; o.omenWeight = omenWeight; o.deathsUsual = deathsUsual; o.wantSteps = wantSteps; o.wantBroke = wantBroke; o.wantUsual = wantUsual; o.mind = mind; foreseenShares.copyInto(o.foreseenShares); o.foreseenAt = foreseenAt
        warn.copyInto(o.warn); o.warnAt = warnAt
        traditions.copyInto(o.traditions); heard.copyInto(o.heard); o.heardOf = heardOf
        o.totem = totem; o.marksChosen = marksChosen; o.heardTotem = heardTotem.copyOf(); o.totemBroken = totemBroken
        o.raidDeathRate = raidDeathRate; o.heldLivelihood = heldLivelihood; o.livelihoodHold = livelihoodHold; o.livedOther = livedOther; o.livelihoodChosen = livelihoodChosen; heardLivelihood.copyInto(o.heardLivelihood)
        o.burialWay = burialWay; o.disputeWay = disputeWay; heardBurial.copyInto(o.heardBurial); style.copyInto(o.style); heardStyle.copyInto(o.heardStyle); o.styleChosen = styleChosen; words.copyInto(o.words); lineage.copyInto(o.lineage); grudge.copyInto(o.grudge)
        o.inbred = inbred; o.campWeeks = campWeeks; o.groundFrom = groundFrom; o.campPlace = campPlace; o.homeTime = homeTime; o.known = known.copyOf()
        copyRest(o)
        copied(o)
        // (Its kept animals go by their contracts' own rules.)
        dogs.splitInto(o.dogs, share)
        herds.splitInto(o.herds, share)
        for (m in Material.entries) { o.goods[m] = goods[m] * share; goods[m] -= o.goods[m] }
        for (t in Tool.entries) { o.spare[t] = spare[t] * share; spare[t] -= o.spare[t] }
        o.ornaments = ornaments * share; ornaments -= o.ornaments; o.exotic = exotic * share; exotic -= o.exotic
        o.ornamentWorth = ornamentWorth * share; ornamentWorth -= o.ornamentWorth
        o.soft = soft * share; soft -= o.soft; artMix.copyInto(o.artMix)
        o.elders = elders * adults / (stay + adults).coerceAtLeast(1); elders -= o.elders
        // Its practised people go one way or the other: a craft held by one or two may go wholly with either half.
        val go = adults.toFloat() / (stay + adults).coerceAtLeast(1)
        for (i in Skill.entries) if (holders[i] > 0f) {
            val held = holders[i].toInt() + (if (r.nextFloat() < holders[i] - holders[i].toInt()) 1 else 0)
            val took = binomial(held, go, r).toFloat(); o.holders[i] = took; holders[i] = max(0f, holders[i] - took)
        }
        o.lastAdults = adults; lastAdults = stay
        for (i in ageStage.a.indices) { o.ageStage.a[i] = ageStage.a[i] * adults / (stay + adults).coerceAtLeast(1); ageStage.a[i] -= o.ageStage.a[i] }
    }

    /**
     * Band [b] (of [bAdults] adults, [w] of the adults of the two) joins this one: the best of what either
     * knew, its goods and kept animals added, kit, descent and inbreeding blended by adults, its dried food's
     * salting by the dried food each held ([dried] and [bDried], kg), its grain's by the seed each held ([seed],
     * [bSeed]); its herd, ornaments and exotic goods added, the herd's tameness blended by the animals, its
     * sick, immune, hurt and lame blended by adults. [id] and [bId] are the two bands' ids.
     * Each field's rule is in [CARRY].
     */
    fun absorb(b: Band, bAdults: Int, w: Float, dried: Float, bDried: Float, seed: Float, bSeed: Float, id: Int, bId: Int) {
        val a = this
        for (i in Skill.entries) a.skills[i] = max(a.skills[i], b.skills[i])
        for (i in Skill.entries) a.holders[i] = max(0f, a.holders[i]) + max(0f, b.holders[i])
        a.lastAdults += bAdults
        for (i in Skill.entries) a.knowsSkill[i] = a.knowsSkill[i] || b.knowsSkill[i]
        for (i in Biome.entries) a.plants[i] = max(a.plants[i], b.plants[i])
        for (i in Tool.entries) {
            val ka = a.kit[i] * (1f - w)
            val kb = b.kit[i] * w
            if (ka + kb > 0f) a.fine[i] = weightedMean(a.fine[i], ka, b.fine[i], kb)
            if (ka + kb > 0f && (a.glassy[i] > 0f || b.glassy[i] > 0f)) a.glassy[i] = weightedMean(a.glassy[i], ka, b.glassy[i], kb)
            if (ka + kb > 0f) a.made[i] = weightedMean(a.made[i], ka, b.made[i], kb)
            a.kit[i] += w * (b.kit[i] - a.kit[i])
        }
        a.sodiumWant += w * (b.sodiumWant - a.sodiumWant); a.saltWantStep += b.saltWantStep
        if (dried + bDried > 0f) a.salted = weightedMean(a.salted, dried, b.salted, bDried)
        if (dried + bDried > 0f) a.dryDepth = weightedMean(a.dryDepth, dried, b.dryDepth, bDried)
        if (dried + seed + bDried + bSeed > 0f) a.pests = weightedMean(a.pests, dried + seed, b.pests, bDried + bSeed)
        // (Seed corn blended by the seed corn each held, the rest of the grain by the rest.)
        val corn = min(a.seedCorn, seed); val bCorn = min(b.seedCorn, bSeed)
        if (corn + bCorn > 0f) a.seedDomestic = weightedMean(a.seedDomestic, corn, b.seedDomestic, bCorn)
        if (corn + bCorn > 0f) a.seedPulse = weightedMean(a.seedPulse, corn, b.seedPulse, bCorn)
        val wild = seed - corn; val bWild = bSeed - bCorn
        if (wild + bWild > 0f) a.grainDomestic = weightedMean(a.grainDomestic, wild, b.grainDomestic, bWild)
        a.seedCorn = corn + bCorn
        for (i in Illness.entries) { a.sick[i] += w * (b.sick[i] - a.sick[i]); a.immune[i] += w * (b.immune[i] - a.immune[i]) }
        a.hurt += w * (b.hurt - a.hurt); a.lame += w * (b.lame - a.lame)
        // (What their people foresaw, week by week back: by adults, so the deaths to come are booked by who foresaw what.)
        val bins = ForeseenBin.entries.size
        for (j in 0 until FORESEEN_WEEKS) {
            val ia = Math.floorMod(a.foreseenAt - 1 - j, FORESEEN_WEEKS) * bins; val ib = Math.floorMod(b.foreseenAt - 1 - j, FORESEEN_WEEKS) * bins
            for (i in 0 until bins) a.foreseenShares[ia + i] += w * (b.foreseenShares[ib + i] - a.foreseenShares[ia + i])
        }
        // (And what they foresaw of the week's deaths, for the census: [blendWarning].)
        blendWarning(a, b, w)
        // (Its larder as last seen, a person's days: the two larders are put together, so near enough the two blended.)
        a.larderSeen += w * (b.larderSeen - a.larderSeen)
        // (In whose style their ornaments were made: blended by their worth, before the worth is added.)
        b.ensureArt(); a.blendArt(b.artMix, a.ornamentWorth, b.ornamentWorth)
        a.ornaments += b.ornaments; a.exotic += b.exotic; a.ornamentWorth += b.ornamentWorth; a.soft += b.soft
        for ((k, v) in b.labourFrom) a.labourFrom.merge(k, v, Float::plus)
        a.herds.absorb(b.herds)
        a.renown = max(a.renown, b.renown)
        // (Of two leaders, the one with the greater standing leads, with the line it came down.)
        if (b.lead > a.lead) a.leadHeirs = b.leadHeirs
        a.lead = max(a.lead, b.lead)
        a.raidDeathRate += w * (b.raidDeathRate - a.raidDeathRate)
        for (i in Tool.entries) a.knows[i] = a.knows[i] || b.knows[i]
        for (i in a.lineage.indices) a.lineage[i] += w * (b.lineage[i] - a.lineage[i])
        for (i in a.grudge.indices) a.grudge[i] = max(a.grudge[i], b.grudge[i])
        for (t in Tradition.entries) a.heard[t] += b.heard[t]
        a.heardOf += b.heardOf
        for (i in 0 until min(a.heardTotem.size, b.heardTotem.size)) a.heardTotem[i] += b.heardTotem[i]
        for (way in BurialWay.entries) a.heardBurial[way] += b.heardBurial[way]
        for (i in a.heardStyle.indices) a.heardStyle[i] += b.heardStyle[i]
        a.burialOwed += b.burialOwed
        a.riteOwed += b.riteOwed; a.riteAsked += b.riteAsked; a.riteSpare += b.riteSpare; a.visitOwed += b.visitOwed; a.labourOwed += b.labourOwed
        for ((k, v) in b.ties) if (k != id) a.ties[k] = max(a.tie(k), v)
        a.ties.remove(bId)
        for ((k, v) in b.favours) if (k != id) a.favours.merge(k, v, Float::plus)
        a.favoursLog = a.favoursLog || b.favoursLog
        a.favours.remove(bId)
        for (i in Material.entries) a.goods[i] += b.goods[i]
        for (t in Tool.entries) a.spare[t] += b.spare[t]
        if (a.known.size < b.known.size) a.known = a.known.copyOf(b.known.size)
        for (i in b.known.indices) a.known[i] = a.known[i] or b.known[i]
        a.knownStamp++
        a.dogs.absorb(b.dogs)
        a.inbred += w * (b.inbred - a.inbred); a.elders += b.elders
        a.unevenness += w * (b.unevenness - a.unevenness)
        a.sisu += w * (b.sisu - a.sisu)
        for (i in a.ageStage.a.indices) a.ageStage.a[i] += b.ageStage.a[i]
        absorbRest(b, w)
    }

    /** The rest of what [absorb] carries from the joining band [b] ([CARRY]), apart to keep [absorb] under the JIT's method size. */
    private fun absorbRest(b: Band, w: Float) {
        for (l in Livelihood.entries) heardLivelihood[l] += b.heardLivelihood[l]
        walkOwed += b.walkOwed
        leanLost += w * (b.leanLost - leanLost); sodiumShort += w * (b.sodiumShort - sodiumShort)
    }

    /** How well the band does at [s], against a master: from the skill's floor untrained to 1 (see [Skill]). */
    fun skill(s: Skill) = s.floor + (1f - s.floor) * skills[s]
    /** How well it does at a kind of work, by the best of the variants it knows. */
    fun skill(d: Domain) = Skill.of(d).maxOf { if (knowsSkill[it]) skill(it) * it.gain else 0f }
    /**
     * What it knows of the plants of each kind of country ([Biome]), 0..1: which are
     * food, where and when they are found, and how to make them safe. Learned by gathering there and
     * from partners; on strange ground people find little and risk the wrong plants.
     */
    val plants = enumFloats<Biome>()
    /** Its fire this week: the share of the week it was lit, times the wood it burnt a person a day in whole cooking fires ([HEARTH_WOOD]). Cooks at 1; a bigger fire only warms more. */
    var fire = 0f
    /**
     * How much longer than an ordinary practised forager (bands start at [START_CRAFT]) it takes over
     * each kilo of [f]'s food: finding, catching, digging and making it ready. [know] is how well it
     * knows the plants there, against a band in its own country.
     */
    fun slowness(f: Skill, know: Float = KNOW_AT_HOME) = (f.floor + (1f - f.floor) * START_CRAFT) / skill(f) * (KNOW_AT_HOME / know)
    /**
     * How much more of a kilo of plant food of food type [t] its cooking makes good (1 roasting): earth
     * ovens for roots, gruel boiled with hot stones for seed and grain. Nothing cooks without fire.
     */
    fun cookValue(t: Food): Float {
        if (fire <= 0f) return 1f
        val v = when (t) {
            Food.ROOTS -> if (knowsSkill[Skill.EARTH_OVEN]) EARTH_OVEN_GAIN * skill(Skill.EARTH_OVEN) else 0f
            Food.SEED, Food.GRAIN -> if (knowsSkill[Skill.STONE_BOILING]) GRUEL_GAIN * skill(Skill.STONE_BOILING) * max(has(Tool.BASKET), 0.5f) else 0f
            else -> 0f
        }
        return 1f + fire * v
    }
    /** Whether it can make food of bitter mast, acorns leached in running water or a sand basin: if it knows how and has water by it. */
    fun leachesMast(water: Boolean) = knowsSkill[Skill.LEACHING] && water
    /**
     * Food a band makes of the bitter and poisonous plants beside each kilo of plants it finds palatable
     * where the edible share of the plants is [palatable], kg: none unless it knows how to leach them and
     * has baskets and water.
     */
    fun detoxExtra(palatable: Float, water: Boolean): Float =
        if (!knowsSkill[Skill.LEACHING] || !water) 0f
        else min(1f, LEACH_SHARE * skill(Skill.LEACHING) * has(Tool.BASKET) * (1f - palatable) / palatable.coerceAtLeast(0.1f))
    fun practise(s: Skill, rate: Float = s.practice) {
        // (A step of several ticks is that many weeks of practice: the gains compound, see [stepTicks].)
        val a = rate * learning / s.complexity * toolsFor(s)
        skills[s] += (if (stepTicks == 1) a else 1f - (1f - a.coerceIn(0f, 1f)).pow(stepTicks)) * (1f - skills[s])
        lastUsed[s] = weeks
    }
    /**
     * How far a band can practise [s] with the tools it has: a hunter without spear or bow, a fisher
     * without a fish spear, traps or nets, a snarer without cords or a bow for birds, a cook without
     * tight baskets learns little of the craft (a little, at best, by watching and making do). (Fish are
     * speared and trapped in baskets and weirs as well as netted; shellfish want no tools at all.)
     */
    fun toolsFor(s: Skill) = when (s) {
        Skill.HUNT, Skill.STALK -> max(TOOLLESS, max(has(Tool.SPEAR), has(Tool.BOW)))
        Skill.FISH -> max(TOOLLESS, max(has(Tool.NET), max(has(Tool.SPEAR), has(Tool.BASKET))))
        Skill.SMALL_GAME -> max(TOOLLESS, max(has(Tool.NET), has(Tool.BOW)))
        Skill.STONE_BOILING, Skill.LEACHING -> max(TOOLLESS, has(Tool.BASKET))
        Skill.PADDLING -> max(TOOLLESS, has(Tool.BOAT))
        else -> 1f
    }
    /** How fast its practice teaches it, against a start band's: good teachers bring the young on faster. */
    val learning get() = edge(Skill.SHOWING)
    /** How well it makes [t]: by the best way of its craft it knows (blades and microliths beat plain flakes). */
    fun makeSkill(t: Tool) = skill(t.skill.domain)
    /** How well it makes [t], 0..1: [makeSkill] against a start band's skill at the craft (its [Skill.ref] level); at or above that, 1. */
    fun makeQuality(t: Tool): Float {
        val ref = t.skill.floor + (1f - t.skill.floor) * t.skill.ref
        return if (ref <= 0f) 1f else min(1f, makeSkill(t) / ref)
    }
    /** The way of its craft it uses for [t]. */
    fun makeWay(t: Tool) = Skill.of(t.skill.domain).filter { knowsSkill[it] }.maxByOrNull { skill(it) * it.gain } ?: t.skill
    fun has(t: Tool) = kit[t]
    /** Whether any tool it knows is worn below [below] of a full kit (as far as its way of mending first goes: [mendBelow]). */
    fun worn(below: Float = mendBelow) = Tool.entries.any { knows[it] && kit[it] < below }

    /** How its weapons, hunting skill and dogs do against [prey], against an ordinary armed, practised band without dogs (1). */
    fun huntEdge(prey: Species, tuning: Tuning) =
        PURSUIT_KILLS * skill(Skill.HUNT) * edge(Skill.STALK) * (WEAPONLESS + (1f - WEAPONLESS) * has(Tool.SPEAR) * serveOfMake(Tool.SPEAR, fine[Tool.SPEAR], made[Tool.SPEAR], tuning, glassy[Tool.SPEAR]) +
            BOW_GAIN * has(Tool.BOW) * serveOfMake(Tool.BOW, fine[Tool.BOW], made[Tool.BOW], tuning, glassy[Tool.BOW]) * min(1f, prey.speedKmh / 70f)) *
            (1f + DOG_HUNT * dogs.dogShare * max(0f, 1f - prey.massKg / DOG_PREY_KG))


    /** Its people's fighting weight per kg: with spears and bows lions and hyenas give way; without, they are no match. */
    fun ferocity(s: Species) = s.ferocity * (WEAPONLESS + (1f - WEAPONLESS) * has(Tool.SPEAR) + 0.5f * has(Tool.BOW))

    /** How much more seed its sickles reap, as well as their stone cuts. */
    fun sickleGain(tuning: Tuning) = SICKLE_GAIN * has(Tool.SICKLE) * serveOfMake(Tool.SICKLE, fine[Tool.SICKLE], made[Tool.SICKLE], tuning, glassy[Tool.SICKLE])

    /**
     * Gathering: the most of a plant food's stock in a place it can take in a week (a tick; over a step of several, that share
     * of what is left each tick, [GroupWorld.overTicks]), by its skill. (Its tools do not raise it:
     * a basket carries more a trip and a sickle reaps faster, in the
     * days a kilo takes ([PLANT_HANDLING_DAYS_PER_KG], [reapDaysPerKg]); counted here as well, they were counted twice.
     * Harlan reaped wild einkorn at about 2 kg an hour by hand and 2.5 with a stone sickle: a speedup.)
     */
    fun gatherShare(): Float = min(0.9f, GATHER_SHARE * skill(Skill.GATHER))

    /** Small game and fish: snare lines and nets, in practised hands. */
    fun snares() = (1f + NET_GAIN * has(Tool.NET)) * skill(Skill.SMALL_GAME)
    /** Fishing: nets, in practised hands, and boats that take them out past the shore ([BOAT_FISH_GAIN]). */
    fun fishing() = (1f + NET_GAIN * has(Tool.NET)) / (1f + NET_GAIN) * skill(Skill.FISH) * (1f + BOAT_FISH_GAIN * boating())
    /**
     * How well it goes by water, 0..1: its boats (as far as it has them for all), as well as they were made, in hands as
     * practised as its paddlers' ([Skill.PADDLING]). Each a dial (Olli 2026-11-21).
     */
    fun boating() = if (kit[Tool.BOAT] <= 0f) 0f else min(1f, kit[Tool.BOAT]) * made[Tool.BOAT] * skill(Skill.PADDLING)

    /** How much more (above 1) or less a skill's work leaves undone than a start band's: the sick die, infants are lost. */
    fun lapse(s: Skill) = (s.floor + (1f - s.floor) * s.ref) / skill(s)
    /** As [lapse], for a kind of work done by the best way it knows of it ([skill]): against the start level of its first way. */
    fun lapse(d: Domain) = Skill.of(d).first().let { s -> (s.floor + (1f - s.floor) * s.ref) / skill(d).coerceAtLeast(s.floor) }
    /** How much better (above 1) or worse it does at [s] than a start band. */
    fun edge(s: Skill) = 1f / lapse(s)
    /** The insulation of the clothes its people wear by day, clo: a whole kit at [CLOTHES_CLO], as well sewn as its hands sew. */
    fun clothesClo(clothes: Float = has(Tool.CLOTHES)) = CLOTHES_CLO * clothes * skill(Skill.SEWING)
    /** How far houses shelter it where it is: its home's, at home. */
    /** The share of a whole house it lives under: its houses as they stand, for the share of its time it camps at home ([spread]; all of it before it has one). */
    fun homeShelter() = if (atHome) house * (if (spreadHex >= 0) spread.home else 1f) else 0f
    /** How much warmer than [t] °C outside its houses keep: by the wood their hearths burn ([fire], [FIRE_HOUSE_KG_C]), and the ground's warmth through sunken walls. */
    fun houseWarmC(t: Float, fire: Float = 1f) = fire * HEARTH_WOOD / FIRE_HOUSE_KG_C + homeEarth * max(0f, homeGroundC - t)
    /** What it has against the cold at [t] °C with a fire of [fire] and houses sheltering it as far as [home] ([BodyHeat]), in a kit of [clothes]. */
    fun cover(t: Float, fire: Float, home: Float, shelter: Float = this.shelter, clothes: Float = has(Tool.CLOTHES)) =
        Cover(clothesClo(clothes), fire, shelter, home, houseWarmC(t, fire))
    /**
     * Its week of [days] in [air] with a fire of [fire] and houses sheltering it as far as [home], by its people's body heat
     * ([BodyHeat]): the food keeping warm takes, and the deaths of exposure. Fur clothes, robes at night, a fire, a shelter
     * with its bedding or a house keep people alive in deep cold; the naked die of exposure in a night a few degrees above
     * freezing, wet and windy.
     */
    fun warmth(air: Air, fire: Float, home: Float, days: Int, shelter: Float = this.shelter, clothes: Float = has(Tool.CLOTHES)) =
        BodyHeat.week(air, cover(air.meanC, fire, home, shelter, clothes), days, sisu)

    companion object {
        /**
         * How each of a band's fields goes when it splits ([splitInto]) and when another band joins it
         * ([absorb]), as the code does it; BandCarryTest fails when a field is missing here, so that every
         * new field's rule is chosen, not fallen into.
         */
        val CARRY: Map<String, Pair<OnSplit, OnJoin>> by lazy { carryRules() }

        /**
         * A band starting out in country it knows, founded at ([x], [y]) km: practised at what the
         * country offers, with a basic kit, and the descent, words and customs of its country.
         */
        fun start(kinds: Int, totems: Int, nearWater: Boolean, x: Double, y: Double, tuning: Tuning, seed: Long) = Band(kinds, totems).apply {
            val l = lineageAt(seed, x, y)
            lineage[l] = 1f
            wordsAt(seed, x, y).copyInto(words)
            traditionsAt(l).copyInto(traditions)
            totem = totemAt(l, totems); burialWay = burialWayAt(l); marksChosen = true
            for (t in 0 until STYLE_TRAITS) style[t] = styleAt(l, t); styleChosen = true
            riteStrength = riteStrengthAt(l, tuning)
            heldLivelihood = Livelihood.FORAGING; livelihoodHold = livelihoodHoldAt(l); livelihoodChosen = true
            skills[Skill.GATHER] = START_CRAFT; skills[Skill.SMALL_GAME] = START_CRAFT; skills[Skill.HUNT] = START_CRAFT
            skills[Skill.FISH] = if (nearWater) 0.5f else 0.1f; skills[Skill.STORE] = 0.4f
            kit[Tool.SPEAR] = 1f; kit[Tool.NET] = 0.5f; kit[Tool.BASKET] = 0.5f; kit[Tool.CLOTHES] = 0.5f
            // Each lineage's country has its own strengths: its skills and kit lie some way off the usual, the same for
            // neighbours of one lineage ([founderSpread]).
            for (s in Skill.entries) if (skills[s] > 0f) skills[s] = (skills[s] * founderSpread(l, s.ordinal)).coerceIn(0f, 1f)
            for (t in Tool.entries) if (kit[t] > 0f) kit[t] = (kit[t] * founderSpread(l, FOUNDER_TOOLS + t.ordinal)).coerceIn(0f, 1f)
            // Everyone keeps fire; they know the plants of their own country well, of others' less.
            skills[Skill.FIRE] = 0.95f; fire = 1f
            plants.fill(0.5f)
        }
    }

}

/**
 * The share of the way a month's remembered food ([Band.monthSupply]) goes to a new year's mean of it: 1 - 1/e, what a
 * mean kept step by step through the month comes to as the steps shorten, so the same at any step length (it was
 * 1 - (1 - k)^(1/k) for a step taking k of the month, 0.67 at weekly steps, and not a number past a month).
 */
internal const val SUPPLY_YEAR = 0.63212056f

package inflation.ecology

import inflation.ecology.trace.*
import inflation.weeksIn
import inflation.compound
import inflation.ecology.HexSmallLife.DeadPool
import inflation.EnumFloats
import inflation.Kg
import inflation.Part
import inflation.world.Weather
import inflation.world.get
import inflation.world.set
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.max
import kotlin.math.min

// Food kept: what spoils of a band's stores, what drying and salting keep, and the food it works to lay by.

/**
 * [forage]'s end of a band's week with its food: what is left of the week's [got] (kg by [Store]) is kept, its hands
 * dry fresh meat and fish and keep the small game's skins in the days its week gives them ([planWeek]), and the stores
 * spoil, what rots going to carrion where the band is.
 */
internal fun HexGroups.keepAndSpoil(w: ForageWeek, got: EnumFloats<Store>, gotKg: EnumFloats<Store>, pelts: Float) {
    val g = w.g; val band = checkNotNull(w.band); val weather = w.weather
    val time = checkNotNull(w.time)
    // (What is left of its kills' fat keeps with the fresh meat, as the carcass it came on: only rendered grease keeps as
    // grease. Of the grease left, the kills' fat is its share of the week's.)
    val killFatFed = w.killFat * w.fatFeeds
    if (killFatFed > 0f && got[Store.GREASE] > 0f) {
        val share = killFatFed / (killFatFed + w.greaseFed); val fed = got[Store.GREASE] * share; val kg = gotKg[Store.GREASE] * share
        got[Store.GREASE] -= fed; gotKg[Store.GREASE] -= kg; got[Store.FRESH] += fed; gotKg[Store.FRESH] += kg
    }
    // What is left is kept; spare hands dry fresh meat and fish over the fire, as fast as their skill allows.
    val unkept = g.larder; val unkeptStores = storesNow(g)
    for (st in Store.entries) addFood(g.stores, g.storeKgPer, st, got[st], gotKg[st])
    band.larderMoved(g, LarderMove.KEPT, g.larder - unkept)
    band.storeMoved(g, StoreFlow.KEPT, unkeptStores)
    // (Racks in the sun dry little in wet weather; smoking over a slow fire works in any.)
    val sun = band.skill(Skill.STORE) / (1f + weather.tickPrecipitation(g.place) / DRY_RAIN_MM)
    val smoke = if (band.knowsSkill[Skill.SMOKING] && band.fire > 0f) band.skill(Skill.SMOKING) * min(1f, band.fire) else 0f
    // (A band that knows salting and has salt salts what it cures: salt cures in any weather.)
    val salt = if (band.knowsSkill[Skill.SALTING]) band.goods[Material.SALT] else 0f
    val salting = if (salt > 0f) band.skill(Skill.SALTING) else 0f
    val dryRate = max(max(sun, smoke), salting)
    // (As much of it as the band chooses to, in the days its week gives drying. Fresh food is kept at what it feeds;
    // drying takes its time by what it weighs. What it would have liked to dry is what drying asks of next week's plan.)
    val freshKgPer = g.storeKgPer[Store.FRESH].coerceAtLeast(1e-6f)
    // (Fresh meat will not wait: drying takes days the chores after it would have had, but not those held first for warmth and food.)
    val dryDays = time.leftBeforeLater(Activity.DRYING)
    // (All of it from the scaffold's 1 up; above 1 more of the same: dried for longer, a kilo taking that much more of its
    // days and keeping that much better ([driedKeep]).)
    val dryShare = band.dryWill.coerceIn(0f, 1f)
    val depth = max(1f, band.dryWill)
    // (Knives cut it thin the faster: [KNIFE_GAIN].)
    val knife = 1f + KNIFE_GAIN * band.has(Tool.KNIFE)
    val daysPerKg = DRY_DAYS_PER_KG * depth / knife
    val dried = min(g.stores[Store.FRESH] * dryShare, dryDays * dryRate / daysPerKg / freshKgPer)
    band.driedLast = dried
    dialUse?.amount(DialSite.DRYING, band.dryWill, dried, min(g.stores[Store.FRESH], dryDays * dryRate * knife / DRY_DAYS_PER_KG / freshKgPer))
    band.dryAsk = if (dryRate > 0f) g.stores[Store.FRESH] * dryShare * freshKgPer * daysPerKg / dryRate else 0f
    // (Report only: what held its drying back, the way or the days ([Tally.Drying]).)
    if (g.stores[Store.FRESH] > 0f) {
        val perDay = (g.dailyNeedKg / g.warmth.coerceAtLeast(1e-3f)).coerceAtLeast(1e-3f) / g.size.coerceAtLeast(1)
        val fresh = g.stores[Store.FRESH]; val byDays = dryDays * dryRate / daysPerKg / freshKgPer
        fun t(k: Tally.Drying, v: Float) = stats.tally(Tally.drying(k), v.roundToInt())
        t(Tally.Drying.FRESH, fresh / perDay); t(Tally.Drying.BY_WAY, fresh * dryShare / perDay); t(Tally.Drying.BY_DAYS, min(fresh, byDays) / perDay)
        t(Tally.Drying.DRIED, dried / perDay); t(Tally.Drying.WAY, 10f * band.dryWill * fresh / perDay); t(Tally.Drying.RATE, 10f * dryRate * fresh / perDay)
        t(Tally.Drying.WEEKS, 1f); if (byDays < fresh * dryShare) t(Tally.Drying.DAYS_BOUND, 1f)
    }
    if (dried > 0f) {
        val undried = storesNow(g)
        val saltedNow = min(dried, salt / SALT_PER_KG); band.goods[Material.SALT] -= saltedNow * SALT_PER_KG; band.noteSalt(SaltFlow.CURED, saltedNow * SALT_PER_KG)
        val before = g.stores[Store.DRIED]; band.salted = (before * band.salted + saltedNow) / (before + dried)
        band.dryDepth = (before * band.dryDepth + dried * depth) / (before + dried)
        g.stores[Store.FRESH] -= dried; addFood(g.stores, g.storeKgPer, Store.DRIED, dried, dried * g.storeKgPer[Store.FRESH])
        // (The way that sets the rate is practised in full; each other way it knows and can use now, a fire for smoking and salt
        // for salting, a share ([DRY_TRY]): so a way it knows but has not mastered can catch up, not stay where it started
        // while racks in the sun always set the rate.)
        val best = if (salting >= max(sun, smoke)) Skill.SALTING else if (smoke > sun) Skill.SMOKING else Skill.STORE
        band.practise(best)
        if (best != Skill.STORE) band.practise(Skill.STORE, Skill.STORE.practice * DRY_TRY)
        if (best != Skill.SMOKING && band.knowsSkill[Skill.SMOKING] && band.fire > 0f) band.practise(Skill.SMOKING, Skill.SMOKING.practice * DRY_TRY)
        if (best != Skill.SALTING && salt > 0f) band.practise(Skill.SALTING, Skill.SALTING.practice * DRY_TRY)
        band.storeMoved(g, StoreFlow.DRIED, undried)
    }
    val dryingDays = if (dried > 0f) dried * freshKgPer * daysPerKg / dryRate else 0f
    time.spendBeforeLater(Activity.DRYING, dryingDays)
    time.release(Activity.DRYING)
    band.skinAsk = SKIN_DAYS / knifeCut(band) * pelts
    val unskinned = skinSmallGame(band, time, pelts)
    time.release(Activity.SKINS)
    // What time is left is for making and mending (see [bandWeek]).
    band.spareDays = max(0f, time.left)
    band.mothersEase += (mothersEaseOf(band.spareDays / max(1f, days * w.hands.toFloat()), g.fed, reserveFertility(g.species, g.fat)) - band.mothersEase) / stepsPerYear
    if (stats.census) { val c = inflation.world.Biome.entries[land.country.kind[g.place.i]]
        stats.tally(Tally.bandsIn(c, Tally.Bands.SPARE_TENTHS), (10f * band.spareDays).roundToInt()); stats.tally(Tally.bandsIn(c, Tally.Bands.HAND_TENTHS), (10f * days * w.hands).roundToInt()) }
    band.week = time
    if (stats.census) time.count(stats.hunting, Tally.TimeTotal.ALL, days * w.hands.toFloat())
    // And it spoils, each kind at its own rate, fresh meat the faster the warmer.
    // (In storage pits at home stores keep better, though mice get into the grain, nuts and roots.)
    val home = if (band.atHome) band.house else 0f
    val kept = keepWorth(g, band, home)
    band.houseFoodWeek += kept; band.houseWeek[HouseWorth.KEPT_KG] += kept
    // (Fresh meat beyond what it can eat before it rots it sets before its neighbours, by its custom of feasting: it rots, what
    // the feast leaves, once they have eaten ([feastOnKills]).)
    band.feastMeat = if (band.feastKeen > 0f)
        max(0f, g.stores[Store.FRESH] - killKeeps(band, g.dailyNeedKg * days, weather.temperature[g.place]) + band.driedLast) else 0f
    g.stores[Store.FRESH] -= band.feastMeat
    // (Pits sealed with clay and plaster keep the mice out.)
    // (Plant stores kept in baskets and bags as far as its kit holds them, and parched and dried by its skill: [plantKeep].)
    val plantHeld = plantKgHeld(g)
    val baskets = basketKeep(band, plantHeld, g.size)
    val plantBefore = plantWorth(g)
    val unspoilt = g.larder; val unspoiltStores = storesNow(g)
    var rotten = spoil(g.stores, weather.temperature[g.place], 1f - PIT_KEEP * home, driedKeep(band), g.storeKgPer, baskets * skillKeep(band))
    val sealed = band.sealedLetsThrough()
    if (home > 0f) {
        for (st in listOf(Store.FRUIT, Store.ROOTS)) {
            val x = g.stores[st] * overWeeks(MICE * sealed * home * baskets, weeksIn(days))
            g.stores[st] -= x
            rotten += x * g.storeKgPer[st]
        }
        if (band.knowsSkill[Skill.SEALING] && g.larder > 0f) band.practise(Skill.SEALING, 0.2f * PRACTICE)
    }
    // (Mice and rats get into the grain and nuts wherever they are kept: storage pits at home keep them out the better, sealed
    // the better still, [seedRodents].)
    val gnawed = g.stores[Store.SEED] * overWeeks(SEED_RODENTS * seedRodents(home, sealed) * baskets, weeksIn(days))
    g.stores[Store.SEED] -= gnawed; rotten += gnawed * g.storeKgPer[Store.SEED]
    rotten += infest(g, band, weather.temperature[g.place], (1f - home * (1f - sealed)) * baskets)
    band.larderMoved(g, LarderMove.SPOILT, g.larder - unspoilt)
    band.storeMoved(g, StoreFlow.SPOILT, unspoiltStores)
    // (What its knives and baskets served, a year as it lived its weeks: the days its drying asked ([Band.dryAsk], so the
    // drying its days held back counts too), its plant stores lost: [Band.toolWork].)
    val k = 1f / stepsPerYear
    band.toolWork[ToolWork.DRY_DAYS] += k * (band.dryAsk * stepsPerYear - band.toolWork[ToolWork.DRY_DAYS])
    // (And its other cutting since the last step, its butchering, skinning and craft work: [ToolWork.CUT_DAYS].)
    band.toolWork[ToolWork.CUT_DAYS] += k * (band.toolWork[ToolWork.CUT_WEEK] * stepsPerYear - band.toolWork[ToolWork.CUT_DAYS])
    band.toolWork[ToolWork.CUT_WEEK] = 0f
    band.toolWork[ToolWork.PLANT_LOST] += k * (max(0f, plantBefore - plantWorth(g)) * stepsPerYear - band.toolWork[ToolWork.PLANT_LOST])
    g.stores[Store.FRESH] += band.feastMeat
    small.deposit(DeadPool.CARRION, g.place, Kg(rotten + unskinned))
}

/**
 * Feasts on kills: a band holding more fresh meat than it can eat before it rots ([Band.feastMeat]) sets it before the bands
 * within a day or two's walk by the ground ([kinReachKm], [reachOf]), the nearest by the going first, as much as [FEAST_KG] a guest by its will to feast; the guests
 * take it home to eat first ([PERISHABLE]) and remember it, as at a feast at a meeting. What is left rots as fresh meat does
 * ([spoil]). (A big kill is shared out across camps: Hadza meat goes to every household in camp and beyond.)
 */
@Part("people: feasting on kills")
internal fun HexGroups.feastOnKills(weather: Weather) {
    val hosts = groups.filter { g -> g.alive && (g.band?.feastMeat ?: 0f) > 0f }
    if (hosts.isEmpty()) return
    for (host in hosts) {
        val hb = host.band ?: continue
        val keen = hb.feastKeen
        var left = min(hb.feastMeat, host.stores[Store.FRESH])
        val h0 = hw.placeHex[host.place]
        val most = kinReachKm(); val reach = reachOf(host, h0, most, weather)
        val order = (0 until reach.hexes.size).filter { reach.dist[it] <= most }.sortedWith(compareBy<Int> { reach.dist[it] }.thenBy { reach.hexes[it].i })
        for (i in order) {
            val h = reach.hexes[i]
            // (The bands there as the hunt began, [WhoIsWhere.Moment.MOVED]: those that died in it come to no feast.)
            for (guest in where.bandsIn(h)) if (guest !== host && guest.alive && left > 0f) {
                // (From another hex the guests' [VISITORS] come and carry home what they can, [MEAT_LOAD_KG] each, and give
                // the days of the walk ([walkDays]). Olli, 13 Nov 2026: no free movement.)
                val apart = h != h0
                val meal = minOf(left, FEAST_KG * guest.size * keen, if (apart) VISITORS * MEAT_LOAD_KG else Float.POSITIVE_INFINITY)
                if (meal <= 0f) continue
                // (By the ground, wearing the way, from their next step's days: [trip]. No way there, no guests from there.)
                if (apart && trip(guest, h0, weather, VISITORS, WalkPaid.NEXT_STEP) == null) continue
                host.stores[Store.FRESH] -= meal; addFood(guest.stores, guest.storeKgPer, Store.FRESH, meal, meal * host.storeKgPer[Store.FRESH])
                hb.larderMoved(host, LarderMove.FEAST, -meal); guest.band?.larderMoved(guest, LarderMove.FEAST, meal)
                left -= meal
                fedStanding(hb, guest, meal, LeadFrom.FEASTS)
                guest.band?.befriend(host.id, TIE_FEAST); hb.befriend(guest.id, 0.5f * TIE_FEAST)
                stats.meeting(Met.KILL_FEASTS)
            }
            if (left <= 0f) break
        }
        // (What none ate rots, as it would have in its stores.)
        val rot = min(left, host.stores[Store.FRESH]) * (1f - exp(-HexSmallLife.CARRION_ROT * spoilWarmth(weather.temperature[host.place]) * days))
        host.stores[Store.FRESH] -= rot
        hb.larderMoved(host, LarderMove.SPOILT, -rot); hb.storeFlow[Store.FRESH.ordinal * StoreFlow.entries.size + StoreFlow.SPOILT.ordinal] -= rot
        small.deposit(DeadPool.CARRION, host.place, Kg(rot * host.storeKgPer[Store.FRESH]))
        hb.feastMeat = 0f
    }
}

/**
 * How much of the usual loss band [band]'s dried meat and fish suffer: smoked keeps longer than sun-dried, salted longer still,
 * and dried for longer ([Band.dryDepth]) longer in proportion (drier meat keeps longer; the proportion is an estimate).
 */
internal fun GroupWorld.driedKeep(band: Band) = curedKeep(band) / max(1f, band.dryDepth)

/**
 * How much of what spoils band [band]'s dried meat and fish, and what insects eat of it, its curing lets through: smoke
 * and salt keep both off. (Drying longer keeps it from going off ([driedKeep]) but not from the beetles, which eat it dry.)
 */
internal fun GroupWorld.curedKeep(band: Band): Float {
    val smoked = if (band.knowsSkill[Skill.SMOKING]) 1f - SMOKE_KEEP * band.skill(Skill.SMOKING) else 1f
    return smoked * (1f - tuning.saltKeep * band.salted)
}

/**
 * A week of insects in band [band]'s stores at [t] °C ([Band.pests]: how far they are infested, 0 to 1); returns the kg they
 * ate. They come in from around ([PEST_ARRIVE]) and breed in what they find ([PEST_GROWTH]), both the faster the warmer, and
 * not at all at [PEST_MIN_T] or below; frost kills them off ([PEST_FROST]); a store gone empty starves them out. The longer
 * a store is kept through warm weather, the worse it is infested. Of each kind they eat [Store.pestWeekly] as far as the store
 * is infested, the warmer the more: of dried meat and fish what its curing lets through ([curedKeep]), of seed what its pits
 * let through ([seedKeep], sealed pits at home keeping them out).
 */
internal fun GroupWorld.infest(g: HexGroup, band: Band, t: Float, seedKeep: Float): Float {
    if (g.stores[Store.DRIED] + g.stores[Store.SEED] <= 0f) { band.pests = 0f; return 0f }
    val week = weeksIn(days)
    if (t <= 0f) { band.pests *= exp(-PEST_FROST * week); return 0f }
    if (t <= PEST_MIN_T) return 0f
    val warm = min(2.8f, exp(0.069f * (t - 15f)))
    // (Over the step in closed form: dp/dt = (1 - p)(ARRIVE + GROWTH p) a week at this warmth, [pestsOver]; they eat as the
    // mean of p over the step, each store compounding.)
    val (pEnd, pMean) = pestsOver(band.pests, warm * week)
    band.pests = pEnd
    var eaten = 0f
    for (st in Store.entries) if (st.pestWeekly > 0f) {
        val keep = when (st) { Store.DRIED -> curedKeep(band); Store.SEED -> seedKeep; else -> 1f }
        val x = g.stores[st] * (1f - exp(-st.pestWeekly * keep * pMean * warm * week))
        g.stores[st] -= x; eaten += x * g.storeKgPer[st]
    }
    return eaten
}

/**
 * Insects in stores ([infest]): the share of a clean store a week's warmth at 15 °C brings in from around; how fast they
 * breed there, a week at 15 °C (doubling in about a month at 25 °C); below this °C they neither breed nor eat; the share a
 * week of frost kills. (Rates from memory: most stored-food beetles and moths develop only above 10-15 °C, and freezing
 * kills them.)
 */
internal const val PEST_ARRIVE = 0.005f

/**
 * Pests [p0] after [weeks] weeks at 15 °C (warmth already in it), by dp/dt = (1 - p)(A + G p) with A = [PEST_ARRIVE], G =
 * [PEST_GROWTH]: Q = (A + G p) / (1 - p) grows as exp((A + G) t), p = (Q - A) / (Q + G). Returns the end and the mean over
 * the weeks.
 */
internal fun pestsOver(p0: Float, weeks: Float): Pair<Float, Float> {
    if (weeks <= 0f) return p0 to p0
    if (p0 >= 1f) return 1f to 1f
    val a = PEST_ARRIVE.toDouble(); val gr = PEST_GROWTH.toDouble(); val k = a + gr; val w = weeks.toDouble()
    val q0 = (a + gr * p0) / (1.0 - p0)
    val q1 = q0 * exp(k * w)
    val end = ((q1 - a) / (q1 + gr)).coerceIn(0.0, 1.0)
    // (Mean of 1 - (A + G) / (Q + G) over the weeks: 1 - (k / G) (1 - ln((q1 + G) / (q0 + G)) / (k w)).)
    val mean = (1.0 - (k / gr) * (1.0 - ln((q1 + gr) / (q0 + gr)) / (k * w))).coerceIn(0.0, 1.0)
    return end.toFloat() to mean.toFloat()
}

/** The share lost over [weeks] weeks at [weekly] a week, compounding: 1 - (1 - weekly)^weeks. */
internal fun overWeeks(weekly: Float, weeks: Float): Float = compound(weekly.coerceIn(0f, 1f), weeks)
internal const val PEST_GROWTH = 0.1f
internal const val PEST_MIN_T = 12f
internal const val PEST_FROST = 0.1f

/**
 * The food a whole house would have kept from spoiling in [g]'s stores this week against the houses it has ([home]), less what
 * mice would have taken from its pits: kg of need, by [spoil]'s rates and the mice's. For [Band.houseFood].
 */
internal fun GroupWorld.keepWorth(g: HexGroup, b: Band, home: Float): Float {
    val more = 1f - home
    if (more <= 0f) return 0f
    var kept = 0f
    val weeks = weeksIn(days)
    // (Its plant stores as its baskets and skill keep them: [keepAndSpoil].)
    val baskets = basketKeep(b, plantKgHeld(g), g.size); val plant = baskets * skillKeep(b)
    for (st in Store.entries) if (st != Store.FRESH) {
        val rate = st.lostWeekly * (if (st == Store.DRIED) driedKeep(b) else if (st in PLANT_STORES) plant else 1f)
        kept += g.stores[st] * (overWeeks(rate * (1f - PIT_KEEP * home), weeks) - overWeeks(rate * (1f - PIT_KEEP), weeks))
    }
    val sealed = b.sealedLetsThrough()
    for (st in listOf(Store.FRUIT, Store.ROOTS)) kept -= g.stores[st] * (overWeeks(MICE * sealed * baskets, weeks) - overWeeks(MICE * sealed * home * baskets, weeks))
    // (And the grain and nuts the mice would not get at in its pits: [seedRodents] at a whole house against the houses it has.)
    kept += g.stores[Store.SEED] * (overWeeks(SEED_RODENTS * seedRodents(home, sealed) * baskets, weeks) - overWeeks(SEED_RODENTS * seedRodents(1f, sealed) * baskets, weeks))
    return kept
}

/** How much faster than at 15 °C stores spoil at [t] °C: not at all at or below freezing ([spoil]). */
internal fun spoilWarmth(t: Float) = if (t <= 0f) 0f else min(2.8f, exp(0.069f * (t - 15f)))

/**
 * What of a kill band [band]'s hunters reckon it can use, kg of its need, against [wantAll], its week's want, at [t] °C: what
 * it eats before the fresh meat rots, its want as far as the meat keeps through the week (it keeps on average 1 / its rate a day
 * of rotting, [HexSmallLife.CARRION_ROT], against the week's [days]), gorging included ([SURPLUS_EAT]), and what it dries, as
 * much as it dried last week ([Band.driedLast]). The rest would rot: a band does not count on it.
 */
internal fun GroupWorld.killKeeps(band: Band, wantAll: Float, t: Float): Float {
    val rot = HexSmallLife.CARRION_ROT * spoilWarmth(t)
    val keeps = if (rot <= 0f) 1f else min(1f, 1f / (rot * days))
    return (1f + SURPLUS_EAT) * wantAll * keeps + band.driedLast
}

/** The share of the mice its pits let through that [this] band's sealing of them with clay and plaster still lets in ([SEAL_KEEP]). */
internal fun Band.sealedLetsThrough() = if (knowsSkill[Skill.SEALING]) 1f - SEAL_KEEP * skill(Skill.SEALING) else 1f

/**
 * The share of [SEED_RODENTS] that gets into a band's grain and nuts kept in [home] of its houses' storage pits (the rest
 * kept in bags and baskets about the camp), the pits [sealed] as its sealing lets through: pits keep out [PIT_KEEP] of them.
 */
internal fun seedRodents(home: Float, sealed: Float) = (1f - home) + home * (1f - PIT_KEEP) * sealed

/**
 * Share of a band's grain and nuts that mice and rats take a week where nothing keeps them out ([seedRodents]): some 10% a
 * year. An estimate, from memory: losses in traditional grain stores run some 5-15% a year all told, rodents and insects
 * together ([Store.pestWeekly], [infest]), and sealed pits and bins keep most of both out.
 */
internal const val SEED_RODENTS = 0.002f

/**
 * Spoils a week of [stores] at [t] °C, each kind at its own rate, the plant stores at [plantKeep] of it ([PLANT_STORES]:
 * baskets and skill, [basketKeep], [skillKeep]); returns kg lost (weighed at [kgPer] for each kg of worth).
 */
internal fun GroupWorld.spoil(stores: EnumFloats<Store>, t: Float, keep: Float = 1f, driedKeep: Float = 1f, kgPer: EnumFloats<Store>? = null,
    plantKeep: Float = 1f): Float {
    var lost = 0f
    val warm = spoilWarmth(t)
    for (st in Store.entries) {
        val share = if (st == Store.FRESH) 1f - exp(-HexSmallLife.CARRION_ROT * warm * days) else
            overWeeks(st.lostWeekly * keep * (if (st == Store.DRIED) driedKeep else if (st in PLANT_STORES) plantKeep else 1f), weeksIn(days))
        val x = stores[st] * share
        stores[st] -= x; lost += x * (kgPer?.get(st) ?: 1f)
    }
    return lost
}

/**
 * The food [band] works to lay by this week: while its kit is worn it holds back from storing as far as its way of
 * mending first goes ([Band.mendFirst]: at the scaffold's 1 it stores nothing, mending in the time that would take). A
 * planning band weighs its tools against its stores in days instead ([planDays]), so a worn kit holds nothing back there:
 * it makes only the tools that pay, and one it does not make stayed worn, and its stores unfilled, for good.
 */
internal fun GroupWorld.storeWork(g: HexGroup, band: Band) = if (mendsFirst(band)) storeWant(g, band) * (1f - band.mendFirst) else storeWant(g, band)

/** Whether [band] holds back from laying food by this week to mend its worn kit first ([storeWork]). */
internal fun mendsFirst(band: Band) = band.mind.days != DaySplit.TIERED && band.worn()

/**
 * What band [g] works this week to lay by towards the stores it aims to keep (its choice), kg: a share
 * of what it lacks. (A band holding to demand sharing stores less: what it lays by is asked of it.)
 */
internal fun storeWant(g: HexGroup, band: Band) = storeWant(g, band, band.storeAim)

/**
 * [storeWant] were its store aim [aimDays]. Only what keeps counts towards the aim: the fresh meat and fruit it holds
 * ([perishablesHeld]) are next week's food, foraged for that much less ([GroupFood]), and would spoil before a lean month.
 * (Counted as stores as well, they both cut its foraging and stood in for its stores. Larders stood at about 40% of their
 * aim, lean663, 2026-11-06; how much of that this was is unmeasured.)
 */
private fun storeWant(g: HexGroup, band: Band, aimDays: Float) = max(0f, storeAimKg(g, band, aimDays) - (g.larder - perishablesHeld(g))) * STORE_FILL

/** The stores band [g] aims to keep, kg of its need: its store aim's days ([Band.storeAim]; less, holding to demand sharing). */
private fun storeAimKg(g: HexGroup, band: Band, aimDays: Float = band.storeAim) =
    aimDays * (if (band.holds(Tradition.SHARING)) SHARING_STORE else 1f) * g.dailyNeedKg

/**
 * What band [g] eats this week of the stores it holds beyond its aim, kg of its need, rather than forage for it: the same
 * share of the excess a week as it lays by of a shortfall ([STORE_FILL]). Food kept is food to eat: a band with more than it
 * means to keep lives on it and spends the days on other work. ([held]: what of its larder counts, all of it unless said.)
 */
internal fun storeSpare(g: HexGroup, band: Band, held: Float = g.larder) = max(0f, held - storeAimKg(g, band)) * STORE_FILL

/** What group [g] holds of the stores that spoil within days ([PERISHABLE]), kg of its need: eaten first, foraged for that much less. */
internal fun perishablesHeld(g: HexGroup) = PERISHABLE.sumOf { g.stores[it].toDouble() }.toFloat()

/** Counts in [u] how band [b]'s store aim and its mending first set the food [work] it works to lay by ([storeWork]). */
internal fun countStoreWork(u: DialUse, g: HexGroup, b: Band, work: Float) {
    val worn = mendsFirst(b)
    val mendAt1 = if (b.worn(MEND_BELOW)) 0f else storeWant(g, b)
    u.amount(DialSite.STORE_WANT, b.storeShare, work, if (worn) storeWant(g, b, b.storeAimAt1) * (1f - b.mendFirst) else storeWant(g, b, b.storeAimAt1))
    if (worn) u.amount(DialSite.MENDING_FIRST, b.will[BandWay.MENDING_FIRST], work, mendAt1)
}

/**
 * Person-days to dry or smoke a kilo of meat or fish (cutting it thin, tending the racks and fire), at full skill and
 * without knives ([KNIFE_GAIN]). 0.1 until 2026-12-26: a large carcass is told as a few days' work to dry, the drying itself
 * days of waiting, not work; an estimate (doc: Storing by skill, tools and materials).
 */
internal const val DRY_DAYS_PER_KG = 0.03f
/** How much faster a whole kit of knives cuts meat and fish for drying: twice. Thin, even strips are most of the work; an estimate. */
internal const val KNIFE_GAIN = 1f
/**
 * How much faster a band's other cutting goes with a whole kit of knives, against flakes struck as needed: 0.5, its
 * butchering ([handlingDays] of its kills), the skinning of its small game ([SKIN_DAYS]) and the cutting, shaving and
 * scraping in making its tools and clothes of wood, bone and hide ([cuts]). (An estimate, not checked: a hafted, retouched
 * knife against an unretouched flake. A knife is the everyday tool of all of these.)
 */
internal const val KNIFE_CUT = 0.5f
/** Band [b]'s cutting work with its knives against without: 1 + [KNIFE_CUT] by its kit. */
internal fun knifeCut(b: Band) = 1f + KNIFE_CUT * b.has(Tool.KNIFE)
/** The share of full practice a drying way a band knows and can use, but that does not set its rate, gets in a week it dries. */
internal const val DRY_TRY = 0.25f

/** Stores of plant food: kept in baskets and bags ([basketKeep]), parched and dried before by skill ([skillKeep]). */
internal val PLANT_STORES = listOf(Store.FRUIT, Store.ROOTS, Store.SEED)
/** What group [g] holds of plant stores, kg. */
internal fun plantKgHeld(g: HexGroup) = PLANT_STORES.sumOf { (g.stores[it] * g.storeKgPer[it]).toDouble() }.toFloat()
/** What group [g] holds of plant stores, kg of its need. */
internal fun plantWorth(g: HexGroup) = PLANT_STORES.sumOf { g.stores[it].toDouble() }.toFloat()
/**
 * The share of its plant stores' losses, damp and mould, mice and insects, band [b] still has with its baskets and bags: they
 * keep out [BASKET_KEEP] of them, of as much of the [plantKg] it holds as its kit, [KG_PER_BASKET] a person of its [people],
 * holds. (Grain, nuts and roots kept in closed baskets and bags, off the ground.)
 */
internal fun basketKeep(b: Band, plantKg: Float, people: Int): Float {
    val hold = b.has(Tool.BASKET) * max(1, people) * KG_PER_BASKET
    val cover = if (plantKg <= 0f) b.has(Tool.BASKET) else min(1f, hold / plantKg)
    return 1f - BASKET_KEEP * cover
}
/** [basketKeep] for a band reckoning ahead, its stores held as its kit would hold them. */
internal fun basketKeep(b: Band) = 1f - BASKET_KEEP * b.has(Tool.BASKET)
/** The share of its plant stores' damp and mould band [b] still has for parching and drying them first: [STORE_KEEP] at full store skill. */
internal fun skillKeep(b: Band) = 1f - STORE_KEEP * b.skill(Skill.STORE)
/** Of plant stores' losses, what a whole kit of baskets and bags keeps out of all it holds; an estimate. */
internal const val BASKET_KEEP = 0.5f
/** Kg of food one person's share of a basket kit holds: a large basket or bag; an estimate. */
internal const val KG_PER_BASKET = 15f
/** Of plant stores' damp and mould, what parching and drying them at full store skill keep away; an estimate. */
internal const val STORE_KEEP = 0.3f
/**
 * Keeping: rain in a week that halves what racks in the sun dry, mm; how much less smoked meat spoils
 * at full skill than sun-dried; how much of the mice's take sealed pits and bins keep out at full skill.
 */
internal const val DRY_RAIN_MM = 30f
internal const val SMOKE_KEEP = 0.5f
internal const val SEAL_KEEP = 0.7f

/**
 * What a kg of [t] (from [src]) that band [b] lays by is still worth when its lean month comes, a share ([ForageWeek.storing]):
 * what spoils of the store it goes to ([Store.lostWeekly]) and what pests take ([Store.pestWeekly]), week by week from now to
 * its leanest month ahead by the food it got in each month ([Band.monthSupply]). Meat and fish keep only as far as the band
 * dries them, by its will to dry and its skill at it (sun or smoke); fresh they are eaten within days. Grain, grass seed and
 * mast (dried, as seed) keep nearly whole through a winter, roots for some months, fruit hardly at all.
 */
internal fun keepWorth(b: Band, t: Food, src: FoodSource, weather: Weather): Float {
    val now = weather.date.month
    var lean = now; for (m in 0 until inflation.MONTHS_PER_YEAR) if (b.monthSupply[m] < b.monthSupply[lean]) lean = m
    // (Five 6-day weeks to a month: [inflation.DAYS_PER_WEEK].)
    val weeks = ((lean - now + inflation.MONTHS_PER_YEAR) % inflation.MONTHS_PER_YEAR) * (inflation.DAYS_PER_MONTH.toFloat() / inflation.DAYS_PER_WEEK)
    // (Its plant stores less in its baskets and bags, and less damp and mould as it parches and dries them first: [basketKeep], [skillKeep].)
    val plant = basketKeep(b); val skill = skillKeep(b)
    fun kept(st: Store) = (if (st in PLANT_STORES) 1f - plant * (st.lostWeekly * skill + st.pestWeekly) else 1f - st.lostWeekly - st.pestWeekly).coerceAtLeast(0f).pow(weeks)
    return when (t) {
        Food.BIG_GAME, Food.SMALL_GAME, Food.CARRION, Food.FISH ->
            min(1f, b.dryWill) * max(b.skill(Skill.STORE), if (b.knowsSkill[Skill.SMOKING]) b.skill(Skill.SMOKING) else 0f).coerceIn(0f, 1f) * kept(Store.DRIED)
        Food.BONES -> kept(Store.GREASE)
        Food.FRUIT, Food.FINDS -> kept(Store.FRUIT)
        Food.ROOTS -> if (src == FoodSource.MAST) kept(Store.SEED) else kept(Store.ROOTS)
        Food.SEED, Food.GRAIN -> kept(Store.SEED)
    }
}

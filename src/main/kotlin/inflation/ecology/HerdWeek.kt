package inflation.ecology

import inflation.Kg
import inflation.KgM2
import inflation.ecology.HexSmallLife.DeadPool
import inflation.ecology.trace.Tally
import inflation.enumFloats
import inflation.weeksIn
import inflation.world.Date
import inflation.world.LifeForm
import inflation.world.Place
import inflation.world.Weather
import inflation.world.get
import inflation.world.set
import kotlin.math.max
import kotlin.math.min

/**
 * Band [b]'s keeping of its herd this week, kind by kind ([keepHerds]): kept at [keptAt], grazing at [gz], [tended] of it
 * herded and [pen] of it penned at night; culled [over] of the excess a week above what its leanest month could herd. What
 * runs from kind to kind: the herders it could still find for a growing herd ([room], or till it knows its months, its
 * [spare] days'), and the hunger its herd is still to make up ([hungry], kg of its need).
 */
internal class HerdWeek(
    private val gs: HexGroups, private val g: HexGroup, private val b: Band, private val date: Date, private val weather: Weather,
    private val keptAt: Place, private val gz: Place, private val tended: Float, private val pen: Float, private val over: Float,
    private var spare: Float, private var room: Float?, private var hungry: Float,
    private val young: FloatArray, private val sows: FloatArray, private val bred: FloatArray,
) {
    private val land = gs.land; private val fauna = gs.fauna; private val small = gs.small
    private val days = gs.days; private val years = gs.years

    // The kind being kept: its grown ([n]) and young ([y]) heads, as they were at the week's start ([n0]); its reserves
    // ([fatDays]) and how far the week fed it ([fed]; with its reserves drawn on, [onFat]); its young born; and the grown
    // it gained, grown up less lost ([gained], of [nUp] after).
    private var n = 0f; private var y = 0f; private var n0 = 0f
    private var fatDays = 0f; private var fed = 0f; private var onFat = 0f; private var born = 0f
    private var gained = 0f; private var nUp = 0f

    private fun tally(k: Int, f: HerdFlow, v: Float) { gs.bands.herdFlows[f] += v; gs.bands.kindFlows[k][f] += v }

    private fun slaughter(k: Int, heads: Float, flow: HerdFlow, weight: Float = 1f) {
        val s = fauna.kinds[k]
        tally(k, flow, heads)
        // (Kept at what it feeds, as the week's meat: [Nourishment.MEAT]; its hides, bone and sinew as a kill's ([Band.skin]);
        // the rest of the carcass for the scavengers. Young weigh [weight] of a grown one.)
        val meat = heads * weight * s.massKg * MEAT_SHARE
        addFood(g.stores, g.storeKgPer, Store.FRESH, meat * Nourishment.MEAT * g.species.needScale, meat)
        val left = heads * weight * s.massKg * (1f - MEAT_SHARE)
        small.deposit(DeadPool.CARRION, keptAt, Kg(left - gs.tallyHide(Tally.HideSource.HERDS, s, b.skin(s, heads, left))))
    }

    /**
     * Kind [k]'s week: what beasts of prey took ([raidHerd]) is booked; it grazes ([graze]), breeds and gives milk ([breed]),
     * dies, strays and grows up ([lose]), is weighed for the census and eaten as it pays ([cull]), and grows tamer.
     */
    fun keep(k: Int) {
        // (What beasts of prey took from it while they hunted this week: [raidHerd].)
        if (b.herds.herdTaken[k] > 0f) { tally(k, HerdFlow.TAKEN, b.herds.herdTaken[k]); gs.bands.takenWeek[k] += b.herds.herdTaken[k]; b.herds.takenSince += b.herds.herdTaken[k]; b.herds.herdTaken[k] = 0f }
        n = b.herds.herd[k]; y = young[k]
        b.herds.heldSince += (n + y) * years
        if (n + y <= 0f) return
        n0 = n
        val tame = b.herds.herdTame[k]
        val fat = b.herds.fat(); val burnt = b.herds.spent()
        graze(k, fat, burnt)
        breed(k, tame)
        lose(k, tame, fat, burnt)
        cull(k, fat, burnt)
        b.herds.herd[k] = n; young[k] = y
        b.herds.herdTame[k] = tame + TAMING_RATE * b.edge(Skill.TENDING) * years * (1f - tame)
        if (b.knowsSkill[Skill.TENDING]) b.practise(Skill.TENDING, 0.5f * PRACTICE)
    }

    /**
     * Kind [k] grazes round the camp: [fed] is how far its forage met its need. (The young eat about half what a grown one
     * does, as the residents' do.) A herd short of fat grazes on past its need to lay it on, as residents do ([SURPLUS_EAT],
     * [HexFauna.graze]). Its body, as a resident's: short, it draws on its fat; fed, what it ate beyond its need wins back the
     * body it burnt, and then lays on fat.
     */
    private fun graze(k: Int, fat: FloatArray, burnt: FloatArray) {
        val s = fauna.kinds[k]
        fatDays = fat[k] * s.maxFatDays
        val surplus = SURPLUS_EAT * min(1f, max(0f, s.maxFatDays - fatDays + burnt[k]) / (FAT_EFFICIENCY * SURPLUS_EAT * days))
        val f = gs.herdForage(gz, s, (n + 0.5f * y) * (1f + surplus))
        // (Of the sward's leaf first, as the residents graze it: [HexPlants.grazeLeaf]. Without it the herds' bites left the
        // leaf whole for those that grazed after them.)
        val grazed = land.plants.consume(gz, LifeForm.HERB, KgM2(f.grass)).also { land.plants.grazeLeaf(gz, it.v) }
        val got = grazed + land.plants.eatBrowse(gz, KgM2(f.browse))
        val needKg = f.need / (1f + surplus)
        fed = if (needKg > 0f) min(1f, got.v / needKg) else 1f
        onFat = fed
        if (fed < 1f) { val draw = min(fatDays, (1f - fed) * days); fatDays -= draw; onFat = min(1f, fed + draw / days) }
        else if (needKg > 0f) { var gain = FAT_EFFICIENCY * max(0f, got.v - needKg) / needKg * days
            val back = min(burnt[k], gain); burnt[k] -= back; gain -= back; fatDays = min(s.maxFatDays, fatDays + gain) }
    }

    /**
     * Kind [k]'s mothers of herded stock bear the young due them in its birth season, as their food and reserves can build
     * them ([born]), and give milk through the lactation after it, as they are fed and as [tame] as they are.
     */
    private fun breed(k: Int, tame: Float) {
        val s = fauna.kinds[k]
        // (The days of its birth season the step holds, at any step length: [seasonDays].)
        val seasonPart = seasonDays(s, land.calendarMonth(g.place, s.birthMonth), date, days) / (s.birthMonths * Date.DAYS_PER_MONTH.toFloat())
        // (Short of sodium where their forage is, its beasts bear fewer young, as far as its salt does not make it up: [feedHerdSalt].)
        val salted = if (gs.tuning.grazerSaltLack > 0f) saltBreeding(feedHerdSalt(b, s, n + 0.5f * y, fauna.forageSodiumAt[gz], days), gs.tuning.grazerSaltLack) else 1f
        // (Only its mothers of herded stock bear young, [Herd.herdBred]: young caught wild are pets. Those born are herded stock.)
        val stock = bred[k]
        // (Each mother bears the young due her this step as her food and reserves can build them, by the one rule: [breeding].)
        val mothers = n * stock * herdMothers(s, tame, sows[k])
        val due = s.youngPerFemale * salted * seasonPart
        born = if (seasonPart > 0f) mothers * due * breeding(s, due, fatDays, fed, days) else 0f
        if (born > 0f) bred[k] = (stock * (n + y) + born) / (n + y + born)
        // (The young are made of what their mothers ate: what the week's food did not build comes off the mothers' reserves.)
        if (born > 0f && mothers > 0f) fatDays = max(0f, fatDays - fromReserves(s, born / mothers, fed, days) * mothers / (n + 0.5f * y))
        // Its mothers give milk through the lactation after the birth season, as they are fed and as tame as they are.
        if (lactating(s, date, land.calendarMonth(g.place, s.birthMonth))) {
            val milk = n * stock * herdMothers(s, tame, sows[k]) * tame * fed * milkKg(s) * days / LACTATION_DAYS
            addFood(g.stores, g.storeKgPer, Store.FRESH, milk * Nourishment.MILK * g.species.needScale, milk)
            tally(k, HerdFlow.MILK_KG, milk)
        }
    }

    /**
     * Kind [k] dies, runs off and strays, and its young grow up: its grown it [gained] are counted for what the band may eat.
     * (They die as the residents of their kind do where they graze ([HexFauna.hazards]): of hunger off their body, of the cold
     * and heat, crowded with their kind on the ground they graze, wild ones there and all, of an outbreak among their kind
     * there, of fire, flood and deep snow; the young harder ([Hazards.YOUNG_HARDER]). Not of thirst: their herders water
     * them. And they fight among themselves, penned close ([fighting]).)
     */
    private fun lose(k: Int, tame: Float, fat: FloatArray, burnt: FloatArray) {
        val s = fauna.kinds[k]
        val hz = enumFloats<Danger>()
        fauna.hazards(FaunaKind(k), gz, weather, date.month, onFat, 0f, gs.crowdKm2(gz, k, n + y), hz, burnt[k])
        burnt[k] = Hazards.spentAfter(s, burnt[k], onFat, days)
        fat[k] = if (s.maxFatDays > 0f) fatDays / s.maxFatDays else 0f
        val coldHeat = hz[Danger.COLD] + hz[Danger.HEAT]
        val dying = s.backgroundMortality * years + hz[Danger.HUNGER] + coldHeat + hz.disease() +
            hz[Danger.FIRE_A] + hz[Danger.FLOOD_A] + hz[Danger.SNOW_A] + fighting(s) * years
        val dyingY = s.youngMortality * years + Hazards.YOUNG_HARDER * (hz[Danger.HUNGER] + coldHeat) + hz.disease() +
            hz[Danger.FIRE_Y] + hz[Danger.FLOOD_Y] + hz[Danger.SNOW_Y] + fighting(s) * years
        // (The herded stray as wild as they are ([straying]); those nobody went out with this week graze by the camp, and the
        // wilder of them do not come home ([unherdedStrays]).)
        // (Penned at night ([Built.PEN]), they cannot wander off in the dark: [PEN_KEEPS] of the strays are kept.)
        val unwatched = (1f - tended) * (1f - PEN_KEEPS * pen) * overWeeks(unherdedStrays(s, tame) * b.lapse(Skill.TENDING), weeksIn(days))
        val running = straying(s, tame) * b.lapse(Skill.TENDING) * years + unwatched
        val lost = n * min(Hazards.MAX_GROWN_ODDS, dying + running); val lostY = y * min(Hazards.MAX_YOUNG_ODDS, dyingY + running)
        // (The dead lie by the camp; those that run off or stray go wild among their kind.)
        val died = if (dying + running > 0f) lost * dying / (dying + running) else 0f
        val diedY = if (dyingY + running > 0f) lostY * dyingY / (dyingY + running) else 0f
        val area = land.areaKm2[gz]
        small.deposit(DeadPool.CARRION, gz, Kg((died + HexFauna.YOUNG_WEIGHT * diedY) * s.massKg))
        fauna.adults[k][gz] += (lost - died) / area; fauna.young[k][gz] += (lostY - diedY) / area
        n = max(0f, n - lost); y = max(0f, y + born - lostY)
        // The young grow up as the residents' young do, over the years to maturity.
        val up = y * min(1f, years / s.yearsToMaturity)
        y -= up; if (n + up > 0f) sows[k] = (n * sows[k] + 0.5f * up) / (n + up); n += up
        // (What the grown herd gained this week: its young grown up, less the grown ones lost. That much the band can eat
        // without eating into its mothers, for only the grown ones bear young.)
        nUp = n; gained = max(0f, n - n0)
        tally(k, HerdFlow.BORN, born); tally(k, HerdFlow.DIED, died + diedY); val ran = lost - died + lostY - diedY; val strayed = if (running > 0f) ran * unwatched / running else 0f
        tally(k, HerdFlow.RAN_OFF, ran - strayed); tally(k, HerdFlow.STRAYED, strayed)
    }

    /**
     * Kind [k] weighed for the census, and eaten as it pays. Herders live on their herds' increase: the band eats what its
     * herd adds in a year, week by week through the year (its births come in one season, its losses all year), and keeps it,
     * its females with it, where its leanest month would still herd the herd grown ([room]; till it knows its months, where
     * this week's spare days would). A herd whose increase brings a herder less than a day's foraging brings it eats down, a
     * week's food at a time. Pets ([Herd.herdPet]) it keeps whole, for their own sake, and weighs as food only once they have
     * grown. Above the leanest month's herders it culls ([over]); hungry, it eats what its shortfall was ([hungry]); a herd of
     * under half a head ends, gone wild.
     */
    private fun cull(k: Int, fat: FloatArray, burnt: FloatArray) {
        val s = fauna.kinds[k]
        val kg = (n + HexFauna.YOUNG_WEIGHT * y) * s.massKg
        tally(k, HerdFlow.KG, kg); tally(k, HerdFlow.KG_TENDED, kg * tended); tally(k, HerdFlow.KG_FED, kg * fed)
        // (For the census by kind: what it adds in a year, and what a herder's day of it brings against a lean month's foraging.)
        tally(k, HerdFlow.INCREASE_KG, gs.herdIncrease(b, k, fed, gz) * kg)
        val pet = b.herds.herdPet[k] > 0f
        if (pet) { tally(k, HerdFlow.KG_PET, kg); b.herds.herdPet[k] = max(0f, b.herds.herdPet[k] - years) }
        val worth = gs.herdWorth(g, b, k)
        val pays = worth >= 1f
        if (pays) tally(k, HerdFlow.KG_PAYS, kg)
        tally(k, when { worth < 0.5f -> HerdFlow.KG_WORTH_HALF; worth < 1f -> HerdFlow.KG_WORTH_UNDER; worth < 2f -> HerdFlow.KG_WORTH_OVER; else -> HerdFlow.KG_WORTH_TWICE }, kg)
        if (worth.isFinite()) { tally(k, HerdFlow.KG_WORTH_KNOWN, kg); tally(k, HerdFlow.WORTH_KG, worth * kg) }
        // (The keepers kill the males first, keeping a boar to [SOWS_A_MALE] sows, and the sows only once those are gone.)
        fun eatGrown(heads: Float, flow: HerdFlow) {
            if (heads <= 0f) return
            val males = max(0f, n * (1f - sows[k]) - n * sows[k] / SOWS_A_MALE)
            val fromSows = max(0f, heads - males)
            slaughter(k, heads, flow)
            sows[k] = if (n - heads > 0f) min(1f, max(0f, (n * sows[k] - fromSows) / (n - heads))) else 0.5f
            n -= heads
        }
        if (over > 0f) { tally(k, HerdFlow.KG_OVER, kg); eatGrown(n * over, HerdFlow.EATEN_OVER) }
        val increase = if (nUp > 0f) gained * n / nUp else 0f
        // (The heads a year a herd of [m] grown, its young in the same share, adds at this week's feeding: its yearly
        // increase ([herdIncrease]) at its crowding. A keeper grows a herd only while a bigger one adds more, and eats one
        // bigger than the herd that adds most down towards it, a month's share of the excess a week, as above.)
        val youngShare = if (n > 0f) y / n else 0f
        fun adds(m: Float) = m * max(0f, gs.herdIncrease(b, k, fed, gz, m * (1f + youngShare)))
        val best = if (pet || n <= 0f || adds(n) <= 0f) n else n * (1..BEST_HERD_STEPS).maxBy { adds(n * it / BEST_HERD_STEPS) } / BEST_HERD_STEPS
        val grows = pet || pays && increase / headsAHerder(s) <= (room ?: spare) && adds(n + increase) > adds(n)
        if (grows && !pet) { val r = room; if (r != null) room = r - increase / headsAHerder(s) else spare -= increase / headsAHerder(s) }
        b.herds.herdGrew[k] = grows
        // (For the census: what held a paying herd back from growing, the leanest month's herders or a bigger herd adding no more.)
        if (pays && !grows && !pet) tally(k, if (increase / headsAHerder(s) > (room ?: spare)) HerdFlow.KG_HELD_ROOM else HerdFlow.KG_HELD_BEST, kg)
        val kept = if (grows) n else if (pays) max(0f, min(n - increase, n - (n - best) * min(1f, years * Date.MONTHS_PER_YEAR)))
            else max(0f, n - g.dailyNeedKg * days / (s.massKg * MEAT_SHARE * Nourishment.MEAT * g.species.needScale))
        if (n > kept) {
            // (Of a paying herd, its increase is eaten as such, and what is eaten beyond it towards the herd that adds most is
            // counted apart: [HerdFlow.EATEN_BEST].)
            if (pays) { val ofIncrease = min(n - kept, increase); eatGrown(ofIncrease, HerdFlow.EATEN); eatGrown(n - kept - ofIncrease, HerdFlow.EATEN_BEST) }
            else eatGrown(n - kept, HerdFlow.EATEN_UNPAID)
        }
        n = kept
        if (hungry > 0f && !pet && n > 0f) {
            val each = s.massKg * MEAT_SHARE * Nourishment.MEAT * g.species.needScale
            val heads = min(n, hungry / each)
            eatGrown(heads, HerdFlow.EATEN_HUNGRY); hungry -= heads * each
        }
        val area = land.areaKm2[gz]
        if (n + y < 0.5f) { fauna.adults[k][gz] += n / area; fauna.young[k][gz] += y / area; n = 0f; y = 0f; b.herds.herdPet[k] = 0f
            sows[k] = 0.5f; fat[k] = 0.5f; burnt[k] = 0f; tally(k, if (pet) HerdFlow.ENDED_PET else if (pays) HerdFlow.ENDED else HerdFlow.ENDED_UNPAID, 1f) }
    }
}

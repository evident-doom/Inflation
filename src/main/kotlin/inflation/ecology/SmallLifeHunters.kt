package inflation.ecology

import inflation.ecology.HexSmallLife.Companion.BONE_SHARE
import inflation.ecology.HexSmallLife.Companion.CHUKAR_AT
import inflation.ecology.HexSmallLife.Companion.EAGLE_HALF
import inflation.ecology.HexSmallLife.Companion.EAGLE_NEED
import inflation.ecology.HexSmallLife.Companion.EAGLE_RATE
import inflation.ecology.HexSmallLife.Companion.FLIGHT_REACH
import inflation.ecology.HexSmallLife.Companion.FOX_HALF
import inflation.ecology.HexSmallLife.Companion.FOX_INTAKE
import inflation.ecology.HexSmallLife.Companion.INSECT_CATCH
import inflation.ecology.HexSmallLife.Companion.OWL_HALF
import inflation.ecology.HexSmallLife.Companion.OWL_INTAKE
import inflation.ecology.HexSmallLife.Companion.OWL_SEED
import inflation.ecology.HexSmallLife.Companion.ROCK_DOVE_AT
import inflation.ecology.HexSmallLife.Companion.VULTURE_FIND
import inflation.ecology.HexSmallLife.Companion.VULTURE_MOST
import inflation.ecology.HexSmallLife.Companion.VULTURE_YOUNG
import kotlin.math.ln
import inflation.Part
import inflation.world.Place
import inflation.world.get
import inflation.world.set
import inflation.Kg
import inflation.KgKm2
import inflation.KgM2
import inflation.min
import inflation.world.Weather
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

// The small hunters and scavengers: foxes, wildcats and owls, eagles on their crags, vultures soaring from their colonies.

/** Foxes and wildcats at place [p], and the owls and small hawks that hunt the same rodents. */
internal fun HexSmallLife.stepFoxesAndOwls(p: Place, month: Int) {
    // Foxes and wildcats eat about a fourteenth of their weight a day: carrion where they find it, then
    // rodents, hares and birds; they breed in spring as the food allows, and die back when it fails.
    // (They stalk: what they reach of each, as [reach]; the young in the nest they take as found.)
    val eB = reachable(birds[p], young[Nest.BIRDS][p], FLIGHT_REACH)
    val prey = rodents[p] + hares[p] + eB * birds[p] + locusts[p] + INSECT_CATCH * (insects[p] + pollinators[p])
    val need = foxes[p] * FOX_INTAKE * days
    // Carrion first: a carcass they smell out costs no chase, and in winter, when the rodents keep
    // under the snow and much lies dead, it is much of what they live on. At most half of what lies
    // there in a week, found as readily as prey.
    val dead = carrion[p] * 1e6f
    val scavenged = scavengeFirst(p, dead, need, FOX_HALF)
    val left = need - scavenged
    val r0 = rodents[p]; val ha0 = hares[p]; val hy0 = hyrax[p]; val b0 = birdSum(p)
    val got = scavenged + takeSwitching(p, min(0.5f * prey, left * prey / (prey + FOX_HALF)), 0.5f, foxPrey,
        floatArrayOf(1f, 1f, 1f, INSECT_CATCH, INSECT_CATCH) + FloatArray(bird.size) { eB })
    ate(p, got)
    if (b0 > 0f && eB > 0f) young[Nest.BIRDS][p] = max(0f, young[Nest.BIRDS][p] - (b0 - birdSum(p)) * min(1f, young[Nest.BIRDS][p] / (eB * b0)))
    if (r0 > 0f) young[Nest.RODENTS][p] *= rodents[p] / r0; if (ha0 > 0f) young[Nest.HARES][p] *= hares[p] / ha0
    noteTaken(p, Taker.FOXES, r0, ha0, hy0, b0)
    val fed = if (need > 0f) got / need else 1f
    // A litter of four to six a year, born in spring: over the three months, six times the stock a year.
    // Owls and small hawks eat about a fifth of their weight a day, mostly rodents.
    run {
        val r = rodents[p]
        if (owls[p] <= 0f && r > 0f) owls[p] = OWL_SEED * r
        val needO = owls[p] * OWL_INTAKE * days
        val gotO = min(0.5f * r, needO * r / (r + OWL_HALF))
        if (gotO > 0f) { rodents[p] -= gotO; preyTakenBy[Prey.RODENTS][Taker.OWLS][p] += gotO; ate(p, gotO) }
        val fedO = if (needO > 0f) gotO / needO else 1f
        owls[p] = logistic(p, owls[p], if (month in 3..5) 3f * fedO else 0f, 0.3f + 0.8f * (1f - fedO), 0.02f * r)
    }
    // (Held by their food alone: births as they are fed, deaths as they go hungry, so they settle where they are about half
    // fed. A ceiling of a fiftieth of the prey and carrion, deaths doubled beyond it, held them to some 0.8 kg/km², a sixth of
    // a fox a km² against the field's 0.2-2 (nets1129, 2026-11-29).)
    foxes[p] = logistic(p, foxes[p], if (month in 4..6) 6f * fed else 0f, 0.4f + 0.8f * (1f - fed), Float.POSITIVE_INFINITY)
}

/** Eagles at place [p] (where there are crags): a pair needs about a kilo a day; they take what is out in the open among the rocks. */
internal fun HexSmallLife.stepEagles(p: Place, month: Int) {
    val open = open(p)
    val prey = (hyrax[p] + hares[p] + bird[CHUKAR_AT][p] + bird[ROCK_DOVE_AT][p]) * (0.3f + 0.7f * open)
    val need = eagles[p] * EAGLE_NEED * days
    // Carrion first, as the foxes: a carcass seen from the air costs no chase, and in winter it is
    // much of what they live on. They see it as they see prey, best in the open.
    val dead = carrion[p] * 1e6f * (0.3f + 0.7f * open)
    val scavenged = scavengeFirst(p, dead, need, EAGLE_HALF)
    val left = need - scavenged
    val r0 = rodents[p]; val ha0 = hares[p]; val hy0 = hyrax[p]; val b0 = birdSum(p)
    val got = scavenged + takeSwitching(p, min(0.5f * prey, left * prey / (prey + EAGLE_HALF)), 0.5f, eaglePrey)
    ate(p, got)
    noteTaken(p, Taker.EAGLES, r0, ha0, hy0, b0)
    // Fawns and kids make up much of what the small game does not.
    val fed = if (need > 0f) min(1f, got / need + 0.3f) else 1f
    eagles[p] = logistic(p, eagles[p], if (month in 4..6) 0.6f * fed else 0f, 0.1f + 0.6f * (1f - fed), eagleRoom(p),
        counted = false) // (an index, not kg: their dead are not counted)
}

/**
 * Carrion a hunter of small game at place [p] eats before it hunts, kg/km²: of [dead] kg/km²
 * lying there, as readily as prey ([half]: where it finds half its [need]), at most half in a
 * week.
 */
private fun HexSmallLife.scavengeFirst(p: Place, dead: Float, need: Float, half: Float) =
    if (dead > 0f && need > 0f) scavenge(p, KgKm2(min(0.5f * dead, need * dead / (dead + half))).perM2).perKm2.v else 0f

/** Yearly share of the young of small hoofed animals eagles take in place [p]. */
fun HexSmallLife.eagleRisk(p: Place) = EAGLE_RATE * eagles[p] * open(p)

/** Yearly share of the newborn of the hoofed animals the foxes and small carnivores of place [p] take, by their kg/km² ([FOX_YOUNG_RATE]). */
fun HexSmallLife.foxRisk(p: Place) = HexSmallLife.FOX_YOUNG_RATE * foxes[p]

/**
 * Vultures soar out from their colony each day and find the carcasses within reach, before most
 * other scavengers; a colony grows when they eat well and shrinks when not. They quarter the
 * whole range, so they take the same share of what lies in every place in reach, at most half
 * (as the other scavengers): taking the nearest places bare first left fixed holes in the carrion.
 */
@Part("small life: vultures")
internal fun HexSmallLife.stepVultures(weather: Weather) {
    val month = weather.date.month
    // (Over a step of several ticks they came on the carrion as it lay through the step ([vultureCarrion], [stepSoil]), each
    // colony at its own rate over its range: each takes its rate's share of what was found in each place, up to its need.)
    if (vultureColonyRates.size != vulturePlace.size) vultureColonyRates = vultureColonyRates.copyOf(vulturePlace.size)
    val rates = vultureColonyRates
    val wasRate = vultureCarrionRate.copyOf(); val pool = vultureCarrion.copyOf()
    for (k in vulturePlace.indices) {
        val need = vultures[k] * 0.5f * days
        var got = 0f
        val rk = rates.getOrElse(k) { 0f }
        if (rk > 0f) {
            var found = 0.0
            for (q in vultureReach[k]) if (wasRate[q] > 0f) found += pool[q].toDouble() * min(1f, rk / wasRate[q]) * land.m2(Place(q))
            val eat = if (found > 0.0) min(1.0, need / found).toFloat() else 0f
            for (q in vultureReach[k]) if (wasRate[q] > 0f && pool[q] > 0f) {
                val t = min(vultureCarrion[q], pool[q] * min(1f, rk / wasRate[q]) * eat)
                vultureCarrion[q] -= t; flow(CarrionFlow.VULTURES, Place(q), t); got += t * land.m2(Place(q))
            }
        }
        // (What lies in reach as they see it: all of it on open ground, little under trees, [open] by [VULTURE_FIND].)
        var lying = 0.0
        for (q in vultureReach[k]) lying += carrion[q].toDouble() * land.m2(Place(q)) * VULTURE_FIND * open(Place(q))
        // (Over a weekly step, or what they still need after what they found as it lay: the same share of what they see in every
        // place in reach, as far as they need it.)
        val share = if (lying > 0.0 && rk <= 0f) min(1.0, need / lying).toFloat() else 0f
        if (share > 0f) for (q in vultureReach[k]) {
            if (carrion[q] > 0f) { val m2 = land.m2(Place(q)); val t = scavenge(Place(q), KgM2(share * VULTURE_FIND * open(Place(q)) * carrion[q])); flow(CarrionFlow.VULTURES, Place(q), t.v); got += t.over(m2).v }
        }
        // (Their rate for the next step's carrion as it lies: their day's need of what they see in their range now, at most a
        // tick's worth of [VULTURE_FIND], the same in every place in reach as they see it.)
        if (ticks > 1) rates[k] = if (lying > 0.0) min(-ln(1f - VULTURE_FIND) / tickDays, (vultures[k] * 0.5 / lying).toFloat()) else 0f
        ateBook?.add(-got.toDouble())
        val fed = if (need > 0f) min(1f, got / need) else 1f
        var b = vultures[k]
        // (Young fledged in late winter, [VULTURE_YOUNG] a bird a year as they are fed.)
        if (month in 1..2) b += b * VULTURE_YOUNG * fed * years * 6f
        b -= b * (0.08f * years + 0.4f * years * (1f - fed))
        vultures[k] = if (b < 2f) 0f else min(b, VULTURE_MOST) // a colony below a pair is gone
    }
    // (What they found and left goes back on the ground; their rates over each place for the next step.)
    // (Found through the step, it lay half the step on average: what has rotted by its end goes as rot does, [stepSoil].)
    for (q in vultureCarrion.indices) if (vultureCarrion[q] > 0f) {
        val left = vultureCarrion[q]; vultureCarrion[q] = 0f
        val back = left * exp(-carrionRotRate[q] * 0.5f * days); val gone = left - back
        flow(CarrionFlow.HELD_BACK, Place(q), back); carrion[q] += back
        flow(CarrionFlow.ROT, Place(q), gone)
        litter[q] += 0.3f * gone - BONE_SHARE * gone; bones[q] += BONE_SHARE * gone
        rotBook?.add(-0.7 * gone * land.m2(Place(q)))
        record?.let { it.carrionGone[q] += gone }
    }
    vultureCarrionRate.fill(0f)
    if (ticks > 1) for (k in vulturePlace.indices) if (vultures[k] > 0f && rates[k] > 0f) for (q in vultureReach[k]) vultureCarrionRate[q] += rates[k] * VULTURE_FIND * open(Place(q))
}

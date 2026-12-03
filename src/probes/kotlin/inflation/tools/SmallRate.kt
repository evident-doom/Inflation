package inflation.tools

import inflation.ecology.SmallHunt
import inflation.ecology.smallDaysPerKg
import inflation.ecology.smallPreyReached
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * Where each resident hunter stands, head-weighted: the small prey it reaches (kg/km²), the party-days a kg of it costs
 * ([smallDaysPerKg]) and so the most a head could eat of it a day hunting all week, against its need a day.
 *
 * Usage: small-rate (--world NAME | --load FILE | --seed N ...)
 */
fun main(args: Array<String>) {
    val sim = FaunaCheckOptions.parse((args.toList() + listOf("--years", "1")).toTypedArray()).start()
    sim.step()
    val land = sim.land; val fauna = sim.fauna
    println("small-rate: kind | heads | small prey reached kg/km2 | party-days a kg | most kg a head a day | need kg a head a day")
    for ((k, s) in fauna.kinds.withIndex()) {
        if (!s.carnivore) continue
        val party = (if (s.foragingParty > 0) minOf(s.foragingParty, s.groupSize) else s.groupSize).toFloat()
        var h = 0.0; var n = 0.0; var d = 0.0; var most = 0.0
        for (p in 0 until land.n) {
            val heads = ((fauna.adults[k][p] + fauna.young[k][p]) * land.areaKm2[p]).toDouble(); if (heads <= 0.0) continue
            val pl = Place(p)
            val r = fauna.small.smallPreyReached(pl, SmallHunt.STALK).toDouble()
            val perKg = fauna.smallDaysPerKg(s, pl, party).toDouble()
            h += heads; n += heads * r
            if (perKg.isFinite()) { d += heads * perKg; most += heads * (1.0 / perKg / party) }
        }
        if (h <= 0.0) continue
        println("%-14s %9.0f | %8.1f | %6.2f | %5.2f | %5.2f".format(s.name, h, n / h, d / h, most / h, s.dailyIntakeKg))
    }
}

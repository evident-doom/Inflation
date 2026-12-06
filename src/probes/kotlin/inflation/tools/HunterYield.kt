package inflation.tools

import inflation.ecology.HexFauna.Companion.DAYS_A_YEAR
import inflation.ecology.Catalogue
import inflation.ecology.foodYield
import inflation.ecology.gameYield
import inflation.ecology.holdersAt
import inflation.ecology.yearlyYield
import inflation.tools.fauna.FaunaCheckOptions
import inflation.world.Place

/**
 * Why the hunters' territories hold as many as they do where a kind of game stands thickest: at the places where [--prey]
 * has most heads, after [--weeks] steps, each hunter's grown and young a km², the heads its territories hold
 * ([holdersAt]), the yield they go by (its mean, [inflation.ecology.HexFauna.yieldMean], and now, [foodYield]), and of the
 * game's yield ([gameYield], by the hunter) what each kind of game gives, against what it would give were all of it of
 * a size the hunter takes. Its year's need and the secured share give the holders: secured x yield / need.
 *
 * Usage: hunter-yield (--world NAME | --load FILE | --seed N ...) --prey NAME [--weeks N] [--places N]
 */
fun main(args: Array<String>) {
    fun opt(n: String) = args.indexOf(n).takeIf { it >= 0 }?.let { args[it + 1] }
    val preyName = opt("--prey") ?: error("--prey")
    val weeks = opt("--weeks")?.toInt() ?: 4
    val nPlaces = opt("--places")?.toInt() ?: 3
    val rest = args.toMutableList().also { l -> for (o in listOf("--prey", "--weeks", "--places")) { val j = l.indexOf(o); if (j >= 0) { l.removeAt(j); l.removeAt(j) } } }
    val sim = FaunaCheckOptions.parse((rest + listOf("--years", "1")).toTypedArray()).start()
    repeat(weeks) { sim.step() }
    val land = sim.land; val f = sim.fauna
    val q = f.kinds.indexOfFirst { it.name == preyName }.also { require(it >= 0) { "no kind $preyName" } }
    val hunters = f.kinds.indices.filter { f.kinds[it].carnivore && f.yieldMean?.get(it)?.isNotEmpty() == true }
    val places = (0 until land.n).sortedByDescending { f.adults[q][it] * land.areaKm2[it] }.take(nPlaces)
    println("hunter-yield: where $preyName stands thickest, after $weeks weeks, month ${sim.weather.date.month + 1}, secured share ${f.tuning.securedShare}")
    for (pi in places) {
        val p = Place(pi)
        println()
        println("place $pi ${land.country.kind[pi]}: $preyName ${"%.2f".format(f.adults[q][pi])} grown/km²")
        print("   game kg/km² and its yearly yield share: ")
        println(f.kinds.indices.filter { !Catalogue.beastOfPrey(f.kinds[it]) && f.adults[it][pi] + f.young[it][pi] > 1e-3f }
            .joinToString { "%s %.0f (%.2f)".format(f.kinds[it].name, (f.adults[it][pi] * f.kinds[it].massKg), yearlyYield(f.kinds[it])) })
        println("   hunter           grown  young  holders  yieldMean  yieldNow  gameYield(hunter)  allGameYield  need kg/yr  holders-at-now")
        for (k in hunters) {
            val s = f.kinds[k]
            val need = s.dailyIntakeKg * DAYS_A_YEAR
            val now = f.foodYield(s, p)
            println("   %-14s %7.3f %6.3f %8.3f %10.0f %9.0f %18.0f %13.0f %11.0f %15.3f".format(s.name, f.adults[k][pi], f.young[k][pi], f.holdersAt(k, p),
                f.yieldMean!![k][pi], now, f.gameYield(s, p, true), f.gameYield(s, p, false), need, f.tuning.securedShare * now / need))
            println("      diet meat %.2f small %.2f carrion %.2f fruit %.2f; takes %s of %.0f-%.0f kg (best up to %.0f)".format(s.diet.meat, s.diet.smallPrey, s.diet.carrion, s.diet.fruit,
                "prey", s.preyFrom * s.massKg, s.preyUpTo * s.massKg, s.preyPreferredUpTo * s.massKg))
        }
    }
}

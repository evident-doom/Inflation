package inflation.ecology

import inflation.StockName
import inflation.Stocks
import inflation.world.World
import inflation.world.WorldConfig
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Every table of water or matter in the land's parts, the residents, their food and the small life is a stock the books
 * audit and the reports read ([HexSim.stocks]); every other table is named in [NOT_STOCKS] with why it holds none. A new
 * table of matter fails here until it is listed one way or the other.
 */
class StocksTest {
    private val cfg = WorldConfig(seed = 3, widthKm = 200, heightKm = 200, erosionSteps = 10, plates = 6, oceanMarginKm = 40.0)

    @Test
    fun `every table of the land and the animals is a stock or is named as no stock`() {
        val sim = HexSim(World.generate(cfg))
        val listed = IdentityHashMap<Any, Boolean>()
        for (s in sim.stocks().list) for (a in s.arrays) listed[a] = true
        val parts = listOf(sim.land.hydro, sim.land.drink, sim.land.plants, sim.land.fire, sim.fauna, sim.fauna.food, sim.fauna.small)
        val unlisted = ArrayList<String>()
        for (part in parts) {
            var c: Class<*>? = part.javaClass
            while (c != null && c != Any::class.java) {
                for (f in c.declaredFields) {
                    if (Modifier.isStatic(f.modifiers)) continue
                    f.isAccessible = true
                    val v = f.get(part) ?: continue
                    val tables = when (v) {
                        is FloatArray, is DoubleArray -> listOf(v)
                        is Array<*> -> if (v.isNotEmpty() && v.all { it is FloatArray || it is DoubleArray }) v.toList() else continue
                        else -> continue
                    }
                    val name = "${part.javaClass.simpleName}.${f.name}"
                    if (tables.any { it !in listed } && name !in NOT_STOCKS) unlisted += name
                }
                c = c.superclass
            }
        }
        assertTrue(unlisted.isEmpty(), "tables neither in HexSim.stocks() nor in NOT_STOCKS:\n" + unlisted.joinToString("\n"))
    }

    @Test
    fun `the reports' wider pools add up their stocks`() {
        val sim = HexSim(World.generate(cfg))
        val stocks = sim.stocks()
        val m = stocks.matter()
        for (pool in listOf(StockName.PLANTS, StockName.SMALL_ANIMALS, StockName.RESIDENT_ANIMALS, StockName.GROUPS)) {
            val parts = stocks.list.filter { it.group == pool.label }
            assertTrue(parts.isNotEmpty(), "no stocks in $pool")
            assertEquals(parts.sumOf { it.sum() } / 1e6, m.getValue(pool.label), 1e-9 * (1 + m.getValue(pool.label)))
        }
    }

    companion object {
        /** Tables that hold no water or matter of their own, by why. */
        val NOT_STOCKS = listOf(
            // Shares of a stock held in another table: the eggs and snails among the small finds, the snails living as a share of their full number.
            "HexFood.eggsIn", "HexFood.snailsIn", "HexFood.snailsLive",
            // Fixed facts of the place: capacities, shares, distances and settled levels.
            "HexHydrology.meanFlow", "HexHydrology.iceCapMm", "HexHydrology.soilCap", "HexHydrology.intake", "HexHydrology.aquiferCap", "HexHydrology.aquiferM",
            "HexHydrology.drain", "HexHydrology.seepShare", "HexHydrology.lakeM2", "HexHydrology.lakeFull", "HexHydrology.lakeHold", "HexHydrology.usualGround",
            "HexDrinkingWater.nearRiver", "HexDrinkingWater.nearLake", "HexDrinkingWater.nearSpring", "HexDrinkingWater.waterKmMean",
            "HexDrinkingWater.nearBed", "HexDrinkingWater.bedM2", "HexDrinkingWater.streamKm", "HexDrinkingWater.stillKmMean", "HexDrinkingWater.riverClassKmMean", "HexDrinkingWater.riverClassKmLeast", "HexDrinkingWater.lakeKmLeast", "HexDrinkingWater.springKmLeast", "HexDrinkingWater.campKm", "HexPlants.annualGdd", "HexPlants.warmth",
            "HexPlants.fertility", "HexPlants.organicFertility", "HexPlants.warmest", "HexPlants.coldest", "HexPlants.perennialShare", "HexFood.cerealGround", "HexFood.foodTrees",
            "HexFood.cereal", "HexFood.rootsCeiling", "HexSmallLife.rockKopje", "HexSmallLife.rockChukar", "HexSmallLife.rockHides",
            "HexSmallLife.meanTemp", "HexSmallLife.annualRain", "HexSmallLife.rainSeen", "HexSmallLife.soilReach", "HexFauna.groundShelter",
            // Rates and the week's passing water: flows over a step, not water held.
            "HexHydrology.lakeRain", "HexHydrology.lakeEvap", "HexHydrology.flow", "HexHydrology.flood", "HexHydrology.soak",
            "HexHydrology.soakTarget", "HexHydrology.runoffMm", "HexPlants.litterfall", "HexPlants.browsing", "HexPlants.grazing",
            "HexPlants.rooting", "HexPlants.trampling", "HexPlants.trodden", "HexSmallLife.washedKg", "HexSmallLife.laidKgM2", "HexSmallLife.leaving",
            "HexSmallLife.newborn", "HexFauna.bornThisWeek", "HexFauna.eggsTakenThisWeek", "HexSmallLife.groupCarrionRate", "HexSmallLife.groupCarrionFound", "HexSmallLife.groupCarrionRateLast", "HexSmallLife.carrionFlow", "HexSmallLife.residentCarrionRate", "HexSmallLife.vultureCarrionRate", "HexSmallLife.vultureColonyRates", "HexSmallLife.carrionRotRate", "HexFauna.groupKilled", "HexFauna.huntedLately", "HexFauna.huntedYoungLately",
            // The nest robbers as the step began, a reading of the animals' stocks.
            "HexFauna.nestRobbers",
            // The week's food left uneaten, a reading of the plants' stocks, not one of its own.
            "HexFauna.spareGrass", "HexFauna.spareBrowse", "HexFauna.spareFruit", "HexFauna.spareMast", "HexFauna.spareRoots", "HexFauna.spareSeed", "HexFauna.feedShare", "HexFauna.huntSplit", "HexSmallLife.litterDry", "HexSmallLife.ringWood", "HexSmallLife.ringBands", "HexSmallLife.ringBandsLast",
            // How hard the residents took each food lately, 0..1: a memory, not matter.
            "HexFauna.patchWorn",
            // Shares, states and memories, 0..1 or days or degrees.
            "HexDrinkingWater.water", "HexDrinkingWater.waterKm", "HexDrinkingWater.deep", "HexDrinkingWater.dug", "HexDrinkingWater.well", "HexDrinkingWater.snowWater", "HexDrinkingWater.iced", "HexPlants.gdd", "HexPlants.moisture", "HexPlants.opened",
            "HexPlants.shrubShoots", "HexPlants.treeShoots", "HexPlants.animalSeed", "HexPlants.green", "HexPlants.hayFresh", "HexPlants.grassAge",
            "HexPlants.growFrom", "HexPlants.growSpan", "HexPlants.greenOpen", "HexPlants.greenSeep", "HexPlants.greenWet",
            "HexPlants.greenShade", "HexPlants.glade", "HexPlants.usualDryWeeks", "HexPlants.gladeFell", "HexPlants.gladeBurnt", "HexPlants.gladeClosed", "HexPlants.trails", "HexPlants.treeSeed", "HexPlants.shrubSeed", "HexFires.burnt", "HexFires.burning", "HexFires.stepBurning", "HexFires.wholeBurning",
            "HexFauna.waterC", "HexFauna.fed", "HexFauna.fedByFood", "HexPlants.grassMade", "HexPlants.browseMade", "HexFood.fruitMade", "HexFood.mastMade", "HexFood.dryMonths", "HexFood.summerSum", "HexFood.summerDays", "HexFood.summerLast", "HexFood.summerPrev", "HexFood.mastWeather", "HexFood.rootsMade", "HexFood.seedMade", "HexFauna.protein", "HexFauna.fear", "HexFauna.peopleNear", "HexFauna.persecuted", "HexFauna.usual", "HexFauna.forageSodiumAt", "HexFauna.outbreak", "HexFauna.damp", "HexFauna.wetGrazed", "HexFauna.youngShare", "HexFauna.sharers", "HexFauna.shared", "HexFauna.gameMean", "HexFauna.foodMean", "HexFauna.foodRef", "HexFauna.foodRefWeights",
            "HexFauna.fedByMonth", "HexFauna.reserve", "HexFauna.autumnFed", "HexFauna.dry", "HexFauna.arrive", "HexFauna.worth", "HexFauna.moverYoung", "HexFauna.bred", "HexFauna.moverFat", "HexFauna.moverSpent", "HexFauna.spent", "HexFauna.bold", "HexFauna.leaving", "HexFood.domestic", "HexFood.fieldDomestic", "HexFood.fieldPulse", "HexFood.ripePulse", "HexFood.fieldDays", "HexFood.fieldStress", "HexFood.fieldSoil", "HexFood.fieldWorn", "HexFood.fieldCover", "HexFood.cleared", "HexFood.croppedNow", "HexFood.wildCover", "HexSmallLife.pollination",
            "HexSmallLife.insectFrom", "HexSmallLife.harass", "HexSmallLife.spreadWeight", "HexSmallLife.returning",
            // For the check and the viewer: heads held hungry with no better place next door, and one kind's spill last week.
            "HexFauna.stuck", "HexFauna.climbed", "HexFauna.flowEast", "HexFauna.flowSouth", "HexFauna.flowOut",
            // The strongest hunting party in each place last week, a strength the residents' rivals keep away from.
            "HexFauna.strongest",
            // Ash is mm of rock, not living or dead matter; the grass that fell to the litter is a memory of the stand (the
            // litter holds its mass).
            "HexPlants.ash", "HexPlants.hayFallen",
            // The leaf grazed and not yet grown again: a memory of the sward (the herbs hold its mass).
            "HexPlants.leafGrazed",
            // Weeks of drought the woody plants have had, not matter.
            "HexPlants.droughtShrub", "HexPlants.droughtTree",
            // Part of a stock already counted, or a sum of stocks: the nests are part of their kinds; birds sum [bird];
            // the week's carcasses pass to the carrion within the step (booked as a flow each way); what is left to
            // graze or browse is part of the plants.
            // The soil's top layer is part of the soil water; the light shares are scratch.
            "HexHydrology.soilTop", "HexHydrology.soilTopShade", "HexHydrology.light", "HexHydrology.lastTranspired", "HexHydrology.transpired", "HexHydrology.demandMm", "HexHydrology.bypassMm", "HexHydrology.woodyTopMm", "HexHydrology.woodyDeepMm", "HexHydrology.evaporatedMm",
            "HexSmallLife.young", "HexSmallLife.birds", "HexFauna.carcassKg", "HexFauna.grazeLeft", "HexFauna.browseLeft",
            // Counted as heads, not mass (a boundary choice): eagles.
            "HexSmallLife.eagles",
            // Ledgers for checks.
            "HexFauna.huntedByResidents", "HexFood.ripenedNow", "HexFood.wildRipeNow", "HexFood.wildShedNow", "HexFood.shrubFruitNow", "HexFood.treeFruitNow", "HexFood.shrubFruitLastYear", "HexFood.treeFruitLastYear", "HexFood.fieldFateNow", "HexFood.fieldFateLastYear", "HexSmallLife.grubsDug", "HexSmallLife.herpLedger", "HexSmallLife.herpTakenBy",
            "HexSmallLife.tortLedger", "HexSmallLife.tortTakenBy",
        ).toSet()
    }
}

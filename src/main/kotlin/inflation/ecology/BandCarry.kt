package inflation.ecology

/** What becomes of a band's field when a band splits off it ([Band.splitInto]). */
enum class OnSplit {
    /** The new band gets a copy. */
    COPIED,
    /** Divided between the two by heads. */
    SHARED,
    /** Its practised people go one way or the other, drawn person by person. */
    DRAWN,
    /** Each band's own adults. */
    SET,
    /** The new band starts as any new band does; the old keeps its own. */
    FRESH,
    /** A choice its ways make afresh each week. */
    CHOSEN,
    /** Kept animals, by their contract's own rules ([Herd.CARRY], [Dogs.CARRY]). */
    CONTRACT,
}

/** What becomes of a band's field when another band joins it ([Band.absorb]). */
enum class OnJoin {
    /** The better of the two. */
    MAX,
    /** Known to either. */
    ANY,
    /** Added together. */
    SUM,
    /** Blended by the two bands' adults (kit's make by its amount, salting by the dried food, insects by the dried food and seed, grain's by the seed, tameness by the animals). */
    BLENDED,
    /** The joining band's is lost; the band keeps its own. */
    LOST,
    /** A choice its ways make afresh each week. */
    CHOSEN,
    /** Kept animals, by their contract's own rules ([Herd.CARRY], [Dogs.CARRY]). */
    CONTRACT,
}

/** [Band.CARRY]: each field's rule, as [Band.splitInto] and [Band.absorb] carry it out. */
internal fun carryRules(): Map<String, Pair<OnSplit, OnJoin>> {
    val r = LinkedHashMap<String, Pair<OnSplit, OnJoin>>()
    fun rule(split: OnSplit, join: OnJoin, vararg fields: String) { for (f in fields) r[f] = split to join }
    // Know-how and lore.
    rule(OnSplit.COPIED, OnJoin.MAX, "skills", "plants", "renown", "grudge")
    rule(OnSplit.COPIED, OnJoin.ANY, "knowsSkill", "knows", "known", "favoursLog")
    rule(OnSplit.DRAWN, OnJoin.SUM, "holders")
    rule(OnSplit.COPIED, OnJoin.SUM, "heard", "heardOf", "heardTotem", "heardBurial", "heardLivelihood", "heardStyle")
    rule(OnSplit.COPIED, OnJoin.LOST, "totem", "marksChosen", "totemBroken", "burialWay", "disputeWay", "style", "styleChosen", "heldLivelihood", "livelihoodHold", "livedOther", "livelihoodChosen")
    rule(OnSplit.FRESH, OnJoin.SUM, "burialOwed", "riteOwed", "riteAsked", "riteSpare", "walkOwed", "visitOwed", "labourOwed")
    rule(OnSplit.FRESH, OnJoin.LOST, "riteFood", "visitShare")
    rule(OnSplit.FRESH, OnJoin.LOST, "riteDue", "riteTrip")
    rule(OnSplit.COPIED, OnJoin.LOST, "lastUsed", "seasonPlace", "seasonQ", "monthSupply", "monthSupplySq", "supplyMonth", "supplySum", "supplyWeeks", "weekSupply", "weekYield", "weekWarmth", "weekMoved", "freeShare", "leanDays", "fatLow", "weeks", "traditions", "words", "rite", "riteStrength", "riteHeld", "riteKept", "farRiteYear", "beliefYears", "strain", "omenPlace", "omenMonth", "omenYear", "omenWeight", "deathsUsual", "wantSteps", "wantBroke", "wantUsual", "mind", "foreseenAt", "homes", "lastMet", "sightings", "forageReturn", "cropWorthSeen", "cropDaysSeen", "newsYield", "newsAt", "newsNext")
    // (A person's days of larder: a split halves the larder and the people alike; a joining band's larder is added to its own.)
    rule(OnSplit.COPIED, OnJoin.BLENDED, "larderSeen")
    rule(OnSplit.COPIED, OnJoin.BLENDED, "unevenness")
    // (What its people foresaw: a joining band's people bring theirs.)
    rule(OnSplit.COPIED, OnJoin.BLENDED, "foreseenShares")
    // Health.
    rule(OnSplit.COPIED, OnJoin.BLENDED, "sick", "immune", "hurt", "lame")
    rule(OnSplit.FRESH, OnJoin.LOST, "cleaned", "nursed", "beastLoss")
    // People.
    rule(OnSplit.SET, OnJoin.SUM, "lastAdults")
    rule(OnSplit.SHARED, OnJoin.SUM, "elders", "ageStage", "goods", "spare")
    rule(OnSplit.COPIED, OnJoin.BLENDED, "raidDeathRate", "kit", "fine", "glassy", "made", "salted", "dryDepth", "pests", "leanLost", "sodiumShort", "sodiumWant", "lineage", "inbred", "sisu")
    // Camp, home and raids.
    // (Its spread over its ground: a new band starts wholly at its own home, [flowSpreads]; a band joined keeps its own.)
    rule(OnSplit.FRESH, OnJoin.LOST, "spread", "spreadHex", "lasting")
    // (Its time at home goes with the households that leave, as its weeks at camp do.)
    rule(OnSplit.COPIED, OnJoin.LOST, "homeTime")
    rule(OnSplit.COPIED, OnJoin.LOST, "campWeeks", "stayWeeks", "campPlace", "appointment", "houseHex", "house", "drivenFrom", "drivenBy", "homeEarth", "homeWalls", "homeGroundC", "palisade", "fire",
        "houseLives", "houseFood", "foodFrom", "fishPull", "weaningFood", "waterShort", "weirFood", "weirTend", "pitFood", "pitTend", "toolWork")
    rule(OnSplit.FRESH, OnJoin.LOST, "cache", "cacheKgPer", "cachePlace", "raid", "unlucky",
        "shelter", "atHome", "nightWood", "hearthWood", "spareDays", "restSaved", "dryAsk", "driedLast", "skinAsk", "weirPull", "pitPull", "houseLivesWeek", "houseFoodWeek")
    // Ties.
    rule(OnSplit.COPIED, OnJoin.MAX, "ties")
    // (Favours stay with the band that was helped or helped: the new band owes and is owed nothing.)
    rule(OnSplit.FRESH, OnJoin.SUM, "favours", "labourFrom")
    // (Its leader stays with it: an offshoot starts with none; of two joining, the greater leads.)
    rule(OnSplit.FRESH, OnJoin.MAX, "lead", "leadHeirs")
    rule(OnSplit.FRESH, OnJoin.LOST, "buildShort", "labourUsed", "leavingDying", "leavingHouse")
    // Wealth and animals.
    rule(OnSplit.SHARED, OnJoin.SUM, "ornaments", "exotic", "ornamentWorth", "soft")
    // (In whose style its ornaments were made: the offshoot takes pieces in the same mix; joined, blended by their worth.)
    rule(OnSplit.COPIED, OnJoin.BLENDED, "artMix")
    rule(OnSplit.COPIED, OnJoin.BLENDED, "seedDomestic", "seedPulse", "grainDomestic")
    rule(OnSplit.SHARED, OnJoin.SUM, "seedCorn")
    // (The salt a step its people's want takes: split with the people, added on joining.)
    rule(OnSplit.SHARED, OnJoin.SUM, "saltWantStep")
    rule(OnSplit.CONTRACT, OnJoin.CONTRACT, "herds", "dogs")
    // (The crop stays with the band that sowed it: an offshoot sowed nothing, and a joining band's crop is left to whoever reaps it.)
    rule(OnSplit.FRESH, OnJoin.LOST, "sownPlace", "sownKg", "seedKept", "sinceSowed", "seedTarget", "grindOwed")
    rule(OnSplit.COPIED, OnJoin.LOST, "sinceRaided")
    // Its ways' choices.
    rule(OnSplit.CHOSEN, OnJoin.CHOSEN, "storeShare", "will", "makeFirst", "effort")
    return r
}

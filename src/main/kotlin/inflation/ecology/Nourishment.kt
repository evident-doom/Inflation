package inflation.ecology

/**
 * What a kg of each food nourishes, in one unit for every kind: the kg of green forage, dry matter of quality 1 ([gutFill]'s
 * scale), about [UNIT_KCAL] of metabolisable energy (fresh temperate grass 10-11 MJ/kg DM, so 2.4-2.6 Mcal). On that unit
 * the allometric rule ([Allometry.dailyIntakeKg]) gives every kind the same need for its size, 0.08 M^0.75 a day, some 2.9
 * times Kleiber's basal 70 kcal M^0.75: a hunter's 0.2 M^0.75 kg of prey is that need at [PREY]. A kind's need stays in its
 * own kg ([Species.dailyIntakeKg]); a kg of food feeds [Species.needScale] times its energy here, in kg of that need.
 */
object Nourishment {
    const val UNIT_KCAL = 2500f
    /** Wild fruit and berries, dry: Hadza berries some 320 kcal/100 g dry matter (Murray et al. 2001). */
    const val FRUIT = 1.3f
    /**
     * Wild roots and tubers, dry: much of their bulk is fibre the gut does not use (Hadza tubers, Schoeninger et al. 2001;
     * only a third to two thirds of their glucose absorbed, Schnorr et al. 2015): about 2.5 kcal/g, as middling forage.
     */
    const val ROOTS = 1f
    /**
     * Acorns and nuts as they fall, dry, shell and all ([inflation.ecology.HexFood.mast]): English oak kernel some 17.4 MJ/kg
     * gross (Pak J Bot paper 7852, Q. robur), and by Atwater's factors on 6.1% fat, 6.1% protein and 76% carbohydrate dry
     * (ICBC 2024, Q. robur kernel flour) at most 3.8 kcal/g, part of that carbohydrate fibre; USDA SR "nuts, acorns, dried"
     * (American oaks, fattier) 5.1. The shell some fifth of the dry acorn (from memory, not checked): some 3,000 kcal/kg.
     */
    const val MAST = 3000f / UNIT_KCAL
    /** Grain and grass seed, dry: einkorn 369 kcal/100 g (USDA FDC); raw seed's poor digestion is [seedValue]'s. */
    const val GRAIN = 1.5f
    /**
     * A kg of prey killed, the parts left included, as a hunter's need counts it: what keeps the allometric rule's
     * 0.2 M^0.75 kg of prey at the same need as 0.08 M^0.75 kg of forage (0.08/0.2). Some 1 kcal/g: a vertebrate's
     * body is some 1.5-1.8 kcal/g fresh, of which the hunter eats most and digests some nine tenths. Small prey and
     * carrion the same.
     */
    const val PREY = 0.4f
    /** Lean wild meat as butchered: raw deer 120 kcal/100 g (USDA SR "game meat, deer, raw"). */
    const val MEAT = 0.48f
    /** Freshwater fish as caught and cleaned: about 110 kcal/100 g (USDA SR carp 127, pike 88, trout 119). */
    const val FISH = 0.44f
    /** Goat's milk as milked: 69 kcal/100 g (USDA SR "milk, goat, fluid"); sheep's is richer, cows' leaner. */
    const val MILK = 0.276f
    /** Small finds, eggs, insects, honey: about 150 kcal/100 g as a guess at the mix (eggs 143, honey 304); no source for the mix. */
    const val FINDS = 0.6f

    /** Fat rendered from bones (grease) or marrow: 9 kcal/g (Atwater's factor for fat). */
    const val GREASE = 9000f / UNIT_KCAL

    /*
     * The share of each food's energy that is protein (4 kcal/g). Lean wild meat: raw deer 23 g protein in 120 kcal
     * (USDA SR "game meat, deer, raw"), rabbit 22 g in 114: three quarters. Freshwater fish 0.56-0.88 (USDA SR carp, trout,
     * pike). Wild fruit a few per cent (USDA SR blackberries 13%, figs 4%); roots some 8% (potato 10%, wild tubers less);
     * grain some 15% (wheat 13 g in 340 kcal). Small finds a guess at eggs (33%), insects (half) and honey (none).
     */
    const val PROTEIN_MEAT = 0.75f
    const val PROTEIN_FISH = 0.7f
    const val PROTEIN_FRUIT = 0.06f
    const val PROTEIN_ROOTS = 0.08f
    const val PROTEIN_GRAIN = 0.15f
    const val PROTEIN_FINDS = 0.3f
    /**
     * The most of people's need protein can meet: the liver makes urea from only so much a day, and lean meat eaten beyond
     * that feeds by its fat alone ("rabbit starvation"; Speth & Spielmann 1983). Hunter-gatherers' diets hold 19-35% of
     * their energy as protein (Cordain et al. 2000); the physiological ceiling is put at 30-41% (secondary review).
     */
    const val PROTEIN_MOST = 0.35f
    /**
     * The share of people's energy their appetite aims to have as protein ("protein leverage": people on a diet diluted from
     * 15% protein to 10% ate some 12% more energy to make up its protein, Gosby et al. 2011; Simpson & Raubenheimer 2005).
     * Short of it, a band values protein-rich food above its energy in choosing what to forage ([PROTEIN_LEVER]).
     */
    const val PROTEIN_AIM = 0.15f
    /**
     * How strongly a band short of [PROTEIN_AIM] weighs a food by its protein against the aim in choosing: weight x (1 +
     * PROTEIN_LEVER x short x (protein share - aim)), short the share of the aim last week's meals missed. Fitted (an
     * estimate: the Aché hunt at about 830 kcal/h against 850-1,200 from palm starch, and live mostly on meat).
     */
    const val PROTEIN_LEVER = 2f

    /**
     * People's need, units a day: a Hadza adult spends some 2,250 kcal a day (Pontzer et al. 2012: men 2,649, women
     * 1,877), below the allometric rule's 1.6 units for 55 kg.
     */
    const val PEOPLE_NEED = 2250f / UNIT_KCAL
}

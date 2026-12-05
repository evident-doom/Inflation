package inflation.ecology

import kotlin.test.Test
import kotlin.test.assertTrue

class CatalogueTest {
    @Test
    fun `people alone move by a learned mover whatever they eat, every beast lives as a resident`() {
        assertTrue(Catalogue.all.filter { it.human }.all { it in Catalogue.learned })
        // (Since the packs went in #826, HexGroups takes no other kind as a group: a beast here stops the run at world setup.)
        assertTrue(Catalogue.learned.all { it.human && !Catalogue.resident(it) }, "learned: ${Catalogue.learned.map { it.name }}")
        assertTrue(Catalogue.residentHunters.none { it in Catalogue.learned })
        assertTrue(Catalogue.migratory.all { Catalogue.resident(it) && it !in Catalogue.learned })
        assertTrue(Catalogue.residentsLast.all { it in Catalogue.residentHunters && it !in Catalogue.learned })
        // (One rule for every beast of prey living as a resident: Olli 2026-12-05.)
        assertTrue(Catalogue.all.filter { Catalogue.resident(it) && Catalogue.beastOfPrey(it) }.all { it in Catalogue.residentRivals })
    }

    @Test
    fun `every kind sits at its fixed id`() {
        for ((i, s) in Catalogue.all.withIndex()) assertTrue(s.id == i && s.index == i, "${s.name}: id ${s.id}, index ${s.index}, at $i")
        // (The ids the saved worlds and networks were made with.)
        assertTrue(Catalogue.GAZELLE.id == 0 && Catalogue.ELEPHANT.id == 14 && Catalogue.WOLF.id == 15 && Catalogue.HUMAN.id == 21 && Catalogue.ROE_DEER.id == 22)
    }

    @Test
    fun `every kind's record adds up`() {
        for (s in Catalogue.all) {
            val d = s.diet
            val diet = d.total
            assertTrue(kotlin.math.abs(diet - 1f) < 1e-3f, "${s.name}: diet shares sum to $diet")
            s.activity?.let { assertTrue(kotlin.math.abs(it.sum() - 1f) < 1e-3f, "${s.name}: activity sums to ${it.sum()}") }
            // (A carcass is less than the animal: guts, blood and the rest are not in it.)
            val p = s.products
            val carcass = p.meat + p.fat + p.hide + p.bone + p.sinew + p.hornOrAntler
            assertTrue(carcass < 0.9f * s.massKg, "${s.name}: products of $carcass kg from a ${s.massKg} kg animal")
        }
    }
}

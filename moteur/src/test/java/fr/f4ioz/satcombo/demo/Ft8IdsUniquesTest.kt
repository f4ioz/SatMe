package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The FT8 transmit panel's ids are unique: seen 07/12, the « noter au carnet tout seul » box and the hand-note card both
 * had `f8tx-noter`, so the page ticked the card and the box always showed unticked although the setting was on.
 */
class Ft8IdsUniquesTest {
    @Test fun aucun_id_en_double_dans_le_panneau_emission() {
        val html = Ft8EmissionJs.BARRE + Ft8EmissionJs.BANDEAU + Ft8EmissionJs.HTML
        val ids = Regex("""\bid="([^"$]+)"""").findAll(html).map { it.groupValues[1] }.toList()
        val doubles = ids.groupBy { it }.filterValues { it.size > 1 }.keys
        assertTrue("ids en double : $doubles", doubles.isEmpty())
    }

    @Test fun la_case_noter_suit_le_reglage() {
        assertTrue(Ft8EmissionJs.HTML.contains("""<input type="checkbox" id="f8tx-noter-auto""""))
        assertEquals(1, Regex("""g\('f8tx-noter-auto'\)\.checked = X\.noterAuto !== false""").findAll(Ft8EmissionJs.CODE).count())
    }
}

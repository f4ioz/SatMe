package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalPassageDuPassageTest {
    // The ISS followed 20:55:59 to 21:06:45, then RS-44 from 21:07:29 to 21:13:02 (both above the horizon together).
    private val iss = JournalPassage.Entree(25544, "ISS", 1_000_000L, 1_646_000L)
    private val rs44 = JournalPassage.Entree(44909, "RS-44", 1_690_000L, 2_023_000L)

    @Test fun une_image_de_l_iss_finie_apres_le_changement_de_satellite_reste_a_l_iss() {
        val finie = 1_700_000L          // after the follow went over to RS-44, inside its window (2 min margin)
        assertTrue(JournalPassage.duPassage("ISS", finie, iss.copy(finMs = 1_800_000L)))
        assertFalse(JournalPassage.duPassage("ISS", finie, rs44))
    }

    @Test fun un_evenement_sans_satellite_se_rattache_par_l_heure_seulement() {
        assertTrue(JournalPassage.duPassage("", 1_700_000L, rs44))
        assertFalse(JournalPassage.duPassage("", 5_000_000L, rs44))
    }

    @Test fun les_noms_differents_d_un_meme_satellite_se_reconnaissent() {
        assertTrue(JournalPassage.duPassage("ISS (ZARYA)", 1_100_000L, iss))
        assertTrue(JournalPassage.duPassage("RS-44", 1_800_000L, rs44))
    }
}

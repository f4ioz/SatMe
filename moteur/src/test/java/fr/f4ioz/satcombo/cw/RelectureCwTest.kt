package fr.f4ioz.satcombo.cw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RelectureCwTest {
    @Test fun le_decodeur_relit_ce_qui_est_manipule() {
        for (wpm in listOf(12, 18, 25)) {
            val t = "CQ CQ DE F4IOZ F4IOZ K"
            assertEquals("à $wpm mots/min", t, RelectureCw.relis(t, wpm))
        }
    }

    @Test fun un_rapport_avec_chiffres_est_relu() {
        assertEquals("F5ABC DE F4IOZ UR 599 599 73", RelectureCw.relis("F5ABC DE F4IOZ UR 599 599 73", 20))
    }

    @Test fun l_echo_avance_caractere_par_caractere() {
        assertEquals("", RelectureCw.fait("CQ DE F4IOZ", 18, 0))
        val moitie = RelectureCw.fait("CQ DE F4IOZ", 18, 1500)
        assertTrue(moitie, moitie.isNotEmpty() && "CQ DE F4IOZ".startsWith(moitie))
        assertEquals("CQ DE F4IOZ", RelectureCw.fait("CQ DE F4IOZ", 18, 60_000))
    }
}

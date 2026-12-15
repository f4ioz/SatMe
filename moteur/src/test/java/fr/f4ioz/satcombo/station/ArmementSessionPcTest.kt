package fr.f4ioz.satcombo.station

import org.junit.Assert.*
import org.junit.Test

class ArmementSessionPcTest {
    @Test fun sans_armement_manuel_pret_des_que_l_indicatif_est_valide() {
        var c = "F4IOZ"
        val a = ArmementSession({ c }, manuel = false)
        assertTrue(a.armee); assertNull(a.refus()); assertFalse(a.json().has("mot"))
        c = "N0CALL"; assertFalse(a.armee); assertNotNull(a.refus())
        c = ""; assertNotNull(a.refus())
    }
    @Test fun avec_armement_manuel_rien_n_est_arme_d_office() {
        val a = ArmementSession({ "F4IOZ" })
        assertFalse(a.armee); assertNotNull(a.refus())
    }
}

package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacrosCwChampsTest {
    @Test fun les_nouveaux_champs_sont_remplis() {
        val (t, e) = MacrosCw.developpe("{LUI} DE {MOI} NAME {NOM} QTH {QTH} NR {NR}", "F4IOZ", "F5ABC", "JN18", "599", "Olivier", "Paris", 7)
        assertNull(e)
        assertEquals("F5ABC DE F4IOZ NAME OLIVIER QTH PARIS NR 007", t)
    }

    @Test fun un_champ_vide_est_refuse_avec_la_raison() {
        val (t, e) = MacrosCw.developpe("NAME {NOM}", "F4IOZ", "", "JN18")
        assertNull(t)
        assertTrue(e!!, e.contains("prénom"))
    }

    @Test fun les_modeles_sont_tous_manipulables() {
        for (m in MacrosCw.MODELES) {
            assertEquals(m.nom, MacrosCw.nettoie(m.texte), m.texte.uppercase())
            val (t, e) = MacrosCw.developpe(m.texte, "F4IOZ", "F5ABC", "JN18", "599", "Olivier", "Paris", 1)
            assertTrue(m.nom + " : " + e, t != null && t.length <= MacrosCw.TEXTE_MAX)
        }
    }

    @Test fun le_numero_est_sur_trois_chiffres() {
        assertEquals("001", MacrosCw.numero(1)); assertEquals("123", MacrosCw.numero(123)); assertEquals("1000", MacrosCw.numero(1000))
        assertTrue(MacrosCw.utiliseNumero("{LUI} {RST} {NR}")); assertTrue(!MacrosCw.utiliseNumero("CQ DE {MOI}"))
    }
}

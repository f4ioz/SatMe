package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.domain.LocatorPartenaire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocatorPartenaireTest {
    @Test fun `un locator valide a 4 ou 6 caracteres`() {
        assertTrue(LocatorPartenaire.valide("JN18")); assertTrue(LocatorPartenaire.valide("kp03ab")); assertTrue(LocatorPartenaire.valide(" IN88 "))
        assertFalse(LocatorPartenaire.valide("")); assertFalse(LocatorPartenaire.valide(null)); assertFalse(LocatorPartenaire.valide("JN1"))
        assertFalse(LocatorPartenaire.valide("JN188")); assertFalse(LocatorPartenaire.valide("ZZ99")); assertFalse(LocatorPartenaire.valide("RR73"))
    }

    @Test fun `l'indicatif de base perd son prefixe et son suffixe`() {
        assertEquals("R1CR", LocatorPartenaire.base("SM/R1CR")); assertEquals("F4IOZ", LocatorPartenaire.base("F4IOZ/P"))
        assertEquals("R1CR", LocatorPartenaire.base("<SM/R1CR>")); assertEquals("F4IOZ", LocatorPartenaire.base("EA8/F4IOZ/P"))
    }

    @Test fun `le locator vient d'un autre message de la meme base`() {
        val messages = listOf<Pair<String?, String?>>("F4ABC" to "JN18", "R1CR" to null, "SM/R1CR" to "KP03", "K9ZZ" to "EM10")
        assertEquals("KP03", LocatorPartenaire.dansFlux("SM/R1CR", messages))
        assertEquals("KP03", LocatorPartenaire.dansFlux("<R1CR>", messages))
        assertNull(LocatorPartenaire.dansFlux("W1AW", messages))
        // An invalid square is not taken.
        assertNull(LocatorPartenaire.dansFlux("R1CR", listOf("R1CR" to "RR73")))
    }

    @Test fun `l'origine QRZ d'un indicatif compose dit que c'est le domicile`() {
        assertEquals(LocatorPartenaire.ORIGINE_QRZ, LocatorPartenaire.origineQrz("F4IOZ"))
        val o = LocatorPartenaire.origineQrz("SM/R1CR")
        assertTrue(o, o.startsWith(LocatorPartenaire.ORIGINE_QRZ) && o.contains("domicile de R1CR") && o.contains("SM/R1CR"))
    }
}

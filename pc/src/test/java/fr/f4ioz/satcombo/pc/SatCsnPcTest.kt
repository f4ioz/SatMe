package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SatCsnPcTest {
    private val SUIT = """{"mode":1,"az":123.4,"el":45.6,"rotEnable":-1,"continuous":-1,"msg":"Tracking","satName":"RS-44","ttlos":412}"""
    private val REPOS = """{"mode":0,"az":180,"el":95,"rotEnable":-1,"msg":""}"""

    @Test fun `rien n'est demande quand la liaison n'est pas un S A T`() {
        var appels = 0
        val s = SatCsnPc({ null }, { appels++; SUIT }, demarre = false)
        s.tic()
        assertEquals(0, appels); assertFalse(s.json().getBoolean("actif")); assertNull(s.conflit())
    }

    @Test fun `l'etat du boitier est lu sur son track et dit s'il suit seul`() {
        var maintenant = 1_000_000L; var texte: String? = SUIT; var adresse = ""
        val s = SatCsnPc({ "rotator.local" }, { adresse = it; texte }, { maintenant }, demarre = false)
        s.tic()
        assertEquals("http://rotator.local/track", adresse)
        val j = s.json()
        assertTrue(j.getBoolean("actif")); assertTrue(j.getBoolean("joignable")); assertTrue(j.getBoolean("suitSeul"))
        assertEquals("RS-44", j.getString("satNom")); assertNotNull(s.conflit()); assertTrue(j.getString("conflit").contains("RS-44"))
        // Idle: no reason to hold back. The mast past 90° of elevation is « retourné ».
        texte = REPOS; maintenant += 3_000; s.tic()
        assertNull(s.conflit()); assertTrue(s.json().getBoolean("retourne"))
        // The box gone: said, and still no reason to hold back.
        texte = null; maintenant += 60_000; s.tic()
        val j2 = s.json(); assertFalse(j2.getBoolean("joignable")); assertTrue(j2.getString("erreur").contains("ne répond pas")); assertNull(s.conflit())
    }
}

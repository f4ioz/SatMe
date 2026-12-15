package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertTrue
import org.junit.Test

class EmeStopTest {
    /** The station's STOP (Échap, the red TX light) halts the EME too, and every EME transmit button has its STOP beside it. */
    @Test fun `le STOP general arrete aussi l'EME et chaque bouton d'emission a son STOP`() {
        val page = PagePc.HTML
        assertTrue(page.contains("'api/eme/tx?action=stop'"))
        assertTrue(page.contains("EME.tx.emet || EME.tx.restantes > 0"))
        val js = OngletEmePc.HTML
        val echo = js.indexOf("onclick=\"emeEcEnvoie()\"")
        assertTrue(echo > 0 && js.indexOf("onclick=\"emeTxStop()\"", echo) in echo..echo + 400)
        val envoi = js.indexOf("id=\"eme-tx-envoi\"")
        assertTrue(envoi > 0 && js.indexOf("onclick=\"emeTxStop()\"", envoi) in envoi..envoi + 400)
        assertTrue(OngletEmePc.JS.contains("arretEmissions()"))
    }
}

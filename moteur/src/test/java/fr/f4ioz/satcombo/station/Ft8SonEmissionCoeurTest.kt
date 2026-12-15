/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The FT8 core's side of the sound setting, on a fake rig: nothing keyed without the click on « Tester en émission », STOP lets the PTT go
 * and ends the test, the diagnosis read on demand and shown to the page, the level sent measured for the bargraph.
 */
class Ft8SonEmissionCoeurTest {

    private class Ecoute : Ft8Ecoute {
        override val mode = "FT8"
        override val entendus: List<Ft8Entendu> = emptyList()
        override var enMarche = false
        override var presse = false
        override var derniereTrancheDecodee = Long.MAX_VALUE / 2
        override var qsoEnCours: Ft8Decodeur.Apriori? = null
    }

    @Volatile private var cle = false
    @Volatile private var appuis = 0
    private val poste = object : Ft8Poste {
        override fun refus(): String? = null
        override fun appuie(client: String, distant: Boolean, adresse: String): String? { cle = true; appuis++; return null }
        override fun vie(client: String) = cle
        override fun relache(raison: String) { cle = false }
        override fun tenuPar(client: String) = cle
        override fun raisonEtat() = ""
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? = null
        override fun sonVers() = JSONObject()
    }
    private val t = 1_700_000_010_000L
    private val cartePrise = ArrayList<String?>()

    private fun coeur(): Ft8EmissionCoeur {
        val c = Ft8EmissionCoeur(StockageMemoire(), Ecoute(), poste, { "F4IOZ" }, { "JN18FS" }, horloge = { t })
        c.mesuresPoste = object : Ft8EmissionCoeur.MesuresPoste {
            override fun menus() = MenusModulation(3, 0)
            override fun metres() = Mesure(0, 0)
            override fun surVoieTx(bloc: () -> Unit) = bloc()
            override fun reseau() = false
        }
        c.coteCarte = object : Ft8EmissionCoeur.CoteCarte {
            override fun carte() = ChaineSon.Carte(ChaineSon.EtatCarte.RENUMEROTEE, "CODEC [plughw:1,0]", "hw:1 → hw:2", "CODEC [plughw:2,0]", 2)
            override fun mixer() = ChaineSon.Mixer("PCM", 82, -23.0, true)
            override fun carteReglee() = "CODEC [plughw:1,0]"
            override fun prendCarte(nom: String?): String? { cartePrise += nom; return null }
            override fun regleMixer(pourcent: Int, actif: Boolean): String? = null
        }
        return c
    }

    private fun attends(ms: Long = 5_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(10) }
    }

    @Test fun rien_n_est_emis_sans_le_clic_et_la_verification_ne_cle_pas() {
        val c = coeur()
        repeat(50) { c.tic(t) }
        c.lanceDiagnostic("vérification demandée")
        attends { c.json().getJSONObject("sonTx").getJSONObject("diag").has("maillons") }
        assertEquals(0, appuis); assertFalse(cle)
        val d = c.json().getJSONObject("sonTx").getJSONObject("diag")
        // No over yet: SatMe's sound not read; the card renumbered is the first fault, with its fix.
        assertEquals("carte", d.getString("premier"))
        assertEquals(2, d.getJSONObject("carte").getInt("index"))
        assertEquals("PCM", d.getJSONObject("mixer").getString("controle"))
        assertNull(c.corrigeSon("carte")); assertEquals(listOf<String?>(null), cartePrise)
        assertEquals(0, appuis)
    }

    @Test fun stop_pendant_le_test_relache_le_ptt_et_finit_le_test() {
        val c = coeur()
        c.vie()
        assertNull(c.demarreTestSon())
        attends { cle }
        assertEquals(1, appuis)
        c.arrete("arrêt demandé")
        assertFalse("PTT relâché", cle)
        attends { !c.testSon.actif }
        Thread.sleep(300)
        assertFalse(cle); assertEquals("aucun autre essai après STOP", 1, appuis)
        assertEquals(false, c.testSon.ok)
        assertEquals("fini", c.json().getJSONObject("sonTx").getJSONObject("testSon").getString("phase"))
    }

    @Test fun le_test_refuse_en_demonstration() {
        val c = Ft8EmissionCoeur(StockageMemoire(), Ecoute(), poste, { "F4IOZ" }, { "JN18FS" }, horloge = { t }, simule = { true })
        c.mesuresPoste = object : Ft8EmissionCoeur.MesuresPoste {
            override fun menus() = null
            override fun metres() = null
            override fun surVoieTx(bloc: () -> Unit) = bloc()
            override fun reseau() = false
        }
        assertTrue(c.demarreTestSon()!!.startsWith("démonstration"))
        assertEquals(0, appuis)
    }

    @Test fun le_niveau_envoye_pour_le_bargraphe() {
        val c = coeur()
        val n = c.niveauJson()
        assertTrue(n.isNull("creteDb")); assertFalse(n.getBoolean("emet"))
        val a = Math.pow(10.0, -25.0 / 20)
        val pcm = ShortArray(4_800) { (Math.sin(2 * Math.PI * 1_500 * it / 48_000.0) * a * 32767).toInt().toShort() }
        c.niveauEmis.pousse(pcm, pcm.size, t - 200); c.niveauEmis.pousse(pcm, pcm.size, t)
        val m = c.niveauJson()
        assertEquals(-25.0, m.getDouble("creteDb"), 0.2); assertEquals(-28.0, m.getDouble("rmsDb"), 0.2)
    }
}

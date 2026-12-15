/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Mettre USB MOD Level à 50 % » : the one menu write, on the operator's click only, over a fake IC-9700 (nothing real is keyed). */
class ReglageUsbModTest {
    private class Ecoute(override var mode: String = "FT8") : Ft8Ecoute {
        override var entendus: List<Ft8Entendu> = emptyList()
        override var enMarche = true
        override var presse = false
        override var derniereTrancheDecodee = Long.MAX_VALUE / 2
        override var qsoEnCours: Ft8Decodeur.Apriori? = null
    }

    private class Poste : Ft8Poste {
        var cle = false; var appuis = 0
        override fun refus(): String? = null
        override fun appuie(client: String, distant: Boolean, adresse: String): String? { cle = true; appuis++; return null }
        override fun vie(client: String) = cle
        override fun relache(raison: String) { cle = false }
        override fun tenuPar(client: String) = cle
        override fun raisonEtat() = ""
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? = null
        override fun sonVers() = JSONObject().put("carte", "fausse")
    }

    private var t = 1_700_000_010_000L
    private val poste = Poste()
    private val sim = Ic9700Sim()
    private val civ = CivController().apply { pacingMs = 0L; attach(sim) }
    private var ic9700 = true
    private var reseau = false
    private var ecritures = 0

    private fun coeur(): Ft8EmissionCoeur {
        val c = Ft8EmissionCoeur(StockageMemoire(), Ecoute(), poste, { "F4IOZ" }, { "JN18FS" }, horloge = { t }, simule = { false })
        c.metAuto(false, true)
        c.mesuresPoste = object : Ft8EmissionCoeur.MesuresPoste {
            override fun menus() = runBlocking { MenusModulation(civ.readDataMod(), civ.readUsbModLevel()) }
            override fun metres(): Mesure {
                val n = c.json().getJSONObject("reglageNiveau").getDouble("niveauDb")
                return Mesure(if (n >= -10) 40 else 0, ((n + 31) * 8).toInt())
            }
            override fun surVoieTx(bloc: () -> Unit) = bloc()
            override fun reseau() = reseau
            override fun usbModEcrivable() = ic9700
            override fun ecritUsbModLevel(valeur: Int): Boolean { ecritures++; return runBlocking { civ.writeUsbModLevel(valeur) } }
        }
        return c
    }

    private fun deroule(c: Ft8EmissionCoeur, ms: Long) {
        val fin = t + ms; var k = 0
        while (t < fin) { t += 20; c.vie(); c.tic(t); if (++k % 2 == 0) c.pasReglage() }
    }

    @Test fun les_octets_ci_v_ecrits_pour_50_pour_cent() = runBlocking {
        sim.menuUsbModLevel = 194
        assertTrue(civ.writeUsbModLevel(128))
        // (frame 1A 05 then:) item 0113 | value 0128 (BCD): the same menu item as the read.
        assertArrayEquals(byteArrayOf(0x01, 0x13, 0x01, 0x28), sim.octetsEcrituresMenu.single())
        assertEquals(listOf(113), sim.ecrituresMenu)
        assertEquals(128, civ.readUsbModLevel())
    }

    @Test fun le_reglage_ne_ecrit_rien_sans_confirmation() {
        sim.menuUsbModLevel = 194
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        deroule(c, 8_800)
        assertTrue(sim.ecrituresMenu.isEmpty()); assertEquals(0, ecritures)
        assertEquals(194, sim.menuUsbModLevel)
        assertFalse(c.json().getJSONObject("reglageNiveau").getString("message").contains("USB MOD Level passé"))
    }

    @Test fun avec_confirmation_ecrit_relit_et_le_dit_dans_le_resultat() {
        sim.menuUsbModLevel = 194
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false, usbMod50 = true))
        assertEquals(128, sim.menuUsbModLevel); assertEquals(1, ecritures)
        assertTrue(poste.cle)
        deroule(c, 8_800)
        val r = c.json().getJSONObject("reglageNiveau")
        assertTrue(r.getString("message"), r.getString("message").startsWith("USB MOD Level passé de 76 % à 50 %. "))
        assertTrue(r.getBoolean("ok"))
        assertEquals(1, sim.ecrituresMenu.size)
    }

    @Test fun refus_du_poste_ou_valeur_non_prise_ne_lance_pas_le_reglage() {
        sim.menuUsbModLevel = 194; sim.ecritureUsbModRefusee = true
        val c = coeur()
        val e = c.regleNiveau(avecFil = false, usbMod50 = true)
        assertNotNull(e); assertTrue(e!!, e.contains("refusé")); assertEquals(0, poste.appuis); assertFalse(poste.cle)
        assertEquals(194, sim.menuUsbModLevel)
        val r = c.json().getJSONObject("reglageNiveau")
        assertFalse(r.getBoolean("ok")); assertTrue(r.getString("message").contains("non lancé"))
        // The rig says yes but keeps the old value: the read back catches it.
        sim.ecritureUsbModRefusee = false; sim.ecritureUsbModIgnoree = true
        val e2 = coeur().regleNiveau(avecFil = false, usbMod50 = true)
        assertNotNull(e2); assertTrue(e2!!, e2.contains("n'est pas à 50 %")); assertEquals(0, poste.appuis)
    }

    @Test fun pas_d_ecriture_sur_le_lien_reseau_data_mod_autre_ou_poste_autre_que_ic9700() {
        sim.menuUsbModLevel = 194
        reseau = true
        assertNotNull(coeur().regleNiveau(avecFil = false, usbMod50 = true))
        reseau = false; sim.menuDataMod = 5
        assertNotNull(coeur().regleNiveau(avecFil = false, usbMod50 = true))
        sim.menuDataMod = 3; ic9700 = false
        assertNotNull(coeur().regleNiveau(avecFil = false, usbMod50 = true))
        assertTrue(sim.ecrituresMenu.isEmpty()); assertEquals(0, ecritures); assertEquals(0, poste.appuis)
    }

    @Test fun le_json_dit_si_le_poste_peut_proposer_la_question() {
        val c = coeur()
        assertTrue(c.json().getJSONObject("menusPoste").getBoolean("usbModEcrivable"))
        ic9700 = false
        assertFalse(c.json().getJSONObject("menusPoste").getBoolean("usbModEcrivable"))
    }

    @Test fun la_page_ne_pose_la_question_que_dans_les_cas_prevus_et_n_ecrit_que_sur_son_bouton() {
        val js = fr.f4ioz.satcombo.demo.Ft8EmissionJs.CODE + fr.f4ioz.satcombo.demo.AssistantSonJs.CODE
        assertTrue(js.contains("Mettre à 50 % puis régler") && js.contains("Garder ") && js.contains("Annuler"))
        assertTrue(js.contains("M.sortieSonReseau") && js.contains("M.usbModEcrivable") && js.contains("p >= 45 && p <= 55"))
        assertEquals("usbMod50=1 n'est posé que par le bouton de la question", 1, Regex("'&usbMod50=1' :").findAll(js).count())
    }
}

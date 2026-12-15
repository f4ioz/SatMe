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

/** The shared FT8/FT4 transmit core on fakes: no platform, no rig, no sound card, nothing keyed for real. */
class Ft8EmissionCoeurTest {

    private class Ecoute(override var mode: String = "FT8") : Ft8Ecoute {
        override var entendus: List<Ft8Entendu> = emptyList()
        override var enMarche = true
        override var presse = false
        override var derniereTrancheDecodee = Long.MAX_VALUE / 2
        override var qsoEnCours: Ft8Decodeur.Apriori? = null
    }

    /** A fake rig TX: the keying and the samples counted. */
    private class Poste : Ft8Poste {
        var cle = false; var appuis = 0; var echantillons = 0L
        override fun refus(): String? = null
        override fun appuie(client: String, distant: Boolean, adresse: String): String? { cle = true; appuis++; return null }
        override fun vie(client: String) = cle
        override fun relache(raison: String) { cle = false }
        override fun tenuPar(client: String) = cle
        override fun raisonEtat() = ""
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? { echantillons += n; return null }
        override fun sonVers() = JSONObject().put("carte", "fausse")
    }

    /** An even FT8 slot's start. */
    private var t = 1_700_000_010_000L
    private val ecoute = Ecoute()
    private val poste = Poste()
    private var donneesPossibles = false

    private fun coeur(simule: Boolean = false, moi: String = "F4IOZ") = Ft8EmissionCoeur(StockageMemoire(), ecoute, poste, { moi }, { "JN18FS" },
        horloge = { t }, simule = { simule },
        modeDonnees = object : Ft8EmissionCoeur.ModeDonnees {
            override fun possible() = donneesPossibles
            override fun pret() = true
            override fun modePoste(): String? = null
        }).also { it.metAuto(false, true) }   // these tests are the single click: « Dérouler automatiquement » (ticked by default) unticked

    private fun avance(c: Ft8EmissionCoeur, ms: Long) {
        val fin = t + ms
        while (t < fin) { t += 20; c.vie(); c.tic(t) }
    }

    @Test fun un_clic_un_seul_message_puis_desarme() {
        val c = coeur()
        assertNull(c.appelleCq())
        assertTrue(c.arme); assertTrue(ecoute.presse)
        avance(c, 45_000)
        assertEquals(1, c.envois)
        assertEquals(1, poste.appuis)
        assertTrue(poste.echantillons > 12 * 48_000)
        assertFalse(poste.cle); assertFalse(c.arme); assertFalse(ecoute.presse)
        assertEquals("message envoyé (un clic, un message)", c.raison)
        // Nothing goes by itself afterwards: no CQ repeated.
        avance(c, 60_000)
        assertEquals(1, c.envois); assertEquals(1, poste.appuis)
    }

    @Test fun le_message_simule_ne_cle_jamais() {
        val c = coeur(simule = true)
        assertNull(c.appelleCq())
        avance(c, 45_000)
        assertEquals(1, c.envois); assertEquals(0, poste.appuis)
        assertTrue(c.json().getBoolean("simule"))
    }

    @Test fun desarmer_annule_ce_qui_attend_son_creneau() {
        val c = coeur()
        assertNull(c.appelleCq())
        assertNull(c.active(false))
        assertFalse(c.arme); assertEquals("envoi annulé", c.raison); assertFalse(ecoute.presse)
        avance(c, 30_000)
        assertEquals(0, poste.appuis)
    }

    @Test fun stop_coupe_l_emission_en_cours_et_relache_le_ptt() {
        val c = coeur()
        assertNull(c.appelleCq())
        avance(c, 4_000)
        assertTrue(c.emet); assertTrue(poste.cle)
        c.arrete()
        assertFalse(c.emet); assertFalse(poste.cle); assertFalse(c.arme)
        assertEquals("arrêt demandé", c.raison)
        avance(c, 30_000)
        assertEquals(0, c.envois); assertEquals(1, poste.appuis)
    }

    @Test fun sans_indicatif_ou_sans_ecoute_rien_n_est_arme() {
        assertEquals("indicatif de la station manquant (Réglages › Station)", coeur(moi = "").appelleCq())
        ecoute.enMarche = false
        val c = coeur()
        assertTrue(c.appelleCq()!!.startsWith("écoute FT8/FT4 arrêtée"))
        assertFalse(c.arme)
    }

    @Test fun ft8_garde_l_usb_d_pendant_que_l_automatisme_attend_les_appels() {
        donneesPossibles = true
        ecoute.mode = "FT8"
        val c = coeur()
        c.vie()
        assertFalse(c.veutDonnees)            // FT8, box unticked, nothing armed: plain USB
        assertNull(c.metAuto(true, true))
        assertTrue(c.veutDonnees)             // box ticked: USB-D kept while waiting for a call
        c.autoReponse = false
        assertFalse(c.veutDonnees)            // not answering calls: let go
        c.autoReponse = true
        t += 16_000L
        assertFalse(c.veutDonnees)            // page gone: let go
        c.vie()
        assertTrue(c.veutDonnees)
        c.passeEnPhonie(true)
        assertFalse(c.veutDonnees)            // phonie still lets go
        c.passeEnPhonie(false)
        assertNull(c.metAuto(false, true))
        assertFalse(c.veutDonnees)            // box unticked: flags put back
    }

    @Test fun phonie_arrete_et_relache_le_mode_donnees_et_le_ptt_a_la_main_previent() {
        donneesPossibles = true
        ecoute.mode = "FT4"
        val c = coeur()
        assertTrue(c.veutDonnees)
        assertEquals("", c.json().getString("alertePhonie"))
        c.pttManuel = { true }
        assertEquals("ptt", c.json().getString("alertePhonie"))
        assertNull(c.appelleCq())
        c.passeEnPhonie(true)
        assertFalse(c.arme); assertFalse(c.veutDonnees)
        assertTrue(c.json().getBoolean("phonie"))
        assertEquals("", c.json().getString("alertePhonie"))
        c.passeEnPhonie(false)
        assertTrue(c.veutDonnees)
    }

    @Test fun la_page_fermee_arrete_l_emission() {
        val c = coeur()
        assertNull(c.appelleCq())
        // The page never says it is there: past the limit, the first tick stops it, nothing keyed.
        t += 16_000; c.tic(t)
        assertFalse(c.arme); assertEquals(0, poste.appuis)
        assertTrue(c.raison.startsWith("page SatMe fermée") || c.raison.startsWith("le message n'est pas parti"))
    }

    @Test fun sans_liaison_la_station_est_terrestre_et_le_json_le_dit() {
        val o = coeur().json()
        assertEquals("", o.getJSONObject("ou").getString("satellite"))
        assertTrue(o.isNull("losMs"))
        assertEquals("fausse", o.getJSONObject("son").getString("carte"))
    }
}

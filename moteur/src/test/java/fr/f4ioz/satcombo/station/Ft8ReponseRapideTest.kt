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
import fr.f4ioz.satcombo.domain.Ft8Qso
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The answer to a call goes out in the FIRST slot that can carry it (FT4, the pass of 16/11: EI3FW called at 21:00:07.5, the answer went at
 * 21:00:30 instead of 21:00:15). Simulated sequencer, no rig: the decode of the call's slot arrives [apresMs] after that slot's end.
 */
class Ft8ReponseRapideTest {
    private class Ecoute : Ft8Ecoute {
        override var mode = "FT4"
        override var entendus: List<Ft8Entendu> = emptyList()
        override var enMarche = true
        override var presse = false
        override var derniereTrancheDecodee = -1L
        override var qsoEnCours: Ft8Decodeur.Apriori? = null
        override var reponseRapide = false
    }
    private class Poste : Ft8Poste {
        var cle = false; var chauffe = 0
        override fun prechauffe() { chauffe++ }
        override fun refus(): String? = null
        override fun appuie(client: String, distant: Boolean, adresse: String): String? { cle = true; return null }
        override fun vie(client: String) = cle
        override fun relache(raison: String) { cle = false }
        override fun tenuPar(client: String) = cle
        override fun raisonEtat() = ""
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? = null
        override fun sonVers() = JSONObject()
    }

    private val duree = 7_500L
    private val ecoute = Ecoute()
    private var t = 1_794_862_000_000L / duree * duree + duree   // a slot start (FT4, 7.5 s)

    private val poste = Poste()
    private fun coeur(simule: Boolean = true) = Ft8EmissionCoeur(StockageMemoire(), ecoute, poste, { "F4IOZ" }, { "JN18FS" }, horloge = { t }, simule = { simule },
        modeDonnees = object : Ft8EmissionCoeur.ModeDonnees {
            override fun possible() = false
            override fun pret() = true
            override fun modePoste(): String? = null
        }).also { it.metAuto(true, true) }

    private fun pas(c: Ft8EmissionCoeur, jusqua: Long, sur: (Long) -> Unit = {}) { while (t < jusqua) { t += 20; c.vie(); c.tic(t); sur(t) } }

    /** The decode of the call lands [apresMs] after its slot's end; returns when the answer's sound starts (ms since the call's slot start), or null. */
    private fun reponse(c: Ft8EmissionCoeur, apresMs: Long, avant: (Ft8EmissionCoeur) -> Unit = {}): Long? {
        avant(c)
        val k = Ft8Qso.tranche(t, true) + 1       // the call's slot, then the answer's (the opposite parity)
        val debutK = k * duree
        pas(c, debutK + duree + apresMs - 20)
        ecoute.entendus = listOf(Ft8Entendu(debutK, "F4IOZ EI3FW IO63", "EI3FW", "F4IOZ", "IO63", 500, -8, 0.5, "FT4"))
        ecoute.derniereTrancheDecodee = debutK
        val debut = LongArray(1) { -1L }
        pas(c, debutK + 5 * duree) { if (debut[0] < 0 && c.json().optBoolean("emet")) debut[0] = it - debutK }
        return debut[0].takeIf { it >= 0 }
    }

    @Test fun reponse_au_premier_creneau_decodage_prompt_ou_un_peu_tardif() {
        for (apres in listOf(100L, 500L, 800L, 1_000L)) {
            val d = reponse(coeur(), apres)
            assertNotNull("decode +$apres ms", d)
            // The answer's slot starts at 7.5 s after the call's: sound at +0.3..1.3 s into it, never in a later slot.
            assertTrue("decode +$apres ms : départ à $d", d!! >= duree && d <= duree + 1_300L)
        }
    }

    @Test fun un_contact_qui_vient_de_se_terminer_ne_retarde_pas_la_reponse() {
        val d = reponse(coeur(), 300) { c ->
            // The previous contact (GW4VXE) closed by RR73 sent just before: nothing noted yet, then noted.
            c.appelleStation("GW4VXE", "IO81")
            pas(c, t + 4 * duree)
        }
        assertNotNull(d)
        assertTrue("départ à $d", d!! <= duree + 1_300L)
    }

    @Test fun un_decodage_apres_la_limite_de_1_3_s_ne_part_jamais_hors_creneau() {
        // The decode of the call lands 1.4 s into the answer's slot: too late to start in it (the sound would begin past 1.3 s). The next slot of
        // our parity (15 s later) carries it: three slots after the call. This is why the decoder now publishes a quick pass first (Ft8Pc.decode, reponseRapide).
        val d = reponse(coeur(), 1_400)
        assertNotNull(d)
        // The call's slot k, the answer's k+1 missed, then k+3: 22.5 s after the call's start, exactly the 21:00:07,5 → 21:00:30 of the pass.
        assertTrue("départ à $d", d!! >= 3 * duree && d <= 3 * duree + 1_300L)
    }

    @Test fun le_son_ne_demarre_jamais_a_plus_de_1_3_s_du_debut_du_creneau() {
        for (apres in listOf(100L, 600L, 900L, 1_100L, 1_140L)) {
            val d = reponse(coeur(), apres)
            assertNotNull(d)
            // `emet` is the key; the sound follows 150 ms later at the latest: key at ≤ 1.15 s, sound ≤ 1.3 s.
            assertTrue("decode +$apres ms : clé à $d", d!! - duree <= 1_150L)
        }
    }

    @Test fun l_automatisme_demande_le_decodage_rapide_et_la_sortie_son_chaude_des_qu_un_message_attend() {
        val c = coeur(simule = false)
        c.vie(); t += 20; c.tic(t)
        // Automation on: the decoder is asked for its quick pass first; nothing armed and no satellite link: the sound path is left alone.
        assertTrue(ecoute.reponseRapide)
        assertEquals(0, poste.chauffe)
        // A message armed: the sound path is warmed before the slot (not opened at the key's press).
        c.metAuto(false, true)
        assertNull(c.appelleCq())
        t += 1_100; c.vie(); c.tic(t)
        assertTrue(poste.chauffe >= 1)
        c.metAuto(true, true); t += 20; c.tic(t)
        assertTrue(ecoute.reponseRapide)
    }
}

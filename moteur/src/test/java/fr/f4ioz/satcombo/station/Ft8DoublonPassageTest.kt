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
import fr.f4ioz.satcombo.domain.Pileup
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * « Already worked on this pass »: an automation (the answer to a caller, the answer to a CQ) leaves such a station alone, with one journal
 * line and no emission; the operator's own click is never refused here (the page asks first). Simulated sequencer, no rig.
 */
class Ft8DoublonPassageTest {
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
        var cle = false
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
    private val min = 60_000L
    private val ecoute = Ecoute()
    private var t = 1_794_862_000_000L / duree * duree + duree
    private val poste = Poste()
    private val journal = ArrayList<String>()

    private fun coeur(contactes: Map<String, Long>, passage: Pair<Long?, Long?> = null to null) =
        // On a satellite (QO-100: no pass, the 30-minute window): terrestrial, « already worked » is per band and UTC day (Ft8MecaniqueAuditTest, s20b–e).
        Ft8EmissionCoeur(StockageMemoire(), ecoute, poste, { "F4IOZ" }, { "JN18FS" }, liaison = { Ft8EmissionCoeur.Liaison("QO-100") }, horloge = { t }, simule = { true },
            modeDonnees = object : Ft8EmissionCoeur.ModeDonnees {
                override fun possible() = false
                override fun pret() = true
                override fun modePoste(): String? = null
            }).also {
            it.metAuto(true, true)
            it.connu = { Pileup.Connu(recents = contactes) }
            it.passage = { passage }
            it.journalTx = { _, l -> journal.add(l) }
        }

    private fun pas(c: Ft8EmissionCoeur, jusqua: Long) { while (t < jusqua) { t += 20; c.vie(); c.tic(t) } }

    /** EI3FW calls me in the slot before; true when something went out (the key, armed or sending) within the next slots. */
    private fun repondAuxAppels(c: Ft8EmissionCoeur): Boolean {
        val k = Ft8Qso.tranche(t, true) + 1
        val debutK = k * duree
        pas(c, debutK + duree + 300 - 20)
        ecoute.entendus = listOf(Ft8Entendu(debutK, "F4IOZ EI3FW IO63", "EI3FW", "F4IOZ", "IO63", 500, -8, 0.5, "FT4"))
        ecoute.derniereTrancheDecodee = debutK
        var parti = false
        while (t < debutK + 5 * duree) { t += 20; c.vie(); c.tic(t); if (c.arme || c.json().optBoolean("emet")) parti = true }
        return parti
    }

    @Test fun un_appelant_deja_contacte_sur_ce_passage_n_est_pas_repondu_et_le_journal_le_dit_une_fois() {
        val c = coeur(mapOf("EI3FW" to t - 5 * min))
        assertFalse("rien n'est armé ni émis", repondAuxAppels(c))
        assertNull(c.sequence.partenaire)
        val sauts = journal.filter { it.startsWith("SAUT\t") }
        assertEquals(journal.toString(), 1, sauts.size)
        assertTrue(sauts[0], sauts[0].contains("\tEI3FW\t") && sauts[0].contains("déjà contacté sur ce passage"))
        assertTrue(c.dernierSaut, c.dernierSaut.contains("EI3FW"))
        assertTrue("aucune ligne d'émission", journal.none { it.startsWith("TX\t") })
    }

    @Test fun avec_suffixe_c_est_la_meme_station() {
        val c = coeur(mapOf("EI3FW/P" to t - 5 * min).mapKeys { Pileup.base(it.key) })
        assertFalse(repondAuxAppels(c))
        assertEquals(1, journal.count { it.startsWith("SAUT\t") })
    }

    @Test fun un_appelant_jamais_contacte_est_repondu_comme_avant() {
        val c = coeur(emptyMap())
        assertTrue(repondAuxAppels(c))
        assertEquals(0, journal.count { it.startsWith("SAUT\t") })
    }

    @Test fun un_contact_d_un_autre_passage_n_est_pas_un_saut_de_ce_passage() {
        // Worked 40 minutes ago, no pass: outside the 30-minute window (the 12-hour rule of the pile-up still keeps it out of the answers: not this feature's).
        val c = coeur(mapOf("EI3FW" to t - 40 * min))
        repondAuxAppels(c)
        assertEquals("pas de saut noté pour ce passage", 0, journal.count { it.startsWith("SAUT\t") })
        // And inside a pass that began 20 minutes ago, a contact from before the AOS is another pass.
        journal.clear()
        val c2 = coeur(mapOf("EI3FW" to t - 25 * min), passage = (t - 20 * min) to (t + 5 * min))
        repondAuxAppels(c2)
        assertEquals(0, journal.count { it.startsWith("SAUT\t") })
    }

    @Test fun la_reponse_a_mon_cq_saute_celui_deja_contacte_sur_ce_passage() {
        val c = coeur(mapOf("EI3FW" to t - 5 * min))
        assertNull(c.appelleCq())
        // EI3FW answers my CQ (in the opposite slot): no contact is started with it.
        val r = Ft8Qso.Recu("F4IOZ EI3FW IO63", "EI3FW", "F4IOZ", "IO63", -8, 500, t, !c.sequence.pair)
        c.sequence.recoit(listOf(r), true)
        assertNull("pas de partenaire", c.sequence.partenaire)
        assertEquals(1, journal.count { it.startsWith("SAUT\t") })
        // Another station answering it is taken as before.
        val autre = Ft8Qso.Recu("F4IOZ DL1ABC JO62", "DL1ABC", "F4IOZ", "JO62", -9, 700, t + 1, !c.sequence.pair)
        c.sequence.recoit(listOf(autre), true)
        assertNotNull(c.sequence.partenaire)
    }

    @Test fun l_envoi_d_un_message_note_la_station_appelee_pour_la_page() {
        val c = coeur(emptyMap())
        assertNull(c.appelleStation("DL1ABC", "JO62"))
        pas(c, t + 5 * duree)
        assertTrue("appelée : " + c.appelesPassage(t), c.appelesPassage(t).any { it.first == "DL1ABC" })
        // Off a pass the memory is the 30 minutes: later it is gone.
        assertTrue(c.appelesPassage(t + 40 * min).isEmpty())
    }
}

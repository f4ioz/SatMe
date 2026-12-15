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
 * Answering a CQ in FT4 through a satellite: the call that waits for the end of the station's contact, the automatic call of the CQ of a
 * new country or a new square (unticked by default, inside every bound of the automation), the late start of a clicked message, the early
 * decode kept away from the sequence. Simulated sequencer, a fake rig: nothing is keyed for real.
 */
class Ft8AppelTest {
    private class Ecoute : Ft8Ecoute {
        override var mode = "FT4"
        override var entendus: List<Ft8Entendu> = emptyList()
        override var enMarche = true
        override var presse = false
        override var derniereTrancheDecodee = -1L
        override var qsoEnCours: Ft8Decodeur.Apriori? = null
        override var reponseRapide = false
        override var anticipe = false
        override var trancheAnticipee = -1L
    }
    private class Poste : Ft8Poste {
        var cle = false; var appuis = 0; var refus: String? = null
        override fun refus(): String? = refus
        override fun appuie(client: String, distant: Boolean, adresse: String): String? { cle = true; appuis++; return null }
        override fun vie(client: String) = cle
        override fun relache(raison: String) { cle = false }
        override fun tenuPar(client: String) = cle
        override fun raisonEtat() = ""
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? = null
        override fun sonVers() = JSONObject()
    }

    private val duree = 7_500L
    private val ecoute = Ecoute()
    private val poste = Poste()
    /** The start of an even FT4 slot: slot 0 of these tests. */
    private val t0 = (1_797_150_600_000L / 15_000L) * 15_000L
    private var t = t0
    private val journalTx = ArrayList<String>()
    private var los: Long? = null
    private var connu = Pileup.Connu(pays = setOf("France", "Italie", "Allemagne"), carres = setOf("JN35"))
    private var avecPage = true
    /** The messages that went out: (slot number since [t0], ms into the slot when the sound was due, text). */
    private val partis = ArrayList<Triple<Int, Long, String>>()

    private fun coeur(simule: Boolean = false, auto: Boolean = true) =
        Ft8EmissionCoeur(StockageMemoire(), ecoute, poste, { "F4IOZ" }, { "JN18FS" }, liaison = { Ft8EmissionCoeur.Liaison(losMs = los) },
            horloge = { t }, simule = { simule },
            modeDonnees = object : Ft8EmissionCoeur.ModeDonnees {
                override fun possible() = false
                override fun pret() = true
                override fun modePoste(): String? = null
            }).also {
            it.metAuto(auto, true)
            it.connu = { connu }
            it.journalTx = { _, l -> journalTx.add(l) }
            it.auEnvoi = { texte, debut, _ -> partis.add(Triple(((debut - t0) / duree).toInt(), it.dernierDepartMs, texte)) }
        }

    private fun jusqua(c: Ft8EmissionCoeur, cible: Long) { while (t < cible) { t += 20; if (avecPage) c.vie(); c.tic(t) } }
    /** To [ms] into slot [n]. */
    private fun va(c: Ft8EmissionCoeur, n: Int, ms: Long = 0) = jusqua(c, t0 + n * duree + ms)

    private fun ligne(n: Int, texte: String, db: Int = -8, hz: Int = 900): Ft8Entendu {
        val m = texte.split(" ")
        val cq = m[0] == "CQ"
        val loc = m.lastOrNull()?.takeIf { Regex("[A-R]{2}\\d\\d").matches(it) && it != "RR73" }
        // A directed CQ (« CQ DX 5B4AOB KM64 »): the callsign is the first word with a digit.
        val de = if (cq) m.drop(1).first { w -> w.any(Char::isDigit) } else m[1]
        return Ft8Entendu(t0 + n * duree, texte, de, if (cq) null else m[0], loc, hz, db, 0.6, "FT4")
    }
    /** Slot [n] decoded whole, [apresMs] after its end: its lines are heard. */
    private fun decode(c: Ft8EmissionCoeur, n: Int, vararg textes: String, apresMs: Long = 400) {
        va(c, n + 1, apresMs)
        ecoute.entendus = textes.map { ligne(n, it) } + ecoute.entendus
        ecoute.derniereTrancheDecodee = t0 + n * duree
    }
    private fun recu(n: Int, texte: String) = ligne(n, texte).let { Ft8Qso.Recu(it.texte, it.appelant, it.appele, it.locator, it.rapportDb, it.frequenceHz, it.tranche, n % 2 == 0) }

    // ------------------------------------------------------------ the call that waits

    @Test fun un_clic_sur_une_station_en_contact_attend_la_fin_de_son_echange_puis_part() {
        val c = coeur()
        decode(c, 0, "CQ 5B4AOB KM64")
        decode(c, 1, "5B4AOB DL1ABC JO31")
        decode(c, 2, "DL1ABC 5B4AOB -12")
        // The click, in the middle of slot 3: 5B4AOB is giving its report to DL1ABC.
        va(c, 3, 3_000)
        assertNull(c.repond(recu(2, "DL1ABC 5B4AOB -12")))
        assertFalse("rien n'est armé", c.arme); assertTrue(c.attend); assertEquals("5B4AOB", c.attenteDe)
        assertEquals("DL1ABC", c.json().getJSONObject("attente").getString("avec"))
        assertEquals("DL1ABC", c.json().getJSONObject("occupes").getString("5B4AOB"))
        decode(c, 3, "5B4AOB DL1ABC R-05")
        va(c, 4, 7_000)
        assertTrue("toujours en attente pendant l'échange", c.attend); assertEquals(0, poste.appuis)
        // Its RR73 in slot 4: the call goes in slot 5, at its normal start.
        decode(c, 4, "DL1ABC 5B4AOB RR73")
        va(c, 7)
        assertFalse(c.attend)
        assertEquals(listOf(5), partis.map { it.first })
        assertEquals("5B4AOB F4IOZ JN18", partis[0].third)
        assertTrue("départ à ${partis[0].second} ms", partis[0].second <= 1_300L)
        assertTrue(c.journal().any { it.startsWith("5B4AOB est en contact avec DL1ABC") })
        assertTrue(c.journal().any { it.startsWith("5B4AOB a fini son contact avec DL1ABC") })
    }

    @Test fun une_station_libre_est_appelee_tout_de_suite_comme_avant() {
        val c = coeur()
        decode(c, 0, "CQ 5B4AOB KM64")
        assertNull(c.repond(recu(0, "CQ 5B4AOB KM64")))
        assertTrue(c.arme); assertFalse(c.attend)
        va(c, 3)
        assertEquals(1, partis.first().first)
    }

    @Test fun l_appel_en_attente_s_annule_expire_et_s_arrete_au_los() {
        // Cancelled by the operator.
        var c = coeur()
        decode(c, 2, "DL1ABC 5B4AOB -12")
        assertNull(c.repond(recu(2, "DL1ABC 5B4AOB -12")))
        assertTrue(c.attend)
        c.reglage(mapOf("attente" to "0"))
        assertFalse(c.attend)
        decode(c, 4, "DL1ABC 5B4AOB RR73")
        va(c, 8)
        assertEquals(0, poste.appuis)

        // The contact never ends (the station keeps repeating): dropped after 12 slots, nothing sent.
        ecoute.entendus = emptyList(); t = t0; partis.clear()
        c = coeur()
        decode(c, 2, "DL1ABC 5B4AOB -12")
        assertNull(c.repond(recu(2, "DL1ABC 5B4AOB -12")))
        for (n in 4..18 step 2) decode(c, n, "DL1ABC 5B4AOB -12")
        assertFalse(c.attend); assertEquals(0, poste.appuis)
        assertTrue(c.journal().last(), c.journal().last().contains("abandonné : toujours en contact après 90 s"))

        // The pass ends first.
        ecoute.entendus = emptyList(); t = t0
        c = coeur()
        decode(c, 2, "DL1ABC 5B4AOB -12")
        los = t0 + 5 * duree
        assertNull(c.repond(recu(2, "DL1ABC 5B4AOB -12")))
        decode(c, 4, "DL1ABC 5B4AOB -12")
        va(c, 6)
        assertFalse(c.attend); assertEquals(0, poste.appuis)
        assertTrue(c.journal().last().contains("fin du passage"))
    }

    @Test fun stop_et_la_page_fermee_abandonnent_l_appel_en_attente() {
        var c = coeur()
        decode(c, 2, "DL1ABC 5B4AOB -12")
        assertNull(c.repond(recu(2, "DL1ABC 5B4AOB -12")))
        c.arrete()
        assertFalse(c.attend)
        decode(c, 4, "DL1ABC 5B4AOB RR73")
        va(c, 8)
        assertEquals(0, poste.appuis)

        ecoute.entendus = emptyList(); t = t0
        c = coeur()
        decode(c, 2, "DL1ABC 5B4AOB -12")
        assertNull(c.repond(recu(2, "DL1ABC 5B4AOB -12")))
        avecPage = false
        decode(c, 4, "DL1ABC 5B4AOB -12")
        decode(c, 6, "DL1ABC 5B4AOB RR73")
        va(c, 10)
        assertFalse(c.attend); assertEquals(0, poste.appuis)
    }

    @Test fun un_second_clic_sur_la_station_en_attente_l_appelle_tout_de_suite() {
        val c = coeur()
        decode(c, 2, "DL1ABC 5B4AOB -12")
        assertNull(c.repond(recu(2, "DL1ABC 5B4AOB -12")))
        assertTrue(c.attend); assertFalse(c.arme)
        assertNull(c.repond(recu(2, "DL1ABC 5B4AOB -12")))
        assertFalse(c.attend); assertTrue(c.arme)
    }

    @Test fun la_reponse_automatique_laisse_un_appelant_parti_en_contact_avec_un_autre() {
        val c = coeur()
        // EI3FW called me in slot 1, then gives a report to DL1ABC in slot 3: the automatic answer is not sent over that contact.
        va(c, 4, 100)
        ecoute.entendus = listOf(ligne(3, "DL1ABC EI3FW -09"), ligne(1, "F4IOZ EI3FW IO63"))
        ecoute.derniereTrancheDecodee = t0 + 3 * duree
        va(c, 6)
        assertEquals(0, poste.appuis); assertTrue(partis.isEmpty())
    }

    @Test fun le_guet_attend_aussi_la_fin_du_contact_de_la_station_guettee() {
        val c = coeur()
        assertNull(c.guette("5B4AOB"))
        // Its CQ and, two slots later, its report to another station, seen together: not answered over that contact.
        va(c, 3, 300)
        ecoute.entendus = listOf(ligne(2, "DL1ABC 5B4AOB -12"), ligne(0, "CQ 5B4AOB KM64"))
        ecoute.derniereTrancheDecodee = t0 + 2 * duree
        va(c, 6)
        assertTrue(partis.isEmpty()); assertNotNull(c.guet)
        // Its next CQ: answered in the slot that follows.
        decode(c, 6, "CQ 5B4AOB KM64")
        va(c, 8)
        assertEquals(listOf(7), partis.map { it.first }); assertNull(c.guet)
    }

    // ------------------------------------------------------------ the automatic call of a CQ

    @Test fun les_deux_cases_sont_decochees_d_origine_et_rien_ne_part() {
        val c = coeur()
        assertFalse(c.autoCqPays); assertFalse(c.autoCqCarre)
        decode(c, 0, "CQ 5B4AOB KM64")
        va(c, 6)
        assertEquals(0, poste.appuis); assertTrue(partis.isEmpty())
    }

    @Test fun le_cq_d_un_nouveau_pays_est_appele_tout_seul_et_dit_au_journal() {
        val c = coeur()
        c.autoCqPays = true
        decode(c, 0, "CQ 5B4AOB KM64", "CQ IZ1ERR JN35")
        va(c, 2)
        assertEquals(listOf(Triple(1, "5B4AOB F4IOZ JN18", true)), partis.map { Triple(it.first, it.third, it.second <= 1_300L) })
        assertEquals("appel automatique de 5B4AOB : nouveau pays (Chypre)", c.journal().single())
        assertTrue(journalTx.any { it.startsWith("AUTO\t") && it.contains("5B4AOB") })
        assertEquals(1, c.autoCompte)
        // Italie is in the log and so is JN35: IZ1ERR is nobody's new one.
        assertFalse(partis.any { it.third.startsWith("IZ1ERR") })
    }

    @Test fun le_cq_d_un_nouveau_locator_seulement_si_sa_case_est_cochee() {
        var c = coeur()
        c.autoCqPays = true
        decode(c, 0, "CQ IZ1ERR JN45")
        va(c, 4)
        assertTrue("pays connu, case locator décochée", partis.isEmpty())
        ecoute.entendus = emptyList(); t = t0
        c = coeur()
        c.autoCqCarre = true
        decode(c, 0, "CQ IZ1ERR JN45")
        va(c, 2)
        assertEquals("IZ1ERR F4IOZ JN18", partis.single().third)
        assertEquals("appel automatique de IZ1ERR : nouveau locator (JN45)", c.journal().single())
    }

    @Test fun jamais_pendant_un_contact_un_appel_en_attente_un_cq_dirige_ou_une_station_en_contact() {
        // A contact of mine under way.
        var c = coeur()
        c.autoCqPays = true
        decode(c, 0, "CQ IZ1ERR JN35")
        assertNull(c.repond(recu(0, "CQ IZ1ERR JN35")))
        decode(c, 1)
        decode(c, 2, "CQ 5B4AOB KM64")
        va(c, 5)
        assertTrue(partis.toString(), partis.all { it.third.startsWith("IZ1ERR") })

        // A call waiting.
        ecoute.entendus = emptyList(); t = t0; partis.clear()
        c = coeur()
        c.autoCqPays = true
        decode(c, 2, "DL1ABC SM3ULU -12")
        assertNull(c.repond(recu(2, "DL1ABC SM3ULU -12")))
        decode(c, 3, "CQ 5B4AOB KM64")
        va(c, 5, 5_000)
        assertTrue(c.attend); assertTrue(partis.isEmpty())

        // A directed CQ; a station whose newest line is not its CQ any more.
        ecoute.entendus = emptyList(); t = t0
        c = coeur()
        c.autoCqPays = true
        va(c, 2, 7_000)
        ecoute.entendus = listOf(ligne(2, "DL1ABC 4X1AA -05"), ligne(0, "CQ 4X1AA KM72"), ligne(0, "CQ DX 5B4AOB KM64"))
        va(c, 5)
        assertTrue(partis.toString(), partis.isEmpty())
    }

    @Test fun une_station_a_la_fois_et_jamais_deux_fois_la_meme_sur_un_passage() {
        val c = coeur()
        c.autoCqPays = true; c.reessais = 1
        // Two new countries at once: one is called, the other is left while that contact is tried.
        decode(c, 0, "CQ 5B4AOB KM64", "CQ 4X1AA KM72")
        va(c, 2)
        assertEquals(1, partis.size)
        val premier = partis[0].third.substringBefore(' ')
        // No answer: one repeat (reessais = 1), then the contact is closed; the station calls CQ again and again.
        for (n in 2..20 step 2) decode(c, n, "CQ $premier KM64")
        va(c, 24)
        assertEquals("jamais deux appels automatiques de la même station", 2, partis.count { it.third.startsWith(premier) })
    }

    @Test fun deja_contactee_sur_ce_passage_ou_notee_depuis_peu_elle_est_laissee() {
        connu = connu.copy(recents = mapOf("5B4AOB" to t0 - 60_000L))
        val c = coeur()
        c.autoCqPays = true; c.autoCqCarre = true
        decode(c, 0, "CQ 5B4AOB KM64")
        va(c, 4)
        assertTrue(partis.isEmpty()); assertEquals(0, poste.appuis)
    }

    @Test fun le_plafond_de_messages_automatiques_stop_la_garde_du_poste_et_la_page_sont_respectes() {
        // The ceiling: one automatic message allowed, the repeat does not go and the automation pauses.
        var c = coeur()
        c.autoCqPays = true; c.autoMax = 1
        decode(c, 0, "CQ 5B4AOB KM64")
        va(c, 8)
        assertEquals(1, partis.size); assertTrue(c.pause)
        assertTrue(c.autoRaison, c.autoRaison.startsWith("limite atteinte"))

        // STOP: nothing more by itself, even for another new country.
        ecoute.entendus = emptyList(); t = t0; partis.clear(); poste.appuis = 0
        c = coeur()
        c.autoCqPays = true
        c.arrete()
        decode(c, 0, "CQ 5B4AOB KM64")
        va(c, 4)
        assertTrue(partis.isEmpty()); assertEquals(0, poste.appuis)

        // The rig's guard refuses: nothing keyed, the reason said; a guard is not the operator's stop: the automation is not paused (14/12).
        ecoute.entendus = emptyList(); t = t0
        c = coeur()
        c.autoCqPays = true
        poste.refus = "hors de la bande autorisée"
        decode(c, 0, "CQ 5B4AOB KM64")
        va(c, 4)
        assertEquals(0, poste.appuis); assertFalse(c.pause); assertEquals("hors de la bande autorisée", c.erreur)
        assertTrue("pas d'annonce d'un appel qui n'est pas parti", c.journal().none { it.startsWith("appel automatique") })
        poste.refus = null

        // The page gone: no automatic call.
        ecoute.entendus = emptyList(); t = t0
        c = coeur()
        c.autoCqPays = true
        va(c, 0, 20)
        avecPage = false
        t += 20_000
        val n = ((t - t0) / duree).toInt() + 1
        decode(c, n, "CQ 5B4AOB KM64")
        va(c, n + 4)
        assertEquals(0, poste.appuis)

        // « Dérouler automatiquement » unticked: the boxes alone send nothing.
        avecPage = true; ecoute.entendus = emptyList(); t = t0
        c = coeur(auto = false)
        c.autoCqPays = true
        decode(c, 0, "CQ 5B4AOB KM64")
        va(c, 4)
        assertEquals(0, poste.appuis)
    }

    @Test fun en_demonstration_l_appel_automatique_ne_cle_jamais() {
        val c = coeur(simule = true)
        c.autoCqPays = true
        decode(c, 0, "CQ 5B4AOB KM64")
        va(c, 3)
        assertEquals(1, partis.size); assertEquals(0, poste.appuis)
    }

    // ------------------------------------------------------------ the late start of a clicked message

    @Test fun un_clic_jusqu_a_1_1_s_dans_le_creneau_part_dans_ce_creneau_au_dela_au_suivant_du_meme_tour() {
        for ((clicMs, attendu) in listOf(300L to 1, 1_000L to 1, 1_100L to 1, 1_200L to 3, 4_000L to 3)) {
            ecoute.entendus = emptyList(); t = t0; partis.clear()
            val c = coeur(auto = false)
            decode(c, 0, "CQ 5B4AOB KM64", apresMs = 200)
            va(c, 1, clicMs)
            assertNull(c.repond(recu(0, "CQ 5B4AOB KM64")))
            va(c, 5)
            assertEquals("clic à $clicMs ms", listOf(attendu), partis.map { it.first })
            // Whole and never later than the bound: the sound starts at most 1.3 s into its slot (5.04 s long, over by 6.4 s).
            assertTrue("clic à $clicMs ms : départ à ${partis[0].second} ms", partis[0].second in 300L..Ft8Qso.debutMaxMs(true))
        }
    }

    // ------------------------------------------------------------ the early decode and the sequence

    @Test fun les_lignes_du_decodage_anticipe_n_avancent_la_sequence_qu_une_fois_le_creneau_lu_en_entier() {
        val c = coeur()
        decode(c, 0, "CQ 5B4AOB KM64")
        assertNull(c.repond(recu(0, "CQ 5B4AOB KM64")))
        va(c, 2, 6_400)
        // The early pass of slot 2 publishes another station's line; the partner's report comes with the whole slot.
        ecoute.trancheAnticipee = t0 + 2 * duree
        ecoute.entendus = listOf(ligne(2, "CQ IZ1ERR JN35")) + ecoute.entendus
        va(c, 3, 300)
        assertEquals(Ft8Qso.Etape.APPEL, c.sequence.etape)
        ecoute.entendus = listOf(ligne(2, "F4IOZ 5B4AOB -11")) + ecoute.entendus
        ecoute.trancheAnticipee = -1L; ecoute.derniereTrancheDecodee = t0 + 2 * duree
        va(c, 3, 400)
        assertEquals("le rapport de la passe entière est lu", Ft8Qso.Etape.R_RAPPORT, c.sequence.etape)
        assertNotNull(c.sequence.rapportRecu)
    }

    @Test fun le_decodage_anticipe_n_est_demande_qu_en_ft4_page_ouverte_et_se_decoche() {
        val c = coeur()
        va(c, 0, 100)
        assertTrue(ecoute.anticipe)
        c.reglage(mapOf("anticipe" to "0")); va(c, 0, 200)
        assertFalse(ecoute.anticipe)
        c.reglage(mapOf("anticipe" to "1")); ecoute.mode = "FT8"; va(c, 0, 300)
        assertFalse(ecoute.anticipe)
    }
}

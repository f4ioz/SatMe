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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A guessed decode (a priori) and the sequence: after the LOS of a pass (RS-44, 13/12: HG1DBQ « heard » for 1 h 30 with nobody
 * above the horizon), a guess alone neither moves a contact to an automatic transmission nor writes a contact to the log, and the
 * decoder is not handed the partner any more. A fake rig: nothing is keyed for real.
 */
class Ft8DevinSequenceTest {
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
        override var aprioriPermis = true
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
        override fun sonVers() = JSONObject()
    }

    private val duree = 7_500L
    private val ecoute = Ecoute()
    private val poste = Poste()
    private val t0 = (1_797_150_600_000L / 15_000L) * 15_000L
    private var t = t0
    private val notes = ArrayList<String>()
    /** The messages that went out. */
    private val partis = ArrayList<String>()
    /** The pass under way: AOS and LOS (UTC ms). */
    private var aos: Long = t0 - 600_000L
    private var los: Long = t0 + 600_000L
    /** On the satellite while the pass lasts (the Doppler loop drives the uplink), « terrestrial » after it, as Main gives it. */
    private fun liaison() = if (t <= los) Ft8EmissionCoeur.Liaison(satellite = "RS-44", losMs = los) else Ft8EmissionCoeur.Liaison()

    private fun coeur() = Ft8EmissionCoeur(StockageMemoire(), ecoute, poste, { "F4IOZ" }, { "JN18FS" }, liaison = { liaison() },
        horloge = { t }, noteur = { f, _, _, _ -> notes.add(f.indicatif); null },
        modeDonnees = object : Ft8EmissionCoeur.ModeDonnees {
            override fun possible() = false
            override fun pret() = true
            override fun modePoste(): String? = null
        }).also {
        it.metAuto(true, true)
        it.passage = { aos to los }
        it.journalTx = { _, _ -> }
        it.auEnvoi = { texte, _, _ -> partis.add(texte) }
    }

    private fun jusqua(c: Ft8EmissionCoeur, cible: Long) { while (t < cible) { t += 20; c.vie(); c.tic(t) } }
    private fun va(c: Ft8EmissionCoeur, n: Int, ms: Long = 0) = jusqua(c, t0 + n * duree + ms)

    private fun ligne(n: Int, texte: String, hz: Int = 978, ap: Boolean = false): Ft8Entendu {
        val m = texte.split(" ")
        val cq = m[0] == "CQ"
        val loc = m.lastOrNull()?.takeIf { Regex("[A-R]{2}\\d\\d").matches(it) && it != "RR73" }
        return Ft8Entendu(t0 + n * duree, texte, m[1], if (cq) null else m[0], loc, hz, -12, 0.5, "FT4", ap)
    }
    /** Slot [n] decoded whole: its lines are heard. */
    private fun decode(c: Ft8EmissionCoeur, n: Int, vararg lignes: Ft8Entendu) {
        va(c, n + 1, 400)
        ecoute.entendus = lignes.toList() + ecoute.entendus
        ecoute.derniereTrancheDecodee = t0 + n * duree
    }

    /** HG1DBQ calls me in slot 0 (odd parity for it), my report goes in slot 1. */
    private fun contactEngage(c: Ft8EmissionCoeur) {
        decode(c, 0, ligne(0, "F4IOZ HG1DBQ JN87"))
        va(c, 2)
        assertEquals("ma réponse est partie", 1, partis.size)
        assertEquals("HG1DBQ", c.sequence.partenaire)
        assertEquals(Ft8Qso.Etape.RAPPORT, c.sequence.etape)
    }

    @Test fun pendant_le_passage_le_devin_suit_le_partenaire_et_peut_faire_avancer_le_contact() {
        val c = coeur()
        contactEngage(c)
        val ap = ecoute.qsoEnCours
        assertNotNull("le décodeur devine le partenaire pendant le contact", ap)
        assertEquals("HG1DBQ", ap!!.partenaire)
        assertEquals(978.0, ap.frequenceHz!!, 0.5)
        // Its R-report, read by the guess at its frequency, slot 2: the contact goes on (RR73 in slot 3), as before.
        decode(c, 2, ligne(2, "F4IOZ HG1DBQ R-12", ap = true))
        va(c, 4)
        assertEquals(Ft8Qso.Etape.FINI, c.sequence.etape)
        assertEquals(listOf("HG1DBQ F4IOZ -12", "HG1DBQ F4IOZ RR73"), partis)
    }

    @Test fun apres_le_los_un_devin_seul_ne_fait_ni_emettre_ni_noter() {
        val c = coeur()
        contactEngage(c)
        // The pass ends in slot 2; the partner is silent. A guess of its R-report right after the LOS: no RR73 goes.
        los = t0 + 2 * duree
        decode(c, 2, ligne(2, "F4IOZ HG1DBQ R-25", hz = 719, ap = true))
        va(c, 6)
        assertTrue("aucun RR73 sur un devin hors passage : " + partis, partis.none { it.endsWith("RR73") })
        assertNull("plus de partenaire à deviner après le LOS", ecoute.qsoEnCours)
        assertFalse("ni pour le devin de l'écoute", ecoute.aprioriPermis)
        // The automation stopped (as on 13/12), the contact left unfinished. Forty minutes later, the guesses of 13/12: an
        // R-report, then a 73 (which would close the contact and note it).
        c.metAuto(false, true)
        val partisAvant = partis.size
        val n = 6 + (40 * 60_000L / duree).toInt()
        decode(c, n, ligne(n, "F4IOZ HG1DBQ R-25", hz = 719, ap = true))
        decode(c, n + 2, ligne(n + 2, "F4IOZ HG1DBQ 73", hz = 807, ap = true))
        va(c, n + 6)
        assertEquals("rien n'est parti", partisAvant, partis.size)
        assertNull("rien à noter", c.sequence.aNoter)
        assertTrue("rien noté au carnet", notes.isEmpty())
        assertEquals("le contact n'a pas avancé", Ft8Qso.Etape.RAPPORT, c.sequence.etape)
    }

    /** A guess of the partner's R-report during the pass, [hz] away from where it was read: refused, no RR73, nothing noted. */
    private fun devinAilleurs(hz: Int) {
        val c = coeur()
        contactEngage(c)
        decode(c, 2, ligne(2, "F4IOZ HG1DBQ R-21", hz = hz, ap = true))
        va(c, 4)
        assertTrue("aucun RR73 : " + partis, partis.none { it.endsWith("RR73") })
        assertNull(c.sequence.aNoter)
        assertTrue(notes.isEmpty())
        assertEquals(Ft8Qso.Etape.RAPPORT, c.sequence.etape)
    }

    /** RC6ZT, 12/12, mid-pass: read at 685–697 Hz, an R-21 guessed at 2560 Hz (another station's) sent RR73 and logged it. */
    @Test fun pendant_le_passage_un_devin_loin_du_partenaire_est_refuse() = devinAilleurs(978 + 1582)

    /** SM3ULU, 13/12: read at 1811 Hz, an R+07 guessed at 919 Hz seven slots later; refused as well. */
    @Test fun pendant_le_passage_un_devin_a_900_hz_du_partenaire_est_refuse() = devinAilleurs(978 - 892)

    @Test fun un_devin_hors_du_sens_de_la_sequence_est_refuse() {
        val c = coeur()
        contactEngage(c)
        // My report is out, its R-report is awaited: a guessed RR73 (or 73) at its frequency skips it, refused.
        decode(c, 2, ligne(2, "F4IOZ HG1DBQ RR73", ap = true))
        decode(c, 4, ligne(4, "F4IOZ HG1DBQ 73", ap = true))
        va(c, 6)
        assertTrue("pas de 73 ni de RR73 : " + partis, partis.none { it.endsWith("73") })
        assertNull(c.sequence.aNoter)
        assertTrue(notes.isEmpty())
        assertEquals(Ft8Qso.Etape.RAPPORT, c.sequence.etape)
    }

    @Test fun le_devin_ne_vit_que_quelques_creneaux_apres_le_dernier_message_lu_du_partenaire() {
        val c = coeur()
        contactEngage(c)
        assertNotNull(ecoute.qsoEnCours)
        // The partner silent: its last message read by the code is slot 0. The guess lasts [Ft8Hypothese.CRENEAUX] slots, not more.
        c.metAuto(false, true)
        va(c, fr.f4ioz.satcombo.domain.Ft8Hypothese.CRENEAUX + 2)
        assertNull(ecoute.qsoEnCours)
        // A guess of it meanwhile keeps nothing alive: only a message read by the code does.
        decode(c, 12, ligne(12, "F4IOZ HG1DBQ R-16", ap = true))
        va(c, 14)
        assertNull(ecoute.qsoEnCours)
        decode(c, 14, ligne(14, "F4IOZ HG1DBQ R-16"))
        va(c, 15, 600)
        assertNotNull(ecoute.qsoEnCours)
    }

    @Test fun un_appel_devine_ne_demarre_jamais_un_contact_tout_seul() {
        val c = coeur()
        // A call to me read only by the guess (the listening's own, from a station that called earlier): shown, never answered.
        decode(c, 0, ligne(0, "F4IOZ SP9XYZ JO90", hz = 1500, ap = true))
        va(c, 4)
        assertTrue(partis.isEmpty())
        assertEquals(Ft8Qso.Etape.REPOS, c.sequence.etape)
        // Read by the code: answered as before.
        decode(c, 4, ligne(4, "F4IOZ SP9XYZ JO90", hz = 1500))
        va(c, 7)
        assertEquals(listOf("SP9XYZ F4IOZ -12"), partis)
    }
}

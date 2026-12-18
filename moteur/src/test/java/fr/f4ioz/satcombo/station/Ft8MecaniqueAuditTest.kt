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
 * Audit of the FT8/FT4 exchange mechanics (14/12/2026): a matrix of contacts replayed slot by slot on a fake rig and a fake clock,
 * in FT8 and FT4, terrestrial and satellite (our own signal heard back in our own slots), by hand and automatic.
 *
 * Each scenario gives the lines heard per slot and checks what we send per slot ("k:text", k = slot index from [T0], even = our
 * default parity) and what reaches the log. The reference is the standard WSJT-X sequence (behaviour only).
 * The defects found (see ~/SatMe-atelier/audit-ft8-mecanique.md) are fixed: their tests are on. « Already worked » follows the
 * operator's option C (14/12): terrestrial, per band and UTC day; on a satellite, per pass.
 */
class Ft8MecaniqueAuditTest {
    private class Ecoute : Ft8Ecoute {
        override var mode = "FT8"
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

    /** 16:47:30 UTC 14/12/2026: an even slot in FT8 and in FT4. */
    private val T0 = 1_797_266_850_000L
    private var ft4 = false
    private val duree get() = Ft8Qso.dureeTrancheMs(ft4)
    private val mode get() = if (ft4) "FT4" else "FT8"
    private var t = T0 - 1_000L
    private val ecoute = Ecoute()
    private val poste = Poste()
    private var moi = "F4IOZ"

    /** Satellite: the link says so, and each message we send comes back decoded in its own slot. */
    private var satellite = false
    private var echoDecalageHz = 0
    private var passage: Pair<Long?, Long?> = null to null
    /** Main gives the LOS only while it is ahead (null after it). */
    private var los: Long? = null

    /** When a slot's lines are published after its end (ms): the quick pass, then the deep one. */
    private var delaiMs = 300L
    private var delaiProfondMs = 2_000L

    private val envoyes = ArrayList<Triple<Int, String, Int>>()
    private val carnet = ArrayList<Ft8Qso.Fin>()
    private val recents = HashMap<String, Long>()
    private val journal = ArrayList<String>()
    private lateinit var c0: Ft8EmissionCoeur

    private fun at(k: Int, ms: Long = 0) = T0 + k * duree + ms
    private fun k(tranche: Long) = ((tranche - T0) / duree).toInt()

    private fun coeur(auto: Boolean = true, ft4: Boolean = false, sat: Boolean = false): Ft8EmissionCoeur {
        this.ft4 = ft4; ecoute.mode = mode; satellite = sat
        if (sat && passage.first == null) passage = (T0 - 5 * 60_000L) to (T0 + 15 * 60_000L)
        if (sat && los == null) los = passage.second
        val c = Ft8EmissionCoeur(StockageMemoire(), ecoute, poste, { moi }, { "JN18FS" },
            liaison = { if (satellite) Ft8EmissionCoeur.Liaison("RS-44", losMs = los?.takeIf { t < it }) else Ft8EmissionCoeur.Liaison() },
            horloge = { t }, simule = { false },
            noteur = { f, _, _, _ -> carnet.add(f); recents[Pileup.base(f.indicatif)] = t; null })
        c0 = c
        c.metAuto(auto, true)
        c.connu = { Pileup.Connu(recents = HashMap(recents)) }
        c.passage = { passage }
        c.journalTx = { _, l -> journal.add(l) }
        c.auEnvoi = { texte, tranche, hz ->
            envoyes.add(Triple(k(tranche), texte, hz))
            // Our own signal heard back on the satellite's downlink, in our own slot.
            if (satellite) ajoute(tranche, Ft8Entendu(tranche, texte, moi, appeleDe(texte), locDe(texte), hz + c.calageFreqHz + echoDecalageHz, -6, 0.6, mode), false)
        }
        return c
    }

    // ------------------------------------------------------------ the lines heard

    private val programme = HashMap<Long, List<Pair<Ft8Entendu, Boolean>>>()
    private val rapides = HashSet<Long>()
    private val profonds = HashSet<Long>()

    private fun appeleDe(texte: String): String? = texte.trim().split(" ").let { m ->
        if (m[0] == "CQ") null else m[0].removePrefix("<").removeSuffix(">").takeIf { it != "..." } }
    private fun locDe(texte: String): String? = texte.trim().split(" ").last().takeIf { Regex("[A-R]{2}[0-9]{2}").matches(it) && it != "RR73" }

    private fun ajoute(tranche: Long, e: Ft8Entendu, profond: Boolean) { programme[tranche] = programme[tranche].orEmpty() + (e to profond) }

    /** [de] sends [texte] in slot [k]; [profond]: found by the deep pass only (a weak station). */
    private fun entend(k: Int, de: String?, texte: String, snr: Int = -10, hz: Int = 1200, profond: Boolean = false, ap: Boolean = false, dt: Double = 0.6) =
        ajoute(at(k), Ft8Entendu(at(k), texte, de, appeleDe(texte), locDe(texte), hz, snr, dt, mode, ap), profond)

    /** The line as the page sends it on a double-click. */
    private fun ligne(k: Int, de: String, texte: String, snr: Int = -10, hz: Int = 1200) =
        Ft8Qso.Recu(texte, de, appeleDe(texte), locDe(texte), snr, hz, at(k), Ft8Qso.estPaire(Ft8Qso.tranche(at(k), ft4)))

    private fun publie(fin: Long, profond: Boolean) {
        val l = programme[fin].orEmpty().filter { it.second == profond }.map { it.first }
        if (l.isNotEmpty()) ecoute.entendus = l + ecoute.entendus
    }

    private fun pas(c: Ft8EmissionCoeur, jusqua: Long) {
        while (t < jusqua) {
            t += 20
            val n = Ft8Qso.tranche(t, ft4)
            val fin = (n - 1) * duree
            val dans = t - n * duree
            if (fin !in rapides && dans >= delaiMs) { rapides += fin; publie(fin, false); ecoute.derniereTrancheDecodee = fin }
            if (fin !in profonds && dans >= delaiProfondMs) { profonds += fin; publie(fin, true) }
            c.vie()
            c.tic(t)
        }
    }

    private fun vus() = envoyes.map { "${it.first}:${it.second}" }
    private fun sauts() = journal.filter { it.startsWith("SAUT") }

    // ======================================================================= 1. answering a CQ (Tx1 → Tx3 → Tx5)

    private fun reponseCq(ft4: Boolean, sat: Boolean) {
        val c = coeur(ft4 = ft4, sat = sat)
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -9)
        entend(5, "F5ABC", "F4IOZ F5ABC RR73", -9)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(10))
        // WSJT-X: its CQ (odd) → our Tx1 in the even slot; its report → R + our report (its latest SNR); its RR73 → 73. Nothing after.
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ R-09", "6:F5ABC F4IOZ 73"), vus())
        assertEquals(1, carnet.size)
        val f = carnet[0]
        assertEquals("F5ABC", f.indicatif); assertEquals("JN03", f.carre); assertEquals("-09", f.rapportEnvoye); assertEquals("-11", f.rapportRecu)
        assertTrue(sauts().toString(), sauts().isEmpty())
    }
    @Test fun s01a_reponse_a_un_cq_ft8_terrestre() = reponseCq(false, false)
    @Test fun s01b_reponse_a_un_cq_ft4_terrestre() = reponseCq(true, false)
    @Test fun s01c_reponse_a_un_cq_ft8_satellite() = reponseCq(false, true)
    @Test fun s01d_reponse_a_un_cq_ft4_satellite() = reponseCq(true, true)

    // ======================================================================= 2. our CQ answered (Tx6 → Tx2 → Tx4)

    private fun notreCq(ft4: Boolean, sat: Boolean) {
        val c = coeur(ft4 = ft4, sat = sat)
        entend(1, "F5ABC", "F4IOZ F5ABC JN03", -12, 1300)
        entend(3, "F5ABC", "F4IOZ F5ABC R-07", -10, 1300)
        entend(5, "F5ABC", "F4IOZ F5ABC 73", -10, 1300)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(10))
        assertEquals(listOf("0:CQ F4IOZ JN18", "2:F5ABC F4IOZ -12", "4:F5ABC F4IOZ RR73"), vus())
        // Logged once, as soon as RR73 is sent; its 73 then closes it without anything else.
        assertEquals(1, carnet.size)
        assertEquals("JN03", carnet[0].carre); assertEquals("-12", carnet[0].rapportEnvoye); assertEquals("-07", carnet[0].rapportRecu)
    }
    @Test fun s02a_notre_cq_ft8_terrestre() = notreCq(false, false)
    @Test fun s02b_notre_cq_ft4_terrestre() = notreCq(true, false)
    @Test fun s02c_notre_cq_ft8_satellite() = notreCq(false, true)
    @Test fun s02d_notre_cq_ft4_satellite() = notreCq(true, true)

    // ======================================================================= 3. Tx1 skipped: it answers our CQ with a report

    private fun tx1Saute(ft4: Boolean, sat: Boolean) {
        val c = coeur(ft4 = ft4, sat = sat)
        entend(1, "F5ABC", "F4IOZ F5ABC -12", -14)
        entend(3, "F5ABC", "F4IOZ F5ABC RR73", -14)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(8))
        assertEquals(listOf("0:CQ F4IOZ JN18", "2:F5ABC F4IOZ R-14", "4:F5ABC F4IOZ 73"), vus())
        assertEquals(1, carnet.size); assertEquals("-12", carnet[0].rapportRecu)
    }
    @Test fun s03a_tx1_saute_ft8_terrestre() = tx1Saute(false, false)
    @Test fun s03b_tx1_saute_ft4_satellite() = tx1Saute(true, true)

    // ======================================================================= 4. by hand: one click, one message

    private fun manuel(ft4: Boolean, sat: Boolean) {
        val c = coeur(auto = false, ft4 = ft4, sat = sat)
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -9)
        entend(5, "F5ABC", "F4IOZ F5ABC RR73", -9)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(4, 500))
        // Its report heard: Tx3 proposed, nothing sent by itself.
        assertEquals(listOf("2:F5ABC F4IOZ JN18"), vus()); assertEquals(3, c.sequence.prochain); assertFalse(c.arme)
        assertNull(c.active(true))
        pas(c, at(6, 500))
        assertEquals(5, c.sequence.prochain); assertEquals(2, envoyes.size)
        assertNull(c.active(true))
        pas(c, at(10))
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ R-09", "6:F5ABC F4IOZ 73"), vus())
        assertEquals(1, carnet.size)
    }
    @Test fun s04a_manuel_ft8_terrestre() = manuel(false, false)
    @Test fun s04b_manuel_ft4_satellite() = manuel(true, true)

    @Test fun s04c_manuel_un_appel_direct_n_est_pas_repondu_tout_seul_puis_un_clic_envoie_tx2() {
        val c = coeur(auto = false)
        entend(1, "F5ABC", "F4IOZ F5ABC JN03", -10)
        entend(3, "F5ABC", "F4IOZ F5ABC JN03", -12)
        pas(c, at(4, 600))
        assertTrue(vus().toString(), envoyes.isEmpty())
        assertNull(c.repond(ligne(3, "F5ABC", "F4IOZ F5ABC JN03", -12)))
        pas(c, at(6))
        assertEquals(listOf("4:F5ABC F4IOZ -12"), vus())
    }

    // ======================================================================= 5. its report repeated (our R-report lost)

    private fun rapportRepete(ft4: Boolean, sat: Boolean) {
        val c = coeur(ft4 = ft4, sat = sat)
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -9)
        entend(5, "F5ABC", "F4IOZ F5ABC -11", -10)
        entend(7, "F5ABC", "F4IOZ F5ABC RR73", -10)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(12))
        // The same R-report again (WSJT-X: our report does not change once sent), then 73.
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ R-09", "6:F5ABC F4IOZ R-09", "8:F5ABC F4IOZ 73"), vus())
        assertEquals(1, carnet.size)
    }
    @Test fun s05a_rapport_repete_ft8_terrestre() = rapportRepete(false, false)
    @Test fun s05b_rapport_repete_ft4_satellite() = rapportRepete(true, true)

    // ======================================================================= 6. it does not hear us: reessais then given up

    private fun sourd(ft4: Boolean, sat: Boolean) {
        val c = coeur(ft4 = ft4, sat = sat)
        for (k in listOf(1, 3, 5, 7, 9, 11, 13)) entend(k, "F5ABC", "CQ F5ABC JN03", -8)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(16))
        // Tx1 once and [reessais] (3) more times, then the contact is closed; its later CQs are not answered by themselves.
        assertEquals(listOf(2, 4, 6, 8).map { "$it:F5ABC F4IOZ JN18" }, vus())
        assertEquals(Ft8Qso.Etape.REPOS, c.sequence.etape)
        assertTrue(carnet.isEmpty())
        assertFalse(c.pause)
    }
    @Test fun s06a_partenaire_sourd_ft8_terrestre() = sourd(false, false)
    @Test fun s06b_partenaire_sourd_ft4_satellite() = sourd(true, true)

    @Test fun s06c_reessais_zero_un_seul_tx1() {
        val c = coeur()
        c.reessais = 0
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(10))
        assertEquals(listOf("2:F5ABC F4IOZ JN18"), vus())
        assertEquals(Ft8Qso.Etape.REPOS, c.sequence.etape)
    }

    // ======================================================================= 7. it goes to another station

    @Test fun s07_le_partenaire_passe_a_un_autre_tx1_repete_puis_abandon() {
        val c = coeur()
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        entend(3, "F5ABC", "F1XYZ F5ABC -05", -8)
        entend(5, "F5ABC", "F1XYZ F5ABC RR73", -8)
        entend(7, "F5ABC", "CQ F5ABC JN03", -8)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(14))
        // As WSJT-X: our Tx1 goes on (4 times) whatever it does with F1XYZ, then the contact is closed; it is not called again by itself.
        assertEquals(listOf(2, 4, 6, 8).map { "$it:F5ABC F4IOZ JN18" }, vus())
        assertTrue(carnet.isEmpty())
    }

    // ======================================================================= 8. RRR, 73 instead of RR73

    @Test fun s08_son_rrr_recoit_notre_73() {
        val c = coeur()
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -9)
        entend(5, "F5ABC", "F4IOZ F5ABC RRR", -9)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(10))
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ R-09", "6:F5ABC F4IOZ 73"), vus())
        assertEquals(1, carnet.size)
    }

    @Test fun s09_son_73_direct_apres_notre_r_rapport_clot_sans_73() {
        val c = coeur()
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -9)
        entend(5, "F5ABC", "F4IOZ F5ABC 73", -9)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(10))
        // Reports exchanged, its 73: the contact is over and logged, no 73 of ours (WSJT-X would offer Tx5; a courtesy 73 stays a click).
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ R-09"), vus())
        assertEquals(1, carnet.size); assertEquals("-11", carnet[0].rapportRecu)
    }

    // ======================================================================= 10–11. our RR73 lost: its R-report again

    private fun rRapportApresRr73(ft4: Boolean, sat: Boolean) {
        val c = coeur(ft4 = ft4, sat = sat)
        entend(1, "F5ABC", "F4IOZ F5ABC JN03", -12)
        entend(3, "F5ABC", "F4IOZ F5ABC R-07", -10)
        entend(5, "F5ABC", "F4IOZ F5ABC R-07", -10)
        entend(7, "F5ABC", "F4IOZ F5ABC 73", -10)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(10))
        // WSJT-X: its R-report again means our RR73 was not heard: RR73 again. Logged once.
        assertEquals(listOf("0:CQ F4IOZ JN18", "2:F5ABC F4IOZ -12", "4:F5ABC F4IOZ RR73", "6:F5ABC F4IOZ RR73"), vus())
        assertEquals(1, carnet.size)
    }
    @Test fun s10a_r_rapport_repete_apres_rr73_ft8_terrestre() = rRapportApresRr73(false, false)
    @Test fun s10b_r_rapport_repete_apres_rr73_ft4_satellite() = rRapportApresRr73(true, true)

    @Test fun s11_clic_sur_son_r_rapport_repete_ne_note_pas_deux_fois() {
        val c = coeur(auto = false)
        entend(1, "F5ABC", "F4IOZ F5ABC JN03", -12)
        entend(3, "F5ABC", "F4IOZ F5ABC R-07", -10)
        entend(5, "F5ABC", "F4IOZ F5ABC R-07", -10)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(2, 600)); assertNull(c.active(true))
        pas(c, at(4, 600)); assertNull(c.active(true))
        pas(c, at(6, 600))
        assertEquals(1, carnet.size)
        assertNull(c.repond(ligne(5, "F5ABC", "F4IOZ F5ABC R-07", -10)))
        pas(c, at(8))
        assertEquals("6:F5ABC F4IOZ RR73", vus().last())
        assertEquals(carnet.toString(), 1, carnet.size)
    }

    // ======================================================================= 13. several stations at once (pile-up)

    private fun pile(ft4: Boolean, sat: Boolean, snrB5: Int = -15) {
        val c = coeur(ft4 = ft4, sat = sat)
        entend(1, "F5AAA", "F4IOZ F5AAA JN03", -5, 1000)
        entend(1, "DL1BBB", "F4IOZ DL1BBB JO31", -15, 1800)
        entend(3, "F5AAA", "F4IOZ F5AAA R-03", -5, 1000)
        entend(3, "DL1BBB", "F4IOZ DL1BBB JO31", -15, 1800)
        entend(5, "F5AAA", "F4IOZ F5AAA 73", -5, 1000)
        entend(5, "DL1BBB", "F4IOZ DL1BBB JO31", snrB5, 1800)
        entend(7, "DL1BBB", "F4IOZ DL1BBB R-11", snrB5, 1800)
        entend(9, "DL1BBB", "F4IOZ DL1BBB 73", snrB5, 1800)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(12))
        // Both new countries: the strongest first; the other, still calling, answered as soon as the first contact is over.
        assertEquals(listOf("0:CQ F4IOZ JN18", "2:F5AAA F4IOZ -05", "4:F5AAA F4IOZ RR73", "6:DL1BBB F4IOZ " + Ft8Qso.rapport(snrB5), "8:DL1BBB F4IOZ RR73"), vus())
        assertEquals(listOf("F5AAA", "DL1BBB"), carnet.map { it.indicatif })
        assertTrue(sauts().toString(), sauts().isEmpty())
    }
    @Test fun s13a_pile_deux_appelants_ft8_terrestre() = pile(false, false)
    @Test fun s13b_pile_deux_appelants_ft4_satellite() = pile(true, true)
    @Test fun s13d_pile_le_suivant_recoit_le_rapport_de_sa_derniere_ligne() = pile(false, false, snrB5 = -14)

    @Test fun s13c_un_appel_au_repos_ft4_satellite_repondu_tout_seul() {
        val c = coeur(ft4 = true, sat = true)
        entend(1, "F5ABC", "F4IOZ F5ABC JN03", -9)
        entend(3, "F5ABC", "F4IOZ F5ABC R-04", -9)
        entend(5, "F5ABC", "F4IOZ F5ABC 73", -9)
        pas(c, at(8))
        assertEquals(listOf("2:F5ABC F4IOZ -09", "4:F5ABC F4IOZ RR73"), vus())
        assertEquals(1, carnet.size)
    }

    // ======================================================================= 15. duplicates

    @Test fun s15_doublons_dans_un_meme_creneau() {
        val c = coeur()
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -9, 1200)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -12, 1215)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -9, 1200, profond = true)
        entend(5, "F5ABC", "F4IOZ F5ABC RR73", -9, 1200)
        entend(5, "F5ABC", "F4IOZ F5ABC RR73", -11, 1212)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(10))
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ R-09", "6:F5ABC F4IOZ 73"), vus())
        assertEquals(1, carnet.size)
    }

    // ======================================================================= 16. a weak partner found by the deep pass only

    private fun passeProfonde(ft4: Boolean, sat: Boolean) {
        val c = coeur(ft4 = ft4, sat = sat)
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        // Another station in the same slots, found by the quick pass; the partner (weak) only by the deep one, 2 s after the slot.
        for (k in listOf(3, 5, 7, 9, 11)) entend(k, "DL9ZZZ", "CQ DL9ZZZ JO40", -3, 2200)
        entend(3, "F5ABC", "F4IOZ F5ABC -20", -21, profond = true)
        entend(5, "F5ABC", "F4IOZ F5ABC -20", -21, profond = true)
        for (k in listOf(7, 9, 11)) entend(k, "F5ABC", "F4IOZ F5ABC RR73", -21, profond = true)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(14))
        // Too late for the very next slot, but its report must move the sequence for the one after.
        assertTrue(vus().toString(), vus().any { it.endsWith("F5ABC F4IOZ R-21") })
        assertTrue(vus().toString(), vus().any { it.endsWith("F5ABC F4IOZ 73") })
        assertEquals(1, carnet.size)
    }
    @Test fun s16a_partenaire_faible_passe_profonde_ft8_terrestre() = passeProfonde(false, false)
    @Test fun s16b_partenaire_faible_passe_profonde_ft4_satellite() = passeProfonde(true, true)

    // ======================================================================= 17. a late decode (FT4)

    @Test fun s17_decodage_tardif_ft4_le_message_suit_quand_meme_la_derniere_reception() {
        val c = coeur(ft4 = true)
        delaiMs = 900
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -9)
        entend(5, "F5ABC", "F4IOZ F5ABC RR73", -9)
        pas(c, at(2, 950)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(10))
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ R-09", "6:F5ABC F4IOZ 73"), vus())
    }

    // ======================================================================= 18. our own signal heard back (satellite)

    @Test fun s18a_notre_retour_n_est_ni_un_appelant_ni_le_partenaire() {
        val c = coeur(ft4 = true, sat = true)
        entend(1, "F5ABC", "F4IOZ F5ABC JN03", -12)
        entend(3, "F5ABC", "F4IOZ F5ABC R-07", -10)
        entend(5, "F5ABC", "F4IOZ F5ABC 73", -10)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(2, 3000))
        // Our CQ and our Tx2 came back: decoded, never in the list of callers.
        assertTrue(ecoute.entendus.any { it.appelant == "F4IOZ" })
        assertTrue(c.file().none { Pileup.base(it.appel.indicatif) == "F4IOZ" })
        pas(c, at(8))
        assertEquals(listOf("0:CQ F4IOZ JN18", "2:F5ABC F4IOZ -12", "4:F5ABC F4IOZ RR73"), vus())
        assertEquals(1, carnet.size)
    }

    @Test fun s18b_notre_retour_ne_vote_pas_dans_la_garde_d_horloge() {
        val c = coeur(ft4 = true, sat = true)
        t = at(4)
        ecoute.entendus = listOf(
            Ft8Entendu(at(3), "CQ DL1AA JO31", "DL1AA", null, "JO31", 900, -8, 1.8, "FT4"),
            Ft8Entendu(at(3), "CQ OK1BB JN79", "OK1BB", null, "JN79", 1500, -8, 1.8, "FT4"),
            Ft8Entendu(at(2), "CQ F4IOZ JN18", "F4IOZ", null, "JN18", 1100, -6, 0.6, "FT4"))
        // Two other stations only: not enough to judge the clock (at least 3).
        assertNull(c.decalageHorloge(t))
    }

    // ======================================================================= 19–22. passes: already worked, previous pass, LOS, AOS

    @Test fun s19_deja_contacte_sur_ce_passage_pas_de_reponse_un_seul_saut() {
        passage = (T0 - 5 * 60_000L) to (T0 + 10 * 60_000L)
        recents["F5ABC"] = T0 - 2 * 60_000L
        val c = coeur(ft4 = true, sat = true)
        for (k in listOf(1, 3, 5)) entend(k, "F5ABC", "F4IOZ F5ABC JN03", -9)
        pas(c, at(8))
        assertTrue(vus().toString(), envoyes.isEmpty())
        assertEquals(sauts().toString(), 1, sauts().size)
    }

    @Test fun s20_station_du_passage_precedent_repondue_sur_le_nouveau() {
        passage = (T0 - 5 * 60_000L) to (T0 + 10 * 60_000L)
        recents["F5ABC"] = T0 - 2 * 3_600_000L
        val c = coeur(ft4 = true, sat = true)
        for (k in listOf(1, 3)) entend(k, "F5ABC", "F4IOZ F5ABC JN03", -9)
        pas(c, at(4))
        assertEquals(listOf("2:F5ABC F4IOZ -09"), vus())
    }

    @Test fun s21_los_en_plein_contact_plus_d_emission_automatique() {
        passage = (T0 - 10 * 60_000L) to (T0 + 5 * 7_500L)
        val c = coeur(ft4 = true, sat = true)
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(12))
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ JN18"), vus())
        // The contact let go, not noted (incomplete), the automation not paused.
        assertEquals(Ft8Qso.Etape.REPOS, c.sequence.etape); assertTrue(carnet.isEmpty()); assertFalse(c.pause)
    }

    @Test fun s21c_los_apres_notre_rr73_contact_complet_note_une_fois() {
        passage = (T0 - 10 * 60_000L) to (T0 + 5 * 7_500L)
        val c = coeur(ft4 = true, sat = true)
        entend(1, "F5ABC", "F4IOZ F5ABC JN03", -12)
        entend(3, "F5ABC", "F4IOZ F5ABC R-07", -10)
        // Its R-report again after the LOS: nothing goes any more.
        entend(5, "F5ABC", "F4IOZ F5ABC R-07", -10)
        entend(7, "DL1BBB", "F4IOZ DL1BBB JO31", -10, 1800)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(10))
        assertEquals(listOf("0:CQ F4IOZ JN18", "2:F5ABC F4IOZ -12", "4:F5ABC F4IOZ RR73"), vus())
        assertEquals(1, carnet.size)
    }

    @Test fun s22_appel_a_l_aos_repondu() {
        passage = T0 to (T0 + 10 * 60_000L)
        val c = coeur(ft4 = true, sat = true)
        entend(1, "F5ABC", "F4IOZ F5ABC JN03", -9)
        pas(c, at(3))
        assertEquals(listOf("2:F5ABC F4IOZ -09"), vus())
    }

    // ======================================================================= 23. Doppler and frequency calibration moving during the contact

    @Test fun s23_doppler_et_calage_qui_bougent_le_contact_va_au_bout() {
        val c = coeur(ft4 = true, sat = true)
        echoDecalageHz = 80
        entend(1, "F5ABC", "F4IOZ F5ABC JN03", -12, 1300)
        entend(3, "F5ABC", "F4IOZ F5ABC R-07", -10, 1340)
        entend(5, "F5ABC", "F4IOZ F5ABC 73", -10, 1380)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(8))
        assertEquals(listOf("0:CQ F4IOZ JN18", "2:F5ABC F4IOZ -12", "4:F5ABC F4IOZ RR73"), vus())
        assertEquals(1, carnet.size)
        // Our returns measured: the pass's frequency balance exists.
        assertNotNull(c.bilanCalageFreq())
        assertNotNull(c.bilanCalage())
    }

    // ======================================================================= 25. 5B4AOB, RS-44, 13/12 08:32–08:34 (FT4)

    private fun cinqB4aob(): Ft8EmissionCoeur {
        val c = coeur(ft4 = true, sat = true)
        entend(1, "5B4AOB", "CQ 5B4AOB KM64", -2, 1245)
        entend(3, "5B4AOB", "F4IOZ 5B4AOB -12", -5, 1160)
        entend(5, "5B4AOB", "F4IOZ 5B4AOB RR73", -2, 1163)
        for (k in listOf(7, 9, 11)) entend(k, "5B4AOB", "F4IOZ 5B4AOB RR73", -4, 1164)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "5B4AOB", "CQ 5B4AOB KM64", -2, 1245)))
        pas(c, at(14))
        return c
    }
    @Test fun s25a_rejeu_5b4aob_jusqu_au_73() {
        cinqB4aob()
        assertEquals(listOf("2:5B4AOB F4IOZ JN18", "4:5B4AOB F4IOZ R-05", "6:5B4AOB F4IOZ 73"), vus().take(3))
        assertEquals(1, carnet.size)
    }
    @Test fun s25b_rejeu_5b4aob_son_rr73_repete_recoit_notre_73() {
        cinqB4aob()
        assertEquals(listOf("2:5B4AOB F4IOZ JN18", "4:5B4AOB F4IOZ R-05", "6:5B4AOB F4IOZ 73", "8:5B4AOB F4IOZ 73", "10:5B4AOB F4IOZ 73"), vus())
        assertEquals(1, carnet.size)
    }

    // ======================================================================= 27. RRR (our setting) and the partner silent after

    @Test fun s27_apres_notre_rrr_sans_73_l_auto_repond_au_suivant() {
        val c = coeur()
        c.rrr = true
        entend(1, "F5AAA", "F4IOZ F5AAA JN03", -5, 1000)
        entend(3, "F5AAA", "F4IOZ F5AAA R-03", -5, 1000)
        for (k in listOf(5, 7, 9, 11)) entend(k, "DL1BBB", "F4IOZ DL1BBB JO31", -15, 1800)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(13))
        assertEquals("4:F5AAA F4IOZ RRR", vus()[2])
        assertTrue(vus().toString(), vus().any { it.endsWith("DL1BBB F4IOZ -15") })
    }

    // ======================================================================= 28. autoMax

    @Test fun s28_automax_borne_une_chaine_de_contacts() {
        val c = coeur()
        c.autoMax = 3
        entend(1, "F5AAA", "F4IOZ F5AAA JN03", -5, 1000)
        entend(3, "F5AAA", "F4IOZ F5AAA R-03", -5, 1000)
        entend(5, "F5AAA", "F4IOZ F5AAA 73", -5, 1000)
        entend(5, "DL1BBB", "F4IOZ DL1BBB JO31", -15, 1800)
        entend(7, "DL1BBB", "F4IOZ DL1BBB R-11", -15, 1800)
        entend(7, "OK1CCC", "F4IOZ OK1CCC JN79", -12, 600)
        entend(9, "OK1CCC", "F4IOZ OK1CCC JN79", -12, 600)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(12))
        // The click's CQ, then three automatic messages at most, then the pause.
        assertEquals(listOf("0:CQ F4IOZ JN18", "2:F5AAA F4IOZ -05", "4:F5AAA F4IOZ RR73", "6:DL1BBB F4IOZ -15"), vus())
        assertTrue(c.pause)
    }

    // ======================================================================= 30. the audio frequency changed

    @Test fun s30_frequence_audio_changee_en_cours_de_contact() {
        val c = coeur()
        entend(1, "F5ABC", "CQ F5ABC JN03", -8, 1200)
        entend(3, "F5ABC", "F4IOZ F5ABC -11", -9, 1200)
        // It moves its own audio: terrestrial, ours does not follow it.
        entend(5, "F5ABC", "F4IOZ F5ABC RR73", -9, 1700)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8, 1200)))
        pas(c, at(3)); c.frequenceHz = 800
        pas(c, at(8))
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ R-09", "6:F5ABC F4IOZ 73"), vus())
        assertEquals(listOf(1500, 800, 800), envoyes.map { it.third })
    }

    // ======================================================================= 31. compound and hashed callsigns

    @Test fun s31a_partenaire_a_prefixe_ea8_f5abc() {
        val c = coeur()
        entend(1, "EA8/F5ABC", "CQ EA8/F5ABC", -8)
        entend(3, "EA8/F5ABC", "F4IOZ <EA8/F5ABC> -11", -9)
        entend(5, "EA8/F5ABC", "<F4IOZ> EA8/F5ABC RR73", -9)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "EA8/F5ABC", "CQ EA8/F5ABC", -8)))
        pas(c, at(8))
        assertEquals(listOf("2:<EA8/F5ABC> F4IOZ JN18", "4:<EA8/F5ABC> F4IOZ R-09", "6:EA8/F5ABC <F4IOZ> 73"), vus())
        assertEquals(listOf("EA8/F5ABC"), carnet.map { it.indicatif })
    }

    @Test fun s31b_partenaire_portable_f5abc_p() {
        val c = coeur(ft4 = true)
        entend(1, "F5ABC/P", "CQ F5ABC/P JN03", -8)
        entend(3, "F5ABC/P", "F4IOZ F5ABC/P -11", -9)
        entend(5, "F5ABC/P", "F4IOZ F5ABC/P RR73", -9)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC/P", "CQ F5ABC/P JN03", -8)))
        pas(c, at(8))
        assertEquals(3, envoyes.size)
        assertTrue(vus().toString(), vus()[1].contains("R-09") && vus()[2].endsWith("73"))
        assertEquals(listOf("F5ABC/P"), carnet.map { it.indicatif })
    }

    @Test fun s31c_indicatif_hache_inconnu_ignore() {
        val c = coeur()
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        entend(3, null, "F4IOZ <...> -11", -9)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        pas(c, at(5))
        // A line from an unknown hash is not the partner's: Tx1 again.
        assertEquals(listOf("2:F5ABC F4IOZ JN18", "4:F5ABC F4IOZ JN18"), vus())
    }

    @Test fun s31d_mon_indicatif_compose_les_six_messages_se_codent() {
        moi = "F4IOZ/P"
        val c = coeur()
        entend(1, "F5ABC", "CQ F5ABC JN03", -8)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5ABC", "CQ F5ABC JN03", -8)))
        val m = c.sequence.messages()
        for ((i, s) in m.withIndex()) assertNotNull("Tx${i + 1} « $s »", fr.f4ioz.satcombo.domain.Ft8Pliage.plie(s))
        pas(c, at(3))
        assertEquals(1, envoyes.size)
    }

    // ======================================================================= 32. directed CQ

    @Test fun s32a_notre_cq_pota() {
        val c = coeur()
        c.motCq = "POTA"
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(1))
        assertEquals(listOf("0:CQ POTA F4IOZ JN18"), vus())
    }

    @Test fun s32b_cq_dx_repondu_au_clic_jamais_tout_seul() {
        val c = coeur()
        c.autoCqPays = true
        entend(1, "K1ABC", "CQ DX K1ABC FN42", -8, 900)
        entend(1, "W1XYZ", "CQ W1XYZ FN31", -10, 1700)
        pas(c, at(3))
        // The automatic call takes the plain CQ only.
        assertEquals(listOf("2:W1XYZ F4IOZ JN18"), vus())
        c.abandonne()
        entend(3, "K1ABC", "CQ DX K1ABC FN42", -8, 900)
        pas(c, at(4, 600)); assertNull(c.repond(ligne(3, "K1ABC", "CQ DX K1ABC FN42", -8, 900)))
        pas(c, at(5))
        assertEquals("4:K1ABC F4IOZ JN18", vus().last())
    }

    // ======================================================================= 33. tail-end

    @Test fun s33_tail_end_le_clic_attend_la_fin_de_son_contact() {
        val c = coeur()
        entend(1, "F5XYZ", "F1YYY F5XYZ -10", -8)
        entend(2, "F1YYY", "F5XYZ F1YYY R-05", -12, 1700)
        entend(3, "F5XYZ", "F1YYY F5XYZ RR73", -8)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "F5XYZ", "F1YYY F5XYZ -10", -8)))
        assertTrue(c.attend)
        pas(c, at(3, 5000))
        assertTrue(vus().toString(), envoyes.isEmpty())
        pas(c, at(5))
        assertEquals(listOf("4:F5XYZ F4IOZ JN18"), vus())
    }

    // ======================================================================= 35. parity

    @Test fun s35_cq_en_creneaux_impairs() {
        val c = coeur()
        c.pairCq = false
        entend(2, "F5ABC", "F4IOZ F5ABC JN03", -9)
        pas(c, at(0, 500)); assertNull(c.appelleCq())
        pas(c, at(4))
        assertEquals(listOf("1:CQ F4IOZ JN18", "3:F5ABC F4IOZ -09"), vus())
    }

    // ------------------------------------------------------------ D6, option C: terrestrial per band and UTC day

    private val pays = { x: String -> fr.f4ioz.satcombo.domain.Dxcc.entite(x)?.nom }

    /** Terrestrial on 2 m, the log holding [contacts]; F5ABC calls me twice. */
    private fun terreAvecCarnet(contacts: List<Pileup.Contact>): Ft8EmissionCoeur {
        val c = coeur()
        c.bande = { "2m" }
        c.connu = { Pileup.connuDe(contacts + carnet.map { Pileup.Contact(it.indicatif, it.carre, "", 144.174, it.quandMs) }, c.terrestre(), "2m", pays, t) }
        for (k in listOf(1, 3)) entend(k, "F5ABC", "F4IOZ F5ABC JN03", -9)
        pas(c, at(4))
        return c
    }

    @Test fun s20b_terrestre_meme_jour_meme_bande_pas_de_reponse_automatique() {
        terreAvecCarnet(listOf(Pileup.Contact("F5ABC", "JN03", "", 144.174, T0 - 2 * 3_600_000L)))
        assertTrue(vus().toString(), envoyes.isEmpty())
        assertEquals(sauts().toString(), 1, sauts().size)
        assertTrue(sauts()[0], sauts()[0].contains("aujourd'hui sur cette bande"))
    }

    @Test fun s20c_terrestre_autre_bande_ou_satellite_le_meme_jour_repondu() {
        terreAvecCarnet(listOf(Pileup.Contact("F5ABC", "JN03", "", 432.174, T0 - 2 * 3_600_000L),
            Pileup.Contact("F5ABC", "JN03", "RS-44", 145.950, T0 - 3_600_000L)))
        assertEquals(listOf("2:F5ABC F4IOZ -09"), vus())
    }

    @Test fun s20d_terrestre_le_lendemain_repondu() {
        // 16:47 UTC: 20 hours earlier is the previous UTC day.
        terreAvecCarnet(listOf(Pileup.Contact("F5ABC", "JN03", "", 144.174, T0 - 20 * 3_600_000L)))
        assertEquals(listOf("2:F5ABC F4IOZ -09"), vus())
    }

    @Test fun s20e_terrestre_meme_jour_le_clic_reste_possible() {
        val c = terreAvecCarnet(listOf(Pileup.Contact("F5ABC", "JN03", "", 144.174, T0 - 2 * 3_600_000L)))
        // The page asks « Appeler quand même ? » (FtVisuelJs); its answer is an ordinary click.
        assertNull(c.repond(ligne(3, "F5ABC", "F4IOZ F5ABC JN03", -9)))
        pas(c, at(5))
        assertEquals(listOf("4:F5ABC F4IOZ -09"), vus())
    }

    // ======================================================================= 30. our CQ unanswered: the CQ of a new square called instead

    private fun cqNouveauPendantNotreCq(ft4: Boolean, sat: Boolean, reponse: Boolean) {
        val c = coeur(ft4 = ft4, sat = sat)
        c.cqRepete = true; c.cqMax = 3; c.autoCqCarre = true
        entend(1, "ON4WIY", "CQ ON4WIY JO21", -11, 1500)
        if (reponse) entend(1, "F5ABC", "F4IOZ F5ABC JN03", -12, 1300)
        pas(c, at(0, 100)); assertNull(c.appelleCq())
        pas(c, at(3))
        // An answer to our CQ first; else the new square in our next slot, in place of our CQ.
        assertEquals(listOf("0:CQ F4IOZ JN18", if (reponse) "2:F5ABC F4IOZ -12" else "2:ON4WIY F4IOZ JN18"), vus())
        if (!reponse) {
            pas(c, at(30))
            assertEquals(vus().toString(), 1, vus().count { it.contains("CQ F4IOZ") })
        }
    }
    @Test fun s30a_cq_nouveau_interrompt_notre_cq_ft4_terrestre() = cqNouveauPendantNotreCq(true, false, false)
    @Test fun s30b_cq_nouveau_interrompt_notre_cq_ft8_satellite() = cqNouveauPendantNotreCq(false, true, false)
    @Test fun s30c_cq_nouveau_interrompt_notre_cq_ft4_satellite() = cqNouveauPendantNotreCq(true, true, false)
    @Test fun s30d_la_reponse_a_notre_cq_passe_avant_ft4_satellite() = cqNouveauPendantNotreCq(true, true, true)

    // ======================================================================= 36. a compound partner answering with its home call

    private fun composeIndicatifDeBase(ft4: Boolean, sat: Boolean) {
        val c = coeur(ft4 = ft4, sat = sat)
        entend(1, "SM/R1CR", "CQ SM/R1CR", -8)
        // Its report and its RR73 carry its home call only (a standard message has room for it, not for the compound one).
        entend(3, "R1CR", "F4IOZ R1CR -11", -9)
        entend(5, "R1CR", "F4IOZ R1CR RR73", -9)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "SM/R1CR", "CQ SM/R1CR", -8)))
        pas(c, at(8))
        // The same contact all along, our messages keep its full callsign, and so does the log.
        assertEquals(listOf("2:<SM/R1CR> F4IOZ JN18", "4:<SM/R1CR> F4IOZ R-09", "6:SM/R1CR <F4IOZ> 73"), vus())
        assertEquals(listOf("SM/R1CR"), carnet.map { it.indicatif })
        assertEquals("-11", carnet[0].rapportRecu)
        assertTrue(sauts().toString(), sauts().isEmpty())
    }
    @Test fun s36a_partenaire_compose_repond_avec_son_indicatif_de_base_ft8_terrestre() = composeIndicatifDeBase(false, false)
    @Test fun s36b_partenaire_compose_repond_avec_son_indicatif_de_base_ft4_satellite() = composeIndicatifDeBase(true, true)

    @Test fun s36c_un_autre_prefixe_ne_prend_pas_le_contact() {
        val c = coeur()
        entend(1, "SM/R1CR", "CQ SM/R1CR", -8)
        // EA8/R1CR is another station (another compound form of the same home call): its report is not our partner's.
        entend(3, "EA8/R1CR", "F4IOZ <EA8/R1CR> -03", -5)
        entend(5, "SM/R1CR", "F4IOZ <SM/R1CR> -11", -9)
        entend(7, "SM/R1CR", "<F4IOZ> SM/R1CR RR73", -9)
        pas(c, at(2, 600)); assertNull(c.repond(ligne(1, "SM/R1CR", "CQ SM/R1CR", -8)))
        pas(c, at(10))
        assertEquals(listOf("2:<SM/R1CR> F4IOZ JN18", "4:<SM/R1CR> F4IOZ JN18", "6:<SM/R1CR> F4IOZ R-09", "8:SM/R1CR <F4IOZ> 73"), vus())
        assertEquals(listOf("SM/R1CR"), carnet.map { it.indicatif })
        assertEquals("-11", carnet[0].rapportRecu)
    }

    @Test fun s36d_meme_station_les_regles() {
        assertTrue(Ft8Qso.memeStation("SM/R1CR", "R1CR"))
        assertTrue(Ft8Qso.memeStation("SM/R1CR", "<SM/R1CR>"))
        assertTrue(Ft8Qso.memeStation("F5ABC/P", "F5ABC"))
        assertTrue(Ft8Qso.memeStation("F5ABC", "EA8/F5ABC"))
        assertFalse(Ft8Qso.memeStation("SM/R1CR", "EA8/R1CR"))
        assertFalse(Ft8Qso.memeStation("F5ABC/P", "F5ABC/M"))
        assertFalse(Ft8Qso.memeStation("SM/R1CR", "R1CX"))
        assertFalse(Ft8Qso.memeStation("SM/R1CR", null))
        assertFalse(Ft8Qso.memeStation("SM/R1CR", "<...>"))
    }

    // ======================================================================= 37. a free-text « 73 » is no callsign

    @Test fun s37a_un_73_en_texte_libre_n_est_jamais_appele() {
        val c = coeur()
        c.autoCqPays = true; c.autoCqCarre = true
        // A free text: the decoder names no station in it.
        entend(1, null, "LY1R 73", -6, 900)
        entend(1, null, "LY1R RR73", -6, 1500)
        pas(c, at(4))
        assertTrue(vus().toString(), envoyes.isEmpty())
        assertTrue(c.file(t).toString(), c.file(t).isEmpty())
    }

    @Test fun s37b_relu_du_journal_le_73_n_est_pas_un_indicatif() {
        val j = fr.f4ioz.satcombo.domain.JournalFt
        assertEquals(Triple("LY1R", null, null), j.analyse("LY1R 73"))
        assertEquals(Triple("LY1R", null, null), j.analyse("LY1R RR73"))
        assertEquals(Triple("LY1R", null, null), j.analyse("LY1R RRR"))
        assertEquals(Triple("MM9SQL", null, null), j.analyse("MM9SQL +05"))
        // The standard messages are read as before.
        assertEquals(Triple("F5ABC", "F4IOZ", null), j.analyse("F4IOZ F5ABC RR73"))
        assertEquals(Triple("F5ABC", null, "JN03"), j.analyse("CQ F5ABC JN03"))
        // A line written by the live decoder (free text: no caller column) read back later.
        val d = j.lit("$T0\tFT8\t-6\t0.4\t900\tLY1R RR73\t\t\t\t0\t0")!!
        assertEquals("LY1R", d.appelant); assertNull(d.appele)
        val r = fr.f4ioz.satcombo.demo.ApiRadio.decoupe("LY1R 73")
        assertEquals(Triple("LY1R", null, null), r)
    }

    @Test fun s37c_la_page_ne_marque_pas_un_73_comme_nouveau() {
        val l = listOf(fr.f4ioz.satcombo.demo.ApiRadio.Ligne(T0, "LY1R RR73", "RR73", "LY1R", null, 900, -6, 0.4, "FT8"))
        val o = fr.f4ioz.satcombo.demo.ApiRadio.ft8(true, "FT8", 0f, 0.3f, 1, true, 200, 3000, emptyList(), FloatArray(0), l, "F4IOZ", null, emptySet(),
            paysFaits = setOf("France"), carresFaits = setOf("JN18"), maintenant = T0 + 15_000L)
        val e = o.getJSONArray("entendus").getJSONObject(0)
        assertEquals("", e.getString("de"))
        assertFalse(e.getBoolean("nouveauPays"))
        assertEquals(0, e.getInt("vu"))
        for (x in listOf("73", "RR73", "RRR", "-05", "R+03", "CQ", "HELLO")) assertFalse(x, Ft8Qso.estIndicatif(x))
        for (x in listOf("LY1R", "G4ABC", "SM/R1CR", "<F4IOZ>", "F5ABC/P")) assertTrue(x, Ft8Qso.estIndicatif(x))
    }
}

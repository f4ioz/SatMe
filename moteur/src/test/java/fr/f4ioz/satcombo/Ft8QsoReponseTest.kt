/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.domain.Ft8Pliage
import fr.f4ioz.satcombo.domain.Ft8Qso
import fr.f4ioz.satcombo.domain.Ft8Qso.Etape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * « Répondre » on a decoded line: the message proposed (and so sent) follows what the station sent, as in WSJT-X
 * (Tx1 call + grid, Tx2 report, Tx3 R + report, Tx4 RR73, Tx5 73), with the report **measured** for that station.
 */
class Ft8QsoReponseTest {

    private val t0 = 1_700_000_010_000L
    private fun recu(texte: String, de: String?, a: String?, snr: Int, loc: String? = null, n: Int = 1, ft4: Boolean = false): Ft8Qso.Recu {
        val duree = Ft8Qso.dureeTrancheMs(ft4)
        val debut = t0 + n * duree
        return Ft8Qso.Recu(texte, de, a, loc, snr, 1200, debut, Ft8Qso.estPaire(Ft8Qso.tranche(debut, ft4)))
    }

    /** What I answer with, my callsign F4IOZ in JN18FS. */
    private class Cas(val recu: String, val de: String, val a: String?, val loc: String?, val snr: Int, val attendu: String, val etape: Etape)

    private val table = listOf(
        // The station calls CQ (plain, directed, with a number): Tx1, my call and my grid.
        Cas("CQ K1ABC FN42", "K1ABC", null, "FN42", -7, "K1ABC F4IOZ JN18", Etape.APPEL),
        Cas("CQ DX K1ABC FN42", "K1ABC", null, "FN42", -12, "K1ABC F4IOZ JN18", Etape.APPEL),
        Cas("CQ POTA K1ABC FN42", "K1ABC", null, "FN42", 3, "K1ABC F4IOZ JN18", Etape.APPEL),
        // It calls me, with its grid or without: Tx2, my report measured for it (never a fixed value).
        Cas("F4IOZ K1ABC FN42", "K1ABC", "F4IOZ", "FN42", -14, "K1ABC F4IOZ -14", Etape.RAPPORT),
        Cas("F4IOZ K1ABC FN42", "K1ABC", "F4IOZ", "FN42", 5, "K1ABC F4IOZ +05", Etape.RAPPORT),
        Cas("F4IOZ K1ABC", "K1ABC", "F4IOZ", null, -3, "K1ABC F4IOZ -03", Etape.RAPPORT),
        // It sends its report: Tx3, R and my measured report.
        Cas("F4IOZ K1ABC -05", "K1ABC", "F4IOZ", null, -14, "K1ABC F4IOZ R-14", Etape.R_RAPPORT),
        Cas("F4IOZ K1ABC +03", "K1ABC", "F4IOZ", null, 2, "K1ABC F4IOZ R+02", Etape.R_RAPPORT),
        // It sends R and its report: Tx4, RR73.
        Cas("F4IOZ K1ABC R-05", "K1ABC", "F4IOZ", null, -14, "K1ABC F4IOZ RR73", Etape.RR73),
        Cas("F4IOZ K1ABC R+10", "K1ABC", "F4IOZ", null, -14, "K1ABC F4IOZ RR73", Etape.RR73),
        // It sends RR73 or RRR: Tx5, my 73.
        Cas("F4IOZ K1ABC RR73", "K1ABC", "F4IOZ", null, -9, "K1ABC F4IOZ 73", Etape.FIN73),
        Cas("F4IOZ K1ABC RRR", "K1ABC", "F4IOZ", null, -9, "K1ABC F4IOZ 73", Etape.FIN73),
        // It is in contact with someone else (tail-ending): my call with my grid.
        Cas("G4XYZ K1ABC -05", "K1ABC", "G4XYZ", null, -9, "K1ABC F4IOZ JN18", Etape.APPEL),
        // A compound callsign (type 4, no grid, no report): the hashed forms, still packable.
        Cas("CQ PJ4/K1ABC", "PJ4/K1ABC", null, null, -3, "<PJ4/K1ABC> F4IOZ JN18", Etape.APPEL),
        Cas("<F4IOZ> PJ4/K1ABC RR73", "PJ4/K1ABC", "F4IOZ", null, -3, "PJ4/K1ABC <F4IOZ> 73", Etape.FIN73),
    )

    @Test fun chaque_message_recu_donne_la_bonne_reponse_en_ft8_et_en_ft4() {
        for (ft4 in listOf(false, true)) for (c in table) {
            val q = Ft8Qso("F4IOZ", "JN18FS"); q.ft4 = ft4
            val r = recu(c.recu, c.de, c.a, c.snr, c.loc, ft4 = ft4)
            assertNull(c.recu, q.repond(r, r.tranche + Ft8Qso.dureeTrancheMs(ft4)))
            assertEquals(c.recu, c.attendu, q.aEnvoyer())
            assertEquals(c.recu, c.etape, q.etape)
            // The station answered is the partner, and we speak in the slots opposite to its own.
            assertEquals(c.recu, Ft8Qso.base(c.de), Ft8Qso.base(q.partenaire!!))
            assertEquals(c.recu, !r.pair, q.pair)
            // Whatever is proposed can be sent: it packs.
            assertNotNull(c.recu, Ft8Pliage.plie(q.aEnvoyer()!!))
        }
    }

    @Test fun le_report_envoye_est_celui_mesure_pour_cette_station_jamais_une_valeur_fixe() {
        for (snr in -24..20) {
            val q = Ft8Qso("F4IOZ", "JN18FS")
            val r = recu("F4IOZ K1ABC FN42", "K1ABC", "F4IOZ", snr, "FN42")
            assertNull(q.repond(r, r.tranche + 15_000))
            assertEquals("K1ABC F4IOZ " + Ft8Qso.rapport(snr), q.aEnvoyer())
            assertEquals(snr, q.rapportEnvoye)
        }
        // Out of the 77-bit range: clamped to what a report can carry, not refused.
        val q = Ft8Qso("F4IOZ", "JN18FS")
        val r = recu("F4IOZ K1ABC FN42", "K1ABC", "F4IOZ", -40, "FN42")
        assertNull(q.repond(r, r.tranche + 15_000))
        assertEquals("K1ABC F4IOZ " + Ft8Qso.rapport(Ft8Qso.borne(-40)), q.aEnvoyer())
    }

    @Test fun un_73_simple_clot_le_contact_sans_rien_a_envoyer() {
        val q = Ft8Qso("F4IOZ", "JN18FS")
        val r = recu("F4IOZ K1ABC 73", "K1ABC", "F4IOZ", -9)
        val m = q.repond(r, r.tranche + 15_000)
        assertNotNull(m); assertTrue(m!!, m.contains("73"))
        assertNull(q.aEnvoyer()); assertEquals(0, q.prochain); assertEquals(Etape.FINI, q.etape)
        assertNull("nothing exchanged: nothing to log", q.aNoter)
    }

    @Test fun la_suite_s_enchaine_de_ce_que_la_station_envoie_apres_la_reponse() {
        // Answer its CQ (Tx1), then its report, its R-report, its RR73: each moves the proposal to the right message.
        val q = Ft8Qso("F4IOZ", "JN18FS")
        val cq = recu("CQ K1ABC FN42", "K1ABC", null, -7, "FN42", n = 1)
        assertNull(q.repond(cq, cq.tranche + 15_000))
        assertEquals("K1ABC F4IOZ JN18", q.aEnvoyer()); q.envoye(1, cq.tranche + 30_000)
        q.recoit(listOf(recu("F4IOZ K1ABC -11", "K1ABC", "F4IOZ", -9, n = 3)), true)
        assertEquals(3, q.prochain); assertEquals("le report de sa ligne qui répond, pas celui de son CQ", "K1ABC F4IOZ R-09", q.aEnvoyer()); assertEquals(-11, q.rapportRecu)
        q.envoye(3, t0 + 4 * 15_000L)
        q.recoit(listOf(recu("F4IOZ K1ABC RR73", "K1ABC", "F4IOZ", -9, n = 5)), true)
        assertEquals(5, q.prochain); assertEquals("K1ABC F4IOZ 73", q.aEnvoyer())
        q.envoye(5, t0 + 6 * 15_000L)
        assertEquals(Etape.FINI, q.etape); assertFalse(q.aNoter == null)
        assertEquals("K1ABC", q.aNoter!!.indicatif); assertEquals("FN42", q.aNoter!!.carre)
    }

    @Test fun ma_propre_ligne_et_un_indicatif_hache_inconnu_sont_refuses() {
        val q = Ft8Qso("F4IOZ", "JN18FS")
        assertNotNull(q.repond(recu("CQ F4IOZ JN18", "F4IOZ", null, -5), t0 + 30_000))
        assertNotNull(q.repond(recu("<...> 1ABC", null, null, -5), t0 + 30_000))
    }

    /** RS-44, 16/11: we call KB2M, it answers +06, we send R + the SNR of its answer (-05 since 08/12), it sends RR73 and we answer that line: the log keeps both reports. */
    @Test fun la_sequence_kb2m_garde_les_deux_rapports_meme_si_on_repond_a_son_rr73() {
        val q = Ft8Qso("F4IOZ", "JN18FS")
        val cq = recu("CQ KB2M FM29", "KB2M", null, -12, "FM29", n = 0)
        assertNull(q.repond(cq, cq.tranche + 15_000))
        assertEquals("KB2M F4IOZ JN18", q.aEnvoyer()); q.envoye(1, t0 + 20_000)
        q.recoit(listOf(recu("F4IOZ KB2M +06", "KB2M", "F4IOZ", -5, n = 2)), true)
        assertEquals("KB2M F4IOZ R-05", q.aEnvoyer()); q.envoye(3, t0 + 60_000)
        // Its RR73 (heard at -5 dB): answered by a click on the line, the contact is not restarted.
        val rr73 = recu("F4IOZ KB2M RR73", "KB2M", "F4IOZ", -5, n = 4)
        assertNull(q.repond(rr73, rr73.tranche + 15_000))
        assertEquals("KB2M F4IOZ 73", q.aEnvoyer())
        q.envoye(5, t0 + 100_000)
        val f = q.aNoter!!
        assertEquals("KB2M", f.indicatif); assertEquals("FM29", f.carre)
        assertEquals("-05", f.rapportEnvoye); assertEquals("+06", f.rapportRecu)
        // Same sequence without the click: the automatic sequence reaches the same log entry.
        val r = Ft8Qso("F4IOZ", "JN18FS")
        assertNull(r.repond(cq, cq.tranche + 15_000)); r.envoye(1, t0 + 20_000)
        r.recoit(listOf(recu("F4IOZ KB2M +06", "KB2M", "F4IOZ", -5, n = 2)), true); r.envoye(3, t0 + 60_000)
        r.recoit(listOf(recu("F4IOZ KB2M RR73", "KB2M", "F4IOZ", -5, n = 4)), true); r.envoye(5, t0 + 100_000)
        assertEquals("-05", r.aNoter!!.rapportEnvoye); assertEquals("+06", r.aNoter!!.rapportRecu)
    }

    /** RR73 looks like a grid (field RR, square 73): a click on it gives our 73, whether or not a decoder left it as the locator. */
    @Test fun un_clic_sur_un_rr73_donne_le_73_meme_si_le_locator_lu_est_rr73() {
        for (ft4 in listOf(false, true)) for (loc in listOf<String?>(null, "RR73")) {
            val q = Ft8Qso("F4IOZ", "JN18FS"); q.ft4 = ft4
            val r = recu("F4IOZ K1ABC RR73", "K1ABC", "F4IOZ", -9, loc, ft4 = ft4)
            assertNull(q.repond(r, r.tranche + Ft8Qso.dureeTrancheMs(ft4)))
            assertEquals("K1ABC F4IOZ 73", q.aEnvoyer()); assertEquals(Etape.FIN73, q.etape)
            assertNull("RR73 is not a grid", q.sonCarre)
            // Nothing goes out by itself: the message is only proposed.
            assertEquals(5, q.prochain)
        }
    }

    /** RRR too (FT4 and FT8): a click gives "LUI MOI 73", the message only prepared. */
    @Test fun un_clic_sur_un_rrr_donne_le_73() {
        for (ft4 in listOf(false, true)) for (mot in listOf("RR73", "RRR")) {
            val q = Ft8Qso("F4IOZ", "JN18FS"); q.ft4 = ft4
            val r = recu("F4IOZ K1ABC $mot", "K1ABC", "F4IOZ", -9, ft4 = ft4)
            assertNull(q.repond(r, r.tranche + Ft8Qso.dureeTrancheMs(ft4)))
            assertEquals("K1ABC F4IOZ 73", q.aEnvoyer()); assertEquals(5, q.prochain); assertNull(q.aNoter)
        }
    }

    /** « F4IOZ AO50RQ »: a callsign with a six-character locator's shape, not a CQ with a grid: the answer is a report to it, with no grid kept. */
    @Test fun un_indicatif_de_six_caracteres_n_est_ni_un_cq_ni_un_locator() {
        val q = Ft8Qso("F4IOZ", "JN18FS")
        val r = recu("F4IOZ AO50RQ", "AO50RQ", "F4IOZ", -11)
        assertFalse(q.estCq(r))
        assertNull(q.repond(r, r.tranche + 15_000))
        assertEquals("AO50RQ", q.partenaire); assertNull(q.sonCarre)
        assertEquals("<AO50RQ> F4IOZ -11", q.aEnvoyer())  // not a standard callsign: sent hashed
        assertEquals(Ft8Qso.Bout.Rien, Ft8Qso.bout("F4IOZ AO50RQ"))
    }

    /** The contact is over (our RR73 sent): a click on the partner's 73 keeps the contact offered to the log, with both reports. */
    @Test fun un_clic_sur_le_73_du_partenaire_garde_les_rapports_du_qso_a_noter() {
        for (ft4 in listOf(false, true)) {
            val q = Ft8Qso("F4IOZ", "JN18FS"); q.ft4 = ft4
            val cq = recu("CQ KB2M FN30", "KB2M", null, -6, "FN30", n = 1, ft4 = ft4)
            assertNull(q.repond(cq, cq.tranche + Ft8Qso.dureeTrancheMs(ft4))); q.envoye(1, t0 + 20_000)
            q.recoit(listOf(recu("F4IOZ KB2M +06", "KB2M", "F4IOZ", -5, n = 3, ft4 = ft4)), true); q.envoye(3, t0 + 60_000)
            q.recoit(listOf(recu("F4IOZ KB2M R+06", "KB2M", "F4IOZ", -5, n = 5, ft4 = ft4)), true); q.envoye(4, t0 + 100_000)
            val fin = q.aNoter!!
            val soixanteTreize = recu("F4IOZ KB2M 73", "KB2M", "F4IOZ", -7, n = 7, ft4 = ft4)
            assertNotNull(q.repond(soixanteTreize, soixanteTreize.tranche + 20_000))
            assertEquals(fin, q.aNoter); assertEquals("+06", q.aNoter!!.rapportRecu); assertEquals(0, q.prochain)
            // Its RR73 heard again: our 73 is proposed again, the contact still offered to the log.
            val encore = recu("F4IOZ KB2M RR73", "KB2M", "F4IOZ", -7, n = 9, ft4 = ft4)
            assertNull(q.repond(encore, encore.tranche + 20_000))
            assertEquals("KB2M F4IOZ 73", q.aEnvoyer()); assertEquals(fin, q.aNoter)
        }
    }

    /** A contact logged by hand with a report missing: read back from the lines heard, up to the station's last CQ. */
    @Test fun les_rapports_manquants_sont_retrouves_jusqu_au_dernier_cq() {
        fun l(t: String, de: String, a: String?, n: Int) = recu(t, de, a, -5, n = n)
        val vus = listOf(                       // newest first
            l("KB2M F4IOZ R-04", "F4IOZ", "KB2M", 6), l("F4IOZ KB2M +06", "KB2M", "F4IOZ", 5), l("KB2M F4IOZ JN18", "F4IOZ", "KB2M", 4),
            l("CQ KB2M FN30", "KB2M", null, 3), l("F4IOZ KB2M -15", "KB2M", "F4IOZ", 2), l("KB2M F4IOZ -01", "F4IOZ", "KB2M", 1))
        val (e, r) = Ft8Qso.rapportsRetrouves(vus, "F4IOZ", "KB2M")
        assertEquals("-04", e); assertEquals("+06", r)
        // Nothing past the CQ: the earlier contact's -15 / -01 are not taken.
        val (e2, r2) = Ft8Qso.rapportsRetrouves(vus.drop(2), "F4IOZ", "KB2M")
        assertNull(e2); assertNull(r2)
    }
}

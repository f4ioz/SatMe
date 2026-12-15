/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The FT4/FT8 pass's summary, on a real evening pass of RS-44 in FT4 (8 Dec 2026, UA9APA and SV1IW) and on made-up journals. */
class BilanPassageFtTest {
    private fun ressource(n: String) = javaClass.getResource("/ft8-bilan/$n")!!.readText()
    private val journal = BilanPassageFt.litJournal(ressource("20261208-rs44-tx.tsv"))
    private val decodes = JournalFt.litTout(ressource("20261208-rs44.tsv"))

    @Test fun le_journal_reel_se_lit_en_une_session() {
        assertEquals(35, journal.tx.size)
        assertEquals(16, journal.echos.size)
        val s = BilanPassageFt.sessions(journal)
        assertEquals(1, s.size)
        assertEquals("RS-44", s[0].sat); assertEquals("FT4", s[0].mode)
        assertEquals(1796753505000L, s[0].debutMs); assertEquals(1796754337500L, s[0].finMs)
    }

    @Test fun le_passage_reel_rs44_ua9apa_sv1iw() {
        val b = BilanPassageFt.bilan(BilanPassageFt.sessions(journal)[0], decodes, "F4IOZ")
        assertEquals(35, b.emissions); assertEquals(16, b.echos); assertEquals(1, b.echosDecales)
        // Less than half came back: the uplink; one echo off by 114 Hz out of 16 is not an alignment problem.
        assertTrue(b.causes.toString(), b.causes.any { it.startsWith("Ta montée n'arrive pas toujours au satellite (16 émissions revenues sur 35)") })
        assertFalse(b.causes.any { it.contains("Aucune émission") || it.contains("calage") })
        // Both contacts stopped after the station's report: my answer did not reach them.
        assertTrue(b.faits.isEmpty())
        val ua = b.inacheves.first { it.indicatif == "UA9APA" }
        assertEquals(BilanPassageFt.Etape.R_RAPPORT, ua.etape); assertTrue(ua.etapeTexte, ua.etapeTexte.startsWith("R-report envoyé (×"))
        assertTrue(ua.perduApresReport)
        val sv = b.inacheves.first { it.indicatif == "SV1IW" }
        assertTrue(sv.perduApresReport); assertEquals(8, sv.recus)
        assertTrue(b.causes.any { it == "UA9APA, SV1IW : perdus après leur report : la station n'a pas reçu ta réponse." })
        // The stations heard on the satellite (FT4, RS-44 only: the FT8 lines of the same minutes are another receiver), myself left out.
        assertFalse(b.stations.any { it.indicatif == "F4IOZ" })
        assertEquals(-2, b.stations.first { it.indicatif == "UA9APA" }.meilleurSnr)
        assertTrue(b.stations.none { it.indicatif == "EA4T" })
        val j = BilanPassageFt.json(b)
        assertEquals(35, j.getInt("emissions")); assertEquals(2, j.getJSONArray("inacheves").length())
    }

    private fun tx(t: Long, msg: String, part: String, ton: Int = 1000, cible: Int = 1000, sat: String = "RS-44", mode: String = "FT4") =
        JournalTx.ligneTx(t, mode, sat, msg, part, 1000, ton, cible, "choisie", 0, null, 0, 0, null, null)
    private fun rx(t: Long, msg: String, hz: Int, cible: Int = 1000) = JournalTx.ligneRx(t, "FT4", "RS-44", msg, hz, 0.7, -5, 1000, cible)
    private fun dec(t: Long, msg: String, db: Int = -10) = JournalFt.analyse(msg).let { (de, a, loc) -> JournalFt.Decode(t, "FT4", db, 0.5, 900, msg, de, a, loc, false, 44909) }

    @Test fun un_qso_fini_aucun_echo_et_les_sauts_ignores() {
        val texte = listOf(JournalTx.ENTETE, tx(0, "UA9APA F4IOZ JN18", "UA9APA"), tx(15_000, "UA9APA F4IOZ R-06", "UA9APA"),
            JournalTx.ligneSaut(15_000, "FT4", "RS-44", "UA9APA", "déjà contacté"), tx(30_000, "UA9APA F4IOZ 73", "UA9APA"), "TX\tcassé").joinToString("\n")
        val j = BilanPassageFt.litJournal(texte)
        assertEquals(3, j.tx.size)
        val b = BilanPassageFt.bilan(BilanPassageFt.sessions(j)[0], listOf(dec(7_500, "F4IOZ UA9APA -12"), dec(22_500, "F4IOZ UA9APA RR73")), "F4IOZ")
        assertEquals(listOf("UA9APA"), b.faits.map { it.indicatif })
        assertTrue(b.inacheves.isEmpty())
        assertEquals(listOf("Aucune émission entendue en retour : vérifie que tu émets bien (son, puissance, fréquence de montée)."), b.causes)
    }

    @Test fun des_echos_decales_disent_le_calage() {
        val texte = listOf(tx(0, "CQ F4IOZ JN18", ""), rx(0, "CQ F4IOZ JN18", 1180), tx(15_000, "CQ F4IOZ JN18", ""), rx(15_000, "CQ F4IOZ JN18", 1020)).joinToString("\n")
        val b = BilanPassageFt.bilan(BilanPassageFt.sessions(BilanPassageFt.litJournal(texte))[0], emptyList(), "F4IOZ")
        assertEquals(2, b.echos); assertEquals(1, b.echosDecales)
        assertEquals(listOf("Échos décalés de plus de 100 Hz de la cible (1 sur 2) : souci de calage de la fréquence."), b.causes)
        assertTrue(b.faits.isEmpty() && b.inacheves.isEmpty())
    }

    @Test fun tout_revient_rien_d_anormal() {
        val texte = listOf(tx(0, "CQ F4IOZ JN18", ""), rx(0, "CQ F4IOZ JN18", 1010)).joinToString("\n")
        val b = BilanPassageFt.bilan(BilanPassageFt.sessions(BilanPassageFt.litJournal(texte))[0], emptyList(), "F4IOZ")
        assertEquals(listOf("Rien d'anormal : tes émissions reviennent bien."), b.causes)
    }

    @Test fun les_sessions_se_coupent_au_changement_de_satellite_ou_apres_un_silence() {
        val texte = listOf(tx(0, "CQ F4IOZ JN18", ""), tx(15_000, "CQ F4IOZ JN18", "", sat = ""), tx(30_000, "CQ F4IOZ JN18", "", sat = "IO-117"),
            tx(30_000 + 11 * 60_000L, "CQ F4IOZ JN18", "", sat = "IO-117")).joinToString("\n")
        val s = BilanPassageFt.sessions(BilanPassageFt.litJournal(texte))
        assertEquals(listOf(2, 1, 1), s.map { it.tx.size })
        assertEquals(listOf("RS-44", "IO-117", "IO-117"), s.map { it.sat })
    }

    @Test fun les_etapes_des_messages() {
        assertEquals(null, BilanPassageFt.etape("CQ F4IOZ JN18"))
        assertEquals(BilanPassageFt.Etape.APPEL, BilanPassageFt.etape("F4IOZ UA9APA MO05"))
        assertEquals(BilanPassageFt.Etape.RAPPORT, BilanPassageFt.etape("F4IOZ UA9APA +07"))
        assertEquals(BilanPassageFt.Etape.R_RAPPORT, BilanPassageFt.etape("UA9APA F4IOZ R-16"))
        assertEquals(BilanPassageFt.Etape.RR73, BilanPassageFt.etape("F4IOZ UA9APA RRR"))
        assertEquals(BilanPassageFt.Etape.FIN, BilanPassageFt.etape("UA9APA F4IOZ 73"))
    }
}

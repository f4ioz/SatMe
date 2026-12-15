/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.BilanReception.Ligne
import fr.f4ioz.satcombo.domain.BilanReception.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BilanReceptionTest {

    private val t0 = 1_800_000_000_000L
    private val jour = 86_400_000L

    /** Pass number [k] of satellite [n]: 10 min, heard [ent] s, S-meter [s] (Icom's scale), [dec] APRS frames. */
    private fun ligne(k: Int, ent: Int? = 300, s: Double? = 80.0, dec: Int = 4, n: Int = 25544, el: Double = 40.0) =
        Ligne("${n}_${t0 + k * jour}", n, "ISS", t0 + k * jour, t0 + k * jour + 600_000L, el, s, if (s == null) "" else "S", ent,
            if (dec > 0) mapOf("APRS" to dec) else emptyMap())

    @Test fun the_line_is_read_from_the_report_with_the_s_meter() {
        val r = RapportPassage.Rapport("25544_$t0", "ISS", 25544, t0, t0 + 600_000L,
            points = (0..10).map { RapportPassage.Point(t0 + it * 60_000L, 10.0 * it, if (it <= 5) it * 10.0 else (10 - it) * 10.0) },
            // A reading every 6 s: quiet (S1) but for the middle 40 % (S7), and a peak after the LOS that does not count.
            niveaux = (0 until 100).map { RapportPassage.Niveau(t0 + it * 6_000L, if (it in 30 until 70) 93.0 else 13.0) } +
                RapportPassage.Niveau(t0 + 700_000L, 200.0),
            niveauUnite = "S",
            evenements = listOf(RapportPassage.Evenement(t0 + 1, "APRS", "F4XYZ"), RapportPassage.Evenement(t0 + 2, "APRS", "F1ABC"),
                RapportPassage.Evenement(t0 + 3, "CW", "CQ"), RapportPassage.Evenement(t0 + 4, "TLM", "trame")),
            images = listOf(RapportPassage.Image(t0 + 5, "PD120", "image/jpeg", ByteArray(1), "a.png")),
            contacts = listOf(RapportPassage.Contact(t0 + 6, "F4XYZ")), tramesTelemesure = 3)
        val l = BilanReception.duRapport(r)
        assertEquals(50.0, l.elMax, 1e-9)
        assertEquals("S", l.unite); assertEquals(93.0, l.signalMax!!, 1e-9)
        assertEquals("S7", BilanReception.signal(l))
        assertEquals(240, l.entenduS); assertEquals(600, l.dureeS)
        // By mode, in the order told; the telemetry counted once (its frames, not their events).
        assertEquals(listOf("QSO" to 1, "SSTV" to 1, "APRS" to 2, "CW" to 1, "TLM" to 3), l.decodages.toList())
        val t = BilanReception.texte(l, BilanReception.compare(l, emptyList()))
        assertEquals("él. max 50° · signal max S7 · entendu 4 min 00 sur 10 min 00 · QSO 1, SSTV 1, APRS 2, CW 1, télémesure 3 · premier passage noté", t)
    }

    @Test fun nothing_measured_is_said_so() {
        val l = BilanReception.duRapport(RapportPassage.Rapport("1_$t0", "X", 1, t0, t0 + 300_000L))
        assertNull(l.signalMax); assertNull(l.entenduS); assertTrue(l.decodages.isEmpty())
        assertEquals("él. max 0° · signal non mesuré · durée 5 min 00 · aucun décodage · premier passage noté",
            BilanReception.texte(l, BilanReception.compare(l, emptyList())))
        assertEquals("", BilanReception.court(l, BilanReception.compare(l, emptyList())))
    }

    @Test fun compared_with_the_earlier_passes_of_the_same_satellite() {
        val h = listOf(ligne(0), ligne(1, ent = 280, s = 85.0, dec = 5), ligne(2, ent = 320, s = 75.0, dec = 3), ligne(3, n = 7530, s = 240.0, dec = 40))
        // Two earlier passes only: no habit yet.
        assertEquals(Verdict.PREMIER, BilanReception.compare(ligne(2), h).verdict)
        // Heard longer, stronger, more decodes.
        val mieux = BilanReception.compare(ligne(5, ent = 480, s = 120.0, dec = 9), h)
        assertEquals(Verdict.MIEUX, mieux.verdict); assertEquals(3, mieux.passages)
        assertEquals(listOf("durée entendue", "signal", "décodages"), mieux.mieux)
        assertEquals("mieux que d'habitude (durée entendue, signal, décodages ; 3 passages)", BilanReception.verdict(mieux))
        // Within the margins (a tenth of the pass, one S unit, one decode): as usual.
        assertEquals(Verdict.HABITUEL, BilanReception.compare(ligne(5, ent = 340, s = 90.0, dec = 5), h).verdict)
        // Hardly heard, nothing decoded.
        val moins = BilanReception.compare(ligne(5, ent = 60, s = 30.0, dec = 0), h)
        assertEquals(Verdict.MOINS, moins.verdict)
        assertEquals("S2 · entendu 1 min 00 · moins bien que d'habitude", BilanReception.court(ligne(5, ent = 60, s = 30.0, dec = 0), moins))
        // A later pass and the pass itself are not « before »; a dB reading is not compared with S-meter ones.
        val futur = h + ligne(9, ent = 600, s = 240.0, dec = 50) + ligne(5, ent = 600, s = 240.0, dec = 50)
        assertEquals(3, BilanReception.compare(ligne(5), futur).passages)
        val db = ligne(5).copy(signalMax = 60.0, unite = "dB")
        assertEquals(Verdict.HABITUEL, BilanReception.compare(db, h).verdict)
        // Signal not measured this time: judged on the rest.
        assertEquals(listOf("décodages"), BilanReception.compare(ligne(5, ent = null, s = null, dec = 9), h).mieux)
    }

    @Test fun the_history_is_bounded_and_keeps_one_line_a_pass() {
        var h = emptyList<Ligne>()
        for (k in 0 until 50) h = BilanReception.ajoute(h, ligne(k))
        assertEquals(BilanReception.PAR_SATELLITE, h.size)
        assertEquals(ligne(49).id, h.last().id); assertEquals(ligne(20).id, h.first().id)
        // Noted again (opened later, more decodes found): replaced, not doubled.
        h = BilanReception.ajoute(h, ligne(49, dec = 12))
        assertEquals(BilanReception.PAR_SATELLITE, h.size); assertEquals(12, h.last().nDecodages)
        // Another satellite has its own share; the whole stays under the cap.
        for (n in 1..20) for (k in 0 until 30) h = BilanReception.ajoute(h, ligne(k, n = n))
        assertEquals(BilanReception.EN_TOUT, h.size)
        assertTrue(h.zipWithNext().all { (a, b) -> a.debutMs <= b.debutMs })
    }

    @Test fun the_file_is_read_back_and_bad_lines_are_skipped() {
        val a = ligne(0); val b = ligne(1, ent = null, s = null, dec = 0).copy(satellite = "ISS \"ZARYA\"")
        val c = ligne(2).copy(signalMax = 17.5, unite = "dB", decodages = mapOf("SSTV" to 2, "FT8" to 31))
        val texte = BilanReception.ecritTout(listOf(a, b, c)) + "pas du json\n\n" + BilanReception.ecrit(a.copy(entenduS = 99)) + "\n"
        val l = BilanReception.litTout(texte)
        assertEquals(3, l.size)
        // The pass written twice: its last line.
        assertEquals(a.copy(entenduS = 99), l[0]); assertEquals(b, l[1]); assertEquals(c, l[2])
    }

    @Test fun the_line_is_told_in_english_too() {
        val l = ligne(2).copy(signalMax = 17.5, unite = "dB", decodages = mapOf("SSTV" to 2, "TLM" to 3))
        val c = BilanReception.Comparaison(BilanReception.Verdict.MIEUX, 5, mieux = listOf("signal", "décodages"))
        val en = BilanReception.texte(l, c, en = true)
        assertTrue(en, en.contains("dB above the noise") && en.contains("telemetry 3") && en.contains("better than usual (signal, decodes; 5 passes)"))
        assertTrue(Regex("[éèêàç]").find(en) == null)
        assertTrue(BilanReception.court(l, c, en = true).endsWith("better than usual"))
        // French unchanged by default.
        assertEquals(BilanReception.texte(l, c), BilanReception.texte(l, c, en = false))
    }
}

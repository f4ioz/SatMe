/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random

/** The speech found in the sound itself: syllables yes, steady noise and tones no. */
class ParoleSignalPcTest {
    private val rate = 24_000
    private fun plages(x: DoubleArray): List<LongRange> {
        val m = ParoleSignalPc.Mesure(rate); val p = ShortArray(x.size) { (x[it].coerceIn(-1.0, 1.0) * 32767).toInt().toShort() }
        var i = 0; while (i < p.size) { val n = minOf(4096, p.size - i); m.ajoute(p.copyOfRange(i, i + n), n); i += n }
        return m.plages()
    }
    private fun couvert(l: List<LongRange>, de: Long, a: Long): Double = l.sumOf { maxOf(0L, minOf(it.last, a) - maxOf(it.first, de)) }.toDouble() / (a - de)

    /** 60 s: a voice 10-20 s and 35-45 s (syllables at 4 Hz in the band), a tone 22-30 s, a sweep 48-58 s. */
    private fun signal(bruit: Double, voixBruit: Double, voix: Double): DoubleArray {
        val r = Random(7); val x = DoubleArray(60 * rate); var lp = 0.0; var ph = 0.0
        for (i in x.indices) {
            val t = i.toDouble() / rate
            val parle = (t in 10.0..20.0) || (t in 35.0..45.0)
            lp += 0.4 * (r.nextGaussian() - lp) // a coloured noise inside the band
            val syl = Math.max(0.0, Math.sin(2 * Math.PI * 4.1 * t) * Math.sin(2 * Math.PI * 0.7 * t + 1)) // syllables with pauses
            val f0 = 140.0 + 20 * Math.sin(2 * Math.PI * 0.5 * t)
            val v = voix * syl * (Math.sin(2 * Math.PI * f0 * t) + 0.6 * Math.sin(2 * Math.PI * 2 * f0 * t * 3.1) + 0.5 * Math.sin(2 * Math.PI * 1800 * t))
            x[i] = (if (parle) voixBruit else bruit) * lp + (if (parle) v else 0.0)
            if (t in 22.0..30.0) x[i] += 0.25 * Math.sin(2 * Math.PI * 1500 * t)
            ph += 2 * Math.PI * (1200 + 1100 * ((t - 48) % 2.0) / 2.0) / rate
            if (t in 48.0..58.0) x[i] += 0.25 * Math.sin(ph)
        }
        return x
    }

    @Test fun une_voix_sur_un_fond_calme_est_trouvee_pas_les_tons() {
        val l = plages(signal(0.003, 0.003, 0.3))
        assertTrue("voix 1 ${couvert(l, 10_000, 20_000)}", couvert(l, 10_000, 20_000) > 0.6)
        assertTrue("voix 2 ${couvert(l, 35_000, 45_000)}", couvert(l, 35_000, 45_000) > 0.6)
        assertTrue("ton ${couvert(l, 22_500, 29_500)}", couvert(l, 22_500, 29_500) < 0.05)
        assertTrue("balayage ${couvert(l, 48_500, 57_500)}", couvert(l, 48_500, 57_500) < 0.05)
        assertTrue("silence ${couvert(l, 1_000, 8_000)}", couvert(l, 1_000, 8_000) < 0.02)
    }

    @Test fun une_voix_sous_un_bruit_de_squelch_ouvert_est_trouvee_pas_le_bruit() {
        // The open squelch: a loud steady noise; under a voice the receiver quiets it (the voice is below the plateau).
        val l = plages(signal(0.12, 0.02, 0.08))
        assertTrue("voix 1 ${couvert(l, 10_000, 20_000)}", couvert(l, 10_000, 20_000) > 0.6)
        assertTrue("voix 2 ${couvert(l, 35_000, 45_000)}", couvert(l, 35_000, 45_000) > 0.6)
        assertTrue("bruit ${couvert(l, 1_000, 8_000)}", couvert(l, 1_000, 8_000) < 0.02)
        assertTrue("ton ${couvert(l, 22_500, 29_500)}", couvert(l, 22_500, 29_500) < 0.05)
        assertTrue("balayage ${couvert(l, 48_500, 57_500)}", couvert(l, 48_500, 57_500) < 0.05)
    }

    @Test fun les_zones_numeriques_sont_retirees() {
        val r = ParoleSignalPc.sans(listOf(0L..10_000L), listOf(2_000L..4_000L))
        assertEquals(listOf(0L..2_000L, 4_000L..10_000L), r)
    }

    /** The real ISS pass of 27/11 (when this machine has it): the detector, without the subtitles, against the 83 lines. */
    @Test fun sur_le_vrai_passage_iss_contre_les_sous_titres() {
        val dossier = System.getenv("SATME_REEL")
        assumeTrue("SATME_REEL (dossier .satme) absent", dossier != null)
        val wav = File(dossier, "enregistrements/SatMe_ISS_20261127_142300Z.wav")
        val st = File(dossier, "journal/soustitres/25544_1795789380653.json")
        assumeTrue(wav.isFile && st.isFile)
        val m = ParoleSignalPc.Mesure(24_000)
        JournalPc.decodeur.decode(wav) { pcm, n, _ -> m.ajoute(pcm, n); true }
        val rep = org.json.JSONObject(st.readText()).getJSONArray("repliques").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        val origine = 1795789380004L
        val verite = MusiqueFilmPc.zonesParole(rep.map { (it.getLong("de") - origine)..(it.getLong("a") - origine) }, emptyList(), emptyList())
        val det = MusiqueFilmPc.zonesParole(m.plages(), emptyList(), emptyList())
        val n = m.niveaux.size; var tp = 0; var fp = 0; var fn = 0
        for (k in 0 until n) { val t = k * 20L + 10; val a = det.any { t in it }; val b = verite.any { t in it }
            if (a && b) tp++ else if (a) fp++ else if (b) fn++ }
        val p = tp.toDouble() / (tp + fp); val r = tp.toDouble() / (tp + fn)
        println("PAROLE-REEL precision=%.3f rappel=%.3f zones=%d (verite %d) detecte=%.1f %%".format(p, r, det.size, verite.size, 100.0 * (tp + fp) / n))
        assertTrue("précision $p", p > 0.85); assertTrue("rappel $r", r > 0.95)
    }
}

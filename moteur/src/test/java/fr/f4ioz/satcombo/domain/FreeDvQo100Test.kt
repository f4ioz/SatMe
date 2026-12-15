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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * FreeDV named by its comb of carriers (never decoded): a synthetic 700D as
 * codec2 shapes it, set against VARA-like OFDM, the older 75 Hz modem without
 * pilot, a voice and PSK31, all through the analyser as on the air.
 */
class FreeDvQo100Test {

    private val rapport = StringBuilder()

    private fun essai(nom: String, ciel: Double, seed: Long, fabrique: (ScenesQo100, Double) -> Unit): SignalQo100? {
        val sc = ScenesQo100(40.0, seed)
        val fenetre = ciel - 3_000.0
        fabrique(sc, ciel - fenetre)
        val a = AnalyseurQo100(ScenesQo100.CADENCE, ScenesQo100.TAILLE)
        sc.analyse(a)
        val s = a.signaux(sc.finMs, fenetre).filter { abs(it.hz - ciel) <= 900 }.maxByOrNull { it.snrDb }
        val m = s?.mesures
        rapport.append("$nom → ${s?.classe} ${s?.confiance} « ${s?.details} » ${s?.largeurHz} Hz peigne=${m?.peigneHz?.let { "%.1f".format(it) }} force=${m?.peigneForce?.let { "%.2f".format(it) }} centre=${m?.centreDb?.let { "%.1f".format(it) }} env=${m?.enveloppeDb?.let { "%.1f".format(it) }} pres=${m?.presence?.let { "%.2f".format(it) }} plat=${m?.platitude?.let { "%.2f".format(it) }}\n")
        runCatching { java.io.File("build/qo100-freedv.txt").appendText(rapport.toString().lines().filter { it.isNotBlank() }.last() + "\n") }
        return s
    }

    @Test fun `freedv 700d reconnu`() {
        for ((k, snr) in listOf(12.0, 18.0).withIndex()) {
            val s = essai("700D $snr dB", 10_489_626_000.0, 70L + k) { sc, f -> sc.freedv700d(f, snr) }
            assertEquals(rapport.toString(), ClasseQo100.FREEDV, s?.classe)
            assertTrue(rapport.toString(), s!!.details.startsWith("FreeDV 700D"))
            val v = TypeEmissionQo100.classe(TypeEmissionQo100.Detecte(s.hz, s.largeurHz, null, s.classe, s.confiance, s.details))
            assertEquals("FreeDV 700D", v.nom); assertEquals("🗣", v.type.picto)
        }
    }

    @Test fun `freedv 700e et 1600 reconnus`() {
        val e = essai("700E", 10_489_626_000.0, 75L) { sc, f -> sc.freedv700e(f, 15.0) }
        assertEquals(rapport.toString(), "700E", e?.details?.let { FreeDv.modeDe(it) })
        // FDMDV: 16 carriers 75 Hz apart, 50 baud, the pilot in the middle.
        val f1600 = essai("1600 (pilote)", 10_489_626_000.0, 76L) { sc, f -> sc.ofdm(f, 15.0, piloteDb = 6.0) }
        assertEquals(rapport.toString(), "1600", f1600?.details?.let { FreeDv.modeDe(it) })
    }

    @Test fun `ni vara, ni l_ancien modem sans pilote, ni la blu, ni le psk ne sont du freedv`() {
        val vara2300 = essai("VARA 2300", 10_489_626_000.0, 81L) { sc, f -> sc.ofdm(f, 16.0, porteuses = 49, espacement = 46.875, baud = 37.5) }
        assertNotEquals(rapport.toString(), ClasseQo100.FREEDV, vara2300?.classe)
        val vara500 = essai("VARA 500", 10_489_626_000.0, 82L) { sc, f -> sc.ofdm(f, 14.0, porteuses = 11, espacement = 46.875, baud = 37.5) }
        assertNotEquals(rapport.toString(), ClasseQo100.FREEDV, vara500?.classe)
        val ancien = essai("OFDM 16 × 75 Hz", 10_489_640_000.0, 83L) { sc, f -> sc.ofdm(f, 14.0) }
        assertNotEquals(rapport.toString(), ClasseQo100.FREEDV, ancien?.classe)
        val blu = essai("BLU", 10_489_701_300.0, 84L) { sc, f -> sc.blu(f - 1_300, 16.0) }
        assertNotEquals(rapport.toString(), ClasseQo100.FREEDV, blu?.classe)
        val psk = essai("PSK31", 10_489_570_000.0, 85L) { sc, f -> sc.bpsk(f, 12.0) }
        assertEquals(rapport.toString(), ClasseQo100.PSK31, psk?.classe)
    }
}

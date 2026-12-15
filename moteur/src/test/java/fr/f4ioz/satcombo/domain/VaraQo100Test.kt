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
 * VARA named from its signature (never decoded): OFDM of 37.5 Hz between carriers, in long bursts. Synthetic
 * VARA-like signals (28 and 52 carriers) against FreeDV, codec2's data modes (62.5 Hz), a voice and PSK31.
 */
class VaraQo100Test {

    private val rapport = StringBuilder()

    private fun essai(nom: String, ciel: Double, seed: Long, duree: Double = 70.0, fabrique: (ScenesQo100, Double) -> Unit): SignalQo100? {
        val sc = ScenesQo100(duree, seed)
        val fenetre = ciel - 3_000.0
        fabrique(sc, ciel - fenetre)
        val a = AnalyseurQo100(ScenesQo100.CADENCE, ScenesQo100.TAILLE)
        sc.analyse(a)
        val s = a.signaux(sc.finMs, fenetre).filter { abs(it.hz - ciel) <= 1_200 }.maxByOrNull { it.snrDb }
        val m = s?.mesures
        val l = "$nom → ${s?.classe} ${s?.confiance} « ${s?.details} » ${s?.largeurHz} Hz vara=${m?.varaForce?.let { "%.2f".format(it) }} peigne=${m?.peigneHz?.let { "%.1f".format(it) }}/${m?.peigneForce?.let { "%.2f".format(it) }} env=${m?.enveloppeDb?.let { "%.1f".format(it) }} pres=${m?.presence?.let { "%.2f".format(it) }} plat=${m?.platitude?.let { "%.2f".format(it) }} emis=${m?.emissions} dur=${m?.dureeEmissionS}"
        rapport.append(l).append('\n')
        runCatching { java.io.File("build/qo100-vara.txt").appendText(l + "\n") }
        return s
    }

    private fun vara(nom: String, seed: Long, snr: Double, porteuses: Int) =
        essai(nom, 10_489_626_000.0, seed) { sc, f -> sc.ofdm(f, snr, porteuses = porteuses, espacement = 37.5, baud = 37.5, salveS = 23.0, silenceS = 7.0) }

    @Test fun `vara de 28 et 52 porteuses reconnu`() {
        for ((k, snr) in listOf(10.0, 16.0).withIndex()) {
            val a = vara("VARA 28 $snr", 10L + k, snr, 28)
            assertEquals(rapport.toString(), ClasseQo100.VARA, a?.classe)
            val b = vara("VARA 52 $snr", 20L + k, snr, 52)
            assertEquals(rapport.toString(), ClasseQo100.VARA, b?.classe)
            val v = TypeEmissionQo100.classe(TypeEmissionQo100.Detecte(a!!.hz, a.largeurHz, null, a.classe, a.confiance, a.details))
            assertEquals(TypeEmission.VARA, v.type); assertEquals("VARA (Winlink) ?", v.nom)
            assertTrue(v.confiance in 0.3..0.8)
        }
    }

    @Test fun `ni freedv ni les modes de donnees codec2 ne sont du vara`() {
        for ((k, snr) in listOf(10.0, 16.0).withIndex()) {
            essai("700D $snr", 10_489_626_000.0, 30L + k) { sc, f -> sc.freedv700d(f, snr) }.let { assertEquals(rapport.toString(), ClasseQo100.FREEDV, it?.classe) }
            essai("700E $snr", 10_489_626_000.0, 40L + k) { sc, f -> sc.freedv700e(f, snr) }.let { assertEquals(rapport.toString(), ClasseQo100.FREEDV, it?.classe) }
            essai("datac1 $snr", 10_489_626_000.0, 50L + k) { sc, f -> sc.ofdm(f, snr, porteuses = 27, espacement = 62.5, baud = 62.5, salveS = 23.0, silenceS = 7.0) }
                .let { assertNotEquals(rapport.toString(), ClasseQo100.VARA, it?.classe) }
            essai("1600 $snr", 10_489_626_000.0, 60L + k) { sc, f -> sc.ofdm(f, snr, piloteDb = 6.0) }.let { assertNotEquals(rapport.toString(), ClasseQo100.VARA, it?.classe) }
            essai("48.8 $snr", 10_489_626_000.0, 70L + k) { sc, f -> sc.ofdm(f, snr, porteuses = 20, espacement = 48.8, baud = 48.8) }
                .let { assertNotEquals(rapport.toString(), ClasseQo100.VARA, it?.classe) }
            essai("PSK $snr", 10_489_626_000.0, 80L + k) { sc, f -> sc.bpsk(f, snr) }.let { assertEquals(rapport.toString(), ClasseQo100.PSK31, it?.classe) }
        }
    }

    @Test fun `l etiquette vara garde sa place dans le classeur`() {
        val v = TypeEmissionQo100.classe(TypeEmissionQo100.Detecte(10_489_626_000L, 1_050, null, ClasseQo100.VARA, 0.55, "VARA"))
        assertEquals(TypeEmission.VARA, v.type); assertEquals(TypeEmissionQo100.Source.ANALYSE, v.source)
        assertEquals("vara", TraficQo100.accord("vara", 10_489_626_000L).let { "vara" })
    }
}

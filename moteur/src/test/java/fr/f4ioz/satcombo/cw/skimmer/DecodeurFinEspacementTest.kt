/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.junit.Assert.assertTrue
import org.junit.Test

/** The fine decoder learns a sender's letter and word spacing: letters spaced wide are not cut into one-letter words. */
class DecodeurFinEspacementTest {
    private fun lit(espacement: Double, wpm: Double = 18.0): String {
        val texte = "CQ CQ DE K2MO K2MO K ES4RM DE DL1ABC UR 5NN 5NN K CQ CQ DE K2MO K2MO K ES4RM DE DL1ABC UR 5NN K"
        val fs = (1000 / CanalCw.TRAME_MS).toInt()
        val el = SyntheseCw(wpm, espacement = espacement, graine = 5).elements(texte)
        val env = SyntheseCw.enveloppe(el, fs, silenceAvantMs = 1500.0, silenceApresMs = 2500.0)
        val alea = java.util.Random(11)
        val sortie = StringBuilder()
        val d = DecodeurFin({ c, _ -> sortie.append(c) }, 1200.0 / wpm / CanalCw.TRAME_MS)
        for (e in env) {
            // Power: a carrier of amplitude 12 over unit-mean exponential noise (about 21 dB).
            val re = 12.0 * e + alea.nextGaussian() * 0.7; val im = alea.nextGaussian() * 0.7
            d.trame((re * re + im * im).toFloat())
        }
        d.purge()
        return sortie.toString().trim()
    }

    @Test fun lettresEcarteesNeSontPasCoupeesEnMots() {
        // The first words are read while the spacing is still being learnt; once it is, the text must come out whole.
        for (e in listOf(1.0, 1.5, 1.9)) {
            val s = lit(e)
            println("espacement $e : $s")
            val n = Regex("ES4RM DE DL1ABC UR 5NN").findAll(s).count()
            assertTrue("espacement $e : la fin du texte est coupée en lettres ($n sur 2 phrases entières) : $s", n >= 2)
        }
    }
}

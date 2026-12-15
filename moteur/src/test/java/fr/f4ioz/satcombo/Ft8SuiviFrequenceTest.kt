/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.domain.Ft8Signal
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FT8 when the receiver is retuned in steps: the frequency of every signal of the slot jumps by plus or minus a few hertz
 * every second (a tone is 6.25 Hz). The second reading that follows the frequency block by block must never read less than
 * the straight one, and noise must give nothing more with it.
 */
class Ft8SuiviFrequenceTest {
    private val mode = Ft8Signal.FT8
    private val normale = Ft8Decodeur.Profondeur.NORMALE
    private val legere = Ft8Decodeur.Profondeur.LEGERE

    private val appeles = listOf("F4IOZ", "G0ABC", "DL1XYZ", "EA4AB", "ON4KST", "PA3GAN")
    private fun bande(graine: Long, snr: Double) = Ft8Banc.Scenario("suivi",
        appeles.mapIndexed { i, c -> Ft8Banc.station("CQ", c, "JN18", 500.0 + i * 300.0, snr + (i % 3), dt = (i % 3) * 0.15) },
        graine = graine, mode = mode)

    /** The slot's audio with a square wave of plus or minus [pasHz], changing sign every second. */
    private fun carre(s: Ft8Banc.Scenario, pasHz: Double): FloatArray {
        var a = Ft8Banc.audio(s)
        for (k in 1..14) a = Ft8Banc.saut(a, mode.cadenceHz, if (k % 2 == 1) pasHz else -pasHz, k.toDouble())
        return a
    }

    private fun lus(a: FloatArray, p: Ft8Decodeur.Profondeur) =
        Ft8Decodeur.decode(a, mode.cadenceHz, mode, profondeur = p).map { it.message.brut }.toSet()

    @Test fun le_suivi_ne_lit_jamais_moins_que_la_lecture_droite() {
        for ((pas, snr) in listOf(3.0 to -6.0, 4.5 to -12.0, 6.0 to -12.0)) {
            var suivi = 0; var droit = 0; var total = 0
            for (g in 1L..4L) {
                val s = bande(40 + g, snr)
                val a = carre(s, pas)
                total += s.attendus.size
                suivi += lus(a, normale).count { it in s.attendus }
                droit += lus(a, legere).count { it in s.attendus }
            }
            println("FT8 carre ${pas} Hz, ${snr} dB : suivi $suivi, lecture droite $droit sur $total")
            assertTrue("pas $pas : suivi $suivi, droit $droit", suivi >= droit)
        }
    }

    @Test fun le_bruit_seul_ne_donne_rien_avec_le_suivi() {
        for (g in 1..24) {
            val s = Ft8Banc.Scenario("bruit", emptyList(), graine = 3000L + g, mode = mode,
                porteuses = if (g % 4 == 0) listOf(1310.0) else emptyList())
            for (p in listOf(normale, Ft8Decodeur.Profondeur.PROFONDE)) {
                val r = lus(Ft8Banc.audio(s), p)
                assertTrue("graine $g, $p : $r", r.isEmpty())
            }
        }
    }
}

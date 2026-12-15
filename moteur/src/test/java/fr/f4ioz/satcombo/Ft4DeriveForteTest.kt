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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** FT4 slid by −6 Hz/s, more than the ±2 Hz/s a candidate's own search used to reach. */
class Ft4DeriveForteTest {
    private val mode = Ft8Signal.FT4
    private val normale = Ft8Decodeur.Profondeur.NORMALE
    private val legere = Ft8Decodeur.Profondeur.LEGERE

    private val appeles = listOf("F4IOZ", "G0ABC", "DL1XYZ", "EA4AB", "ON4KST", "PA3GAN")
    private fun bande(graine: Long, snr: Double, pente: Double = 0.0) = Ft8Banc.Scenario("suivi",
        appeles.mapIndexed { i, c -> Ft8Banc.station("CQ", c, "JN18", 500.0 + i * 400.0, snr + (i % 3), dt = (i % 3) * 0.15) },
        penteCommuneHzS = pente, graine = graine, mode = mode)

    /** The slot's audio with a sawtooth of ±[amplitudeHz]: a slide of −2·a Hz/s, put back by a step of 2·a every second. */
    private fun dentsDeScie(s: Ft8Banc.Scenario, amplitudeHz: Double): FloatArray {
        var a = Ft8Banc.audio(s)
        for (k in 1..6) a = Ft8Banc.saut(a, mode.cadenceHz, 2 * amplitudeHz, k.toDouble())
        return a
    }

    private fun lus(a: FloatArray, p: Ft8Decodeur.Profondeur, cherche: Boolean = true) =
        Ft8Decodeur.decode(a, mode.cadenceHz, mode, profondeur = p, chercheDerive = cherche).map { it.message.brut }.toSet()

    @Test fun une_derive_de_moins_6_hz_par_seconde_est_lue() {
        var lus = 0; var droit = 0; var total = 0
        for (g in 1L..4L) {
            val s = bande(60 + g, -6.0, pente = -6.0)
            val a = Ft8Banc.audio(s)
            total += s.attendus.size
            // the slot's common drift search is left out: it is each candidate's own search that is tested
            lus += lus(a, normale, cherche = false).count { it in s.attendus }
            droit += lus(a, legere, cherche = false).count { it in s.attendus }
        }
        println("derive -6 Hz/s : $lus, lecture droite $droit sur $total")
        assertTrue("lus $lus sur $total", lus >= total * 2 / 3)
        assertTrue(droit < lus)
    }
}

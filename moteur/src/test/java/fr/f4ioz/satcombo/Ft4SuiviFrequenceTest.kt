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

/**
 * FT4 through a satellite when the receiver does not hold still: the frequency of every signal of the slot walks in a
 * sawtooth (a retune in steps). The frequency is followed block by block when the straight reading fails; noise gives nothing more.
 */
class Ft4SuiviFrequenceTest {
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

    @Test fun une_dent_de_scie_de_frequence_est_suivie() {
        var suivi = 0; var droit = 0; var total = 0
        for (g in 1L..4L) {
            val s = bande(40 + g, 0.0, pente = -28.0)
            val a = dentsDeScie(s, 14.0)
            val attendus = s.attendus
            total += attendus.size
            suivi += lus(a, normale).count { it in attendus }
            droit += lus(a, legere).count { it in attendus }
        }
        println("dents de scie : suivi $suivi, lecture droite $droit sur $total")
        // ±14 Hz around the middle, steps of 28 Hz a second: more than the straight reading bears, still under a tone's reach.
        assertTrue("suivi $suivi sur $total", suivi >= total / 2)
        assertTrue("la lecture droite en lit moins : $droit contre $suivi", suivi >= droit + 3)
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

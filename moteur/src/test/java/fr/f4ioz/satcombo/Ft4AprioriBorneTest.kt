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

/** A guessed (a priori) message is believed only where a satellite copy can be. */
class Ft4AprioriBorneTest {
    private val mode = Ft8Signal.FT4

    @Test fun un_message_devine_hors_de_portee_dun_satellite_est_refuse() {
        val ap = Ft8Decodeur.Apriori("F4IOZ", "EA4AB", rapportsEchanges = true)
        val message = Ft8Banc.message("F4IOZ", "EA4AB", "-12")
        fun lecture(dt: Double, snr: Double): List<Ft8Decodeur.Decode> {
            val st = Ft8Banc.Station(message, Ft8Banc.texte(message), 1300.0, snr, dt)
            val s = Ft8Banc.Scenario("ap", listOf(st), graine = 92, mode = mode)
            return Ft8Decodeur.decode(Ft8Banc.audio(s), mode.cadenceHz, mode, profondeur = Ft8Decodeur.Profondeur.PROFONDE, apriori = ap)
        }
        // A weak reply where it should be: read, and marked as a guess if it needed the guess.
        val normal = lecture(0.1, -15.5)
        println("AP a l'heure : " + normal.map { it.message.brut + " ap=" + it.ap })
        assertTrue(normal.any { it.message.brut == "F4IOZ EA4AB -12" && it.ap })
        // The same, 1.9 s into the slot (0.5 + 1.4): no satellite copy sits there. Not believed, whatever the guess says.
        val tard = lecture(1.4, -15.5)
        println("AP en retard : " + tard.map { it.message.brut + " ap=" + it.ap + " t=" + it.instantS })
        assertTrue(tard.none { it.ap })
        assertEquals(1.5, Ft8Decodeur.AP_INSTANT_MAX_S, 0.0)
    }
}

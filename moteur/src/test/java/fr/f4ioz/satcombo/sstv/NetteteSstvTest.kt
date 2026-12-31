/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.sstv.NetteteSstvMesure.Companion.bruite
import fr.f4ioz.satcombo.sstv.NetteteSstvMesure.Companion.decode
import fr.f4ioz.satcombo.sstv.NetteteSstvMesure.Companion.mesure
import fr.f4ioz.satcombo.sstv.NetteteSstvMesure.Companion.mire
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * How sharp a decoded picture is, on a test card ([NetteteSstvMesure]): the
 * width of a black→white edge, 10 % to 90 % (a perfect step reads 0.8 px),
 * and where it sits. Bounds a little above what the decoder gives
 * (27/12/2026), so a filter or an averaging that smears the picture fails
 * here instead of on the air.
 */
class NetteteSstvTest {

    private fun mesureMode(nom: String, fs: Int, snr: Double = Double.POSITIVE_INFINITY): NetteteSstvMesure.Mesure {
        val m = SstvMode.byName(nom)!!
        val r = decode(bruite(SstvTestSignal.encode(m, mire(m), fs), fs, snr), fs)
        assertNotNull("$nom à $fs Hz : pas d'image", r)
        return mesure(m, r!!.first, r.second, r.third)
    }

    private fun verifie(nom: String, fs: Int, frontMax: Double) {
        val z = mesureMode(nom, fs)
        assertTrue("$nom à $fs Hz : front de ${z.front} px (≤ $frontMax)", z.front <= frontMax)
        // The three channels sit on the true edge, together: no colour fringe, no shift.
        for (d in doubleArrayOf(z.decalR, z.decalG, z.decalB)) assertTrue("$nom à $fs Hz : décalage $d px", abs(d) <= 0.35)
    }

    @Test fun martin_m1_net() { verifie("Martin M1", 11_025, 1.9); verifie("Martin M1", 48_000, 1.9) }

    @Test fun scottie_s1_net() = verifie("Scottie S1", 11_025, 1.9)

    @Test fun robot_36_net() = verifie("Robot 36", 11_025, 2.6)

    @Test fun pd_120_net() = verifie("PD 120", 11_025, 3.4)

    /**
     * A noisy signal (10 dB, about 95 Hz of spread in the pulses: QO-100
     * over SSB on 27/12/2026): averaged over 2.8 pixels, a Martin M1 edge
     * read 2.6 px; at most 2 pixels now. The grain stays bounded: the
     * smoothing still works against the noise.
     */
    @Test fun martin_m1_bruite_reste_net() {
        val z = mesureMode("Martin M1", 11_025, 10.0)
        assertTrue("front ${z.front} px", z.front <= 2.5)
        assertTrue("grain ${z.grain}", z.grain <= 5.0)
    }

    /** The fast modes keep most of their smoothing (0.9 ms, about 5 pixels): grain bounded at 10 dB. */
    @Test fun pd_120_bruite_garde_son_lissage() {
        val z = mesureMode("PD 120", 11_025, 10.0)
        assertTrue("grain ${z.grain}", z.grain <= 8.0)
        assertTrue("front ${z.front} px", z.front <= 5.5)
    }
}

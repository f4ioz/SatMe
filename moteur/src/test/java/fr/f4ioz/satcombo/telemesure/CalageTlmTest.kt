/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.telemesure

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

/** The telemetry automatic tuning against simulated receivers: constant offset, drift, noise, signal loss. */
class CalageTlmTest {
    /** A receiver whose true offset is [vrai] Hz minus what the tuning added; one frame a second. */
    private class Banc(val k: CalageTlm, var vrai: Double, val bruit: Double = 0.0, val graine: Long = 1) {
        val r = Random(graine)
        var ajout = 0
        var t = 0L
        fun seconde(frame: Boolean = true, signal: Boolean = true) {
            t += 1000
            if (frame) k.mesure(vrai - ajout + r.nextGaussian() * bruit, t)
            val d = k.pas(t, signal)
            ajout += d
        }
    }

    @Test fun `un ecart constant est ramene sous la zone morte, sans depasser`() {
        val b = Banc(CalageTlm(plafondHz = 3000), vrai = 900.0)
        repeat(120) { b.seconde() }
        assertTrue("reste " + (900 - b.ajout), abs(900 - b.ajout) <= 40)
        assertTrue(b.ajout in 800..960)
    }

    @Test fun `le pas est borne et lent`() {
        val k = CalageTlm(plafondHz = 3000)
        repeat(9) { k.mesure(2000.0, it * 1000L) }
        assertEquals(60, k.pas(9000, true))
        // Right after a move nothing moves again until new valid frames came.
        assertEquals(0, k.pas(10_000, true))
    }

    @Test fun `le plafond arrete la correction`() {
        val b = Banc(CalageTlm(plafondHz = 600), vrai = 5000.0)
        repeat(300) { b.seconde() }
        assertEquals(600, b.ajout)
        assertEquals(CalageTlm.Etat.PLAFOND, b.k.etat)
    }

    @Test fun `une derive lente est suivie`() {
        val b = Banc(CalageTlm(plafondHz = 3000), vrai = 0.0)
        repeat(400) { s -> b.vrai = s * 2.0; b.seconde() }
        assertTrue("ecart final " + (b.vrai - b.ajout), abs(b.vrai - b.ajout) < 250)
        assertTrue(b.ajout > 400)
    }

    @Test fun `le bruit ne fait pas courir apres rien`() {
        // No offset, noisy measures with outliers: the tuning stays within a few steps of zero.
        val b = Banc(CalageTlm(plafondHz = 3000), vrai = 0.0, bruit = 60.0, graine = 7)
        repeat(600) { b.seconde() }
        assertTrue("ajout " + b.ajout, abs(b.ajout) <= 120)
    }

    @Test fun `un ecart avec du bruit converge`() {
        val b = Banc(CalageTlm(plafondHz = 3000), vrai = -700.0, bruit = 80.0, graine = 3)
        repeat(240) { b.seconde() }
        assertTrue(abs(-700 - b.ajout) < 150)
    }

    @Test fun `jamais pendant un silence ou une perte de signal`() {
        val b = Banc(CalageTlm(plafondHz = 3000), vrai = 800.0)
        repeat(60) { b.seconde() }
        val avant = b.ajout
        // Frames stop: nothing is added, the window is dropped.
        repeat(100) { b.seconde(frame = false) }
        assertEquals(avant, b.ajout)
        assertEquals(CalageTlm.Etat.SILENCE, b.k.etat)
        // The signal is declared lost although old frames are fresh: held.
        b.k.mesure(5000.0, b.t); b.k.mesure(5000.0, b.t); b.k.mesure(5000.0, b.t)
        assertEquals(0, b.k.pas(b.t + 1, false))
        // After the silence the first frames alone do not move it: at least three valid ones.
        b.t += 1000; b.k.mesure(b.vrai - b.ajout, b.t)
        assertEquals(0, b.k.pas(b.t, true))
    }

    @Test fun `la remise a zero rend ce qui a ete ajoute`() {
        val b = Banc(CalageTlm(plafondHz = 3000), vrai = 500.0)
        repeat(60) { b.seconde() }
        val c = b.k.cumulHz
        assertTrue(c > 0)
        assertEquals(c, b.k.remet())
        assertEquals(0, b.k.cumulHz)
        assertEquals(CalageTlm.Etat.ATTENTE, b.k.etat)
    }

    @Test fun `un petit ecart est laisse tranquille`() {
        val b = Banc(CalageTlm(plafondHz = 3000), vrai = 30.0)
        repeat(100) { b.seconde() }
        assertEquals(0, b.ajout)
    }

    @Test fun `les plafonds par mode`() {
        assertEquals(3000, CalageTlm.plafondPour("paquets"))
        assertTrue(CalageTlm.plafondPour("genesis") < CalageTlm.plafondPour("paquets"))
    }
}

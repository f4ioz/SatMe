/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The note's follower ([SuiviNoteCw]): drift, silences, a neighbour, a fade, a Doppler step. */
class SuiviNoteCwTest {
    private val fs = 6000

    /** A keyed note ([hz] (t) Hz), long silences between overs, and maybe a steady-keyed neighbour; unit noise in 2500 Hz at [snr] dB. */
    private fun scene(hz: (Double) -> Double, dureeS: Double, snr: Double = 10.0, voisinHz: Double? = null, voisinDb: Double = 0.0,
                      gain: (Double) -> Double = { 1.0 }, graine: Long = 7): FloatArray {
        val s = SyntheseCw(22.0, graine = graine)
        val el = ArrayList<Pair<Boolean, Double>>()
        var t = 0.0
        while (t < dureeS * 1000) { val e = s.elements("CQ CQ DE F4IOZ F4IOZ K") + listOf(false to 3000.0); el += e; t += e.sumOf { it.second } }
        val env = SyntheseCw.enveloppe(el, fs, silenceAvantMs = 500.0, silenceApresMs = 0.0)
        val envV = voisinHz?.let { val s2 = SyntheseCw(28.0, graine = graine + 3); SyntheseCw.enveloppe(s2.elements(List(40) { "TEST DE DL1ABC" }.joinToString(" ")), fs, silenceAvantMs = 0.0, silenceApresMs = 0.0) }
        val n = (dureeS * fs).toInt()
        val sigma = sqrt(fs / (2.0 * 2500.0) / Math.pow(10.0, snr / 10.0))
        val a = java.util.Random(graine)
        val x = FloatArray(2 * n)
        var ph = 0.0; var ph2 = 0.0
        val gv = Math.pow(10.0, voisinDb / 20)
        for (i in 0 until n) {
            val tt = i.toDouble() / fs
            val e = (if (i < env.size) env[i] else 0f) * gain(tt)
            var re = e * cos(ph); var im = e * sin(ph)
            if (envV != null && i < envV.size) { re += gv * envV[i] * cos(ph2); im += gv * envV[i] * sin(ph2) }
            x[2 * i] = (re + sigma * a.nextGaussian()).toFloat(); x[2 * i + 1] = (im + sigma * a.nextGaussian()).toFloat()
            ph += 2 * PI * hz(tt) / fs; ph2 += 2 * PI * (voisinHz ?: 0.0) / fs
        }
        return x
    }

    /** The follower on [x] from [hz0]: the worst error (Hz) against [vrai] after the first [apresS] seconds, when it heard the note. */
    private fun ecartMax(x: FloatArray, hz0: Double, vrai: (Double) -> Double, apresS: Double = 1.0): Double {
        val c = CanaliseurCw(fs)
        val court = FloatArray(c.n); val plancher = FloatArray(c.n)
        val s = SuiviNoteCw(hz0, c.binHz)
        var blocs = 0; var pire = 0.0
        c.echantillons(x, x.size / 2) {
            blocs++
            for (k in 0 until c.n) {
                val p = Math.pow(10.0, c.spectreDb[k] / 10.0).toFloat()
                court[k] = if (blocs == 1) p else 0.6f * court[k] + 0.4f * p
                plancher[k] = when {
                    blocs <= 24 -> (plancher[k] * (blocs - 1) + court[k]) / blocs
                    court[k] < plancher[k] -> plancher[k] * 0.97f
                    court[k] < 4f * plancher[k] -> plancher[k] * 1.01f
                    else -> plancher[k] * 1.0005f
                }
            }
            if (blocs % 4 == 0 && blocs > 20) {
                val ms = (blocs * 1000.0 * c.n / 2 / fs).toLong()
                val vu = s.regarde(ms, court, plancher, 0.0)
                // While the key is down (what the decoders read); a silence's own error is not measured.
                if (vu && ms / 1000.0 > apresS) pire = maxOf(pire, abs(s.hz - vrai(ms / 1000.0)))
            }
        }
        return pire
    }

    @Test fun suit_une_derive_de_8_hz_par_seconde_a_travers_les_silences() {
        val f = { t: Double -> 600.0 + 8.0 * t }
        val e = ecartMax(scene(f, 30.0), 600.0, f)
        assertTrue("écart $e Hz", e < 25.0)
    }

    @Test fun ne_saute_pas_sur_un_voisin_aussi_fort_a_60_hz() {
        val f = { _: Double -> 700.0 }
        val e = ecartMax(scene(f, 30.0, voisinHz = 760.0), 700.0, f, apresS = 0.0)
        assertTrue("écart $e Hz", e < 12.0)
    }

    @Test fun reste_en_place_pendant_un_long_silence_sur_un_bruit_en_pente() {
        // Silence only: the note stays where it was given (the old follower crept to the loudest hiss).
        val x = scene({ 700.0 }, 20.0, gain = { 0.0 })
        val c = CanaliseurCw(fs)
        val court = FloatArray(c.n); val plancher = FloatArray(c.n)
        val s = SuiviNoteCw(700.0, c.binHz)
        var blocs = 0
        c.echantillons(x, x.size / 2) {
            blocs++
            for (k in 0 until c.n) {
                val p = Math.pow(10.0, c.spectreDb[k] / 10.0).toFloat()
                court[k] = if (blocs == 1) p else 0.6f * court[k] + 0.4f * p
                plancher[k] = if (blocs <= 24) (plancher[k] * (blocs - 1) + court[k]) / blocs else if (court[k] < plancher[k]) plancher[k] * 0.97f else if (court[k] < 4f * plancher[k]) plancher[k] * 1.01f else plancher[k] * 1.0005f
            }
            if (blocs % 4 == 0 && blocs > 20) s.regarde((blocs * 21.33).toLong(), court, plancher, 0.0)
        }
        assertEquals(700.0, s.hz, 0.001)
    }

    @Test fun reprend_apres_un_evanouissement_avec_derive() {
        // Gone 8 s (a deep fade) while drifting 4 Hz/s: found again.
        val f = { t: Double -> 650.0 + 4.0 * t }
        val e = ecartMax(scene(f, 30.0, gain = { t -> if (t in 8.0..16.0) 0.0 else 1.0 }), 650.0, f, apresS = 20.0)
        assertTrue("écart $e Hz", e < 15.0)
    }

    @Test fun retrouve_la_note_apres_un_pas_de_correction_doppler() {
        // The rig's Doppler correction moves the note 35 Hz at once: not followed at once (it could be a neighbour),
        // found again within seconds as the window widens.
        val f = { t: Double -> if (t < 10.0) 700.0 else 735.0 }
        val e = ecartMax(scene(f, 25.0), 700.0, f, apresS = 15.0)
        assertTrue("écart $e Hz", e < 10.0)
    }

    @Test fun le_decaleur_ramene_la_note_sur_zero() {
        val d = SuiviNoteCw.Decaleur(3000)
        val n = 64 * 47
        val x = FloatArray(2 * n) { i -> val k = i / 2; val p = 2 * PI * 9.0 * k / 3000; (if (i % 2 == 0) cos(p) else sin(p)).toFloat() }
        // In blocks, as the channel gives them: phase-continuous.
        var i = 0
        while (i < n) { val b = FloatArray(128); System.arraycopy(x, 2 * i, b, 0, 128); d.decale(b, 64, 9.0); System.arraycopy(b, 0, x, 2 * i, 128); i += 64 }
        for (k in 0 until n - 64 step 97) { assertEquals(1.0, x[2 * k].toDouble(), 1e-3); assertEquals(0.0, x[2 * k + 1].toDouble(), 1e-3) }
        assertEquals(-2.4375, SuiviNoteCw.Decaleur.reste(21.0, 23.4375), 1e-9)
    }
}

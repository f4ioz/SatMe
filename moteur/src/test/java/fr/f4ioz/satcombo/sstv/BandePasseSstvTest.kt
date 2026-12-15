/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** The 1000–2500 Hz band-pass ([BandePasseSstv]) on the sound, and the option that switches it. */
class BandePasseSstvTest {

    private val rate = 12_000

    private fun ton(hz: Double, n: Int = rate * 2) = ShortArray(n) { (10000 * sin(2 * PI * hz * it / rate)).toInt().toShort() }

    /** The rms of the middle of [x] (the filter's start and end left out), relative to a 10000-peak sine's. */
    private fun gain(x: ShortArray): Double {
        var s = 0.0; var n = 0
        for (i in rate / 2 until x.size - rate / 2) { s += x[i].toDouble() * x[i]; n++ }
        return sqrt(s / n) / (10000 / sqrt(2.0))
    }

    @Test fun les_tons_SSTV_passent_le_bruit_hors_bande_est_coupe() {
        // 1200 (sync) to 2300 (white): through (FM: only the tone counts, a dB or two of slope is nothing).
        for (hz in doubleArrayOf(1500.0, 1900.0)) {
            assertEquals("$hz Hz", 0.9, gain(BandePasseSstv.zeroPhase(ton(hz), rate)), 0.15)
        }
        // The sync (1200) and the white's edge: the edges, -3 dB a pass at the cut-off, at most.
        assertTrue("1200 Hz ${gain(BandePasseSstv.zeroPhase(ton(1200.0), rate))}", gain(BandePasseSstv.zeroPhase(ton(1200.0), rate)) > 0.55)
        assertTrue("2300 Hz ${gain(BandePasseSstv.zeroPhase(ton(2300.0), rate))}", gain(BandePasseSstv.zeroPhase(ton(2300.0), rate)) > 0.4)
        // Rumble and hiss far from the band: at least 40 dB down.
        for (hz in doubleArrayOf(100.0, 300.0, 4000.0, 5500.0)) {
            assertTrue("$hz Hz: ${gain(BandePasseSstv.zeroPhase(ton(hz), rate))}", gain(BandePasseSstv.zeroPhase(ton(hz), rate)) < 0.01)
        }
    }

    @Test fun sans_decalage_hors_ligne_et_decalage_constant_en_direct() {
        val x = ton(1700.0)
        val z = BandePasseSstv.zeroPhase(x, rate)
        // Zero phase: in step with the sound given.
        var maxi = 0
        for (i in rate until x.size - rate) maxi = maxOf(maxi, Math.abs(x[i] - z[i]))
        assertTrue("écart $maxi", maxi < 800)
        // The input is untouched.
        assertArrayEquals(ton(1700.0), x)
        // Live: the same signal, once through; two blocks in a row give what one block gives.
        val d = x.copyOf(); BandePasseSstv.Causal(rate).traite(d, d.size)
        val e = x.copyOf(); val c = BandePasseSstv.Causal(rate)
        val a1 = e.copyOfRange(0, 5000); val a2 = e.copyOfRange(5000, e.size)
        c.traite(a1, a1.size); c.traite(a2, a2.size)
        assertArrayEquals(d, a1 + a2)
        assertEquals(1.0, gain(d), 0.08)
    }

    @Test fun le_redecodage_garde_une_image_propre_et_suit_l_option() {
        val r36 = SstvMode.byName("Robot 36")!!
        val img = IntArray(320 * 240) { i -> val v = (i % 320) * 255 / 319; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val pcm = SstvEncoder.encode(r36, img, rate)
        val av = RedecodageSstv.decode(pcm, rate, r36, RedecodageSstv.Options(bande = false))!!
        val ap = RedecodageSstv.decode(pcm, rate, r36, RedecodageSstv.Options(bande = true))!!
        assertEquals(240, ap.lignes)
        var s = 0L
        for (i in img.indices) s += Math.abs(((img[i] shr 8) and 255) - ((ap.pixels[i] shr 8) and 255))
        assertTrue("écart ${s / img.size.toDouble()}", s / img.size.toDouble() < 8.0)
        assertNotEquals(av.pixels.toList(), ap.pixels.toList())
        // The default follows the setting (SSTV › Réglages).
        val avant = RedecodageSstv.bandeParDefaut
        try {
            val o = OptionsSstv(fr.f4ioz.satcombo.plateforme.StockageMemoire())
            assertTrue(o.bandeSon)
            o.bandeSon = false
            assertEquals(false, RedecodageSstv.bandeParDefaut); assertEquals(false, RedecodageSstv.Options().bande)
            o.bandeSon = true
            assertEquals(true, RedecodageSstv.Options().bande)
        } finally { RedecodageSstv.bandeParDefaut = avant }
    }

    @Test fun le_direct_decode_aussi_avec_le_filtre() {
        val r36 = SstvMode.byName("Robot 36")!!
        val img = IntArray(320 * 240) { i -> val y = i / 320; val v = if ((y / 20) % 2 == 0) 40 else 220; (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        val pcm = SstvEncoder.encode(r36, img, rate)
        for (bande in listOf(false, true)) {
            val avant = RedecodageSstv.bandeParDefaut
            RedecodageSstv.bandeParDefaut = bande
            try {
                var lignes = 0; var px: IntArray? = null
                val d = SstvDecoder(rate, object : SstvDecoder.Listener {
                    override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) { if (linesDone > lignes) { lignes = linesDone; px = pixels.copyOf() } }
                })
                var i = 0
                while (i < pcm.size) { val k = minOf(1024, pcm.size - i); val b = pcm.copyOfRange(i, i + k); d.feed(b, k); i += k }
                d.finish()
                assertTrue("bande=$bande: $lignes lignes", lignes >= 235)
                var s = 0L
                for (j in img.indices) s += Math.abs(((img[j] shr 8) and 255) - ((px!![j] shr 8) and 255))
                assertTrue("bande=$bande écart ${s / img.size.toDouble()}", s / img.size.toDouble() < 12.0)
            } finally { RedecodageSstv.bandeParDefaut = avant }
        }
    }
}

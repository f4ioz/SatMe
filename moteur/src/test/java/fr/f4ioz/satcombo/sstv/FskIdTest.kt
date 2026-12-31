/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/** The FSK ID after a picture, on a synthetic signal: clean, noisy, mistuned, at the rates the decoder is fed at. */
class FskIdTest {

    /** A second of picture-like sound (a tone sweeping 1500–2300 Hz), the identifier, then silence; noise over all of it. */
    private fun son(texte: String, rate: Int, decalageHz: Double = 0.0, bruit: Double = 0.0, graine: Long = 1L): ShortArray {
        val avant = ShortArray(rate) { i -> (sin(2 * PI * (1500 + 800.0 * ((i * 7L / rate) % 2)) * i / rate) * 0.5 * 32767).toInt().toShort() }
        val tout = avant + FskId.signal(texte, rate, decalageHz) + ShortArray(rate / 2)
        if (bruit <= 0.0) return tout
        val r = Random(graine)
        return ShortArray(tout.size) { i -> (tout[i] + r.nextGaussian() * bruit * 32767).toInt().coerceIn(-32768, 32767).toShort() }
    }

    private fun lus(pcm: ShortArray, rate: Int): List<FskId.Id> {
        val l = ArrayList<FskId.Id>()
        val d = FskId(rate) { l += it }
        // In uneven blocks, as a sound card gives them.
        var i = 0; var n = 937
        while (i < pcm.size) { val k = minOf(n, pcm.size - i); d.ajoute(pcm.copyOfRange(i, i + k), k); i += k; n = if (n == 937) 2048 else 937 }
        return l
    }

    @Test fun `a clean identifier is read once, at each rate`() {
        for (rate in listOf(11_025, 12_000, 44_100, 48_000)) {
            val l = lus(son("F4IOZ", rate), rate)
            assertEquals("rate $rate", listOf("F4IOZ"), l.map { it.texte })
            assertEquals(0, l[0].decalageHz)
            assertTrue(l[0].nettete > 0.8)
        }
    }

    @Test fun `enLecture is true while the text comes in, false before and after`() {
        val rate = 48_000
        val d = FskId(rate) { }
        val pcm = son("F4IOZ", rate)
        var vu = false; var avantEntete = true
        // The picture-like second first: no header yet.
        var i = 0
        while (i < rate) { d.ajoute(pcm.copyOfRange(i, i + 480), 480); i += 480; avantEntete = avantEntete && !d.enLecture }
        assertTrue("rien avant l'identifiant", avantEntete)
        while (i + 480 <= pcm.size) { d.ajoute(pcm.copyOfRange(i, i + 480), 480); i += 480; if (d.enLecture) vu = true }
        assertTrue("vu pendant l'identifiant", vu)
        d.ajoute(ShortArray(rate), rate)
        assertFalse("fini après", d.enLecture)
    }

    @Test fun `prefixes and suffixes come through`() {
        assertEquals(listOf("EA8/DL1ABC"), lus(son("EA8/DL1ABC", 48_000), 48_000).map { it.texte })
        assertEquals(listOf("F4XYZ/P"), lus(son("f4xyz/p", 12_000), 12_000).map { it.texte })
    }

    @Test fun `a mistuned receiver still reads it, as on QO-100`() {
        for (d in listOf(-130.0, -70.0, -25.0, 30.0, 85.0, 140.0)) {
            val l = lus(son("DL1ABC", 48_000, decalageHz = d), 48_000)
            assertEquals("décalage $d", listOf("DL1ABC"), l.map { it.texte })
            assertTrue("décalage $d lu à ${l[0].decalageHz}", Math.abs(l[0].decalageHz - d) <= 50.0)
        }
    }

    @Test fun `noise as strong as the signal does not stop it`() {
        // Tone at 0.5 (−9 dBFS rms), noise 0.35 rms over the whole band: about 0 dB in 24 kHz, +9 dB in an SSB channel.
        var bons = 0
        for (g in 1L..10L) if (lus(son("F4IOZ", 48_000, decalageHz = 40.0, bruit = 0.35, graine = g), 48_000).map { it.texte } == listOf("F4IOZ")) bons++
        assertTrue("$bons / 10", bons >= 9)
    }

    @Test fun `noise and pictures alone give nothing`() {
        val rate = 12_000
        val r = Random(7)
        val bruit = ShortArray(rate * 120) { (r.nextGaussian() * 0.3 * 32767).toInt().coerceIn(-32768, 32767).toShort() }
        assertEquals(emptyList<String>(), lus(bruit, rate).map { it.texte })
        // A picture's sound: random pixel tones between 1500 and 2300 Hz, changing every half millisecond.
        var phase = 0.0; var f = 1900.0
        val image = ShortArray(rate * 120) { i -> if (i % 6 == 0) f = 1500 + r.nextDouble() * 800; phase += 2 * PI * f / rate; (sin(phase) * 0.5 * 32767).toInt().toShort() }
        assertEquals(emptyList<String>(), lus(image, rate).map { it.texte })
    }

    @Test fun `a text that is no callsign is not kept`() {
        assertTrue(FskId.plausible("F4IOZ")); assertTrue(FskId.plausible("3DA0XY")); assertTrue(FskId.plausible("EA8/DL1ABC")); assertTrue(FskId.plausible("F4XYZ/P"))
        for (t in listOf("", "AB", "ABCDEF", "12345", "F4IOZ//P", "/F4IOZ", "f4ioz", "F4 IOZ", "F4IOZ/P/QRP/X", "ABCDEFGHIJKLM1A")) assertFalse(t, FskId.plausible(t))
        assertEquals(emptyList<String>(), lus(son("HELLO", 12_000), 12_000).map { it.texte })
    }

    @Test fun `the same identifier sent twice in a row is said once, later again`() {
        val rate = 12_000
        val une = FskId.signal("F4IOZ", rate)
        val l = lus(ShortArray(rate) + une + ShortArray(rate / 4) + une + ShortArray(rate * 6) + une + ShortArray(rate), rate)
        assertEquals(listOf("F4IOZ", "F4IOZ"), l.map { it.texte })
    }
}

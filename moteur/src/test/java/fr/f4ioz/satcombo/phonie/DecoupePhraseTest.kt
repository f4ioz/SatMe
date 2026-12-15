/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** « Traduction parlée »'s cutter: at the end of each phrase, told by the pitch even in loud hiss. */
class DecoupePhraseTest {

    private val rnd = java.util.Random(11)
    private fun bruit(s: Double, niveau: Double) = FloatArray((s * 16_000).toInt()) { (rnd.nextGaussian() * niveau).toFloat() }

    /** A voiced sound: a 120 Hz fundamental and its harmonics, syllables at 4 Hz (the vowels voiced, short gaps between). */
    private fun voix(s: Double, niveau: Double = 0.2, f0: Double = 120.0, souffle: Double = 0.005): FloatArray = FloatArray((s * 16_000).toInt()) { i ->
        val t = i / 16_000.0
        val syl = (0.5 + 0.5 * sin(2 * PI * 4 * t)).let { it * it }
        var v = 0.0; var k = 1
        while (k * f0 < 3400) { v += sin(2 * PI * k * f0 * t) / k; k++ }
        (niveau * syl * v * 0.4 + rnd.nextGaussian() * souffle).toFloat()
    }

    private fun coupe(d: DecoupeVoix, vararg parts: FloatArray): List<DecoupeVoix.Segment> {
        val x = parts.fold(FloatArray(0)) { a, b -> a + b }
        val l = ArrayList<DecoupeVoix.Segment>()
        var i = 0
        while (i < x.size) { val n = minOf(320, x.size - i); l += d.pousse(x.copyOfRange(i, i + n)); i += n }
        d.vide()?.let { l += it }
        return l
    }

    @Test fun `deux phrases separees d une demi-seconde, deux morceaux, le second en suite`() {
        val s = coupe(DecoupeVoix.parPhrase(), bruit(1.0, 0.005), voix(2.5), bruit(0.6, 0.005), voix(2.5), bruit(1.5, 0.005))
        assertEquals(2, s.size)
        assertFalse(s[0].suite)
        assertTrue(s[1].suite)
        // The first ends soon after its phrase: its 300 ms before, its 2.5 s, at most 200 ms of the pause.
        assertTrue("${s[0].dureeS}", s[0].dureeS in 2.6..3.1)
    }

    @Test fun `la decoupe habituelle garde un seul passage`() {
        val s = coupe(DecoupeVoix(), bruit(1.0, 0.005), voix(2.5), bruit(0.6, 0.005), voix(2.5), bruit(1.5, 0.005))
        assertEquals(1, s.size)
    }

    @Test fun `une pause courte entre deux mots ne coupe pas`() {
        val s = coupe(DecoupeVoix.parPhrase(), bruit(1.0, 0.005), voix(2.0), bruit(0.2, 0.005), voix(2.0), bruit(1.5, 0.005))
        assertEquals(1, s.size)
    }

    @Test fun `en FM, le souffle plus fort que la voix entre les phrases, coupe quand meme`() {
        // The hiss between the phrases louder than the voice (the voice quietens an FM receiver's noise).
        val s = coupe(DecoupeVoix.parPhrase(), bruit(1.0, 0.08), voix(2.5, 0.12, souffle = 0.01), bruit(0.7, 0.08), voix(2.5, 0.12, souffle = 0.01), bruit(1.5, 0.08))
        assertEquals(2, s.size)
    }

    @Test fun `le souffle seul ou une porteuse ne donnent rien`() {
        assertTrue(coupe(DecoupeVoix.parPhrase(), bruit(6.0, 0.08)).isEmpty())
        val porteuse = FloatArray(16_000 * 6) { i -> (0.3 * sin(2 * PI * 1000 * i / 16_000.0)).toFloat() }
        assertTrue(coupe(DecoupeVoix.parPhrase(), bruit(0.5, 0.002), porteuse, bruit(1.0, 0.002)).isEmpty())
    }

    @Test fun `un long discours est coupe a 12 s au plus, dans un creux`() {
        val s = coupe(DecoupeVoix.parPhrase(), bruit(0.5, 0.005), voix(20.0), bruit(1.5, 0.005))
        assertTrue(s.size >= 2)
        assertTrue(s.all { it.dureeS <= 12.05 })
        assertTrue(s.drop(1).all { it.suite })
    }
}

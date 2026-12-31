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
import kotlin.math.abs

/**
 * « Prise en route » (the decoder started without its header on the picture the search found, in the mode it read):
 * the picture joined midway is put back at its true height when its pulses stop, and the next picture's header opens
 * a new picture at its row 0 — forced by hand, it ran to its computed end from row 0 and swallowed that header
 * (QO-100, 27/12/2026 13:09: the old picture's end atop, the new one from row 60, its bottom lost).
 */
class PriseEnRouteTest {

    private val rate = 11_025
    private val mode = SstvMode.byName("Robot 36")!!

    private class Vu(val lignes: Int, val complete: Boolean, val avant: Int, val entete: Boolean, val px: IntArray)

    private fun image(graine: Int) = IntArray(mode.width * mode.height) { k ->
        val x = k % mode.width; val y = k / mode.width
        (0xff shl 24) or (((x * 3 + graine * 70) and 0xff) shl 16) or (((y * 255 / mode.height + graine * 90) and 0xff) shl 8) or ((x xor (y + graine * 40)) and 0xff)
    }

    /** Two pictures one after the other; the decoder hears from [joinS] s on, started there ([enRoute] or by hand). */
    private fun joue(joinS: Double, enRoute: Boolean): List<Vu> {
        val un = SstvEncoder.encode(mode, image(1), rate)
        val deux = SstvEncoder.encode(mode, image(2), rate)
        val rnd = java.util.Random(3)
        val bruit = { n: Int -> ShortArray(n) { (rnd.nextGaussian() * 300).toInt().toShort() } }
        val son = un + bruit(rate / 2) + deux + bruit(3 * rate)
        val vus = ArrayList<Vu>()
        lateinit var d: SstvDecoder
        d = SstvDecoder(rate, object : SstvDecoder.Listener {
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                vus += Vu(linesDone, complete, d.lignesAvant, d.avecEntete, pixels.copyOf())
            }
        })
        val a = (joinS * rate).toInt()
        // A little of the new dial's sound first, as live (the search waits for it), then the start.
        d.feed(son.copyOfRange(a, a + rate / 10), rate / 10)
        d.forceStart(mode, enRoute)
        var i = a + rate / 10
        while (i < son.size) { val k = minOf(1024, son.size - i); d.feed(son.copyOfRange(i, i + k), k); i += k }
        d.finish()
        return vus
    }

    /** Mean gap of row [y] of [px] to row [ys] of the picture sent [graine]. */
    private fun ecart(px: IntArray, y: Int, graine: Int, ys: Int): Double {
        val ref = image(graine); var s = 0.0
        for (x in 0 until mode.width) {
            val a = px[y * mode.width + x]; val b = ref[ys * mode.width + x]
            s += abs(((a shr 8) and 0xff) - ((b shr 8) and 0xff))
        }
        return s / mode.width
    }

    @Test fun `joined midway - put back at its true height, the next header opens the next picture at row 0`() {
        val joinS = 15.0
        val vus = joue(joinS, enRoute = true)
        for (v in vus) println("image : ${v.lignes} lignes, complète ${v.complete}, placée ${v.avant} lignes plus bas, en-tête ${v.entete}")
        assertEquals(2, vus.size)
        val premiere = vus[0]
        // Joined some 100 rows in (Robot 36: 150 ms a row): put back that far down.
        val attendu = ((joinS - 0.91) * 1000 / mode.blockMs).toInt()
        assertTrue("placée ${premiere.avant}, attendu vers $attendu", abs(premiere.avant - attendu) <= 4)
        // Its rows where the picture sent has them (the green channel holds the row).
        val y = premiere.avant + 60
        assertTrue("ligne $y : écart ${ecart(premiere.px, y, 1, y)}", ecart(premiere.px, y, 1, y) < 25.0)
        val seconde = vus[1]
        assertTrue(seconde.entete)
        assertTrue(seconde.complete)
        assertEquals(0, seconde.avant)
        // Row 10 of the second picture is its own row 10, nothing of the first one above it.
        assertTrue("ligne 10 : écart ${ecart(seconde.px, 10, 2, 10)}", ecart(seconde.px, 10, 2, 10) < 25.0)
    }

    @Test fun `forced by hand - runs from row 0 to its end, as the operator asked`() {
        val vus = joue(15.0, enRoute = false)
        for (v in vus) println("forcée : ${v.lignes} lignes, complète ${v.complete}, placée ${v.avant} lignes plus bas, en-tête ${v.entete}")
        assertEquals(0, vus.first().avant)
        assertFalse(vus.first().entete)
    }
}

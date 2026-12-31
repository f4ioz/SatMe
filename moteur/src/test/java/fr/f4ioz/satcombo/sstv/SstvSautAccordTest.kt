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
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The sound jumping mid-picture (QO-100, 27/12/2026: +100 to +180 Hz at once,
 * the station or the receiver moved): the decoder follows it within a few
 * lines, with the automatic tuning on or off; a pulse or two off do not move it.
 */
class SstvSautAccordTest {

    private val fs = 11_025
    private val robot = SstvMode.byName("Robot 36")!!

    /** Colour bars on every line: a colour cast shows on all of them. */
    private fun barres(m: SstvMode): IntArray {
        val cols = intArrayOf(0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0x00FFFF, 0x808080)
        return IntArray(m.width * m.height) { p -> cols[(p % m.width) * 8 / m.width] or 0xFF000000.toInt() }
    }

    private val son by lazy { SstvEncoder.encode(robot, barres(robot), fs, leadMs = 600.0, trailMs = 400.0) }
    private val reference by lazy { AfcBanc.decode(son, fs, { 0.0 }, afc = false).images.first() }

    /** Each line's mean difference per colour channel (0..255) to the reference. */
    private fun parLigne(a: AfcBanc.Image, b: AfcBanc.Image): DoubleArray {
        val w = a.mode.width
        return DoubleArray(minOf(a.lignes, b.lignes)) { y ->
            var s = 0L
            for (x in 0 until w) {
                val u = a.pixels[y * w + x]; val v = b.pixels[y * w + x]
                s += abs((u shr 16 and 255) - (v shr 16 and 255)) + abs((u shr 8 and 255) - (v shr 8 and 255)) + abs((u and 255) - (v and 255))
            }
            s / (3.0 * w)
        }
    }

    /** Lines off (more than [seuil]) from the first one off to the last one off; 0 when none. */
    private fun lignesFausses(d: DoubleArray, seuil: Double = 12.0): Int {
        val premiere = d.indexOfFirst { it > seuil }
        if (premiere < 0) return 0
        return d.indexOfLast { it > seuil } - premiere + 1
    }

    @Test fun `a jump of 180 Hz mid-picture is followed within six lines`() {
        // Robot 36 starts about 1.6 s in (lead, header): line 120 at about 19.6 s.
        val t = 19.53
        for (afc in listOf(false, true)) {
            for (saut in listOf(180.0, -180.0, 120.0)) {
                val r = AfcBanc.decode(son, fs, { if (it >= t) saut else 0.0 }, afc = afc)
                val img = r.images.first()
                val d = parLigne(img, reference)
                val fausses = lignesFausses(d)
                println("Saut %+.0f Hz à mi-image, AFC %s : %d ligne(s) fausse(s), pire %.0f, fin %.1f (corrigé %+d Hz)".format(
                    saut, if (afc) "en marche" else "coupée", fausses, d.maxOrNull() ?: 0.0, d.takeLast(20).average(), r.totalHz))
                assertEquals("$saut Hz, AFC $afc: picture whole", robot.height, img.lignes)
                assertTrue("$saut Hz, AFC $afc: $fausses lines off", fausses < 6)
            }
        }
    }

    @Test fun `a pulse or two off do not move the tuning`() {
        // A burst a line or two long, 200 Hz up, mid-picture: steady but alone, it is not a jump.
        for (duree in listOf(0.15, 0.30)) {
            val a = 19.53
            val r = AfcBanc.decode(son, fs, { if (it >= a && it < a + duree) 200.0 else 0.0 }, afc = false)
            val d = parLigne(r.images.first(), reference)
            val apres = d.drop(((a + duree - 1.6) / 0.15).toInt() + 3)
            println("Bouffée de %.2f s à +200 Hz : pire ligne après elle %.1f".format(duree, apres.maxOrNull() ?: 0.0))
            assertTrue("after a $duree s burst: ${apres.maxOrNull()}", apres.all { it < 12.0 })
        }
    }

    @Test fun `in noise, no jump, nothing moves`() {
        // Noisy pulses read tens of hertz apart: never taken for a jump.
        for (bruit in listOf(2000.0, 3500.0, 5000.0)) {
            val dec = SstvDecoder(fs, object : SstvDecoder.Listener {
                override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {}
            })
            val filtre = AfcBanc.Filtre(fs)
            val rnd = java.util.Random(4)
            var pire = 0f
            var i = 0
            while (i < son.size) {
                val n = minOf(1024, son.size - i)
                val y = ShortArray(n) { son[i + it] }
                filtre.traite(y, n)
                for (k in 0 until n) y[k] = (y[k] + rnd.nextGaussian() * bruit).toInt().coerceIn(-32767, 32767).toShort()
                dec.feed(y, n)
                if (dec.decoding) pire = maxOf(pire, abs(dec.correctionHz))
                i += n
            }
            println("Bruit %.0f, sans saut : correction au pire %.1f Hz".format(bruit, pire))
            assertTrue("noise $bruit: correction reached $pire Hz", pire < 40f)
        }
    }
}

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
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * A picture joined late, a pause, then the next picture with its header
 * (QO-100, 27/12/2026 10:27 UTC: the header was taken into a gap of the first
 * one, and the second went on inside it from row 177). A header always ends
 * the picture under way, or held, and starts a new one.
 */
class SstvEnteteTrouTest {

    private val fs = 11_025
    private val martin = SstvMode.byName("Martin M1")!!

    private fun eglise(m: SstvMode) = IntArray(m.width * m.height) { p ->
        val x = p % m.width; val y = p / m.width
        (0xFF shl 24) or ((x * 255 / m.width) shl 16) or ((y * 255 / m.height) shl 8) or 0x40
    }

    private fun barres(m: SstvMode): IntArray {
        val cols = intArrayOf(0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0x00FFFF, 0x808080)
        return IntArray(m.width * m.height) { p -> cols[(p % m.width) * 8 / m.width] or 0xFF000000.toInt() }
    }

    class Vue(val mode: SstvMode, val pixels: IntArray, val lignes: Int, val complete: Boolean, val trous: List<IntRange>, val avant: Int)

    private fun decode(son: ShortArray, rate: Int, continu: Boolean = true): List<Vue> {
        val vues = ArrayList<Vue>()
        lateinit var dec: SstvDecoder
        dec = SstvDecoder(rate, object : SstvDecoder.Listener {
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                vues += Vue(mode, pixels.copyOf(), linesDone, complete, dec.trous, dec.lignesAvant)
            }
        }).also { it.continuous = continu }
        var i = 0
        while (i < son.size) { val n = minOf(1024, son.size - i); dec.feed(son.copyOfRange(i, i + n), n); i += n }
        dec.finish()
        return vues
    }

    /** Mean difference per channel over rows [de, a) of two pictures of [m]. */
    private fun ecart(m: SstvMode, a: IntArray, b: IntArray, de: Int, jusqua: Int): Double {
        var s = 0L; var n = 0
        for (p in de * m.width until jusqua * m.width) {
            val u = a[p]; val v = b[p]
            s += abs((u shr 16 and 255) - (v shr 16 and 255)) + abs((u shr 8 and 255) - (v shr 8 and 255)) + abs((u and 255) - (v and 255)); n += 3
        }
        return s.toDouble() / n
    }

    @Test fun `a picture joined late, a pause, a header give two pictures, the second whole from row 0`() {
        val a = SstvEncoder.encode(martin, eglise(martin), fs, leadMs = 0.0, trailMs = 0.0)
        val b = SstvEncoder.encode(martin, barres(martin), fs, leadMs = 0.0, trailMs = 400.0)
        // A joined at half height (its header and first half never heard), 2 s of silence, then B with its header.
        val moitie = a.size / 2
        val pause = ShortArray(2 * fs)
        val son = a.copyOfRange(moitie, a.size) + pause + b
        val bruit = java.util.Random(5)
        for (k in son.indices) son[k] = (son[k] + bruit.nextGaussian() * 300).toInt().coerceIn(-32767, 32767).toShort()
        val vues = decode(son, fs)
        val refB = decode(b, fs, continu = false).first()
        vues.forEach { println("En-tête après un trou : ${it.mode.name}, ${it.lignes} lignes, complète ${it.complete}, trous ${it.trous}, lignes avant ${it.avant}") }
        val derniere = vues.last()
        assertTrue("two pictures: ${vues.size}", vues.size >= 2)
        assertEquals(martin, derniere.mode)
        assertTrue("B whole: ${derniere.lignes}", derniere.lignes >= martin.height - 2)
        assertTrue("B without gap: ${derniere.trous}", derniere.trous.isEmpty())
        val e = ecart(martin, derniere.pixels, refB.pixels, 0, martin.height - 4)
        println("En-tête après un trou : B comparée à B seule %.1f".format(e))
        assertTrue("B from row 0: $e", e < 10.0)
    }

    @Test fun `a picture begun on its header and cut short, a pause, a header give two pictures`() {
        // As live at 10:25 (A then counted as begun on a header): its header heard, A stops at half height, 2 s of
        // silence, then B with its header — before A's expected end. Taken for A's own header, B went on inside A.
        val a = SstvEncoder.encode(martin, eglise(martin), fs, leadMs = 300.0, trailMs = 0.0)
        val b = SstvEncoder.encode(martin, barres(martin), fs, leadMs = 0.0, trailMs = 400.0)
        val son = a.copyOfRange(0, a.size / 2) + ShortArray(2 * fs) + b
        val bruit = java.util.Random(6)
        for (k in son.indices) son[k] = (son[k] + bruit.nextGaussian() * 300).toInt().coerceIn(-32767, 32767).toShort()
        val vues = decode(son, fs)
        val refB = decode(b, fs, continu = false).first()
        vues.forEach { println("En-tête après une image coupée : ${it.mode.name}, ${it.lignes} lignes, complète ${it.complete}, trous ${it.trous}") }
        assertTrue("two pictures: ${vues.size}", vues.size >= 2)
        val derniere = vues.last()
        assertTrue("B without gap: ${derniere.trous}", derniere.trous.isEmpty())
        val e = ecart(martin, derniere.pixels, refB.pixels, 0, martin.height - 4)
        println("En-tête après une image coupée : B comparée à B seule %.1f".format(e))
        assertTrue("B from row 0: $e", e < 10.0)
    }

    /** The live case: replayed from the continuous recording; read only, skipped without it. */
    @Test fun `the recording of 27 December 10h25`() {
        val f = File(System.getProperty("user.home"), ".satme/enregistrements/SatMe_QO-100_20261227_102503Z.wav")
        assumeTrue(f.isFile)
        val (pcm, rate) = AfcBanc.litWav(f) ?: return
        val debut = 1798367103866L
        val vues = ArrayList<String>()
        lateinit var dec: SstvDecoder
        var lus = 0L
        dec = SstvDecoder(rate, object : SstvDecoder.Listener {
            override fun onVis(mode: SstvMode) { vues += "  en-tête ${mode.name} vers %.1f s".format(lus.toDouble() / rate) }
            override fun onImage(mode: SstvMode, pixels: IntArray, linesDone: Int, complete: Boolean) {
                vues += "  image ${mode.name} : $linesDone lignes, complète $complete, trous ${dec.trous}, lignes avant ${dec.lignesAvant}, fin vers %.1f s".format(lus.toDouble() / rate)
                val sortie = System.getenv("SATME_SAUT_SORTIE")?.takeIf { it.isNotBlank() } ?: return
                val h = minOf(linesDone, mode.height)
                if (h <= 0) return
                val bi = java.awt.image.BufferedImage(mode.width, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
                for (y in 0 until h) for (x in 0 until mode.width) bi.setRGB(x, y, pixels[y * mode.width + x] and 0xFFFFFF)
                File(sortie).mkdirs()
                javax.imageio.ImageIO.write(bi, "png", File(sortie, "rejeu_102503Z_%03.0fs_%s.png".format(lus.toDouble() / rate,
                    System.getenv("SATME_SAUT_ETIQUETTE") ?: "essai")))
            }
        }).also { it.continuous = true }
        var i = 0
        while (i < pcm.size) { val n = minOf(2048, pcm.size - i); dec.feed(pcm.copyOfRange(i, i + n), n); i += n; lus = i.toLong() }
        dec.finish()
        println("Rejeu 102503Z (début ${java.time.Instant.ofEpochMilli(debut)}, ${pcm.size / rate} s) :")
        vues.forEach { println("Rejeu 102503Z $it") }
    }
}

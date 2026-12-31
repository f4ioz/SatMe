/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A reprise from the IQ kept only when it is no worse than the live picture and sits where it does. */
class VerdictRepriseTest {

    private val w = 320
    private val h = 256

    /** A picture with a drawing (so that a copy is recognised): discs and bands; rows from [decale] on, the rest black. */
    private fun image(decale: Int = 0, graine: Int = 1): IntArray = IntArray(w * h) { k ->
        val x = k % w; val y = k / w - decale
        if (y < 0) 0xFF000000.toInt() else {
            val dx = x - 160; val dy = y - 128
            val disque = dx * dx + dy * dy < 70 * 70
            val r = if (disque) 230 else (x * 255 / w)
            val g = if ((y / (12 + graine)) % 2 == 0) 200 else 60
            val b = (x xor y) and 0xff
            (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    private fun analyse(px: IntArray) = ClassementSstv.analyse(px, w, h, h, true)

    @Test fun `the same picture is kept`() {
        val r = VerdictReprise.juge(analyse(image()), analyse(image()))
        println("même image : $r")
        assertNull(r)
    }

    @Test fun `one begun on another picture's end, the picture 70 rows down, is dropped`() {
        val direct = analyse(image())
        val decalee = analyse(image(decale = 70))
        val r = VerdictReprise.juge(direct, decalee)
        println("décalée : $r (notes ${direct.note} / ${decalee.note})")
        assertNotNull(r)
    }

    @Test fun `one marked lower is dropped`() {
        val rnd = java.util.Random(4)
        val bruitee = image().map { p -> if (rnd.nextInt(3) == 0) (0xff shl 24) or rnd.nextInt(0xffffff) else p }.toIntArray()
        val direct = analyse(image()); val b = analyse(bruitee)
        println("notes ${direct.note} / ${b.note}")
        assertTrue(b.note < direct.note)
        assertNotNull(VerdictReprise.juge(direct, b))
    }

    /** [image] with rows [0, lignes) grey, as the decoder leaves a picture joined late ([SstvMeta.SstvShot.trous]). */
    private fun griseEnHaut(px: IntArray, lignes: Int): IntArray = px.copyOf().also { java.util.Arrays.fill(it, 0, lignes * w, 0xFF7F7F7F.toInt()) }

    @Test fun `a picture joined late, its top grey, loses to its reprise that fills it - D2`() {
        // QO-100, 27/12/2026 16:30:38: 95 rows grey at the top (gaps=0-95); the reprise from the header, whole, a little noisy.
        val rnd = java.util.Random(7)
        val reprise = image().map { p -> if (rnd.nextInt(40) == 0) (0xff shl 24) or rnd.nextInt(0xffffff) else p }.toIntArray()
        val direct = griseEnHaut(image(), 96)
        // Before: grey is flat, its rows passed for clean ones — the live picture marked above the whole reprise.
        val sansTrous = analyse(direct)
        val r = analyse(reprise)
        println("direct sans trous ${sansTrous.note}, reprise ${r.note} : ${VerdictReprise.juge(sansTrous, r)}")
        assertNotNull(VerdictReprise.juge(sansTrous, r))
        // Now its lost rows count as lost: the reprise, which adds them, wins.
        val avecTrous = ClassementSstv.analyse(direct, w, h, h, false, listOf(0..95))
        println("direct avec trous ${avecTrous.note} (perdues ${avecTrous.perdues}), reprise ${r.note} : ${VerdictReprise.juge(avecTrous, r)}")
        assertTrue(avecTrous.note < r.note)
        assertTrue(avecTrous.note <= 100 - 30)
        assertNull(VerdictReprise.juge(avecTrous, r))
        // Shifted, it is still dropped: the rows the live picture did receive are the ones compared.
        assertNotNull(VerdictReprise.juge(avecTrous, analyse(image(decale = 70))))
        // A few rows off (the live picture's own height worked out from its pulses): still kept.
        val unPeu = image(decale = 10)
        val v = VerdictReprise.juge(avecTrous, analyse(unPeu))
        println("reprise 10 lignes plus bas que le direct au haut gris : $v")
        assertNull(v)
        // A live picture with no lost row keeps the strict rule.
        assertNotNull(VerdictReprise.juge(analyse(image()), analyse(unPeu)))
    }

    @Test fun `a partial picture that is the start of the whole one is told apart from another picture - D6`() {
        val entiere = image()
        val debut = image().copyOf(w * 67)
        assertTrue(ClassementSstv.memeDebut(debut, entiere, w, 67))
        val rnd = java.util.Random(3)
        val bruite = debut.map { p -> if (rnd.nextInt(10) == 0) (0xff shl 24) or rnd.nextInt(0xffffff) else p }.toIntArray()
        assertTrue(ClassementSstv.memeDebut(bruite, entiere, w, 67))
        // Another picture, or the same one shifted, is not its start.
        val autre = IntArray(w * 67) { k -> val x = k % w; val y = k / w; val v = if (((x / 20) + (y / 10)) % 2 == 0) 240 else 20; (0xff shl 24) or (v shl 16) or (v shl 8) or v }
        assertTrue(!ClassementSstv.memeDebut(autre, entiere, w, 67))
        assertTrue(!ClassementSstv.memeDebut(image(decale = 40).copyOf(w * 67), entiere, w, 67))
        // Too few rows to say.
        assertTrue(!ClassementSstv.memeDebut(debut, entiere, w, 10))
    }
}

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
import javax.imageio.ImageIO
import kotlin.random.Random

/**
 * Different pictures of one satellite that share a pale ground and a frame must not be put in one group,
 * and the mark must tell a smudged picture from a detailed one.
 */
class RegroupementSstvTest {

    private val W = 320
    private val H = 240

    /** One of the 32×48 thumbnails (resources/sstv-umka, derived from real pictures), brought back to 320×240. */
    private fun vignette(n: String): ClassementSstv.Analyse {
        val b = ImageIO.read(javaClass.getResource("/sstv-umka/$n.png")!!)
        val px = IntArray(W * H) { i -> b.getRGB(i % W / 10, i / W / 5) }
        return ClassementSstv.analyse(px, W, H, 240, true)
    }

    private fun shot(n: String, t: Long) = SstvMeta.SstvShot(fileName = n, satName = "UmKA-1", timeMs = t, mode = "Robot36", complete = true)

    @Test fun des_dessins_differents_sur_fond_clair_ne_font_pas_un_groupe() {
        val im = linkedMapOf("fusee-a" to vignette("fusee-a"), "fusee-b" to vignette("fusee-b"), "bulle-a" to vignette("bulle-a"),
            "bulle-b" to vignette("bulle-b"), "soyouz" to vignette("soyouz"))
        // The reports' three pictures: a rocket, a bubble, a Soyuz.
        assertTrue(ClassementSstv.ressemblance(im["fusee-a"]!!, im["bulle-a"]!!)!! < ClassementSstv.SEUIL)
        assertTrue(ClassementSstv.ressemblance(im["fusee-a"]!!, im["soyouz"]!!)!! < ClassementSstv.SEUIL)
        assertTrue(ClassementSstv.ressemblance(im["bulle-a"]!!, im["soyouz"]!!)!! < ClassementSstv.SEUIL)
        // Copies of one drawing stay together.
        assertTrue(ClassementSstv.ressemblance(im["fusee-a"]!!, im["fusee-b"]!!)!! > ClassementSstv.SEUIL)
        assertTrue(ClassementSstv.ressemblance(im["bulle-a"]!!, im["bulle-b"]!!)!! > ClassementSstv.SEUIL)
        val g = ClassementSstv.groupe(im.keys.mapIndexed { i, n -> shot(n, 1000L + i) }, im)
        assertEquals(3, g.size)
        val par = g.map { gr -> gr.images.map { it.fileName }.toSet() }.toSet()
        assertEquals(setOf(setOf("fusee-a", "fusee-b"), setOf("bulle-a", "bulle-b"), setOf("soyouz")), par)
    }

    /** A detailed picture: smooth colour fields, with lines and spots, in the three channels at once. */
    private fun photo(): IntArray {
        val r = Random(11)
        val px = IntArray(W * H) { i ->
            val x = i % W; val y = i / W
            (0xFF shl 24) or ((90 + x / 4) shl 16) or ((70 + y / 3) shl 8) or (140 - x / 5)
        }
        fun rect(x0: Int, y0: Int, x1: Int, y1: Int, c: Int) { for (y in y0 until minOf(H, y1)) for (x in x0 until minOf(W, x1)) px[y * W + x] = c }
        for (k in 0 until 70) {
            val x = r.nextInt(W - 30); val y = r.nextInt(H - 30)
            val v = r.nextInt(40, 230)   // the channels' edges go together, as in a real picture
            fun c(d: Int) = (v + r.nextInt(-d, d + 1)).coerceIn(0, 255)
            rect(x, y, x + 3 + r.nextInt(25), y + 2 + r.nextInt(18), (0xFF shl 24) or (c(25) shl 16) or (c(25) shl 8) or c(25))
        }
        return px
    }

    private fun a(px: IntArray) = ClassementSstv.analyse(px, W, H, 240, true)

    @Test fun une_image_baveuse_est_sous_l_image_nette() {
        val nette = photo()
        // Red 5 pixels to the right, blue 2 to the left: the channels' edges no longer fall together.
        val baveuse = IntArray(W * H) { i ->
            val x = i % W; val y = i / W
            val rr = (nette[y * W + (x - 5).coerceAtLeast(0)] shr 16) and 0xFF
            val gg = (nette[i] shr 8) and 0xFF
            val bb = nette[y * W + (x + 2).coerceAtMost(W - 1)] and 0xFF
            (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
        }
        val an = a(nette); val ab = a(baveuse)
        assertEquals(0f, an.bave, 0.01f)
        assertTrue("bave ${ab.bave}", ab.bave > 0.5f)
        assertTrue("nette ${an.note} baveuse ${ab.note}", an.note >= ab.note + 20)
    }

    @Test fun de_grosses_lettres_vertes_ne_sont_pas_du_bruit() {
        val px = photo()
        // Lime letters: thick bars, each 10 rows high, about a third of the row in all.
        for ((y0, x0, l) in listOf(Triple(20, 8, 90), Triple(34, 8, 60), Triple(48, 8, 100), Triple(180, 120, 90), Triple(194, 120, 70), Triple(208, 150, 120)))
            for (y in y0 until y0 + 10) for (x in x0 until x0 + l) px[y * W + x] = 0xFF66E01A.toInt()
        val sans = a(photo())
        val avec = a(px)
        assertTrue("avec ${avec.note} sans ${sans.note}", avec.note >= sans.note - 10)
        assertTrue("vert ${avec.vert}", avec.vert < 0.1f)
    }
}

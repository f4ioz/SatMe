/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cw.skimmer.ModeleCw
import fr.f4ioz.satcombo.cw.skimmer.TraitsCw
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The CUDA reader gives the processor's probabilities (skipped without an NVIDIA card or Java 22+). */
class LecteurCudaTest {
    private fun fenetre(graine: Int, t: Int) = FloatArray(t * TraitsCw.BINS) { (((it * 7919 + graine * 104729) % 1000) / 1000f) * 6f - 1f }

    @Test fun meme_resultat_que_le_processeur_et_mesure() {
        val m = ModeleCw.embarque()!!
        val g = try { LecteurCuda.cree(m) } catch (e: Throwable) { println("GPU absent : " + e.message); assumeTrue(false); return }
        g.use {
            val t = 1024
            val xs = List(8) { fenetre(it, t) }
            val cpu = xs.map { m.probabilites(it.copyOf(), t) }
            val gpu = g.probabilitesLot(xs, t)
            var ecart = 0f
            for (i in xs.indices) { assertEquals(cpu[i].size, gpu[i].size); for (j in cpu[i].indices) ecart = maxOf(ecart, kotlin.math.abs(cpu[i][j] - gpu[i][j])) }
            println("GPU ${g.nom} : écart max aux probabilités = $ecart")
            assertTrue("écart $ecart", ecart < 1e-3f)
            // timings: one window, a batch of 8, a batch of 24
            fun ms(f: () -> Unit): Double { repeat(3) { f() }; val t0 = System.nanoTime(); repeat(10) { f() }; return (System.nanoTime() - t0) / 1e7 }
            val un = xs.subList(0, 1); val vingt4 = List(24) { fenetre(it, t) }
            println("BENCH CPU 1 fenêtre : %.1f ms".format(ms { m.probabilites(xs[0].copyOf(), t) }))
            println("BENCH GPU 1 fenêtre : %.1f ms".format(ms { g.probabilitesLot(un, t) }))
            println("BENCH GPU 8 fenêtres : %.1f ms".format(ms { g.probabilitesLot(xs, t) }))
            println("BENCH GPU 24 fenêtres : %.1f ms".format(ms { g.probabilitesLot(vingt4, t) }))
        }
    }
}

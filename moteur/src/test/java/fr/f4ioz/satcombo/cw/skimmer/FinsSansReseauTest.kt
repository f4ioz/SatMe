/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Without the network the skimmer's fine decoder reads the traces that are sending (not only the two a client follows). */
class FinsSansReseauTest {
    @Test fun nombreDeFinsSelonLesCoeurs() {
        assertEquals(4, SkimmerCw.finsAutoMax(1))
        assertEquals(16, SkimmerCw.finsAutoMax(4))
        assertEquals(24, SkimmerCw.finsAutoMax(64))
    }

    @Test fun lesTracesActivesSontLuesParLeDecodeurFin() {
        val debit = 48_000
        val hzs = listOf(-6000.0, -2500.0, 1500.0, 4000.0)
        val textes = listOf("CQ CQ DE K2MO K2MO K", "CQ DE DL1ABC DL1ABC K", "ES4RM DE F6DWG UR 5NN K", "CQ CQ DE EA4XYZ K")
        val n = debit * 40
        val x = FloatArray(2 * n)
        val alea = java.util.Random(3)
        for ((k, hz) in hzs.withIndex()) {
            val synth = SyntheseCw(15.0 + 3 * k, graine = 10L + k)
            val el = ArrayList<Pair<Boolean, Double>>(); var t = 0.0
            while (t < 40_000) { val e = synth.elements(textes[k]); el += e; el += false to 1500.0; t += e.sumOf { it.second } + 1500.0 }
            val env = SyntheseCw.enveloppe(el, debit)
            val w = 2 * Math.PI * hz / debit
            for (i in 0 until minOf(n, env.size)) { x[2 * i] += (3.0 * env[i] * Math.cos(w * i)).toFloat(); x[2 * i + 1] += (3.0 * env[i] * Math.sin(w * i)).toFloat() }
        }
        for (i in x.indices) x[i] += alea.nextGaussian().toFloat()
        var ms = 0L
        val sk = SkimmerCw(ReglagesSkimmer(StockageMemoire()), horloge = { ms }, fil = false)
        val bloc = 256
        val buf = FloatArray(2 * bloc)
        var i = 0
        while ((i + bloc) * 2 <= x.size) {
            System.arraycopy(x, 2 * i, buf, 0, 2 * bloc)
            ms = (i * 1000.0 / debit).toLong()
            sk.traite(buf, bloc, 14_050_000L, debit)
            i += bloc
        }
        val avecFin = sk.traces().count { it.fin != null && !it.bruit }
        println("FINS ${sk.traces().size} traces, $avecFin avec le décodeur fin")
        assertTrue("au moins 3 traces lues par le décodeur fin (au lieu de 2 au plus) : $avecFin", avecFin >= 3)
        assertTrue(avecFin <= SkimmerCw.finsAutoMax())
    }
}

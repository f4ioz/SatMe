/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class EchoCwTest {
    private val rate = 8000
    private val texte = "CQ DE F4IOZ K"
    private val plan = DecodeurCw.manipulation(texte, 20)

    /** [secondes] of audio: noise, plus [plan] keyed at [hz] (amplitude [a]) starting [debutS] + [delaiS] seconds in. */
    private fun audio(secondes: Double, hz: Double, a: Double, debutS: Double, delaiS: Double, p: List<Pair<Boolean, Double>> = plan, graine: Long = 1): FloatArray {
        val n = (secondes * rate).toInt()
        val r = java.util.Random(graine)
        val x = FloatArray(n) { (r.nextGaussian() * 0.05).toFloat() }
        var t = debutS + delaiS
        for ((bas, ms) in p) {
            val i0 = (t * rate).toInt(); val i1 = ((t + ms / 1000) * rate).toInt()
            if (bas) for (i in maxOf(0, i0) until minOf(n, i1)) x[i] += (a * sin(2 * PI * hz * i / rate)).toFloat()
            t += ms / 1000
        }
        return x
    }

    private val duree = plan.sumOf { it.second } / 1000

    @Test fun `mon echo est trouve, decale et retarde`() {
        val x = audio(duree + 2.0, 735.0, 0.2, 0.5, 0.26)
        val r = EchoCw.cherche(x, x.size, rate, plan, 0.5, 700.0)
        assertTrue(r.toString(), r.recu)
        assertEquals(35.0, r.decalageHz, 8.0)
        assertEquals(260.0, r.delaiMs.toDouble(), 30.0)
        assertTrue(r.contrasteDb > 15)
        assertTrue(EchoCw.texte(r), EchoCw.texte(r).startsWith("écho reçu, ") && EchoCw.texte(r).contains("décalé de +"))
    }

    @Test fun `rien que du bruit, pas d echo`() {
        val x = audio(duree + 2.0, 700.0, 0.0, 0.5, 0.0)
        val r = EchoCw.cherche(x, x.size, rate, plan, 0.5, 700.0)
        assertFalse(r.toString(), r.recu)
        assertEquals("pas d'écho", EchoCw.texte(r))
    }

    @Test fun `une autre station manipulee autrement n est pas mon echo`() {
        val autre = DecodeurCw.manipulation("TEST EA4ABC EA4ABC", 26)
        val x = audio(duree + 2.0, 720.0, 0.2, 0.3, 0.0, autre)
        val r = EchoCw.cherche(x, x.size, rate, plan, 0.5, 700.0)
        assertFalse(r.toString(), r.recu)
    }

    @Test fun `une porteuse fixe n est pas un echo`() {
        val x = audio(duree + 2.0, 700.0, 0.0, 0.5, 0.0)
        for (i in x.indices) x[i] += (0.3 * sin(2 * PI * 690.0 * i / rate)).toFloat()
        assertFalse(EchoCw.cherche(x, x.size, rate, plan, 0.5, 700.0).recu)
    }

    @Test fun `un echo faible est dit faible`() {
        val x = audio(duree + 2.0, 690.0, 0.024, 0.5, 0.05)
        val r = EchoCw.cherche(x, x.size, rate, plan, 0.5, 700.0)
        assertTrue(r.toString(), r.recu)
        assertTrue(r.toString(), EchoCw.faible(r))
    }

    @Test fun `audio trop court ou plan vide`() {
        assertFalse(EchoCw.cherche(FloatArray(10), 10, rate, plan, 0.0, 700.0).recu)
        assertFalse(EchoCw.cherche(FloatArray(8000), 8000, rate, emptyList(), 0.0, 700.0).recu)
        assertEquals("pas encore mesuré", EchoCw.texte(null))
    }
}

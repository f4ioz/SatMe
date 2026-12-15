/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class HamDrmTest {

    @Test fun `PRBS starts as table 26 of the standard`() {
        assertEquals("0000011110111110", CodageDrm.prbs(16).joinToString(""))
    }

    @Test fun `bit interleaver is a permutation`() {
        for (n in listOf(90, 130, 2 * 45)) {
            val p = CodageDrm.permutation(n, 21)
            assertEquals(n, p.toSet().size)
            assertEquals(0, p[0])
        }
    }

    @Test fun `FAC tables have 45 cells none on a pilot`() {
        for (m in ModeHamDrm.entries) {
            val c = TablesHamDrm.cellulesFac(m)
            assertEquals(45, c.size)
            assertEquals(45, c.toSet().size)
            val kr = TablesHamDrm.porteuses(m, 0)
            for ((s, k) in c) {
                assertTrue("$m $s,$k", k in kr && s in 0..14 && !(s == 0 && k in m.pilotesTemps))
                assertTrue("$m $s,$k gain", !m.estGain(s, k, kr.first, kr.last))
                assertTrue("$m $s,$k freq", m.phaseFreq(k) < 0)
            }
        }
    }

    @Test fun `FAC block survives coding noise and Viterbi and CRC catches errors`() {
        val rnd = Random(7)
        repeat(20) {
            val d = FacHamDrm.avecCrc(IntArray(40) { rnd.nextInt(2) })
            val c = FacHamDrm.cellules(d)
            assertEquals(90, c.size)
            val re = FloatArray(45) { (c[2 * it] * 0.7071 + rnd.nextDouble(-0.5, 0.5)).toFloat() }
            val im = FloatArray(45) { (c[2 * it + 1] * 0.7071 + rnd.nextDouble(-0.5, 0.5)).toFloat() }
            val f = FacHamDrm.decode(re, im, FloatArray(45) { 1f })
            assertNotNull(f); assertTrue(d.contentEquals(f!!.bits))
        }
        val d = FacHamDrm.avecCrc(IntArray(40) { it % 3 % 2 })
        val c = FacHamDrm.cellules(d)
        val re = FloatArray(45) { -c[2 * it].toFloat() } // everything wrong
        val im = FloatArray(45) { c[2 * it + 1].toFloat() }
        assertNull(FacHamDrm.decode(re, im, FloatArray(45) { 1f }))
    }

    @Test fun `callsign and fields read back`() {
        val f = FacHamDrm(FacHamDrm.avecCrc(ModulateurTestHamDrm.facDonnees(0, ModeHamDrm.B, 0, "F4IOZ")))
        assertEquals(3, f.identite); assertEquals(16, f.qam); assertTrue(f.entrelacementLong && f.donnees); assertEquals("F4I", f.caracteres)
        val g = FacHamDrm(FacHamDrm.avecCrc(ModulateurTestHamDrm.facDonnees(1, ModeHamDrm.B, 0, "F4IOZ")))
        assertEquals("F4IOZ", RecepteurHamDrm.indicatif(listOf(f, g)))
    }

    private fun boucle(mode: ModeHamDrm, occ: Int, dc: Double, snr: Double) {
        val son = ModulateurTestHamDrm.son(mode, occ, trames = 40, dcHz = dc, snrDb = snr)
        val r = RecepteurHamDrm.analyse(son, 12000)
        assertEquals(mode, r.mode)
        assertEquals("DC", dc, r.dcHz, 1.0)
        assertEquals(occ, r.occupation)
        assertTrue("FAC ${r.facBons}/${r.trames}", r.facBons >= r.trames - 2)
        assertEquals("F4IOZ", r.indicatif)
        assertTrue(r.fac.all { it.donnees && it.occupation == occ })
    }

    @Test fun `closed loop mode A 2500 Hz`() = boucle(ModeHamDrm.A, 1, 350.0, 25.0)
    @Test fun `closed loop mode B 2300 Hz shifted 37 Hz`() = boucle(ModeHamDrm.B, 0, 387.0, 20.0)
    @Test fun `closed loop mode B noisy`() = boucle(ModeHamDrm.B, 0, 333.0, 10.0)

    @Test fun `48 kHz input`() {
        val s12 = ModulateurTestHamDrm.son(ModeHamDrm.B, 0, trames = 20, dcHz = 360.0)
        val s48 = FloatArray(s12.size * 4) { i -> val a = i / 4; val f = (i % 4) / 4f; s12[a] * (1 - f) + s12[minOf(a + 1, s12.size - 1)] * f }
        val r = RecepteurHamDrm.analyse(s48, 48000)
        assertEquals(ModeHamDrm.B, r.mode)
        assertTrue("${r.facBons}/${r.trames}", r.facBons >= r.trames - 2)
    }

    @Test fun `silence and plain noise give nothing`() {
        val rnd = Random(3)
        val r = RecepteurHamDrm.analyse(FloatArray(12000 * 15) { (rnd.nextDouble() - 0.5).toFloat() }, 12000)
        assertEquals(0, r.facBons)
    }
}

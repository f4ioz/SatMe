/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ceil

/**
 * The RS-44 pass of 12/12/2026 played back against its continuous recording: the slots' sound was dated by the first block after
 * the boundary (±21 ms, a sawtooth of one block), and the card runs 50 ppm slow against the PC's clock (23 998.9 Hz for 24 000).
 */
class HorlogeSonTest {

    /** A card's stream: blocks of [parBloc] samples at [cadenceReelle], each one's true end and its arrival on the PC. */
    class Flux(val fin: DoubleArray, val arrivee: LongArray, val parBloc: Int)

    companion object {
        const val REELLE = 23_998.9
        const val NOMINALE = 24_000.0
        const val LATENCE_MS = 8.0

        /**
         * Realistic arrivals: the driver hands the sound by periods of [periodeMs] (a block waits for the period that holds its
         * end), the thread wakes 0–3 ms after, and 1 % of the time the listeners before are held up to 40 ms (the blocks behind
         * then come in a burst, never before the one ahead).
         */
        fun flux(dureeS: Double, parBloc: Int = 512, cadenceReelle: Double = REELLE, periodeMs: Double = 10.0, graine: Long = 1L,
                 t0Ms: Double = 1_797_104_000_000.0): Flux {
            val r = java.util.Random(graine)
            val n = (dureeS * cadenceReelle / parBloc).toInt()
            val fin = DoubleArray(n); val arr = LongArray(n)
            var precedente = 0.0
            for (k in 0 until n) {
                fin[k] = t0Ms + (k + 1) * parBloc * 1000.0 / cadenceReelle
                val periode = ceil((fin[k] - t0Ms) / periodeMs) * periodeMs + t0Ms
                var a = periode + LATENCE_MS + 3.0 * r.nextDouble()
                if (r.nextDouble() < 0.01) a += 40.0 * r.nextDouble()
                a = maxOf(a, precedente + 0.05)
                precedente = a
                arr[k] = Math.round(a)
            }
            return Flux(fin, arr, parBloc)
        }
    }

    private class Ecarts(val l: List<Double>) {
        val moyenne = l.average()
        /** The largest distance to the mean: what a constant lateness (the slots' « calage ») cannot take out. */
        val pire = l.maxOf { abs(it - moyenne) }
        val creteACrete = l.max() - l.min()
        fun texte() = String.format(java.util.Locale.US, "écart max %.1f ms autour de la moyenne (crête à crête %.1f ms)", pire, creteACrete)
    }

    /**
     * Twenty minutes of FT4 slots (7.5 s): the instant of each slot's first sample (the one right after the block that crossed
     * the boundary), as each way of dating it gives it, against the truth.
     */
    @Test
    fun vingt_minutes_de_son_dates_a_quelques_ms_sans_gigue_ni_derive() {
        val f = flux(20 * 60.0)
        val h = HorlogeSon(NOMINALE)
        val ancienFt8 = ArrayList<Double>(); val ancienFt4 = ArrayList<Double>(); val compte = ArrayList<Double>(); val nouveau = ArrayList<Double>()
        val t0 = f.arrivee[0] - f.parBloc * 1000.0 / NOMINALE
        var numero = -1L
        for (k in f.fin.indices) {
            h.bloc(f.parBloc, f.arrivee[k])
            val n = f.arrivee[k] / 7_500L
            if (n == numero) continue
            val premiere = numero < 0
            numero = n
            // The next sample (the slot's first) was truly heard at the end of this block.
            val vrai = f.fin[k]
            if (premiere || vrai - f.fin[0] < 15_000.0) continue
            // Before, the second mode (FT8) and an FT4 slot without its lead-in: the boundary itself.
            ancienFt8 += n * 7_500.0 - vrai
            // Before, an FT4 slot with its lead-in: this one block's arrival.
            ancienFt4 += f.arrivee[k] - vrai
            // Counting the samples from the start at the nominal rate.
            compte += t0 + (k + 1) * f.parBloc * 1000.0 / NOMINALE - vrai
            nouveau += h.instantMs((k + 1L) * f.parBloc)!! - vrai
        }
        val a8 = Ecarts(ancienFt8); val a4 = Ecarts(ancienFt4); val c = Ecarts(compte); val nv = Ecarts(nouveau)
        println("${nouveau.size} tranches FT4 sur 20 min, blocs de 512 à 23 998,9 Hz réels :")
        println("  avant, FT8 et FT4 sans début : " + a8.texte())
        println("  avant, FT4 avec début : " + a4.texte())
        println("  échantillons comptés depuis le départ : " + c.texte())
        println("  après (HorlogeSon) : " + nv.texte() + String.format(java.util.Locale.US, ", cadence mesurée %.2f Hz", h.cadenceMesuree))
        assertTrue("before: a block's sawtooth", a8.creteACrete > 15.0)
        assertTrue("counting drifts", c.creteACrete > 50.0)
        assertTrue("after: a few ms, " + nv.texte(), nv.pire < 3.0)
        assertTrue("after: better than the one-block arrival", nv.pire < a4.pire / 2)
        assertEquals(REELLE, h.cadenceMesuree, 0.1)
        assertEquals(0, h.reprises)
    }

    @Test
    fun une_coupure_du_son_fait_repartir_l_horloge() {
        val f = flux(200.0)
        val h = HorlogeSon(NOMINALE)
        // 2 s of sound never handed (a cut too long to fill): the count is behind, the loop starts again from the next block.
        val trou = 3_000 until 3_094
        var index = 0L
        val avant = ArrayList<Double>()
        var pire = 0.0
        for (k in f.fin.indices) {
            if (k in trou) continue
            h.bloc(f.parBloc, f.arrivee[k]); index += f.parBloc
            val e = h.instantMs(index)!! - f.fin[k]
            if (k in 2_000 until trou.first) avant += e
            if (k > trou.last + 600) pire = maxOf(pire, abs(e - avant.average()))
        }
        assertEquals(1, h.reprises)
        assertTrue("back within a few ms ($pire)", pire < 4.0)
    }

    @Test
    fun avant_le_premier_bloc_rien() {
        val h = HorlogeSon(12_000.0)
        assertEquals(null, h.instantMs(0L))
        h.bloc(512, 10_000L)
        assertEquals(10_000.0, h.instantMs(512L)!!, 1e-9)
        assertEquals(10_000.0 - 512 * 1000.0 / 12_000.0, h.instantMs(0L)!!, 1e-9)
    }
}

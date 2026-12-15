/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import fr.f4ioz.satcombo.sdr.Fft
import kotlin.math.PI
import kotlin.math.cos

/**
 * The skimmer's one FFT, shared: the Brick2's wide I/Q (48 to 384 kHz) cut
 * into blocks of [n] points overlapping by half (overlap-save), each
 * transformed once. From that same transform:
 *
 * - **the spectrum** of every block (a Hann window applied in the
 *   frequency domain, three bins: free), for the detection of the traces
 *   and for the waterfall every client is sent;
 * - **every trace's narrow channel** at [DEBIT_CANAL] (3 kHz): the
 *   [N_CANAL] bins around it, shaped by a flat-topped mask (±70 Hz, edges
 *   to ±140 Hz), transformed back — a fast-convolution filter bank, one
 *   small inverse FFT per trace and block instead of a mixer and a filter
 *   at the full rate.
 *
 * The bins are [binHz] = 23.4375 Hz apart whatever the rate (the FFT's
 * size follows it: 2048 points at 48 kHz … 16384 at 384 kHz), a block
 * every 21.3 ms.
 */
class CanaliseurCw(val debit: Int) {
    val n: Int = Integer.highestOneBit((debit / BIN_HZ).toInt().coerceAtLeast(64))
    val binHz: Double = debit.toDouble() / n
    private val pas = n / 2
    private val re = DoubleArray(n)
    private val im = DoubleArray(n)
    private val histI = FloatArray(n)
    private val histQ = FloatArray(n)
    private var nHist = 0
    /** Blocks transformed. */
    var blocs = 0L; private set
    /** The last block's spectrum (dB, fftshifted: index 0 is −debit/2), Hann applied. */
    val spectreDb = FloatArray(n)

    private val masque = FloatArray(N_CANAL) { k ->
        val m = if (k < N_CANAL / 2) k else k - N_CANAL
        val a = kotlin.math.abs(m)
        when {
            a <= PLAT -> 1f
            a >= PLAT + BORD -> 0f
            else -> (0.5 + 0.5 * cos(PI * (a - PLAT) / BORD)).toFloat()
        }
    }
    private val cr = DoubleArray(N_CANAL)
    private val ci = DoubleArray(N_CANAL)

    /** The bin (0..n−1, unshifted) of [decalageHz] from the centre. */
    fun bin(decalageHz: Double): Int = Math.floorMod(Math.round(decalageHz / binHz).toInt(), n)

    /** Decimation from the radio's rate to the channel's. */
    val decimation: Int get() = n / N_CANAL

    /**
     * [m] complex samples ([iq] I, Q interleaved). For each block completed:
     * [bloc] (the spectrum is ready in [spectreDb], the channels may be
     * taken with [canal]).
     */
    fun echantillons(iq: FloatArray, m: Int, bloc: () -> Unit) {
        var i = 0
        while (i < m) {
            val k = minOf(m - i, n - nHist)
            for (j in 0 until k) { histI[nHist + j] = iq[2 * (i + j)]; histQ[nHist + j] = iq[2 * (i + j) + 1] }
            nHist += k; i += k
            if (nHist == n) {
                transforme()
                bloc()
                // Overlap-save: the newer half stays for the next block.
                System.arraycopy(histI, pas, histI, 0, pas); System.arraycopy(histQ, pas, histQ, 0, pas)
                nHist = pas
            }
        }
    }

    private fun transforme() {
        for (k in 0 until n) { re[k] = histI[k].toDouble(); im[k] = histQ[k].toDouble() }
        Fft.transform(re, im)
        blocs++
        // Hann by convolution in frequency: X[k] − (X[k−1] + X[k+1]) / 2, shifted so index 0 is the lowest frequency.
        val ref = 10.0 * kotlin.math.log10(n.toDouble() * n)
        for (k in 0 until n) {
            val a = (k + n - 1) % n; val b = (k + 1) % n
            val xr = re[k] - 0.5 * (re[a] + re[b]); val xi = im[k] - 0.5 * (im[a] + im[b])
            spectreDb[(k + n / 2) % n] = (10.0 * kotlin.math.log10(xr * xr + xi * xi + 1e-20) - ref).toFloat()
        }
    }

    /**
     * The channel at bin [k0] (unshifted) for the block just transformed:
     * [N_CANAL] / 2 new complex samples at [DEBIT_CANAL] into [sortie]
     * (I, Q interleaved, from 0), phase-continuous from block to block.
     */
    fun canal(k0: Int, sortie: FloatArray) {
        for (m in 0 until N_CANAL) {
            val src = Math.floorMod(k0 + (if (m < N_CANAL / 2) m else m - N_CANAL), n)
            val g = masque[m].toDouble()
            // Conjugated in: the inverse transform made with the forward one.
            cr[m] = re[src] * g; ci[m] = -im[src] * g
        }
        sortieCanal(k0, blocs, sortie)
    }

    /** The block just transformed, bins [deS] to [aS) (fftshifted), into [dest] (re, im interleaved): kept to be read again. */
    fun copie(deS: Int, aS: Int, dest: FloatArray) {
        for (s in deS until aS) { val k = (s + n / 2) % n; dest[2 * (s - deS)] = re[k].toFloat(); dest[2 * (s - deS) + 1] = im[k].toFloat() }
    }

    /**
     * The channel at bin [k0] (unshifted) from a block kept by [copie] ([spectre] from bin [deS], block number
     * [bloc]): what [canal] gave then, for a trace found after its first letters.
     */
    fun canal(k0: Int, spectre: FloatArray, deS: Int, bloc: Long, sortie: FloatArray) {
        for (m in 0 until N_CANAL) {
            val src = Math.floorMod(k0 + (if (m < N_CANAL / 2) m else m - N_CANAL), n)
            val s = (src + n / 2) % n - deS
            val g = masque[m].toDouble()
            if (s < 0 || 2 * s + 1 >= spectre.size) { cr[m] = 0.0; ci[m] = 0.0; continue }
            cr[m] = spectre[2 * s] * g; ci[m] = -spectre[2 * s + 1] * g
        }
        sortieCanal(k0, bloc, sortie)
    }

    private fun sortieCanal(k0: Int, bloc: Long, sortie: FloatArray) {
        Fft.transform(cr, ci)
        // Overlap-save keeps the second half; each block turns the bin's phase by π·k0 (hop of n/2).
        val signe = if ((k0.toLong() * bloc) and 1L == 1L) -1.0 else 1.0
        val norme = signe / n
        for (j in 0 until N_CANAL / 2) {
            val s = N_CANAL / 2 + j
            sortie[2 * j] = (cr[s] * norme).toFloat(); sortie[2 * j + 1] = (-ci[s] * norme).toFloat()
        }
    }

    companion object {
        /** The bins' spacing (Hz) at every rate. */
        const val BIN_HZ = 23.4375
        /** The channels' size: 128 bins, 3 kHz. */
        const val N_CANAL = 128
        const val DEBIT_CANAL = (N_CANAL * BIN_HZ).toInt()
        /** The mask: flat over ±[PLAT] bins, a raised cosine over [BORD] more. */
        const val PLAT = 3
        const val BORD = 3
    }
}

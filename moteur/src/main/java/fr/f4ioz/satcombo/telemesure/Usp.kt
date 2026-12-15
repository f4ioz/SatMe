/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.telemesure

import fr.f4ioz.satcombo.meteor.Convolutif
import fr.f4ioz.satcombo.meteor.Derandomise
import fr.f4ioz.satcombo.meteor.ReedSolomon

/**
 * **USP**, the Unified SPUTNIX Protocol (v1.04), as read from its published description: a frame is a 32-bit preamble, a 64-bit
 * synchronisation word (`5072F64B2D90B1F5`), a 64-bit code of the frame's kind (PLS), then the **coded part** — a block of 48 or
 * 223 bytes (a 2-byte EtherType and the data) followed by 32 Reed-Solomon bytes, **scrambled**, then **convolutionally coded** (the
 * CCSDS code, constraint 7, rate 1/2, the second symbol inverted). Nothing is sent but the coded part: no flags, no CRC (the
 * Reed-Solomon code is the integrity), and an AX.25 packet travels in it under the EtherType 08FF, a 2-byte little-endian length first.
 *
 * Everything the CCSDS standards define is the METEOR chain's: the scrambler ([Derandomise], x⁸+x⁷+x⁵+x³+1), the Viterbi decoder
 * ([Convolutif]) and the Reed-Solomon (255, 223) ([ReedSolomon]); a block shorter than 223 bytes is padded with zeros in front
 * for the code, and those zeros are not sent.
 *
 * The kind code (PLS) is not decoded: its matrix is not in the text. The two sizes it can announce (48 and 223 bytes) are tried in
 * turn, and the Reed-Solomon code says which was right.
 */
object Usp {
    /** The synchronisation word. */
    const val SYNC = 0x5072F64B2D90B1F5L
    /** Bit errors allowed in the word (the specification's advice: 13). */
    const val TOLERANCE = 13
    /** The two block sizes the PLS announces (bytes of the block before the 32 check bytes). */
    val BLOCS = intArrayOf(48, 223)
    private const val NPAR = 32
    private const val BITS_PLS = 64
    /** Coded bits after the PLS for a block of [n] bytes (plus a few to let the decoder finish). */
    private fun codes(n: Int) = 2 * (n + NPAR) * 8

    /** A frame read: the block (its first two bytes the EtherType), which size, how many bytes the Reed-Solomon code corrected. */
    class Trame(val bloc: ByteArray, val taille: Int, val corriges: Int) {
        val etherType: Int get() = ((bloc[0].toInt() and 0xFF) shl 8) or (bloc[1].toInt() and 0xFF)
        /** The AX.25 packet inside (EtherType 08FF, a little-endian length), or null. */
        fun ax25(): ByteArray? {
            if (etherType != 0x08FF || bloc.size < 4) return null
            val l = (bloc[2].toInt() and 0xFF) or ((bloc[3].toInt() and 0xFF) shl 8)
            return if (l in 15..bloc.size - 4) bloc.copyOfRange(4, 4 + l) else null
        }
    }

    /**
     * Reads the coded bits [bits] (hard, 0/1, after the PLS) as a block of [n] bytes: Viterbi, descrambling, Reed-Solomon. [g2Inverse]: the
     * second symbol of each pair was inverted by the transmitter. Null when the Reed-Solomon code does not close.
     */
    fun lisBloc(bits: IntArray, debut: Int, n: Int, g2Inverse: Boolean): Trame? {
        val info = (n + NPAR) * 8
        if (bits.size - debut < 2 * info) return null
        val v = Convolutif.Decodeur()
        for (i in 0 until info) {
            val a = if (bits[debut + 2 * i] == 1) 127 else -127
            var b = if (bits[debut + 2 * i + 1] == 1) 127 else -127
            if (g2Inverse) b = -b
            v.pas(a, b)
        }
        val sortie = IntArray(info + 8)
        val k = v.lis(sortie, 0, final = true)
        if (k < info) return null
        val octets = IntArray(n + NPAR)
        for (i in octets.indices) { var o = 0; for (j in 0 until 8) o = (o shl 1) or sortie[8 * i + j]; octets[i] = o xor (Derandomise.SEQUENCE[i % 255].toInt() and 0xFF) }
        // The code word: zeros in front (not sent), the block, the check bytes.
        val pad = ReedSolomon.N - (n + NPAR)
        val cw = IntArray(ReedSolomon.N)
        for (i in octets.indices) cw[pad + i] = octets[i]
        val c = ReedSolomon.corrige(cw)
        if (c < 0) return null
        for (i in 0 until pad) if (cw[i] != 0) return null
        return Trame(ByteArray(n) { cw[pad + it].toByte() }, n, c)
    }

    /** The coded bits of a block (for the tests and the test signals): Reed-Solomon, scrambling, convolution (second symbol inverted by [g2Inverse]). */
    fun codeBloc(bloc: ByteArray, g2Inverse: Boolean): IntArray {
        val n = bloc.size
        val pad = ReedSolomon.N - (n + NPAR)
        val donnees = IntArray(ReedSolomon.K); for (i in 0 until n) donnees[pad + i] = bloc[i].toInt() and 0xFF
        val controle = ReedSolomon.code(donnees)      // the 32 check bytes
        val envoye = IntArray(n + NPAR) { (if (it < n) (bloc[it].toInt() and 0xFF) else controle[it - n]) xor (Derandomise.SEQUENCE[it % 255].toInt() and 0xFF) }
        val bits = IntArray(envoye.size * 8) { (envoye[it / 8] shr (7 - it % 8)) and 1 }
        val sortie = IntArray(2 * bits.size)
        Convolutif.code(bits, sortie)
        if (g2Inverse) for (i in 0 until bits.size) sortie[2 * i + 1] = sortie[2 * i + 1] xor 1
        return sortie
    }

    /** The bits of a whole frame as sent after the preamble: the word, a PLS of 64 bits (any here), the coded part. */
    fun trameBits(bloc: ByteArray, g2Inverse: Boolean = true): IntArray {
        val sync = IntArray(64) { ((SYNC ushr (63 - it)) and 1L).toInt() }
        val pls = IntArray(BITS_PLS) { (it * 7 + 3) % 5 % 2 }
        return sync + pls + codeBloc(bloc, g2Inverse)
    }

    /**
     * Finds the frames in a stream of line bits (NRZ, as the demodulator slices them): the word searched in both polarities, the PLS
     * skipped, the coded part read at each size and with the second symbol inverted or not; a frame goes to [surTrame] when its
     * Reed-Solomon code closes.
     */
    class Deframeur(private val surTrame: (Trame) -> Unit) {
        private class Lecture(val inverse: Boolean) { var reg = 0L; var n = -1; val bits = IntArray(BITS_PLS + codes(BLOCS.last()) + 64) }
        private val lectures = listOf(Lecture(false), Lecture(true))
        var trames = 0; private set
        /** Words found whose coded part did not close (noise, or a frame that is not USP's). */
        var echecs = 0; private set
        /** The last reading's sizes tried, for the diagnosis. */
        var dernierEssai = ""; private set

        fun bit(b: Int) { for (l in lectures) lis(l, if (l.inverse) b xor 1 else b) }

        private fun lis(l: Lecture, x: Int) {
            if (l.n < 0) {
                l.reg = (l.reg shl 1) or x.toLong()
                if (java.lang.Long.bitCount(l.reg xor SYNC) <= TOLERANCE) { l.n = 0 }
                return
            }
            l.bits[l.n++] = x
            for (taille in BLOCS) {
                if (l.n != BITS_PLS + codes(taille) + 24) continue
                for (inv in booleanArrayOf(true, false)) {
                    val t = lisBloc(l.bits, BITS_PLS, taille, inv)
                    if (t != null) { trames++; l.n = -1; l.reg = 0L; surTrame(t); return }
                }
                dernierEssai = "bloc $taille"
                if (taille == BLOCS.last()) { echecs++; l.n = -1; l.reg = 0L }
                return
            }
            if (l.n >= l.bits.size) { echecs++; l.n = -1; l.reg = 0L }
        }
    }
}

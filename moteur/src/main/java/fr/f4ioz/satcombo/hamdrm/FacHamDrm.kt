/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

/**
 * The HamDRM FAC block: 48 bits (40 data + CRC-8), coded like the standard's
 * FAC (rate 3/5 on every bit, 4-QAM, interleaver t = 21, PRBS) but on 45
 * cells instead of 65, with its own fields.
 *
 * Field layout (measured on three recordings, meaning confirmed by reading
 * how the amateur programs fill it; the standard's §6.3 layout does not apply):
 *  - bits 0-1  identity in the super frame: 11 first, 01 middle, 10 last;
 *  - bit 2     spectrum occupancy (1 = 2.5 kHz, 0 = 2.3 kHz);
 *  - bit 3     MSC cell interleaving: 0 long (5 frames), 1 short;
 *  - bit 4     MSC constellation: 0 = 64-QAM, 1 = 16-QAM (4-QAM if bit 9 is 1);
 *  - bit 5     protection level (0 or 1, tables 30/32 of the standard);
 *  - bit 6     1 = data service (always so for images), 0 = audio;
 *  - bits 7-8  packet id of the data stream;
 *  - bit 9     extended MSC mode: with bit 4 = 1, 4-QAM;
 *  - bits 10-30 three 7-bit ASCII characters of the callsign (first frame:
 *              characters 1-3, middle: 4-6, last: 7-9);
 *  - bits 31-39 not set by the senders (seen 0 or 010010 in the last six:
 *              leftovers of the sender's buffer, ignored);
 *  - bits 40-47 CRC-8 over bits 0-39.
 * The robustness mode is not in the FAC: it comes from the guard interval.
 * (Lot 1 read bits 3-4 as the mode: it was the interleaving and constellation.)
 */
data class FacHamDrm(val bits: IntArray) {
    val identite get() = val2(0, 2)
    val occupation get() = bits[2]
    val entrelacementLong get() = bits[3] == 0
    /** 64, 16 or 4. */
    val qam get() = if (bits[4] == 0) 64 else if (bits[9] == 1) 4 else 16
    val protection get() = bits[5]
    val donnees get() = bits[6] == 1
    val idPaquet get() = val2(7, 2)
    val reserve5a9 get() = val2(5, 5)
    val fin31a33 get() = val2(31, 3)
    val fin34a39 get() = val2(34, 6)

    /** Position of this block's characters in the callsign: 0, 3 or 6. */
    val rangIndicatif get() = when (identite) { 3, 0 -> 0; 1 -> 3; else -> 6 }

    /** The three characters carried (NUL kept as '\u0000'). */
    val caracteres: String get() = String(CharArray(3) { i -> val2(10 + 7 * i, 7).toChar() })

    fun texteBits(): String = bits.joinToString("") { it.toString() }

    private fun val2(debut: Int, n: Int): Int { var v = 0; for (i in debut until debut + n) v = (v shl 1) or bits[i]; return v }

    override fun equals(other: Any?) = other is FacHamDrm && bits.contentEquals(other.bits)
    override fun hashCode() = bits.contentHashCode()

    companion object {
        /**
         * Decodes the 45 FAC cells, already equalised, with their channel
         * weight (|H|², for soft decisions). Null if the CRC fails.
         */
        fun decode(re: FloatArray, im: FloatArray, poids: FloatArray): FacHamDrm? {
            val n = TablesHamDrm.CELLULES_FAC
            val y = FloatArray(2 * n)
            for (i in 0 until n) { y[2 * i] = re[i] * poids[i]; y[2 * i + 1] = im[i] * poids[i] }
            val p = CodageDrm.permutation(2 * n, 21)
            val v = FloatArray(2 * n)
            for (i in 0 until 2 * n) v[p[i]] = y[i]
            val b = CodageDrm.viterbi(v, TablesHamDrm.BITS_FAC, CodageDrm.R3_5)
            val pr = CodageDrm.prbs(b.size)
            for (i in b.indices) b[i] = b[i] xor pr[i]
            var crc = 0
            for (i in 40 until 48) crc = (crc shl 1) or b[i]
            return if (CodageDrm.crc8(b, 0, 40) == crc) FacHamDrm(b) else null
        }

        /**
         * The 45 4-QAM cells (I, Q interleaved, ±1) a block gives: used to
         * measure the error once a block is decoded, and by the sender.
         */
        fun cellules(fac: IntArray): IntArray {
            val pr = CodageDrm.prbs(fac.size)
            val u = IntArray(fac.size) { fac[it] xor pr[it] }
            val v = CodageDrm.code(u, CodageDrm.R3_5)
            val p = CodageDrm.permutation(v.size, 21)
            return IntArray(v.size) { 1 - 2 * v[p[it]] }
        }

        /**
         * Sending side: the 40 data bits of transmitted frame [n] (identity
         * 11, 01, 10 in turn from the first frame), with the MSC settings and
         * the three characters of [indicatif] (9 at most, 7-bit ASCII) this
         * frame carries; bits 31-39 at zero.
         */
        fun donneesEmission(n: Int, r: ReglageMsc, indicatif: String, idPaquet: Int = 0): IntArray {
            val b = IntArray(40)
            val id = intArrayOf(3, 1, 2)[n % 3]
            b[0] = id shr 1; b[1] = id and 1
            b[2] = r.occupation
            b[3] = if (r.entrelacementLong) 0 else 1
            b[4] = if (r.qam == 64) 0 else 1
            b[5] = r.protection
            b[6] = 1
            b[7] = (idPaquet shr 1) and 1; b[8] = idPaquet and 1
            b[9] = if (r.qam == 4) 1 else 0
            val rang = 3 * (n % 3)
            for (i in 0 until 3) {
                val c = indicatif.getOrElse(rang + i) { '\u0000' }.code.let { if (it > 127) '?'.code else it }
                for (j in 0 until 7) b[10 + 7 * i + j] = (c shr (6 - j)) and 1
            }
            return b
        }

        /** Builds a 48-bit block from 40 data bits by appending the CRC. */
        fun avecCrc(donnees: IntArray): IntArray {
            require(donnees.size == 40)
            val c = CodageDrm.crc8(donnees)
            return donnees + IntArray(8) { (c shr (7 - it)) and 1 }
        }
    }
}

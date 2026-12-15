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
 * Channel coding blocks of DRM (ETSI ES 201 980 V4.3.1), written from the
 * standard's text: bit interleaver (§7.3.3), energy dispersal PRBS (§7.2.2),
 * CRC (annex D), mother convolutional code 1/6 with puncturing (§7.3.2,
 * table 27) and its soft Viterbi decoder.
 *
 * [code] serves both the receiver (re-encoding a decoded block to measure
 * the link quality) and the sender ([EmetteurHamDrm]).
 */
object CodageDrm {

    /**
     * Bit interleaver permutation Π(i) of §7.3.3 for [xin] elements and the
     * multiplier [t] (21 for 4-QAM). Output element i is input element Π(i).
     */
    fun permutation(xin: Int, t: Int): IntArray {
        var s = 1
        while (s < xin) s = s shl 1
        val q = s / 4 - 1
        val p = IntArray(xin)
        for (i in 1 until xin) {
            var v = (t * p[i - 1] + q) % s
            while (v >= xin) v = (t * v + q) % s
            p[i] = v
        }
        return p
    }

    /** The PRBS of §7.2.2 (X^9 + X^5 + 1, register all ones), [n] bits. */
    fun prbs(n: Int): IntArray {
        var r = 0x1FF
        return IntArray(n) {
            val b = ((r shr 4) xor (r shr 8)) and 1
            r = ((r shl 1) or b) and 0x1FF
            b
        }
    }

    /** CRC-8 of annex D (x^8 + x^4 + x^3 + x^2 + 1, register all ones, result inverted). */
    fun crc8(bits: IntArray, debut: Int = 0, n: Int = bits.size): Int {
        var reg = 0xFF
        for (i in debut until debut + n) {
            val fb = ((reg shr 7) and 1) xor bits[i]
            reg = (reg shl 1) and 0xFF
            if (fb != 0) reg = reg xor 0x1D
        }
        return reg xor 0xFF
    }

    /** Generators of the mother code, octal 133, 171, 145, 133, 171, 145 (§7.3.2). */
    private val GEN = intArrayOf(0x5B, 0x79, 0x65, 0x5B, 0x79, 0x65)

    /**
     * The six mother-code outputs for input [b] from [etat] (the six
     * previous bits, a(i-1) in bit 5 … a(i-6) in bit 0), packed b0 in bit 0.
     */
    private val SORTIES = IntArray(128) { idx ->
        val reg = idx // bit 6 = a(i), bits 5..0 = a(i-1)..a(i-6)
        var o = 0
        for (j in 0 until 6) o = o or ((Integer.bitCount(reg and GEN[j]) and 1) shl j)
        o
    }

    /**
     * A puncturing pattern of table 27: for each of the six outputs, a
     * string of 0/1 over the period. Example rate 3/5: B0 "111", B1 "101".
     */
    class Poinconnage(vararg lignes: String) {
        val periode = lignes[0].length
        /** For each position in the period, the outputs kept, in order b0..b5. */
        val gardes: Array<IntArray> = Array(periode) { i ->
            (0 until 6).filter { j -> j < lignes.size && lignes[j][i] == '1' }.toIntArray()
        }
        /** Rate numerator (input bits per period) and denominator (output bits). */
        val rx get() = periode
        val ry get() = gardes.sumOf { it.size }
        fun bitsPour(nEntree: Int): Int = (0 until nEntree).sumOf { gardes[it % periode].size }
    }

    /** Rate 3/5, the FAC's (table 39, pattern from table 27). */
    val R3_5 = Poinconnage("111", "101")

    /** Table 27, the rates the MSC uses (B0, B1, B2, B3 rows; B4/B5 never kept). */
    val R1_4 = Poinconnage("1", "1", "1", "1")
    val R3_10 = Poinconnage("111", "111", "111", "100")
    val R1_3 = Poinconnage("1", "1", "1")
    val R4_11 = Poinconnage("1111", "1111", "1110")
    val R2_5 = Poinconnage("11", "11", "10")
    val R1_2 = Poinconnage("1", "1")
    val R4_7 = Poinconnage("1111", "1010", "0100")
    val R2_3 = Poinconnage("11", "10")
    val R8_11 = Poinconnage("11111111", "10010010")
    val R3_4 = Poinconnage("111", "100")
    val R4_5 = Poinconnage("1111", "1000")
    val R7_8 = Poinconnage("1111111", "1000000")
    val R8_9 = Poinconnage("11111111", "10000000")

    /**
     * Table 28: puncturing of the six tail bits for the index [rp] (0..11).
     * B0 and B1 are always sent; B2 and B3 per this table.
     */
    fun queue(rp: Int): Poinconnage {
        val b2 = arrayOf("000000", "100000", "100100", "110100", "110110", "111110", "111111")
        val b3 = arrayOf("100000", "100100", "110100", "110101", "111101")
        require(rp in 0..11)
        return Poinconnage("111111", "111111", b2[minOf(rp, 6)], if (rp < 7) "000000" else b3[rp - 7])
    }

    /**
     * MSC/SDC layout of one level (§7.3.2): [n2] cells (2·n2 coded bits),
     * rate [p]. Returns the information bit count M = RX·⌊(2N−12)/RY⌋ and,
     * for each of the M + 6 encoder inputs, the outputs kept.
     */
    fun niveau(n2: Int, p: Poinconnage): Pair<Int, Array<IntArray>> {
        val q = (2 * n2 - 12) / p.ry
        val m = p.rx * q
        val rp = (2 * n2 - 12) - p.ry * q
        val t = queue(rp)
        val g = Array(m + 6) { i -> if (i < m) p.gardes[i % p.periode] else t.gardes[i - m] }
        return m to g
    }

    /** Every input bit with [p] applied, tail included (the FAC's way). */
    fun gardesUniformes(nInfo: Int, p: Poinconnage): Array<IntArray> = Array(nInfo + 6) { p.gardes[it % p.periode] }

    /**
     * Encodes [bits] followed by six zero tail bits with the mother code and
     * [p] applied to every bit (as the FAC does, §7.3.2).
     */
    fun code(bits: IntArray, p: Poinconnage): IntArray = code(bits, gardesUniformes(bits.size, p))

    /** Encodes [bits] + six zero tail bits keeping, for input i, the outputs [gardes] (i). */
    fun code(bits: IntArray, gardes: Array<IntArray>): IntArray {
        val n = bits.size + 6
        val out = IntArray((0 until n).sumOf { gardes[it].size })
        var etat = 0; var o = 0
        for (i in 0 until n) {
            val b = if (i < bits.size) bits[i] else 0
            val s = SORTIES[(b shl 6) or etat]
            for (j in gardes[i]) out[o++] = (s shr j) and 1
            etat = (etat shr 1) or (b shl 5)
        }
        return out
    }

    /** CRC-16 of annex D (x^16 + x^12 + x^5 + 1, register all ones, result inverted), over bytes. */
    fun crc16(octets: ByteArray, debut: Int, n: Int): Int {
        var reg = 0xFFFF
        for (i in debut until debut + n) {
            val v = octets[i].toInt() and 0xFF
            for (j in 7 downTo 0) {
                val fb = ((reg shr 15) and 1) xor ((v shr j) and 1)
                reg = (reg shl 1) and 0xFFFF
                if (fb != 0) reg = reg xor 0x1021
            }
        }
        return reg xor 0xFFFF
    }

    /** True if the last two bytes of [octets] (from [debut], [n] bytes in all) are its CRC-16. */
    fun crc16Bon(octets: ByteArray, debut: Int = 0, n: Int = octets.size - debut): Boolean {
        if (n < 3) return false
        val c = crc16(octets, debut, n - 2)
        val lu = ((octets[debut + n - 2].toInt() and 0xFF) shl 8) or (octets[debut + n - 1].toInt() and 0xFF)
        return c == lu
    }

    /**
     * Soft Viterbi over a whole block that ends in the zero state.
     * [llr] are the received coded bits in transmitted order, positive for
     * a 0, negative for a 1 (0 = erased). Returns the [nInfo] information
     * bits (the six tail bits are dropped).
     */
    fun viterbi(llr: FloatArray, nInfo: Int, p: Poinconnage): IntArray = viterbi(llr, nInfo, gardesUniformes(nInfo, p))

    /** Same, input bit i having kept the outputs [gardes] (i) (MSC: rate pattern then tail pattern). */
    fun viterbi(llr: FloatArray, nInfo: Int, gardes: Array<IntArray>): IntArray {
        val n = nInfo + 6
        val total = (0 until n).sumOf { gardes[it].size }
        require(llr.size >= total) { "trop peu de bits : ${llr.size} < $total" }
        val inf = Float.MAX_VALUE / 4
        var met = FloatArray(64) { inf }; met[0] = 0f
        var nouv = FloatArray(64)
        val choix = Array(n) { ByteArray(64) }
        val bm = FloatArray(64)
        var pos = 0
        for (i in 0 until n) {
            val g = gardes[i]
            // Branch metric of every 6-bit output word (only the kept outputs count).
            for (o in 0 until 64) {
                var v = 0f
                for (u in g.indices) { val l = llr[pos + u]; v += if ((o shr g[u]) and 1 == 0) -l else l }
                bm[o] = v
            }
            nouv.fill(inf)
            val c = choix[i]
            val bMax = if (i >= nInfo) 0 else 1   // tail: zeros only
            for (e in 0 until 64) {
                val m = met[e]
                if (m >= inf) continue
                for (b in 0..bMax) {
                    val cout = m + bm[SORTIES[(b shl 6) or e]]
                    val ns = (e shr 1) or (b shl 5)
                    if (cout < nouv[ns]) { nouv[ns] = cout; c[ns] = (e and 1).toByte() }
                }
            }
            pos += g.size
            var mn = inf; for (v in nouv) if (v < mn) mn = v
            for (k in 0 until 64) if (nouv[k] < inf) nouv[k] -= mn
            val t = met; met = nouv; nouv = t
        }
        // Trace back from state 0.
        val res = IntArray(n)
        var e = 0
        for (i in n - 1 downTo 0) {
            res[i] = (e shr 5) and 1
            e = ((e shl 1) and 0x3F) or choix[i][e].toInt()
        }
        return res.copyOf(nInfo)
    }
}

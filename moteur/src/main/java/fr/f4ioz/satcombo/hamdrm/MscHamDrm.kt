/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

import kotlin.math.sqrt

/**
 * The MSC settings of a HamDRM transmission, as the FAC gives them.
 * HamDRM always uses one protection level (EEP, N1 = 0, §7.2.1.1) and one
 * data stream in packet mode; no SDC.
 */
data class ReglageMsc(
    val mode: ModeHamDrm,
    val occupation: Int,
    /** 4, 16 or 64. */
    val qam: Int,
    val protection: Int,
    val entrelacementLong: Boolean,
) {
    val texte get() = "$mode/${if (occupation == 1) "2,5" else "2,3"} kHz/QAM$qam/PL$protection/${if (entrelacementLong) "long" else "court"}"

    companion object {
        fun de(fac: FacHamDrm, mode: ModeHamDrm) =
            ReglageMsc(mode, fac.occupation, fac.qam, fac.protection, fac.entrelacementLong)
    }
}

/**
 * MSC decoding, written from ETSI ES 201 980 V4.3.1: cell deinterleaving
 * (§7.6, short or long with D = 5), demapping (§7.4, figures 26/29/30),
 * multilevel decoding (§7.3.1, one Viterbi per level, decided one level after
 * the other: multistage decoding), bit deinterleaving (§7.3.3.3), punctured
 * Viterbi with the tail pattern (§7.3.2, tables 27/28), energy dispersal
 * (§7.2.2). Out comes one multiplex frame of bytes: in HamDRM it is one packet
 * (header, data, CRC-16) per 400 ms frame.
 */
class MscHamDrm(val reglage: ReglageMsc, val iterations: Int = 1) {

    val cellules: List<Pair<Int, Int>> = TablesHamDrm.cellulesMsc(reglage.mode, reglage.occupation)
    val nMux = cellules.size

    /** Levels of the multilevel code: 1 (4-QAM), 2 (16-QAM) or 3 (64-QAM). */
    val niveaux = when (reglage.qam) { 4 -> 1; 16 -> 2; else -> 3 }

    /** Code rate per level (tables 29 to 32 of the standard, protection 0/1). */
    private val taux: List<CodageDrm.Poinconnage> = when (reglage.qam) {
        64 -> if (reglage.protection == 0) listOf(CodageDrm.R1_4, CodageDrm.R1_2, CodageDrm.R3_4)
              else listOf(CodageDrm.R1_3, CodageDrm.R2_3, CodageDrm.R4_5)
        16 -> if (reglage.protection == 0) listOf(CodageDrm.R1_3, CodageDrm.R2_3)
              else listOf(CodageDrm.R1_2, CodageDrm.R3_4)
        // 4-QAM is not in the standard for modes A/B (only for E, table 29).
        // HamDRM uses rate 3/5 whatever the protection bit: the frame sizes the
        // amateur receivers use (768/837 bits in A, 537/627 in B) are exactly
        // 3·⌊(2·N_MUX − 12)/5⌋ with our N_MUX. Not yet seen on a recording.
        else -> listOf(CodageDrm.R3_5)
    }

    /** Bit interleaver multiplier per level, 0 for none (§7.3.3). */
    internal val tBits: IntArray = when (niveaux) { 1 -> intArrayOf(21); 2 -> intArrayOf(13, 21); else -> intArrayOf(0, 13, 21) }

    internal val disposition = taux.map { CodageDrm.niveau(nMux, it) }
    /** Information bits per level, and L_MUX. */
    val bitsNiveau = disposition.map { it.first }
    val lMux = bitsNiveau.sum()
    val octetsParTrame = lMux / 8

    internal val permBits = tBits.map { if (it == 0) null else CodageDrm.permutation(2 * nMux, it) }
    /** Cell interleaver Π (§7.6, t0 = 5). */
    val permCellules = CodageDrm.permutation(nMux, 5)
    internal val prbs = CodageDrm.prbs(lMux)

    internal val pas = 1 shl niveaux
    private val a = (1 / sqrt(when (reglage.qam) { 4 -> 2.0; 16 -> 10.0; else -> 42.0 })).toFloat()
    /** Amplitude on one axis of the point whose level bits make [v] (b0 = bit 0). */
    internal fun niveauAxe(v: Int) = (pas - 1 - 2 * v) * a

    /** The frame Γ(i) that cell i of a sent frame comes from: 0 (short) or i mod 5 back (long). */
    fun retard(i: Int) = if (reglage.entrelacementLong) i % 5 else 0
    val profondeur get() = if (reglage.entrelacementLong) 5 else 1

    /**
     * Every multiplex frame whose cells all lie in the [re]/[im]/[poids]
     * frames as sent (N_MUX cells each, in map order): cell deinterleaving
     * (sent frame m + Γ(i), position i, holds cell Π(i) of multiplex frame m),
     * then [decode].
     */
    fun decodeTrames(re: Array<FloatArray>, im: Array<FloatArray>, poids: Array<FloatArray>): List<Trame> {
        val nt = re.size
        if (nMux == 0 || nt < profondeur) return emptyList()
        val zr = FloatArray(nMux); val zi = FloatArray(nMux); val zw = FloatArray(nMux)
        return (0..nt - profondeur).map { m ->
            for (i in 0 until nMux) {
                val t = m + retard(i); val j = permCellules[i]
                zr[j] = re[t][i]; zi[j] = im[t][i]; zw[j] = poids[t][i]
            }
            decode(zr, zi, zw)
        }
    }

    /**
     * Sending side (the sender, [EmetteurHamDrm]): the N_MUX cells (re, im)
     * of one multiplex frame carrying [octets] (zeros after them): energy
     * dispersal, one punctured convolutional code per level, bit interleaving,
     * mapping (§7.2.2, §7.3, §7.4), the inverse of [decode].
     */
    fun code(octets: ByteArray): Pair<FloatArray, FloatArray> {
        val u = IntArray(lMux) { i -> if (i / 8 < octets.size) (octets[i / 8].toInt() shr (7 - i % 8)) and 1 else 0 }
        for (i in u.indices) u[i] = u[i] xor prbs[i]
        val val2 = IntArray(2 * nMux)
        var o = 0
        for (lv in 0 until niveaux) {
            val (m, gardes) = disposition[lv]
            val v = CodageDrm.code(u.copyOfRange(o, o + m), gardes)
            o += m
            val pb = permBits[lv]
            for (i in 0 until 2 * nMux) if ((if (pb == null) v[i] else v[pb[i]]) == 1) val2[i] = val2[i] or (1 shl lv)
        }
        return FloatArray(nMux) { niveauAxe(val2[2 * it]) } to FloatArray(nMux) { niveauAxe(val2[2 * it + 1]) }
    }

    /**
     * Cell interleaving over the frames (§7.6), sending side: sent frame n,
     * position i, carries cell Π(i) of multiplex frame n − Γ(i); [trame] (m)
     * gives multiplex frame m (any m, also negative or past the end: the
     * caller decides what fills the edges).
     */
    fun entrelace(n: Int, trame: (Int) -> Pair<FloatArray, FloatArray>): Pair<FloatArray, FloatArray> {
        val re = FloatArray(nMux); val im = FloatArray(nMux)
        val cache = HashMap<Int, Pair<FloatArray, FloatArray>>()
        for (i in 0 until nMux) {
            val src = cache.getOrPut(n - retard(i)) { trame(n - retard(i)) }
            re[i] = src.first[permCellules[i]]; im[i] = src.second[permCellules[i]]
        }
        return re to im
    }

    /** One decoded multiplex frame. */
    class Trame(val octets: ByteArray, val crcBon: Boolean, val erreursCanal: Int, val bitsCanal: Int)

    /**
     * Decodes one multiplex frame from its N_MUX cells already put back in
     * order (cell deinterleaving done) and equalised, [poids] = channel
     * power (0 = erased).
     */
    fun decode(re: FloatArray, im: FloatArray, poids: FloatArray): Trame {
        val n = nMux
        // Mean power to 1 (the equaliser already does most of it).
        var p = 0.0; var w = 0.0
        for (i in 0 until n) if (poids[i] > 0) { p += (re[i] * re[i] + im[i] * im[i]) * poids[i]; w += poids[i] }
        val g = if (p > 0) sqrt(w / p).toFloat() else 1f
        val axe = FloatArray(2 * n) { if (it % 2 == 0) re[it / 2] * g else im[it / 2] * g }
        val connus = IntArray(2 * n)  // decided level bits per axis value, b0 in bit 0
        val llr = FloatArray(2 * n)
        val infos = arrayOfNulls<IntArray>(niveaux)
        var erreurs = 0; var total = 0
        // Multistage decoding; with [iterations] > 0, every level is decoded
        // again knowing the others (§7.3.1: "straightforwardly or iteratively").
        val passes = if (niveaux == 1) 1 else 1 + iterations
        for (passe in 0 until passes) for (lv in 0 until niveaux) {
            val masqueAutres = if (passe == 0) (1 shl lv) - 1 else (pas - 1) and (1 shl lv).inv()
            // Soft bits of this level given the levels already decided (max-log).
            for (j in 0 until 2 * n) {
                val wj = poids[j / 2]
                if (wj <= 0f) { llr[j] = 0f; continue }
                val fixes = connus[j] and masqueAutres
                var d0 = Float.MAX_VALUE; var d1 = Float.MAX_VALUE
                for (v in 0 until pas) {
                    if (v and masqueAutres != fixes) continue
                    val e = axe[j] - niveauAxe(v)
                    if (v and (1 shl lv) == 0) { if (e * e < d0) d0 = e * e } else if (e * e < d1) d1 = e * e
                }
                llr[j] = (d1 - d0) * wj
            }
            // Bit deinterleaving: y(i) = v(Π(i)).
            val pb = permBits[lv]
            val code = if (pb == null) llr.copyOf() else FloatArray(2 * n).also { c -> for (i in 0 until 2 * n) c[pb[i]] = llr[i] }
            val (m, gardes) = disposition[lv]
            val x = CodageDrm.viterbi(code, m, gardes)
            infos[lv] = x
            // Re-encode to know this level's bits on every cell.
            val v = CodageDrm.code(x, gardes)
            val bitLv = 1 shl lv
            val dernier = passe == passes - 1
            for (i in 0 until 2 * n) {
                val bit = if (pb == null) v[i] else v[pb[i]]
                connus[i] = if (bit == 1) connus[i] or bitLv else connus[i] and bitLv.inv()
                if (dernier && poids[i / 2] > 0f) { total++; if ((llr[i] < 0) != (bit == 1) && llr[i] != 0f) erreurs++ }
            }
        }
        // Levels end to end (EEP: x0 then x1 then x2), energy dispersal off.
        val u = IntArray(lMux)
        var o = 0
        for (x in infos) for (b in x!!) { u[o] = b xor prbs[o]; o++ }
        val oct = ByteArray(octetsParTrame) { k ->
            var v = 0; for (j in 0 until 8) v = (v shl 1) or u[8 * k + j]; v.toByte()
        }
        return Trame(oct, CodageDrm.crc16Bon(oct), erreurs, total)
    }
}

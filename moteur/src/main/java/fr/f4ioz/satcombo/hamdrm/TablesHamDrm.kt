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
 * The HamDRM grid at 12 kHz: what comes from the DRM standard (ETSI ES 201 980
 * V4.3.1) and what was measured on real recordings because HamDRM differs.
 *
 * Provenance, one line per table (see RAPPORT-HAMDRM-LOT1.md):
 * - Tu, Tg, 15 symbols per 400 ms frame: table 47 of the standard (A, B).
 * - Gain reference positions and phases: §8.4.4 (table 58, x/y/k0 of table
 *   60, W/Z/Q matrices of §8.4.4.3.2-3); checked on the recordings with the
 *   HamDRM carrier numbers (k counted from the HamDRM DC, ≈ 350 Hz audio).
 * - Frequency references: MEASURED. HamDRM puts them at half the standard's
 *   frequencies (375, 1125, 1500 Hz from DC: k = 9/27/36 in A, 8/24/32 in B)
 *   with the standard's phases of table 52.
 * - Carrier span: MEASURED for A 2.5 kHz (k 2..58) and B 2.3 kHz (k 1..45);
 *   the other two are the published carrier counts (A 53, B 51), unverified.
 * - FAC cells: 45 cells, none of the standard's tables 62/63. A measured on
 *   the recordings; B measured, then corrected by two cells (see FAC_B).
 * - Time references (symbol 0): carriers of the HamDRM variant, as the
 *   receivers of the amateur world use them (read in QSSTV/RXAMADRM to
 *   understand the format, list re-typed and checked on the recordings:
 *   their cells keep a fixed phase from one frame to the next).
 * - MSC cells: every cell of the frame that is not a pilot, a FAC cell or the
 *   DC carrier, symbol by symbol, carrier by carrier (§7.7 of the standard;
 *   HamDRM has no SDC, so no symbol is set aside for it).
 */
enum class ModeHamDrm(
    val tu: Int, val tg: Int,
    val x: Int, val y: Int, val k0: Int,
    val pilotesFreq: IntArray, val phasesFreq: IntArray,
    private val w: Array<IntArray>, private val z: Array<IntArray>, private val q: Int,
) {
    A(288, 32, 4, 5, 2, intArrayOf(9, 27, 36), intArrayOf(205, 836, 215),
        arrayOf(intArrayOf(228, 341, 455), intArrayOf(455, 569, 683), intArrayOf(683, 796, 910), intArrayOf(910, 0, 114), intArrayOf(114, 228, 341)),
        arrayOf(intArrayOf(0, 81, 248), intArrayOf(18, 106, 106), intArrayOf(122, 116, 31), intArrayOf(129, 129, 39), intArrayOf(33, 32, 111)), 36),
    B(256, 64, 2, 3, 1, intArrayOf(8, 24, 32), intArrayOf(331, 651, 555),
        arrayOf(intArrayOf(512, 0, 512, 0, 512), intArrayOf(0, 512, 0, 512, 0), intArrayOf(512, 0, 512, 0, 512)),
        arrayOf(intArrayOf(0, 57, 164, 64, 12), intArrayOf(168, 255, 161, 106, 118), intArrayOf(25, 232, 132, 233, 38)), 12);

    val ts get() = tu + tg
    /** Carrier spacing, Hz. */
    val ecart get() = TablesHamDrm.FE.toDouble() / tu

    /** True if (s, k) is a gain reference (table 58), inside [kmin]..[kmax]. */
    fun estGain(s: Int, k: Int, kmin: Int, kmax: Int): Boolean =
        k in kmin..kmax && Math.floorMod(k - k0 - x * (s % y), x * y) == 0

    /** Phase index (1024ths) of the gain reference (s, k), §8.4.4.3.1. */
    fun phaseGain(s: Int, k: Int): Int {
        val n = s % y; val m = s / y
        val p = (k - k0 - n * x) / (x * y)
        return Math.floorMod(4 * z[n][m] + p * w[n][m] + p * p * (1 + s) * q, 1024)
    }

    /** Phase of the frequency reference on carrier [k], or -1. */
    fun phaseFreq(k: Int): Int { val i = pilotesFreq.indexOf(k); return if (i < 0) -1 else phasesFreq[i] }

    /** Carriers of the time references in symbol 0 of every frame. */
    val pilotesTemps: IntArray get() = when (this) {
        A -> intArrayOf(6, 7, 11, 12, 15, 16, 23, 29, 30, 33, 34, 38, 39, 41, 45, 46)
        B -> intArrayOf(6, 10, 11, 14, 17, 18, 27, 28, 30, 33, 34, 38, 40, 41, 44)
    }
}

object TablesHamDrm {
    /** Working rate. */
    const val FE = 12000
    const val SYMBOLES = 15
    const val CELLULES_FAC = 45
    const val BITS_FAC = 48

    /**
     * Phase (1024ths) of the time reference on carrier [k] of symbol 0, or -1.
     * MEASURED on the recordings (HamDrmMesurePilotesTest, within ±6/1024):
     * the standard's phases of tables 53 (A) and 54 (B) taken in order and
     * put on the HamDRM carriers of [ModeHamDrm.pilotesTemps] (B skips the
     * second 460 of table 54), as the amateur senders do.
     */
    fun phaseTemps(mode: ModeHamDrm, k: Int): Int {
        val i = mode.pilotesTemps.indexOf(k)
        return if (i < 0) -1 else PHASES_TEMPS.getValue(mode)[i]
    }

    private val PHASES_TEMPS = mapOf(
        ModeHamDrm.A to intArrayOf(973, 205, 717, 264, 357, 357, 952, 440, 856, 88, 88, 68, 836, 836, 836, 1008),
        ModeHamDrm.B to intArrayOf(304, 331, 108, 620, 192, 704, 44, 432, 588, 844, 651, 651, 651, 460, 944),
    )

    /**
     * Amplitude of the gain reference on carrier [k] in the band [kr]: √2, or 2
     * for the four boosted edge ones (§8.4.4.2, table 59 pattern: the first
     * two and the last two pilot columns). MEASURED on bRqvrdQeC8Q (A, 2.5 kHz):
     * +6 dB over the data on k = 2, 6, 54, 58, +3 dB on the other columns.
     */
    fun amplitudeGain(mode: ModeHamDrm, kr: IntRange, k: Int): Double =
        if (k == kr.first || k == kr.first + mode.x || k == kr.last - mode.x || k == kr.last) 2.0 else kotlin.math.sqrt(2.0)

    /** Carrier span for occupancy 0 (2.3 kHz) and 1 (2.5 kHz). */
    fun porteuses(mode: ModeHamDrm, occupation: Int): IntRange = when (mode) {
        ModeHamDrm.A -> if (occupation == 1) 2..58 else 2..54
        ModeHamDrm.B -> if (occupation == 1) 1..51 else 1..45
    }

    /** FAC cells (symbol, carrier) in transmission order, measured on real signals. */
    fun cellulesFac(mode: ModeHamDrm): List<Pair<Int, Int>> = when (mode) {
        ModeHamDrm.A -> FAC_A
        ModeHamDrm.B -> FAC_B
    }

    /**
     * The MSC cells (symbol, carrier) of one frame in transmission order
     * (symbol by symbol, carriers upwards). Their count is N_MUX: in HamDRM a
     * multiplex frame is exactly one transmission frame.
     */
    fun cellulesMsc(mode: ModeHamDrm, occupation: Int, fac: List<Pair<Int, Int>> = cellulesFac(mode)): List<Pair<Int, Int>> {
        val kr = porteuses(mode, occupation)
        val facS = fac.toHashSet()
        val res = ArrayList<Pair<Int, Int>>()
        for (s in 0 until SYMBOLES) for (k in kr) {
            if (k == 0 || mode.phaseFreq(k) >= 0) continue
            if (s == 0 && k in mode.pilotesTemps) continue
            if (mode.estGain(s, k, kr.first, kr.last)) continue
            if ((s to k) in facS) continue
            res += s to k
        }
        return res
    }

    private fun liste(vararg l: Pair<Int, IntArray>) = l.flatMap { (s, ks) -> ks.map { s to it } }

    // Mode A, measured on bRqvrdQeC8Q (all 45 cells on the pilot columns k ≡ 2 mod 4).
    private val FAC_A = liste(
        1 to intArrayOf(10, 22, 30, 50), 2 to intArrayOf(14, 26, 34), 3 to intArrayOf(18, 30, 38),
        4 to intArrayOf(22, 34, 42), 5 to intArrayOf(18, 26, 38, 46), 6 to intArrayOf(22, 30, 42, 50),
        7 to intArrayOf(26, 34, 46), 8 to intArrayOf(10, 30, 38, 50), 9 to intArrayOf(14, 34, 42),
        10 to intArrayOf(18, 38, 46), 11 to intArrayOf(10, 22, 42, 50), 12 to intArrayOf(14, 26, 46),
        13 to intArrayOf(18, 30), 14 to intArrayOf(22, 34),
    )

    // Mode B: the odd columns k ≡ 9 + 2s (mod 12) plus (0, 21). Lot 1 had found
    // (1, 7) and (9, 34) in place of (0, 21) and (9, 39) by maximising the FAC
    // CRC (Viterbi corrected the two wrong cells); the amateur receivers' list
    // (read in QSSTV) is right: FAC 387 against 385 blocks, and above all MSC
    // 73 against 4 good packets on Y_c8Q-PmE04, whose cell map depends on it.
    private val FAC_B = liste(
        0 to intArrayOf(21),
        1 to intArrayOf(11, 23, 35), 2 to intArrayOf(13, 25, 37), 3 to intArrayOf(15, 27, 39),
        4 to intArrayOf(5, 17, 29, 41), 5 to intArrayOf(7, 19, 31), 6 to intArrayOf(9, 21, 33),
        7 to intArrayOf(11, 23, 35), 8 to intArrayOf(13, 25, 37), 9 to intArrayOf(15, 27, 39),
        10 to intArrayOf(5, 17, 29, 41), 11 to intArrayOf(7, 19, 31), 12 to intArrayOf(9, 21, 33),
        13 to intArrayOf(11, 23, 35), 14 to intArrayOf(13, 25, 37),
    )
}

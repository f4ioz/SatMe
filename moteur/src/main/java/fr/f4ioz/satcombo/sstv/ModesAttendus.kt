/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

/**
 * The SSTV modes a satellite really sends, which lets a damaged VIS header be
 * mended: one bit in error (the parity broken, or a bit too close to the
 * threshold to be sure) is flipped — the least certain one — and the result
 * kept **only** if the mode it names is one of those this satellite sends.
 * Noise rarely lands on an expected mode by chance; with no list for the
 * satellite, nothing is mended and the header is refused as before.
 *
 * The table is a starting point from what the project already knows (the
 * ARISS series announcements, the gallery's pictures); a line marked
 * [aVerifier] is not confirmed and says so in the settings. It is read, never
 * sent: reception only.
 */
object ModesAttendus {

    /** [modes]: SstvMode names; [periode]: when/why (shown); [aVerifier]: not confirmed yet. */
    data class Ligne(val satellite: String, val modes: List<String>, val periode: String, val aVerifier: Boolean)

    val TABLE: List<Ligne> = listOf(
        Ligne("ISS", listOf("Robot 36"), "série ARISS 2026 (437,550 MHz FM) : Robot 36", aVerifier = false),
        Ligne("ISS", listOf("PD 120", "PD 180"), "séries ARISS antérieures (145,800 MHz FM) : PD 120 ou PD 180 selon la période", aVerifier = true),
        Ligne("SAKHACUBE-CHOLBON", listOf("Robot 36"), "images reçues dans la galerie en Robot 36", aVerifier = false),
        Ligne("UmKA-1", listOf("Robot 36"), "d'après les annonces de février 2026", aVerifier = true),
    )

    private fun cle(s: String) = fr.f4ioz.satcombo.domain.NomSatellite.propre(s).uppercase().filter { it.isLetterOrDigit() }

    /** The modes expected for [satellite] (« ISS (ZARYA) » and « ISS » alike). Empty: satellite not listed. */
    fun pour(satellite: String): Set<SstvMode> {
        val k = cle(satellite)
        if (k.isEmpty()) return emptySet()
        return TABLE.filter { cle(it.satellite) == k }.flatMap { it.modes }.mapNotNull { SstvMode.byName(it) }.toSet()
    }

    /** The satellites listed, once each. */
    fun satellites(): List<String> = TABLE.map { it.satellite }.distinct()
}

/**
 * A damaged header looked at again: [vis] once [bitCorrige] was flipped (-1: no bit flipped, the one unsure bit
 * kept as read; 7: the parity bit itself), and [mode], the mode it names when it is one the satellite sends (null: refused).
 */
class CorrectionVis(val vis: Int, val bitCorrige: Int, val mode: SstvMode?)

/** Decides how a header whose parity failed (or with one bit unsure) is mended. Pure: no audio. */
object ReparationVis {

    /**
     * [freqs]: the 8 data bits' mean frequencies (Hz) relative to the tuning, LSB first, the 8th the parity.
     * [limite]: how far from 1200 Hz a bit must be to be sure (40 Hz in the decoder). Returns the mended header when
     * exactly one bit is the culprit: the least sure one (the closest to 1200 Hz) flipped, taken only if its
     * mode is in [attendus]; null otherwise (no list, two unsure bits, a mode not expected).
     */
    fun repare(freqs: DoubleArray, limite: Double, attendus: Set<SstvMode>): CorrectionVis? {
        if (attendus.isEmpty() || freqs.size != 8) return null
        // The reading as the decoder takes it: below 1200 Hz is a one.
        val bits = IntArray(8) { if (freqs[it] < 1200.0) 1 else 0 }
        val marge = DoubleArray(8) { kotlin.math.abs(freqs[it] - 1200.0) }
        val flous = (0 until 8).count { marge[it] < limite }
        if (flous > 1) return null
        val parite = bits.sum() % 2 == 0
        // Every bit sure and the parity right: the ordinary path, nothing to mend.
        if (flous == 0 && parite) return null
        var corrige = -1
        if (!parite) {
            // The culprit is the least sure bit; flipping it must restore the parity (it always does).
            corrige = (0 until 8).minByOrNull { marge[it] } ?: return null
            bits[corrige] = 1 - bits[corrige]
        }
        var vis = 0
        for (b in 0 until 7) if (bits[b] == 1) vis = vis or (1 shl b)
        val m = SstvMode.byVis(vis)
        return CorrectionVis(vis, corrige, m?.takeIf { it in attendus })
    }
}

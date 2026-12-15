/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer


/** One spot of the skimmer: a validated call heard on a frequency. */
data class SpotCw(val khz: Double, val indicatif: String, val snrDb: Int, val wpm: Int, val cq: Boolean, val tMs: Long) {
    /**
     * The line a DX cluster client reads (the telnet cluster's columns, as CW Skimmer and the RBN send them):
     * `DX de F4XYZ-#:  14015.3  N4ZR         19 dB  25 WPM  CQ      1534Z`.
     */
    fun ligne(moi: String): String {
        val h = java.time.Instant.ofEpochMilli(tMs).atZone(java.time.ZoneOffset.UTC)
        val tete = "DX de " + (moi.ifBlank { "TELLUS" } + "-#:").take(10)
        val commentaire = "%2d dB  %2d WPM  %s".format(java.util.Locale.ROOT, snrDb, wpm, if (cq) "CQ" else "  ")
        // The frequency right-aligned to column 24, the call from column 26, the comment, the time.
        return "%-16s%8.1f  %-12s %-30s %02d%02dZ".format(java.util.Locale.ROOT, tete, khz, indicatif, commentaire, h.hour, h.minute)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

/**
 * The FT8/FT4 transmissions' journal (`ft8-journal/AAAAMMJJ-tx.tsv`): one line per message really sent (TX), then one line when our own
 * signal is decoded back on the satellite (RX), to compare the tone keyed, the column aimed at and where the return fell. No personal data:
 * slots, frequencies, the message text and the partner's callsign (both already public on the air).
 *
 * TX: `TX, slot start (UTC ms), mode, satellite, message, partner, chosen Hz, tone keyed Hz, target Hz, target source, frequency offset Hz,
 * chain Hz, unreachable Hz, time offset ms, dial down Hz, dial up Hz`. RX: `RX, slot start, mode, satellite, message, heard Hz, dt s, SNR dB, tone keyed Hz, target Hz`.
 */
object JournalTx {
    const val ENTETE = "# SatMe FT8/FT4 tx: TX|RX, slot start (UTC ms), mode, satellite, message, ... (see JournalTx)"

    private fun c(s: Any?) = (s?.toString() ?: "").replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    fun nom(tMs: Long): String = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(tMs)) + "-tx.tsv"

    fun ligneTx(tranche: Long, mode: String, satellite: String, message: String, partenaire: String, choisiHz: Int, tonHz: Int, cibleHz: Int,
                source: String, calageFreqHz: Int, chaineHz: Int?, inatteignableHz: Int, calageTxMs: Long, dialDescenteHz: Long?, dialMonteeHz: Long?): String =
        listOf("TX", tranche, mode, satellite, message, partenaire, choisiHz, tonHz, cibleHz, source, calageFreqHz, chaineHz ?: "", inatteignableHz,
            calageTxMs, dialDescenteHz ?: "", dialMonteeHz ?: "").joinToString("\t") { c(it) }

    /** SAUT: an automation left a caller alone (already worked on this pass): `SAUT, slot start, mode, satellite, callsign, why`. Nothing was sent. */
    fun ligneSaut(tranche: Long, mode: String, satellite: String, indicatif: String, raison: String): String =
        listOf("SAUT", tranche, mode, satellite, indicatif, raison).joinToString("\t") { c(it) }

    /** AUTO: the automation called a station's CQ by itself (a new country, a new square): `AUTO, slot start, mode, satellite, callsign, why`. Its message follows as a TX line. */
    fun ligneAuto(tranche: Long, mode: String, satellite: String, indicatif: String, raison: String): String =
        listOf("AUTO", tranche, mode, satellite, indicatif, raison).joinToString("\t") { c(it) }

    /** PAUSE: the automation paused (the operator's stop, the limit, the PTT let go by a guard): `PAUSE, when (UTC ms), mode, why`. Nothing was sent. */
    fun lignePause(t: Long, mode: String, raison: String): String = listOf("PAUSE", t, mode, raison).joinToString("\t") { c(it) }

    /** REPRISE: the pause over (« Reprendre l'auto », a click on a station, the box ticked again): `REPRISE, when (UTC ms), mode, how`. */
    fun ligneReprise(t: Long, mode: String, comment: String): String = listOf("REPRISE", t, mode, comment).joinToString("\t") { c(it) }

    fun ligneRx(tranche: Long, mode: String, satellite: String, message: String, entenduHz: Int, dtS: Double, snrDb: Int, tonHz: Int, cibleHz: Int): String =
        listOf("RX", tranche, mode, satellite, message, entenduHz, String.format(java.util.Locale.US, "%.2f", dtS), snrDb, tonHz, cibleHz).joinToString("\t") { c(it) }
}

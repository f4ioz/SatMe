/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Cabrillo 3.0 generation: the file a contest robot takes.
 *
 * One `QSO:` line per contact, columns separated by spaces: frequency, mode,
 * date, time (UTC), our call, report and exchange sent, their call, report
 * and exchange received. The exchange is the contest's own when the contact
 * holds one (serial number, STX_STRING / SRX_STRING), else the 4-character
 * locator, as VHF and satellite events ask. A satellite contact gives its
 * uplink (what was transmitted). Listening entries (SWL) and entries without
 * a callsign never go out. No Android dependency: tested on the JVM.
 */
object Cabrillo {

    /** What the header needs beyond the contacts. */
    data class Entete(
        val indicatif: String,
        val concours: String = "",
        val locator: String = "",
        val operateurs: String = "",
        val creePar: String = "SatMe",
    )

    /**
     * The frequency column: kHz below 30 MHz, the band's name above (Cabrillo
     * 3.0: 50, 144, 432, 1.2G…). Unknown: "0", a column cannot be left out.
     */
    fun frequence(mhz: Double): String = when {
        mhz <= 0.0 -> "0"
        mhz < 30.0 -> Math.round(mhz * 1000).toString()
        mhz < 60.0 -> "50"
        mhz < 100.0 -> "70"
        mhz < 200.0 -> "144"
        mhz < 300.0 -> "222"
        mhz < 600.0 -> "432"
        mhz < 1000.0 -> "902"
        mhz < 2000.0 -> "1.2G"
        mhz < 3000.0 -> "2.3G"
        mhz < 5000.0 -> "3.4G"
        mhz < 9000.0 -> "5.7G"
        mhz < 20000.0 -> "10G"
        mhz < 40000.0 -> "24G"
        mhz < 60000.0 -> "47G"
        mhz < 100000.0 -> "75G"
        mhz < 130000.0 -> "122G"
        mhz < 200000.0 -> "134G"
        else -> "241G"
    }

    /** The mode column: CW, PH (any voice but FM), FM, RY (RTTY), DG (everything digital). */
    fun mode(brut: String): String {
        val (m, _) = Adif.modeOf(brut)
        return when (m) {
            "CW" -> "CW"
            "FM" -> "FM"
            "RTTY" -> "RY"
            "SSB", "AM", "DIGITALVOICE", "" -> "PH"
            else -> "DG"
        }
    }

    /** A report left empty: 599 where the mode has a tone, 59 in voice. */
    private fun report(r: String, mode: String): String =
        jeton(r).ifEmpty { if (mode == "PH" || mode == "FM") "59" else "599" }

    /** One column: no space inside, or the robot shifts every column after it. */
    private fun jeton(s: String): String = s.trim().replace(Regex("\\s+"), "-")

    /** The exchange of one side: serial number (3 digits at least), then the rest; else the square. */
    private fun echange(numero: Int?, texte: String, locator: String): String {
        val l = ArrayList<String>()
        numero?.let { l.add(String.format(Locale.US, "%03d", it)) }
        texte.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { l.add(it) }
        if (l.isEmpty()) locator.trim().uppercase().takeIf { it.length >= 4 && Adif.locatorValide(it) }?.let { l.add(it.take(4)) }
        return l.joinToString(" ")
    }

    /** True for an entry that goes out: a contact made, with a callsign. */
    fun exportable(e: LogEntry): Boolean = !e.swl && e.callsign.isNotBlank()

    /** The `QSO:` line of one contact, or null when it does not go out. */
    fun ligne(e: LogEntry, station: String): String? {
        if (!exportable(e)) return null
        val f = SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val md = mode(e.mode)
        val moi = jeton(e.stationCallsign.ifBlank { station }).uppercase().ifEmpty { "NOCALL" }
        val colonnes = listOf(
            frequence(if (e.uplinkMhz > 0.0) e.uplinkMhz else e.downlinkMhz), md, f.format(Date(e.timeMs)),
            moi, report(e.rstSent, md), echange(e.stx, e.stxString, e.myLocator),
            jeton(e.callsign).uppercase(), report(e.rstRcvd, md), echange(e.srx, e.srxString, e.theirLocator),
        )
        return "QSO: " + colonnes.filter { it.isNotEmpty() }.joinToString(" ")
    }

    /** CATEGORY-MODE from the contacts: the one mode family used, else MIXED. */
    private fun categorieMode(l: List<LogEntry>): String {
        val m = l.map { when (mode(it.mode)) { "PH" -> "SSB"; "RY" -> "RTTY"; "DG" -> "DIGI"; else -> mode(it.mode) } }.distinct()
        return if (m.size == 1) m[0] else "MIXED"
    }

    /** How many of [entries] go out without the other station's exchange (no serial, no text, no locator). */
    fun sansEchange(entries: List<LogEntry>): Int =
        entries.count { exportable(it) && echange(it.srx, it.srxString, it.theirLocator).isEmpty() }

    /**
     * The whole file, oldest contact first, lines ended by CR LF. An empty
     * [Entete.concours] takes the contacts' CONTEST_ID when they all share one.
     */
    fun export(entries: List<LogEntry>, entete: Entete): String {
        val l = entries.filter { exportable(it) }.sortedBy { it.timeMs }
        val station = entete.indicatif.trim().uppercase()
        val concours = entete.concours.trim().ifEmpty { l.map { it.contestId.trim() }.distinct().singleOrNull().orEmpty() }
        val locator = entete.locator.trim().uppercase().ifEmpty { l.firstOrNull()?.myLocator.orEmpty().uppercase() }
        val sb = StringBuilder()
        fun ligne(s: String) { sb.append(s).append("\r\n") }
        ligne("START-OF-LOG: 3.0")
        ligne("CREATED-BY: " + entete.creePar)
        ligne("CONTEST: " + concours.uppercase())
        ligne("CALLSIGN: $station")
        ligne("CATEGORY-OPERATOR: SINGLE-OP")
        ligne("CATEGORY-BAND: ALL")
        ligne("CATEGORY-MODE: " + if (l.isEmpty()) "MIXED" else categorieMode(l))
        if (Adif.locatorValide(locator) && locator.length >= 4) ligne("GRID-LOCATOR: " + locator.take(6))
        ligne("OPERATORS: " + entete.operateurs.trim().uppercase().ifEmpty { station })
        sansEchange(l).takeIf { it > 0 }?.let { ligne("SOAPBOX: $it QSO without the exchange received (no locator logged)") }
        l.forEach { e -> ligne(e, station)?.let(::ligne) }
        ligne("END-OF-LOG:")
        return sb.toString()
    }
}

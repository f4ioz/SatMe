/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.Adif
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * The online log when it is a LogMe (the operator's own Wavelog-compatible log): the « Noter dans LogMe » address and the
 * quick re-reading of its contacts during a pass.
 *
 * The address `<log>/?qso&CALL=…` only opens LogMe's entry form already filled: nothing is logged, sent or keyed by
 * following it. Frequencies are always the sky's (what goes up to and comes down from the satellite, the converters
 * undone), never the rig's IF.
 */
object LienLogMe {

    /** What LogMe says it is in its `api/version` answer (`"program": "LogMe"`). */
    const val PROGRAMME = "LogMe"

    /** Longest value LogMe keeps in an address field. */
    const val LONGUEUR_MAX = 64

    /** Between two readings of the log during a pass, and the rest of the time. */
    const val PASSAGE_MS = 25_000L
    const val REPOS_MS = 300_000L

    /** At the first reading after a start, contacts older than this are left (the operator's « Importer » brings the rest). */
    const val PREMIERE_LECTURE_MS = 2 * 3_600_000L

    /**
     * The log's root from the address set in SatMe-PC: « https://log.example.org/index.php/api/ » and
     * « https://log.example.org/ » both give « https://log.example.org ». Empty when not http(s).
     */
    fun base(carnetUrl: String): String {
        var u = carnetUrl.trim()
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) return ""
        u = u.substringBefore('?').substringBefore('#').trimEnd('/')
        for (fin in listOf("/api", "/index.php")) if (u.endsWith(fin, true)) u = u.dropLast(fin.length).trimEnd('/')
        val i = u.indexOf("/index.php", ignoreCase = true)
        if (i > 0) u = u.substring(0, i)
        return u.trimEnd('/')
    }

    /** True when the answer to `api/version` comes from a LogMe. */
    fun estLogMe(reponseVersion: String): Boolean = runCatching {
        JSONObject(reponseVersion).optString("program").equals(PROGRAMME, ignoreCase = true)
    }.getOrDefault(false)

    /** A frequency in MHz as ADIF writes it (six decimals, a point); empty when unknown. */
    fun mhz(hz: Long?): String = if (hz == null || hz <= 0L) "" else String.format(Locale.ROOT, "%.6f", hz / 1e6)

    /**
     * What SatMe knows of the contact that would be made now: the followed satellite under its LoTW name ([nomsLotw]),
     * its mode letters, the sky's uplink ([ulHz], FREQ and BAND) and downlink ([dlHz], FREQ_RX and BAND_RX), and the
     * station's square. A field SatMe does not know is left out, never guessed.
     */
    fun contexte(satNom: String?, dlHz: Long?, ulHz: Long?, locator: String, nomsLotw: Boolean = true): LinkedHashMap<String, String> {
        val c = LinkedHashMap<String, String>()
        val dl = dlHz?.takeIf { it > 0 }
        val ul = ulHz?.takeIf { it > 0 }
        if (!satNom.isNullOrBlank()) {
            c["SAT_NAME"] = NomSatellite.satNameAdif(satNom.trim(), nomsLotw)
            c["PROP_MODE"] = "SAT"
            if (dl != null && ul != null) Adif.satMode(ul / 1e6, dl / 1e6).takeIf { it.isNotEmpty() }?.let { c["SAT_MODE"] = it }
        }
        if (ul != null) { c["FREQ"] = mhz(ul); Adif.band(ul / 1e6).takeIf { it.isNotEmpty() }?.let { c["BAND"] = it } }
        if (dl != null) { c["FREQ_RX"] = mhz(dl); Adif.band(dl / 1e6).takeIf { it.isNotEmpty() }?.let { c["BAND_RX"] = it } }
        locator.trim().uppercase().takeIf { it.length >= 4 }?.let { c["MY_GRIDSQUARE"] = it }
        return c
    }

    /**
     * The address that opens LogMe's entry form filled with [champs]: empty values left out, each value cut to
     * [LONGUEUR_MAX] and escaped. Empty when [base] is.
     */
    fun adresse(base: String, champs: Map<String, String?>): String {
        if (base.isBlank()) return ""
        val p = champs.mapNotNull { (k, v) ->
            val s = v?.trim()?.take(LONGUEUR_MAX).orEmpty()
            if (s.isEmpty() || k.isBlank()) null else k.uppercase() + "=" + URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        }
        return base.trimEnd('/') + "/?qso" + p.joinToString("") { "&$it" }
    }

    /** How long until the next reading: a pass under way reads every [PASSAGE_MS], otherwise every [REPOS_MS]. */
    fun intervalleMs(passage: Boolean): Long = if (passage) PASSAGE_MS else REPOS_MS

    /** True when the log is to be read now ([derniereMs] 0: never read; a clock gone back reads at once). */
    fun aLire(maintenantMs: Long, derniereMs: Long, passage: Boolean): Boolean =
        derniereMs <= 0L || maintenantMs < derniereMs || maintenantMs - derniereMs >= intervalleMs(passage)
}

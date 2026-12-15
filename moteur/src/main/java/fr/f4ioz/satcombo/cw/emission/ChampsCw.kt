/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import fr.f4ioz.satcombo.cw.AnalyseCw
import fr.f4ioz.satcombo.domain.MacrosCw
import kotlin.math.roundToInt

/**
 * The memories' fields filled from what was decoded, generic (any band): a decoded word clicked becomes the other station's callsign
 * (`{CALL}`, `{LUI}`), the report comes from the signal measured, and a message that closes a contact is recognised so that the contact
 * can be **offered** to the log. Pure: nothing here sends, and nothing here notes a contact — the operator's click does.
 */
object ChampsCw {

    /** [mot] (a decoded word clicked) as a callsign, upper case; null when it is not shaped like one (a report, a square, a Q code…). */
    fun indicatif(mot: String): String? {
        val m = MacrosCw.indicatif(mot.trim().trimEnd('?', '.', ','))
        if (m.length < 3) return null
        val a = AnalyseCw.analyse(m).singleOrNull() ?: return null
        return if (a.genre == AnalyseCw.Genre.INDICATIF) m else null
    }

    /** The S of the report for a signal [snrDb] over the noise: 1 at 0 dB and below, one point per 4 dB, 9 from 32 dB. */
    fun force(snrDb: Double): Int = if (!snrDb.isFinite()) 5 else (snrDb / 4.0).roundToInt().plus(1).coerceIn(1, 9)

    /** The report to send, RST as « 5x9 »: readable (5), the strength from [snrDb], a clean tone (9). Null signal: « 599 ». */
    fun rst(snrDb: Double?): String = if (snrDb == null) "599" else "5" + force(snrDb) + "9"

    /** Words that end a contact anywhere in a message. */
    private val FIN = setOf("73", "SK", "<SK>", "GB", "CUL")
    /** What may follow a closing « TU » without inviting an answer. */
    private val APRES_TU = setOf("E", "EE", "E E", "<SK>", "SK", "73")

    /**
     * True when [texte] (a message as sent, fields filled) closes a contact: it says 73 or SK, or it ends on « TU » (a « TU » followed by
     * a report and <BK> is a thank-you inside the contact, not its end).
     */
    fun estFin(texte: String): Boolean {
        val m = MacrosCw.nettoie(texte).split(' ').filter { it.isNotEmpty() }
        if (m.any { it in FIN }) return true
        val i = m.lastIndexOf("TU")
        return i >= 0 && m.drop(i + 1).all { it in APRES_TU }
    }
}

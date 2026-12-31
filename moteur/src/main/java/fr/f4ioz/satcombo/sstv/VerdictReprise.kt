/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import kotlin.math.abs

/**
 * Whether a picture decoded again from the IQ kept (« _r2 ») may be kept beside the live one: the gallery shows the
 * better marked of the copies of a slide, so a copy that is worse, or shifted, must never be kept — QO-100,
 * 27/12/2026 13:05: a reprise begun on the previous picture's end held the new one 70 rows down, its bottom lost,
 * and was shown.
 *
 * Pure logic, on [ClassementSstv.Analyse] (the gallery's own reading of a picture).
 */
object VerdictReprise {

    /** Rows of the gallery's thumbnail (48) a reprise may sit off the live picture by, and still be kept. */
    const val DECALAGE_MAX = 1

    /**
     * The same when the live picture lost rows ([ClassementSstv.Analyse.perdues]: joined late, its rows put back at a
     * height worked out from its pulses, not read on a header): its own place is an estimate, a few rows off. A reprise
     * begun on another picture's end sits much further (13:05: 70 rows of 256, 13 thumbnail rows). QO-100 « Aller
     * écouter » test: the live picture 20 rows grey, its reprise 2 thumbnail rows lower, marked 92 against 47.
     */
    const val DECALAGE_MAX_PERDUES = 3

    /** The live picture marked this or more is readable: a reprise that does not look like it is another picture. */
    const val DIRECT_LISIBLE = 50

    /**
     * Null when the reprise [reprise] may be kept beside the live picture [direct], else why not (French, for the log):
     * - it marks lower;
     * - it looks like the live one best shifted up or down (it began elsewhere: another picture's end);
     * - the live one readable, it does not look like it at all.
     */
    fun juge(direct: ClassementSstv.Analyse, reprise: ClassementSstv.Analyse): String? {
        if (reprise.note < direct.note) return "note ${reprise.note} sous celle du direct (${direct.note})"
        val a = ClassementSstv.accord(direct, reprise)
        if (a == null || a.first < ClassementSstv.SEUIL) {
            return if (direct.note >= DIRECT_LISIBLE) "ne ressemble pas au direct" + (a?.let { " (%.2f)".format(java.util.Locale.US, it.first) } ?: "") else null
        }
        if (abs(a.second) > (if (direct.perdues > 0f) DECALAGE_MAX_PERDUES else DECALAGE_MAX)) return "décalée " + (if (a.second > 0) "vers le bas" else "vers le haut") + " par rapport au direct (${abs(a.second)} rangées de vignette sur 48)"
        return null
    }
}

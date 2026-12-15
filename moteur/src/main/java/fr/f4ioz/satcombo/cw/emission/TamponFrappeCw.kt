/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import org.json.JSONObject

/**
 * The keyboard keyer's buffer, as on a contest keyer: what is typed waits here and the keyer takes it one character at a time
 * ([prend]) when it is ready for the next. So the operator sees what is already gone ([partis], shown grey) and what is still to go
 * ([restants]); what has not gone can be corrected with Backspace ([retour]); Escape empties it ([vide]) with the STOP.
 *
 * Pure and generic (any keyer, any rig): it keys nothing, it only holds text. Thread-safe.
 */
class TamponFrappeCw(val max: Int = MAX) {
    private val texte = StringBuilder()
    private var nPartis = 0

    /** Adds what was typed ([s]): letters, digits, `/?.,=+-` and spaces (never two spaces running); the rest is dropped. Returns how many were taken. */
    @Synchronized fun tape(s: String): Int {
        var n = 0
        for (c0 in s.uppercase()) {
            val c = if (c0 == '\n' || c0 == '\t') ' ' else c0
            val ok = (c in 'A'..'Z') || (c in '0'..'9') || c in ACCEPTES
            if (!ok) continue
            if (c == ' ' && (texte.isEmpty() || texte.last() == ' ')) continue
            // Full: the oldest characters already gone make room; what has not gone is never dropped.
            if (texte.length >= max) {
                val k = minOf(nPartis, texte.length - max + 1)
                if (k <= 0) break
                texte.delete(0, k); nPartis -= k
            }
            texte.append(c); n++
        }
        return n
    }

    /** Backspace: the last character, if it has not gone yet. False when there is none left to take back (it is on the air). */
    @Synchronized fun retour(): Boolean {
        if (texte.length <= nPartis) return false
        texte.setLength(texte.length - 1)
        return true
    }

    /** The next character to key, now counted as gone; null when nothing waits. */
    @Synchronized fun prend(): Char? {
        if (nPartis >= texte.length) return null
        return texte[nPartis++]
    }

    /** Everything forgotten (Escape, STOP). */
    @Synchronized fun vide() { texte.setLength(0); nPartis = 0 }

    @get:Synchronized val partis: String get() = texte.substring(0, nPartis)
    @get:Synchronized val restants: String get() = texte.substring(nPartis)
    /** Nothing waits to be keyed. */
    @get:Synchronized val fini: Boolean get() = nPartis >= texte.length

    /** For a page: `partis` (grey), `restants` (bright). */
    @Synchronized fun json(): JSONObject = JSONObject().put("partis", texte.substring(0, nPartis)).put("restants", texte.substring(nPartis))

    companion object {
        const val MAX = 200
        const val ACCEPTES = " /?.,=+-"
    }
}

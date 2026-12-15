/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.emission

import fr.f4ioz.satcombo.cw.DecodeurCw
import fr.f4ioz.satcombo.domain.MacrosCw

/**
 * The pure rules of CW keying from the page (tested without any rig): the text kept to what can be keyed, its duration at a
 * speed, the cut into pieces the rig's CI-V message takes, the speed's CI-V value, the bands where a message may go.
 * Nothing here sends anything.
 */
object RegleCw {
    const val WPM_MIN = 5
    const val WPM_MAX = 50
    const val WPM_DEFAUT = 18
    /** The longest a message may last by default, seconds; the operator may lower it or raise it up to [DUREE_BORNE_S]. */
    const val DUREE_DEFAUT_S = 60
    const val DUREE_BORNE_S = 180
    /** A CI-V « send CW message » (command 17) carries 30 characters at most. */
    const val CIV_MAX = 30
    /** The marge after the last element: the rig's own end of message. */
    const val QUEUE_MS = 300L

    fun wpm(v: Int) = v.coerceIn(WPM_MIN, WPM_MAX)

    /** [texte] as keyed (letters, digits, `/?.,=+-`, spaces, prosigns); empty when nothing can be keyed. Fields are not expanded here. */
    fun nettoie(texte: String): String = MacrosCw.nettoie(texte)

    /** How long keying [texte] at [wpm] lasts, milliseconds (elements plus the final letter gap and the rig's tail). */
    fun dureeMs(texte: String, wpm: Int): Long {
        val m = DecodeurCw.manipulation(prosignes(texte), wpm(wpm))
        if (m.isEmpty()) return 0
        return Math.round(m.sumOf { it.second }) + Math.round(3 * 1200.0 / wpm(wpm)) + QUEUE_MS
    }

    /** The prosigns `<AR>` as the decoder's own spelling (a letter group keyed as one character). */
    fun prosignes(texte: String): String = texte

    /** The text cut at spaces into pieces of at most [CIV_MAX] characters (a longer word is cut anyway). */
    fun morceaux(texte: String, max: Int = CIV_MAX): List<String> {
        val l = ArrayList<String>()
        var cur = StringBuilder()
        for (mot in texte.trim().split(' ').filter { it.isNotEmpty() }) {
            var w = mot
            while (w.length > max) { if (cur.isNotEmpty()) { l += cur.toString(); cur = StringBuilder() }; l += w.take(max); w = w.drop(max) }
            if (cur.isNotEmpty() && cur.length + 1 + w.length > max) { l += cur.toString(); cur = StringBuilder() }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(w)
        }
        if (cur.isNotEmpty()) l += cur.toString()
        return l
    }

    /** The IC-9700's `14 0C` value for [wpm] (6 to 48 words/minute over 0 to 255), as two BCD bytes. */
    fun civVitesse(wpm: Int): ByteArray {
        val v = Math.round((wpm(wpm).coerceIn(6, 48) - 6) * 255.0 / 42.0).toInt().coerceIn(0, 255)
        return byteArrayOf((v / 100).toByte(), ((((v / 10) % 10) shl 4) or (v % 10)).toByte())
    }

    /** The amateur bands the IC-9700 covers (Hz): a message goes only inside one of them. */
    val BANDES = listOf(144_000_000L..146_000_000L, 430_000_000L..440_000_000L, 1_240_000_000L..1_300_000_000L)

    /** Null when [hz] is in a band where CW may go, else why not (null [hz]: unknown, refused unless [inconnuePermise]). */
    fun refusFrequence(hz: Long?, inconnuePermise: Boolean = false): String? = when {
        hz == null -> if (inconnuePermise) null else "fréquence d'émission inconnue : rien n'est émis"
        BANDES.none { hz in it } -> "fréquence hors des bandes amateur du poste (" + hz / 1000 + " kHz)"
        else -> null
    }
}

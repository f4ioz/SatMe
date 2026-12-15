/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

/** International Morse code (ITU-R M.1677-1): letters, figures, the usual punctuation, and prosigns written <AR>, <SK>, <BT>, <KN>. */
object Morse {
    val TABLE: Map<Char, String> = mapOf(
        'A' to ".-", 'B' to "-...", 'C' to "-.-.", 'D' to "-..", 'E' to ".", 'F' to "..-.", 'G' to "--.", 'H' to "....",
        'I' to "..", 'J' to ".---", 'K' to "-.-", 'L' to ".-..", 'M' to "--", 'N' to "-.", 'O' to "---", 'P' to ".--.",
        'Q' to "--.-", 'R' to ".-.", 'S' to "...", 'T' to "-", 'U' to "..-", 'V' to "...-", 'W' to ".--", 'X' to "-..-",
        'Y' to "-.--", 'Z' to "--..",
        '0' to "-----", '1' to ".----", '2' to "..---", '3' to "...--", '4' to "....-", '5' to ".....", '6' to "-....",
        '7' to "--...", '8' to "---..", '9' to "----.",
        '.' to ".-.-.-", ',' to "--..--", '?' to "..--..", '/' to "-..-.", '=' to "-...-", '+' to ".-.-.", '-' to "-....-",
        '(' to "-.--.", ')' to "-.--.-", ':' to "---...", '\'' to ".----.", '"' to ".-..-.", '@' to ".--.-.",
    )

    /**
     * The text as a list of (mark, units): dit 1, dah 3, gap between
     * elements 1, between characters 3, between words 7. Unknown characters
     * are skipped. `<SK>` sends its characters run together.
     */
    fun unites(texte: String): List<Pair<Boolean, Int>> {
        val r = ArrayList<Pair<Boolean, Int>>()
        fun espace(u: Int) { if (r.isEmpty()) return; val d = r.last(); if (!d.first) r[r.size - 1] = false to maxOf(d.second, u) else r += false to u }
        var i = 0
        val t = texte.uppercase()
        while (i < t.length) {
            val c = t[i]
            if (c == '<') {
                val f = t.indexOf('>', i)
                if (f > i) {
                    val codes = t.substring(i + 1, f).mapNotNull { TABLE[it] }.joinToString("")
                    if (codes.isNotEmpty()) { espace(3); codes.forEachIndexed { k, e -> if (k > 0) r += false to 1; r += true to (if (e == '.') 1 else 3) } }
                    i = f + 1; continue
                }
            }
            if (c == ' ') { espace(7); i++; continue }
            val code = TABLE[c]
            if (code != null) {
                espace(3)
                code.forEachIndexed { k, e -> if (k > 0) r += false to 1; r += true to (if (e == '.') 1 else 3) }
            }
            i++
        }
        return r
    }

    /** Length of [texte] in dit units (PARIS is 50). */
    fun longueur(texte: String): Int = unites(texte).sumOf { it.second } + 7
}

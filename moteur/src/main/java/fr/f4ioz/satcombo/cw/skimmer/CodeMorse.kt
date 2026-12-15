/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer


/**
 * Morse for the skimmer's decoders: the keyer's table ([Morse.TABLE],
 * ITU-R M.1677-1) read the other way, the usual prosigns, and the trie of
 * every code — the fine decoder ([DecodeurFin]) walks it so that it can
 * only ever read a real character.
 */
object CodeMorse {
    /** Code (".-") → character ("A"); prosigns between angle brackets. */
    val VERS_CARACTERE: Map<String, String> = Morse.TABLE.entries.associate { (c, code) -> code to c.toString() } +
        mapOf("...-.-" to "<SK>", ".-..." to "<AS>", "-.-.-" to "<KA>", "........" to "<HH>")

    /**
     * How often each character comes in amateur CW traffic (callsigns,
     * reports, the usual abbreviations), as a log prior for the fine
     * decoder: a weak signal reads « E » or « 5 » rather than « ( ». Rough
     * figures from ordinary QSO and contest text, not from any program.
     */
    val FREQUENCE: Map<String, Double> = run {
        val m = HashMap<String, Double>()
        "ETAONRISHDLUCMWFGYPBVKJXQZ".forEachIndexed { i, c -> m[c.toString()] = 1.0 / (1.0 + i * 0.18) }
        for (c in "0123456789") m[c.toString()] = 0.55
        m["5"] = 0.8; m["9"] = 0.75; m["/"] = 0.25; m["?"] = 0.2; m["="] = 0.15; m["."] = 0.08; m[","] = 0.06
        m["<SK>"] = 0.1; m["+"] = 0.1; m["<AS>"] = 0.03; m["<KA>"] = 0.02
        m
    }

    /** The trie of every code: node 0 the root, each other node one more element. */
    class Trie {
        /** Parent of each node (−1 for the root), its last element (true: dah), its children, the character it ends (or null). */
        val parent = ArrayList<Int>()
        val dah = ArrayList<Boolean>()
        val enfants = ArrayList<IntArray>()
        val caractere = ArrayList<String?>()
        val taille: Int get() = parent.size

        init {
            parent += -1; dah += false; enfants += intArrayOf(-1, -1); caractere += null
            for ((code, c) in VERS_CARACTERE) {
                var n = 0
                for (e in code) {
                    val k = if (e == '-') 1 else 0
                    var f = enfants[n][k]
                    if (f < 0) {
                        f = parent.size
                        parent += n; dah += (k == 1); enfants += intArrayOf(-1, -1); caractere += null
                        enfants[n][k] = f
                    }
                    n = f
                }
                caractere[n] = c
            }
        }

        /** The code of node [n] (".-"). */
        fun code(n: Int): String {
            val sb = StringBuilder()
            var x = n
            while (x > 0) { sb.append(if (dah[x]) '-' else '.'); x = parent[x] }
            return sb.reverse().toString()
        }
    }

    val TRIE = Trie()

    /** The character of [code], or "*" when there is none. */
    fun lis(code: String): String = VERS_CARACTERE[code] ?: "*"
}

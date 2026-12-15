/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw

/**
 * What we send, read back: the keying of a message rendered as a note (the
 * sidetone) and given to the same decoder that reads the band. When it reads
 * back what was typed, the timing that went to the rig is right; when it
 * does not, the page says so. Nothing is sent anywhere: sound in memory only.
 *
 * Also: how much of a message has been keyed after so long (the page's echo).
 */
object RelectureCw {
    const val RATE = 8000

    /** The keying of [texte] at [wpm] as a note of [tonHz], with short ramps (no clicks), and silence before and after. */
    fun audio(texte: String, wpm: Int, tonHz: Int = 700): ShortArray {
        val plan = DecodeurCw.manipulation(texte, wpm)
        val avant = RATE / 2
        val apres = RATE * 3
        val n = avant + plan.sumOf { Math.round(it.second * RATE / 1000.0).toInt() } + apres
        val pcm = ShortArray(n)
        var i = avant
        val rampe = (RATE * 0.004).toInt().coerceAtLeast(1)
        for ((marque, ms) in plan) {
            val d = Math.round(ms * RATE / 1000.0).toInt()
            if (marque) for (k in 0 until d) {
                val env = minOf(1.0, minOf(k, d - 1 - k).toDouble() / rampe)
                pcm[i + k] = (Math.sin(2 * Math.PI * tonHz * (i + k) / RATE) * env * 20000).toInt().toShort()
            }
            i += d
        }
        return pcm
    }

    /** [texte] as the decoder reads it from its own keying (words separated by one space, prosigns as `<..>`). */
    fun relis(texte: String, wpm: Int, tonHz: Int = 700): String {
        val sortie = StringBuilder()
        val d = DecodeurCw(RATE, { sortie.append(it) }, tonHz)
        val pcm = audio(texte, wpm, tonHz)
        var i = 0
        while (i < pcm.size) { val n = minOf(512, pcm.size - i); d.ecoute(pcm.copyOfRange(i, i + n), n); i += n }
        return normalise(sortie.toString())
    }

    /** Spaces squeezed, upper case: what two readings are compared on. */
    fun normalise(s: String): String = s.uppercase().replace(Regex("\\s+"), " ").trim()

    /** The part of [texte] keyed [ecouleMs] after the start (a character counts once all of it has been keyed). */
    fun fait(texte: String, wpm: Int, ecouleMs: Long): String {
        val u = 1200.0 / wpm
        var t = 0.0
        val b = StringBuilder()
        val mots = texte.trim().split(' ').filter { it.isNotEmpty() }
        for ((iMot, mot) in mots.withIndex()) {
            if (iMot > 0) { t += 7 * u; if (ecouleMs >= t - 4 * u) b.append(' ') }
            var i = 0
            var premiere = true
            while (i < mot.length) {
                val f = if (mot[i] == '<') mot.indexOf('>', i) else -1
                val jeton = if (f > i) mot.substring(i, f + 1) else mot[i].toString()
                i += jeton.length
                if (!premiere) t += 3 * u
                premiere = false
                t += DecodeurCw.manipulation(jeton, wpm).sumOf { it.second }
                if (ecouleMs >= t) b.append(jeton) else return b.toString().trimEnd()
            }
        }
        return b.toString()
    }
}

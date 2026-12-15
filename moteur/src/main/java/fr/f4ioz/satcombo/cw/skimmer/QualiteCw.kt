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
 * **Is this a CW signal, or noise read as letters?** (the skimmer's guard against false callsigns.) Noise keyed into
 * the fast decoder comes out as « E E I E T S H H 5 » at the decoder's top speed; a real station sends at 5–60 wpm
 * with a dash about three dots long. A trace that fails one of these tests is [Fiabilite.BRUIT]: no text is shown for
 * it and no callsign may come of it.
 */
object QualiteCw {
    enum class Fiabilite(val id: String) { BRUIT("bruit"), DOUTEUX("douteux"), PROBABLE("probable"), SUR("sur") }

    const val WPM_MIN = 5.0
    const val WPM_MAX = 60.0
    /** The letters noise is read as (the shortest characters, and the 5 that is five dots). */
    const val LETTRES_BRUIT = "EITSH5"
    /** A call made of these only is noise: the dots (E I S H 5) and the dashes (T M O 0). */
    const val LETTRES_BRUIT_INDICATIF = "EISH5TMO0"
    /** A text of this many characters or more is judged. */
    const val TEXTE_MIN = 10
    /** Share of [LETTRES_BRUIT] above which a text is noise. */
    const val PART_BRUIT = 0.6

    /** Share of the text's characters (letters and figures) that are one of [LETTRES_BRUIT]; 0 for no text. */
    fun partBruit(texte: String): Double {
        val x = texte.filter { it.isLetterOrDigit() }
        return if (x.isEmpty()) 0.0 else x.count { it in LETTRES_BRUIT }.toDouble() / x.length
    }

    /** The text is mostly noise: E/I/T/S/H/5, or a handful of different characters over and over. */
    fun texteBruit(texte: String): Boolean {
        val x = texte.filter { it.isLetterOrDigit() }
        if (x.length < TEXTE_MIN) return false
        if (partBruit(texte) > PART_BRUIT) return true
        // Low entropy: very few different characters in a long text (real CW has 10 or more in 40).
        return x.length >= 30 && x.toSet().size <= 4
    }

    /** The speed is outside what a person keys (the decoder sticks to its limit on noise); 0: not known yet, not a verdict. */
    fun vitesseHors(wpm: Double) = wpm > 0 && (wpm < WPM_MIN || wpm > WPM_MAX)

    /** The dash over the dot is far from 3 (noise gives 2.0: all marks alike); [trait] 0: not known. */
    fun rythmeIncoherent(trait: Double) = trait > 0 && (trait < 2.3 || trait > 5.0)

    /** A call made of the noise letters only (« E5E », « HH5H », « I5EEEE »): a piece of noise, not a station (unless a list knows it). */
    fun indicatifDeBruit(indicatif: String): Boolean {
        val base = indicatif.substringBefore('/')
        return base.length < 3 || base.all { it in LETTRES_BRUIT_INDICATIF }
    }

    /** A call with a CQ or a DE just before it, or said at least twice in the text. */
    fun contexteIndicatif(texte: String, indicatif: String): Boolean {
        val mots = texte.uppercase().split(Regex("[^A-Z0-9/]+")).filter { it.isNotEmpty() }
        var n = 0
        for ((i, w) in mots.withIndex()) if (w == indicatif) { n++; if (i > 0 && mots[i - 1] in setOf("CQ", "DE", "TEST", "QRZ", "CWT", "R")) return true }
        // « CQCQ DE... » run together: the call right after a DE kept in the word.
        return n >= 2 || Regex("(CQ|DE)" + Regex.escape(indicatif)).containsMatchIn(texte.uppercase().replace(" ", ""))
    }
}

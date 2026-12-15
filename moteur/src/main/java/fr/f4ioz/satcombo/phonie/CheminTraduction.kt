/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

/**
 * Which of the installed language pairs (Argos Translate's, « pl_en ») carry a text from one language to another: the direct
 * pair when there is one (one translation: fewer word-for-word renderings), else through English (two), else none. The same
 * choice as the helper's (satme_phonie.py, `chemin_traduction`), written here for the page and the voice: nothing to do when
 * the language heard is the listener's.
 */
object CheminTraduction {

    /** Whisper's codes that Argos names otherwise. */
    val CODES_ARGOS = mapOf("no" to "nb", "jw" to "jv")

    /** The pairs to chain from [de] to [vers]: empty when nothing is to be translated, null when a pair is missing. */
    fun chemin(de: String, vers: String, paires: Collection<String>): List<String>? {
        val d = CODES_ARGOS[de] ?: de
        if (d.isBlank() || vers.isBlank()) return null
        if (d == vers) return emptyList()
        if ("${d}_$vers" in paires) return listOf("${d}_$vers")
        if (d != "en" && vers != "en" && "${d}_en" in paires && "en_$vers" in paires) return listOf("${d}_en", "en_$vers")
        return null
    }

    /** « direct », « pivot » (through English), « aucune » (the same language), « manque » (a pair missing). */
    fun genre(de: String, vers: String, paires: Collection<String>): String = when (val c = chemin(de, vers, paires)) {
        null -> "manque"
        else -> when (c.size) { 0 -> "aucune"; 1 -> "direct"; else -> "pivot" }
    }

    /** Whether the language heard is already the listener's (no translation asked: said as heard). */
    fun memeLangue(de: String, vers: String): Boolean = de.isNotBlank() && (CODES_ARGOS[de] ?: de) == vers
}

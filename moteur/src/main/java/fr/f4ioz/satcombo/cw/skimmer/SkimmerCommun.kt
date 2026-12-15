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
 * The skimmer's page pieces that TellusMe and SatMe-PC share, read once from this module's resources: the script (`SkC`:
 * words coloured by how sure they were read, the correction editor, the statistics page and the squares' map) and its style.
 */
object SkimmerCommun {
    private fun lis(nom: String): String = SkimmerCommun::class.java.getResourceAsStream("/fr/f4ioz/satcombo/cw/skimmer/$nom")!!.use { it.readBytes().toString(Charsets.UTF_8) }
    val JS: String by lazy { lis("skimmer-commun.js") }
    val CSS: String by lazy { lis("skimmer-commun.css") }
}

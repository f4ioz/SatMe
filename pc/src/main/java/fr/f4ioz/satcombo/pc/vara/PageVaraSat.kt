/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

/**
 * `/vara-sat`: VARA SAT's own page, one screen (the conversation, the waterfall, the link's gauges, the stations heard, STOP),
 * opened by a button of the QO-100 card. Written after TellusMe's `/vara` page (same author). It names the emission routes
 * of [VaraSatPc.ROUTES_EMISSION] from click handlers only; its own test (PageVaraSatTest) reads it.
 */
object PageVaraSat {
    class Rep(val type: String, val corps: ByteArray)
    const val CHEMIN = "/vara-sat"
    private val FICHIERS = mapOf("page.js" to "text/javascript; charset=utf-8")
    private val cache = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private fun ressource(nom: String): ByteArray? = cache[nom]
        ?: PageVaraSat::class.java.getResourceAsStream("/fr/f4ioz/satcombo/pc/vara/$nom")?.use { it.readBytes() }?.also { cache[nom] = it }

    /** The page or its script for a GET of [chemin]; null for anything else. */
    fun sert(methode: String, chemin: String): Rep? {
        if (methode != "GET") return null
        if (chemin == CHEMIN || chemin == "$CHEMIN/") return ressource("page.html")?.let { Rep("text/html; charset=utf-8", it) }
        val nom = chemin.removePrefix("$CHEMIN/").takeIf { chemin.startsWith("$CHEMIN/") } ?: return null
        return ressource(nom)?.takeIf { nom in FICHIERS }?.let { Rep(FICHIERS.getValue(nom), it) }
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import org.json.JSONObject

// The made-up pieces the VARA SAT tests share: nothing of them keys anything.

/** A made-up chain: records what the session asks of it. */
class ChaineFacticeVara : ChaineVara {
    @Volatile var refusPrevu: String? = null
    @Volatile var refusAppui: String? = null
    val journal = java.util.concurrent.CopyOnWriteArrayList<String>()
    @Volatile override var emet = false
    override fun refus() = refusPrevu
    override fun prepare(): String? { journal += "prepare"; return null }
    override fun appuie(distant: Boolean, adresse: String, confirme: Boolean): String? { journal += "appuie confirme=$confirme distant=$distant"; if (refusAppui == null) emet = true; return refusAppui }
    override fun vie(): Boolean { journal += "vie"; return emet }
    override fun relache(raison: String) { journal += "relache $raison"; emet = false }
    override fun etat() = JSONObject().put("destination", "charge").put("gainDb", -40)
    fun appuis() = journal.count { it.startsWith("appuie") }
}

class SonMuetVara : ServeurSon {
    val cartes = HashSet<String>()
    override fun pactl(vararg a: String): String? {
        if (a.toList().take(3) == listOf("list", "short", "sinks")) return cartes.joinToString("\n") { "1\t$it\tx" }
        if (a[0] == "load-module") { cartes += a.first { it.startsWith("sink_name=") }.substringAfter("="); return "7\n" }
        return ""
    }
    override fun lecteur(carte: String, debit: Int): Pair<java.io.OutputStream?, String> = java.io.ByteArrayOutputStream() to ""
    override fun arreteLecteur() {}
    override fun capture(carte: String, recoit: (ShortArray, Int, Int) -> Unit): Pair<(() -> Unit)?, String> = ({ }) to ""
}


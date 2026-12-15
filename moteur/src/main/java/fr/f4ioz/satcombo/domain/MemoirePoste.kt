/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.audio.RepriseCarte
import org.json.JSONObject

/**
 * What goes with each rig, kept per model (« IC9700 », « TS2000 »…): the sound cards (input and output) and, for an Icom,
 * how its sound and link are set. The port and the speed are kept beside, by [MemoireLiaison] (same model key).
 *
 * A card is remembered by its name as Linux lists it (« Device [plughw:3,0] »), and found again by the part before the
 * bracket (« Device »): the number changes at every start, the name does not. When that card is not there, or when
 * several have that name, [carteActuelle] says so: no other card is ever taken instead. Nothing here opens anything.
 */
object MemoirePoste {

    /** The sound and link settings of one rig. Empty text: not remembered. */
    data class Son(
        val entree: String = "",
        val sortie: String = "",
        /** Icom only: "USB" or "RESEAU", and the sound (AF or IF) with its way. */
        val liaison: String = "",
        val sonFi: Boolean = false,
        val fiTransport: String = "",
        val fiCarte: String = "",
        val fiInverse: Boolean = false,
    ) {
        val vide: Boolean get() = this == Son()
    }

    /** What a remembered card became in the list of the cards now present. */
    sealed class Carte {
        /** Nothing was remembered. */
        object Aucune : Carte()
        data class Trouvee(val nom: String) : Carte()
        /** Not plugged, or several of that name: [message] says it plainly. */
        data class Absente(val voulue: String, val message: String) : Carte()
    }

    /** The card now present for [voulue] among [noms]: never another model's. [role]: « d'entrée », « de sortie » (for the message). */
    fun carteActuelle(voulue: String, noms: List<String>, role: String = ""): Carte {
        if (voulue.isBlank()) return Carte.Aucune
        noms.firstOrNull { it == voulue }?.let { return Carte.Trouvee(it) }
        val l = noms.filter { RepriseCarte.memeCarte(voulue, it) }
        val quoi = "carte son " + (if (role.isBlank()) "" else "$role ") + "« $voulue »"
        return when {
            l.size == 1 -> Carte.Trouvee(l[0])
            l.isEmpty() -> Carte.Absente(voulue, "$quoi absente (non branchée) : aucune autre prise à sa place")
            else -> Carte.Absente(voulue, "$quoi : plusieurs cartes portent ce nom, aucune prise au hasard")
        }
    }

    private fun racine(json: String?): JSONObject = runCatching { JSONObject(json ?: "") }.getOrDefault(JSONObject())

    fun lit(json: String?, modele: String): Son? {
        val o = racine(json).optJSONObject(modele) ?: return null
        return Son(o.optString("entree"), o.optString("sortie"), o.optString("liaison"), o.optBoolean("sonFi"),
            o.optString("fiTransport"), o.optString("fiCarte"), o.optBoolean("fiInverse")).takeIf { !it.vide }
    }

    /** The whole memory with [modele]'s entry replaced by [s]. */
    fun ecrit(json: String?, modele: String, s: Son): String {
        val r = racine(json)
        r.put(modele, JSONObject().put("entree", s.entree).put("sortie", s.sortie).put("liaison", s.liaison).put("sonFi", s.sonFi)
            .put("fiTransport", s.fiTransport).put("fiCarte", s.fiCarte).put("fiInverse", s.fiInverse))
        return r.toString()
    }

    /** The memory without [modele]. */
    fun oublie(json: String?, modele: String): String = racine(json).also { it.remove(modele) }.toString()

    fun modeles(json: String?): List<String> = racine(json).keys().asSequence().toList()

    /** « Device [plughw:3,0] » → « Device » : what the operator recognises. */
    fun nomCourt(carte: String): String = carte.replace(Regex("\\s*\\[[^]]*]\\s*$"), "").trim()
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import org.json.JSONArray
import org.json.JSONObject

/**
 * The messages this station sent, and what became of each: a numbered message (« {12 ») is answered by its
 * addressee with « ack12 » (or « rej12 »), which this station hears like any other frame (a satellite's
 * digipeater, an iGate, the radio's own decoder). No answer after [DELAI_ACCUSE_MS] is said as it is: the
 * message may have been heard, or not — sending again is a click, never automatic.
 */
object SuiviEnvois {

    enum class Etat(val cle: String) { ATTENTE("attente"), ACQUITTE("acquitte"), REFUSE("refuse"), SANS_ACCUSE("sans_accuse"), SANS_NUMERO("sans_numero") }

    data class Envoi(val t: Long, val dest: String, val texte: String, val id: String?, val etat: Etat, val accuseMs: Long?)

    /** After this a numbered message with no answer is shown as unanswered. */
    const val DELAI_ACCUSE_MS = 15 * 60_000L

    /** The messages [moi] sent in [paquets] (any order), newest first, each with its answer. */
    fun derive(paquets: List<Paquet>, moi: String, maintenant: Long, max: Int = 30): List<Envoi> {
        val accuses = paquets.filter { !it.emis && it.type == TypeAprs.ACCUSE && MessagesAprs.pourMoi(it.destinataire, moi) }
        return paquets.asSequence().filter { it.emis && it.type == TypeAprs.MESSAGE && it.destinataire != null }
            .sortedByDescending { it.quand }.take(max).map { p ->
                val dest = (p.destinataire ?: "").trim()
                val id = p.idMessage?.takeIf { it.isNotBlank() }
                val rep = id?.let { i -> accuses.filter { a -> a.idMessage == i && MessagesAprs.base(a.source) == MessagesAprs.base(dest) && a.quand >= p.quand - 2_000L }.minByOrNull { it.quand } }
                val etat = when {
                    id == null -> Etat.SANS_NUMERO
                    rep != null -> if ((rep.message ?: "").startsWith("rej")) Etat.REFUSE else Etat.ACQUITTE
                    maintenant - p.quand > DELAI_ACCUSE_MS -> Etat.SANS_ACCUSE
                    else -> Etat.ATTENTE
                }
                Envoi(p.quand, dest, p.message.orEmpty(), id, etat, rep?.quand)
            }.toList()
    }

    fun json(l: List<Envoi>): JSONArray = JSONArray(l.map { e ->
        JSONObject().put("t", e.t).put("a", e.dest).put("texte", e.texte).put("id", e.id ?: JSONObject.NULL)
            .put("etat", e.etat.cle).put("accuseMs", e.accuseMs ?: JSONObject.NULL)
    })
}

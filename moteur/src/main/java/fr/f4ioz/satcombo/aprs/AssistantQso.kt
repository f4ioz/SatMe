/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import fr.f4ioz.satcombo.location.Maidenhead

/**
 * A contact through a satellite's digipeater, step by step: who is on the
 * pass, who calls, who called me, what to answer, and when the exchange went
 * both ways. Read from the frames alone; it proposes, the operator sends.
 */
object AssistantQso {

    /** Where the exchange with a station stands, from the least to the most advanced. */
    enum class Etape {
        /** Heard through the satellite, nothing more. */
        ENTENDUE,
        /** Calls CQ (its status or a message says so). */
        APPELLE_CQ,
        /** I wrote to it; nothing came back yet. */
        APPELEE,
        /** It wrote to me; I have not answered since. */
        M_APPELLE,
        /** Messages went both ways and mine was heard (answered, acknowledged or repeated by the satellite). */
        ECHANGE,
    }

    class Ligne(
        val indicatif: String,
        val etape: Etape,
        /** Its last frame heard. */
        val quandMs: Long,
        val carre: String?,
        /** Its last words: its message to me if any, else its status or comment. */
        val dernier: String,
        /** My last message to it, and whether the satellite was heard repeating it. */
        val monDernier: String?,
        val monDernierRepete: Boolean,
        /** Its numbered message to me that I have not acknowledged. */
        val aAccuser: String?,
        /** What to send next, ready to edit (67 characters at most). */
        val reponse: String,
    )

    /** My last frame sent, and whether it came back from the satellite (the proof that it went up). */
    class MonEnvoi(val texte: String, val quandMs: Long, val repete: Boolean, val repeteMs: Long)

    /** A pass's worth of frames: who was heard this long before [maintenant] counts as « on the pass ». */
    const val FENETRE_MS = 20 * 60_000L

    private fun base(c: String?) = AprsJeu.base(c)
    private fun texteDe(p: Paquet) = (p.message ?: p.commentaire).trim()
    private fun appelleCq(p: Paquet) = Regex("(^|[^A-Z])CQ([^A-Z]|$)").containsMatchIn(texteDe(p).uppercase())

    /** [sent] heard again from the satellite: the same frame from my callsign, repeated, after it left. */
    private fun revenu(sent: Paquet, paquets: List<Paquet>): Paquet? = paquets.firstOrNull {
        !it.emis && it.viaIss && base(it.source) == base(sent.source) && it.type == sent.type && it.quand >= sent.quand - 3_000L &&
            it.quand <= sent.quand + 60_000L && it.destinataire == sent.destinataire && texteDe(it) == texteDe(sent)
    }

    fun monDernierEnvoi(paquets: List<Paquet>, moi: String, maintenant: Long, fenetreMs: Long = FENETRE_MS): MonEnvoi? {
        if (base(moi).isEmpty()) return null
        val p = paquets.filter { it.emis && it.quand >= maintenant - fenetreMs }.maxByOrNull { it.quand } ?: return null
        val r = revenu(p, paquets)
        return MonEnvoi(p.trame.tnc2().substringAfter(':'), p.quand, r != null, r?.quand ?: 0L)
    }

    /**
     * The stations of the pass, the ones to answer first: who wrote to me, who
     * calls CQ, who I called, the exchanges done, then the others, newest first.
     */
    fun lignes(paquets: List<Paquet>, moi: String, monCarre: String, maintenant: Long, fenetreMs: Long = FENETRE_MS): List<Ligne> {
        val b = base(moi)
        if (b.isEmpty()) return emptyList()
        val recents = paquets.filter { it.quand >= maintenant - fenetreMs && it.quand <= maintenant + 60_000L }
        val loc = monCarre.trim().uppercase().take(4).takeIf { it.length == 4 }
        // Who is there: heard through a satellite (not the satellite's own beacon), or writing to me whatever the way.
        val presents = recents.filter { !it.emis && base(it.source) != b && base(it.source) !in AprsJeu.SERVEURS &&
            ((it.viaIss && StationsAprs.satellite(it.trame.source) == null) || (it.type == TypeAprs.MESSAGE && base(it.destinataire) == b)) }
            .groupBy { base(it.source) }
        // And who I wrote to, even unheard so far.
        val appeles = recents.filter { it.emis && it.type == TypeAprs.MESSAGE && base(it.destinataire).let { d -> d.isNotEmpty() && d !in AprsJeu.SERVEURS && d != b } }
            .groupBy { base(it.destinataire) }
        return (presents.keys + appeles.keys).distinct().map { qui ->
            val siens = presents[qui].orEmpty().sortedBy { it.quand }
            val miens = appeles[qui].orEmpty().sortedBy { it.quand }
            val versMoi = siens.filter { it.type == TypeAprs.MESSAGE && base(it.destinataire) == b }
            val accuses = recents.filter { !it.emis && it.type == TypeAprs.ACCUSE && base(it.source) == qui && base(it.destinataire) == b }
            val dernierSien = versMoi.lastOrNull()
            val dernierMien = miens.lastOrNull()
            val monRepete = dernierMien?.let { revenu(it, recents) != null } ?: false
            // Mine got there: it answered after it, acknowledged it, or the satellite repeated it.
            val entendu = miens.any { m -> versMoi.any { it.quand > m.quand } || accuses.any { it.idMessage != null && it.idMessage == m.idMessage } || revenu(m, recents) != null }
            val etape = when {
                versMoi.isNotEmpty() && entendu -> Etape.ECHANGE
                dernierSien != null && (dernierMien == null || dernierMien.quand < dernierSien.quand) -> Etape.M_APPELLE
                dernierMien != null -> Etape.APPELEE
                siens.any { appelleCq(it) } -> Etape.APPELLE_CQ
                else -> Etape.ENTENDUE
            }
            val mesAccuses = recents.filter { it.emis && it.type == TypeAprs.ACCUSE && base(it.destinataire) == qui }.mapNotNull { it.idMessage }.toSet()
            val pos = paquets.filter { base(it.source) == qui && it.lat != null && !it.posCalculee }.maxByOrNull { it.quand }
            val nom = (siens.lastOrNull()?.source ?: dernierMien?.destinataire ?: qui).trim().uppercase()
            Ligne(nom, etape, siens.lastOrNull()?.quand ?: dernierMien?.quand ?: maintenant,
                pos?.let { Maidenhead.fromLatLon(it.lat!!, it.lon!!).take(4).uppercase() },
                (dernierSien ?: siens.lastOrNull { texteDe(it).isNotEmpty() })?.let { texteDe(it) } ?: "",
                dernierMien?.let { texteDe(it) }, monRepete,
                versMoi.lastOrNull { it.idMessage != null && it.idMessage !in mesAccuses }?.idMessage,
                reponse(etape, loc, dernierMien?.let { texteDe(it) }))
        }.sortedWith(compareBy<Ligne> { ordre(it.etape) }.thenByDescending { it.quandMs })
    }

    private fun ordre(e: Etape) = when (e) { Etape.M_APPELLE -> 0; Etape.APPELLE_CQ -> 1; Etape.APPELEE -> 2; Etape.ENTENDUE -> 3; Etape.ECHANGE -> 4 }

    /** The usual words of a digipeater contact, short: there is one frame's room and a few minutes of pass. */
    fun reponse(e: Etape, monCarre: String?, monDernier: String? = null): String {
        val de = monCarre?.let { " $it" } ?: ""
        return AprsEmission.ascii(when (e) {
            Etape.M_APPELLE -> "QSL$de, 73 via ISS"
            Etape.APPELLE_CQ -> "Hello de$de via ISS, QSL?"
            Etape.APPELEE -> monDernier?.takeIf { it.isNotBlank() } ?: "Hello de$de via ISS, QSL?"
            Etape.ENTENDUE -> "Hello de$de via ISS"
            Etape.ECHANGE -> "73, merci pour le QSO via ISS"
        }).take(AprsEmission.LONGUEUR_MESSAGE)
    }
}

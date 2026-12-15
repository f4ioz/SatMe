/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

/**
 * The pile-up of FT4/FT8: the stations calling this one (or answering its CQ), in the order they should be answered.
 * Pure logic, the time and what is known given: nothing is sent from here — the operator clicks one of them, or the
 * automation (behind its lock) takes the first of this list.
 *
 * Several criteria may be ticked; they apply in a fixed order of importance (a new country, then the shortest time left
 * before the satellite's LOS, then the farthest, then the strongest, then the first to have called), the last ones breaking
 * the ties of the first. Stations already worked go to the end (or out of the list when [ignoreFaits]).
 */
object Pileup {
    enum class Critere(val id: String, val libelle: String) {
        PAYS("pays", "nouveau pays d'abord"),
        LOS("los", "plus pressé par le LOS d'abord"),
        LOIN("loin", "plus loin d'abord"),
        FORT("fort", "plus fort d'abord"),
        ARRIVEE("arrivee", "premier arrivé d'abord");
        companion object { fun de(id: String) = values().firstOrNull { it.id == id.trim().lowercase() } }
    }

    /** Simple and sensible: a new country first, the one about to lose the satellite next (when one is followed), then the strongest. */
    val DEFAUT: Set<Critere> = setOf(Critere.PAYS, Critere.LOS, Critere.FORT)

    /** A station calling: [premiere] and [derniere] are the starts (UTC ms) of the first and the last slot it called in. */
    data class Appel(
        val indicatif: String, val locator: String?, val snrDb: Int, val dt: Double, val hz: Int,
        val premiere: Long, val derniere: Long, val texte: String,
    )

    /** A contact written to the log this recently takes the station out of the calling lists (a far older one only marks it « déjà »). */
    const val RECENT_MS = 12 * 3_600_000L

    /**
     * What the log knows: the callsigns worked (bare), the countries (DXCC names) and the squares (4 characters); [recents]: the bare
     * callsigns worked within [RECENT_MS] and when (UTC ms): they are not in the pile-up any more, whatever else is ticked.
     */
    data class Connu(
        val indicatifs: Set<String> = emptySet(), val pays: Set<String> = emptySet(), val carres: Set<String> = emptySet(),
        val recents: Map<String, Long> = emptyMap(),
    )

    /** One contact of the log, as [connuDe] needs it: callsign, their locator, the satellite (empty: terrestrial), the downlink (MHz), when. */
    data class Contact(val indicatif: String, val locator: String, val satellite: String, val descenteMhz: Double, val tMs: Long)

    /**
     * What the log knows for the traffic under way. The callsigns and the recent contacts (« already worked », « just noted ») always come
     * from the whole log. The countries and squares worked (« nouveau pays », « nouveau locator ») depend on where one works: on a satellite,
     * the whole log, as before; terrestrial ([terrestre]), the terrestrial contacts only (no satellite), of the band [bande] when known
     * (an ADIF band, « 2m »). On 14/12 the 4546 satellite contacts made JO31 and Germany « worked » and the CQ of DJ8VW (JO31), heard
     * twelve times on 144.174 MHz, was never called by itself, while the station had 4 terrestrial contacts in all.
     */
    fun connuDe(contacts: List<Contact>, terrestre: Boolean, bande: String?, paysDe: (String) -> String?, maintenantMs: Long): Connu {
        val ici = if (!terrestre) contacts else contacts.filter { c ->
            c.satellite.isBlank() && (bande.isNullOrBlank() || fr.f4ioz.satcombo.data.Adif.band(c.descenteMhz) == bande)
        }
        // The contacts that make a station « already worked » (out of the calling lists, never called again by itself): on a satellite the
        // whole log of the last [RECENT_MS] (the coeur keeps those of the pass under way); terrestrial, those of the band on this UTC day only
        // (a satellite contact, another band, or yesterday's do not count) (option C, 14/12).
        val doublons = if (!terrestre) recents(contacts.map { it.indicatif to it.tMs }, maintenantMs) else {
            val jour = DoublonPassage.debutJourUtc(maintenantMs)
            val m = HashMap<String, Long>()
            for (c in ici) {
                if (c.indicatif.isBlank() || c.tMs < jour || c.tMs > maintenantMs + 60_000L) continue
                val b = base(c.indicatif.uppercase()); if (c.tMs > (m[b] ?: Long.MIN_VALUE)) m[b] = c.tMs
            }
            m
        }
        return Connu(contacts.map { base(it.indicatif) }.toHashSet(),
            ici.mapNotNull { paysDe(it.indicatif) }.toHashSet(),
            ici.mapNotNull { it.locator.trim().uppercase().take(4).takeIf { l -> l.length == 4 } }.toHashSet(),
            doublons)
    }

    /** The bare callsigns worked within [RECENT_MS] before [maintenantMs], from (callsign, time of the contact) of the log. */
    fun recents(contacts: List<Pair<String, Long>>, maintenantMs: Long): Map<String, Long> {
        val m = HashMap<String, Long>()
        for ((c, t) in contacts) {
            if (c.isBlank() || t > maintenantMs + 60_000L || maintenantMs - t > RECENT_MS) continue
            val b = base(c.uppercase()); if (t > (m[b] ?: Long.MIN_VALUE)) m[b] = t
        }
        return m
    }

    data class Ligne(
        val appel: Appel, val pays: String?, val km: Int?,
        val nouveauPays: Boolean, val nouveauCarre: Boolean, val dejaContacte: Boolean, val memePays: Boolean,
        /** Seconds before this station loses the satellite (null: no satellite followed, or it does not see it). */
        val restantS: Long?,
        /** How many slots ago it called last. */
        val creneaux: Int,
        val rang: Int,
    )

    /** The bare callsign (no /P, /MM, no brackets). */
    fun base(c: String): String = Ft8Qso.base(c).substringBefore('/')

    /**
     * The calls to answer, from the lines heard. [appels]: one per station, already gathered ([depuis]). [paysDe]: the DXCC name of
     * a callsign; [kmDe]: its distance from here (km); [restantS]: seconds left before its LOS. Those whose last call is older than
     * [purge] slots are dropped (they left). Best first.
     */
    fun file(
        appels: List<Appel>, criteres: Set<Critere>, connu: Connu, paysDe: (String) -> String?, kmDe: (Appel) -> Int?,
        restantS: (Appel) -> Long?, maintenantMs: Long, dureeMs: Long, purge: Int = 4, ignoreFaits: Boolean = false,
    ): List<Ligne> {
        val lignes = appels.mapNotNull { a ->
            val creneaux = ((maintenantMs - a.derniere) / dureeMs).toInt().coerceAtLeast(0)
            if (creneaux > purge) return@mapNotNull null
            val pays = paysDe(a.indicatif)
            // Just written to the log: gone from the list at once, and its later calls (73, RR73 again) do not bring it back.
            if (base(a.indicatif) in connu.recents) return@mapNotNull null
            val deja = base(a.indicatif) in connu.indicatifs
            if (deja && ignoreFaits) return@mapNotNull null
            val carre = a.locator?.trim()?.uppercase()?.take(4)?.takeIf { it.length == 4 }
            Ligne(a, pays, kmDe(a), nouveauPays = pays != null && pays !in connu.pays, nouveauCarre = carre != null && carre !in connu.carres,
                dejaContacte = deja, memePays = pays != null && pays in connu.pays, restantS = restantS(a), creneaux = creneaux, rang = 0)
        }
        val ordre = Comparator<Ligne> { x, y ->
            // Worked stations last, whatever the criteria.
            var c = x.dejaContacte.compareTo(y.dejaContacte)
            if (c == 0 && Critere.PAYS in criteres) {
                c = y.nouveauPays.compareTo(x.nouveauPays)
                if (c == 0) c = y.nouveauCarre.compareTo(x.nouveauCarre)
            }
            // The least time left first; a station that does not see the satellite after those that do.
            if (c == 0 && Critere.LOS in criteres) c = (x.restantS ?: Long.MAX_VALUE).compareTo(y.restantS ?: Long.MAX_VALUE)
            if (c == 0 && Critere.LOIN in criteres) c = (y.km ?: -1).compareTo(x.km ?: -1)
            if (c == 0 && Critere.FORT in criteres) c = y.appel.snrDb.compareTo(x.appel.snrDb)
            if (c == 0 && Critere.ARRIVEE in criteres) c = x.appel.premiere.compareTo(y.appel.premiere)
            // Always the same order for the same list: the strongest, then the callsign.
            if (c == 0) c = y.appel.snrDb.compareTo(x.appel.snrDb)
            if (c == 0) c = x.appel.indicatif.compareTo(y.appel.indicatif)
            c
        }
        return lignes.sortedWith(ordre).mapIndexed { i, l -> l.copy(rang = i + 1) }
    }

    /**
     * The stations calling [moi] in the lines heard ([Ft8Qso.Recu], any order): the line is for [moi] and not from [moi]; one
     * [Appel] per station (its newest line gives the report and the text; the first and last slot it called in). A station whose
     * newest line is its 73 (or RR73) is done, not calling any more.
     */
    fun appelants(lignes: List<Ft8Qso.Recu>, moi: String, deMoi: (Ft8Qso.Recu) -> Boolean = { false }): List<Appel> {
        val qso = Ft8Qso(moi)
        val m = base(moi)
        return lignes.filter { l -> l.appelant != null && base(l.appelant) != m && qso.pourMoi(l) && !deMoi(l) }
            .groupBy { base(it.appelant!!) }
            .mapNotNull { (_, l) ->
                val recent = l.maxByOrNull { it.tranche }!!
                val fini = Ft8Qso.bout(recent.texte).let { it is Ft8Qso.Bout.Accuse && it.mot == "73" }
                if (fini) null else Appel(recent.appelant!!, recent.locator ?: l.firstNotNullOfOrNull { it.locator }, recent.snrDb, 0.0,
                    recent.frequenceHz, l.minOf { it.tranche }, recent.tranche, recent.texte)
            }
    }

    /** « Tail-ending »: the stations that just finished a contact with another (their 73 or RR73 to someone else), free next: the newest first. */
    fun fins(lignes: List<Ft8Qso.Recu>, moi: String, maintenantMs: Long, dureeMs: Long, creneaux: Int = 2): List<Ft8Qso.Recu> {
        val qso = Ft8Qso(moi)
        val m = base(moi)
        return lignes.filter { l -> l.appelant != null && base(l.appelant) != m && !qso.pourMoi(l) && maintenantMs - l.tranche <= creneaux * dureeMs + dureeMs &&
            Ft8Qso.bout(l.texte).let { it is Ft8Qso.Bout.Accuse } }
            .distinctBy { base(it.appelant!!) }.sortedByDescending { it.tranche }
    }
}

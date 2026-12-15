/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import java.util.Locale

/**
 * The links between the FT4/FT8 stations of a pass, through the satellite, and the pass's summary of contacts and CQs.
 *
 * A message heard is a transmission of its sender ([JournalFt.Decode.appelant]) to the station it names first ([appele]): the sender goes up
 * to the satellite (the *uplink*, the transmitting station), the called station hears it down (the *downlink*, the receiving one). At the next
 * message the roles are swapped. Each message is one link, drawn where the two locators say they are; a station is placed from the moment its
 * locator was known (any message of the pass carrying a square, or a locator already known: the log's), and stays at it for the rest of the pass.
 *
 * Two stations that exchange form a *contact* (opened by their first message, kept while they keep talking, closed by RR73, RRR or 73 or by a
 * silence of [SILENCE_CRENEAUX] slots (a minute in FT4)); a station calling CQ is listed with who answered it.
 */
object LiaisonsFt {
    /** A message's link shows this long, the last [FONDU_MS] fading. */
    const val LIEN_MS = 14_000L
    const val FONDU_MS = 4_000L
    /** A contact ends after this many slots without a message between its two stations. */
    const val SILENCE_CRENEAUX = 8
    /** Where a station's locator came from, for the table: this pass's messages, another pass of the same day, the log. */
    const val ORIGINE_PASSAGE = "passage"; const val ORIGINE_JOUR = "jour"; const val ORIGINE_CARNET = "carnet"
    /** Never more links than this for a pass (the latest). */
    const val MAX_LIENS = 600

    /** A message's link: [tx] (the sender: uplink) and [rx] (the called: downlink), their places when known. */
    data class Lien(
        val deMs: Long, val finMs: Long, val tx: String, val rx: String,
        val txLat: Double?, val txLon: Double?, val rxLat: Double?, val rxLon: Double?,
    )

    /** An exchange between two stations ([a] called first, or answered the CQ of [b]… in the order of the first message: [a] sent it). */
    data class Contact(
        val a: String, val b: String, val debutMs: Long, val finMs: Long, val messages: Int, val etapes: List<String>, val complet: Boolean,
        val locA: String, val locB: String, val mode: String, val distanceKm: Int?, val avecMoi: Boolean,
        /** Which way the stations were heard: « → » [a] heard sending to [b] only, « ← » [b] only, « ↔ » both ways. */
        val cotes: String = "",
        /** Where each locator came from: [ORIGINE_PASSAGE], [ORIGINE_JOUR] (another pass of the day), [ORIGINE_CARNET] or "" (unknown). */
        val origA: String = "", val origB: String = "",
    ) { val dureeS: Long get() = (finMs - debutMs) / 1000 }

    /** A station that called CQ: how many times, from when to when, and who came back. */
    data class Cq(
        val qui: String, val locator: String, val nb: Int, val premiereMs: Long, val derniereMs: Long, val repondus: List<String>, val moi: Boolean,
        val orig: String = "",
    )

    data class Resultat(val liens: List<Lien>, val contacts: List<Contact>, val cqs: List<Cq>)

    /** What a message says, from its last word: « appel », « locator », « rapport », « R-rapport », « RRR », « RR73 », « 73 ». */
    fun etape(d: JournalFt.Decode): String {
        val mots = d.message.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val fin = mots.lastOrNull()?.removePrefix("<")?.removeSuffix(">")?.uppercase() ?: return "appel"
        return when {
            fin == "73" -> "73"
            fin == "RR73" -> "RR73"
            fin == "RRR" -> "RRR"
            Regex("^R[+-]\\d+$").matches(fin) -> "R-rapport"
            Regex("^[+-]\\d+$").matches(fin) -> "rapport"
            // Only a third word can be a locator, and a four-character one: a message has no six-character grid, and a token like AO50RQ in
            // « F4IOZ AO50RQ » is a callsign that merely has a locator's shape (a CQ read as a locator put stations in the Pacific).
            mots.size >= 3 && Regex("^[A-R]{2}\\d{2}$").matches(fin) && fin != "RR73" -> "locator"
            else -> "appel"
        }
    }

    private fun base(c: String): String = c.trim().uppercase().let { u ->
        val parts = u.split('/'); if (parts.size < 2) u else parts.maxByOrNull { it.length } ?: u
    }

    private fun cle(c: String) = c.trim().uppercase().removePrefix("<").removeSuffix(">")

    /**
     * The links, the contacts and the CQs of the pass's decodes. [connus]: locators already known by callsign (the log's), [moi] my callsign,
     * [centre]: a locator's middle, null when it is not one.
     */
    fun analyse(l: List<JournalFt.Decode>, moi: String, connus: Map<String, String>, jour: Map<String, String> = emptyMap(),
                centre: (String) -> Pair<Double, Double>?): Resultat {
        val ds = l.filter { !it.appelant.isNullOrBlank() }.sortedBy { it.tMs }
        // The locator of each station as it became known.
        val sues = HashMap<String, ArrayList<Pair<Long, String>>>()
        for (d in ds) {
            val loc = d.locator?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && centre(it) != null } ?: continue
            sues.getOrPut(cle(d.appelant!!)) { ArrayList() } += JournalFt.instant(d) to loc
        }
        val conn = connus.mapKeys { cle(it.key) }
        fun loc(c: String, t: Long): String? {
            val k = cle(c)
            return sues[k]?.lastOrNull { it.first <= t }?.second ?: conn[k] ?: conn[base(k)]
        }
        // The table's locator of a station and where it came from: this pass first, then another pass of the day, then the log.
        val joursK = jour.mapKeys { cle(it.key) }
        fun locOrigine(c: String): Pair<String, String> {
            val k = cle(c)
            sues[k]?.lastOrNull()?.let { return it.second to ORIGINE_PASSAGE }
            (joursK[k] ?: joursK[base(k)])?.takeIf { centre(it) != null }?.let { return it to ORIGINE_JOUR }
            (conn[k] ?: conn[base(k)])?.takeIf { it.isNotBlank() }?.let { return it to ORIGINE_CARNET }
            return "" to ""
        }
        fun place(c: String, t: Long): Pair<Double, Double>? = loc(c, t)?.let { centre(it) }
        val moiK = cle(moi)

        val liens = ArrayList<Lien>()
        // A message to a hashed station we could not name (« <...> ») is not an exchange between two known stations.
        val echanges = ds.filter { !it.appele.isNullOrBlank() && cle(it.appele!!).let { a -> a.isNotEmpty() && a != "..." } && cle(it.appele!!) != cle(it.appelant!!) && !JournalFt.estCq(it) }
        for (d in echanges) {
            val t = JournalFt.instant(d)
            val a = place(d.appelant!!, t); val b = place(d.appele!!, t)
            liens += Lien(t, t + LIEN_MS, cle(d.appelant), cle(d.appele), a?.first, a?.second, b?.first, b?.second)
        }

        // The contacts: one per pair, opened by the first message between them, closed by RR73 / RRR / 73 or by a silence.
        class Ouvert(val a: String, val b: String, var debut: Long, var fin: Long, var n: Int, val etapes: ArrayList<String>, var complet: Boolean, val mode: String) {
            var ab = false; var ba = false
            /** A closure (RR73 / RRR / 73) seen, and an ordinary step seen before the first one. */
            var cloture = false; var avantCloture = false
        }
        val ouverts = HashMap<Pair<String, String>, Ouvert>()
        val contacts = ArrayList<Contact>()
        fun ferme(o: Ouvert) {
            val (la, oa) = locOrigine(o.a); val (lb, ob) = locOrigine(o.b)
            // The same square twice says nothing about the distance (0): left empty.
            val km = if (la.isNotEmpty() && lb.isNotEmpty()) JournalPassage.distanceKm(la, lb)?.takeIf { it > 0 } else null
            // Complete: a closure seen after an exchange (a step before it, or both stations heard) — a lone 73 or RR73 is not a contact seen.
            val complet = o.cloture && o.n >= 2 && ((o.ab && o.ba) || o.avantCloture)
            contacts += Contact(o.a, o.b, o.debut, o.fin, o.n, o.etapes.toList(), complet, la, lb, o.mode, km, o.a == moiK || o.b == moiK,
                if (o.ab && o.ba) "↔" else if (o.ab) "→" else "←", oa, ob)
        }
        for (d in echanges) {
            val t = JournalFt.instant(d); val a = cle(d.appelant!!); val b = cle(d.appele!!)
            val paire = if (a < b) a to b else b to a
            val silence = SILENCE_CRENEAUX * JournalFt.dureeTranche(d.mode)
            var o = ouverts[paire]
            if (o != null && (t - o.fin > silence || (o.cloture && JournalFt.instant(d) - o.fin > JournalFt.dureeTranche(d.mode) * 2))) { ferme(o); ouverts.remove(paire); o = null }
            if (o == null) { o = Ouvert(a, b, t, t, 0, ArrayList(), false, d.mode.uppercase()); ouverts[paire] = o }
            val e = etape(d)
            o.fin = t; o.n++
            if (o.etapes.lastOrNull() != e) o.etapes += e
            if (a == o.a) o.ab = true else o.ba = true
            if (e == "RR73" || e == "RRR" || e == "73") o.cloture = true else if (!o.cloture) o.avantCloture = true
        }
        ouverts.values.forEach { ferme(it) }
        contacts.sortBy { it.debutMs }

        // The CQs, with who came back (a station that called the CQer within the contact opened just after).
        val parCq = ds.filter { JournalFt.estCq(it) }.groupBy { cle(it.appelant!!) }
        val cqs = parCq.map { (qui, v) ->
            val premiere = JournalFt.instant(v.minByOrNull { it.tMs }!!); val derniere = JournalFt.instant(v.maxByOrNull { it.tMs }!!)
            val marge = SILENCE_CRENEAUX * JournalFt.dureeTranche(v.first().mode)
            // Who came back: a station whose exchange with the CQer was opened by *its* message to him, within the CQ's calls and the silence after.
            val repondus = contacts.filter { c -> c.b == qui && c.a != qui && c.debutMs in (premiere - JournalFt.dureeTranche(v.first().mode))..(derniere + marge) }
                .map { c -> c.a }.distinct()
            val (lq, oq) = locOrigine(qui)
            Cq(qui, lq, v.distinctBy { it.tMs }.size, premiere, derniere, repondus, qui == moiK, oq)
        }.sortedBy { it.premiereMs }
        return Resultat(liens.takeLast(MAX_LIENS), contacts, cqs)
    }

    /** How visible a link is at [t]: 1 while it stays, fading over its last [FONDU_MS], 0 outside. */
    fun alpha(k: Lien, t: Long): Double = when {
        t < k.deMs || t > k.finMs -> 0.0
        k.finMs - t >= FONDU_MS -> 1.0
        else -> ((k.finMs - t).toDouble() / FONDU_MS).coerceIn(0.0, 1.0)
    }

    fun visibles(l: List<Lien>, t: Long): List<Lien> = l.filter { alpha(it, t) > 0.0 }

    private fun csv(s: String): String = if (s.any { it == ';' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private fun hms(ms: Long) = java.text.SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    /** The origin of a locator in words. */
    fun origine(o: String, en: Boolean = false): String = when (o) {
        ORIGINE_PASSAGE -> if (en) "this pass" else "ce passage"
        ORIGINE_JOUR -> if (en) "another pass" else "autre passage"
        ORIGINE_CARNET -> if (en) "log" else "carnet"
        else -> ""
    }

    /** The contacts then the CQs as a CSV file (« ; » separated, UTC times), headers in [en] English or French. */
    fun csv(r: Resultat, en: Boolean = false): String {
        val sb = StringBuilder("﻿")
        sb.append(if (en) "Contact;Start (UTC);End (UTC);Duration (s);Station A;Locator A;Station B;Locator B;Distance (km);Mode;Steps;Complete;Mine;Heard;Locator A from;Locator B from\n"
            else "Contact;Début (UTC);Fin (UTC);Durée (s);Station A;Locator A;Station B;Locator B;Distance (km);Mode;Étapes;Complet;Moi;Côtés;Locator A d'où;Locator B d'où\n")
        r.contacts.forEachIndexed { i, c ->
            sb.append(listOf((i + 1).toString(), hms(c.debutMs), hms(c.finMs), c.dureeS.toString(), c.a, c.locA, c.b, c.locB, c.distanceKm?.toString() ?: "", c.mode,
                c.etapes.joinToString(" › "), if (c.complet) (if (en) "yes" else "oui") else (if (en) "no" else "non"), if (c.avecMoi) "x" else "", c.cotes, origine(c.origA, en), origine(c.origB, en)).joinToString(";") { csv(it) }).append('\n')
        }
        sb.append('\n').append(if (en) "CQ;First (UTC);Last (UTC);Calls;Station;Locator;Answered by;Mine\n" else "CQ;Premier (UTC);Dernier (UTC);Appels;Station;Locator;Réponses de;Moi\n")
        r.cqs.forEachIndexed { i, c ->
            sb.append(listOf((i + 1).toString(), hms(c.premiereMs), hms(c.derniereMs), c.nb.toString(), c.qui, c.locator, c.repondus.joinToString(" "), if (c.moi) "x" else "")
                .joinToString(";") { csv(it) }).append('\n')
        }
        return sb.toString()
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.json.JSONArray
import org.json.JSONObject

/**
 * The FT4/FT8 pass's summary, read after the pass (LOS) or on demand: the stations heard, the contacts finished and those left on the way
 * (with the step reached), how many of my transmissions came back as an echo, and the likely cause in plain words.
 *
 * Pure: it reads the transmissions' journal ([JournalTx], `AAAAMMJJ-tx.tsv`) and the messages heard ([JournalFt.Decode]); nothing is written.
 */
object BilanPassageFt {

    /** A TX line: a message really sent. */
    data class Tx(val tranche: Long, val mode: String, val sat: String, val message: String, val partenaire: String, val tonHz: Int, val cibleHz: Int)

    /** An RX line: my own message decoded back on the satellite. */
    data class Echo(val tranche: Long, val mode: String, val sat: String, val message: String, val entenduHz: Int, val dtS: Double, val snr: Int, val tonHz: Int, val cibleHz: Int)

    data class Journal(val tx: List<Tx>, val echos: List<Echo>)

    /** The journal's TX and RX lines (SAUT lines, comments and broken lines left out). */
    fun litJournal(texte: String): Journal {
        val tx = ArrayList<Tx>(); val rx = ArrayList<Echo>()
        for (l in texte.lineSequence()) {
            if (l.isBlank() || l.startsWith("#")) continue
            val c = l.split('\t')
            runCatching {
                when (c[0]) {
                    "TX" -> if (c.size >= 9) tx += Tx(c[1].toLong(), c[2], c[3], c[4], c[5], c[7].toInt(), c[8].toInt())
                    "RX" -> if (c.size >= 10) rx += Echo(c[1].toLong(), c[2], c[3], c[4], c[5].toInt(), c[6].toDoubleOrNull() ?: 0.0, c[7].toInt(), c[8].toInt(), c[9].toInt())
                }
            }
        }
        return Journal(tx.sortedBy { it.tranche }, rx.sortedBy { it.tranche })
    }

    /** One stretch of transmissions on one satellite in one mode: a pass, as far as the journal tells. */
    data class Session(val sat: String, val mode: String, val debutMs: Long, val finMs: Long, val tx: List<Tx>, val echos: List<Echo>)

    /** The journal cut where the satellite or the mode changes, or after [ecartMs] without a transmission. A TX without satellite stays in its stretch. */
    fun sessions(j: Journal, ecartMs: Long = 10 * 60_000L): List<Session> {
        val r = ArrayList<Session>()
        var cur = ArrayList<Tx>(); var sat = ""; var mode = ""
        fun ferme() {
            if (cur.isEmpty()) return
            val de = cur.first().tranche; val a = cur.last().tranche
            r += Session(sat, mode, de, a, cur, j.echos.filter { e -> e.tranche in de..a && cur.any { it.tranche == e.tranche } })
            cur = ArrayList()
        }
        for (t in j.tx) {
            val autreSat = t.sat.isNotEmpty() && sat.isNotEmpty() && t.sat != sat
            if (cur.isNotEmpty() && (autreSat || t.mode != mode || t.tranche - cur.last().tranche > ecartMs)) ferme()
            if (cur.isEmpty()) { sat = t.sat; mode = t.mode }
            if (sat.isEmpty()) sat = t.sat
            cur += t
        }
        ferme()
        return r
    }

    /** The step of a contact a message carries. */
    enum class Etape(val libelle: String) { APPEL("appel"), RAPPORT("report"), R_RAPPORT("R-report"), RR73("RR73"), FIN("73") }

    private val CARRE = Regex("^[A-R]{2}[0-9]{2}$")
    private val RAPPORT = Regex("^R?[+-][0-9]{2}$")

    /** What a message's last word says: null for a CQ or a free text. */
    fun etape(message: String): Etape? {
        val m = message.trim().uppercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (m.size < 2 || m[0] == "CQ") return null
        val d = m.last()
        return when {
            d == "RR73" || d == "RRR" -> Etape.RR73
            d == "73" -> Etape.FIN
            RAPPORT.matches(d) -> if (d.startsWith("R")) Etape.R_RAPPORT else Etape.RAPPORT
            m.size >= 3 && CARRE.matches(d) -> Etape.APPEL
            else -> null
        }
    }

    private fun clos(e: Etape?) = e == Etape.RR73 || e == Etape.FIN

    data class Station(val indicatif: String, val meilleurSnr: Int, val messages: Int, val locator: String?)

    data class Qso(
        val indicatif: String,
        val fini: Boolean,
        /** The furthest step, and who sent it (« envoyé » by me, « reçu » from the station). */
        val etape: Etape,
        val etapeTexte: String,
        /** The station sent me its report, I answered, and nothing came back from it after my answer. */
        val perduApresReport: Boolean,
        val envoyes: Int,
        val recus: Int,
    )

    data class Bilan(
        val sat: String, val mode: String, val debutMs: Long, val finMs: Long,
        val stations: List<Station>, val faits: List<Qso>, val inacheves: List<Qso>,
        val emissions: Int, val echos: Int, val echosDecales: Int,
        val causes: List<String>,
    )

    /** How far from the column aimed at an echo may fall before it says the alignment is off. */
    const val DECALAGE_MAX_HZ = 100

    /**
     * The summary of [s], with the messages heard [decodes] (any; those of the window [deMs]..[aMs] in the session's mode are kept, of the
     * satellite [catnum] — when 0, the one most of them were heard on).
     */
    fun bilan(s: Session, decodes: List<JournalFt.Decode>, moi: String,
              deMs: Long = s.debutMs - 10 * 60_000L, aMs: Long = s.finMs + 10 * 60_000L, catnum: Int = 0): Bilan {
        val moiB = Pileup.base(moi.uppercase())
        val memeMode = decodes.filter { it.tMs in deMs..aMs && it.mode.equals(s.mode, ignoreCase = true) }
        val sat = if (catnum != 0) catnum else memeMode.filter { it.catnum != 0 }.groupingBy { it.catnum }.eachCount().maxByOrNull { it.value }?.key ?: 0
        val ds = memeMode.filter { sat == 0 || it.catnum == 0 || it.catnum == sat }.sortedBy { it.tMs }
        fun b(c: String?) = c?.let { Pileup.base(it.trim().uppercase()) }.orEmpty()

        // The stations heard (myself left out), the best report first.
        val stations = ds.filter { b(it.appelant).isNotEmpty() && b(it.appelant) != moiB }.groupBy { b(it.appelant) }
            .map { (c, l) -> Station(c, l.maxOf { it.db }, l.size, l.mapNotNull { it.locator }.lastOrNull()) }
            .sortedWith(compareByDescending<Station> { it.meilleurSnr }.thenBy { it.indicatif })

        // The contacts: a station I sent to, or one that sent me a report or more.
        val versMoi = ds.filter { moiB.isNotEmpty() && b(it.appele) == moiB && b(it.appelant).isNotEmpty() }
        // The partner of a TX line: its column, or (an older line without it) the first word of « PARTNER ME … ».
        fun partenaireDe(t: Tx): String {
            if (t.partenaire.isNotBlank()) return b(t.partenaire)
            val m = t.message.trim().uppercase().split(Regex("\\s+"))
            return if (m.size >= 2 && m[0] != "CQ" && b(m[1]) == moiB) b(m[0]) else ""
        }
        val parts = LinkedHashSet<String>()
        s.tx.forEach { t -> partenaireDe(t).takeIf { it.isNotEmpty() && it != "CQ" }?.let { parts += it } }
        versMoi.filter { (etape(it.message)?.ordinal ?: -1) >= Etape.RAPPORT.ordinal }.forEach { parts += b(it.appelant) }
        val qsos = parts.map { p ->
            val miens = s.tx.filter { partenaireDe(it) == p }
            val siens = versMoi.filter { b(it.appelant) == p }
            val eMoi = miens.mapNotNull { etape(it.message) }.maxOrNull()
            val eLui = siens.mapNotNull { etape(it.message) }.maxOrNull()
            val fini = miens.any { clos(etape(it.message)) } || siens.any { clos(etape(it.message)) }
            val lui = eLui != null && (eMoi == null || eLui > eMoi)
            val et = (if (lui) eLui else eMoi) ?: Etape.APPEL
            val fois = miens.count { etape(it.message) == et }
            val texte = et.libelle + (if (lui) " reçu" else " envoyé" + (if (fois > 1) " (×$fois)" else ""))
            val dernierLui = siens.lastOrNull()
            val perdu = !fini && dernierLui != null && etape(dernierLui.message).let { it == Etape.RAPPORT || it == Etape.R_RAPPORT } &&
                miens.any { it.tranche > dernierLui.tMs }
            Qso(p, fini, et, texte, perdu, miens.size, siens.size)
        }

        // My transmissions and their echoes.
        val n = s.tx.size
        val avecEcho = s.tx.count { t -> s.echos.any { it.tranche == t.tranche } }
        val decales = s.echos.count { Math.abs(it.entenduHz - it.cibleHz) > DECALAGE_MAX_HZ }
        val causes = ArrayList<String>()
        if (n > 0 && avecEcho == 0) causes += "Aucune émission entendue en retour : vérifie que tu émets bien (son, puissance, fréquence de montée)."
        else if (n > 0 && avecEcho * 2 < n) causes += "Ta montée n'arrive pas toujours au satellite ($avecEcho émission${if (avecEcho > 1) "s" else ""} revenue${if (avecEcho > 1) "s" else ""} sur $n) : niveau, puissance, Doppler montée ou pointage."
        if (decales > 0 && decales * 3 >= s.echos.size) causes += "Échos décalés de plus de $DECALAGE_MAX_HZ Hz de la cible ($decales sur ${s.echos.size}) : souci de calage de la fréquence."
        val perdus = qsos.filter { it.perduApresReport }.map { it.indicatif }
        if (perdus.isNotEmpty()) causes += perdus.joinToString(", ") + (if (perdus.size > 1) " : perdus après leur report" else " : perdu après son report") +
            " : la station n'a pas reçu ta réponse."
        if (causes.isEmpty() && n > 0) causes += "Rien d'anormal : tes émissions reviennent bien."
        return Bilan(s.sat, s.mode, s.debutMs, s.finMs, stations, qsos.filter { it.fini }, qsos.filter { !it.fini }, n, avecEcho, decales, causes)
    }

    fun json(b: Bilan): JSONObject = JSONObject().put("ok", true)
        .put("sat", b.sat).put("mode", b.mode).put("debutMs", b.debutMs).put("finMs", b.finMs)
        .put("stations", JSONArray(b.stations.map { JSONObject().put("c", it.indicatif).put("snr", it.meilleurSnr).put("n", it.messages).put("loc", it.locator ?: "") }))
        .put("faits", JSONArray(b.faits.map { qsoJson(it) })).put("inacheves", JSONArray(b.inacheves.map { qsoJson(it) }))
        .put("emissions", b.emissions).put("echos", b.echos).put("echosDecales", b.echosDecales)
        .put("causes", JSONArray(b.causes))

    private fun qsoJson(q: Qso) = JSONObject().put("c", q.indicatif).put("fini", q.fini).put("etape", q.etape.name).put("etapeTexte", q.etapeTexte)
        .put("perdu", q.perduApresReport).put("envoyes", q.envoyes).put("recus", q.recus)
}

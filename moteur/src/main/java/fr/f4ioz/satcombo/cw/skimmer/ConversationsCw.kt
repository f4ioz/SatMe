/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

/** One over: what one station sent between two silences, as read and as understood. */
class TourCw(
    val id: Int, val traceId: Int, val hz: Double, val debutMs: Long, val finMs: Long,
    /** The words as mended from their context (each keeps what it was read as). */
    var mots: List<VocabulaireCw.Mot>,
    val wpm: Int, val niveauDb: Double,
    /** Sent by this station's operator, through the gate. */
    val moi: Boolean = false,
) {
    /** Who sent it ("" unknown), to whom; [deSur]: the sender named in the over itself, not guessed. */
    var de = ""; var a = ""; var deSur = false
    var actes: Set<ActeCw> = emptySet()
    var champs: Map<String, String> = emptyMap()
    val texte: String get() = mots.joinToString(" ") { it.texte }
    val passe: Boolean get() = ActeCw.PASSE in actes || ActeCw.FIN in actes || ActeCw.CQ in actes || ActeCw.QRZ in actes || ActeCw.MERCI in actes || ActeCw.UP in actes

    fun json(): JSONObject = JSONObject().put("id", id).put("de", de).put("a", a).put("sur", deSur).put("hz", hz.roundToInt()).put("t", debutMs).put("fin", finMs)
        .put("wpm", wpm).put("niveau", niveauDb.roundToInt()).put("moi", moi)
        .put("mots", JSONArray(mots.map { m -> JSONArray().put(m.texte).put(m.conf).also { if (m.lu.isNotEmpty() || m.main) it.put(m.lu); if (m.main) it.put(1) } }))
        .put("actes", JSONArray(actes.map { it.name }))
}

/**
 * **The skimmer understands the conversations.** Every over of every trace
 * ([tour]) is read in its context and put in a conversation ([QsoCw]):
 * who sends it, to whom, and what it gives. No other skimmer does this —
 * they list calls; this one follows the QSOs.
 *
 * - **Who speaks.** From the over itself (« A DE B », « CQ … DE B »,
 *   « TU B TEST », a bare call answering a CQ); else from where it is: the
 *   station already heard on that very frequency (the same trace), the
 *   other one of a zero-beat pair told apart by its **fist** (level and
 *   speed) and by turn-taking.
 * - **Which conversation.** By the calls first (a station and its
 *   correspondent), by frequency only for an over with no call (the
 *   nearest station heard within a trace's width, or an answer a few
 *   hundred hertz off a CQ that is waiting). Two QSOs side by side stay
 *   apart: a call belongs to one conversation at a time.
 * - **Its state**: CQ → a call → reports → the exchange (name, QTH, rig,
 *   power, weather, age) → 73 / SK; abandoned after [ABANDON_MS] of silence.
 *   **Its kind**: a CQ alone, a QSO, a rag-chew, a contest run, a pile-up
 *   (one station, many callers, maybe listening « UP »), a beacon.
 * - **The context mends the reading**: the calls sure in the conversation
 *   and the words of CW ([VocabulaireCw.corrige]); a value sent twice is
 *   confirmed.
 * - **Announcements** ([annonces]): a CQ from a new DXCC, a CQ nobody
 *   answers, a pile-up and where it listens, a station free again, **a
 *   station calling you**.
 *
 * Light: a few overs a minute per trace, each read once (measured by
 * `ConversationsCwTest.charge`). Nothing here transmits.
 */
class ConversationsCw(
    /** A callsign: its shape and a known prefix. */
    private val estAppel: (String) -> Boolean = { ValidationIndicatifs.forme(it) },
    /** The entity of a call (for the page), or "". */
    private val pays: (String) -> String = { "" },
    /** A DXCC entity the logbook lacks. */
    private val nouveauDxcc: (String, Long) -> Boolean = { _, _ -> false },
    /** This station's call (the operator's). */
    private val monIndicatif: () -> String = { "" },
    /** The calls the skimmer validated within a few kilohertz of a frequency (they help to read an over). */
    private val voisins: (Double) -> Collection<String> = { emptyList() },
    /** A call the skimmer believes in (validated): a conversation is shown once one of its stations is. */
    private val fiable: (String) -> Boolean = { true },
    /** What the operator corrected before and asked to remember: the word to write for a reading, or null ([CorrectionsCw]). */
    private val appris: (String) -> String? = { null },
    /** The calls the operator corrected: trusted as the conversations' own. */
    private val appelsAppris: () -> Collection<String> = { emptyList() },
) {
    /** One station of a conversation: where, how it sounds (its fist), what it said of itself. */
    class StationQso(val indicatif: String) {
        var hz = 0.0; var wpm = 0.0; var niveauDb = 0.0; var dernierMs = 0L; var tours = 0; var moi = false
        /** Its fist measured on overs it surely sent. */
        var empreintes = 0
        /** What it sent: its report to the other (rst), its number (nr), its name, QTH… each with how often (confirmed). */
        val champs = LinkedHashMap<String, Pair<String, Int>>()
        /** In a run (contest, pile-up): where this caller stands — 0 called, 1 got a report, 2 done. */
        var etape = 0
        fun json(m: Long, pays: String): JSONObject = JSONObject().put("call", indicatif).put("hz", hz.roundToInt()).put("wpm", wpm.roundToInt())
            .put("niveau", niveauDb.roundToInt()).put("vu", dernierMs).put("tours", tours).put("moi", moi).put("pays", pays).put("etape", etape)
            .put("champs", JSONObject().also { o -> for ((k, v) in champs) o.put(k, JSONObject().put("v", v.first).put("n", v.second)) })
    }

    /** CQ calling; QRL asking; APPELLE calling somebody (his call alone: a caller of a pile-up or a contest); APPEL answered… */
    enum class Etat { CQ, QRL, APPELLE, APPEL, RAPPORTS, ECHANGE, FIN, ABANDON, BALISE }
    enum class Genre { APPEL, QSO, RAGCHEW, CONCOURS, PILEUP, BALISE }

    /** A conversation: its stations, its overs, its state. */
    inner class QsoCw(val id: Int, val debutMs: Long, var hz: Double) {
        val tours = ArrayList<TourCw>()
        val stations = LinkedHashMap<String, StationQso>()
        /** The station that called (CQ) or runs the frequency; "" until known. */
        var principal = ""
        var etat = Etat.CQ; var genre = Genre.APPEL
        var dernierMs = debutMs
        /** CQs sent since the last answer. */
        var cqSansReponse = 0
        /** A split: the principal listens so many Hz up. */
        var ecouteHz = 0.0
        /** The announcements already made for it (each once). */
        val dits = HashSet<String>()
        val couleur: Int get() = id % 8
        /** A run: one station working the others in turn (a contest, a pile-up, a split). */
        val run: Boolean get() = genre == Genre.CONCOURS || genre == Genre.PILEUP || ecouteHz != 0.0 || tours.any { ActeCw.TEST in it.actes && it.de == principal }
        val calls: List<String> get() = stations.keys.toList()
        fun autres(c: String) = stations.values.filter { it.indicatif != c }

        fun resume(): JSONObject = JSONObject().put("id", id).put("etat", etat.name).put("genre", genre.name).put("principal", principal)
            .put("hz", hz.roundToInt()).put("debut", debutMs).put("dernier", dernierMs).put("couleur", couleur).put("cqSans", cqSansReponse)
            .put("up", ecouteHz.roundToInt()).put("tours", tours.size)
            .put("stations", JSONArray(stations.values.map { s -> JSONObject().put("call", s.indicatif).put("hz", s.hz.roundToInt()).put("moi", s.moi).put("etape", s.etape).put("tours", s.tours) }))
            .put("dernierTexte", tours.lastOrNull()?.let { (it.de.ifEmpty { "?" }) + " : " + it.texte.takeLast(60) } ?: "")

        fun json(m: Long, n: Int = 60): JSONObject = resume().put("stations", JSONArray(stations.values.map { it.json(m, pays(it.indicatif)) }))
            .put("liste", JSONArray(tours.takeLast(n).map { it.json() }))
    }

    private var compteurTour = 0
    private var compteurQso = 0
    private val qsos = ArrayList<QsoCw>()
    /** The conversations over (finished, abandoned), the newest last. */
    private val histoire = ArrayDeque<QsoCw>()
    /** Each trace's conversation and the station heard on it (a zero-beat trace may carry two). */
    private val parTrace = HashMap<Int, Pair<Int, String>>()
    private val annoncesL = ArrayDeque<JSONObject>()
    private var compteurAnnonce = 0
    /** Time spent understanding (ns), for the load. */
    @Volatile var nanos = 0L; private set
    @Volatile var toursLus = 0L; private set

    // ------------------------------------------------------------------ an over in

    /**
     * An over of trace [traceId] ([texte], each character's [conf] 0–9), heard from [debutMs] to [finMs] on [hz],
     * at [wpm] and [niveauDb] over the noise; [appelTrace] the call the trace's own reading believes in (or null).
     */
    @Synchronized
    fun tour(traceId: Int, hz: Double, debutMs: Long, finMs: Long, texte: String, conf: String, wpm: Double, niveauDb: Double, appelTrace: String? = null): TourCw? {
        val t0 = System.nanoTime()
        try {
            val brut = VocabulaireCw.mots(texte.trim(), conf)
            if (brut.isEmpty() || brut.sumOf { it.texte.length } < 2) return null
            // The calls already sure near this frequency help to read this over.
            val contexte = qsos.filter { finMs - it.dernierMs < CONTEXTE_MS && abs(it.hz - hz) < 5000 }.flatMap { it.calls } +
                listOfNotNull(appelTrace) + listOf(monIndicatif()).filter { it.isNotEmpty() } + runCatching { voisins(hz) }.getOrDefault(emptyList()) + runCatching { appelsAppris() }.getOrDefault(emptyList())
            // What the operator corrected before (and asked to remember) is written as he said, after the context's own mending.
            val mots = VocabulaireCw.corrige(brut, contexte.toSet(), estAppel).map { m -> runCatching { appris(m.texte) }.getOrNull()?.let { VocabulaireCw.Mot(it, "9".repeat(it.length), m.texte) } ?: m }
            // Noise read as letters: nothing of CW in it (no word, call, report or number).
            if (mots.none { VocabulaireCw.connu(it.texte) || estAppel(it.texte) || VocabulaireCw.rapport(it.texte) || it.texte.all(Char::isDigit) }) return null
            val t = TourCw(++compteurTour, traceId, hz, debutMs, finMs, mots, wpm.roundToInt(), niveauDb)
            // Our own signal heard back while we send: already in the conversation as ours.
            val moi = monIndicatif()
            val an = AnalyseTourCw.analyse(mots.map { it.texte }, estAppel)
            if (moi.isNotEmpty() && an.de == moi && qsos.any { q -> q.tours.any { it.moi && finMs - it.finMs < 30_000 } }) return null
            // A call read once, unsure, unknown around, not validated: noise that looks like a call (« I73GL » from « OLI 73
            // GL »), not a station.
            val credible = { c: String -> c.isEmpty() || c in contexte || runCatching { fiable(c) }.getOrDefault(false) ||
                mots.count { it.texte == c } >= 2 || mots.any { it.texte == c && (it.lu.isNotEmpty() || !bruit(c) && it.conf.map { k -> k - '0' }.average() >= 5.5) } }
            range(t, if (credible(an.de) && credible(an.a)) an else AnalyseTourCw(an.de.takeIf(credible).orEmpty(), an.a.takeIf(credible).orEmpty(),
                an.actes, an.champs, an.fois, an.appels.filter(credible)), appelTrace)
            toursLus++
            return t
        } finally { nanos += System.nanoTime() - t0 }
    }

    /** An over the operator sent through the gate ([texte], to [call], on [hz]): his side of the conversation. */
    @Synchronized
    fun moi(texte: String, call: String, hz: Double, ms: Long): TourCw? {
        val moi = monIndicatif().ifEmpty { return null }
        val mots = VocabulaireCw.mots(texte.uppercase().trim(), "9".repeat(texte.length))
        if (mots.isEmpty()) return null
        val t = TourCw(++compteurTour, -1, hz, ms, ms + 1, mots, 0, 0.0, moi = true)
        val an = AnalyseTourCw.analyse(mots.map { it.texte }, estAppel)
        t.de = moi; t.deSur = true
        t.a = an.a.ifEmpty { call.uppercase().takeIf { c -> c.isNotEmpty() && mots.any { it.texte == c } || an.de == moi && call.isNotEmpty() && ActeCw.CQ !in an.actes }.orEmpty() }
        if (t.a.isEmpty() && ActeCw.CQ !in an.actes && call.isNotEmpty()) t.a = call.uppercase()
        t.actes = an.actes; t.champs = an.champs
        val c = t.a
        val q = (if (c.isNotEmpty()) recente(c, hz, 3000.0) else null)
            ?: qsos.lastOrNull { moi in it.stations && ms - it.dernierMs < 120_000 && it.etat != Etat.FIN }
            ?: nouvelle(hz, ms)
        if (q.principal.isEmpty()) q.principal = if (ActeCw.CQ in an.actes || c.isEmpty()) moi else c
        ajoute(q, t, an, moi)
        if (c.isNotEmpty() && c !in q.stations) station(q, c, hz, ms)
        return t
    }

    /**
     * A call with the look of noise read as letters: two figures in a row (« I73GL »), or a prefix or a suffix made
     * only of the shortest signs, dits and a dah (« EE5IEE »).
     */
    private fun bruit(c: String): Boolean {
        val m = Regex("^([A-Z0-9]*?)([0-9]+)([A-Z]+)$").find(c.substringBefore('/')) ?: return false
        val (pre, chiffres, suf) = m.destructured
        val court = setOf('E', 'I', 'T')
        return chiffres.length >= 2 || pre.isNotEmpty() && pre.all { it in court } || suf.all { it in court }
    }

    private fun nouvelle(hz: Double, ms: Long): QsoCw = QsoCw(++compteurQso, ms, hz).also { qsos += it }

    /** The recent conversation where [c] is heard, near [hz] (within [ecart] Hz), the newest first. */
    private fun recente(c: String, hz: Double, ecart: Double, depuisMs: Long = RECENT_MS): QsoCw? =
        qsos.filter { q -> q.stations[c]?.let { s -> q.dernierMs - s.dernierMs < depuisMs && (abs(s.hz - hz) < ecart || abs(q.hz + q.ecouteHz - hz) < ecart) } == true }
            .maxByOrNull { it.dernierMs }

    private fun range(t: TourCw, an: AnalyseTourCw, appelTrace: String?) {
        val m = t.finMs
        var de = an.de; var a = an.a
        if (de == a) a = ""
        var q: QsoCw? = null
        // 1. By the calls: the conversation of both, or of the one called, or of the one sending.
        if (de.isNotEmpty() && a.isNotEmpty()) q = qsos.filter { de in it.stations && a in it.stations && m - it.dernierMs < RECENT_MS }.maxByOrNull { it.dernierMs }
        if (q == null && a.isNotEmpty()) q = recente(a, t.hz, if (de.isEmpty()) 3000.0 else 12_000.0)?.takeIf { qq ->
            // « A DE B » with B already in another live conversation: that one, not A's.
            de.isEmpty() || qsos.none { o -> o !== qq && de in o.stations && m - o.dernierMs < 60_000 && o.etat != Etat.FIN }
        }
        // « A 5NN », « A R 599 » with no sender named: from the station of this very trace when it is not A — and A's own
        // conversation (only his call, heard alone) goes into that one.
        if (de.isEmpty() && a.isNotEmpty()) {
            parTrace[t.traceId]?.let { (id, c) -> qsos.firstOrNull { it.id == id && m - it.dernierMs < RECENT_MS }?.takeIf { c.isNotEmpty() && c != a }?.let { qt ->
                de = c; q = qt
            } }
        }
        if (q != null && a.isNotEmpty()) seul(a, q)?.let { fusionne(q!!, it) }
        if (q == null && de.isNotEmpty()) {
            val r = recente(de, t.hz, 1500.0)
            q = when {
                r == null -> null
                // A new CQ after a finished QSO opens a new conversation; a run (contest, pile-up, a split) goes on.
                ActeCw.CQ in an.actes && !r.run && (r.etat == Etat.FIN || r.stations.size > 1 || r.etat == Etat.ABANDON) -> null
                else -> r
            }
        }
        // 2. A bare call or an exchange from an unknown frequency: an answer to a CQ (or a run) waiting near by.
        if (q == null && de.isNotEmpty() && ActeCw.CQ !in an.actes && ActeCw.BALISE !in an.actes) q = attend(t.hz, m)
        if (q != null && a.isEmpty() && de.isNotEmpty() && de != q.principal && q.principal.isNotEmpty() && de !in q.stations) a = q.principal
        // 3. No sender named: the station heard on this very frequency (or just beside it, waiting for an answer).
        if (q == null && de.isEmpty()) {
            val p = parTrace[t.traceId]?.let { (id, _) -> qsos.firstOrNull { it.id == id && m - it.dernierMs < RECENT_MS } }
            q = p ?: proche(t.hz, m)
        }
        if (q == null && de.isEmpty() && a.isEmpty() && appelTrace != null) { q = recente(appelTrace, t.hz, 200.0); if (q == null) de = appelTrace }
        if (q == null) {
            // A conversation starts: a CQ, a call heard alone, the middle of a QSO caught late.
            if (de.isEmpty() && a.isEmpty() && an.appels.isEmpty() && ActeCw.BALISE !in an.actes) { orpheline(t, an); return }
            q = nouvelle(t.hz, t.debutMs)
        }
        // Who sent it, when the over does not say.
        var sur = de.isNotEmpty()
        if (de.isEmpty()) {
            de = locuteur(q, t, a)
            if (de.isEmpty() && appelTrace != null && appelTrace != a && q.stations.size < 2) de = appelTrace
        }
        if (de.isNotEmpty() && de == a) a = ""
        if (a.isEmpty() && de.isNotEmpty()) {
            // To whom: the other one of a two-station QSO; in a run, the last caller worked.
            val autres = q.autres(de).filter { !it.moi || q.tours.any { x -> x.moi } }
            a = when {
                // A run station signing (« TU QK1T TEST », « QH2JK UP »): to nobody, it calls again.
                ActeCw.CQ in an.actes || de == q.principal && (ActeCw.QRZ in an.actes || ActeCw.UP in an.actes || ActeCw.TEST in an.actes) -> ""
                autres.size == 1 -> autres[0].indicatif
                de != q.principal && q.principal.isNotEmpty() -> q.principal
                else -> q.tours.lastOrNull { it.de != de && it.de.isNotEmpty() }?.de.orEmpty()
            }
        }
        t.de = de; t.a = a; t.deSur = sur
        if (q.principal.isEmpty()) q.principal = when {
            ActeCw.CQ in an.actes || ActeCw.QRZ in an.actes || ActeCw.BALISE in an.actes -> de
            a.isNotEmpty() && an.de.isNotEmpty() -> a
            else -> de
        }
        ajoute(q, t, an, de)
        // The one called, heard of before he speaks: near the one who called him until his own overs say where he is.
        if (a.isNotEmpty() && a !in q.stations && a != de) station(q, a, if (an.de.isNotEmpty() && an.a.isEmpty()) t.hz else (q.stations[q.principal]?.hz ?: t.hz), t.finMs)
        if (de.isNotEmpty()) parTrace[t.traceId] = q.id to de
    }

    /** The conversation of [c] alone (only his own calls, no answer yet), other than [q]: a caller heard before the one he calls. */
    private fun seul(c: String, q: QsoCw): QsoCw? = qsos.firstOrNull { o -> o !== q && o.principal == c && o.stations.keys.all { it == c } && ActeCw.CQ !in o.tours.flatMap { it.actes } }

    /** [o] put into [q]: its stations and its overs (in time order); [o] goes. */
    private fun fusionne(q: QsoCw, o: QsoCw) {
        for ((c, s) in o.stations) if (c !in q.stations) q.stations[c] = s
        q.tours += o.tours; q.tours.sortBy { it.debutMs }
        q.dernierMs = maxOf(q.dernierMs, o.dernierMs)
        qsos.remove(o)
        for (e in parTrace.entries) if (e.value.first == o.id) e.setValue(q.id to e.value.second)
    }

    /** An over with no call, near nobody known: kept as a conversation of its own with an unknown sender. */
    private fun orpheline(t: TourCw, an: AnalyseTourCw) {
        val q = nouvelle(t.hz, t.debutMs)
        t.actes = an.actes; t.champs = an.champs
        q.tours += t; q.dernierMs = t.finMs
        evalue(q, t.finMs)
        parTrace[t.traceId] = q.id to ""
    }

    /** A conversation waiting for an answer near [hz]: a CQ or a run (its listening frequency if it is split). */
    private fun attend(hz: Double, m: Long): QsoCw? = qsos.filter { q ->
        val p = q.stations[q.principal] ?: return@filter false
        val dernier = q.tours.lastOrNull { it.de == q.principal } ?: return@filter false
        val ecoute = p.hz + q.ecouteHz
        // A CQ waiting for its answer; a run (contest, pile-up) still working: its callers keep calling while it works others.
        (m - dernier.finMs < ATTENTE_MS && dernier.passe || q.run && m - dernier.finMs < 60_000) && q.etat != Etat.BALISE &&
            (abs(hz - ecoute) < (if (q.ecouteHz != 0.0) 2500.0 else APPEL_HZ) || abs(hz - p.hz) < APPEL_HZ)
    }.minByOrNull { q -> abs(hz - (q.stations[q.principal]!!.hz + q.ecouteHz)) }

    /** The live conversation of the station heard nearest [hz]: on the same trace, or beside it and waiting for an answer. */
    private fun proche(hz: Double, m: Long): QsoCw? {
        var meilleur: QsoCw? = null; var ecart = Double.MAX_VALUE
        for (q in qsos) {
            if (m - q.dernierMs > RECENT_MS || q.etat == Etat.ABANDON) continue
            for (s in q.stations.values) {
                if (s.moi) continue
                val d = abs(s.hz - hz)
                val ok = d < MEME_TRACE_HZ || d < VOISIN_HZ && m - q.dernierMs < 20_000 && q.tours.lastOrNull()?.passe == true
                if (ok && d < ecart) { ecart = d; meilleur = q }
            }
        }
        return meilleur
    }

    /**
     * Who sent [t] in [q] when it does not say: the station of [q] heard on that very frequency; of two (a zero-beat
     * QSO), the one whose fist (level, speed) is nearest, the other one than the last speaker weighing in.
     */
    private fun locuteur(q: QsoCw, t: TourCw, a: String): String {
        val ici = q.stations.values.filter { !it.moi && it.indicatif != a && abs(it.hz - t.hz) < (if (it.tours == 0) VOISIN_HZ else MEME_TRACE_HZ) }
        if (ici.isEmpty()) {
            // Beside the CQ (an answer a few hundred hertz off) and only two stations: the other one.
            val dernier = q.tours.lastOrNull { !it.moi }?.de
            val autres = q.stations.values.filter { !it.moi && it.indicatif != dernier && it.indicatif != a }
            return if (autres.size == 1 && abs(autres[0].hz - t.hz) < VOISIN_HZ * 2) autres[0].indicatif else ""
        }
        if (ici.size == 1) {
            val s = ici[0]
            // A very different fist on the same frequency, after a turn: another station whose call was not read.
            if (s.empreintes >= 1 && abs(s.niveauDb - t.niveauDb) > 10 && abs(s.wpm - t.wpm) > 6) return ""
            return s.indicatif
        }
        val dernier = q.tours.lastOrNull { !it.moi }?.de
        return ici.minByOrNull { s ->
            (if (s.empreintes > 0) abs(s.niveauDb - t.niveauDb) / 4.0 + abs(s.wpm - t.wpm) / 3.0 else 2.0) + (if (s.indicatif == dernier) 1.5 else 0.0)
        }!!.indicatif
    }

    private fun station(q: QsoCw, c: String, hz: Double, ms: Long): StationQso = q.stations.getOrPut(c) {
        StationQso(c).also { it.hz = hz; it.dernierMs = ms; it.moi = c == monIndicatif() && c.isNotEmpty() }
    }

    private fun ajoute(q: QsoCw, t: TourCw, an: AnalyseTourCw, de: String) {
        t.actes = an.actes; t.champs = an.champs
        q.tours += t; while (q.tours.size > TOURS_MAX) q.tours.removeAt(0)
        q.dernierMs = maxOf(q.dernierMs, t.finMs)
        val avant = q.etat
        if (de.isNotEmpty()) {
            val s = station(q, de, t.hz, t.finMs)
            if (!t.moi) {
                // Its frequency and fist, from overs it surely sent (a guess must not teach the guess).
                if (s.tours == 0 || t.deSur) s.hz = if (s.tours == 0) t.hz else s.hz + 0.3 * (t.hz - s.hz)
                if (t.deSur || s.empreintes == 0) {
                    s.niveauDb = if (s.empreintes == 0) t.niveauDb else 0.6 * s.niveauDb + 0.4 * t.niveauDb
                    s.wpm = if (s.empreintes == 0) t.wpm.toDouble() else 0.6 * s.wpm + 0.4 * t.wpm
                    s.empreintes++
                }
            }
            s.tours++; s.dernierMs = t.finMs
            for ((k, v) in an.champs) {
                val n = an.fois[k] ?: 1
                val old = s.champs[k]
                // A free value read again a letter off is the same one, confirmed; a report or a number is the newest.
                val meme = old != null && (old.first == v || k in PERSO && v.length >= 3 && VocabulaireCw.distanceMorse(old.first, v, 1) <= 1)
                s.champs[k] = if (meme) old!!.first to old.second + n else v to n
            }
            // A run's callers: called, got their report, done.
            if (de == q.principal && t.a.isNotEmpty()) q.stations[t.a]?.let { c -> if (ActeCw.RAPPORT in an.actes && c.etape < 1) c.etape = 1; if (ActeCw.MERCI in an.actes || ActeCw.FIN in an.actes) c.etape = 2 }
            if (de != q.principal && (ActeCw.RAPPORT in an.actes && ActeCw.MERCI in an.actes || ActeCw.FIN in an.actes)) s.etape = 2
            else if (de != q.principal && ActeCw.RAPPORT in an.actes && s.etape < 1) s.etape = 1
            // A split: « UP 2 » says how far; a bare « UP » keeps what was said (1 kHz when nothing was).
            if (ActeCw.UP in an.actes && de == q.principal) q.ecouteHz = an.champs["up"]?.toDoubleOrNull()?.takeIf { it < 50 }?.times(1000.0) ?: q.ecouteHz.takeIf { it != 0.0 } ?: 1000.0
        }
        if (de == q.principal && de.isNotEmpty()) {
            q.hz = q.stations[de]!!.hz
            if (ActeCw.CQ in an.actes || ActeCw.QRZ in an.actes) q.cqSansReponse++
        } else if (de.isNotEmpty() && q.principal.isNotEmpty()) q.cqSansReponse = 0
        evalue(q, t.finMs)
        annonce(q, t, avant)
    }

    // ------------------------------------------------------------------ state and kind

    private fun evalue(q: QsoCw, m: Long) {
        val tours = q.tours
        val n = q.stations.size
        val champsPerso = q.stations.values.sumOf { s -> s.champs.keys.count { it in PERSO } }
        val texte = tours.sumOf { it.mots.sumOf { w -> w.texte.length + 1 } }
        val correspondants = q.stations.values.count { it.indicatif != q.principal }
        q.genre = when {
            tours.any { ActeCw.BALISE in it.actes } && n <= 1 || n <= 1 && tours.size >= 3 && tours.map { it.texte }.distinct().size == 1 -> Genre.BALISE
            correspondants >= 3 || q.ecouteHz != 0.0 && correspondants >= 1 -> Genre.PILEUP
            tours.any { ActeCw.TEST in it.actes } || tours.count { ActeCw.NUMERO in it.actes } >= 1 && champsPerso == 0 -> Genre.CONCOURS
            n >= 2 && (texte > 450 || q.stations.values.sumOf { s -> s.champs.keys.count { it in BAVARD } } >= 2) -> Genre.RAGCHEW
            n >= 2 -> Genre.QSO
            else -> Genre.APPEL
        }
        val dernier = tours.lastOrNull()
        val fins = tours.filter { ActeCw.FIN in it.actes }.map { it.de }.toSet()
        q.etat = when {
            q.genre == Genre.BALISE -> Etat.BALISE
            n <= 1 && tours.all { ActeCw.QRL in it.actes } -> Etat.QRL
            n <= 1 && tours.none { ActeCw.CQ in it.actes || ActeCw.TEST in it.actes || ActeCw.QRZ in it.actes } && tours.any { ActeCw.APPEL in it.actes } -> Etat.APPELLE
            n <= 1 -> Etat.CQ
            // A run: back to CQ when its last over called again; a finished one when everybody was worked.
            (q.genre == Genre.CONCOURS || q.genre == Genre.PILEUP) && dernier?.de == q.principal && dernier.a.isEmpty() &&
                (ActeCw.CQ in dernier.actes || ActeCw.QRZ in dernier.actes || ActeCw.UP in dernier.actes || ActeCw.TEST in dernier.actes) -> Etat.CQ
            fins.isNotEmpty() && (fins.size >= 2 || dernier?.let { ActeCw.FIN in it.actes || ActeCw.MERCI in it.actes } == true) -> Etat.FIN
            q.stations.values.any { s -> s.champs.keys.any { it in PERSO } } -> Etat.ECHANGE
            q.stations.values.any { "rst" in it.champs } -> Etat.RAPPORTS
            else -> Etat.APPEL
        }
        if (m - q.dernierMs > ABANDON_MS && q.etat != Etat.FIN && q.etat != Etat.BALISE) q.etat = Etat.ABANDON
    }

    // ------------------------------------------------------------------ announcements

    private fun annonce(q: QsoCw, t: TourCw, avant: Etat) {
        val moi = monIndicatif()
        fun dit(cle: String, vararg args: Any) {
            annoncesL.addLast(JSONObject().put("id", ++compteurAnnonce).put("t", t.finMs).put("cle", cle).put("qso", q.id).put("args", JSONArray(args.map { it.toString() })))
            while (annoncesL.size > 40) annoncesL.removeFirst()
        }
        fun une(cle: String, vararg args: Any) { if (q.dits.add(cle)) dit(cle, *args) }
        val de = t.de
        if (t.moi) return
        // Someone sends your call: the most useful thing a skimmer can say.
        if (moi.isNotEmpty() && t.mots.any { it.texte == moi } && de != moi) { dit("sk_an_appelle_moi", de.ifEmpty { "?" }, khz(t.hz)); return }
        if (de.isEmpty()) return
        when {
            ActeCw.CQ in t.actes && q.cqSansReponse == 1 && runCatching { nouveauDxcc(de, t.hz.toLong()) }.getOrDefault(false) -> une("sk_an_cq_ndxcc", de, khz(t.hz), pays(de))
            ActeCw.CQ in t.actes && q.cqSansReponse == CQ_SEUL -> une("sk_an_cq_seul", de, khz(t.hz), q.cqSansReponse)
            q.genre == Genre.PILEUP && q.dits.none { it.startsWith("sk_an_pileup") } -> if (q.ecouteHz != 0.0) une("sk_an_pileup_up", q.principal, khz(q.stations[q.principal]?.hz ?: t.hz), (q.ecouteHz / 1000).roundToInt())
                else une("sk_an_pileup", q.principal, khz(q.stations[q.principal]?.hz ?: t.hz))
            de == q.principal && avant == Etat.FIN && (ActeCw.QRZ in t.actes || ActeCw.CQ in t.actes) -> dit("sk_an_libre", de, khz(t.hz))
        }
    }

    private fun khz(hz: Double) = Math.round(hz / 100.0) / 10.0

    // ------------------------------------------------------------------ for the clients

    /** Ages the conversations: abandoned after [ABANDON_MS] of silence, into the history after [OUBLI_MS]. */
    @Synchronized
    fun menage(m: Long) {
        val vieux = ArrayList<QsoCw>()
        for (q in qsos) {
            evalue(q, m)
            if (m - q.dernierMs > OUBLI_MS || q.etat == Etat.FIN && m - q.dernierMs > FINI_MS) vieux += q
        }
        for (q in vieux) {
            qsos.remove(q)
            if (q.stations.isNotEmpty() && q.tours.size >= 2) { histoire.addLast(q); while (histoire.size > HISTOIRE_MAX) histoire.removeFirst() }
        }
        parTrace.entries.removeIf { (_, v) -> qsos.none { it.id == v.first } }
        while (qsos.size > QSOS_MAX) { val q = qsos.minByOrNull { it.dernierMs }!!; qsos.remove(q) }
    }

    /** The live conversations, the newest first (the page's list and the labels' links). */
    @Synchronized
    fun resumes(m: Long): JSONArray = JSONArray(visibles().sortedByDescending { it.dernierMs }.map { q -> q.resume() })

    /** The conversations worth showing: one of their stations is believed in (validated, or heard in several overs), or it is yours. */
    private fun visibles() = qsos.filter { q -> q.stations.isNotEmpty() && (q.tours.any { it.moi } || q.stations.values.any { s -> s.tours >= 2 || runCatching { fiable(s.indicatif) }.getOrDefault(true) }) }

    /** The conversation of trace [traceId] and the station heard on it, or null. */
    @Synchronized
    fun deTrace(traceId: Int): Pair<Int, String>? = parTrace[traceId]

    /** One conversation in full (live or in the history), or null. */
    @Synchronized
    fun qso(id: Int, m: Long): QsoCw? = qsos.firstOrNull { it.id == id } ?: histoire.firstOrNull { it.id == id }

    @Synchronized
    fun json(id: Int?, m: Long): JSONObject {
        val o = JSONObject().put("qsos", resumes(m)).put("histoire", JSONArray(histoire.reversed().take(30).map { it.resume() }))
            .put("annonces", JSONArray(annoncesL.toList().takeLast(12).reversed())).put("moi", monIndicatif())
        id?.let { qso(it, m) }?.let { o.put("qso", it.json(m)) }
        return o
    }

    /**
     * Word [index] of over [tourId] mended by the operator's own click: it becomes [bon] (sure, marked as his), keeping
     * what it was read as. Returns the over, or null when there is none. Nothing is remembered here ([CorrectionsCw] does that).
     */
    @Synchronized
    fun corrigeMot(tourId: Int, index: Int, bon: String): TourCw? {
        val b = bon.trim().uppercase().filter { it.isLetterOrDigit() || it in "/?.,=+-" }.take(24)
        val t = (qsos + histoire).firstNotNullOfOrNull { q -> q.tours.firstOrNull { it.id == tourId } } ?: return null
        val m = t.mots.getOrNull(index) ?: return null
        if (b.isEmpty()) return null
        t.mots = t.mots.toMutableList().also { it[index] = VocabulaireCw.Mot(b, "9".repeat(b.length), m.lu.ifEmpty { m.texte }, main = true) }
        return t
    }

    /** The squares the stations gave in their own words (« LOC JN18 »), confirmed or not: call → square, for the statistics. */
    @Synchronized
    fun locators(): Map<String, String> {
        val r = HashMap<String, String>()
        for (q in qsos + histoire) for (s in q.stations.values) s.champs["loc"]?.first?.let { l -> StatistiquesCw.carre(l)?.let { r[s.indicatif] = it } }
        return r
    }

    @Synchronized
    fun annonces(n: Int = 6): JSONArray = JSONArray(annoncesL.toList().takeLast(n).reversed())

    /** The live conversations (the tests, the assistance). */
    @Synchronized
    fun toutes(): List<QsoCw> = qsos.toList() + histoire.toList()

    /** A conversation as plain text, for the operator to keep (« Exporter »). */
    @Synchronized
    fun texte(id: Int): String? {
        val q = qso(id, System.currentTimeMillis()) ?: return null
        val f = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss'Z'").withZone(java.time.ZoneOffset.UTC)
        val b = StringBuilder()
        b.append("QSO ${q.calls.joinToString(" / ")} — ${q.genre} — ${q.etat} — ${"%.1f".format(java.util.Locale.ROOT, q.hz / 1000)} kHz\n")
        for (s in q.stations.values) if (s.champs.isNotEmpty()) b.append("  ${s.indicatif} : ${s.champs.entries.joinToString(", ") { "${it.key} ${it.value.first}" }}\n")
        for (t in q.tours) b.append("${f.format(java.time.Instant.ofEpochMilli(t.debutMs))}  ${t.de.ifEmpty { "?" }.padEnd(9)} ${if (t.a.isNotEmpty()) "→ ${t.a.padEnd(9)}" else "".padEnd(11)} ${t.texte}\n")
        return b.toString()
    }

    companion object {
        /** A trace's width: two signals closer than this are one trace (a zero-beat pair). */
        const val MEME_TRACE_HZ = 70.0
        /** An answer a little off its correspondent. */
        const val VOISIN_HZ = 450.0
        /** How far from a CQ an answer may come. */
        const val APPEL_HZ = 1200.0
        /** How long a CQ waits for an answer. */
        const val ATTENTE_MS = 25_000L
        const val RECENT_MS = 4 * 60_000L
        const val CONTEXTE_MS = 10 * 60_000L
        const val ABANDON_MS = 4 * 60_000L
        const val FINI_MS = 6 * 60_000L
        const val OUBLI_MS = 15 * 60_000L
        const val TOURS_MAX = 120
        const val QSOS_MAX = 60
        const val HISTOIRE_MAX = 60
        /** CQs with no answer before it is said. */
        const val CQ_SEUL = 3
        val PERSO = setOf("nom", "qth", "rig", "pwr", "ant", "wx", "age", "loc")
        /** What only a rag-chew tells (beyond the name and the QTH). */
        val BAVARD = setOf("rig", "pwr", "ant", "wx", "age")
    }
}

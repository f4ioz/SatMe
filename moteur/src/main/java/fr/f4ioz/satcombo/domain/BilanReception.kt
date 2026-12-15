/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A pass's reception in one line, once it is over: the strongest signal, how
 * long the satellite was really heard, what was decoded (by mode), the
 * highest elevation — and how that compares with the earlier passes of the
 * same satellite at this station (« mieux / moins bien que d'habitude »).
 * The lines are kept in a small bounded history.
 *
 * Pure: made from a [RapportPassage.Rapport] the platform gathered; nothing
 * here listens, transmits or sends anything.
 */
object BilanReception {

    /** At most this many lines for one satellite, and in all. */
    const val PAR_SATELLITE = 30
    const val EN_TOUT = 400
    /** Fewer earlier passes than this: no « d'habitude » yet. */
    const val PASSAGES_MIN = 3

    /**
     * One pass: [signalMax] in [unite] (« S »: the rig's S-meter, Icom's
     * scale as [JournalPassage.Signal]; « dB »: above the noise), null when
     * nothing measured it; [entenduS] the seconds with a signal, null
     * likewise; [decodages] by mode (SSTV, QSO, APRS, FT8, CW, TLM…).
     */
    data class Ligne(
        val id: String,
        val catnum: Int,
        val satellite: String,
        val debutMs: Long,
        val finMs: Long,
        val elMax: Double,
        val signalMax: Double? = null,
        val unite: String = "",
        val entenduS: Int? = null,
        val decodages: Map<String, Int> = emptyMap(),
    ) {
        val dureeS: Int get() = max(0L, (finMs - debutMs) / 1000).toInt()
        val nDecodages: Int get() = decodages.values.sum()
        /** The share of the pass with a signal (0..1). */
        val partEntendue: Double? get() = entenduS?.takeIf { dureeS > 0 }?.let { (it.toDouble() / dureeS).coerceIn(0.0, 1.0) }
    }

    enum class Verdict(val cle: String) { PREMIER("premier"), MIEUX("mieux"), HABITUEL("habituel"), MOINS("moins") }

    /** [verdict] against [passages] earlier ones; what was better and what was worse. */
    data class Comparaison(val verdict: Verdict, val passages: Int, val mieux: List<String> = emptyList(), val moins: List<String> = emptyList())

    /** The modes in the order they are told. */
    private val ORDRE = listOf("QSO", "SSTV", "APRS", "FT8", "CW", "TLM", "VOIX", "PHONIE")
    private val NOMS = mapOf("FT8" to "FT8/FT4", "TLM" to "télémesure", "VOIX" to "voix Codec2", "PHONIE" to "phonie")

    /** The line of the pass [r] tells. */
    fun duRapport(r: RapportPassage.Rapport): Ligne {
        val q = RapportPassage.qualite(r)
        val s = r.niveauUnite == "S"
        val dans = r.niveaux.filter { it.tMs in r.debutMs..r.finMs }
        val signal = if (s) dans.maxOfOrNull { it.v } else q.snrPicDb
        val duree = max(0L, (r.finMs - r.debutMs) / 1000)
        val d = LinkedHashMap<String, Int>()
        fun compte(k: String, n: Int) { if (n > 0) d[k] = (d[k] ?: 0) + n }
        compte("QSO", r.contacts.size)
        compte("SSTV", r.images.size)
        compte("TLM", r.tramesTelemesure)
        r.evenements.filter { it.genre !in setOf("QSO", "SSTV", "TLM") }.groupingBy { it.genre }.eachCount().forEach { (k, n) -> compte(k, n) }
        return Ligne(r.id, r.catnum, r.satellite, r.debutMs, r.finMs, r.points.maxOfOrNull { it.el } ?: 0.0,
            signal, if (signal == null) "" else if (s) "S" else "dB",
            q.partSignal?.let { (it * duree).roundToInt() },
            ORDRE.filter { it in d }.associateWith { d.getValue(it) } + d.filterKeys { it !in ORDRE })
    }

    private fun mediane(l: List<Double>): Double = l.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }

    /**
     * [l] against the passes of the same satellite before it in [historique]
     * (the last [PAR_SATELLITE]): each thing measured on both sides — the
     * share of the pass heard, the strongest signal (same unit only), the
     * number of decodes — against its median, with a margin (a tenth of the
     * pass, one S unit or 3 dB, a quarter of the decodes and at least one).
     * More things better than worse: « mieux », the reverse: « moins ».
     */
    fun compare(l: Ligne, historique: List<Ligne>): Comparaison {
        val avant = historique.filter { it.catnum == l.catnum && it.id != l.id && it.debutMs < l.debutMs }.sortedBy { it.debutMs }.takeLast(PAR_SATELLITE)
        if (avant.size < PASSAGES_MIN) return Comparaison(Verdict.PREMIER, avant.size)
        val mieux = ArrayList<String>(); val moins = ArrayList<String>()
        fun juge(nom: String, v: Double?, autres: List<Double>, marge: (Double) -> Double) {
            if (v == null || autres.size < PASSAGES_MIN) return
            val m = mediane(autres); val e = marge(m)
            if (v > m + e) mieux += nom else if (v < m - e) moins += nom
        }
        juge("durée entendue", l.partEntendue, avant.mapNotNull { it.partEntendue }) { 0.10 }
        juge("signal", l.signalMax, avant.filter { it.unite == l.unite }.mapNotNull { it.signalMax }) { if (l.unite == "S") 120.0 / 9 else 3.0 }
        juge("décodages", l.nDecodages.toDouble(), avant.map { it.nDecodages.toDouble() }) { max(1.0, it / 4) }
        val v = when { mieux.size > moins.size -> Verdict.MIEUX; moins.size > mieux.size -> Verdict.MOINS; else -> Verdict.HABITUEL }
        return Comparaison(v, avant.size, mieux, moins)
    }

    private fun duree(s: Int) = if (s >= 60) "${s / 60} min ${(s % 60).toString().padStart(2, '0')}" else "$s s"

    /** The English words of the modes and of the things compared ([en]: the station speaks English). */
    private val NOMS_EN = mapOf("FT8" to "FT8/FT4", "TLM" to "telemetry", "VOIX" to "Codec2 voice", "PHONIE" to "voice")
    private val CRITERES_EN = mapOf("durée entendue" to "time heard", "signal" to "signal", "décodages" to "decodes")
    private fun criteres(l: List<String>, en: Boolean) = l.joinToString(", ") { if (en) CRITERES_EN[it] ?: it else it }

    /** « S7 », « 18 dB sur le bruit », or null when not measured. */
    fun signal(l: Ligne, en: Boolean = false): String? = l.signalMax?.let {
        if (l.unite == "S") JournalPassage.libelleS(it.roundToInt()) else "${it.roundToInt()} dB " + (if (en) "above the noise" else "sur le bruit")
    }

    /** « mieux que d'habitude (signal, décodages ; 5 passages) ». */
    fun verdict(c: Comparaison, en: Boolean = false): String = if (en) when (c.verdict) {
        Verdict.PREMIER -> if (c.passages == 0) "first pass noted" else "no usual level yet (${c.passages + 1} passes noted)"
        Verdict.MIEUX -> "better than usual (" + criteres(c.mieux, true) + "; ${c.passages} passes)"
        Verdict.MOINS -> "worse than usual (" + criteres(c.moins, true) + "; ${c.passages} passes)"
        Verdict.HABITUEL -> "as usual (${c.passages} passes)"
    } else when (c.verdict) {
        Verdict.PREMIER -> if (c.passages == 0) "premier passage noté" else "pas encore d'habitude (${c.passages + 1} passages notés)"
        Verdict.MIEUX -> "mieux que d'habitude (" + c.mieux.joinToString(", ") + " ; ${c.passages} passages)"
        Verdict.MOINS -> "moins bien que d'habitude (" + c.moins.joinToString(", ") + " ; ${c.passages} passages)"
        Verdict.HABITUEL -> "comme d'habitude (${c.passages} passages)"
    }

    /** The whole line: elevation, signal, time heard, decodes, the comparison. */
    fun texte(l: Ligne, c: Comparaison, en: Boolean = false): String = listOf(
        (if (en) "max el. " else "él. max ") + "${l.elMax.roundToInt()}°",
        signal(l, en)?.let { (if (en) "max signal " else "signal max ") + it } ?: if (en) "signal not measured" else "signal non mesuré",
        l.entenduS?.let { if (en) "heard ${duree(it)} of ${duree(l.dureeS)}" else "entendu ${duree(it)} sur ${duree(l.dureeS)}" }
            ?: ((if (en) "length " else "durée ") + duree(l.dureeS)),
        if (l.decodages.isEmpty()) (if (en) "no decode" else "aucun décodage")
        else l.decodages.entries.joinToString(", ") { (k, n) -> "${(if (en) NOMS_EN[k] else NOMS[k]) ?: k} $n" },
        verdict(c, en)).joinToString(" · ")

    /** The short one, for a list: the signal, the time heard, the verdict in two words. */
    fun court(l: Ligne, c: Comparaison, en: Boolean = false): String = listOfNotNull(
        signal(l, en)?.substringBefore(if (en) " above" else " sur"),
        l.entenduS?.let { (if (en) "heard " else "entendu ") + duree(it) },
        if (l.nDecodages > 0) "${l.nDecodages} " + (if (en) "decode" else "décodage") + (if (l.nDecodages > 1) "s" else "") else null,
        when (c.verdict) {
            Verdict.MIEUX -> if (en) "better than usual" else "mieux que d'habitude"
            Verdict.MOINS -> if (en) "worse than usual" else "moins bien que d'habitude"
            Verdict.HABITUEL -> if (en) "as usual" else "comme d'habitude"
            Verdict.PREMIER -> null
        },
    ).joinToString(" · ")

    // ------------------------------------------------------------ the history

    private fun borne(h: List<Ligne>): List<Ligne> = h.sortedBy { it.debutMs }
        .groupBy { it.catnum }.values.flatMap { it.takeLast(PAR_SATELLITE) }
        .sortedBy { it.debutMs }.takeLast(EN_TOUT)

    /** [historique] with [l] (in place of the same pass noted before), oldest first, bounded: [PAR_SATELLITE] each, [EN_TOUT] in all. */
    fun ajoute(historique: List<Ligne>, l: Ligne): List<Ligne> = borne(historique.filter { it.id != l.id } + l)

    /** One line of the history file. */
    fun ecrit(l: Ligne): String = JSONObject().put("id", l.id).put("n", l.catnum).put("sat", l.satellite).put("de", l.debutMs).put("a", l.finMs)
        .put("el", Math.round(l.elMax * 10) / 10.0).put("sig", l.signalMax?.let { Math.round(it * 10) / 10.0 } ?: JSONObject.NULL).put("u", l.unite)
        .put("ent", l.entenduS ?: JSONObject.NULL).put("dec", JSONObject(l.decodages)).toString()

    fun lit(s: String): Ligne? = runCatching {
        val o = JSONObject(s); val d = o.optJSONObject("dec") ?: JSONObject()
        Ligne(o.getString("id"), o.getInt("n"), o.optString("sat"), o.getLong("de"), o.getLong("a"), o.optDouble("el", 0.0),
            if (o.isNull("sig")) null else o.getDouble("sig"), o.optString("u"), if (o.isNull("ent")) null else o.getInt("ent"),
            d.keys().asSequence().associateWith { d.getInt(it) })
    }.getOrNull()

    /** The history file read: its good lines (the last one written of a pass), bounded. */
    fun litTout(texte: String): List<Ligne> =
        borne(texte.lineSequence().mapNotNull { if (it.isBlank()) null else lit(it) }.toList().asReversed().distinctBy { it.id })

    fun ecritTout(h: List<Ligne>): String = h.joinToString("") { ecrit(it) + "\n" }
}

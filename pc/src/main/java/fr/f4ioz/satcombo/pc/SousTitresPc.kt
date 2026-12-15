/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.SourcePcm
import fr.f4ioz.satcombo.phonie.DecoupeVoix
import fr.f4ioz.satcombo.phonie.FiltrePhonie
import fr.f4ioz.satcombo.phonie.EpellationRadio
import fr.f4ioz.satcombo.phonie.LangageOm
import fr.f4ioz.satcombo.phonie.ProtocolePhonie.Morceau
import fr.f4ioz.satcombo.phonie.ProtocolePhonie.Mot
import fr.f4ioz.satcombo.phonie.Reechantillonneur
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.RoundRectangle2D
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * The subtitles of a pass's recordings, for the journal's films: what was said, written down once by the local speech
 * engine of « Phonie → texte » (Whisper, offline) and, if asked, translated (Argos, offline), each line at its real time
 * (UTC ms) — a recording, not a live: the times are the recording's own. Kept beside the pass ([fichier]); the film
 * draws them ([dessine]) at the real time of each frame, and keeps a spoken line at ×1 so that it can be read.
 * Nothing leaves the machine.
 */
object SousTitresPc {
    /** One line: from [deMs] to [aMs] (UTC), the words heard and their translation (blank when not asked). */
    class Replique(val deMs: Long, val aMs: Long, val texte: String, val traduction: String = "",
                   /** How sure the engine was of the words (mean of their probabilities, 0..1): a doubtful line is shown dimmed. */
                   val confiance: Float = 1f)

    /** What the engine is told: the language heard ("" = found by it), the one translated into ("" = not translated), its prompt and key words. */
    class Reglages(val langue: String, val cible: String, val prompt: String = "", val mots: String = "",
                   /** The « quantity of text » (0 strict … 1 keeps the faint and the blurred; 0.5 the usual). */
                   val sensibilite: Double = 0.5,
                   /** The sound cleaned and decoded with the improved settings, the short list of languages ([OptionsStt]). */
                   val stt: OptionsStt = OptionsStt(),
                   /** Ham radio's writing (spellings, reports, Q code) of a text in a language. */
                   val corrige: (String, String) -> String = { t, _ -> t })

    /** QO-100's number: its wide SSB band holds many languages and is not FM hiss; it keeps the engine's own settings (language found among all). */
    const val QO100 = 43700
    /** The languages of the low-orbit passes (ARISS, repeaters, RS-44): the language is found among these two when none is imposed. */
    val LANGUES_LEO = listOf("fr", "en")

    /**
     * The settings for one pass ([catnum]): the sound [net]toyé and the improved decoding, the language [langueP] imposed when given (« auto »
     * or blank: the one chosen in Phonie → texte, else found among [LANGUES_LEO]). QO-100: unchanged unless a language is imposed.
     */
    fun reglagesPassage(base: Reglages, catnum: Int, net: Boolean, langueP: String, sens: Double): Reglages {
        val tout = langueP == "tout"
        val imposee = if (tout) "" else langueP.takeIf { it.isNotBlank() && it != "auto" } ?: base.langue
        val stt = if (catnum == QO100) OptionsStt()
            else OptionsStt(nettoyer = net, ameliore = true, langues = if (imposee.isBlank() && !tout) LANGUES_LEO else emptyList())
        return Reglages(imposee, base.cible, base.prompt, base.mots, sens, stt, base.corrige)
    }

    /** A line stays on this long after its end (ms) unless the next one comes first, and is announced a little before in the film's pace ([plages]). */
    const val TENUE_MS = 2000L
    /** The fade-out at the end of that hold (ms). */
    const val FONDU_MS = 300L
    private const val AUTOUR_MS = 600L
    /** A line is cut in pieces beyond this many characters, the time shared in proportion. */
    const val LIGNE_MAX = 120
    /** A pause this long between two words (s) ends a line: the lines follow the voice's phrasing. */
    const val PAUSE_S = 0.6
    /** A line lasts at most this long (s): each line is put back on the voice, so the text is anchored at least this often. */
    const val DUREE_MAX_S = 6.0
    /**
     * A word or two alone (at most [ORPHELIN_CAR] characters) before a pause this long (s) begin the phrase after it: Whisper often
     * puts a piece's first word on the noise before the voice (« Hi, » shown 9 to 10 s before it is heard, measured on the ISS of 16/11).
     */
    const val ORPHELIN_S = 2.0
    const val ORPHELIN_CAR = 16
    /** The lines already said shown dimmed above the current one: those ended at most this long before it began (ms). */
    const val PASSE_MS = 15_000L

    // ---------------------------------------------------------------- the lines

    /** [r] in pieces of [LIGNE_MAX] characters at most (words kept whole), each with its share of the time, the translation shared by words. */
    fun decoupe(r: Replique): List<Replique> {
        val plus = maxOf(r.texte.length, r.traduction.length)
        val n = Math.ceil(plus / LIGNE_MAX.toDouble()).toInt()
        if (n <= 1) return listOf(r)
        fun parts(t: String): List<String> {
            val mots = t.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (mots.isEmpty()) return List(n) { "" }
            val k = Math.ceil(mots.size / n.toDouble()).toInt().coerceAtLeast(1)
            val l = mots.chunked(k).map { it.joinToString(" ") }
            return l + List((n - l.size).coerceAtLeast(0)) { "" }
        }
        val a = parts(r.texte); val b = parts(r.traduction)
        val total = a.sumOf { it.length.coerceAtLeast(1) }.toDouble()
        val duree = (r.aMs - r.deMs).coerceAtLeast(1L)
        var t0 = r.deMs; var cum = 0.0
        return a.indices.mapNotNull { i ->
            cum += a[i].length.coerceAtLeast(1)
            val t1 = if (i == a.size - 1) r.aMs else r.deMs + Math.round(duree * cum / total)
            val x = Replique(t0, maxOf(t1, t0 + 1), a[i], b.getOrElse(i) { "" }).also { t0 = maxOf(t1, t0 + 1) }
            if (x.texte.isBlank() && x.traduction.isBlank()) null else x
        }
    }

    /** The line shown at [t] (UTC ms), or null; the last one begun wins where two overlap. */
    fun ligneA(l: List<Replique>, t: Long): Replique? = l.getOrNull(indiceA(l, t))

    /** [ligneA]'s index in [l], -1 when none. */
    fun indiceA(l: List<Replique>, t: Long): Int = l.indexOfLast { t >= it.deMs && t <= it.aMs + TENUE_MS }

    /** The [n] lines said just before line [i] of [l] (in order; those ended more than [PASSE_MS] before it began left out). */
    fun passees(l: List<Replique>, i: Int, n: Int): List<Replique> {
        if (n <= 0 || i <= 0) return emptyList()
        val r = l[i]; val out = ArrayList<Replique>()
        var j = i - 1
        while (j >= 0 && out.size < n) {
            val p = l[j]
            if (p.deMs < r.deMs && r.deMs - p.aMs <= PASSE_MS) out += p else if (p.deMs < r.deMs) break
            j--
        }
        return out.reversed()
    }

    /** Every line moved by [decalageMs] (the manual setting, per film). */
    fun decale(l: List<Replique>, decalageMs: Long): List<Replique> =
        if (decalageMs == 0L) l else l.map { Replique(it.deMs + decalageMs, it.aMs + decalageMs, it.texte, it.traduction, it.confiance) }

    /** Where the pace is held at real time to read them: each line, a little around. */
    fun plages(l: List<Replique>): List<LongRange> = l.map { (it.deMs - AUTOUR_MS)..(it.aMs + TENUE_MS + AUTOUR_MS) }

    // ---------------------------------------------------------------- kept beside the pass

    fun fichier(dossier: File, idPassage: String) = File(dossier, idPassage.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    fun json(l: List<Replique>, cible: String, langue: String): String = JSONObject().put("cible", cible).put("langue", langue)
        .put("repliques", JSONArray(l.map { JSONObject().put("de", it.deMs).put("a", it.aMs).put("t", it.texte).put("x", it.traduction).put("c", Math.round(it.confiance * 100) / 100.0) })).toString()

    class Lu(val cible: String, val langue: String, val repliques: List<Replique>)

    fun lit(f: File): Lu? = runCatching {
        val o = JSONObject(f.readText(Charsets.UTF_8))
        val a = o.getJSONArray("repliques")
        Lu(o.optString("cible"), o.optString("langue"), (0 until a.length()).map { a.getJSONObject(it) }
            .map { Replique(it.getLong("de"), it.getLong("a"), it.optString("t"), it.optString("x"), it.optDouble("c", 1.0).toFloat()) }.sortedBy { it.deMs })
    }.getOrNull()

    // ---------------------------------------------------------------- placed in time

    /**
     * The sound's own level, a value per 20 ms: Whisper's times (a segment's, even a word's) often come a few tenths of a
     * second before the voice, so a line is moved onto where the sound really begins and ends ([cale]).
     */
    class Enveloppe(pcm: FloatArray) {
        private val e: FloatArray = FloatArray(pcm.size / 320) { i -> var a = 0.0; for (k in i * 320 until i * 320 + 320) a += pcm[k] * pcm[k]; Math.sqrt(a / 320).toFloat() }
        private val seuil: Float = run {
            if (e.size < 10) return@run Float.MAX_VALUE
            val tri = e.sortedArray()
            val bas = tri[e.size / 10]; val haut = tri[(e.size * 9) / 10]
            bas + 0.2f * (haut - bas)
        }
        private fun fort(i: Int) = i in 0 until e.size - 2 && e[i] >= seuil && e[i + 1] >= seuil && e[i + 2] >= seuil * 0.8f
        /**
         * [deS]..[aS] (seconds in the piece) moved onto the sound: the start forward to where the level rises (at most 1.5 s)
         * or, if the level is already up before it, back a little (0.25 s at most); the end back to where it falls.
         */
        fun cale(deS: Double, aS: Double): Pair<Double, Double> {
            if (seuil == Float.MAX_VALUE) return deS to aS
            val i0 = (deS * 50).toInt(); val i1 = (aS * 50).toInt()
            var d = deS; var a = aS
            val fin = minOf(i0 + 75, i1 - 10)
            var i = i0
            if (fort(i0)) { var k = i0; while (k > i0 - 12 && fort(k - 1)) k--; d = maxOf(0.0, k * 0.02 - 0.04) }
            else { while (i <= fin && !fort(i)) i++; if (i <= fin) d = maxOf(deS, i * 0.02 - 0.04) }
            val debutRech = maxOf(i1 - 75, ((d * 50).toInt()) + 10)
            var j = minOf(i1, e.size - 1)
            while (j >= debutRech && !(e[j] >= seuil)) j--
            if (j >= debutRech && j < i1) a = minOf(aS, (j + 1) * 0.02 + 0.12)
            return d to maxOf(a, d + 0.3)
        }

        /**
         * A line's start [deS] (s in the piece) put on the voice: in a silence, forward to where the level rises (never past [maxS]);
         * on the voice already, back to where that burst began ([recul] s at most). The regular anchors of the lines inside a piece.
         */
        fun ancre(deS: Double, maxS: Double, recul: Double = 0.12): Double {
            if (seuil == Float.MAX_VALUE) return deS
            val i0 = (deS * 50).toInt()
            if (fort(i0)) {
                var k = i0; val lim = i0 - Math.round(recul * 50).toInt()
                while (k > lim && fort(k - 1)) k--
                return if (k < i0) maxOf(0.0, k * 0.02) else deS
            }
            val fin = (maxS * 50).toInt()
            var i = i0
            while (i <= fin && !fort(i)) i++
            return if (i <= fin) maxOf(deS, i * 0.02 - 0.04) else deS
        }
    }

    /** A word: its text, from, to (seconds in the piece) and the engine's confidence in it (0..1). */
    class Unite(val texte: String, val de: Double, val a: Double, val proba: Double)

    /** Whisper's tokens joined in words (a token without a leading space continues the one before). */
    fun unites(mots: List<Mot>): List<Unite> {
        val l = ArrayList<Unite>()
        for (m in mots) {
            if (m.texte.isBlank()) continue
            if (l.isNotEmpty() && !m.texte.startsWith(" ")) { val u = l.removeAt(l.size - 1); l += Unite(u.texte + m.texte, u.de, maxOf(u.a, m.finS), minOf(u.proba, m.proba)) }
            else l += Unite(m.texte.trim(), m.debutS, m.finS, m.proba)
        }
        return l
    }

    /**
     * The words' times made sound: a word is an anchor when its time is plausible (in [deS]..[aS], after the anchor before it, not
     * absurdly long for its length); the others are shared in proportion to their characters between the anchors round them
     * ([deS] and [aS] at the ends) — a piece badly timed by the engine is spread over its voice instead of drifting.
     */
    fun repare(u: List<Unite>, deS: Double, aS: Double): List<Unite> {
        if (u.isEmpty()) return u
        val ok = BooleanArray(u.size)
        var der = deS - 0.5
        for (i in u.indices) {
            val x = u[i]
            ok[i] = x.de >= der - 1e-6 && x.a >= x.de && x.de <= aS + 0.5 && x.a - x.de <= 3.0 + 0.2 * x.texte.length
            if (ok[i]) der = x.de
        }
        if (ok.all { it }) return u
        val out = u.toMutableList()
        var i = 0
        while (i < u.size) {
            if (ok[i]) { i++; continue }
            var j = i; while (j < u.size && !ok[j]) j++
            // From the end of the anchor before (or deS) to the start of the one after (or aS), by characters.
            val t0 = if (i > 0) maxOf(u[i - 1].a, u[i - 1].de) else deS
            val t1 = maxOf(t0, if (j < u.size) u[j].de else aS)
            val poids = (i until j).map { u[it].texte.length + 1.0 }; val total = poids.sum()
            var cum = 0.0
            for (k in i until j) {
                val de = t0 + (t1 - t0) * cum / total; cum += poids[k - i]
                out[k] = Unite(u[k].texte, de, t0 + (t1 - t0) * cum / total, u[k].proba)
            }
            i = j
        }
        return out
    }

    /**
     * The words cut in short lines that follow the voice: at most [LIGNE_MAX] characters, and cut too where the voice pauses (a silence
     * of [PAUSE_S] between two words) — each line on its own first and last word (ms in the piece; the first starts at [deS], the last ends
     * at [aS], the sound's own), each line's words written by [net], the translation shared by words, the line's confidence the mean of its words'.
     */
    fun decoupeMots(mots: List<Mot>, net: (String) -> String, trad: String, deS: Double, aS: Double): List<Replique> {
        val u = repare(unites(mots), deS, aS)
        if (u.isEmpty()) return emptyList()
        val groupes = ArrayList<IntRange>(); var d = 0; var len = 0
        for (i in u.indices) {
            val l = u[i].texte.length + (if (len > 0) 1 else 0)
            val pause = i > d && u[i].de - u[i - 1].a >= PAUSE_S
            // Never longer than DUREE_MAX_S: a fresh start (an anchor on the voice) at least that often.
            val longue = i > d && u[i].a - u[d].de > DUREE_MAX_S
            if (len > 0 && (len + l > LIGNE_MAX || pause || longue)) { groupes += d until i; d = i; len = u[i].texte.length } else len += l
        }
        groupes += d until u.size
        // A word or two alone before a long pause: said with the phrase after it, just before it (not on the noise before the voice).
        var suite = -1      // with an orphan: the first word of the phrase it is joined to
        if (groupes.size >= 2) {
            val g0 = groupes[0]; val g1 = groupes[1]
            val car = g0.sumOf { u[it].texte.length + 1 } - 1
            if (g0.count() <= 2 && car <= ORPHELIN_CAR && u[g1.first].de - u[g0.last].a >= ORPHELIN_S) {
                groupes[0] = g0.first..g1.last; groupes.removeAt(1); suite = g1.first
            }
        }
        val tw = trad.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return groupes.mapIndexed { gi, g ->
            val a = if (gi == 0 && suite >= 0) {
                // The phrase's own first word, less the time to say the orphan (about 70 ms a character).
                val car = (g.first until suite).sumOf { u[it].texte.length + 1 }
                maxOf(deS, u[suite].de - (0.07 * car).coerceIn(0.25, 1.0))
            } else if (gi == 0) deS else u[g.first].de
            val b = if (gi == groupes.size - 1) aS else u[g.last].a
            val k0 = Math.round(tw.size.toDouble() * gi / groupes.size).toInt(); val k1 = Math.round(tw.size.toDouble() * (gi + 1) / groupes.size).toInt()
            Replique(Math.round(a * 1000), maxOf(Math.round(b * 1000), Math.round(a * 1000) + 300), net(g.joinToString(" ") { u[it].texte }), tw.subList(k0, k1).joinToString(" "),
                g.map { u[it].proba }.average().toFloat())
        }
    }

    // ---------------------------------------------------------------- written down

    /**
     * Writes down a recording: [source] at [rate] Hz whose first sample is at [debutMs] (UTC), cut into pieces of voice
     * ([DecoupeVoix]), each given to [moteur] (blank, hallucinated and repeated lines set aside, [FiltrePhonie]), the
     * lines placed at their time. [progres] 0..1; [annule] true stops (what was written so far is returned).
     * Throws what the engine throws (dead, not installed).
     */
    fun ecrit(source: SourcePcm, rate: Int, debutMs: Long, moteur: MoteurPhonie, r: Reglages,
              annule: () -> Boolean = { false }, progres: (Float) -> Unit = {}, dureeMs: Long = 0L): List<Replique> {
        moteur.options(r.stt)
        val decoupe = DecoupeVoix()
        val re = Reechantillonneur(rate)
        val segments = ArrayList<DecoupeVoix.Segment>()
        val buf = ShortArray(rate)
        var lus = 0L
        while (true) {
            val n = source.lis(buf); if (n <= 0) break
            lus += n
            segments += decoupe.pousse(re.pousse(buf, n))
            if (dureeMs > 0) progres(0.15f * minOf(1f, (lus * 1000f / rate) / dureeMs))
        }
        decoupe.vide()?.let { segments += it }
        val sortie = ArrayList<Replique>()
        var id = 0L
        segments.forEachIndexed { i, seg ->
            if (annule()) return@forEachIndexed
            progres(0.15f + 0.85f * i / segments.size.coerceAtLeast(1))
            val rep = moteur.transcrit(++id, DecoupeVoix.normalise(seg.pcm), r.langue, r.cible.isNotBlank(), r.cible, r.prompt, r.mots)
            if (rep !is fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message.Reponse) return@forEachIndexed
            val de0 = debutMs + seg.debut * 1000L / 16_000L
            val gardes = FiltrePhonie.garde(rep.morceaux, r.sensibilite).filterNot { LangageOm.recopieDuPrompt(it.texte, r.prompt) }
            if (gardes.isEmpty()) return@forEachIndexed
            val env = Enveloppe(DecoupeVoix.normalise(seg.pcm))
            fun net(t: String, langue: String) = runCatching { r.corrige(t.trim(), langue) }.getOrDefault(t.trim())
            val parMorceau = gardes.any { it.traduction.isNotBlank() }
            // Only the whole piece translated: one group (words and translation together over the piece), else one per segment.
            val groupes: List<Triple<List<Morceau>, String, String>> =
                if (r.cible.isNotBlank() && !parMorceau && rep.traduction.isNotBlank()) listOf(Triple(gardes, "", net(rep.traduction, rep.langueCible.ifBlank { r.cible })))
                else gardes.map { m -> Triple(listOf(m), "", if (r.cible.isBlank()) "" else net(m.traduction, rep.langueCible.ifBlank { r.cible })) }
            val duSegment = ArrayList<Replique>()
            for ((ms, _, trad) in groupes) {
                val mots = ms.flatMap { it.mots }.filter { it.texte.isNotBlank() }
                val texte = net(ms.joinToString(" ") { it.texte }, rep.langue)
                // Placed on the words' own times when the engine gave them, else on the segment's ends; then on the sound itself.
                val deS0 = if (mots.isNotEmpty()) mots.first().debutS else ms.first().debutS
                val aS0 = if (mots.isNotEmpty()) mots.last().finS else ms.last().finS
                val (deS, aS) = env.cale(deS0, aS0)
                val brut = if (mots.isNotEmpty()) decoupeMots(mots, { x -> net(x, rep.langue) }, trad, deS, aS)
                    else decoupe(Replique(0, 0, texte, trad)).let { pieces ->
                        // No words: the time shared in proportion to the pieces' lengths.
                        val total = pieces.sumOf { it.texte.length.coerceAtLeast(1) }.toDouble(); var cum = 0.0; var t0 = deS
                        pieces.map { p -> cum += p.texte.length.coerceAtLeast(1); val t1 = deS + (aS - deS) * cum / total; Replique(Math.round(t0 * 1000), Math.round(t1 * 1000), p.texte, p.traduction).also { t0 = t1 } }
                    }
                // Each line put back on the sound where it begins (the anchors: a line lasts DUREE_MAX_S at most), in order, inside its own span.
                var avant = -1.0
                for (p in brut) {
                    val d = p.deMs / 1000.0; val f = p.aMs / 1000.0
                    val x = env.ancre(d, minOf(d + 1.0, f - 0.3)).coerceAtLeast(avant + 0.3).coerceAtMost(maxOf(d, f - 0.3))
                    avant = x
                    val dx = Math.round(x * 1000)
                    duSegment += Replique(de0 + dx, maxOf(de0 + p.aMs, de0 + dx + 400), p.texte, p.traduction, p.confiance)
                }
            }
            // Each line given the translation of its own words (one exchange for the piece's lines); the shares by words kept if the engine cannot.
            val cible = rep.langueCible.ifBlank { r.cible }
            val parLigne = if (traduitParLigne(r, rep) && duSegment.isNotEmpty())
                runCatching { traduitLignes(moteur, id, duSegment.map { it.texte }, rep.langue, cible) }.getOrNull() else null
            sortie += if (parLigne == null) duSegment
                else duSegment.mapIndexed { k, x -> Replique(x.deMs, x.aMs, x.texte, net(parLigne[k], cible), x.confiance) }
        }
        progres(1f)
        // Overlaps cut short: a line ends where the next begins.
        val l = sortie.sortedBy { it.deMs }
        return l.mapIndexed { i, x -> val suiv = l.getOrNull(i + 1); if (suiv != null && x.aMs > suiv.deMs) Replique(x.deMs, maxOf(x.deMs + 1, suiv.deMs), x.texte, x.traduction, x.confiance) else x }
    }

    /** The lines are translated one by one when the engine translated the piece itself (Argos, into the language asked), not Whisper's English. */
    fun traduitParLigne(r: Reglages, rep: fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message.Reponse): Boolean =
        r.cible.isNotBlank() && r.cible != "whisper" && rep.traductionErreur.isBlank() && rep.langue.isNotBlank() &&
            rep.langueCible.equals(r.cible, ignoreCase = true) && (rep.traduction.isNotBlank() || rep.morceaux.any { it.traduction.isNotBlank() })

    /** [textes] translated each on its own by [moteur] (by batches of [LOT_TRADUCTION]); null when one batch fails. */
    fun traduitLignes(moteur: MoteurPhonie, id: Long, textes: List<String>, de: String, cible: String): List<String>? {
        val out = ArrayList<String>(textes.size)
        for ((k, lot) in textes.chunked(LOT_TRADUCTION).withIndex()) {
            val x = moteur.traduit(-(id * 1000 + k + 1), lot, de, cible) ?: return null
            if (x.size != lot.size) return null
            out += x
        }
        return out
    }

    /** The lines translated at most this many in one exchange (the frame's header stays small). */
    const val LOT_TRADUCTION = 40

    // ---------------------------------------------------------------- how they look

    /**
     * One zone of subtitles (the words heard, or their translation): shown or not, where ([x], [y]: shares of the free room,
     * 0 left/top, 1 right/bottom, as the logo), how wide at most ([l]: share of the frame's width), its text ([police]: « » the
     * system's sans, « serif », « mono », or one of [POLICES]; [taille]: share of the frame's height), [couleur] and [contour]
     * (px at 720 p, 0 none), [ombre], the band behind ([fond]: opacity 0..1), [align] (left, center, right), the fade in.
     */
    class Zone(val actif: Boolean, val x: Float, val y: Float, val l: Float, val police: String, val taille: Float, val gras: Boolean,
               val italique: Boolean, val couleur: Int, val contour: Float, val ombre: Boolean, val fond: Float, val align: String, val fondu: Boolean) {
        fun json(): JSONObject = JSONObject().put("on", actif).put("x", x.toDouble()).put("y", y.toDouble()).put("l", l.toDouble()).put("police", police)
            .put("taille", taille.toDouble()).put("gras", gras).put("it", italique).put("couleur", String.format("#%06X", couleur and 0xFFFFFF))
            .put("contour", contour.toDouble()).put("ombre", ombre).put("fond", fond.toDouble()).put("align", align).put("fondu", fondu)
    }

    /** The two zones, and how many lines already said are shown dimmed above the current one in each ([passees]: 0 to 3). */
    class Style(val orig: Zone, val trad: Zone, val passees: Int = PASSEES_DEFAUT)

    /** The lines already said shown by default above the current one. */
    const val PASSEES_DEFAUT = 2
    /** Their opacity: the same size and wrapping as the current line, only dimmed (a column that scrolls without a jump). */
    const val PASSEES_OPACITE = 0.55f

    /** The embedded fonts' ids (the OFL display fonts SatMe carries) beside the system's three. */
    val POLICES: List<String> = listOf("", "serif", "mono") + fr.f4ioz.satcombo.sstv.PlanchePolices.LISTE.map { it.id }

    val ORIG_DEFAUT = Zone(true, 0.5f, 0.90f, 0.86f, "", 0.040f, true, false, 0xFFFFFF, 1.5f, true, 0.45f, "center", true)
    val TRAD_DEFAUT = Zone(true, 0.5f, 0.99f, 0.86f, "", 0.036f, false, true, 0xFFD166, 1.5f, true, 0.45f, "center", true)
    val DEFAUT = Style(ORIG_DEFAUT, TRAD_DEFAUT)

    private fun couleur(s: String, d: Int) = Regex("#?([0-9A-Fa-f]{6})").matchEntire(s.trim())?.groupValues?.get(1)?.toInt(16) ?: d

    private fun zone(o: JSONObject?, d: Zone): Zone {
        if (o == null) return d
        return Zone(o.optBoolean("on", d.actif), o.optDouble("x", d.x.toDouble()).toFloat().coerceIn(0f, 1f), o.optDouble("y", d.y.toDouble()).toFloat().coerceIn(0f, 1f),
            o.optDouble("l", d.l.toDouble()).toFloat().coerceIn(0.2f, 1f), o.optString("police", d.police).takeIf { it in POLICES } ?: d.police,
            o.optDouble("taille", d.taille.toDouble()).toFloat().coerceIn(0.015f, 0.12f), o.optBoolean("gras", d.gras), o.optBoolean("it", d.italique),
            couleur(o.optString("couleur"), d.couleur), o.optDouble("contour", d.contour.toDouble()).toFloat().coerceIn(0f, 6f), o.optBoolean("ombre", d.ombre),
            o.optDouble("fond", d.fond.toDouble()).toFloat().coerceIn(0f, 1f), o.optString("align", d.align).takeIf { it in setOf("left", "center", "right") } ?: d.align,
            o.optBoolean("fondu", d.fondu))
    }

    /** The style the request's words give (« stz »: JSON of the two zones); the defaults where missing or wrong. */
    fun style(texte: String): Style {
        if (texte.isBlank()) return DEFAUT
        val o = runCatching { JSONObject(texte) }.getOrNull() ?: return DEFAUT
        return Style(zone(o.optJSONObject("orig"), ORIG_DEFAUT), zone(o.optJSONObject("trad"), TRAD_DEFAUT), o.optInt("passe", PASSEES_DEFAUT).coerceIn(0, 3))
    }

    /** The three presets the page offers (« Classique », « Discret », « Promo »), as the page's zones' JSON. */
    fun modeles(): Map<String, Style> = mapOf(
        "classique" to DEFAUT,
        "discret" to Style(Zone(true, 0.5f, 0.97f, 0.7f, "", 0.030f, false, false, 0xF0F0F0, 0.8f, true, 0f, "center", true),
            Zone(true, 0.5f, 1.0f, 0.7f, "", 0.027f, false, true, 0xBFD8FF, 0.8f, true, 0f, "center", true)),
        "promo" to Style(Zone(true, 0.5f, 0.86f, 0.80f, "russo", 0.050f, false, false, 0xFFFFFF, 3f, true, 0f, "center", true),
            Zone(true, 0.5f, 0.98f, 0.80f, "russo", 0.040f, false, false, 0xFFD166, 2.5f, true, 0f, "center", true)))

    // ---------------------------------------------------------------- drawn

    private val polices = HashMap<String, java.awt.Font?>()
    private fun base(id: String): java.awt.Font = when (id) {
        "" -> RenduPc.police(10f)
        "serif" -> java.awt.Font(java.awt.Font.SERIF, java.awt.Font.PLAIN, 10)
        "mono" -> java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 10)
        else -> synchronized(polices) { polices.getOrPut(id) { PlancheRenduPc.police(id) } } ?: RenduPc.police(10f)
    }

    /** [texte] cut in lines no wider than [maxL] px (words kept whole; a word wider than that is cut where it must). */
    fun lignes(texte: String, fm: java.awt.FontMetrics, maxL: Float): List<String> {
        val out = ArrayList<String>()
        for (para in texte.split('\n')) {
            var cur = ""
            for (mot0 in para.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                var mot = mot0
                while (fm.stringWidth(mot) > maxL && mot.length > 1) {
                    var k = mot.length - 1; while (k > 1 && fm.stringWidth(mot.substring(0, k)) > maxL) k--
                    if (cur.isNotEmpty()) { out += cur; cur = "" }
                    out += mot.substring(0, k); mot = mot.substring(k)
                }
                val essai = if (cur.isEmpty()) mot else "$cur $mot"
                if (cur.isNotEmpty() && fm.stringWidth(essai) > maxL) { out += cur; cur = mot } else cur = essai
            }
            if (cur.isNotEmpty()) out += cur
        }
        return out
    }

    /** The zone's opacity at [t] for a line that began at [de] and ends at [a]: faded in over 250 ms, out over the line's hold. */
    fun opacite(z: Zone, t: Long, de: Long, a: Long): Float {
        if (!z.fondu) return 1f
        val entre = ((t - de) / 250f).coerceIn(0f, 1f)
        val sort = ((a + TENUE_MS - t) / FONDU_MS.toFloat()).coerceIn(0f, 1f)
        return minOf(entre, sort).coerceAtLeast(0.02f)
    }

    /** The box a zone takes for [texte] in a frame [w]×[h]: left, top, width, height (px) and its lines; the font is set on [g]. */
    class Boite(val x: Float, val y: Float, val l: Float, val h: Float, val lignes: List<String>, val fm: java.awt.FontMetrics, val pad: Float)

    fun boite(g: Graphics2D, texte: String, z: Zone, w: Int, h: Int): Boite? {
        val taillePx = (z.taille * h).coerceAtLeast(6f)
        val st = (if (z.gras) java.awt.Font.BOLD else 0) or (if (z.italique) java.awt.Font.ITALIC else 0)
        g.font = base(z.police).deriveFont(st, taillePx)
        val fm = g.fontMetrics
        val pad = taillePx * 0.35f
        val lw = z.l * w
        val ls = lignes(texte, fm, lw - 2 * pad)
        if (ls.isEmpty()) return null
        val bh = fm.height * ls.size + 2 * pad
        return Boite(z.x * maxOf(0f, w - lw), z.y * maxOf(0f, h - bh), lw, bh, ls, fm, pad)
    }

    /** One zone's text at its place, in its style, [alpha] 0..1. */
    fun dessineZone(g: Graphics2D, texte: String, z: Zone, w: Int, h: Int, alpha: Float = 1f, surligne: Boolean = false) {
        val b = boite(g, texte, z, w, h) ?: return
        dessineBoite(g, b, z, h, alpha, surligne)
    }

    /** A box ([boite]) drawn where it is, in [z]'s style. */
    fun dessineBoite(g: Graphics2D, b: Boite, z: Zone, h: Int, alpha: Float = 1f, surligne: Boolean = false) {
        g.font = b.fm.font
        val avant = g.composite
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha.coerceIn(0f, 1f))
        if (z.fond > 0f) { g.color = Color(0, 0, 0, Math.round(255 * z.fond)); val r = b.pad; g.fill(RoundRectangle2D.Float(b.x, b.y, b.l, b.h, r, r)) }
        val k = h / 720f
        b.lignes.forEachIndexed { i, s ->
            val lw = b.fm.stringWidth(s)
            val x = when (z.align) { "left" -> b.x + b.pad; "right" -> b.x + b.l - b.pad - lw; else -> b.x + (b.l - lw) / 2f }
            val y = b.y + b.pad + b.fm.height * i + b.fm.ascent
            if (z.ombre) { g.color = Color(0, 0, 0, 150); g.drawString(s, x + 2f * k + z.contour * 0.5f, y + 2f * k + z.contour * 0.5f) }
            if (z.contour > 0f) {
                g.color = Color.BLACK
                val c = z.contour * k; val n = 12
                for (j in 0 until n) { val an = 2 * Math.PI * j / n; g.drawString(s, x + (Math.cos(an) * c).toFloat(), y + (Math.sin(an) * c).toFloat()) }
            }
            g.color = Color(z.couleur)
            if (surligne) dessineSurligne(g, s, x, y, z.couleur) else g.drawString(s, x, y)
        }
        g.composite = avant
    }

    /** Callsigns and squares in [COULEUR_INDICATIF], the rest in [couleur] (same font: the line's width does not change). */
    private fun dessineSurligne(g: Graphics2D, s: String, x: Float, y: Float, couleur: Int) {
        val marques = EpellationRadio.reperes(s)
        var pos = 0; var cx = x
        fun morceau(a: Int, b: Int, c: Int) { if (b <= a) return; g.color = Color(c); val m = s.substring(a, b); g.drawString(m, cx, y); cx += g.fontMetrics.stringWidth(m) }
        for (m in marques) { if (m.debut < pos) continue; morceau(pos, m.debut, couleur); morceau(m.debut, m.fin, COULEUR_INDICATIF); pos = m.fin }
        morceau(pos, s.length, couleur)
    }

    /** The callsigns shown in colour (a warm yellow). */
    const val COULEUR_INDICATIF = 0xFFD740

    /**
     * The line at [t] drawn in its two zones (the words heard, the translation when there is one), each a column scrolled like end
     * credits ([colonne]): the lines just said ([Style.passees], [passees]) above the current one, all in the same size and wrapping,
     * the current one bright and the others dimmed. The two columns never cover each other: the upper one is drawn above the
     * line between them, the lower one below it.
     */
    fun dessine(g: Graphics2D, l: List<Replique>, st: Style, t: Long, w: Int, h: Int, surligne: Boolean = false) {
        val (co, ct) = colonnes(g, l, st, t, w, h) ?: return
        // The line between the two columns, moving with the upper one's place: the upper one drawn above it, the lower one below — a line
        // rising into its place comes out from behind the other zone.
        val avant = g.clip
        val ecart = ECART_PX * h / 720f
        if (co != null && ct != null) {
            val origEnHaut = co.bas <= ct.bas
            val haut = if (origEnHaut) co else ct
            // (Two zones set to overlap: the upper column is raised above the lower one's place ([colonnes]), so a settled line is never cut.)
            val sepH = haut.bas + ecart; val sepB = sepH
            fun dans(c: Colonne, z: Zone, sl: Boolean, y0: Float, y1: Float) {
                g.clip(java.awt.geom.Rectangle2D.Float(0f, y0, w.toFloat(), y1 - y0)); c.dessine(g, z, h, sl); g.clip = avant
            }
            dans(co, st.orig, surligne, if (origEnHaut) 0f else sepB, if (origEnHaut) sepH else h.toFloat())
            dans(ct, st.trad, false, if (origEnHaut) sepB else 0f, if (origEnHaut) h.toFloat() else sepH)
        } else {
            co?.dessine(g, st.orig, h, surligne); ct?.dessine(g, st.trad, h, false)
        }
    }

    /** The two columns at [t] (the words heard, the translation; null when off), or null when no line is shown. */
    fun colonnes(g: Graphics2D, l: List<Replique>, st: Style, t: Long, w: Int, h: Int): Pair<Colonne?, Colonne?>? {
        val i = indiceA(l, t); if (i < 0) return null
        val cache = HashMap<Pair<Int, Boolean>, Boite?>()
        fun bx(k: Int, orig: Boolean): Boite? = cache.getOrPut(k to orig) {
            val z = if (orig) st.orig else st.trad
            val tx = (if (orig) l[k].texte else l[k].traduction).trim()
            if (!z.actif || tx.isEmpty()) null else boite(g, tx, z, w, h)
        }
        val co = if (st.orig.actif) colonne(l, i, st, st.orig, t, h, { bx(it, true) }, { bx(it, false) }) else null
        val ct = if (st.trad.actif) colonne(l, i, st, st.trad, t, h, { bx(it, false) }, { bx(it, true) }) else null
        if (co == null || ct == null) return co to ct
        // Two zones whose places overlap (a long line in each, close together): the upper column raised just above the lower one's place.
        val origEnHaut = co.bas <= ct.bas
        val haut = if (origEnHaut) co else ct; val bas = if (origEnHaut) ct else co
        // How much in each settled state, carried from one to the next along the rise like the rest (a straight move, never back down).
        val ecart = ECART_PX * h / 720f
        fun tropDe(s: Int) = maxOf(0f, (haut.basDe[s] ?: haut.bas) + ecart - (bas.hautDe[s] ?: bas.haut))
        var trop = tropDe(haut.etat)
        for ((s, r) in haut.reste) trop += (tropDe(s - 1) - tropDe(s)) * r
        if (trop <= 0f) return co to ct
        val leve = haut.decale(-trop)
        return if (origEnHaut) leve to ct else co to leve
    }

    /** How long the column takes to rise when a new line begins (ms). */
    const val GLISSE_MS = 750L
    /** The space between two lines of a column (px at 720 p). */
    const val ECART_PX = 2f

    /** The rise's progress 0..1 [dt] ms after a line began: eased in and out (smoothstep), the even pace a film at 8 frames a second shows best. */
    fun glisse(dt: Long): Float { val x = (dt / GLISSE_MS.toFloat()).coerceIn(0f, 1f); return x * x * (3f - 2f * x) }

    /**
     * One zone's column at [t], line [i] current. Every line keeps one box (the zone's size and width: its wrapping never changes).
     * In the settled state of line j the current line sits on the zone's own place ([boite]) and the lines said before are stacked
     * upward from it, as many as [Style.passees] that stay in the frame and clear of the other zone's place. Between two states the
     * column moves by time: each line's height and opacity go from the old state to the new along [glisse] — the column rises by the
     * new line's height, the oldest fades at the top, the new one rises from below as it appears; never a jump, even when a new line
     * comes before the last rise ended (the rises add up).
     */
    class Colonne(val boites: Map<Int, Boite>, val y: Map<Int, Float>, val alpha: Map<Int, Float>,
                  /** The current line's place, top and bottom (they move smoothly too when the lines' heights differ). */
                  val haut: Float, val bas: Float,
                  /** The current line's index, the rises under way (each line that began one and how much of it is left, 1..0). */
                  val etat: Int = -1, val reste: List<Pair<Int, Float>> = emptyList(),
                  /** The current line's place, top and bottom, in each settled state of the rises under way. */
                  val hautDe: Map<Int, Float> = emptyMap(), val basDe: Map<Int, Float> = emptyMap()) {
        /** The same column moved by [dy] px. */
        fun decale(dy: Float) = Colonne(boites, y.mapValues { it.value + dy }, alpha, haut + dy, bas + dy, etat, reste,
            hautDe.mapValues { it.value + dy }, basDe.mapValues { it.value + dy })
        fun dessine(g: Graphics2D, z: Zone, h: Int, surligne: Boolean) {
            for ((k, b) in boites.toSortedMap()) {
                val a = alpha[k] ?: 0f; if (a <= 0.004f) continue
                val yy = y[k] ?: continue
                dessineBoite(g, Boite(b.x, yy, b.l, b.h, b.lignes, b.fm, b.pad), z, h, a, surligne)
            }
        }
    }

    /** The column of zone [z] whose boxes [bx] gives (null: blank or off), the other zone's [autre] (to keep clear of it). */
    private fun colonne(l: List<Replique>, i: Int, st: Style, z: Zone, t: Long, h: Int, bx: (Int) -> Boite?, autre: (Int) -> Boite?): Colonne {
        val ecart = ECART_PX * h / 720f
        // The rises still under way: line s began less than GLISSE_MS ago while line s-1 was still shown.
        val recentes = ArrayList<Int>()
        var j = i
        while (j >= 1 && recentes.size < 12 && glisse(t - l[j].deMs) < 1f && l[j].deMs <= l[j - 1].aMs + TENUE_MS) { recentes += j; j-- }
        val debut = j            // the line the column started with (after a silence: faded in)
        val av = HashMap<Int, List<Int>>()
        fun avant(s: Int) = av.getOrPut(s) { passees(l, s, st.passees).map { p -> l.indexOf(p) }.filter { it >= 0 } }
        val boites = java.util.TreeMap<Int, Boite>()
        for (s in debut..i) for (k in avant(s) + s) if (k !in boites) bx(k)?.let { boites[k] = it }
        fun pas(k: Int) = boites[k]?.let { it.h + ecart } ?: 0f
        /** The bottom of the current line's place in state s (a blank line: the zone's own place, empty). */
        fun base(s: Int): Float = boites[s]?.let { it.y + it.h } ?: (z.y * h)
        /** Line k's bottom in state s: the place's bottom, less the steps of the lines after it up to s (or, after s, below it). */
        fun bottom(k: Int, s: Int): Float {
            var y = base(s)
            if (k <= s) { for (m in k + 1..s) y -= pas(m) } else { for (m in s + 1..k) y += pas(m) }
            return y
        }
        val ciblesCache = HashMap<Int, Map<Int, Float>>()
        /** Every line's opacity in the settled state s: the current one 1, those said before it that fit [PASSEES_OPACITE], the others 0. */
        fun cibles(s: Int): Map<Int, Float> = ciblesCache.getOrPut(s) {
            val m = HashMap<Int, Float>()
            if (boites[s] == null) return@getOrPut m
            m[s] = 1f
            val o = autre(s)
            // Stacked upward from the newest: shown while within the frame and clear of the other zone's place.
            for (k in avant(s).reversed()) {
                val b = boites[k] ?: continue
                val bas = bottom(k, s); val top = bas - b.h
                if (top < 0f) break
                if (o != null && b.x < o.x + o.l && o.x < b.x + b.l && top < o.y + o.h && o.y < bas) break
                m[k] = PASSEES_OPACITE
            }
            m
        }
        fun haut(s: Int) = base(s) - (boites[s]?.h ?: 0f)
        var basT = base(i); var hautT = haut(i)
        for (s in recentes) { val r = 1f - glisse(t - l[s].deMs); basT += (base(s - 1) - base(s)) * r; hautT += (haut(s - 1) - haut(s)) * r }
        // The column's own fade: in over 250 ms from the line it started with, out over the end of the current line's hold; where a line
        // came while the one before was already fading out, from that opacity back to full along the rise (no jump).
        var reprise = 1f
        for (s in recentes) reprise -= (1f - sortie(z, l[s].deMs, l[s - 1].aMs)) * (1f - glisse(t - l[s].deMs))
        val fondu = if (!z.fondu) 1f else minOf(((t - l[debut].deMs) / 250f).coerceIn(0f, 1f), sortie(z, t, l[i].aMs)) * reprise.coerceIn(0f, 1f)
        val ys = HashMap<Int, Float>(); val alphas = HashMap<Int, Float>()
        for ((k, b) in boites) {
            if (k > i) continue
            var y = bottom(k, i); var a = cibles(i)[k] ?: 0f
            for (s in recentes) {
                val p = glisse(t - l[s].deMs); val r = 1f - p
                y += (bottom(k, s - 1) - bottom(k, s)) * r
                // A line appears late in the rise and leaves early: faint while it crosses the edge between the zones or the frame's.
                val d = (cibles(s)[k] ?: 0f) - (cibles(s - 1)[k] ?: 0f)
                a -= d * (if (d > 0f) 1f - p * p else r * r * r)
            }
            ys[k] = y - b.h; alphas[k] = a.coerceIn(0f, 1f) * fondu
        }
        return Colonne(boites, ys, alphas, hautT, basT, i, recentes.map { it to 1f - glisse(t - l[it].deMs) },
            (debut..i).associateWith { haut(it) }, (debut..i).associateWith { base(it) })
    }

    /** The fade out at the end of the current line's hold. */
    private fun sortie(z: Zone, t: Long, a: Long): Float = if (!z.fondu) 1f else ((a + TENUE_MS - t) / FONDU_MS.toFloat()).coerceIn(0f, 1f)
}

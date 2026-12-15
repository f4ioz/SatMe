/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.json.JSONArray
import org.json.JSONObject

/**
 * « Sous-titres de la phonie » of the live parts ([DirectSitePc.Canal.PHONIE], off by default): the overs « Phonie → texte »
 * wrote out, sent to the owner's site as subtitles — the same message as TellusMe's (`soustitres`), so the site shows both
 * with the same strip. **Text only**: the over as it is shown here (ham radio's writing, never the recogniser's raw text),
 * what the analysis found in it, how sure each callsign is. No sound, no setting, no file's path, no engine's name, no
 * frequency.
 *
 * [tic] is the pace, the same as TellusMe's: every [PERIODE_MS] the overs written since the last look; one goes only if its
 * voice began after the watch did (nothing old when the box is ticked), was all outside the station's transmissions (never
 * its own voice, [MARGE_EMISSION_MS] around them) and ended less than [AGE_MS] ago. One message at most a look, never while
 * transmitting, [ATTENTE] waiting at most. Nothing when « Phonie → texte » is off ([source] says null).
 */
class PhonieSitePc(private val source: () -> List<Replique>?, private val emet: () -> Boolean) {

    /** One over as the analysis left it: when its voice began, how long, the satellite, the language, how sure, the text, what was found, who spoke. */
    class Replique(val id: Long, val t: Long, val dureeMs: Long, val satellite: String, val langue: String, val confiance: Double,
                   val texte: String, val marques: List<Marque> = emptyList(), val de: String? = null)
    /**
     * Something found in an over's text: `INDICATIF`, `CARRE` or `REPORT`, its value, where it is (start inclusive, end exclusive);
     * for a callsign, how sure it is ([certitude]: `sur`, `probable`, `incertain`), what was said for it ([dit]), another reading proposed ([propose]).
     */
    class Marque(val genre: String, val valeur: String, val debut: Int, val fin: Int, val certitude: String = "", val dit: String? = null, val propose: String? = null)

    private var dernierId = 0L
    private var dernierLuMs = 0L
    private val dus = ArrayDeque<Replique>()
    private val emissions = ArrayDeque<LongArray>()
    private var veilleMs = 0L
    private var dernierRegardMs = 0L
    @Volatile var envoyes = 0L; private set
    /** `coupe`, `phonie` (« Phonie → texte » off), `emission`, `pret`, `envoi`. */
    @Volatile var etat = "coupe"; private set

    /** The box unticked (or nothing may go): what waited is forgotten, the watch starts again when it is ticked. */
    @Synchronized fun coupe() { dus.clear(); emissions.clear(); veilleMs = 0L; etat = "coupe" }

    /**
     * One step at [t] (called every second while the box is ticked): the subtitle to send now, or null. [peutEnvoyer] false
     * (the site refused, a wait is running): the watch goes on, what would have gone is dropped — nothing is kept for later.
     */
    @Synchronized fun tic(t: Long, peutEnvoyer: Boolean = true): JSONObject? {
        // The watch starts again after a hole (the box just ticked, the module switched off a while): what was said meanwhile is not sent.
        if (veilleMs == 0L || t - dernierRegardMs > VEILLE_TROU_MS) { veilleMs = t; dus.clear(); emissions.clear() }
        dernierRegardMs = t
        // Not known: taken as transmitting (nothing goes).
        val enEmission = runCatching(emet).getOrDefault(true)
        if (enEmission) {
            val e = emissions.lastOrNull()
            if (e != null && t - e[1] <= VEILLE_TROU_MS) e[1] = t else emissions.addLast(longArrayOf(t, t))
            while (emissions.size > 32) emissions.removeFirst()
        }
        if (t - dernierLuMs < PERIODE_MS) { if (enEmission) etat = "emission"; return null }
        dernierLuMs = t
        val l = runCatching(source).getOrNull()
        if (l == null) { dus.clear(); etat = "phonie"; return null }
        // Its numbers start again when SatMe-PC does, or when the list is cleared.
        val dernier = l.maxOfOrNull { it.id } ?: 0L
        if (dernier < dernierId) dernierId = 0L
        for (b in l.sortedBy { it.id }) {
            if (b.id <= dernierId) continue
            dernierId = b.id
            if (b.t < veilleMs || touche(b)) continue
            dus.addLast(b)
        }
        while (dus.size > ATTENTE) dus.removeFirst()
        while (dus.isNotEmpty() && t - (dus.first().t + dus.first().dureeMs) > AGE_MS) dus.removeFirst()
        if (enEmission) { etat = "emission"; return null }
        etat = if (envoyes > 0) "envoi" else "pret"
        val b = dus.removeFirstOrNull() ?: return null
        // An over heard while a transmission began after it was queued: checked again at the moment it would go.
        if (touche(b) || !peutEnvoyer) return null
        return sousTitre(b)?.also { envoyes++; etat = "envoi" }
    }

    private fun touche(b: Replique) = emissions.any { b.t - MARGE_EMISSION_MS <= it[1] && b.t + b.dureeMs + MARGE_EMISSION_MS >= it[0] }

    companion object {
        const val PERIODE_MS = 2_000L
        const val ATTENTE = 3
        /** An over that ended longer ago than this is not a subtitle any more. */
        const val AGE_MS = 30_000L
        /** Around a transmission, this long before and after: an over touching it is the station's own voice, never sent. */
        const val MARGE_EMISSION_MS = 1_500L
        const val VEILLE_TROU_MS = 3_000L
        /** A subtitle's text, in characters; what the analysis found, at most this many in one subtitle. */
        const val TEXTE_MAX = 280
        const val MARQUES_MAX = 12
        const val DIT_MAX = 60
        val GENRES = setOf("INDICATIF", "CARRE", "REPORT")
        val CERTITUDES = setOf("sur", "probable", "incertain")
        /** The satellite's name goes in the message's `mode` word (8 characters there): a longer one is left out. */
        const val MODE_MAX = 8
        private val LANGUE = Regex("^[a-z]{2,3}$")
        private val VALEUR = Regex("^[A-Z0-9/+\\- ]{1,12}$")
        private val INDICATIF = Regex("^[A-Z0-9]{1,4}/?[A-Z0-9]{1,8}(/[A-Z0-9]{1,4})?$")

        fun indicatif(s: String?): String? = s?.trim()?.uppercase()?.takeIf { it.length in 3..15 && INDICATIF.matches(it) && it.any(Char::isDigit) && it.any(Char::isLetter) }
        private fun propre(s: String?, max: Int) = s.orEmpty().replace(Regex("\\p{Cntrl}"), " ").replace(Regex("\\s+"), " ").trim().take(max)

        /**
         * One over as a subtitle, **the over already analysed**: the text in ham radio's writing cut at [TEXTE_MAX] characters, and
         * what the analysis found in it (`elements`: `g` the kind, `v` the value, `d`/`f` its place in the text). A callsign also says
         * how sure it is (`c`), what was said for it (`dit`) and, when doubtful, another reading proposed (`p`). With it: when the
         * voice began (`t`), how long (`dureeMs`), the satellite (`mode`), the language found, how sure (`conf`, 0…1), who spoke
         * (`de`, a valid callsign only). A control character becomes a space, one for one (the places stay true). Null when there
         * is no text.
         */
        fun sousTitre(b: Replique): JSONObject? {
            val texte = b.texte.replace(Regex("\\p{Cntrl}"), " ").take(TEXTE_MAX)
            if (texte.isBlank() || b.t <= 0L) return null
            val o = JSONObject().put("id", b.id).put("t", b.t).put("dureeMs", b.dureeMs.coerceIn(0L, 60_000L))
                .put("mode", propre(b.satellite, 40).uppercase().takeIf { it.length <= MODE_MAX }.orEmpty()).put("texte", texte)
            b.langue.trim().lowercase().takeIf { LANGUE.matches(it) }?.let { o.put("langue", it) }
            if (b.confiance.isFinite()) o.put("conf", Math.round(b.confiance.coerceIn(0.0, 1.0) * 100) / 100.0)
            val el = JSONArray()
            var fin = 0
            for (m in b.marques.sortedBy { it.debut }) {
                if (el.length() >= MARQUES_MAX) break
                if (m.genre !in GENRES || m.debut < fin || m.fin <= m.debut || m.fin > texte.length) continue
                val v = if (m.genre == "INDICATIF") indicatif(m.valeur) else m.valeur.trim().uppercase().takeIf { VALEUR.matches(it) }
                val e = JSONObject().put("g", m.genre).put("v", v ?: continue).put("d", m.debut).put("f", m.fin)
                if (m.genre == "INDICATIF") {
                    // How sure the callsign is, what was said for it, another reading proposed (a valid callsign only): shown beside it, never in its place.
                    if (m.certitude in CERTITUDES) e.put("c", m.certitude)
                    propre(m.dit, DIT_MAX).takeIf { it.isNotEmpty() }?.let { e.put("dit", it) }
                    indicatif(m.propose)?.takeIf { it != v }?.let { e.put("p", it) }
                }
                el.put(e)
                fin = m.fin
            }
            if (el.length() > 0) o.put("elements", el)
            indicatif(b.de)?.let { o.put("de", it) }
            return o
        }
    }
}

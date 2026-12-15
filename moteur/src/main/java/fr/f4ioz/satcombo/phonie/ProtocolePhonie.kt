/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/**
 * What SatMe and the speech-to-text helper (satme_phonie.py, a long-lived
 * child process) say to each other.
 *
 * To it, on its standard input, one frame per piece of voice:
 * `[u32 BE: header length][header, JSON UTF-8][u32 BE: PCM length][PCM s16le, 16 kHz mono]`,
 * the header `{"id":7,"langue":"fr","tache":"transcribe","traduire":false,"rate":16000,"format":"s16le"}`
 * (an empty language: found by the engine), with `"cible":"fr"` when the text is
 * to be translated into that language (absent: Whisper's own English translation),
 * `"prompt":"…"` (Whisper's « initial_prompt », [LangageOm.prompt]) and `"mots":"…"`
 * (its « hotwords », [LangageOm.motsCles]) when given.
 *
 * From it, one JSON object per line on its standard output: first
 * `{"pret":true,"modele":"large-v3","calcul":"cuda","type":"float16","charge_s":3.2}`
 * (or `{"erreur":"…","fatal":true}`), then one answer per frame:
 * `{"id":7,"langue":"pl","proba":0.98,"calcul_s":0.4,"segments":[{"debut":0.0,"fin":3.1,"texte":"…",
 * "avg_logprob":-0.3,"no_speech_prob":0.02,"compression":1.2}],"traduction":"…"}`, or `{"id":7,"erreur":"…"}`.
 * With a "cible": each segment's `"traduction"` too, `"langue_cible":"fr"` (the language the
 * translation is in, "" when none), `"traduction_s"`, and `"traduction_erreur"` (a pair missing…).
 *
 * Text only ([trameTraduction], the subtitles' lines): the header `{"id":8,"tache":"traduis","de":"en","cible":"fr","textes":["…"]}`
 * and no sound; the answer `{"id":8,"traductions":["…"],"langue_cible":"fr"}` (one per text, in order), or `{"id":8,"erreur":"…"}`.
 */
object ProtocolePhonie {

    const val RATE = 16_000

    /** The frame for one piece: [pcm] at 16 kHz, −1…1. */
    fun trame(id: Long, pcm: FloatArray, langue: String = "", traduire: Boolean = false, cible: String = "",
              prompt: String = "", mots: String = "", horodateMots: Boolean = false, sensibilite: Double = -1.0,
              nettoyer: Boolean = false, ameliore: Boolean = false, langues: List<String> = emptyList(),
              /** The light cleaning only (voice band, gentle denoising: « Traduction parlée »), when [nettoyer] is not asked. */
              nettoyerLeger: Boolean = false): ByteArray {
        val entete = JSONObject().put("id", id).put("langue", langue).put("tache", "transcribe")
            .put("traduire", traduire).put("rate", RATE).put("format", "s16le")
            .apply { if (cible.isNotBlank()) put("cible", cible) }
            .apply { if (prompt.isNotBlank()) put("prompt", prompt) }
            .apply { if (mots.isNotBlank()) put("mots", mots) }
            .apply { if (horodateMots) put("horodatage_mots", true) }
            .apply { if (sensibilite >= 0) put("sensibilite", sensibilite) }
            // The sound cleaned before Whisper, the improved decoding settings, the short list the language is found among (satme_phonie.py).
            .apply { if (nettoyer) put("nettoyer", true) else if (nettoyerLeger) put("nettoyer", "leger") }
            .apply { if (ameliore) put("ameliore", true) }
            .apply { if (langues.isNotEmpty()) put("langues", org.json.JSONArray(langues)) }.toString().toByteArray(Charsets.UTF_8)
        val o = ByteArrayOutputStream(entete.size + pcm.size * 2 + 8)
        val d = DataOutputStream(o)
        d.writeInt(entete.size); d.write(entete)
        d.writeInt(pcm.size * 2)
        val b = ByteArray(pcm.size * 2)
        for (i in pcm.indices) {
            val s = (pcm[i] * 32767f).toInt().coerceIn(-32768, 32767)
            b[2 * i] = s.toByte(); b[2 * i + 1] = (s shr 8).toByte()
        }
        d.write(b)
        return o.toByteArray()
    }

    /** Translate [textes] from [de] into [cible], each on its own (the subtitles' lines): a frame without sound. */
    fun trameTraduction(id: Long, textes: List<String>, de: String, cible: String): ByteArray {
        val entete = JSONObject().put("id", id).put("tache", "traduis").put("de", de).put("cible", cible)
            .put("textes", JSONArray(textes)).toString().toByteArray(Charsets.UTF_8)
        val o = ByteArrayOutputStream(entete.size + 8)
        val d = DataOutputStream(o)
        d.writeInt(entete.size); d.write(entete); d.writeInt(0)
        return o.toByteArray()
    }

    /** One line read back: its header, its PCM (for the fake engines of the tests). */
    fun litTrame(entree: java.io.DataInputStream): Pair<JSONObject, FloatArray>? {
        val h = runCatching { entree.readInt() }.getOrNull() ?: return null
        if (h !in 1..65_536) return null
        val e = ByteArray(h); entree.readFully(e)
        val p = entree.readInt()
        if (p < 0 || p > 64 * 1024 * 1024) return null
        val b = ByteArray(p); entree.readFully(b)
        val pcm = FloatArray(p / 2) { i -> ((b[2 * i].toInt() and 0xFF) or (b[2 * i + 1].toInt() shl 8)).toShort() / 32768f }
        return JSONObject(String(e, Charsets.UTF_8)) to pcm
    }

    /** A segment of an answer, as the engine heard it. */
    data class Morceau(val debutS: Double, val finS: Double, val texte: String,
                       val avgLogprob: Double, val noSpeechProb: Double, val compression: Double = 1.0,
                       /** This segment translated ("" when not asked, or with Whisper's whole-over translation). */
                       val traduction: String = "",
                       /** Each word with its own times (only when asked, [trame] « horodatage_mots »). */
                       val mots: List<Mot> = emptyList())

    /** A word, its text as Whisper writes it (a leading space when it begins a word), from [debutS] to [finS] in the piece. */
    data class Mot(val debutS: Double, val finS: Double, val texte: String, val proba: Double = 1.0)

    sealed class Message {
        data class Pret(val modele: String, val calcul: String, val type: String, val chargeS: Double, val repli: String) : Message()
        data class Reponse(val id: Long, val langue: String, val proba: Double, val calculS: Double,
                           val morceaux: List<Morceau>, val traduction: String,
                           /** The language [traduction] is in ("" when none). */
                           val langueCible: String = "",
                           /** Why the translation asked is missing (a language pair not installed…). */
                           val traductionErreur: String = "", val traductionS: Double = 0.0) : Message() {
            val texte: String get() = morceaux.joinToString(" ") { it.texte.trim() }.trim()
        }
        /** Texts translated ([trameTraduction]): one per text asked, in order, into [langueCible]. */
        data class Traductions(val id: Long, val textes: List<String>, val langueCible: String) : Message()
        data class Erreur(val id: Long?, val texte: String, val fatale: Boolean) : Message()
        data class Progres(val texte: String, val mo: Double) : Message()
        object Autre : Message()
    }

    /** One line from the engine; anything not understood is [Message.Autre]. */
    fun lit(ligne: String): Message {
        val j = runCatching { JSONObject(ligne.trim()) }.getOrNull() ?: return Message.Autre
        return when {
            j.has("erreur") -> Message.Erreur(if (j.has("id")) j.optLong("id") else null, j.optString("erreur"), j.optBoolean("fatal", false))
            j.optBoolean("pret", false) -> Message.Pret(j.optString("modele"), j.optString("calcul"), j.optString("type"),
                j.optDouble("charge_s", 0.0), j.optString("repli"))
            j.has("id") && j.has("traductions") -> {
                val a = j.optJSONArray("traductions") ?: JSONArray()
                Message.Traductions(j.optLong("id"), (0 until a.length()).map { a.optString(it) }, j.optString("langue_cible"))
            }
            j.has("id") && j.has("segments") -> {
                val s = j.optJSONArray("segments") ?: JSONArray()
                Message.Reponse(j.optLong("id"), j.optString("langue"), j.optDouble("proba", 0.0), j.optDouble("calcul_s", 0.0),
                    (0 until s.length()).mapNotNull { s.optJSONObject(it) }.map {
                        Morceau(it.optDouble("debut", 0.0), it.optDouble("fin", 0.0), it.optString("texte"),
                            it.optDouble("avg_logprob", 0.0), it.optDouble("no_speech_prob", 0.0), it.optDouble("compression", 1.0),
                            it.optString("traduction"),
                            it.optJSONArray("mots")?.let { a -> (0 until a.length()).mapNotNull { k -> a.optJSONArray(k) }
                                .map { w -> Mot(w.optDouble(0, 0.0), w.optDouble(1, 0.0), w.optString(2), w.optDouble(3, 1.0)) } } ?: emptyList())
                    }, j.optString("traduction"),
                    // An older helper translated into English only, without saying so.
                    if (j.has("langue_cible")) j.optString("langue_cible") else if (j.optString("traduction").isNotBlank()) "en" else "",
                    j.optString("traduction_erreur"), j.optDouble("traduction_s", 0.0))
            }
            j.has("progres") || j.has("mo") -> Message.Progres(j.optString("progres"), j.optDouble("mo", 0.0))
            else -> Message.Autre
        }
    }
}

/**
 * A piece of voice understood, as the page shows it and the day's file
 * keeps it (one JSON line each).
 */
data class BullePhonie(
    val id: Long,
    /** When the voice began (epoch ms). */
    val t: Long,
    val dureeS: Double,
    /** "carte" (the sound card) or "sdr" (the dongle). */
    val source: String,
    /** The sky frequency heard, when known (QO-100's downlink, the dongle, the rig by CAT). */
    val freqHz: Long?,
    val satellite: String,
    val langue: String,
    val probaLangue: Double,
    /** What was said, in ham radio's writing ([LangageOm.corrige]). */
    val texte: String,
    val traduction: String,
    /** 0…1, from the engine's mean log-probability. */
    val confiance: Double,
    val calculS: Double,
    val elements: List<AnalysePhonie.Element>,
    /** The language [traduction] is in ("" when none). */
    val langueCible: String = "",
    /** The text as the engine wrote it, when [texte] differs ("" otherwise). */
    val brut: String = "",
) {
    /** The callsigns found, each once, surest first. */
    val indicatifs: List<String> get() = AnalysePhonie.indicatifs(elements).map { it.valeur }

    fun json(): JSONObject = JSONObject().put("id", id).put("t", t).put("duree", Math.round(dureeS * 10) / 10.0)
        .put("src", source).put("freq", freqHz ?: JSONObject.NULL).put("sat", satellite).put("langue", langue)
        .put("proba", Math.round(probaLangue * 100) / 100.0).put("texte", texte).put("traduction", traduction)
        .put("conf", Math.round(confiance * 100) / 100.0).put("calcul", Math.round(calculS * 100) / 100.0)
        .put("elements", JSONArray(elements.map { it.json() })).put("langueCible", langueCible)
        .put("indicatifs", JSONArray(indicatifs)).apply { if (brut.isNotBlank() && brut != texte) put("brut", brut) }

    companion object {
        fun depuis(j: JSONObject): BullePhonie = BullePhonie(j.optLong("id"), j.optLong("t"), j.optDouble("duree", 0.0),
            j.optString("src"), if (j.isNull("freq") || !j.has("freq")) null else j.optLong("freq"), j.optString("sat"),
            j.optString("langue"), j.optDouble("proba", 0.0), j.optString("texte"), j.optString("traduction"),
            j.optDouble("conf", 0.0), j.optDouble("calcul", 0.0),
            (j.optJSONArray("elements") ?: JSONArray()).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { AnalysePhonie.Element.depuis(it) } },
            // Kept before the language was noted: English, the only one then.
            j.optString("langueCible").ifBlank { if (j.optString("traduction").isNotBlank()) "en" else "" }, j.optString("brut"))

        /** The engine's mean log-probability as 0…1 (exp, weighted by each segment's length). */
        fun confiance(m: List<ProtocolePhonie.Morceau>): Double {
            val total = m.sumOf { (it.finS - it.debutS).coerceAtLeast(0.1) }
            if (m.isEmpty() || total <= 0) return 0.0
            return m.sumOf { Math.exp(it.avgLogprob.coerceAtMost(0.0)) * (it.finS - it.debutS).coerceAtLeast(0.1) } / total
        }
    }
}

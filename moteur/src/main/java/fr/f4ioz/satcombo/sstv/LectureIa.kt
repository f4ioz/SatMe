/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * A back-up reading of the slide's number by a vision model run on this
 * station by Ollama (default qwen2.5vl:7b, on the processor): for a footer
 * the patterns do not read (a new series, a number without pattern yet).
 * Measured on the real series 35 pictures: 4 right of 4, 60–90 s each on the
 * processor — so asynchronous, one picture at a time ([LectureIaFile]), and
 * never trusted alone ([Validation]). Nothing leaves the machine: the URL is
 * the owner's own Ollama (localhost by default).
 */
class LectureIa(
    private val url: () -> String = { URL_DEFAUT },
    private val modele: () -> String = { MODELE_DEFAUT },
    /** Threads the model may use: a quarter of the processor by default, so the decoder never starves. */
    private val fils: () -> Int = { FILS_DEFAUT },
) {

    /** What the service says: reachable, the model installed. */
    data class Etat(val joignable: Boolean, val modelePresent: Boolean, val version: String = "", val modele: String = "")

    /** What was read: [diapo] 0 when the model said « inconnu ». */
    data class Reponse(val serie: Int, val diapo: Int, val sur: Int)

    private fun appel(chemin: String, corps: String?, delaiMs: Int): String? = runCatching {
        val c = URL(url().trimEnd('/') + chemin).openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = delaiMs
        if (corps != null) { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(corps.toByteArray()) } }
        if (c.responseCode !in 200..299) null else c.inputStream.use { String(it.readBytes()) }
    }.getOrNull()

    /** Is Ollama there, and the model? (never installs anything). */
    fun etat(): Etat {
        val m = modele()
        val tags = appel("/api/tags", null, 4000) ?: return Etat(false, false, "", m)
        val noms = runCatching { val a = JSONObject(tags).getJSONArray("models"); (0 until a.length()).map { a.getJSONObject(it).optString("name") } }.getOrDefault(emptyList())
        val present = noms.any { it == m || it == "$m:latest" || (!m.contains(':') && it.startsWith("$m:")) }
        val v = appel("/api/version", null, 3000)?.let { runCatching { JSONObject(it).optString("version") }.getOrNull() }.orEmpty()
        return Etat(true, present, v, m)
    }

    /** The picture [px] read; null when the service answers nothing usable or the model says « inconnu ». */
    fun lit(px: IntArray, w: Int, h: Int, delaiMs: Int = 600_000): Reponse? {
        val png = agrandi(px, w, h) ?: return null
        val corps = JSONObject().put("model", modele()).put("stream", false)
            .put("keep_alive", "30s")
            .put("options", JSONObject().put("num_gpu", 0).put("temperature", 0).put("num_thread", fils().coerceAtLeast(1)))
            .put("messages", org.json.JSONArray().put(JSONObject().put("role", "user").put("content", INVITE)
                .put("images", org.json.JSONArray().put(Base64.getEncoder().encodeToString(png))))).toString()
        val r = appel("/api/chat", corps, delaiMs) ?: return null
        val texte = runCatching { JSONObject(r).getJSONObject("message").getString("content") }.getOrNull() ?: return null
        return analyse(texte)
    }

    companion object {
        const val URL_DEFAUT = "http://localhost:11434"
        const val MODELE_DEFAUT = "qwen2.5vl:7b"
        val FILS_DEFAUT: Int get() = (Runtime.getRuntime().availableProcessors() / 4).coerceAtLeast(1)
        private const val INVITE = "This is a slow-scan TV picture from the ISS. In the lower right there is a series number " +
            "(large, orange) and under it a slide counter like n/12. Answer with strict JSON only: " +
            "{\"serie\":<int>,\"diapo\":<int>,\"sur\":<int>}, or the word inconnu if unreadable."

        /** The picture brought to ×4 (smoothed) as a PNG. */
        fun agrandi(px: IntArray, w: Int, h: Int): ByteArray? = runCatching {
            val b = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
            b.setRGB(0, 0, w, h, px, 0, w)
            val g = java.awt.image.BufferedImage(w * 4, h * 4, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val gr = g.createGraphics()
            gr.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            gr.drawImage(b, 0, 0, w * 4, h * 4, null); gr.dispose()
            ByteArrayOutputStream().also { ImageIO.write(g, "png", it) }.toByteArray()
        }.getOrNull()

        /** The model's text as a reading: strict JSON (a code fence round it is stripped), numbers only; null when « inconnu » or anything else. */
        fun analyse(texte: String): Reponse? {
            val i = texte.indexOf('{'); val j = texte.lastIndexOf('}')
            if (i < 0 || j <= i) return null
            val o = runCatching { JSONObject(texte.substring(i, j + 1)) }.getOrNull() ?: return null
            fun n(k: String) = o.opt(k).let { v -> when (v) { is Int -> v; is Number -> v.toInt(); is String -> v.trim().toIntOrNull(); else -> null } }
            val d = n("diapo") ?: return null
            val sur = n("sur") ?: 12
            if (d !in 1..99 || sur !in 1..99 || d > sur) return null
            return Reponse((n("serie") ?: 0).coerceIn(0, 999), d, sur)
        }
    }

    /**
     * What may be believed of the AI's readings. A reading counts only when
     * 1 ≤ n ≤ total, the series it says is not another one than the footers
     * read by the patterns, and it agrees with the timetable: another
     * picture — read by the patterns or by the AI — within a few hours is
     * the same loop (its slide, [periodeS] later per slide, within [toleranceS]
     * plus what the period's drift carries), and no more of them disagree.
     */
    object Validation {
        /** One picture's reading: when it began, the slide, of how many, the series (0 unknown), who read it (0 patterns, 1 learnt, 2 AI). */
        data class Lu(val nom: String, val debutMs: Long, val diapo: Int, val sur: Int = 12, val serie: Int = 0, val source: Int = 0)

        const val FENETRE_MS = 3 * 3_600_000L

        /** [a] and [b] on the same loop: the slide counts agree with the time between them. */
        fun concordent(a: Lu, b: Lu, periodeS: Double = HoraireDiapos.PERIODE_ANNONCEE_S, toleranceS: Double = HoraireDiapos.RUPTURE_S): Boolean {
            val dt = (b.debutMs - a.debutMs) / 1000.0
            val k = Math.round(dt / periodeS)
            if (abs(dt - k * periodeS) > toleranceS + abs(k) * 1.5) return false
            val nb = a.sur
            return (((b.diapo - a.diapo - k) % nb) + nb) % nb == 0L
        }

        /** The AI's readings of [ia] that may be believed, given the patterns' readings [sures]. */
        fun accepte(ia: List<Lu>, sures: List<Lu>, periodeS: Double = HoraireDiapos.PERIODE_ANNONCEE_S): List<Lu> {
            val seriesLues = sures.map { it.serie }.filter { it > 0 }.toSet()
            val bons = ia.filter { it.diapo in 1..it.sur && it.sur in 2..99 && (it.serie == 0 || seriesLues.isEmpty() || it.serie in seriesLues) }
            // The readings that agree with each other and with the patterns: the one most contradicted is dropped, again, until none is.
            val gardes = bons.toMutableList()
            while (true) {
                // Only the readings of the same series (« /12 », « /24 ») judge one another.
                fun voisins(c: Lu) = (sures + gardes).filter { it.nom != c.nom && it.sur == c.sur && abs(it.debutMs - c.debutMs) <= FENETRE_MS }
                val pire = gardes.maxWithOrNull(compareBy<Lu> { c -> voisins(c).count { !concordent(c, it, periodeS) } }
                    .thenBy { c -> -voisins(c).count { concordent(c, it, periodeS) } })
                if (pire == null || voisins(pire).none { !concordent(pire, it, periodeS) }) break
                gardes.remove(pire)
            }
            return gardes.filter { c -> (sures + gardes).any { it.nom != c.nom && it.sur == c.sur && abs(it.debutMs - c.debutMs) <= FENETRE_MS && concordent(c, it, periodeS) } }
        }
    }
}

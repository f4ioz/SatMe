/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * A picture made to be sent in SSTV (the SSTV cockpit's ② « Composition »): a background cropped to the mode's frame,
 * lines of text with an outline (callsign, report, square, UTC, free text), the « UR pic » thumbnail of a picture
 * received, a frame, a logo. Every position is a fraction of the picture (0–1), so one composition fits every mode;
 * the pixels are drawn on the PC side (RenduSstvPc), the one function the preview and the transmission share.
 *
 * Nothing here transmits: a composition is data. Pure, the same on any platform.
 */
object CompositionSstv {

    /** The background: [src] (see [srcValide]), zoomed by [zoom] (≥ 1) around ([cx], [cy]) in the source, or a plain [couleur]. */
    data class Fond(val src: String = "mire", val zoom: Double = 1.0, val cx: Double = 0.5, val cy: Double = 0.5, val couleur: Int = 0x14283C)

    /** A line of text: its top-left corner ([x], [y]), its height [h] (fraction of the picture's), its colour, an outline. */
    data class Texte(val t: String, val x: Double, val y: Double, val h: Double = 0.1, val couleur: Int = 0xFFFFFF, val contour: Boolean = true)

    /** A picture laid over (the received one's thumbnail, a logo): its top-left corner and its width [l] (fraction). */
    data class Incrust(val src: String, val x: Double, val y: Double, val l: Double, val bord: Boolean = true)

    data class Cadre(val couleur: Int = 0xFFD54A, val epaisseur: Int = 4)

    data class Composition(
        val mode: String = "Robot 36",
        val fond: Fond = Fond(),
        val textes: List<Texte> = emptyList(),
        val vignette: Incrust? = null,
        val logo: Incrust? = null,
        val cadre: Cadre? = null,
        /** The callsign sent in FSK after the picture (MMSSTV's FSK ID). */
        val fsk: Boolean = false,
        /** The correspondent, the report and their square: what {DX}, {RST}, {LOC} become. */
        val dx: String = "",
        val rst: String = "",
        val loc: String = "",
        /** The picture answered, when it is a reply (its PNG name). */
        val repondA: String = "",
    )

    /** What the placeholders become at drawing time. */
    data class Valeurs(val moi: String, val monLoc: String, val tMs: Long)

    const val TEXTES_MAX = 8
    const val TEXTE_MAX = 60

    /** The placeholders a text may hold. */
    val CHAMPS = listOf("{MOI}", "{DX}", "{RST}", "{LOC}", "{MONLOC}", "{UTC}", "{DATE}")

    private val SRC = Regex("^(mire|uni|planche:[A-Za-z0-9_.-]{1,80}|recue:[A-Za-z0-9_.+-]{1,160}\\.png|collee:[0-9a-f]{8,40}\\.(png|jpg)|fichier:/[^\\u0000\\n\\r]{1,400})$")

    /** A source the server knows how to read: the test card, a plain colour, a sheet, a picture received, one pasted, a file. */
    fun srcValide(s: String): Boolean = SRC.matches(s) && !s.contains("..")

    /** [t] with its placeholders filled. */
    fun remplace(t: String, c: Composition, v: Valeurs): String {
        val d = Date(v.tMs)
        fun f(p: String) = SimpleDateFormat(p, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(d)
        return t.replace("{MOI}", v.moi.trim().uppercase()).replace("{DX}", c.dx.trim().uppercase()).replace("{RST}", c.rst.trim())
            .replace("{LOC}", c.loc.trim().uppercase()).replace("{MONLOC}", v.monLoc.trim().uppercase())
            .replace("{UTC}", f("HH:mm") + " UTC").replace("{DATE}", f("dd/MM/yyyy"))
    }

    /**
     * The part of a [sw]×[sh] source shown in a [w]×[h] frame: the source covers the frame (cut, never stretched),
     * [zoom] times closer, centred on ([cx], [cy]) and kept inside the source. Returns x, y, width, height in the source.
     */
    fun recadrage(sw: Int, sh: Int, w: Int, h: Int, zoom: Double, cx: Double, cy: Double): IntArray {
        require(sw > 0 && sh > 0 && w > 0 && h > 0)
        val z = zoom.coerceIn(1.0, ZOOM_MAX)
        val k = maxOf(w.toDouble() / sw, h.toDouble() / sh) * z
        val rw = (w / k).coerceAtMost(sw.toDouble()); val rh = (h / k).coerceAtMost(sh.toDouble())
        val x = (cx.coerceIn(0.0, 1.0) * sw - rw / 2).coerceIn(0.0, sw - rw)
        val y = (cy.coerceIn(0.0, 1.0) * sh - rh / 2).coerceIn(0.0, sh - rh)
        return intArrayOf(x.roundToInt(), y.roundToInt(), rw.roundToInt().coerceIn(1, sw), rh.roundToInt().coerceIn(1, sh))
    }

    const val ZOOM_MAX = 8.0

    /** The report given for a picture of quality [note] (0–100, the gallery's): RSV, as SSTV operators give it. */
    fun rstDeNote(note: Int?): String = when {
        note == null -> "595"
        note >= 85 -> "595"
        note >= 70 -> "585"
        note >= 50 -> "575"
        note >= 30 -> "555"
        else -> "535"
    }

    /**
     * « ↩ Répondre » to [shot]: the template [modele] (« Réponse » by default) with the callsign read in the picture's
     * FSK id, the report from its [note], the picture as the « UR pic » thumbnail and the same mode.
     */
    fun reponse(shot: SstvMeta.SstvShot, note: Int?, modele: Composition = MODELES.getValue("Réponse"), loc: String = ""): Composition {
        val dx = shot.idFin.trim().uppercase()
        val vg = (modele.vignette ?: Incrust("", 0.62, 0.52, 0.34)).copy(src = "recue:" + shot.fileName)
        val mode = SstvMode.byName(shot.mode)?.name ?: modele.mode
        return modele.copy(mode = mode, dx = dx, rst = rstDeNote(note), loc = loc.trim().uppercase(), vignette = vg, repondA = shot.fileName,
            fsk = modele.fsk || dx.isNotEmpty())
    }

    /** The templates given at first: « CQ », « Réponse », « 73 » (the operator's own are kept beside, by name). */
    val MODELES: Map<String, Composition> = linkedMapOf(
        "CQ" to Composition(textes = listOf(
            Texte("CQ CQ", 0.06, 0.16, 0.18, 0xFFD54A),
            Texte("DE {MOI}", 0.06, 0.40, 0.14),
            Texte("{MONLOC}", 0.06, 0.60, 0.09, 0x9BE7FF),
            Texte("{UTC}", 0.06, 0.82, 0.08))),
        "Réponse" to Composition(textes = listOf(
            Texte("{DX} DE {MOI}", 0.04, 0.14, 0.11),
            Texte("UR {RST}", 0.04, 0.32, 0.12, 0xFFD54A),
            Texte("{MONLOC}", 0.04, 0.52, 0.08, 0x9BE7FF),
            Texte("{UTC}", 0.04, 0.84, 0.08)),
            vignette = Incrust("", 0.60, 0.50, 0.36), cadre = Cadre(0xFFD54A, 3)),
        "73" to Composition(textes = listOf(
            Texte("TNX QSO {DX}", 0.06, 0.18, 0.11),
            Texte("73", 0.06, 0.38, 0.26, 0xFFD54A),
            Texte("DE {MOI}", 0.06, 0.74, 0.10))),
    )

    // ------------------------------------------------------------ JSON

    private fun couleur(s: String?, defaut: Int): Int = s?.trim()?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16) ?: defaut
    private fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)
    private fun frac(o: JSONObject, k: String, d: Double, min: Double = 0.0, max: Double = 1.0) =
        o.optDouble(k, d).let { if (it.isNaN()) d else it }.coerceIn(min, max)

    private fun incrust(o: JSONObject?): Incrust? {
        o ?: return null
        val s = o.optString("src").trim()
        if (s.isNotEmpty() && !srcValide(s)) return null
        return Incrust(s, frac(o, "x", 0.6), frac(o, "y", 0.5), frac(o, "l", 0.35, 0.05, 1.0), o.optBoolean("bord", true))
    }

    /** A composition from the page (anything unknown or out of range dropped or clamped). */
    fun lis(o: JSONObject): Composition {
        val f = o.optJSONObject("fond") ?: JSONObject()
        val src = f.optString("src", "mire").trim().let { if (srcValide(it)) it else "mire" }
        val ts = o.optJSONArray("textes") ?: JSONArray()
        val textes = (0 until minOf(ts.length(), TEXTES_MAX)).mapNotNull { i -> ts.optJSONObject(i) }.mapNotNull { t ->
            val s = t.optString("t").replace(Regex("[\\u0000-\\u001F]"), " ").take(TEXTE_MAX)
            if (s.isBlank()) null else Texte(s, frac(t, "x", 0.05), frac(t, "y", 0.05), frac(t, "h", 0.1, 0.03, 0.5),
                couleur(t.optString("c"), 0xFFFFFF), t.optBoolean("contour", true))
        }
        val c = o.optJSONObject("cadre")
        return Composition(
            mode = SstvMode.byName(o.optString("mode"))?.name ?: "Robot 36",
            fond = Fond(src, frac(f, "zoom", 1.0, 1.0, ZOOM_MAX), frac(f, "cx", 0.5), frac(f, "cy", 0.5), couleur(f.optString("c"), 0x14283C)),
            textes = textes, vignette = incrust(o.optJSONObject("vignette")), logo = incrust(o.optJSONObject("logo")),
            cadre = c?.let { Cadre(couleur(it.optString("c"), 0xFFD54A), it.optInt("e", 4).coerceIn(1, 16)) },
            fsk = o.optBoolean("fsk", false),
            dx = o.optString("dx").uppercase().filter { it.isLetterOrDigit() || it == '/' }.take(FskId.MAX),
            rst = o.optString("rst").filter { it.isLetterOrDigit() || it == '+' || it == '-' }.take(8),
            loc = o.optString("loc").uppercase().filter { it.isLetterOrDigit() }.take(8),
            repondA = o.optString("repondA").takeIf { srcValide("recue:$it") }.orEmpty())
    }

    fun json(c: Composition): JSONObject {
        fun inc(i: Incrust?) = i?.let { JSONObject().put("src", it.src).put("x", it.x).put("y", it.y).put("l", it.l).put("bord", it.bord) } ?: JSONObject.NULL
        return JSONObject().put("mode", c.mode)
            .put("fond", JSONObject().put("src", c.fond.src).put("zoom", c.fond.zoom).put("cx", c.fond.cx).put("cy", c.fond.cy).put("c", hex(c.fond.couleur)))
            .put("textes", JSONArray(c.textes.map { JSONObject().put("t", it.t).put("x", it.x).put("y", it.y).put("h", it.h).put("c", hex(it.couleur)).put("contour", it.contour) }))
            .put("vignette", inc(c.vignette)).put("logo", inc(c.logo))
            .put("cadre", c.cadre?.let { JSONObject().put("c", hex(it.couleur)).put("e", it.epaisseur) } ?: JSONObject.NULL)
            .put("fsk", c.fsk).put("dx", c.dx).put("rst", c.rst).put("loc", c.loc).put("repondA", c.repondA)
    }
}

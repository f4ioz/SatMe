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

/**
 * The pictures read so far ([LecteurTexte], [ElementsImage]) and what they
 * teach each other: a callsign read well on some helps the next (a logo of
 * eight rows), and the same picture sent again and again — a beacon's, each
 * hour — is named by its best copies.
 */
class LecturesSstv {
    /** A picture: what it says, its [signature], the lines it was read from ([ElementsImage] made again when more is known). */
    class Fiche(val nom: String, val t: Long, val sat: String, val h: Int, val entiere: Boolean, val lignes: List<LecteurTexte.Ligne>, val signature: ByteArray, @Volatile var idFin: String,
                @Volatile var elements: ElementsImage.Elements) {
        /** The sender read on the mean of its copies ([ajouteMoyenne]), "" none; how many copies that mean was tried with. */
        @Volatile var moyenne = ""
        @Volatile var essais = 0
    }

    private val fiches = LinkedHashMap<String, Fiche>()

    /** Each callsign and on how many pictures it was sure. */
    private val connus = HashMap<String, Int>()

    @Synchronized fun fiche(nom: String): Fiche? = fiches[nom]
    @Synchronized fun toutes(): List<Fiche> = fiches.values.toList()
    @Synchronized fun retire(noms: Collection<String>) { noms.forEach { n -> fiches.remove(n)?.let { compte(it, -1) } } }

    private fun compte(f: Fiche, n: Int) {
        val e = f.elements
        if (e.parCopies || e.surete < ElementsImage.Surete.SUR) return
        connus.merge(ElementsImage.base(e.emetteur), n) { a, b -> (a + b).takeIf { it > 0 } }
    }

    /** A picture read, and those whose elements changed with it (itself first). */
    @Synchronized fun ajoute(nom: String, t: Long, sat: String, h: Int, entiere: Boolean, lignes: List<LecteurTexte.Ligne>, signature: ByteArray, idFin: String,
                             moi: String = "", carnet: (String) -> Boolean = { false }): List<Fiche> {
        fiches.remove(nom)?.let { compte(it, -1) }
        val f = Fiche(nom, t, sat, h, entiere, lignes, signature, idFin, ElementsImage.Elements())
        interprete(f, moi, carnet)
        fiches[nom] = f
        compte(f, 1)
        return (listOf(f) + vote(f)).distinct()
    }

    private fun interprete(f: Fiche, moi: String, carnet: (String) -> Boolean) {
        f.elements = ElementsImage.lis(f.lignes, f.h, f.idFin, moi, connus, f.entiere, carnet)
    }

    /** The other pictures that are the same as [f] (itself too). */
    @Synchronized fun copies(f: Fiche): List<Fiche> = fiches.values.filter { it === f || (it.sat == f.sat && kotlin.math.abs(it.t - f.t) < DUREE_MS && semblables(it.signature, f.signature)) }

    /** The copies of [f] name their sender together: the sure ones vote (two at least, most of them), or their mean said it. */
    private fun vote(f: Fiche): List<Fiche> {
        val copies = copies(f)
        val voix = copies.filter { !it.elements.parCopies && it.elements.surete >= ElementsImage.Surete.SUR }.groupingBy { ElementsImage.base(it.elements.emetteur) }.eachCount()
        val gagnant = voix.maxByOrNull { it.value }
        val elu = when {
            gagnant != null && gagnant.value >= 2 && 3 * gagnant.value >= 2 * voix.values.sum() -> gagnant.key
            voix.isEmpty() -> copies.map { it.moyenne }.filter { it.isNotEmpty() }.distinct().singleOrNull()
            else -> null
        } ?: return emptyList()
        return copies.filter { it.elements.surete < ElementsImage.Surete.SUR || (it.elements.parCopies && it.elements.emetteur != elu) }.onEach { c ->
            c.elements = c.elements.copy(emetteur = elu, surete = ElementsImage.Surete.SUR, parCopies = true,
                correspondants = c.elements.correspondants.filter { ElementsImage.base(it) != elu })
        }
    }

    /** The copies whose mean is worth reading for [f] (no sure sender yet, enough of them, more than at the last try); null else. */
    @Synchronized fun pourMoyenne(f: Fiche): List<Fiche>? {
        if (f.elements.surete >= ElementsImage.Surete.SUR) return null
        val c = copies(f).filter { it.entiere && it.h == f.h }
        return c.takeIf { f.entiere && it.size >= COPIES_MIN && it.size >= 1.5 * it.maxOf { x -> x.essais } }?.also { l -> l.forEach { it.essais = l.size } }
    }

    /** What the mean of the [copies] says: a sender already known by other pictures names them all; those changed. */
    @Synchronized fun ajouteMoyenne(copies: List<Fiche>, lignes: List<LecteurTexte.Ligne>, moi: String = ""): List<Fiche> {
        val f = copies.first()
        val e = ElementsImage.lis(lignes, f.h, "", moi, connus)
        if (e.emetteur.isEmpty() || e.correspondants.isNotEmpty() || (connus[ElementsImage.base(e.emetteur)] ?: 0) < 2) return emptyList()
        copies.forEach { it.moyenne = ElementsImage.base(e.emetteur) }
        return vote(f)
    }

    /** Every picture's elements made again with all that is known now; those changed. */
    @Synchronized fun refait(moi: String = "", carnet: (String) -> Boolean = { false }): List<Fiche> {
        val avant = fiches.values.associateWith { it.elements }
        for (f in fiches.values) {
            compte(f, -1)
            interprete(f, moi, carnet)
            compte(f, 1)
        }
        for (f in fiches.values) if (f.elements.surete < ElementsImage.Surete.SUR) vote(f)
        return fiches.values.filter { it.elements != avant[it] }
    }

    /** The callsign heard in FSK after a picture already read; those changed. */
    @Synchronized fun identifie(nom: String, idFin: String, moi: String = "", carnet: (String) -> Boolean = { false }): List<Fiche> {
        val f = fiches[nom] ?: return emptyList()
        if (f.idFin == idFin) return emptyList()
        compte(f, -1); f.idFin = idFin; interprete(f, moi, carnet); compte(f, 1)
        return (listOf(f) + vote(f)).distinct()
    }

    // ------------------------------------------------------------------ kept

    @Synchronized fun json(): String = JSONObject().put("v", VERSION).put("images", JSONArray(fiches.values.map { f ->
        val e = f.elements
        JSONObject().put("n", f.nom).put("t", f.t).put("sat", f.sat).put("h", f.h).put("sig", java.util.Base64.getEncoder().encodeToString(f.signature)).put("id", f.idFin)
            .put("e", e.emetteur).put("s", e.surete.code).put("c", JSONArray(e.correspondants)).put("l", JSONArray(e.locators)).put("r", e.report).put("x", e.texte).put("p", e.parCopies)
            .put("tout", f.entiere).put("m", f.moyenne).put("essais", f.essais)
            .put("g", JSONArray(f.lignes.map { JSONArray(listOf(it.texte, Math.round(it.score * 100), it.x0, it.y0, it.x1, it.y1, it.vue)) }))
    })).toString()

    /** What [json] kept; nothing when made by another version (the pictures are read again) or unreadable. */
    @Synchronized fun charge(texte: String) {
        val o = runCatching { JSONObject(texte) }.getOrNull() ?: return
        if (o.optInt("v") != VERSION) return
        val l = o.optJSONArray("images") ?: return
        for (i in 0 until l.length()) runCatching {
            val j = l.getJSONObject(i)
            fun liste(k: String) = j.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }
            val f = Fiche(j.getString("n"), j.getLong("t"), j.getString("sat"), j.getInt("h"), j.getBoolean("tout"),
                j.getJSONArray("g").let { a -> (0 until a.length()).map { a.getJSONArray(it) }.map { LecteurTexte.Ligne(it.getString(0), it.getInt(1) / 100f, it.getInt(2), it.getInt(3), it.getInt(4), it.getInt(5), it.getInt(6)) } },
                java.util.Base64.getDecoder().decode(j.getString("sig")), j.getString("id"),
                ElementsImage.Elements(j.getString("e"), ElementsImage.Surete.values().first { it.code == j.getString("s") }, liste("c"), liste("l"), j.getString("r"), j.getString("x"), j.getBoolean("p")))
            f.moyenne = j.getString("m"); f.essais = j.getInt("essais")
            fiches[f.nom] = f; compte(f, 1)
        }
    }

    companion object {
        /** Changes when the reading does: the pictures kept are then read again. */
        const val VERSION = 1
        private const val DUREE_MS = 45L * 86_400_000L
        private const val COL = 16
        private const val RANGS = 12
        private const val SEUIL = 11.0
        private const val COPIES_MIN = 5
        /** The pictures of one mean at most. */
        const val COPIES_MAX = 16

        /**
         * The mean of copies of one picture ([w]×[h] each), each moved by the
         * few pixels that lay it best on the first: the noise goes, the
         * smallest writing stays.
         */
        fun moyenne(images: List<IntArray>, w: Int, h: Int): IntArray {
            val s = Array(3) { IntArray(w * h) }; val n = IntArray(w * h); val ref = images.first()
            fun vert(p: Int) = p shr 8 and 255
            for (im in images) {
                var mieux = Long.MAX_VALUE; var dx = 0; var dy = 0
                if (im !== ref) for (b in -3..3) for (a in -5..5) {
                    var d = 0L
                    for (y in 8 until h - 8 step 3) for (x in 8 until w - 8 step 3) d += kotlin.math.abs(vert(ref[y * w + x]) - vert(im[(y + b) * w + x + a]))
                    // Moved only for a clear gain: noise alone would.
                    d += d * (kotlin.math.abs(a) + kotlin.math.abs(b)) / 100
                    if (d < mieux) { mieux = d; dx = a; dy = b }
                }
                for (y in 0 until h) for (x in 0 until w) {
                    val yy = y + dy; val xx = x + dx
                    if (yy !in 0 until h || xx !in 0 until w) continue
                    val p = im[yy * w + xx]; val k = y * w + x
                    s[0][k] += p shr 16 and 255; s[1][k] += p shr 8 and 255; s[2][k] += p and 255; n[k]++
                }
            }
            return IntArray(w * h) { k -> val m = maxOf(1, n[k]); (s[0][k] / m shl 16) or (s[1][k] / m shl 8) or (s[2][k] / m) }
        }

        /**
         * A picture seen from afar: 16×12 mean colours (4 bytes a cell: known
         * or not, red, green, blue), the rows never received left unknown —
         * [hMode] the mode's full height, [px] its [h] first rows.
         */
        fun signature(px: IntArray, w: Int, h: Int, hMode: Int): ByteArray {
            val r = ByteArray(COL * RANGS * 4)
            for (j in 0 until RANGS) {
                val y0 = j * hMode / RANGS; val y1 = (j + 1) * hMode / RANGS
                val lignes = (y0 until y1).filter { y -> y < h && !(0 until w).all { x -> px[y * w + x] and 0xFFFFFF == px[y * w] and 0xFFFFFF } }
                if (lignes.isEmpty() || lignes.size * 2 < y1 - y0) continue
                for (i in 0 until COL) {
                    var a = 0L; var b = 0L; var c = 0L; var n = 0
                    for (y in lignes) for (x in i * w / COL until (i + 1) * w / COL) { val p = px[y * w + x]; a += p shr 16 and 255; b += p shr 8 and 255; c += p and 255; n++ }
                    val k = (j * COL + i) * 4
                    r[k] = 1; r[k + 1] = (a / n).toByte(); r[k + 2] = (b / n).toByte(); r[k + 3] = (c / n).toByte()
                }
            }
            return r
        }

        /** The same picture, a little noisier or cut: half of it at least seen in both, close everywhere. */
        fun semblables(a: ByteArray, b: ByteArray): Boolean {
            if (a.size != b.size) return false
            var s = 0L; var n = 0; var cases = 0
            for (k in a.indices step 4) if (a[k] == 1.toByte() && b[k] == 1.toByte()) {
                cases++
                for (i in 1..3) { s += kotlin.math.abs((a[k + i].toInt() and 255) - (b[k + i].toInt() and 255)); n++ }
            }
            return cases * 2 >= COL * RANGS && s.toDouble() / n < SEUIL
        }
    }
}

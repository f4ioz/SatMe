/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * A sheet of received SSTV pictures: a background (imported — the template
 * of an ARISS series — or generic), boxes the pictures go into in the order
 * chosen, and texts (callsign, name @ locator, dates, title).
 *
 * Everything is placed in fractions of the background (0..1), so the same
 * template draws the same at any size: the preview and the export.
 */
object Planche {

    /** A place on the sheet, in fractions of its width and height. */
    data class Zone(val x: Float, val y: Float, val w: Float, val h: Float) {
        fun contient(px: Float, py: Float) = px in x..(x + w) && py in y..(y + h)
        fun bornee(): Zone {
            val ww = w.coerceIn(0.02f, 1f); val hh = h.coerceIn(0.02f, 1f)
            return Zone(x.coerceIn(0f, 1f - ww), y.coerceIn(0f, 1f - hh), ww, hh)
        }
    }

    enum class Champ { INDICATIF, NOM_LOCATOR, DATES, TITRE, LIBRE, NOM, LOCATOR }

    data class Texte(
        val champ: Champ,
        val zone: Zone,
        val couleur: Int = BLANC,
        /** Box behind the text; 0 = none. */
        val fond: Int = 0,
        /** The text itself, for [Champ.LIBRE]. */
        val libre: String = "",
        /** Its font ([PlanchePolices]): "" SatMe's own (sans-serif bold). */
        val police: String = "",
        /** Its effect: plain, outline, relief, neon, chrome, gold, gradient. */
        val style: PlancheStyle.Style = PlancheStyle.Style.SIMPLE,
        /** A second colour: the gradient's end, an outline's filling; 0 = chosen by the effect. */
        val couleur2: Int = 0,
        /** Slanted ([PlancheStyle.PENTE]). */
        val italique: Boolean = false,
        /** Room added between letters, in fractions of the size (0 … [PlancheStyle.ESPACEMENT_MAX]). */
        val espacement: Float = 0f,
        /** Glowing rules above and below it, in its colour (« SERIES » between its lines). */
        val filets: Boolean = false,
        /** The styled title it belongs to ([PlancheTitres]): its texts replaced together; "" none. */
        val groupe: String = ""
    )

    data class Modele(
        val id: String,
        val nom: String,
        /** Imported background, file name in the sheets folder; "" = generic. */
        val fond: String = "",
        /** Width / height of a generic background. */
        val ratio: Float = 1.414f,
        val cases: List<Zone> = emptyList(),
        val textes: List<Texte> = emptyList(),
        /** A line under each picture: mode, time received, callsign. */
        val legende: Boolean = false,
        /** "n/N" on each box. */
        val numeros: Boolean = false,
        val titre: String = "",
        /** Picture in each box: box index → PNG name in the gallery. */
        val images: Map<Int, String> = emptyMap(),
        /**
         * The template's own boxes while the sheet is fitted to the pictures
         * chosen ([ajuste]): one box per picture. Empty = the template's layout.
         */
        val origine: List<Zone> = emptyList(),
        /** The texts where the template had them, when fitting moved them aside. */
        val textesOrigine: List<Texte> = emptyList(),
        /**
         * The background of a generic sheet ([PlancheDecor]): "" the SatMe
         * starry sky, a built-in one's id, or a picture's file name in the
         * sheets folder — always fitted to the sheet (cover), never stretched.
         */
        val decor: String = "",
        /** Patches laid over the sheet, at most [ECUSSONS_MAX], the last on top. */
        val ecussons: List<Ecusson> = emptyList(),
        /**
         * The event the sheet is about ([EvenementSstv]): its pictures are
         * offered first, its report made. Null: none found yet.
         */
        val evenement: EvenementSstv.Evenement? = null,
        /** [evenement] chosen by hand (else chosen again from the pictures as they change). */
        val evenementMain: Boolean = false,
        /**
         * The slide each picture was put in for (« 2/12 », « ≈5/12 » when
         * estimated from the timetable), by picture name: the box's number
         * shown follows the picture when boxes are swapped.
         */
        val diapos: Map<String, String> = emptyMap(),
        /** « Fill by slide » leaves a box empty for a slide not received (else the next one moves up). */
        val vides: Boolean = false,
        /** Each box shows the best marked of its slide's versions — as received, corrected, fused ([CorrectionsGalerie.pourPlanche]). */
        val corrigees: Boolean = false,
        /** Say « corrigée » / « fusion » on the sheet itself (legend or corner); off: a clean sheet, the information kept apart. */
        val marqueTraitees: Boolean = false,
        /**
         * What a box shows of its slide, chosen by hand: box index → its
         * [ChoixCase] (a version, the copy kept). A box not there: Auto —
         * as every box of an older sheet.
         */
        val versions: Map<Int, ChoixCase> = emptyMap(),
        /**
         * What « Textes » typed for the callsign, the locator and the dates,
         * kept with the sheet (its preview, the sheet sent in SSTV, the
         * report). "": SatMe's own — the settings', the pictures'.
         */
        val indicatif: String = "",
        val locator: String = "",
        val dates: String = "",
        /** The frame round each picture ([PlancheStyle.Cadre]); none: the thin white line of old. */
        val cadre: PlancheStyle.Cadre = PlancheStyle.Cadre.AUCUN,
        /** The glow's colour of a neon frame. */
        val cadreCouleur: Int = CYAN,
        /**
         * « Note minimale »: the fills ([remplit], [remplitParDiapo], [avecNombre])
         * leave out the pictures marked below it ([retenue]); 0 = none, as
         * every older sheet. A picture put in by hand stays.
         */
        val noteMin: Int = 0
    ) {
        /** Fitted to the pictures chosen, not the template's boxes. */
        val ajustee: Boolean get() = origine.isNotEmpty()
    }

    /**
     * The version of its slide a box shows: [AUTO] the best marked when the
     * sheet takes processed versions ([Modele.corrigees]; else as received),
     * [RECUE] the picture as received, [CORRIGEE] its corrected version,
     * [FUSION] its slide's copies fused ([CorrectionsGalerie]).
     */
    enum class Version(val code: String) { AUTO("auto"), RECUE("recue"), CORRIGEE("corrigee"), FUSION("fusion");
        companion object { fun de(c: String) = values().firstOrNull { it.code == c } } }

    /**
     * A box's choice by hand: its [version], and [copieMain] when its picture
     * (which received copy) was chosen by hand — kept by « Fill by slide »
     * while it is still a copy of that box's slide ([remplitParDiapo]).
     */
    data class ChoixCase(val version: Version = Version.AUTO, val copieMain: Boolean = false) {
        /** Nothing chosen: what the box would show anyway. */
        val auto: Boolean get() = version == Version.AUTO && !copieMain
    }

    /** The version box [i] shows ([Version.AUTO] when none was chosen). */
    fun version(m: Modele, i: Int): Version = m.versions[i]?.version ?: Version.AUTO

    /** Box [i] set to show [v] (its copy chosen by hand kept). */
    fun avecVersion(m: Modele, i: Int, v: Version): Modele {
        if (i !in m.cases.indices) return m
        val c = (m.versions[i] ?: ChoixCase()).copy(version = v)
        return m.copy(versions = if (c.auto) m.versions - i else m.versions + (i to c))
    }

    /**
     * Box [i] showing the received copy [fichier], chosen by hand (its version
     * kept); [memeDiapo]: another copy of the box's slide, the number it went
     * in for goes with it.
     */
    fun avecCopie(m: Modele, i: Int, fichier: String, memeDiapo: Boolean = true): Modele {
        if (i !in m.cases.indices) return m
        val im = m.images.filterValues { it != fichier } + (i to fichier)
        val d = m.images[i]?.takeIf { memeDiapo }?.let { m.diapos[it] }?.let { m.diapos + (fichier to it) } ?: m.diapos
        return m.copy(images = im, diapos = d, versions = m.versions + (i to (m.versions[i] ?: ChoixCase()).copy(copieMain = true)))
    }

    /**
     * The choices made by hand on [avant]'s boxes carried to [apres]: each
     * goes with its picture's slide ([diapo]: the slide's key — its number,
     * its group —, null unknown: the picture itself) to the box that holds
     * it now; a copy chosen by hand stays so only on its own picture. A box
     * with no picture keeps its choice where it is (a template's box set to
     * « Fusion » before its slide is received). The others: Auto.
     */
    fun reporteChoix(avant: Modele, apres: Modele, diapo: (String) -> String? = { null }): Modele {
        if (avant.versions.isEmpty()) return if (apres.versions.isEmpty()) apres else apres.copy(versions = emptyMap())
        fun cle(f: String) = diapo(f) ?: "f:$f"
        val ou = HashMap<String, Int>()
        apres.images.toSortedMap().forEach { (j, f) -> ou.putIfAbsent(cle(f), j) }
        val out = HashMap<Int, ChoixCase>()
        avant.versions.toSortedMap().forEach { (i, c) ->
            val f = avant.images[i] ?: return@forEach
            val j = ou[cle(f)] ?: return@forEach
            if (j !in out) out[j] = c.copy(copieMain = c.copieMain && apres.images[j] == f)
        }
        avant.versions.forEach { (i, c) ->
            if (avant.images[i] == null && i in apres.cases.indices && apres.images[i] == null && i !in out) out[i] = c
        }
        return apres.copy(versions = out.filterValues { !it.auto })
    }

    /**
     * A patch (a mission badge…): a picture of the sheets folder over the
     * sheet. [zone] keeps the picture's shape; [sansContour]: its plain
     * surround made transparent ([PlancheDecor.detoure]).
     */
    data class Ecusson(val fichier: String, val zone: Zone, val sansContour: Boolean = false)

    const val ECUSSONS_MAX = 6

    /** Boxes on one sheet at most: what the station keeps of a sheet saved (« + Case » stops there). */
    const val CASES_MAX = 60

    /** A text typed in « Textes » (callsign, locator, dates), at most. */
    const val SAISIE_MAX = 80

    const val BLANC = 0xFFFFFFFF.toInt()
    const val NOIR = 0xFF000000.toInt()
    const val MARINE = 0xFF0B2D5B.toInt()
    const val JAUNE = 0xFFFFC21A.toInt()
    const val CYAN = 0xFF00E5FF.toInt()
    const val ROUGE = 0xFFE5484D.toInt()
    const val VOILE_BLANC = 0xE6F2F4F8.toInt()
    const val VOILE_NOIR = 0x99000000.toInt()

    val COULEURS = listOf(BLANC, NOIR, MARINE, JAUNE, CYAN, ROUGE)
    val FONDS = listOf(0, VOILE_BLANC, VOILE_NOIR)

    // ------------------------------------------------------------ layouts

    /** [n] boxes in a grid over [zone], 4:3 boxes as SSTV pictures are. */
    fun grille(n: Int, zone: Zone = Zone(0.33f, 0.03f, 0.65f, 0.94f), ratioPlanche: Float = 1.414f): List<Zone> {
        if (n <= 0) return emptyList()
        // The column count that makes the boxes closest to 4:3.
        var meilleur = 1; var ecart = Float.MAX_VALUE
        for (c in 1..n) {
            val r = (n + c - 1) / c
            val wc = zone.w * ratioPlanche / c; val hc = zone.h / r
            val e = abs(wc / hc - 4f / 3f)
            if (e < ecart) { ecart = e; meilleur = c }
        }
        val c = meilleur; val r = (n + c - 1) / c
        val marge = 0.08f
        val cw = zone.w / c; val ch = zone.h / r
        // Boxes at 4:3 inside their cell.
        var bw = cw * (1 - marge); var bh = bw * ratioPlanche * 3f / 4f
        if (bh > ch * (1 - marge)) { bh = ch * (1 - marge); bw = bh * 4f / 3f / ratioPlanche }
        return (0 until n).map { i ->
            val col = i % c; val lig = i / c
            Zone(zone.x + col * cw + (cw - bw) / 2, zone.y + lig * ch + (ch - bh) / 2, bw, bh)
        }
    }

    /**
     * Columns and box width (in sheet heights) of the grid where [n] boxes of
     * [aspect] are largest within [zone], [ecart] of a box between them.
     */
    private fun meilleure(n: Int, zone: Zone, ratioPlanche: Float, aspect: Float, ecart: Float): Pair<Int, Float> {
        val zw = zone.w * ratioPlanche; val zh = zone.h
        var c = 1; var b = 0f
        for (cc in 1..n) {
            val rr = (n + cc - 1) / cc
            val bb = minOf(zw / (cc + ecart * (cc - 1)), zh / (rr / aspect + ecart * (rr - 1)))
            if (bb > b * 1.0001f) { b = bb; c = cc }
        }
        return c to b
    }

    /**
     * [n] boxes as large as [zone] allows, [aspect] (width / height) kept:
     * the column count that makes them largest, the block centred, the last
     * row centred too — no empty box.
     */
    fun grilleOptimale(n: Int, zone: Zone, ratioPlanche: Float = 1.414f, aspect: Float = 4f / 3f, ecart: Float = 0.06f): List<Zone> {
        if (n <= 0 || zone.w <= 0f || zone.h <= 0f) return emptyList()
        val (c, b) = meilleure(n, zone, ratioPlanche, aspect, ecart)
        val r = (n + c - 1) / c
        val zw = zone.w * ratioPlanche
        val bh = b / aspect; val e = b * ecart
        val y0 = zone.y + (zone.h - (r * bh + (r - 1) * e)) / 2
        return (0 until n).map { i ->
            val lig = i / c; val col = i % c
            val k = if (lig == r - 1) n - lig * c else c
            val x = zone.x * ratioPlanche + (zw - (k * b + (k - 1) * e)) / 2 + col * (b + e)
            Zone(x / ratioPlanche, y0 + lig * (bh + e), b / ratioPlanche, bh)
        }
    }

    /**
     * The template laid out again with [n] boxes (1..[CASES_MAX]), as large as the template's own
     * area allows (a 12-box sheet made 24, say): the pictures of the boxes that remain are kept.
     */
    fun regrille(m: Modele, n: Int): Modele {
        val d = duModele(m)
        val k = n.coerceIn(1, CASES_MAX)
        val zone = englobe(d.cases) ?: Zone(0.33f, 0.03f, 0.65f, 0.94f)
        return d.copy(cases = grilleOptimale(k, zone, d.ratio, aspectCase(d.legende)),
            images = d.images.filterKeys { it < k }, versions = d.versions.filterKeys { it < k })
    }

    /** Width / height of a box: a 4:3 picture, and the line under it when there is one. */
    fun aspectCase(legende: Boolean): Float = if (legende) 4f / 3f * (1 - BANDE) else 4f / 3f

    /** The share of a box the line under the picture takes. */
    const val BANDE = 0.09f

    /** The rectangle round [zones]; null when there are none. */
    fun englobe(zones: List<Zone>): Zone? {
        if (zones.isEmpty()) return null
        val x0 = zones.minOf { it.x }; val y0 = zones.minOf { it.y }
        return Zone(x0, y0, zones.maxOf { it.x + it.w } - x0, zones.maxOf { it.y + it.h } - y0)
    }

    /**
     * The full-width rows and full-height columns of [zone] that none of [occupees] reaches,
     * [mg] kept from them — the room between texts spread all over, which no single side of
     * their whole extent leaves.
     */
    private fun bandesLibres(zone: Zone, occupees: List<Zone>, mg: Float): List<Zone> {
        fun trous(debut: Float, fin: Float, pris: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
            val l = ArrayList<Pair<Float, Float>>(); var a = debut
            for ((p, q) in pris.sortedBy { it.first }) { if (p - mg > a) l += a to p - mg; a = maxOf(a, q + mg) }
            if (fin > a) l += a to fin
            return l
        }
        val lignes = trous(zone.y, zone.y + zone.h, occupees.map { it.y to it.y + it.h }).map { (a, b) -> Zone(zone.x, a, zone.w, b - a) }
        val colonnes = trous(zone.x, zone.x + zone.w, occupees.map { it.x to it.x + it.w }).map { (a, b) -> Zone(a, zone.y, b - a, zone.h) }
        return (lignes + colonnes).filter { it.w > 0.05f && it.h > 0.05f }
    }

    private fun touche(a: Zone, b: Zone) =a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h

    /** Twelve boxes round the edge of a 4×4 grid, the middle left for the title. */
    fun tour(ratioPlanche: Float = 1.414f): List<Zone> {
        val tout = grille(16, Zone(0.01f, 0.02f, 0.98f, 0.96f), ratioPlanche)
        // Reading order round the edge: top row, right side, bottom row backwards, left side upwards.
        val ordre = listOf(0, 1, 2, 3, 7, 11, 15, 14, 13, 12, 8, 4)
        return ordre.map { tout[it] }
    }

    fun genereGrille(id: String, nom: String, n: Int = 12): Modele = Modele(
        id = id, nom = nom, cases = grille(n), numeros = true, legende = true,
        textes = listOf(
            Texte(Champ.TITRE, Zone(0.02f, 0.05f, 0.29f, 0.16f), JAUNE),
            Texte(Champ.DATES, Zone(0.02f, 0.22f, 0.29f, 0.06f), BLANC),
            Texte(Champ.INDICATIF, Zone(0.04f, 0.55f, 0.20f, 0.09f), MARINE, VOILE_BLANC),
            Texte(Champ.NOM_LOCATOR, Zone(0.04f, 0.68f, 0.25f, 0.09f), MARINE, VOILE_BLANC)))

    /** [n] boxes (24 for a long series) in the right part, the title, dates and callsign kept in the left column. */
    fun genereGrilleN(id: String, nom: String, n: Int): Modele = genereGrille(id, nom, n)
        .let { it.copy(cases = grilleOptimale(n, Zone(0.33f, 0.03f, 0.65f, 0.94f), it.ratio, aspectCase(true), 0.02f)) }

    /**
     * « Ribbon »: the title, dates and callsign on one line across the top, then [n] boxes (24: six by four)
     * as large as the rest of the sheet allows.
     */
    fun genereRuban(id: String, nom: String, n: Int = 24): Modele = Modele(
        id = id, nom = nom, legende = true, numeros = true,
        cases = grilleOptimale(n, Zone(0.015f, 0.16f, 0.97f, 0.82f), 1.414f, aspectCase(true), 0.02f),
        textes = listOf(
            Texte(Champ.TITRE, Zone(0.02f, 0.02f, 0.44f, 0.12f), JAUNE),
            Texte(Champ.DATES, Zone(0.48f, 0.02f, 0.20f, 0.05f), BLANC),
            Texte(Champ.INDICATIF, Zone(0.70f, 0.02f, 0.14f, 0.05f), MARINE, VOILE_BLANC),
            Texte(Champ.NOM_LOCATOR, Zone(0.70f, 0.085f, 0.28f, 0.05f), MARINE, VOILE_BLANC)))

    fun genereTour(id: String, nom: String): Modele = Modele(
        id = id, nom = nom, cases = tour(), legende = true,
        textes = listOf(
            Texte(Champ.TITRE, Zone(0.28f, 0.30f, 0.44f, 0.13f), BLANC),
            Texte(Champ.DATES, Zone(0.30f, 0.45f, 0.40f, 0.06f), JAUNE),
            Texte(Champ.INDICATIF, Zone(0.34f, 0.55f, 0.28f, 0.08f), CYAN),
            Texte(Champ.NOM_LOCATOR, Zone(0.32f, 0.64f, 0.36f, 0.08f), BLANC)))

    /**
     * An imported template: its own boxes when found, and the callsign then
     * the name @ locator in its own frames when found (written on their
     * colour, over "Your Callsign"); else where an ARISS template has them.
     */
    fun genereImporte(id: String, nom: String, fond: String, ratio: Float, cases: List<Zone>,
                      cadres: List<Pair<Zone, Int>> = emptyList()): Modele {
        val ind = cadres.getOrNull(0)
        val nl = cadres.getOrNull(1)
        return Modele(
            id = id, nom = nom, fond = fond, ratio = ratio,
            cases = cases.ifEmpty { grille(12, ratioPlanche = ratio) },
            textes = listOf(
                Texte(Champ.INDICATIF, ind?.first ?: Zone(0.08f, 0.66f, 0.20f, 0.06f), MARINE, ind?.second ?: 0),
                Texte(Champ.NOM_LOCATOR, nl?.first ?: Zone(0.08f, 0.775f, 0.20f, 0.06f), MARINE, nl?.second ?: 0)))
    }


    // ------------------------------------------------------ labelled fields, layers

    /**
     * A labelled field (« Callsign / Name / Locator / Date » over a framed value): two
     * texts, the label small above and the value on a box below, both free to move and
     * resize on their own. [zone] holds the pair; the label takes its upper third.
     */
    fun encart(champ: Champ, etiquette: String, zone: Zone, couleur: Int = BLANC, fond: Int = VOILE_NOIR,
               police: String = "", style: PlancheStyle.Style = PlancheStyle.Style.SIMPLE): List<Texte> {
        val hl = zone.h * 0.34f
        return listOf(
            Texte(Champ.LIBRE, Zone(zone.x, zone.y, zone.w, hl), couleur, 0, etiquette.take(SAISIE_MAX), police),
            Texte(champ, Zone(zone.x, zone.y + hl + zone.h * 0.04f, zone.w, zone.h - hl - zone.h * 0.04f), couleur, fond, "", police, style))
    }

    /** [m] with a labelled field added (at most [TEXTES_MAX] texts); unchanged when full. */
    fun ajouteEncart(m: Modele, champ: Champ, etiquette: String, zone: Zone = Zone(0.35f, 0.40f, 0.30f, 0.14f)): Modele {
        if (m.textes.size + 2 > TEXTES_MAX) return m
        return m.copy(textes = m.textes + encart(champ, etiquette, zone.bornee()))
    }

    /** Texts on one sheet at most. */
    const val TEXTES_MAX = 20

    /** [l] with the item at [i] moved [delta] places along (toward the end = in front); same list when it cannot move. */
    fun <T> decale(l: List<T>, i: Int, delta: Int): List<T> {
        val j = (i + delta).coerceIn(0, l.size - 1)
        if (i !in l.indices || j == i) return l
        return l.toMutableList().also { val x = it.removeAt(i); it.add(j, x) }
    }

    /** The text [i] moved [delta] layers (+1 in front); the texts' template places follow it. */
    fun decaleTexte(m: Modele, i: Int, delta: Int): Modele {
        val l = decale(m.textes, i, delta)
        if (l === m.textes) return m
        val o = if (m.textesOrigine.size == m.textes.size) decale(m.textesOrigine, i, delta) else m.textesOrigine
        return m.copy(textes = l, textesOrigine = o)
    }

    /** The patch [i] moved [delta] layers (+1 in front). */
    fun decaleEcusson(m: Modele, i: Int, delta: Int): Modele = decale(m.ecussons, i, delta).let { if (it === m.ecussons) m else m.copy(ecussons = it) }

    /**
     * « Banner » sheets, drawn after a poster's layout without copying any: a side column
     * (title block, dates), a title banner, a grid of [n] boxes and a band of four labelled
     * fields (callsign, name, locator, date) under it. [variante] 0: deep nebula, gold
     * and steel type; 1: orbit, neon type in rounded frames. [etiq]: the four labels.
     */
    fun genereBandeau(id: String, nom: String, etiq: List<String>, variante: Int = 0, n: Int = 12): Modele {
        val r = 16f / 9f
        val v = variante == 1
        val c1 = if (v) CYAN else JAUNE
        val fT = if (v) "michroma" else "exo2"
        val fE = if (v) "orbitron" else "audiowide"
        val stT = if (v) PlancheStyle.Style.NEON else PlancheStyle.Style.OR
        fun e(i: Int) = etiq.getOrElse(i) { "" }
        val bas = 0.86f
        val enc = listOf(Champ.INDICATIF to Zone(0.25f, bas, 0.17f, 0.12f), Champ.NOM to Zone(0.44f, bas, 0.19f, 0.12f),
            Champ.LOCATOR to Zone(0.65f, bas, 0.14f, 0.12f), Champ.DATES to Zone(0.81f, bas, 0.17f, 0.12f))
            .withIndex().flatMap { (i, p) -> encart(p.first, e(i), p.second, BLANC, VOILE_NOIR, fE) }
        return Modele(
            id = id, nom = nom, ratio = r, legende = true, numeros = true,
            decor = if (v) "orbite" else "nebuleuse",
            cadre = if (v) PlancheStyle.Cadre.ARRONDI else PlancheStyle.Cadre.FIN, cadreCouleur = c1,
            cases = grilleOptimale(n, Zone(0.23f, 0.215f, 0.755f, 0.615f), r, aspectCase(true), if (n > 12) 0.03f else 0.05f),
            textes = listOf(
                Texte(Champ.TITRE, Zone(0.24f, 0.03f, 0.74f, 0.15f), c1, 0, "", fT, stT, italique = true, espacement = 0.04f, filets = v),
                Texte(Champ.DATES, Zone(0.015f, 0.20f, 0.195f, 0.06f), BLANC, 0, "", fE),
                Texte(Champ.LIBRE, Zone(0.015f, 0.30f, 0.195f, 0.05f), c1, 0, "SSTV", fE, PlancheStyle.Style.SIMPLE, espacement = 0.1f)) + enc)
    }

    // ------------------------------------------------------- the mark kept

    /** The steps of « Note minimale » (0..100). */
    const val NOTE_MIN_PAS = 5

    /**
     * A picture the fills may take under [seuil]: no threshold, a picture
     * not marked yet (-1: not measured, so nothing says it is poor), or
     * marked at least [seuil].
     */
    fun retenue(note: Int, seuil: Int): Boolean = seuil <= 0 || note < 0 || note >= seuil

    /**
     * The mark a picture shows on the sheet: its own ([note]), or better the
     * best of its slide's processed versions when an Auto box takes them
     * ([noteAuto] of its group, -1 none: [CorrectionsGalerie.pourPlanche]).
     */
    fun noteVue(note: Int, noteAuto: Int): Int = maxOf(note, noteAuto)

    /** [images] less those [m]'s threshold leaves out, their marks in [signatures] ([noteAuto] by group id). */
    private fun auDessus(m: Modele, images: List<SstvMeta.SstvShot>, signatures: Map<String, Signature>,
                         noteAuto: (String) -> Int): List<SstvMeta.SstvShot> =
        if (m.noteMin <= 0) images else images.filter { s ->
            val sig = signatures[s.fileName]
            retenue(noteVue(sig?.note ?: -1, sig?.groupe?.takeIf { it.isNotEmpty() }?.let(noteAuto) ?: -1), m.noteMin)
        }

    // ------------------------------------------------------- fitting

    /** The pictures on the sheet, in the order of their boxes. */
    fun choisies(m: Modele): List<String> = m.images.toSortedMap().values.distinct()

    /** The texts at their template places, what was changed on them since kept. */
    private fun textesDuModele(m: Modele): List<Texte> =
        if (m.textesOrigine.isNotEmpty() && m.textesOrigine.size == m.textes.size)
            m.textes.mapIndexed { i, t -> t.copy(zone = m.textesOrigine[i].zone) }
        else m.textes

    /**
     * The sheet holding exactly [fichiers], in that order: one box each, in
     * the grid that makes them largest where the template's pictures go —
     * around its texts; on a generic background the texts may move to a side
     * when the pictures gain much by it. The template's boxes are kept
     * ([Modele.origine]) to go back to ([duModele]). None = the template's layout.
     */
    fun ajuste(m: Modele, fichiers: List<String>): Modele = ajusteA(m, fichiers.distinct())

    /**
     * [ajuste] with boxes left empty: [ordre] one box each, null an empty
     * one (a slide not received, « Fill by slide » keeping its place).
     */
    fun ajusteA(m: Modele, ordre: List<String?>): Modele {
        val vus = HashSet<String>()
        val l = ordre.map { f -> f?.takeIf { vus.add(it) } }.dropLastWhile { it == null }
        if (l.all { it == null }) return duModele(m).let { d -> d.copy(images = emptyMap(), versions = d.versions.mapValues { it.value.copy(copieMain = false) }.filterValues { !it.auto }) }
        val origine = m.origine.ifEmpty { m.cases }
        val textes = textesDuModele(m)
        val r = m.ratio; val a = aspectCase(m.legende); val n = l.size; val ecart = 0.06f
        val generique = m.fond.isBlank()
        // Where the pictures go: the whole sheet on a generic background, else where the template has its boxes.
        val zone = (if (generique) null else englobe(origine)) ?: Zone(0.02f, 0.02f, 0.96f, 0.96f)
        // Candidates: the place, the texts there, the gain a move must bring to be chosen.
        val essais = ArrayList<Triple<Zone, List<Texte>, Float>>()
        val genants = textes.filter { touche(it.zone, zone) }
        if (genants.isEmpty()) essais += Triple(zone, textes, 1f) else {
            val u = englobe(genants.map { it.zone })!!; val mg = 0.015f
            val gauche = u.x - mg - zone.x; val droite = zone.x + zone.w - (u.x + u.w + mg)
            val haut = u.y - mg - zone.y; val bas = zone.y + zone.h - (u.y + u.h + mg)
            listOf(Zone(zone.x, zone.y, gauche, zone.h), Zone(u.x + u.w + mg, zone.y, droite, zone.h),
                Zone(zone.x, zone.y, zone.w, haut), Zone(zone.x, u.y + u.h + mg, zone.w, bas))
                .filter { it.w > 0.05f && it.h > 0.05f }.forEach { essais += Triple(it, textes, 1f) }
            // Texts above and below (a poster's title and its footer): the bands left free between them.
            bandesLibres(zone, genants.map { it.zone }, mg).forEach { essais += Triple(it, textes, 1f) }
        }
        val bloc = englobe(textes.map { it.zone })
        if (generique && bloc != null) {
            // The texts together, as placed, moved to one side (made smaller if need be).
            val mg = 0.02f
            fun place(s: Float, x: Float, y: Float) = textes.map { t ->
                t.copy(zone = Zone(x + (t.zone.x - bloc.x) * s, y + (t.zone.y - bloc.y) * s, t.zone.w * s, t.zone.h * s))
            }
            val sv = minOf(1f, 0.32f / bloc.w, 0.96f / bloc.h); val bw = bloc.w * sv; val yv = 0.5f - bloc.h * sv / 2
            val sh = minOf(1f, 0.30f / bloc.h, 0.96f / bloc.w); val bh = bloc.h * sh; val xh = 0.5f - bloc.w * sh / 2
            // Never so small the texts no longer read; worth it only for much larger pictures.
            if (sv >= 0.6f) {
                essais += Triple(Zone(2 * mg + bw, mg, 1 - 3 * mg - bw, 1 - 2 * mg), place(sv, mg, yv), 1.25f)
                essais += Triple(Zone(mg, mg, 1 - 3 * mg - bw, 1 - 2 * mg), place(sv, 1 - mg - bw, yv), 1.25f)
            }
            if (sh >= 0.6f) {
                essais += Triple(Zone(mg, 2 * mg + bh, 1 - 2 * mg, 1 - 3 * mg - bh), place(sh, xh, mg), 1.25f)
                essais += Triple(Zone(mg, mg, 1 - 2 * mg, 1 - 3 * mg - bh), place(sh, xh, 1 - mg - bh), 1.25f)
            }
        }
        if (essais.isEmpty()) essais += Triple(zone, textes, 1f)
        val (z, tx, _) = essais.maxByOrNull { (z, _, gain) -> meilleure(n, z, r, a, ecart).second / gain }!!
        val bouges = tx !== textes
        return reporteChoix(m, m.copy(cases = grilleOptimale(n, z, r, a, ecart), images = l.withIndex().filter { it.value != null }.associate { it.index to it.value!! },
            origine = origine, textes = tx, textesOrigine = if (bouges) textes else emptyList()))
    }

    /** Fitted again to the same pictures (after the line under them was switched, say). */
    fun reajuste(m: Modele): Modele = if (m.ajustee) ajusteA(m, m.cases.indices.map { m.images[it] }) else m

    /** Back to the template's boxes and texts, the pictures chosen in its first boxes. */
    fun duModele(m: Modele): Modele {
        if (!m.ajustee) return m
        return reporteChoix(m, m.copy(cases = m.origine, origine = emptyList(), textes = textesDuModele(m), textesOrigine = emptyList(),
            images = choisies(m).take(m.origine.size).withIndex().associate { it.index to it.value }))
    }

    /** As many pictures as the template has boxes, at most. */
    fun nombreMax(m: Modele): Int = m.origine.ifEmpty { m.cases }.size

    /**
     * A picture put on a fitted sheet, or taken off it if it is there; the
     * sheet fitted again. Unchanged when it is full ([nombreMax]).
     */
    fun bascule(m: Modele, fichier: String): Modele {
        val l = choisies(m)
        return when {
            fichier in l -> ajuste(m, l - fichier)
            l.size >= nombreMax(m) -> m
            else -> ajuste(m, l + fichier)
        }
    }

    /** The pictures of boxes [i] and [j] swapped. */
    fun echange(m: Modele, i: Int, j: Int): Modele {
        if (i !in m.cases.indices || j !in m.cases.indices) return m
        val im = m.images.toMutableMap()
        val a = im.remove(i); val b = im.remove(j)
        if (a != null) im[j] = a
        if (b != null) im[i] = b
        // The choices made on them go with them.
        val v = m.versions.toMutableMap()
        val ca = v.remove(i); val cb = v.remove(j)
        if (ca != null) v[j] = ca
        if (cb != null) v[i] = cb
        return m.copy(images = im, versions = v)
    }

    /**
     * The sheet fitted to [n] pictures: those already on it kept in their
     * order, the others taken from [images] as [remplitParReception] would,
     * a copy of one already there never. 0 = the template's own layout.
     */
    fun avecNombre(m: Modele, n: Int, images: List<SstvMeta.SstvShot>, signatures: Map<String, Signature> = emptyMap(),
                   noteAuto: (String) -> Int = { -1 }): Modele {
        if (n <= 0) return duModele(m)
        val deja = choisies(m).take(n)
        if (deja.size >= n) return ajuste(m, deja)
        // Those already on it stay (put there, by hand or not); the others taken at or above the threshold.
        val plus = distinctes(auDessus(m, images, signatures, noteAuto).filter { it.fileName !in deja }, signatures, deja.mapNotNull { signatures[it] })
            .take(n - deja.size).sortedBy { it.timeMs }.map { it.fileName }
        return ajuste(m, deja + plus)
    }

    /**
     * "Fill": the template's boxes, or as many pictures as the fitted sheet
     * holds, the best of [images] — none marked below [Modele.noteMin]
     * ([noteAuto]: the best mark of a group's processed versions, by its id,
     * when the sheet takes them).
     */
    fun remplit(m: Modele, images: List<SstvMeta.SstvShot>, signatures: Map<String, Signature> = emptyMap(),
                noteAuto: (String) -> Int = { -1 }): Modele {
        val n = if (m.ajustee) avecNombre(m.copy(images = emptyMap()), m.cases.size, images, signatures, noteAuto)
            else m.copy(images = remplitParReception(m.cases.size, auDessus(m, images, signatures, noteAuto), signatures))
        // The versions chosen by hand follow their slide (the group the gallery sorted it in).
        return reporteChoix(m, n) { f -> signatures[f]?.groupe?.takeIf { it.isNotEmpty() } }
    }

    // ------------------------------------------------------- same picture

    /**
     * What a picture looks like, small: to tell two copies of one slide of
     * a series (received on two passes, decoded twice) from two slides.
     * [gris]: 16×12 grey; [bruit]: the share of it the
     * decoder's green noise covers. With the gallery sorted
     * ([ClassementSstv]): [groupe], the slide's group (copies are those of
     * one group), and [note], its mark (0–100, -1 not marked).
     */
    class Signature(val gris: IntArray, val bruit: Float, val groupe: String = "", val note: Int = -1) {
        fun avec(groupe: String, note: Int) = Signature(gris, bruit, groupe, note)
    }

    /** The [Signature] of a picture, from its pixels (any size, a small copy is enough). */
    fun signature(px: IntArray, w: Int, h: Int): Signature {
        fun gris(gw: Int, gh: Int): IntArray {
            val s = LongArray(gw * gh); val n = IntArray(gw * gh)
            for (y in 0 until h) {
                val gy = y * gh / h
                for (x in 0 until w) { val k = gy * gw + x * gw / w; s[k] += lum(px[y * w + x]).toLong(); n[k]++ }
            }
            return IntArray(gw * gh) { if (n[it] > 0) (s[it] / n[it]).toInt() else 0 }
        }
        val g = gris(16, 12)
        // Noise of a weak pass: the green speckle and streaks of the decoder, rare in a slide itself.
        var vert = 0
        for (c in px) {
            val r = (c shr 16) and 0xFF; val v = (c shr 8) and 0xFF; val b = c and 0xFF
            if (v > r + 50 && v > b + 50) vert++
        }
        return Signature(g, vert / px.size.coerceAtLeast(1).toFloat())
    }

    /**
     * Two copies of one picture? Rows compared, the median row judged: the
     * noise of a pass spoils a few rows, another slide most of them.
     */
    fun memeImage(a: Signature, b: Signature): Boolean {
        if (a.groupe.isNotEmpty() && b.groupe.isNotEmpty()) return a.groupe == b.groupe
        val lignes = FloatArray(12) { y -> (0 until 16).sumOf { x -> abs(a.gris[y * 16 + x] - b.gris[y * 16 + x]) } / 16f }
        lignes.sort()
        return (lignes[5] + lignes[6]) / 2 < SEUIL_MEME
    }

    private const val SEUIL_MEME = 16f

    /** Above this share of noise a picture is kept for last. */
    private const val SALE = 0.06f

    /**
     * One copy of each picture, the best first: complete before partial,
     * clean before spoilt by noise, then the earliest; of copies, the best
     * marked (else the cleanest). [deja]: pictures already chosen, whose
     * copies are left out.
     */
    private fun distinctes(images: List<SstvMeta.SstvShot>, signatures: Map<String, Signature>,
                           deja: List<Signature> = emptyList()): List<SstvMeta.SstvShot> {
        val gardees = ArrayList<SstvMeta.SstvShot>(); val vues = ArrayList(deja)
        fun note(s: SstvMeta.SstvShot) = signatures[s.fileName]?.note ?: -1
        for (s in images.sortedWith(compareBy<SstvMeta.SstvShot>({ !it.complete }, { -note(it) }, { signatures[it.fileName]?.bruit ?: 0f }, { it.timeMs }))) {
            val sig = signatures[s.fileName]
            if (sig != null && vues.any { memeImage(it, sig) }) continue
            gardees += s; if (sig != null) vues += sig
        }
        fun sale(s: SstvMeta.SstvShot): Boolean = signatures[s.fileName]?.let { if (it.note >= 0) it.note < NOTE_SALE else it.bruit > SALE } ?: false
        return gardees.sortedWith(compareBy({ !it.complete }, { sale(it) }, { it.timeMs }))
    }

    /** Below this mark a picture is kept for last. */
    private const val NOTE_SALE = 60

    // ------------------------------------------------------------ texts

    private val jour = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val minute = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    /** "2025-05-05 – 2025-05-12", or a single day, from the pictures placed. */
    fun dates(temps: List<Long>): String {
        val t = temps.filter { it > 0L }.sorted()
        if (t.isEmpty()) return ""
        val a = jour.format(Date(t.first())); val b = jour.format(Date(t.last()))
        return if (a == b) a else "$a – $b"
    }

    /**
     * The day in the downloaded sheet's file name, from what the dates say
     * (« 2026-10-23 » → « 20261023 », « 23/10/2026 » typed → « 23102026 »):
     * letters and digits only, never a « / » that would make a folder; "planche" when none.
     */
    fun jourFichier(dates: String): String = dates.take(10).filter { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' }.ifBlank { "planche" }

    /** The locator most pictures were received at. */
    fun locatorDominant(locators: List<String>): String =
        locators.filter { it.isNotBlank() }.groupingBy { it.uppercase().take(6) }.eachCount()
            .maxByOrNull { it.value }?.key ?: ""

    /**
     * Whether a sheet writes « IA » on a picture through the learnt denoiser (legend, corner label, processing
     * text). On by default — honesty first; the owner may switch it off (SSTV › Réglages, [OptionsSstv.mentionIaPlanches]).
     * Only the drawing of sheets reads it: the gallery badge and the recorded metadata ([SstvMeta.SstvShot.retoucheIa]) never change.
     */
    @Volatile var mentionIa: Boolean = true

    /** The name prefixes of the pictures made by the local image engine ([IA_DECOR], [IA_ECUSSON]): the sheet that uses one says so. */
    const val IA_DECOR = "decor_ia_"
    const val IA_ECUSSON = "ecusson_ia_"

    /** Whether the sheet's background or one of its patches is a picture made by the AI ([mentionIa] decides whether it is written). */
    fun illustrationIa(m: Modele): Boolean = m.decor.startsWith(IA_DECOR) || m.ecussons.any { it.fichier.startsWith(IA_ECUSSON) }

    /**
     * The line under a picture: "PD 120 | 2025/05/31 20:00 UTC | F4IOZ", and « corrigée » for a processed
     * version ([SstvMeta.SstvShot.traitement]); « IA » for a picture through a learnt denoiser.
     */
    fun legende(s: SstvMeta.SstvShot, indicatif: String, avecTraitement: Boolean = false, mentionIa: Boolean = Planche.mentionIa): String =
        listOf(s.mode, if (s.timeMs > 0) minute.format(Date(s.timeMs)) + " UTC" else "",
            indicatif.ifBlank { s.callsign }, if (avecTraitement) s.traitement else if (s.retoucheIa && mentionIa) fr.f4ioz.satcombo.i18n.t("sstv_planche_ia") else "")
            .filter { it.isNotBlank() }.joinToString(" | ")

    /**
     * Boxes filled in order of reception with the pictures given, one per box,
     * the partial ones last (a series is sent again and again: a complete copy
     * of a slide is worth more). With [signatures], one copy of each slide:
     * the cleanest — a box left empty rather than a slide twice.
     */
    fun remplitParReception(nbCases: Int, images: List<SstvMeta.SstvShot>,
                            signatures: Map<String, Signature> = emptyMap()): Map<Int, String> {
        val tri = distinctes(images, signatures).take(nbCases).sortedBy { it.timeMs }
        return tri.mapIndexed { i, s -> i to s.fileName }.toMap()
    }

    /**
     * Where a series stands: the boxes filled, and the numbers (1-based) of
     * those still empty — during an ARISS week, what is left to receive.
     */
    fun suivi(m: Modele, existe: (String) -> Boolean = { true }): Pair<Int, List<Int>> {
        val pleines = m.cases.indices.filter { i -> m.images[i]?.let(existe) == true }
        return pleines.size to m.cases.indices.filter { it !in pleines }.map { it + 1 }
    }

    // ------------------------------------------------------- by slide

    /** A picture chosen for a slide: its group's best, the number it was put in for and where it comes from. */
    data class PourDiapo(val fichier: String, val diapo: Int, val total: Int, val origine: ClassementSstv.Origine, val note: Int)

    /**
     * What « Fill by slide » did: the sheet, the slides missing, the pictures
     * with no number, those left out (no box), the boxes whose choice by hand
     * (a version, a copy) was kept, the slides received but none of their
     * pictures at [Modele.noteMin] ([ecartees], among [manquantes]).
     */
    data class ParDiapo(val modele: Modele, val manquantes: List<Int>, val sansNumero: Int, val horsCases: Int, val gardes: Int = 0,
                        val ecartees: List<Int> = emptyList())

    /**
     * [groupes] with only their pictures at or above [seuil] ([retenue]; a
     * group's mark as Auto shows it, [noteAuto] by its id); a group with none
     * left is gone — its slide missing, as one not received.
     */
    fun groupesAuDessus(groupes: List<ClassementSstv.Groupe>, seuil: Int, noteAuto: (String) -> Int = { -1 }): List<ClassementSstv.Groupe> =
        if (seuil <= 0) groupes else groupes.mapNotNull { g ->
            val a = noteAuto(g.id)
            val l = g.images.filter { retenue(noteVue(g.notes[it.fileName] ?: -1, a), seuil) }
            when { l.isEmpty() -> null; l.size == g.images.size -> g; else -> g.copy(images = l, notes = g.notes.filterKeys { k -> l.any { it.fileName == k } }) }
        }

    /**
     * The best picture of each slide in slide order (1/12, 2/12…): of the
     * groups said to be slide n, the surest (by hand, read, estimated), its
     * best marked picture; with [vides] a slide not received keeps its place
     * (null), else the next one moves up. Then the groups with no number,
     * the earliest first. [total]: the series' slides (12).
     */
    fun ordreParDiapo(groupes: List<ClassementSstv.Groupe>, total: Int, vides: Boolean): List<PourDiapo?> {
        val numerotes = groupes.filter { it.diapo > 0 && it.origine != ClassementSstv.Origine.AUCUNE && it.images.isNotEmpty() }
        val parDiapo = numerotes.groupBy { it.diapo }
        val dernier = maxOf(total, parDiapo.keys.maxOrNull() ?: 0)
        val out = ArrayList<PourDiapo?>()
        for (n in 1..dernier) {
            val l = parDiapo[n]
            if (l == null) { if (vides && n <= total) out += null; continue }
            val o = l.minOf { it.origine.ordinal }
            val (g, s) = l.filter { it.origine.ordinal == o }.flatMap { g -> g.images.map { g to it } }
                .maxWith(compareBy<Pair<ClassementSstv.Groupe, SstvMeta.SstvShot>> { (g, s) -> g.notes[s.fileName] ?: -1 }.thenBy { (_, s) -> -s.timeMs })
            out += PourDiapo(s.fileName, n, g.total.takeIf { it > 0 } ?: total, g.origine, g.notes[s.fileName] ?: -1)
        }
        groupes.filter { it !in numerotes && it.images.isNotEmpty() }.sortedBy { g -> g.images.minOf { it.timeMs } }.forEach { g ->
            out += PourDiapo(g.meilleure.fileName, 0, total, ClassementSstv.Origine.AUCUNE, g.notes[g.meilleure.fileName] ?: -1)
        }
        return out
    }

    /** The number shown for a slide: « 2/12 », « ≈2/12 » when estimated from the timetable; "" none. */
    fun numeroDiapo(diapo: Int, total: Int, origine: ClassementSstv.Origine): String = when {
        diapo <= 0 || origine == ClassementSstv.Origine.AUCUNE -> ""
        origine == ClassementSstv.Origine.ESTIME -> "≈$diapo/$total"
        else -> "$diapo/$total"
    }

    /**
     * « Fill by slide », strictly by place: slide n in box n (slide 1 in
     * box 1 … slide 12 in box 12), the best marked copy of that slide; a
     * slide not received leaves its box **empty** (nothing moves up). Only
     * numbered groups go in — by hand or read first, an estimated number
     * only for a slide no surer group has ([ordreParDiapo]); groups with no
     * number are left out. A template with fewer boxes than slides takes
     * slides 1..k; a fitted sheet is fitted to them. Each picture keeps the
     * slide it went in for.
     *
     * **What was chosen by hand is kept** ([Modele.versions]), unless
     * [reinitialise] (« Tout réinitialiser »): a box's version goes with its
     * slide — to slide n's box, n's own when it was already there —, a copy
     * chosen by hand stays in its box while it is still a copy of that slide
     * (else the best marked comes in, the version kept); a box that had no
     * picture keeps its version; a slide no longer on the sheet takes its
     * choice with it. So filling again never undoes a choice silently.
     */
    fun remplitParDiapo(m: Modele, groupes: List<ClassementSstv.Groupe>, total: Int = 12, reinitialise: Boolean = false,
                        noteAuto: (String) -> Int = { -1 }): ParDiapo {
        fun parDiapo(l: List<ClassementSstv.Groupe>) = ordreParDiapo(l, total, vides = true).filterNotNull().filter { it.diapo in 1..total }.associateBy { it.diapo }
        // « Note minimale »: within each slide the best at or above it; a slide with none left is missing.
        val tous = parDiapo(groupes)
        val parN = if (m.noteMin <= 0) tous else parDiapo(groupesAuDessus(groupes, m.noteMin, noteAuto))
        val place = if (m.ajustee) nombreMax(m) else m.cases.size
        val k = minOf(place, total)
        // The slide each picture is now (its group's number), else the one it went in for.
        val numeroDe = HashMap<String, Int>()
        groupes.filter { it.diapo > 0 && it.origine != ClassementSstv.Origine.AUCUNE }.forEach { g -> g.images.forEach { numeroDe.putIfAbsent(it.fileName, g.diapo) } }
        fun numero(f: String): Int = numeroDe[f] ?: numeroEtiquette(m.diapos[f].orEmpty())
        val choix = if (reinitialise) emptyMap() else m.versions.filterValues { !it.auto }
        // A copy chosen by hand, still of its slide: it stays rather than the best marked.
        val main = choix.filter { it.value.copieMain }.mapNotNull { (i, _) -> m.images[i]?.let { f -> numeroDe[f]?.takeIf { it in 1..k }?.let { it to f } } }.toMap()
        // A copy chosen by hand stays even below the threshold: the hand's choice wins.
        val pris = (1..k).map { n -> (parN[n] ?: tous[n]?.takeIf { n in main })?.let { d -> main[n]?.let { d.copy(fichier = it) } ?: d } }
        val etiquettes = pris.filterNotNull().associate { it.fichier to numeroDiapo(it.diapo, it.total, it.origine) }
        val base = m.copy(diapos = etiquettes, vides = true, versions = emptyMap())
        val n = if (m.ajustee) ajusteA(base, pris.map { it?.fichier })
            else base.copy(images = pris.withIndex().filter { it.value != null }.associate { it.index to it.value!!.fichier })
        // Slide n's box is box n - 1 now: each choice goes to its slide's box, an empty box's stays.
        val versions = HashMap<Int, ChoixCase>()
        choix.toSortedMap().forEach { (i, c) ->
            val f = m.images[i] ?: return@forEach
            val j = numero(f).takeIf { it in 1..k }?.minus(1) ?: return@forEach
            if (j in n.cases.indices && j !in versions) versions[j] = c.copy(copieMain = c.copieMain && n.images[j] == f)
        }
        choix.forEach { (i, c) -> if (m.images[i] == null && i in n.cases.indices && i !in versions) versions[i] = c.copy(copieMain = false) }
        val gardees = versions.filterValues { !it.auto }
        val sansNumero = groupes.count { it.images.isNotEmpty() && (it.diapo <= 0 || it.origine == ClassementSstv.Origine.AUCUNE) }
        val manquantes = (1..total).filter { it !in parN && pris.getOrNull(it - 1) == null }
        return ParDiapo(n.copy(versions = gardees), manquantes, sansNumero, parN.keys.count { it > k }, gardees.size,
            manquantes.filter { it in tous })
    }

    /** The slide number of a box's label (« 2/12 », « ≈5/12 »), 0 none. */
    fun numeroEtiquette(e: String): Int = e.trimStart('≈').substringBefore('/').trim().toIntOrNull() ?: 0

    /** The number on box [i]: the slide its picture went in for, else its place (« 3/12 »). */
    fun etiquette(m: Modele, i: Int): String = m.images[i]?.let { m.diapos[it] }?.takeIf { it.isNotBlank() } ?: "${i + 1}/${m.cases.size}"

    // ------------------------------------------------------- finding boxes

    /**
     * The boxes of an imported template: plain dark (or plain light) areas,
     * nearly rectangular, of a picture's size — the "NO IMAGE" boxes of an
     * ARISS template. In reading order: by rows, then left to right.
     */
    fun detecteCases(px: IntArray, w: Int, h: Int): List<Zone> {
        val trouvees = (composantes(px, w, h, sombre = true, 0.6f, 2.4f) +
            composantes(px, w, h, sombre = false, 0.6f, 2.4f)).map { it.first }
        val boites = trouvees.distinctBy { (it.x * 50).toInt() to (it.y * 50).toInt() }
        if (boites.isEmpty()) return emptyList()
        // Rows: tops closer than half a box height.
        val hMed = boites.map { it.h }.sorted()[boites.size / 2]
        val rangees = ArrayList<MutableList<Zone>>()
        for (b in boites.sortedBy { it.y }) {
            val r = rangees.lastOrNull()
            if (r != null && abs(r.first().y - b.y) < hMed / 2) r += b else rangees += mutableListOf(b)
        }
        return rangees.flatMap { r -> r.sortedBy { it.x } }
    }

    private fun lum(c: Int) = (((c shr 16) and 0xFF) * 77 + ((c shr 8) and 0xFF) * 150 + (c and 0xFF) * 29) shr 8

    /**
     * The light, long frames of a template where the callsign and the name
     * go ("Your Callsign", "Your Name @ Grid"), top to bottom, with their
     * colour: the text is written on that colour, over the example.
     */
    fun detecteCadresTexte(px: IntArray, w: Int, h: Int): List<Pair<Zone, Int>> =
        // Big lettering covers half of them: judged on their edge, light all round.
        composantes(px, w, h, sombre = false, 2.4f, 9f, 0.002f, 0.08f, 0.2f, bord = 0.8f).sortedBy { it.first.y }

    private fun composantes(px: IntArray, w: Int, h: Int, sombre: Boolean, aspectMin: Float, aspectMax: Float,
                            partMin: Float = 0.004f, partMax: Float = 0.25f, rempli: Float = 0.80f,
                            bord: Float = 0f): List<Pair<Zone, Int>> {
        val masque = BooleanArray(w * h) { val l = lum(px[it]); if (sombre) l < 40 else l > 230 }
        val vu = BooleanArray(w * h)
        val file = IntArray(w * h)
        val out = ArrayList<Pair<Zone, Int>>()
        for (depart in 0 until w * h) {
            if (!masque[depart] || vu[depart]) continue
            var tete = 0; var queue = 0
            file[queue++] = depart; vu[depart] = true
            var x0 = w; var y0 = h; var x1 = 0; var y1 = 0; var n = 0
            var sr = 0L; var sg = 0L; var sb = 0L
            while (tete < queue) {
                val p = file[tete++]; n++
                val c = px[p]; sr += (c shr 16) and 0xFF; sg += (c shr 8) and 0xFF; sb += c and 0xFF
                val x = p % w; val y = p / w
                if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
                if (x > 0 && masque[p - 1] && !vu[p - 1]) { vu[p - 1] = true; file[queue++] = p - 1 }
                if (x < w - 1 && masque[p + 1] && !vu[p + 1]) { vu[p + 1] = true; file[queue++] = p + 1 }
                if (y > 0 && masque[p - w] && !vu[p - w]) { vu[p - w] = true; file[queue++] = p - w }
                if (y < h - 1 && masque[p + w] && !vu[p + w]) { vu[p + w] = true; file[queue++] = p + w }
            }
            val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
            val aire = bw.toFloat() * bh
            val part = aire / (w.toFloat() * h)
            val aspect = bw.toFloat() / bh
            // A box: a picture's size, rectangular (text inside leaves holes), not a strip.
            // The edge, one pixel inside the bounds: how much of it is in the area.
            fun bordRempli(): Float {
                if (bw < 6 || bh < 6) return 0f
                var dedans = 0; var tour = 0
                for (x in x0 + 1 until x1) { tour += 2; if (masque[(y0 + 1) * w + x]) dedans++; if (masque[(y1 - 1) * w + x]) dedans++ }
                for (y in y0 + 1 until y1) { tour += 2; if (masque[y * w + x0 + 1]) dedans++; if (masque[y * w + x1 - 1]) dedans++ }
                return dedans.toFloat() / tour
            }
            if (part in partMin..partMax && n / aire > rempli && aspect in aspectMin..aspectMax &&
                (bord <= 0f || bordRempli() >= bord))
                out += Zone(x0.toFloat() / w, y0.toFloat() / h, bw.toFloat() / w, bh.toFloat() / h) to
                    ((0xFF shl 24) or ((sr / n).toInt() shl 16) or ((sg / n).toInt() shl 8) or (sb / n).toInt())
        }
        return out
    }

    // ------------------------------------------------------------ patches

    /**
     * A patch [fichier] of [largeur]×[hauteur] pixels put on the sheet, a
     * sixth of its width, near the middle (each new one a little lower);
     * unchanged when it has [ECUSSONS_MAX] already.
     */
    fun ajouteEcusson(m: Modele, fichier: String, largeur: Int, hauteur: Int, ratioPlanche: Float = m.ratio): Modele {
        if (m.ecussons.size >= ECUSSONS_MAX || largeur <= 0 || hauteur <= 0) return m
        val w = 0.16f; val h = w * ratioPlanche * hauteur / largeur
        val k = m.ecussons.size * 0.05f
        val z = Zone(0.5f - w / 2 + k, 0.5f - h / 2 + k, w, h)
        return m.copy(ecussons = m.ecussons + Ecusson(fichier, ecussonBorne(z)))
    }

    /** [z] scaled by [facteur] round its centre, its shape kept, within the sheet. */
    fun echelle(z: Zone, facteur: Float): Zone {
        val f = facteur.coerceIn(0.03f / z.w.coerceAtLeast(0.001f), 1f / maxOf(z.w, z.h, 0.001f))
        val w = z.w * f; val h = z.h * f
        return ecussonBorne(Zone(z.x + (z.w - w) / 2, z.y + (z.h - h) / 2, w, h))
    }

    /** A patch's place within the sheet, its shape kept (no larger than the sheet). */
    fun ecussonBorne(z: Zone): Zone {
        val f = minOf(1f, 1f / maxOf(z.w, z.h, 0.001f))
        val w = (z.w * f).coerceAtLeast(0.005f); val h = (z.h * f).coerceAtLeast(0.005f)
        return Zone(z.x.coerceIn(0f, 1f - w), z.y.coerceIn(0f, 1f - h), w, h)
    }

    /**
     * A sheet received from a page, its background and patches checked:
     * a built-in background or a file there is ([existe]), patches that are
     * files there, [ECUSSONS_MAX] at most, within the sheet.
     */
    fun decorVerifie(m: Modele, existe: (String) -> Boolean): Modele = m.copy(
        decor = m.decor.takeIf { PlancheDecor.integre(it) != null || (PlancheDecor.nomFichier(it) && existe(it)) } ?: "",
        ecussons = m.ecussons.filter { PlancheDecor.nomFichier(it.fichier) && existe(it.fichier) }
            .take(ECUSSONS_MAX).map { it.copy(zone = ecussonBorne(it.zone)) })

    // ------------------------------------------------------------ storage

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", " ")
    private fun unesc(s: String): String {
        val b = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { b.append(if (s[i + 1] == 'n') '\n' else s[i + 1]); i += 2 } else { b.append(c); i++ }
        }
        return b.toString()
    }
    private fun z(z: Zone) = "${z.x};${z.y};${z.w};${z.h}"
    private fun zone(p: List<String>, i: Int) = Zone(p[i].toFloat(), p[i + 1].toFloat(), p[i + 2].toFloat(), p[i + 3].toFloat())

    fun ecrit(m: Modele): String = buildString {
        append("planche=1\n")
        append("nom=").append(esc(m.nom)).append('\n')
        append("fond=").append(esc(m.fond)).append('\n')
        append("ratio=").append(m.ratio).append('\n')
        append("legende=").append(if (m.legende) 1 else 0).append('\n')
        append("numeros=").append(if (m.numeros) 1 else 0).append('\n')
        append("titre=").append(esc(m.titre)).append('\n')
        m.cases.forEach { append("case=").append(z(it)).append('\n') }
        fun texte(cle: String, t: Texte) {
            append(cle).append('=').append(t.champ.name).append(';').append(z(t.zone)).append(';')
                .append(t.couleur).append(';').append(t.fond).append(';').append(esc(t.libre).replace(";", ","))
            // Its dress after it, only when it has one (read by older versions as nothing: the plain text).
            if (!PlancheStyle.estSimple(t) || t.couleur2 != 0 || t.groupe.isNotEmpty())
                append(';').append(t.police).append(';').append(t.style.code).append(';').append(t.couleur2).append(';')
                    .append(if (t.italique) 1 else 0).append(';').append(t.espacement).append(';').append(if (t.filets) 1 else 0)
                    .append(';').append(t.groupe)
            append('\n')
        }
        m.textes.forEach { texte("texte", it) }
        m.images.toSortedMap().forEach { (i, f) -> append("image=").append(i).append(';').append(f).append('\n') }
        // A sheet fitted to its pictures: the template's layout, to go back to (read by older versions as nothing).
        m.origine.forEach { append("origine=").append(z(it)).append('\n') }
        m.textesOrigine.forEach { texte("texteorigine", it) }
        // Background and patches (read by older versions as nothing).
        if (m.decor.isNotBlank()) append("decor=").append(esc(m.decor)).append('\n')
        m.ecussons.forEach { append("ecusson=").append(it.fichier).append(';').append(z(it.zone)).append(';')
            .append(if (it.sansContour) 1 else 0).append('\n') }
        // The event, the slides the pictures went in for (read by older versions as nothing).
        m.evenement?.let { append("evenement=").append(EvenementSstv.ecrit(it)).append('\n') }
        if (m.evenementMain) append("evenementmain=1\n")
        if (m.vides) append("vides=1\n")
        val placees = m.images.values.toSet()
        m.diapos.filterKeys { it in placees }.toSortedMap().forEach { (f, d) -> append("diapo=").append(f).append(';').append(d.replace(";", "")).append('\n') }
        if (m.corrigees) append("corrigees=1\n")
        if (m.marqueTraitees) append("marquetraitees=1\n")
        // The versions chosen by hand, box by box (read by older versions as nothing: Auto).
        m.versions.toSortedMap().filter { (i, c) -> !c.auto && i in m.cases.indices }.forEach { (i, c) ->
            append("versioncase=").append(i).append(';').append(c.version.code).append(';').append(if (c.copieMain) 1 else 0).append('\n') }
        // The texts typed (read by older versions as nothing: SatMe's own).
        if (m.indicatif.isNotBlank()) append("indicatif=").append(esc(m.indicatif)).append('\n')
        if (m.locator.isNotBlank()) append("locator=").append(esc(m.locator)).append('\n')
        if (m.dates.isNotBlank()) append("dates=").append(esc(m.dates)).append('\n')
        // The pictures' frame (read by older versions as nothing: the white line).
        if (m.cadre != PlancheStyle.Cadre.AUCUN) append("cadre=").append(m.cadre.code).append(';').append(m.cadreCouleur).append('\n')
        // « Note minimale » (read by older versions as nothing: no threshold).
        if (m.noteMin > 0) append("notemin=").append(m.noteMin).append('\n')
    }

    fun lit(id: String, texte: String): Modele? = runCatching {
        var m = Modele(id = id, nom = id)
        val cases = ArrayList<Zone>(); val textes = ArrayList<Texte>(); val images = HashMap<Int, String>()
        val origine = ArrayList<Zone>(); val textesOrigine = ArrayList<Texte>(); val ecussons = ArrayList<Ecusson>()
        val diapos = HashMap<String, String>(); val versions = HashMap<Int, ChoixCase>()
        fun texte(v: String): Texte {
            val p = v.split(';')
            val t = Texte(Champ.valueOf(p[0]), zone(p, 1), p[5].toInt(), p[6].toInt(), unesc(p.getOrElse(7) { "" }))
            if (p.size <= 8) return t
            // Its dress (a later version's font or effect unknown here: the plain text, never a refusal).
            return t.copy(police = p[8].takeIf { it.matches(Regex("[a-z0-9]{1,20}")) } ?: "",
                style = PlancheStyle.Style.de(p.getOrElse(9) { "" }), couleur2 = p.getOrNull(10)?.toIntOrNull() ?: 0,
                italique = p.getOrNull(11) == "1",
                espacement = p.getOrNull(12)?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, PlancheStyle.ESPACEMENT_MAX) ?: 0f,
                filets = p.getOrNull(13) == "1", groupe = p.getOrNull(14)?.takeIf { it.matches(Regex("[a-z0-9]{1,20}")) } ?: "")
        }
        texte.lineSequence().forEach { l ->
            val k = l.substringBefore('=', ""); val v = l.substringAfter('=', "")
            when (k) {
                "nom" -> m = m.copy(nom = unesc(v))
                "fond" -> m = m.copy(fond = unesc(v))
                "ratio" -> m = m.copy(ratio = v.toFloatOrNull() ?: 1.414f)
                "legende" -> m = m.copy(legende = v == "1")
                "numeros" -> m = m.copy(numeros = v == "1")
                "titre" -> m = m.copy(titre = unesc(v))
                "case" -> runCatching { cases += zone(v.split(';'), 0) }
                "texte" -> runCatching { textes += texte(v) }
                "image" -> runCatching { images[v.substringBefore(';').toInt()] = v.substringAfter(';') }
                "origine" -> runCatching { origine += zone(v.split(';'), 0) }
                "texteorigine" -> runCatching { textesOrigine += texte(v) }
                "decor" -> m = m.copy(decor = unesc(v))
                "ecusson" -> runCatching { val p = v.split(';'); ecussons += Ecusson(p[0], zone(p, 1), p.getOrNull(5) == "1") }
                "evenement" -> m = m.copy(evenement = EvenementSstv.lit(v))
                "evenementmain" -> m = m.copy(evenementMain = v == "1")
                "vides" -> m = m.copy(vides = v == "1")
                "diapo" -> if (v.contains(';') && diapos.size < 200) diapos[v.substringBefore(';')] = v.substringAfter(';').take(12)
                "corrigees" -> m = m.copy(corrigees = v == "1")
                "marquetraitees" -> m = m.copy(marqueTraitees = v == "1")
                "indicatif" -> m = m.copy(indicatif = unesc(v).take(SAISIE_MAX))
                "locator" -> m = m.copy(locator = unesc(v).take(SAISIE_MAX))
                "dates" -> m = m.copy(dates = unesc(v).take(SAISIE_MAX))
                "cadre" -> m = m.copy(cadre = PlancheStyle.Cadre.de(v.substringBefore(';')),
                    cadreCouleur = v.substringAfter(';', "").toIntOrNull() ?: CYAN)
                "notemin" -> m = m.copy(noteMin = v.toIntOrNull()?.coerceIn(0, 100) ?: 0)
                "versioncase" -> runCatching { val p = v.split(';')
                    val c = ChoixCase(Version.de(p[1]) ?: Version.AUTO, p.getOrNull(2) == "1")
                    if (!c.auto && versions.size < 200) versions[p[0].toInt()] = c }
            }
        }
        m.copy(cases = cases, textes = textes, images = images, origine = origine, textesOrigine = textesOrigine,
            ecussons = ecussons, diapos = diapos, versions = versions.filterKeys { it in cases.indices })
    }.getOrNull()

    /** The sheets folder: templates ("*.planche"), their backgrounds and patches. */
    class Rangement(val dossier: File) {
        init { dossier.mkdirs() }
        fun modeles(): List<Modele> = (dossier.listFiles { f -> f.name.endsWith(".planche") } ?: emptyArray())
            .sortedBy { it.lastModified() }
            .mapNotNull { f -> lit(f.name.removeSuffix(".planche"), runCatching { f.readText() }.getOrDefault("")) }
        fun enregistre(m: Modele) { File(dossier, m.id + ".planche").writeText(ecrit(m)) }
        fun supprime(m: Modele) {
            File(dossier, m.id + ".planche").delete()
            if (m.fond.isNotBlank() && modeles().none { it.fond == m.fond }) File(dossier, m.fond).delete()
            nettoie()
        }
        fun fond(m: Modele): File? = m.fond.takeIf { it.isNotBlank() }?.let { File(dossier, it) }?.takeIf { it.isFile }
        fun nouvelId(): String = "p" + System.currentTimeMillis().toString(36)

        /** A picture of this folder by its name — only a plain name ([PlancheDecor.nomFichier]). */
        fun fichier(nom: String): File? = nom.takeIf { PlancheDecor.nomFichier(it) }?.let { File(dossier, it) }?.takeIf { it.isFile }
        /** The background picture chosen, when it is a file (not a built-in one). */
        fun decor(m: Modele): File? = if (PlancheDecor.integre(m.decor) != null) null else fichier(m.decor)
        /** A new file name for a background ("decor") or a patch ("ecusson"). */
        fun nouveauNom(genre: String, ext: String): String =
            genre + "_" + System.currentTimeMillis().toString(36) + (0..1295).random().toString(36) + "." + ext

        /**
         * Backgrounds and patches no sheet uses any more, deleted — not those
         * just written (a minute), whose sheet may not be saved yet.
         */
        fun nettoie() {
            val l = modeles()
            val utilises = l.flatMap { m -> m.ecussons.map { it.fichier } + m.decor }.toSet()
            (dossier.listFiles() ?: return).filter { f ->
                (f.name.startsWith("decor_") || f.name.startsWith("ecusson_")) && f.name !in utilises &&
                    System.currentTimeMillis() - f.lastModified() > 60_000L
            }.forEach { it.delete() }
        }
    }
}

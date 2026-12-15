/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.domain.PlanningDemo.Creneau
import fr.f4ioz.satcombo.sstv.RapportPdf
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The planning as a sheet to take along: everything [PlanningDemo] found,
 * plus what a pass needs to be read at a glance (the sky trace for a polar
 * plot, the Doppler curve of the downlink, the age of each satellite's
 * elements), the short texts to share (WhatsApp, X), and the A4 pages drawn
 * on a [RapportPdf.Document] (PDFBox on the PC, the phone's PdfDocument
 * later): one layout, whichever screen. Pure calculation on the elements
 * already held: no network, nothing sent.
 */
object FichePlanning {

    /** From this age (days, at the end of the window) the passes may be off by tens of seconds: refresh the elements. */
    const val SEUIL_ATTENTION_J = 7.0
    /** From this one the times and azimuths can no longer be trusted. */
    const val SEUIL_VIEUX_J = 15.0
    /** The most passes drawn in detail (the highest ones); the summary lists them all, up to [RESUME_MAX]. */
    const val DETAIL_MAX = 45
    const val RESUME_MAX = 400
    /** The frequency used for the Doppler curve of a satellite whose downlink is unknown (an example, said so on the sheet). */
    private const val EXEMPLE_HZ = 145_900_000L
    private const val JOUR_MS = 86_400_000.0

    enum class Niveau { BON, ATTENTION, VIEUX }

    /** One satellite's elements: epoch, age now and at the end of the window. */
    class AgeTle(val nom: String, val catnum: Int, val epochMs: Long?, val ageMaintenantJ: Double?, val ageFinJ: Double?, val niveau: Niveau)

    /** One sample of a pass: seconds since AOS, sky position, Doppler shift of the reference downlink (Hz). */
    class Point(val tS: Int, val az: Double, val el: Double, val dopplerHz: Long)

    /** A pass and its sky trace; [refHz]: the downlink the curve is for ([exemple]: not a known frequency, a stand-in). */
    class Detail(val creneau: Creneau, val points: List<Point>, val refHz: Long, val refNom: String, val exemple: Boolean)

    class Donnees(val indicatif: String, val locator: String, val latDeg: Double, val lonDeg: Double,
                  val deMs: Long, val aMs: Long, val minEl: Double, val zone: ZoneId, val faitMs: Long,
                  val noms: List<String>, val ages: List<AgeTle>, val creneaux: List<Creneau>, val details: List<Detail>,
                  /** The window asked was longer than the longest computed ([PlanningDemo.JOURS_MAX]). */
                  val tronque: Boolean = false,
                  /** The name given to the place the passes are computed for ("" when none), and whether it is not the usual station. */
                  val lieuNom: String = "", val lieuAutre: Boolean = false,
                  /** The sheet of skeds ([PlanningSked]): the other station and its side of each window; null for a planning. */
                  val sked: Sked? = null) {
        /** « JN18FS » or « Vacances (JN18FS) ». */
        val lieu: String get() = LieuPlanning.etiquette(lieuNom, locator)
        val niveau: Niveau get() = ages.maxOfOrNull { it.niveau } ?: Niveau.BON
        val jours: Double get() = (aMs - deMs) / JOUR_MS
    }

    /**
     * The other station of a sheet of skeds: its callsign and square, how far, and its side of each window
     * ([court] in the summary's last column, [long] at the foot of the window's card); [note] for both.
     */
    class Sked(val indicatif: String, val locator: String, val distanceKm: Double?,
               val court: Map<Creneau, String>, val long: Map<Creneau, String>, val note: String = "") {
        val etiquette: String get() = if (indicatif.isBlank()) locator else "$indicatif ($locator)"
    }

    // ------------------------------------------------------------ elements' age

    fun niveauPour(ageJ: Double?): Niveau = when {
        ageJ == null -> Niveau.VIEUX
        ageJ > SEUIL_VIEUX_J -> Niveau.VIEUX
        ageJ > SEUIL_ATTENTION_J -> Niveau.ATTENTION
        else -> Niveau.BON
    }

    /**
     * Each of [sats]' elements aged at [nowMs] and at the end of the window
     * [finMs] (what counts for a pass: the further from the epoch, the more
     * the orbit has drifted from the prediction), worst first.
     */
    fun ages(sats: List<TleEntry>, nowMs: Long, finMs: Long): List<AgeTle> = sats.distinctBy { it.catalogNumber }.map { s ->
        val e = s.epochMs
        val fin = e?.let { max(0.0, (finMs - it) / JOUR_MS) }
        AgeTle(s.name, s.catalogNumber, e, e?.let { (nowMs - it) / JOUR_MS }, fin, niveauPour(fin))
    }.sortedWith(compareByDescending<AgeTle> { it.niveau }.thenByDescending { it.ageFinJ ?: 1e9 }.thenBy { it.nom })

    /** The warning to show, said the same in the tab, the text and the PDF; null when all is fresh. */
    fun avertissement(d: Donnees): String? {
        val pire = d.ages.filter { it.niveau != Niveau.BON }
        val parts = ArrayList<String>()
        if (d.lieuAutre) parts += "Lieu différent de ta station habituelle : passages calculés pour ${d.lieu}."
        if (pire.isNotEmpty()) {
            val vieux = pire.count { it.niveau == Niveau.VIEUX }
            val max = pire.maxOf { it.ageFinJ ?: 99.0 }
            parts += (if (vieux > 0) "Éléments orbitaux (TLE) trop vieux pour $vieux satellite(s)" else "Éléments orbitaux (TLE) à rafraîchir pour ${pire.size} satellite(s)") +
                " : jusqu'à ${max.roundToInt()} jours à la fin de la fenêtre. Au-delà de ${SEUIL_ATTENTION_J.roundToInt()} jours les heures de passage peuvent glisser de plusieurs secondes, au-delà de ${SEUIL_VIEUX_J.roundToInt()} jours de plusieurs minutes. Rafraîchis les TLE juste avant la démo, puis recalcule."
        }
        if (d.tronque) parts += "Fenêtre limitée à ${PlanningDemo.JOURS_MAX} jours."
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }

    // ------------------------------------------------------------ the data

    /**
     * The sheet's data: the ages, then the sky trace and Doppler curve of the
     * [DETAIL_MAX] highest passes of [l]. [tles]: the elements used for the
     * passes; [emetteurs] are already in each [Creneau].
     */
    fun construit(p: PassPredictor, obs: Observer, tles: List<TleEntry>, l: List<Creneau>, deMs: Long, aMs: Long, minEl: Double,
                  zone: ZoneId, nowMs: Long, indicatif: String, locator: String, tronque: Boolean = false,
                  lieuNom: String = "", lieuAutre: Boolean = false, sked: Sked? = null): Donnees {
        val choisis = l.map { it.catnum }.toSet()
        val utiles = tles.filter { choisis.isEmpty() || it.catalogNumber in choisis }
        val noms = tles.map { it.name }.distinct().sorted()
        val retenus = l.sortedByDescending { it.pass.maxElevationDeg }.take(DETAIL_MAX).toSet()
        val details = l.filter { it in retenus }.mapNotNull { c ->
            val tle = tles.firstOrNull { it.catalogNumber == c.catnum } ?: return@mapNotNull null
            detail(p, obs, tle, c)
        }
        return Donnees(indicatif, locator, obs.latDeg, obs.lonDeg, deMs, aMs, minEl, zone, nowMs, noms,
            ages(utiles, nowMs, aMs), l, details, tronque, lieuNom, lieuAutre, sked)
    }

    /** The downlink the Doppler curve is for: a live transmitter's (centre of a transponder), else an example. */
    internal fun referenceDescendante(em: List<Transmitter>): Triple<Long, String, Boolean> {
        // A linear transponder (SSB/CW) is tuned at the centre of its band, not at an end: it comes before a beacon or a FM channel.
        val t = em.firstOrNull { it.downlinkLowHz != null && (it.downlinkHighHz ?: it.downlinkLowHz) != it.downlinkLowHz } ?: em.firstOrNull { it.downlinkLowHz != null }
        if (t != null) {
            val lo = t.downlinkLowHz!!; val hi = t.downlinkHighHz ?: lo
            return Triple((lo + hi) / 2, t.description, false)
        }
        return Triple(EXEMPLE_HZ, "exemple", true)
    }

    fun detail(p: PassPredictor, obs: Observer, tle: TleEntry, c: Creneau): Detail {
        val (ref, nom, exemple) = referenceDescendante(c.emetteurs)
        val a = c.pass.aosEpochMs; val z = c.pass.losEpochMs
        val pas = if (z - a > 20 * 60_000L) 20_000L else 10_000L
        val pts = ArrayList<Point>()
        var t = a
        while (true) {
            val tt = minOf(t, z)
            runCatching { p.positionAt(tle, obs, tt) }.getOrNull()?.let { x ->
                pts += Point(((tt - a) / 1000).toInt(), x.azimuthDeg, x.elevationDeg, Doppler.downlink(ref, x.rangeRateKmS) - ref)
            }
            if (tt >= z) break
            t += pas
        }
        return Detail(c, pts, ref, nom, exemple)
    }

    // ------------------------------------------------------------ formats

    private fun fmt(motif: String, zone: ZoneId) = DateTimeFormatter.ofPattern(motif, Locale.FRANCE).withZone(zone)
    private fun i(ms: Long) = Instant.ofEpochMilli(ms)
    private fun mhz4(hz: Long) = String.format(Locale.US, "%.4f", hz / 1e6)
    private fun khz(hz: Long) = if (abs(hz) < 50) "0.0" else String.format(Locale.US, "%+.1f", hz / 1000.0)

    private fun ligneEmetteur(t: Transmitter): String {
        val d = t.description.trim().let { if (it.length > 20) it.take(19) + "…" else it }
        val f = PlanningDemo.frequences(t)
        return if (d.isBlank() || f.isEmpty()) f else "$d : $f"
    }

    // ------------------------------------------------------------ texts to share

    private fun meilleurs(d: Donnees, n: Int): List<Creneau> =
        d.creneaux.sortedWith(compareByDescending<Creneau> { it.pass.maxElevationDeg }.thenBy { it.pass.aosEpochMs }).take(n).sortedBy { it.pass.aosEpochMs }

    /** A text for WhatsApp (its *bold*): the window, the warning, the best passes in time order, up to [max]. */
    fun texteWhatsApp(d: Donnees, max: Int = 8): String {
        val jour = fmt("EEE d MMM", d.zone); val h = fmt("HH:mm", d.zone); val hu = fmt("HH:mm", ZoneOffset.UTC); val jh = fmt("EEE d MMM yyyy HH:mm", d.zone)
        val sb = StringBuilder()
        sb.append("🛰️ *Planning satellites*").append(station(d)).append('\n')
        sb.append(jh.format(i(d.deMs))).append(" → ").append(h.format(i(d.aMs))).append(" (").append(FuseauPlanning.libelle(d.zone, d.deMs)).append(")\n")
        sb.append(d.creneaux.size).append(" passage(s) au-dessus de ").append(d.minEl.roundToInt()).append("°\n")
        val best = meilleurs(d, max)
        if (best.isNotEmpty()) sb.append("\nLes plus beaux :\n")
        for (c in best) {
            val x = c.pass
            sb.append("• ").append(c.satName).append(" — ").append(jour.format(i(x.aosEpochMs))).append(' ').append(h.format(i(x.aosEpochMs)))
                .append(" (").append(hu.format(i(x.aosEpochMs))).append(" UTC), ").append(x.maxElevationDeg.roundToInt()).append("° max, ")
                .append((x.losEpochMs - x.aosEpochMs) / 60_000).append(" min")
            c.emetteurs.takeIf { e -> e.any { it.downlinkLowHz != null } }?.let { sb.append(", ↓").append(mhz4(referenceDescendante(it).first).trimEnd('0').trimEnd('.')).append(" MHz") }
            sb.append('\n')
        }
        if (d.creneaux.size > best.size) sb.append("… et ").append(d.creneaux.size - best.size).append(" autre(s) dans la fiche.\n")
        warnCourt(d)?.let { sb.append('\n').append(it).append('\n') }
        sb.append("\nCalculé avec SatMe-PC.")
        return sb.toString()
    }

    private fun station(d: Donnees) = listOf(d.indicatif, "Lieu : " + d.lieu).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.joinToString(" · ", " — ") ?: ""

    private fun warnCourt(d: Donnees): String? = when (d.niveau) {
        Niveau.BON -> null
        Niveau.ATTENTION -> "⚠ TLE de plus de ${SEUIL_ATTENTION_J.roundToInt()} jours : heures à confirmer avant la sortie."
        Niveau.VIEUX -> "⚠ TLE trop vieux : heures peu fiables, à recalculer."
    }

    /** The post for X: at most [LIMITE_X] characters, the 3 best passes, fewer (then none) when it does not fit. */
    fun texteX(d: Donnees): String {
        val jour = fmt("EEE d", d.zone); val h = fmt("HH:mm", d.zone)
        val unJour = d.jours <= 1.0
        fun passage(c: Creneau) = c.satName.substringBefore(" (").take(14) + " " + (if (unJour) "" else jour.format(i(c.pass.aosEpochMs)) + " ") +
            h.format(i(c.pass.aosEpochMs)) + " " + c.pass.maxElevationDeg.roundToInt() + "°"
        val tete = "🛰️" + (d.indicatif.takeIf { it.isNotBlank() }?.let { " $it" } ?: "") + (if (d.lieuAutre) " @" + d.locator else "") + " Passages sat. " + (if (unJour) fmt("EEE d MMM", d.zone).format(i(d.deMs)) else fmt("d", d.zone).format(i(d.deMs)) + "-" + fmt("d MMM", d.zone).format(i(d.aMs))) + " (h " + d.zone.id + ") : "
        val queue = listOf(" #radioamateur #satellite", " SatMe-PC", "")
        val avert = if (d.niveau == Niveau.BON) "" else " ⚠TLE à vérifier"
        for (n in 3 downTo 0) {
            val corps = meilleurs(d, n).joinToString(" · ") { passage(it) }.ifEmpty { "aucun passage" }
            for (q in queue) {
                val t = tete + corps + avert + q
                if (t.length <= LIMITE_X) return t
            }
        }
        return (tete + "voir la fiche").take(LIMITE_X)
    }

    const val LIMITE_X = 280

    fun lienWhatsApp(texte: String) = "https://wa.me/?text=" + java.net.URLEncoder.encode(texte, "UTF-8").replace("+", "%20")
    fun lienX(texte: String) = "https://twitter.com/intent/tweet?text=" + java.net.URLEncoder.encode(texte, "UTF-8").replace("+", "%20")

    // ------------------------------------------------------------ the pages

    private const val L = RapportPdf.LARGEUR
    private const val H = RapportPdf.HAUTEUR
    private const val MARGE = 34f
    private const val W = L - 2 * MARGE
    private const val HAUT = MARGE + 24f
    private const val BAS = H - MARGE - 12f
    private const val CARTE_H = 238f
    private const val CARTE_ECART = 8f

    // Dark ink, mid greys and one dark blue: legible in black and white too.
    private const val ENCRE = 0xFF111418.toInt()
    private const val GRIS = 0xFF555B62.toInt()
    private const val CLAIR = 0xFFC9CCD0.toInt()
    private const val BANDE = 0xFFF0F1F2.toInt()
    private const val TETE = 0xFF123F7A.toInt()
    private const val BLANC = 0xFFFFFFFF.toInt()
    private const val ALERTE = 0xFF8A2D00.toInt()

    /** The sheet's pages on [doc]; the number of pages. [logo]: SatMe-PC's mark (PNG), or null. */
    fun dessine(d: Donnees, doc: RapportPdf.Document, logo: ByteArray?): Int {
        val total = passe(d, Compteur(doc), logo, 0)
        passe(d, doc, logo, total)
        return total
    }

    /** Counts the pages without drawing (the footer says « page n/N »). */
    private class Compteur(val m: RapportPdf.Mesure) : RapportPdf.Document, RapportPdf.Mesure by m {
        override fun page(): RapportPdf.Toile = Vide
        private object Vide : RapportPdf.Toile {
            override fun texte(s: String, x: Float, y: Float, taille: Float, couleur: Int, gras: Boolean) {}
            override fun ligne(xy: FloatArray, couleur: Int?, epaisseur: Float, pointilles: FloatArray?, rond: Boolean, ferme: Boolean, fond: Int?) {}
            override fun rect(x: Float, y: Float, w: Float, h: Float, fond: Int?, trait: Int?, epaisseur: Float, rayon: Float, pointilles: FloatArray?) {}
            override fun cercle(x: Float, y: Float, r: Float, fond: Int?, trait: Int?, epaisseur: Float) {}
            override fun image(octets: ByteArray, x: Float, y: Float, w: Float, h: Float) {}
        }
    }

    private fun passe(d: Donnees, doc: RapportPdf.Document, logo: ByteArray?, total: Int): Int {
        var n = 0
        var t = doc.page(); n++
        fun entete(): Float {
            if (logo != null) t.image(logo, MARGE, MARGE - 8, 24f, 24f)
            t.texte("SatMe-PC", MARGE + 30, MARGE + 7, 13f, TETE, true)
            val droite = (if (d.sked != null) "Fiche de skeds" else "Fiche de planning") + station(d)
            t.texte(droite, L - MARGE - doc.largeur(droite, 9f, true), MARGE + 6, 9f, ENCRE, true)
            t.ligne(floatArrayOf(MARGE, MARGE + 14, L - MARGE, MARGE + 14), TETE, 1.2f)
            t.texte("Calculée par SatMe-PC le " + fmt("d MMM yyyy HH:mm", d.zone).format(i(d.faitMs)) + " (" + d.zone.id + ") · prévisions sur éléments orbitaux, sans garantie",
                MARGE, H - MARGE + 4, 7f, GRIS)
            val pn = if (total > 0) "page $n/$total" else "page $n"
            t.texte(pn, L - MARGE - doc.largeur(pn, 7f), H - MARGE + 4, 7f, GRIS)
            return HAUT
        }
        fun suite(): Float { t = doc.page(); n++; return entete() }

        var y = entete() + 4
        // Title and window
        val jh = fmt("EEEE d MMMM yyyy, HH:mm", d.zone); val h = fmt("HH:mm", d.zone); val ju = fmt("d MMM HH:mm", ZoneOffset.UTC)
        t.texte(d.sked?.let { "Skeds satellites avec " + it.etiquette } ?: "Planning de passages satellites", MARGE, y + 16, 20f, ENCRE, true); y += 26
        t.texte(jh.format(i(d.deMs)).replaceFirstChar { it.uppercase() } + " → " + (if (d.aMs - d.deMs > 20 * 3_600_000L) jh.format(i(d.aMs)) else h.format(i(d.aMs))) + "  (" + FuseauPlanning.libelle(d.zone, d.deMs) + ")",
            MARGE, y + 9, 10.5f, ENCRE, true); y += 13
        t.texte("UTC : " + ju.format(i(d.deMs)) + " → " + ju.format(i(d.aMs)) + "  ·  " + (if (d.jours < 1.5) String.format(Locale.US, "%.0f", d.jours * 24) + " h" else String.format(Locale.US, "%.1f", d.jours) + " jours"), MARGE, y + 8, 8.5f, GRIS); y += 12
        val pos = String.format(Locale.US, "%.3f° %s, %.3f° %s", abs(d.latDeg), if (d.latDeg >= 0) "N" else "S", abs(d.lonDeg), if (d.lonDeg >= 0) "E" else "O")
        t.texte(listOf(d.indicatif, "Lieu : " + d.lieu + (if (d.lieuAutre) " (hors station habituelle)" else ""), pos).filter { it.isNotBlank() }.joinToString("  ·  ") + "  ·  élévation min. ${d.minEl.roundToInt()}°  ·  " +
            "${d.noms.size} satellite(s)  ·  ${d.creneaux.size} passage(s)", MARGE, y + 8, 8.5f, ENCRE); y += 12
        // The satellites chosen, by name (not only their number), so the sheet says what it was made for.
        coupeLignes(doc, "Satellites : " + d.noms.joinToString(", "), W, 8.5f, false).forEach { ligne -> t.texte(ligne, MARGE, y + 8, 8.5f, ENCRE); y += 11 }
        // A sheet of skeds: who the other station is, how far, the note; the hours are those of the common windows.
        d.sked?.let { k ->
            coupeLignes(doc, "Correspondant : " + k.etiquette + (k.distanceKm?.let { "  ·  distance ${it.roundToInt()} km" } ?: "") +
                "  ·  heures des fenêtres communes (vous voyez tous deux le satellite)", W, 8.5f, true).forEach { ligne -> t.texte(ligne, MARGE, y + 8, 8.5f, TETE, true); y += 11 }
            y += 1
            if (k.note.isNotBlank()) coupeLignes(doc, "Note : " + k.note, W, 8.5f, false).forEach { ligne -> t.texte(ligne, MARGE, y + 8, 8.5f, ENCRE); y += 11 }
        }
        y += 5

        // Warning
        avertissement(d)?.let { msg ->
            val lignes = coupeLignes(doc, msg, W - 20, 8.5f, true)
            val hb = 14f + lignes.size * 11f
            t.rect(MARGE, y, W, hb, if (d.niveau == Niveau.BON) BANDE else 0xFFFFF3D6.toInt(), ALERTE, 1.4f, 3f)
            t.texte("⚠ ATTENTION", MARGE + 8, y + 12, 9f, ALERTE, true)
            lignes.forEachIndexed { k, s -> t.texte(s, MARGE + 8, y + 22 + k * 11f, 8.5f, ENCRE) }
            y += hb + 8
        }

        // The elements' age
        t.texte("Éléments orbitaux (TLE)", MARGE, y + 9, 10f, TETE, true); y += 13
        val colA = floatArrayOf(0f, 170f, 290f, 360f, 430f)
        fun ligneAge(a: AgeTle?, k: Int) {
            if (k % 2 == 1) t.rect(MARGE, y - 1, W, 11f, BANDE)
            val c = if (a == null) listOf("Satellite", "Époque (UTC)", "Âge auj.", "Âge fin", "État") else listOf(a.nom.take(30),
                a.epochMs?.let { fmt("d MMM yyyy HH:mm", ZoneOffset.UTC).format(i(it)) } ?: "inconnue",
                a.ageMaintenantJ?.let { String.format(Locale.US, "%.1f j", it) } ?: "—", a.ageFinJ?.let { String.format(Locale.US, "%.1f j", it) } ?: "—",
                when (a.niveau) { Niveau.BON -> "OK"; Niveau.ATTENTION -> "⚠ à rafraîchir"; Niveau.VIEUX -> "⚠ TROP VIEUX" })
            c.forEachIndexed { j, s -> t.texte(s, MARGE + 3 + colA[j], y + 7, 7.5f, if (a == null) GRIS else ENCRE, a == null || (j == 4 && a.niveau != Niveau.BON)) }
            y += 11f
        }
        ligneAge(null, 0)
        val nAges = 10
        d.ages.take(nAges).forEachIndexed { k, a -> ligneAge(a, k + 1) }
        if (d.ages.size > nAges) { t.texte("… et ${d.ages.size - nAges} autre(s) plus récents.", MARGE + 3, y + 7, 7.5f, GRIS); y += 11f }
        y += 8

        // Chronological summary
        fun enteteResume() {
            t.texte("Résumé chronologique", MARGE, y + 9, 10f, TETE, true); y += 13
            t.rect(MARGE, y - 1, W, 12f, TETE)
            resumeColonnes.forEachIndexed { j, s -> t.texte(if (d.sked != null && j == resumeColonnes.size - 1) "Correspondant" else s.first, MARGE + 3 + resumeX[j], y + 8, 7.5f, BLANC, true) }
            y += 12f
        }
        enteteResume()
        val jour = fmt("EEE d MMM", d.zone); val hs = fmt("HH:mm", d.zone); val hu = fmt("HH:mm", ZoneOffset.UTC)
        d.creneaux.take(RESUME_MAX).forEachIndexed { k, c ->
            if (y + 12f > BAS) { y = suite() + 4; enteteResume() }
            val x = c.pass
            if (k % 2 == 1) t.rect(MARGE, y - 1, W, 12f, BANDE)
            val dur = (x.losEpochMs - x.aosEpochMs) / 1000
            val ch = c.chevauche.joinToString(", ") { it.satName.substringBefore(" (") }
            val cells = listOf("${k + 1}", jour.format(i(x.aosEpochMs)), c.satName, hs.format(i(x.aosEpochMs)), hs.format(i(x.losEpochMs)), hu.format(i(x.aosEpochMs)),
                "${dur / 60}:" + String.format(Locale.US, "%02d", dur % 60), "${x.maxElevationDeg.roundToInt()}°", "${x.aosAzimuthDeg.roundToInt()}°→${x.losAzimuthDeg.roundToInt()}°",
                d.sked?.court?.get(c) ?: if (ch.isEmpty()) "" else "⚠ " + ch)
            cells.forEachIndexed { j, s ->
                val wmax = (if (j + 1 < resumeX.size) resumeX[j + 1] else W - 6) - resumeX[j] - 3
                t.texte(coupe(doc, s, wmax, 7.5f, j == 2), MARGE + 3 + resumeX[j], y + 7.5f, 7.5f, ENCRE, j == 2)
            }
            y += 12f
        }
        if (d.creneaux.size > RESUME_MAX) { if (y + 12f > BAS) { y = suite() + 4 }; t.texte("… ${d.creneaux.size - RESUME_MAX} passage(s) de plus non listés : réduis la fenêtre.", MARGE + 3, y + 8, 7.5f, GRIS); y += 12f }
        if (d.creneaux.isEmpty()) t.texte("Aucun passage dans cette fenêtre.", MARGE + 3, y + 8, 8.5f, GRIS)
        // The legend, below the last line when there is room.
        if (y + 22f <= BAS) t.texte((if (d.sked != null) "AOS / LOS : début et fin de la fenêtre commune · Él. : mon élévation maximale dans la fenêtre · Correspondant : la sienne et ses azimuts"
            else "AOS : apparition à l'horizon · LOS : disparition · Él. : élévation maximale · ⚠ : un autre passage en même temps") +
            (if (d.details.size < d.creneaux.size) " · fiches détaillées : les ${d.details.size} plus hauts" else ""), MARGE, y + 12, 7f, GRIS)

        // The details, three to a page
        if (d.details.isNotEmpty()) {
            val par = 3
            d.details.forEachIndexed { k, dt ->
                if (k % par == 0) y = suite()
                carte(t, doc, d, dt, y + (k % par) * (CARTE_H + CARTE_ECART), d.creneaux.indexOf(dt.creneau) + 1)
            }
        }
        return n
    }

    private val resumeColonnes = listOf("#" to 0f, "Jour" to 0f, "Satellite" to 0f, "AOS" to 0f, "LOS" to 0f, "AOS UTC" to 0f, "Durée" to 0f, "Él." to 0f, "Az AOS→LOS" to 0f, "Chevauche" to 0f)
    private val resumeX = floatArrayOf(0f, 20f, 76f, 188f, 222f, 256f, 300f, 334f, 362f, 424f)

    private fun coupe(doc: RapportPdf.Mesure, s: String, wmax: Float, taille: Float, gras: Boolean): String {
        if (doc.largeur(s, taille, gras) <= wmax) return s
        var k = s.length
        while (k > 1 && doc.largeur(s.take(k) + "…", taille, gras) > wmax) k--
        return s.take(k).trimEnd() + "…"
    }

    private fun coupeLignes(doc: RapportPdf.Mesure, s: String, wmax: Float, taille: Float, gras: Boolean): List<String> {
        val out = ArrayList<String>(); var cur = ""
        for (mot in s.split(' ')) {
            val essai = if (cur.isEmpty()) mot else "$cur $mot"
            if (cur.isNotEmpty() && doc.largeur(essai, taille, gras) > wmax) { out += cur; cur = mot } else cur = essai
        }
        if (cur.isNotEmpty()) out += cur
        return out
    }

    // ------------------------------------------------------------ one pass

    /** One pass's card at [y]: title bar, polar plot, times, frequencies, Doppler curve, overlaps. */
    private fun carte(t: RapportPdf.Toile, doc: RapportPdf.Mesure, d: Donnees, dt: Detail, y0: Float, numero: Int) {
        val c = dt.creneau; val x = c.pass; val x0 = MARGE
        val hl = fmt("HH:mm:ss", d.zone); val hu = fmt("HH:mm:ss", ZoneOffset.UTC)
        t.rect(x0, y0, W, CARTE_H, BLANC, CLAIR, 0.9f, 3f)
        t.rect(x0, y0, W, 18f, TETE, null, 0f, 3f)
        t.texte("$numero. ${c.satName}", x0 + 8, y0 + 13, 10.5f, BLANC, true)
        val titre = fmt("EEE d MMM", d.zone).format(i(x.aosEpochMs)) + "  " + hl.format(i(x.aosEpochMs)).take(5) + " → " + hl.format(i(x.losEpochMs)).take(5) + "  (" +
            hu.format(i(x.aosEpochMs)).take(5) + " → " + hu.format(i(x.losEpochMs)).take(5) + " UTC)"
        t.texte(titre, x0 + W - 8 - doc.largeur(titre, 8.5f), y0 + 12.5f, 8.5f, BLANC)

        // Polar plot
        val r = 78f; val cx = x0 + 96f; val cy = y0 + 112f
        for ((el, nom) in listOf(0 to "", 30 to "30°", 60 to "60°")) {
            val rr = r * (90 - el) / 90f
            t.cercle(cx, cy, rr, null, if (el == 0) ENCRE else CLAIR, if (el == 0) 1.1f else 0.7f)
            if (nom.isNotEmpty()) t.texte(nom, cx + 2, cy - rr + 7, 6f, GRIS)
        }
        t.ligne(floatArrayOf(cx, cy - r, cx, cy + r), CLAIR, 0.6f); t.ligne(floatArrayOf(cx - r, cy, cx + r, cy), CLAIR, 0.6f)
        t.texte("N", cx - 3, cy - r - 4, 8f, ENCRE, true); t.texte("S", cx - 3, cy + r + 10, 8f, ENCRE, true)
        t.texte("E", cx + r + 4, cy + 3, 8f, ENCRE, true); t.texte("O", cx - r - 11, cy + 3, 8f, ENCRE, true)
        fun pt(az: Double, el: Double): Pair<Float, Float> {
            val rr = r * (90 - el.coerceIn(0.0, 90.0)) / 90.0
            val a = Math.toRadians(az)
            return (cx + rr * sin(a)).toFloat() to (cy - rr * cos(a)).toFloat()
        }
        if (dt.points.size >= 2) {
            val xy = FloatArray(dt.points.size * 2)
            dt.points.forEachIndexed { j, p -> val q = pt(p.az, p.el); xy[2 * j] = q.first; xy[2 * j + 1] = q.second }
            t.ligne(xy, TETE, 2f, rond = true)
            val a = pt(dt.points.first().az, dt.points.first().el); val z = pt(dt.points.last().az, dt.points.last().el)
            val m = dt.points.maxBy { it.el }.let { pt(it.az, it.el) }
            t.cercle(a.first, a.second, 3.2f, BLANC, ENCRE, 1.3f)
            t.cercle(m.first, m.second, 2.6f, ENCRE, ENCRE, 0.5f)
            // LOS: a small square, with the end of the trace.
            t.rect(z.first - 3f, z.second - 3f, 6f, 6f, ENCRE, ENCRE, 0.5f)
            val dx = if (a.first < cx) -14f else 5f
            t.texte("AOS", a.first + dx, a.second + (if (a.second < cy) -4f else 9f), 6.5f, ENCRE, true)
            t.texte("LOS", z.first + (if (z.first < cx) -15f else 5f), z.second + (if (z.second < cy) -4f else 9f), 6.5f, ENCRE, true)
        }
        t.texte("○ AOS   ● max ${x.maxElevationDeg.roundToInt()}°   ■ LOS", x0 + 40, y0 + 218, 7f, GRIS)

        // Times table
        val xr = x0 + 204f; val wr = W - 204f - 8f
        val col = floatArrayOf(0f, 36f, 100f, 164f, 214f)
        listOf("", "Local", "UTC", "Azimut", "Élév.").forEachIndexed { j, s -> t.texte(s, xr + col[j], y0 + 32, 7f, GRIS, true) }
        val aos = dt.points.firstOrNull(); val lo = dt.points.lastOrNull(); val mx = dt.points.maxByOrNull { it.el }
        val lignes = listOf(Triple("AOS", x.aosEpochMs, aos), Triple("TCA", c.tcaMs, mx), Triple("LOS", x.losEpochMs, lo))
        lignes.forEachIndexed { j, (nom, ms, p) ->
            val yy = y0 + 44 + j * 12f
            t.texte(nom, xr + col[0], yy, 8.5f, ENCRE, true)
            t.texte(hl.format(i(ms)), xr + col[1], yy, 8.5f, ENCRE, true)
            t.texte(hu.format(i(ms)), xr + col[2], yy, 8.5f, GRIS)
            t.texte(if (p != null) "${p.az.roundToInt()}°" else "—", xr + col[3], yy, 8.5f, ENCRE)
            t.texte(if (p != null) "${p.el.roundToInt()}°" else "—", xr + col[4], yy, 8.5f, ENCRE)
        }
        val s = (x.losEpochMs - x.aosEpochMs) / 1000
        t.texte("Durée ${s / 60} min " + String.format(Locale.US, "%02d", s % 60) + " s  ·  élévation max ${x.maxElevationDeg.roundToInt()}°", xr, y0 + 90, 8.5f, ENCRE, true)

        // Frequencies
        val fr = c.emetteurs.map { ligneEmetteur(it) }.filter { it.isNotEmpty() }.distinct().take(3)
        if (fr.isEmpty()) t.texte("Fréquences : aucune connue (SatNOGS non lu ou satellite sans émetteur actif)", xr, y0 + 103, 7f, GRIS)
        else fr.forEachIndexed { j, s2 -> t.texte(coupe(doc, s2, wr, 7.5f, false), xr, y0 + 103 + j * 10f, 7.5f, ENCRE) }

        // Doppler curve
        val px = xr + 34f; val pw = wr - 36f; val py = y0 + 146f; val ph = 52f
        val titreD = if (dt.exemple) "Doppler à titre d'exemple, à ↓ ${mhz4(dt.refHz)} MHz (aucune descente connue)" else "Doppler de la descente ↓ ${mhz4(dt.refHz)} MHz"
        t.texte(coupe(doc, titreD, wr, 7.5f, true), xr, y0 + 139, 7.5f, ENCRE, true)
        t.rect(px, py, pw, ph, null, CLAIR, 0.7f)
        val dur = max(1, dt.points.lastOrNull()?.tS ?: 1)
        val amp = (dt.points.maxOfOrNull { abs(it.dopplerHz) } ?: 1000L) / 1000.0
        val pasY = listOf(0.5, 1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0).firstOrNull { amp <= it * 1.0 } ?: 100.0
        val ymax = pasY
        fun yy(hz: Long) = py + ph / 2f - (hz / 1000.0 / ymax * ph / 2f).toFloat()
        t.ligne(floatArrayOf(px, py + ph / 2, px + pw, py + ph / 2), GRIS, 0.6f, pointilles = floatArrayOf(2.5f, 2f))
        t.texte("+" + trimNum(ymax) + " kHz", px - 33, py + 6, 6.5f, GRIS); t.texte("0", px - 8, py + ph / 2 + 2.5f, 6.5f, GRIS)
        t.texte("−" + trimNum(ymax), px - 29, py + ph, 6.5f, GRIS)
        // A tick every minute, numbered every [cadence] minutes so the numbers never touch each other or AOS/LOS.
        val cadence = listOf(1, 2, 5, 10).first { pw * it * 60f / dur >= 20f }
        var mn = 1
        while (mn * 60 < dur) {
            val xm = px + pw * mn * 60f / dur
            t.ligne(floatArrayOf(xm, py + ph, xm, py + ph + 2.5f), GRIS, 0.6f)
            if (mn % cadence == 0 && xm - px > 24f && px + pw - xm > 24f) t.texte("$mn min", xm - 8, py + ph + 10, 6.5f, GRIS)
            mn++
        }
        t.texte("AOS", px, py + ph + 10, 6.5f, GRIS, true)
        if (dt.points.size >= 2) {
            val xy = FloatArray(dt.points.size * 2)
            dt.points.forEachIndexed { j, p -> xy[2 * j] = px + pw * p.tS / dur; xy[2 * j + 1] = yy(p.dopplerHz) }
            t.ligne(xy, TETE, 1.5f, rond = true)
        }
        t.texte("LOS", px + pw - 12, py + ph + 10, 6.5f, GRIS, true)

        // The corrected frequency at AOS, TCA, LOS
        if (aos != null && lo != null && mx != null) {
            val f = { p: Point -> mhz4(dt.refHz + p.dopplerHz) + " (" + khz(p.dopplerHz).replace("-", "−") + ")" }
            t.texte(coupe(doc, "À régler : AOS ${f(aos)} · TCA ${f(mx)} · LOS ${f(lo)} kHz", wr + 6, 6.8f, true), xr, y0 + 218, 6.8f, ENCRE, true)
        }
        val luiLigne = d.sked?.long?.get(c)
        if (luiLigne != null) t.texte(coupe(doc, luiLigne, W - 16, 7.5f, true), x0 + 8, y0 + CARTE_H - 6, 7.5f, TETE, true)
        else if (c.chevauche.isNotEmpty()) {
            val h2 = fmt("HH:mm", d.zone)
            t.texte(coupe(doc, "⚠ En même temps : " + c.chevauche.joinToString(", ") { it.satName.substringBefore(" (") + " " + h2.format(i(it.deMs)) + "-" + h2.format(i(it.aMs)) },
                W - 16, 7.5f, true), x0 + 8, y0 + CARTE_H - 6, 7.5f, ALERTE, true)
        }
    }

    private fun trimNum(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else String.format(Locale.US, "%.1f", v)
}

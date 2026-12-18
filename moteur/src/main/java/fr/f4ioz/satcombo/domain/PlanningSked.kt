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
import fr.f4ioz.satcombo.data.SatPass
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.data.Transmitter
import fr.f4ioz.satcombo.location.Maidenhead
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Skeds planned like the Planning: the windows in which I and another
 * station (its square, its callsign) both see one satellite or several,
 * each window told in full (both passes, the common part, azimuths,
 * Doppler, frequencies, the distance between the stations), and the same
 * outputs as the Planning — its A4 sheet ([FichePlanning], with the other
 * station's side added), its texts to share, a calendar file. Pure
 * calculation on the elements already held: nothing fetched, nothing sent.
 */
object PlanningSked {

    /** How far ahead the windows are looked for (the Sked tab's 48 hours). */
    const val HEURES = 48
    /** The shortest window kept: a minute both see it. */
    const val MIN_MS = 60_000L
    /** The most satellites asked in one go. */
    const val SATS_MAX = 40
    /** The longest search over a chosen period (days): longer than the Planning's, the elements' age at the far end makes it less sure. */
    const val JOURS_MAX_RECHERCHE = 90
    /** Beyond this many days the page warns that the elements age and the search is slow. */
    const val JOURS_AVERTIS = 30

    /** The end really searched for [deMs]..[aMs]. */
    fun finRecherche(deMs: Long, aMs: Long): Long = minOf(aMs, deMs + JOURS_MAX_RECHERCHE * 86_400_000L)

    /** True when the period is long enough for the elements' ageing to matter. */
    fun periodeLongue(deMs: Long, aMs: Long): Boolean = finRecherche(deMs, aMs) - deMs > JOURS_AVERTIS * 86_400_000L

    /** The other station: its square (the centre of it) and its callsign, when given. */
    class Correspondant(val locator: String, val indicatif: String, val obs: Observer) {
        /** « F1ABC (IN80) », or « IN80 ». */
        val etiquette: String get() = if (indicatif.isBlank()) locator else "$indicatif ($locator)"
    }

    /** [locator] as a station (null when it is not a square); [indicatif] kept upper-case. */
    fun correspondant(locator: String, indicatif: String = ""): Correspondant? {
        val loc = locator.trim().uppercase()
        val ll = Maidenhead.centre(loc) ?: return null
        return Correspondant(loc, indicatif.trim().uppercase().take(16), Observer(ll.first, ll.second, 0.0, loc))
    }

    /** A window both stations see [sat]: the common part, and each one's whole pass. */
    class Fenetre(val sat: TleEntry, val deMs: Long, val aMs: Long, val moi: SatPass, val lui: SatPass,
                  /** Each side's azimuth at the middle of the window. */
                  val azMoi: Double, val azLui: Double) {
        val catnum: Int get() = sat.catalogNumber
        val satName: String get() = sat.name
        val dureeMs: Long get() = aMs - deMs
        /** From the first rise to the last set: what the replay shows. */
        val debutTrace: Long get() = minOf(moi.aosEpochMs, lui.aosEpochMs)
        val finTrace: Long get() = maxOf(moi.losEpochMs, lui.losEpochMs)
    }

    /**
     * The windows of the next [heures] hours from [debut] in which I (above
     * [minElMoi]°) and [lui] (above [minElLui]°) both see one of [sats], a
     * minute at least; every satellite's together, in time order.
     */
    fun fenetres(p: PassPredictor, sats: List<TleEntry>, moi: Observer, lui: Observer, minElMoi: Double, minElLui: Double,
                 debut: Long, heures: Int = HEURES, annule: () -> Boolean = { false }): List<Fenetre> {
        val out = ArrayList<Fenetre>()
        for (sat in sats.distinctBy { it.catalogNumber }.take(SATS_MAX)) {
            // Cancelled from the page: stop between two satellites.
            if (annule()) throw java.util.concurrent.CancellationException("recherche annulée")
            val pa = runCatching { p.upcomingPasses(sat, moi, debut, heures, minElMoi) }.getOrDefault(emptyList())
            if (pa.isEmpty()) continue
            val pb = runCatching { p.upcomingPasses(sat, lui, debut, heures, minElLui) }.getOrDefault(emptyList())
            for (x in pa) for (y in pb) {
                val de = maxOf(x.aosEpochMs, y.aosEpochMs); val fin = minOf(x.losEpochMs, y.losEpochMs)
                if (fin - de < MIN_MS) continue
                val mi = (de + fin) / 2
                val pA = runCatching { p.positionAt(sat, moi, mi) }.getOrNull()
                val pB = runCatching { p.positionAt(sat, lui, mi) }.getOrNull()
                out += Fenetre(sat, de, fin, x, y, pA?.azimuthDeg ?: 0.0, pB?.azimuthDeg ?: 0.0)
            }
        }
        return out.sortedWith(compareBy<Fenetre> { it.deMs }.thenBy { it.satName })
    }

    /**
     * The windows of the period [deMs]..[aMs] (the Planning's: cut at
     * [JOURS_MAX_RECHERCHE] days, [finRecherche]): those
     * overlapping it, for every satellite of [sats].
     */
    fun fenetresPeriode(p: PassPredictor, sats: List<TleEntry>, moi: Observer, lui: Observer, minElMoi: Double, minElLui: Double,
                        deMs: Long, aMs: Long, annule: () -> Boolean = { false }): List<Fenetre> {
        if (aMs <= deMs) return emptyList()
        val fin = finRecherche(deMs, aMs)
        // Three hours more: a pass that starts before the end but sets after it is only found by a scan that covers its set.
        val heures = ((fin - deMs + 3_599_999L) / 3_600_000L).toInt().coerceAtLeast(1) + 3
        return fenetres(p, sats, moi, lui, minElMoi, minElLui, deMs, heures, annule).filter { it.aMs > deMs && it.deMs < fin }
    }

    /** One window chosen in the page: its satellite and the times it was shown with. */
    class Choix(val catnum: Int, val deMs: Long, val aMs: Long)

    /** « 25544:1704110400000:1704110700000,… » as read from a query; anything else left out. */
    fun lisChoix(s: String): List<Choix> = s.split(',').mapNotNull { e ->
        val t = e.trim().split(':')
        if (t.size != 3) return@mapNotNull null
        val n = t[0].toIntOrNull(); val de = t[1].toLongOrNull(); val a = t[2].toLongOrNull()
        if (n == null || de == null || a == null || a <= de) null else Choix(n, de, a)
    }.distinctBy { "${it.catnum}:${it.deMs}" }

    /**
     * The window [c] stands for, computed again (the page only holds its
     * times): the one of that satellite overlapping it the most, a few hours
     * around it. Null when there is none any more.
     */
    fun retrouve(p: PassPredictor, sat: TleEntry, moi: Observer, lui: Observer, c: Choix): Fenetre? {
        if (sat.catalogNumber != c.catnum) return null
        val l = fenetres(p, listOf(sat), moi, lui, 0.0, 0.0, c.deMs - 3 * 3_600_000L, 6 + ((c.aMs - c.deMs) / 3_600_000L).toInt())
        val f = l.filter { minOf(it.aMs, c.aMs) > maxOf(it.deMs, c.deMs) }
            .maxByOrNull { minOf(it.aMs, c.aMs) - maxOf(it.deMs, c.deMs) } ?: return null
        // A window shown while under way began at the time of the search: kept so, not from its rise in the past.
        return if (c.deMs > f.deMs + 30_000L && c.deMs < f.aMs - MIN_MS) Fenetre(f.sat, c.deMs, f.aMs, f.moi, f.lui, f.azMoi, f.azLui) else f
    }

    /** The windows [choix] stands for, in time order ([tles]: where the satellites are found). */
    fun retrouve(p: PassPredictor, tles: List<TleEntry>, moi: Observer, lui: Observer, choix: List<Choix>): List<Fenetre> =
        choix.mapNotNull { c -> tles.firstOrNull { it.catalogNumber == c.catnum }?.let { retrouve(p, it, moi, lui, c) } }
            .distinctBy { "${it.catnum}:${it.deMs}" }.sortedBy { it.deMs }

    // ------------------------------------------------------------ one window in full

    /** One side of a window: rise, culmination, set, each with its azimuth (and elevation at TCA). */
    class Cote(val aosMs: Long, val tcaMs: Long, val losMs: Long, val elMax: Double, val azAos: Double, val azTca: Double, val azLos: Double) {
        val dureeMs: Long get() = losMs - aosMs
    }

    /** The Doppler at one instant of the window: my downlink, his, my uplink (0 when there is none). */
    class InstantDoppler(val nom: String, val tMs: Long, val descenteMoiHz: Long, val descenteLuiHz: Long, val monteeMoiHz: Long)

    class Detail(val f: Fenetre, val lui: Correspondant, val moi: Cote, val luiCote: Cote,
                 /** The common window seen from each side: its highest elevation there. */
                 val commune: Cote, val elMaxMoiFenetre: Double, val elMaxLuiFenetre: Double,
                 val distanceKm: Double,
                 /** The downlink the Doppler is told for ([exemple]: not a known one). */
                 val refHz: Long, val refNom: String, val exemple: Boolean, val refMonteeHz: Long,
                 val doppler: List<InstantDoppler>, val frequences: List<String>,
                 /** Sky traces [t, az, el] of each pass, for a small polar plot; my downlink's Doppler shift [t, Hz] over the window. */
                 val cielMoi: List<DoubleArray>, val cielLui: List<DoubleArray>, val courbe: List<LongArray>)

    /** A pass's rise, culmination and set from [aos] to [los], sampled every [pas] ms. */
    fun cote(p: PassPredictor, sat: TleEntry, obs: Observer, aos: Long, los: Long, pas: Long = 10_000L): Cote {
        var tca = aos; var elMax = -90.0; var azTca = 0.0
        var t = aos
        while (true) {
            val tt = minOf(t, los)
            runCatching { p.positionAt(sat, obs, tt) }.getOrNull()?.let { x -> if (x.elevationDeg > elMax) { elMax = x.elevationDeg; tca = tt; azTca = x.azimuthDeg } }
            if (tt >= los) break
            t += pas
        }
        val a = runCatching { p.positionAt(sat, obs, aos).azimuthDeg }.getOrDefault(0.0)
        val z = runCatching { p.positionAt(sat, obs, los).azimuthDeg }.getOrDefault(0.0)
        return Cote(aos, tca, los, elMax, a, azTca, z)
    }

    /** The uplink the Doppler is told for: a linear transponder's centre, else the first known uplink; 0 when none. */
    internal fun referenceMontante(em: List<Transmitter>): Long {
        val t = em.firstOrNull { it.uplinkLowHz != null && (it.uplinkHighHz ?: it.uplinkLowHz) != it.uplinkLowHz } ?: em.firstOrNull { it.uplinkLowHz != null }
        return t?.let { (it.uplinkLowHz!! + (it.uplinkHighHz ?: it.uplinkLowHz)) / 2 } ?: 0L
    }

    /** Window [f] with [lui] told in full; [emetteurs]: the satellite's known transmitters (none: an example frequency). */
    fun detail(p: PassPredictor, f: Fenetre, moi: Observer, lui: Correspondant, emetteurs: List<Transmitter>): Detail {
        val sat = f.sat
        val cm = cote(p, sat, moi, f.moi.aosEpochMs, f.moi.losEpochMs)
        val cl = cote(p, sat, lui.obs, f.lui.aosEpochMs, f.lui.losEpochMs)
        val com = cote(p, sat, moi, f.deMs, f.aMs, 5_000L)
        val comLui = cote(p, sat, lui.obs, f.deMs, f.aMs, 5_000L)
        val (ref, nom, exemple) = FichePlanning.referenceDescendante(emetteurs)
        val montee = referenceMontante(emetteurs)
        fun dop(n: String, t: Long): InstantDoppler {
            val rm = runCatching { p.positionAt(sat, moi, t).rangeRateKmS }.getOrDefault(0.0)
            val rl = runCatching { p.positionAt(sat, lui.obs, t).rangeRateKmS }.getOrDefault(0.0)
            return InstantDoppler(n, t, Doppler.downlink(ref, rm) - ref, Doppler.downlink(ref, rl) - ref, if (montee > 0) Doppler.uplink(montee, rm) - montee else 0L)
        }
        val instants = listOf(dop("début", f.deMs), dop("milieu", (f.deMs + f.aMs) / 2), dop("fin", f.aMs))
        fun ciel(o: Observer, a: Long, z: Long): List<DoubleArray> {
            val pas = maxOf(5_000L, (z - a) / 90); val l = ArrayList<DoubleArray>(); var t = a
            while (true) { val tt = minOf(t, z); runCatching { p.positionAt(sat, o, tt) }.getOrNull()?.let { l += doubleArrayOf(tt.toDouble(), it.azimuthDeg, it.elevationDeg) }; if (tt >= z) break; t += pas }
            return l
        }
        val courbe = ArrayList<LongArray>()
        run {
            val pas = maxOf(5_000L, f.dureeMs / 60); var t = f.deMs
            while (true) { val tt = minOf(t, f.aMs); runCatching { p.positionAt(sat, moi, tt) }.getOrNull()?.let { courbe += longArrayOf(tt, Doppler.downlink(ref, it.rangeRateKmS) - ref) }; if (tt >= f.aMs) break; t += pas }
        }
        return Detail(f, lui, cm, cl, com, com.elMax, comLui.elMax,
            fr.f4ioz.satcombo.sonde.Geo.distanceKm(moi.latDeg, moi.lonDeg, lui.obs.latDeg, lui.obs.lonDeg),
            ref, nom, exemple, montee, instants, PlanningDemo.resumeFrequences(emetteurs),
            ciel(moi, f.moi.aosEpochMs, f.moi.losEpochMs), ciel(lui.obs, f.lui.aosEpochMs, f.lui.losEpochMs), courbe)
    }

    // ------------------------------------------------------------ the Planning's sheet

    /**
     * The windows as the Planning's sheet ([FichePlanning]): each one a pass
     * of mine cut to the common window (its polar plot and Doppler are those
     * I will see while he does), the other station's side written on it.
     */
    fun fiche(p: PassPredictor, moi: Observer, lui: Correspondant, l: List<Fenetre>, emetteurs: Map<Int, List<Transmitter>>,
              zone: ZoneId, nowMs: Long, indicatif: String, locator: String, minElLui: Double = 0.0, note: String = "",
              periode: Pair<Long, Long>? = null): FichePlanning.Donnees {
        val distance = fr.f4ioz.satcombo.sonde.Geo.distanceKm(moi.latDeg, moi.lonDeg, lui.obs.latDeg, lui.obs.lonDeg)
        val court = HashMap<PlanningDemo.Creneau, String>(); val long = HashMap<PlanningDemo.Creneau, String>()
        val h = fmt("HH:mm", zone)
        val creneaux = l.map { f ->
            val com = cote(p, f.sat, moi, f.deMs, f.aMs, 5_000L)
            val comLui = cote(p, f.sat, lui.obs, f.deMs, f.aMs, 5_000L)
            val pass = f.moi.copy(aosEpochMs = f.deMs, losEpochMs = f.aMs, maxElevationDeg = com.elMax, aosAzimuthDeg = com.azAos, losAzimuthDeg = com.azLos,
                track = emptyList(), geoAosEpochMs = f.deMs, geoLosEpochMs = f.aMs)
            val c = PlanningDemo.Creneau(pass, com.tcaMs, emetteurs[f.catnum].orEmpty(), emptyList())
            court[c] = "lui ${comLui.elMax.roundToInt()}° · az ${comLui.azAos.roundToInt()}°→${comLui.azLos.roundToInt()}°"
            long[c] = lui.etiquette + " : az ${comLui.azAos.roundToInt()}° → ${comLui.azTca.roundToInt()}° → ${comLui.azLos.roundToInt()}°, " +
                "${comLui.elMax.roundToInt()}° max dans la fenêtre · son passage ${h.format(Instant.ofEpochMilli(f.lui.aosEpochMs))}–${h.format(Instant.ofEpochMilli(f.lui.losEpochMs))} " +
                "(${f.lui.maxElevationDeg.roundToInt()}° max) · le mien ${h.format(Instant.ofEpochMilli(f.moi.aosEpochMs))}–${h.format(Instant.ofEpochMilli(f.moi.losEpochMs))} (${f.moi.maxElevationDeg.roundToInt()}° max)"
            c
        }
        // The period searched when given (the sheet says it), else the windows' own span.
        val de = periode?.first ?: l.minOfOrNull { it.deMs } ?: nowMs
        val a = periode?.second?.let { PlanningDemo.finEffective(de, it) } ?: l.maxOfOrNull { it.aMs } ?: (nowMs + HEURES * 3_600_000L)
        val tles = l.map { it.sat }.distinctBy { it.catalogNumber }
        return FichePlanning.construit(p, moi, tles, creneaux, de, a, minElLui, zone, nowMs, indicatif, locator,
            sked = FichePlanning.Sked(lui.indicatif, lui.locator, distance, court, long, note.trim().take(300)))
    }

    // ------------------------------------------------------------ texts to share

    private fun fmt(motif: String, zone: ZoneId) = DateTimeFormatter.ofPattern(motif, Locale.FRANCE).withZone(zone)
    private fun i(ms: Long) = Instant.ofEpochMilli(ms)
    private fun mhz(hz: Long) = String.format(Locale.US, "%.3f", hz / 1e6)

    private fun ligne(f: Fenetre, zone: ZoneId, emetteurs: Map<Int, List<Transmitter>>, gras: Boolean): String {
        val jour = fmt("EEE d MMM", zone); val h = fmt("HH:mm", zone); val hu = fmt("HH:mm", ZoneOffset.UTC)
        val nom = if (gras) "*${f.satName}*" else f.satName
        val sb = StringBuilder("• ").append(nom).append(" — ").append(jour.format(i(f.deMs))).append(' ')
            .append(h.format(i(f.deMs))).append(" → ").append(h.format(i(f.aMs)))
            .append(" (").append(hu.format(i(f.deMs))).append("–").append(hu.format(i(f.aMs))).append(" UTC), ")
            .append(f.dureeMs / 60_000).append(" min · moi ").append(f.moi.maxElevationDeg.roundToInt()).append("° max, az ").append(f.azMoi.roundToInt())
            .append("° · lui ").append(f.lui.maxElevationDeg.roundToInt()).append("° max, az ").append(f.azLui.roundToInt()).append('°')
        emetteurs[f.catnum].orEmpty().takeIf { e -> e.any { it.downlinkLowHz != null } }?.let { sb.append(" · ↓").append(mhz(FichePlanning.referenceDescendante(it).first)).append(" MHz") }
        return sb.toString()
    }

    private fun tete(moiIndicatif: String, moiLocator: String, lui: Correspondant, distanceKm: Double?): String =
        listOf(listOf(moiIndicatif, moiLocator.takeIf { it.isNotBlank() }?.let { "($it)" } ?: "").filter { it.isNotBlank() }.joinToString(" "),
            "avec " + lui.etiquette + (distanceKm?.let { " · ${it.roundToInt()} km" } ?: "")).filter { it.isNotBlank() }.joinToString(" ")

    /** « Période : jeu. 3 déc. 2026 14:00 → ven. 4 déc. 02:00 » ("" without one). */
    fun libellePeriode(periode: Pair<Long, Long>?, zone: ZoneId): String = periode?.let { (de, a) ->
        val jh = fmt("EEE d MMM yyyy HH:mm", zone); val jh2 = fmt("EEE d MMM HH:mm", zone)
        "Période : " + jh.format(i(de)) + " → " + jh2.format(i(PlanningDemo.finEffective(de, a)))
    } ?: ""

    /** The text to hand over: every window, both sides, local and UTC hours, the note. */
    fun texte(l: List<Fenetre>, lui: Correspondant, zone: ZoneId, moiIndicatif: String, moiLocator: String, distanceKm: Double?,
              emetteurs: Map<Int, List<Transmitter>>, note: String = "", periode: Pair<Long, Long>? = null): String {
        val sb = StringBuilder("Skeds satellites — ").append(tete(moiIndicatif, moiLocator, lui, distanceKm)).append('\n')
        libellePeriode(periode, zone).takeIf { it.isNotEmpty() }?.let { sb.append(it).append('\n') }
        sb.append("Heures : ").append(FuseauPlanning.libelle(zone, l.firstOrNull()?.deMs ?: 0L)).append(", UTC entre parenthèses ; fenêtres où nous voyons tous deux le satellite.\n")
        if (note.isNotBlank()) sb.append("Note : ").append(note.trim()).append('\n')
        sb.append('\n')
        if (l.isEmpty()) sb.append("Aucune fenêtre commune.\n")
        l.forEach { sb.append(ligne(it, zone, emetteurs, false)).append('\n') }
        sb.append("\nCalculé avec SatMe-PC (prévisions sur éléments orbitaux, sans garantie).")
        return sb.toString()
    }

    /** For WhatsApp (its *bold*): the windows in time order, up to [max]. */
    fun texteWhatsApp(l: List<Fenetre>, lui: Correspondant, zone: ZoneId, moiIndicatif: String, moiLocator: String, distanceKm: Double?,
                      emetteurs: Map<Int, List<Transmitter>>, note: String = "", max: Int = 8, periode: Pair<Long, Long>? = null): String {
        val sb = StringBuilder("🛰️ *Skeds satellites* ").append(tete(moiIndicatif, moiLocator, lui, distanceKm)).append('\n')
        libellePeriode(periode, zone).takeIf { it.isNotEmpty() }?.let { sb.append(it).append('\n') }
        sb.append("Heures ").append(FuseauPlanning.libelle(zone, l.firstOrNull()?.deMs ?: 0L)).append('\n')
        if (note.isNotBlank()) sb.append(note.trim()).append('\n')
        sb.append('\n')
        l.take(max).forEach { sb.append(ligne(it, zone, emetteurs, true)).append('\n') }
        if (l.size > max) sb.append("… et ").append(l.size - max).append(" autre(s) dans la fiche.\n")
        if (l.isEmpty()) sb.append("Aucune fenêtre commune.\n")
        sb.append("\nCalculé avec SatMe-PC.")
        return sb.toString()
    }

    /** The post for X: at most [FichePlanning.LIMITE_X] characters, fewer windows when it does not fit. */
    fun texteX(l: List<Fenetre>, lui: Correspondant, zone: ZoneId, moiIndicatif: String): String {
        val jour = fmt("EEE d", zone); val h = fmt("HH:mm", zone)
        fun f(x: Fenetre) = x.satName.substringBefore(" (").take(14) + " " + jour.format(i(x.deMs)) + " " + h.format(i(x.deMs)) + "-" + h.format(i(x.aMs))
        val tete = "🛰️" + (moiIndicatif.takeIf { it.isNotBlank() }?.let { " $it" } ?: "") + " sked avec " + lui.etiquette + " (h " + zone.id + ") : "
        for (n in minOf(4, l.size) downTo 0) {
            val corps = l.take(n).joinToString(" · ") { f(it) }.ifEmpty { "aucune fenêtre commune" }
            for (q in listOf(" #radioamateur #satellite", " SatMe-PC", "")) {
                val t = tete + corps + q
                if (t.length <= FichePlanning.LIMITE_X) return t
            }
        }
        return tete.take(FichePlanning.LIMITE_X)
    }

    // ------------------------------------------------------------ calendar

    /** The stable id of a sked's event: the same window exported twice updates it. */
    fun uid(f: Fenetre, lui: Correspondant): String = "satme-sked-" + f.catnum + "-" + (f.deMs / 600_000L) + "-" + lui.locator + "@f4ioz.fr"

    /** The windows as an iCalendar file ([CalendrierPassages]' escaping and folding): one event each, a reminder 10 min before. */
    fun ics(l: List<Fenetre>, lui: Correspondant, nowMs: Long, note: String = "", avanceMin: Int = 10): String {
        val horo = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.US).withZone(ZoneOffset.UTC)
        val hu = DateTimeFormatter.ofPattern("HH:mm", Locale.US).withZone(ZoneOffset.UTC)
        val c = CalendrierPassages
        val out = ArrayList<String>()
        out += "BEGIN:VCALENDAR"; out += "VERSION:2.0"; out += "PRODID:-//F4IOZ//SatMe//FR"; out += "CALSCALE:GREGORIAN"; out += "METHOD:PUBLISH"
        for (f in l) {
            val desc = "Sked avec " + lui.etiquette + " sur " + f.satName + "\n" +
                "Fenêtre commune " + hu.format(i(f.deMs)) + "–" + hu.format(i(f.aMs)) + " UTC (" + f.dureeMs / 60_000 + " min)\n" +
                "Moi : " + f.moi.maxElevationDeg.roundToInt() + "° max, az " + f.azMoi.roundToInt() + "° au milieu\n" +
                "Lui : " + f.lui.maxElevationDeg.roundToInt() + "° max, az " + f.azLui.roundToInt() + "° au milieu" +
                (if (note.isNotBlank()) "\n" + note.trim() else "")
            out += "BEGIN:VEVENT"
            out += "UID:" + uid(f, lui)
            out += "DTSTAMP:" + horo.format(i(nowMs))
            out += "DTSTART:" + horo.format(i(f.deMs))
            out += "DTEND:" + horo.format(i(f.aMs))
            out += "SUMMARY:" + c.texte("Sked " + lui.etiquette + " · " + f.satName)
            out += "DESCRIPTION:" + c.texte(desc)
            out += "CATEGORIES:" + c.texte("SatMe,Sked")
            if (avanceMin > 0) { out += "BEGIN:VALARM"; out += "ACTION:DISPLAY"; out += "DESCRIPTION:" + c.texte("Sked " + lui.etiquette); out += "TRIGGER:-PT${avanceMin}M"; out += "END:VALARM" }
            out += "END:VEVENT"
        }
        out += "END:VCALENDAR"
        return out.joinToString("") { c.plie(it) + "\r\n" }
    }

    /** The file name offered for the calendar. */
    fun nomFichier(lui: Correspondant, nowMs: Long): String =
        "satme-skeds-" + lui.locator + "-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.US).withZone(ZoneOffset.UTC).format(i(nowMs))
}

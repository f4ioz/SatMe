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
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The demo planning: every pass of the chosen satellites over my station
 * between two instants, above a minimum elevation, in time order, with the
 * overlaps between satellites flagged and the modes and frequencies known —
 * and the same as a text to hand over (as the sked's output). Pure
 * calculation on the elements already held: no network, nothing sent.
 */
object PlanningDemo {

    /**
     * The longest window computed (days): the cost grows with it, and so does the
     * elements' age at the far end ([FichePlanning] warns about it).
     */
    const val JOURS_MAX = 30

    /** The end of the window really computed for [deMs]..[aMs]. */
    fun finEffective(deMs: Long, aMs: Long): Long = minOf(aMs, deMs + JOURS_MAX * 86_400_000L)
    /** The most satellites computed in one go. */
    const val SATS_MAX = 80

    /** One pass of the planning. [tcaMs]: the instant of maximum elevation. [chevauche]: the other passes sharing time with it. */
    class Creneau(val pass: SatPass, val tcaMs: Long, val emetteurs: List<Transmitter>, val chevauche: List<Chevauchement>) {
        val satName get() = pass.satName
        val catnum get() = pass.catalogNumber
    }

    /** Another pass at the same time: who, and for how long (ms). */
    class Chevauchement(val satName: String, val deMs: Long, val aMs: Long)

    /**
     * The passes of [sats] over [obs] that overlap [deMs]..[aMs] (a pass under
     * way at the start counts, one ending after the end too), above
     * [minElDeg] at their highest, sorted by AOS. Geostationary satellites,
     * which have no passes, are left out; so are the elements too old to use.
     * [emetteurs]: each satellite's transmitters (live ones with a frequency
     * are kept), by catalogue number.
     */
    fun calcule(p: PassPredictor, obs: Observer, sats: List<TleEntry>, deMs: Long, aMs: Long, minElDeg: Double,
                emetteurs: Map<Int, List<Transmitter>> = emptyMap(), masque: MasqueHorizon? = null): List<Creneau> {
        if (aMs <= deMs) return emptyList()
        val fin = finEffective(deMs, aMs)
        // A pass begun before the window is found from a little earlier.
        val depart = deMs - 30 * 60_000L
        val heures = ((fin - depart + 3_599_999L) / 3_600_000L).toInt().coerceAtLeast(1)
        val brut = sats.distinct().take(SATS_MAX).filter { (it.toursParJour ?: 15.0) >= 2.0 }.flatMap { s ->
            if (!PassPredictor.elementsUtilisables(s)) emptyList()
            else runCatching { p.upcomingPasses(s, obs, depart, heures, minElDeg, masque) }.getOrDefault(emptyList())
        }.filter { it.losEpochMs > deMs && it.aosEpochMs < fin && it.maxElevationDeg >= minElDeg }
            .sortedWith(compareBy({ it.aosEpochMs }, { it.satName }))
        return brut.map { x ->
            Creneau(x, instantMax(p, sats.first { it.catalogNumber == x.catalogNumber }, obs, x), utiles(emetteurs[x.catalogNumber]),
                brut.filter { y -> y !== x && y.aosEpochMs < x.losEpochMs && y.losEpochMs > x.aosEpochMs }
                    .map { y -> Chevauchement(y.satName, maxOf(x.aosEpochMs, y.aosEpochMs), minOf(x.losEpochMs, y.losEpochMs)) })
        }
    }

    /** The live transmitters with a frequency. */
    private fun utiles(l: List<Transmitter>?): List<Transmitter> =
        l.orEmpty().filter { it.alive && (it.downlinkLowHz != null || it.uplinkLowHz != null) }

    /** The instant of the pass's highest point, looked for every 10 s. */
    private fun instantMax(p: PassPredictor, s: TleEntry, obs: Observer, x: SatPass): Long {
        var meilleur = (x.aosEpochMs + x.losEpochMs) / 2; var el = -90.0
        var t = x.aosEpochMs
        while (t <= x.losEpochMs) {
            val e = runCatching { p.positionAt(s, obs, t).elevationDeg }.getOrNull()
            if (e != null && e > el) { el = e; meilleur = t }
            t += 10_000L
        }
        return meilleur
    }

    // ------------------------------------------------------------------ text

    private fun mhz(hz: Long): String = String.format(Locale.US, "%.4f", hz / 1e6).trimEnd('0').trimEnd('.')

    private fun plage(a: Long?, b: Long?): String? = when {
        a == null -> null
        b == null || b == a -> mhz(a)
        else -> mhz(a) + "-" + mhz(b)
    }

    /** « FM ↓145.8 ↑145.99 MHz » for a transmitter (the mode is left out for a linear transponder, which relays any). */
    fun frequences(t: Transmitter): String {
        val mode = if (t.modeSignifiant) t.mode?.takeIf { it.isNotBlank() } else "linéaire" + if (t.invert) " inversé" else ""
        val d = plage(t.downlinkLowHz, t.downlinkHighHz)?.let { "↓$it" }
        val u = plage(t.uplinkLowHz, t.uplinkHighHz)?.let { "↑$it" }
        val f = listOfNotNull(d, u).joinToString(" ")
        // A linear transponder is tuned from its centre: the Doppler is worked for that frequency, which is said here.
        val centre = t.downlinkLowHz?.takeIf { t.downlinkHighHz != null && t.downlinkHighHz != it }?.let { " (centre ↓" + mhz((it + t.downlinkHighHz!!) / 2) + ")" }.orEmpty()
        return (listOfNotNull(mode, f.takeIf { it.isNotEmpty() }.let { it?.plus(" MHz") }).joinToString(" ")).trim() + centre
    }

    /** Up to [max] transmitters of a pass, one line each, without repeats. */
    fun resumeFrequences(l: List<Transmitter>, max: Int = 3): List<String> =
        l.map { frequences(it) }.filter { it.isNotEmpty() }.distinct().take(max)

    private fun fmt(motif: String, zone: ZoneId) = DateTimeFormatter.ofPattern(motif, Locale.FRANCE).withZone(zone)

    /**
     * The planning as a text to share or print: the window in the local zone
     * and in UTC, the choices made, then each pass (local and UTC times,
     * duration, highest elevation, azimuths, overlaps, modes and frequencies).
     */
    fun texte(l: List<Creneau>, deMs: Long, aMs: Long, minElDeg: Double, noms: List<String>, zone: ZoneId,
              indicatif: String = "", locator: String = "", lieuNom: String = "", lieuAutre: Boolean = false): String {
        val jour = fmt("EEE d MMM yyyy HH:mm", zone); val h = fmt("HH:mm", zone); val hs = fmt("HH:mm:ss", zone)
        val ju = fmt("d MMM yyyy HH:mm", ZoneOffset.UTC); val hu = fmt("HH:mm", ZoneOffset.UTC); val hsu = fmt("HH:mm:ss", ZoneOffset.UTC)
        fun i(ms: Long) = Instant.ofEpochMilli(ms)
        fun dh(ms: Long) = hs.format(i(ms))
        fun du(ms: Long) = hsu.format(i(ms))
        val sb = StringBuilder()
        sb.append("PLANNING DE PASSAGES SATELLITES").append(listOf(indicatif, locator.takeIf { it.isNotBlank() }?.let { "Lieu : " + LieuPlanning.etiquette(lieuNom, it) }.orEmpty()).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.joinToString(" · ", " — ") ?: "").append('\n')
        if (lieuAutre) sb.append("ATTENTION : lieu différent de la station habituelle, passages calculés pour ").append(LieuPlanning.etiquette(lieuNom, locator)).append('\n')
        sb.append("Du ").append(jour.format(i(deMs))).append(" au ").append(jour.format(i(aMs))).append(" (").append(FuseauPlanning.libelle(zone, deMs)).append(")\n")
        sb.append("Soit ").append(ju.format(i(deMs))).append(" → ").append(ju.format(i(aMs))).append(" UTC\n")
        sb.append("Élévation minimale ").append(minElDeg.roundToInt()).append("° · ").append(noms.size).append(" satellite(s) : ").append(noms.sorted().joinToString(", ")).append('\n')
        sb.append(l.size).append(" passage(s)\n")
        l.forEachIndexed { k, c ->
            val x = c.pass
            sb.append('\n').append(k + 1).append(". ").append(c.satName).append('\n')
            sb.append("   ").append(h.format(i(x.aosEpochMs))).append(" → ").append(h.format(i(x.losEpochMs)))
                .append(" ").append(zone.id).append("   (").append(hu.format(i(x.aosEpochMs))).append(" → ").append(hu.format(i(x.losEpochMs))).append(" UTC)\n")
            sb.append("   AOS ").append(dh(x.aosEpochMs)).append(" · max ").append(dh(c.tcaMs)).append(" · LOS ").append(dh(x.losEpochMs))
                .append("   [UTC ").append(du(x.aosEpochMs)).append(" · ").append(du(c.tcaMs)).append(" · ").append(du(x.losEpochMs)).append("]\n")
            val s = (x.losEpochMs - x.aosEpochMs) / 1000
            sb.append("   Durée ").append(s / 60).append(" min ").append(String.format(Locale.US, "%02d", s % 60)).append(" s · élévation max ").append(x.maxElevationDeg.roundToInt())
                .append("° · azimut ").append(x.aosAzimuthDeg.roundToInt()).append("° → ").append(x.losAzimuthDeg.roundToInt()).append("°\n")
            val f = resumeFrequences(c.emetteurs)
            if (f.isNotEmpty()) sb.append("   ").append(f.joinToString(" | ")).append('\n')
            if (c.chevauche.isNotEmpty()) sb.append("   Chevauche : ").append(c.chevauche.joinToString(", ") { it.satName + " (" + h.format(i(it.deMs)) + "-" + h.format(i(it.aMs)) + ")" }).append('\n')
        }
        sb.append("\nCalculé par SatMe sur les éléments orbitaux disponibles (précision en baisse avec leur âge). AOS/LOS : apparition et disparition à l'horizon.\n")
        return sb.toString()
    }
}

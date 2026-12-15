/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.PrereglageFt
import fr.f4ioz.satcombo.data.Transmitter

/**
 * Where the downlink sits in the passband of a linear transponder, as a bar: the band in the middle, a margin of out-of-band on each
 * side, the zone (in band / near an edge / out of band), the uplink it goes with, and the FT4/FT8 points and the CW beacons that
 * lie in or next to the band.
 *
 * Everything is in the **satellite's frame** (no Doppler). The band's edges come from the catalogue's transmitters only: with no
 * edges (not a transponder, a zero width) there is **no bar** — nothing is guessed. Pure computation, nothing is sent anywhere.
 */
object IndicateurBande {

    /** Share of the bar given to each out-of-band margin (the band itself takes the rest). */
    const val MARGE = 0.12
    /** Share of the bar taken by the band. */
    const val BANDE = 1.0 - 2 * MARGE
    /** « Near an edge »: within this share of the band's width of either edge. */
    const val PRES_BORD = 0.05
    /** The width drawn for an FT4/FT8 point, Hz. */
    const val LARGEUR_POINT_HZ = 2_500L

    enum class Zone { DANS_LA_BANDE, PRES_DU_BORD, HORS_BANDE }

    /** A point in or beside the band: [position] on the bar (0..1), [largeur] its drawn width on the bar (null: a thin tick, a beacon). */
    data class Point(val libelle: String, val hz: Long, val position: Double, val largeur: Double?, val balise: Boolean)

    data class Etat(
        val basHz: Long, val hautHz: Long, val monteeBasHz: Long?, val monteeHautHz: Long?,
        val descenteHz: Long, val monteeHz: Long?, val inverse: Boolean,
        /** Where the downlink is on the whole bar, 0..1, kept 2 % from the ends so that the marker stays visible. */
        val position: Double, val zone: Zone,
        /** Downlink minus the band's centre, Hz. */
        val ecartCentreHz: Long,
        /** How far past the nearest edge, Hz, 0 when in the band. */
        val horsBandeHz: Long,
        val points: List<Point>,
    ) { val largeurHz: Long get() = hautHz - basHz }

    /**
     * The band [emetteur] gives, or null. A linear transponder gives its own; an FT4/FT8 preset gives that of the linear transponder
     * it lies in ([PrereglageFt.transpondeurDe]); anything else (FM, beacon, packet) none.
     */
    fun transpondeur(emetteur: Transmitter?, emetteurs: List<Transmitter>): Transmitter? {
        val t = emetteur ?: return null
        val bande = if (t.type == PrereglageFt.TYPE) PrereglageFt.transpondeurDe(t, emetteurs) else t.takeIf { it.isTransponder }
        val b = bande?.downlinkLowHz ?: return null
        val h = bande.downlinkHighHz ?: return null
        return bande.takeIf { h > b }
    }

    /**
     * The bar for the downlink [descenteSatHz] (satellite frame), or null when the edges are not known or the frequency is not.
     * [emetteurs] are all the satellite's transmitters, from which the FT4/FT8 points and the beacons are taken.
     */
    fun calcule(emetteur: Transmitter?, emetteurs: List<Transmitter>, descenteSatHz: Long?): Etat? {
        if (descenteSatHz == null || descenteSatHz <= 0L) return null
        val t = transpondeur(emetteur, emetteurs) ?: return null
        val bas = t.downlinkLowHz!!; val haut = t.downlinkHighHz!!
        val largeur = (haut - bas).toDouble()
        val position = (MARGE + (descenteSatHz - bas) / largeur * BANDE).coerceIn(0.02, 0.98)
        val bord = largeur * PRES_BORD
        val (zone, hors) = when {
            descenteSatHz < bas -> Zone.HORS_BANDE to bas - descenteSatHz
            descenteSatHz > haut -> Zone.HORS_BANDE to descenteSatHz - haut
            descenteSatHz - bas < bord || haut - descenteSatHz < bord -> Zone.PRES_DU_BORD to 0L
            else -> Zone.DANS_LA_BANDE to 0L
        }
        val marge = (largeur * MARGE / BANDE).toLong()
        val points = emetteurs.mapNotNull { x ->
            if (x === t) return@mapNotNull null
            val hz = x.downlinkLowHz ?: return@mapNotNull null
            if (hz < bas - marge || hz > haut + marge) return@mapNotNull null
            val numerique = estNumerique(x)
            val balise = !numerique && estBalise(x)
            if (!numerique && !balise) return@mapNotNull null
            val p = MARGE + (hz - bas) / largeur * BANDE
            if (p < 0.02 || p > 0.98) return@mapNotNull null
            Point(x.description, hz, p, if (numerique) (LARGEUR_POINT_HZ / largeur * BANDE).coerceIn(0.015, 0.20) else null, balise)
        }.sortedBy { it.hz }
        val montee = if (t.uplinkLowHz != null) {
            val ulB = t.uplinkLowHz; val ulH = t.uplinkHighHz ?: ulB
            val part = (descenteSatHz - bas) / largeur
            if (t.invert) ulH - Math.round(part * (ulH - ulB)) else ulB + Math.round(part * (ulH - ulB))
        } else null
        return Etat(bas, haut, t.uplinkLowHz, t.uplinkHighHz ?: t.uplinkLowHz, descenteSatHz, montee, t.invert, position, zone,
            descenteSatHz - (bas + haut) / 2, hors, points)
    }

    /** An FT4/FT8 point (a preset, or a catalogue entry that says so): a narrow watering hole, not a slice of the transponder. */
    private fun estNumerique(x: Transmitter): Boolean = !x.isTransponder &&
        listOf(x.description, x.mode.orEmpty(), x.type).any { it.contains("FT4", true) || it.contains("FT8", true) }

    /** A CW beacon: the catalogue says CW or beacon on an entry that is not a transponder. */
    private fun estBalise(x: Transmitter): Boolean = !x.isTransponder && x.type != PrereglageFt.TYPE &&
        (x.mode.orEmpty().contains("CW", true) || x.description.contains("beacon", true) || x.description.contains("balise", true) ||
            x.type.contains("beacon", true))
}

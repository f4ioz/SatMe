/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The Doppler spread of an EME echo and the libration that makes it. The Moon always shows nearly the same face, but seen from a
 * station it turns a little against the line of sight: the spin of the Moon, minus how fast the line of sight itself sweeps (the
 * Moon's orbit, and above all the station carried round by the Earth's rotation). A point of the disc at distance ρ from the centre
 * then moves along the line of sight at about ω·ρ, so the echo is smeared over a band proportional to the frequency (J. Taylor K1JT,
 * « Doppler Spread in EME », WSJT documentation, 2010: the spread grows with the frequency and follows the Moon's apparent libration rate).
 *
 * Here it is worked out from the geometry, not copied from a table: with [d] the vector from the station to the Moon centre,
 * [v] its rate of change, the line of sight turns at Ω = (d × v) / |d|², the Moon spins at ω_s along its own axis, and the apparent
 * rotation is ω = ω_s − Ω. Only the part across the line of sight smears the echo: [tauxRadS] is its size. Limb to limb a monostatic echo
 * is spread over 4 f R ω / c ([largeurHz]); between two stations (the DX's signal heard here) it is 2 f R |ω₁ + ω₂| / c, and the
 * difference |ω₁ − ω₂| is the « relative libration rate » of the pair.
 *
 * Accuracy: the Moon's position is [Lune]'s (0.3°), so rates are good to a few percent; the spin axis is the Moon's mean one (1.54°
 * from the ecliptic pole, on the side opposite the orbit's pole). This is a planning aid, not WSJT-X's own « Width », to which it is close
 * in size but not identical to the last hertz.
 */
object EmeLibration {
    /** The Moon's mean radius (m). */
    const val RAYON_LUNE_M = 1_737_400.0
    private const val C_M_S = 299_792_458.0
    /** The Moon's spin rate: one turn per sidereal month (rad/s). */
    const val SPIN_RAD_S = 2 * PI / (27.321661 * 86_400.0)
    private const val RT_M = 6_378_137.0

    private fun r(d: Double) = Math.toRadians(d)

    /** The Moon's spin axis in the equatorial frame of date (unit vector). */
    private fun axeDeSpin(ms: Long): DoubleArray {
        val t = Lune.siecles(ms)
        // Ascending node of the lunar orbit on the ecliptic (degrees): the spin axis leans 1.5424° from the ecliptic pole toward node + 90°.
        val noeud = 125.04452 - 1934.136261 * t
        val lam = r(noeud + 90.0); val th = r(1.5424)
        val x = sin(th) * cos(lam); val y = sin(th) * sin(lam); val z = cos(th)
        val eps = r(23.439 - 0.013 * t)
        return doubleArrayOf(x, y * cos(eps) - z * sin(eps), y * sin(eps) + z * cos(eps))
    }

    /** Vector from the station to the Moon, in Earth radii, equatorial frame of date. */
    private fun versLaLune(lat: Double, lon: Double, altM: Double, ms: Long): DoubleArray {
        val e = Lune.equatoriale(ms)
        val ra = r(e[0]); val de = r(e[1]); val rm = e[2]
        val th = r(Lune.tsmg(ms) + lon); val ph = r(lat); val rs = 1.0 + altM / RT_M
        return doubleArrayOf(rm * cos(de) * cos(ra) - rs * cos(ph) * cos(th), rm * cos(de) * sin(ra) - rs * cos(ph) * sin(th), rm * sin(de) - rs * sin(ph))
    }

    private fun croix(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    private fun norme(a: DoubleArray) = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
    /** The length of a vector (rad/s for a rotation). */
    fun norme3(a: DoubleArray): Double = norme(a)
    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    /**
     * The Moon's apparent rotation seen from the station, across the line of sight (rad/s, equatorial frame of date): spin minus the turn
     * of the line of sight, the part along the line of sight dropped (it does not smear the echo).
     */
    fun rotationApparente(lat: Double, lon: Double, altM: Double, ms: Long): DoubleArray {
        val dt = 30_000L
        val d = versLaLune(lat, lon, altM, ms)
        val a = versLaLune(lat, lon, altM, ms - dt); val b = versLaLune(lat, lon, altM, ms + dt)
        val v = DoubleArray(3) { (b[it] - a[it]) / (2.0 * dt / 1000.0) }
        val n2 = dot(d, d)
        val dv = croix(d, v)
        val omegaLos = DoubleArray(3) { dv[it] / n2 }
        val s = axeDeSpin(ms)
        val w = DoubleArray(3) { SPIN_RAD_S * s[it] - omegaLos[it] }
        val u = DoubleArray(3) { d[it] / norme(d) }
        val l = dot(w, u)
        return DoubleArray(3) { w[it] - l * u[it] }
    }

    /** The apparent libration rate at a station (rad/s): the size of [rotationApparente]. */
    fun tauxRadS(lat: Double, lon: Double, altM: Double, ms: Long): Double = norme(rotationApparente(lat, lon, altM, ms))

    /** In arcseconds per second, the unit the page tells it in. */
    fun tauxArcsecS(tauxRadS: Double): Double = Math.toDegrees(tauxRadS) * 3600.0

    /** Limb-to-limb Doppler spread (Hz) of an echo at [fMHz] for an apparent rotation [omegaRadS]: 4 f R ω / c. */
    fun largeurHz(fMHz: Double, omegaRadS: Double): Double = 4.0 * fMHz * 1e6 * RAYON_LUNE_M * omegaRadS / C_M_S

    /** Spread (Hz) of the signal of one station heard by the other: 2 f R |ω₁ + ω₂| / c. */
    fun largeurPaireHz(fMHz: Double, w1: DoubleArray, w2: DoubleArray): Double =
        2.0 * fMHz * 1e6 * RAYON_LUNE_M * norme(doubleArrayOf(w1[0] + w2[0], w1[1] + w2[1], w1[2] + w2[2])) / C_M_S

    /** The relative libration rate of two stations (rad/s): |ω₁ − ω₂|, 0 for the same place. */
    fun relatifRadS(w1: DoubleArray, w2: DoubleArray): Double = abs(norme(doubleArrayOf(w1[0] - w2[0], w1[1] - w2[1], w1[2] - w2[2])))
}

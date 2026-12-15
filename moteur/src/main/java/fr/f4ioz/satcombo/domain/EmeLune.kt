/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/**
 * The Moon for an EME (Earth-Moon-Earth) station: where it is, how far, what the echo costs, the two-way Doppler,
 * how close the Sun is (its noise), the windows when it is up, the perigees and the phases.
 *
 * Positions come from [Lune] (low precision, 0.3°: a dish of a few metres at 1.3 GHz and below, a first alignment
 * above). Nothing here moves a rotor or keys a transmitter: it is a calculation.
 *
 * The « dégradation » is the extra path loss against the Moon at perigee, as the EME world quotes it: the echo
 * power goes as the fourth power of the distance (the signal goes there and back, each way a square law), so
 * 40·log10(distance / perigee distance), 0 dB at perigee and about 2.4 dB at apogee.
 */
object EmeLune {
    /** The reference distance (km): the closest the Moon comes. */
    const val PERIGEE_KM = 356_400.0
    private const val C_KM_S = 299_792.458

    /** The Moon at one time, seen from the station. */
    data class Point(
        val t: Long,
        val az: Double,
        /** Apparent elevation (refraction included). */
        val el: Double,
        val distKm: Double,
        val degradeDb: Double,
        /** Two-way Doppler of the echo at the chosen frequency (Hz): negative when the Moon recedes. */
        val dopplerHz: Double,
        /** Declination (degrees): the higher it is, the longer it stays up at the northern stations. */
        val decDeg: Double,
        /** Angle between the Moon and the Sun in the sky (degrees): near 0 the Sun's noise swamps an echo. */
        val sepSoleilDeg: Double,
        val soleilAz: Double,
        val soleilEl: Double,
        /** Lit fraction of the disc, 0 to 1. */
        val illumination: Double,
    )

    /** One window when the Moon is up (above [elMin]). */
    data class Fenetre(val debut: Long, val fin: Long, val elMax: Double, val tElMax: Long, val degradeDb: Double,
                       val sepSoleilDeg: Double, val illumination: Double)

    /** A perigee, an apogee or a phase, with its time (and the distance for the first two). */
    data class Evenement(val t: Long, val genre: String, val distKm: Double = 0.0)

    fun degrade(distKm: Double): Double = 40 * log10(distKm / PERIGEE_KM)

    /** Round-trip delay of the echo (s): twice the distance at the speed of light, about 2.5 s. */
    fun delaiEcho(distKm: Double): Double = 2 * distKm / C_KM_S

    /**
     * The parallactic angle (degrees) of the Moon at a station: how the sky's vertical is turned against the Moon's own
     * reference at that place. Two stations looking at the Moon see a linear polarisation turned against each other by the
     * difference of their angles (the geometric part of the « spatial offset »; Faraday rotation comes on top and is not computed).
     */
    fun parallactique(lat: Double, lon: Double, ms: Long): Double {
        val eq = Lune.equatoriale(ms)
        val h = Math.toRadians(Lune.tsmg(ms) + lon - eq[0]); val dec = Math.toRadians(eq[1]); val phi = Math.toRadians(lat)
        return Math.toDegrees(kotlin.math.atan2(sin(h), kotlin.math.tan(phi) * cos(dec) - sin(dec) * cos(h)))
    }

    /** The turn of one station's linear polarisation against the other's (degrees, −90 to +90) and the loss it costs (dB) when both stay fixed. */
    fun decalagePolarisation(lat1: Double, lon1: Double, lat2: Double, lon2: Double, ms: Long): Pair<Double, Double> {
        var d = parallactique(lat1, lon1, ms) - parallactique(lat2, lon2, ms)
        d = ((d % 180.0) + 270.0) % 180.0 - 90.0
        val perte = -20 * log10(kotlin.math.max(abs(cos(Math.toRadians(d))), 0.01))
        return d to perte
    }

    /** A window when the Moon is up at both stations. */
    data class FenetreCommune(val debut: Long, val fin: Long, val tPic: Long, val elMoi: Double, val elDx: Double, val degradeDb: Double, val decalageDeg: Double, val perteDb: Double)

    /** The windows over [jours] days when the Moon is at least [elMin] above both horizons (the mutual window of an EME schedule). */
    fun fenetresCommunes(lat: Double, lon: Double, altM: Double, latDx: Double, lonDx: Double, debut: Long, jours: Int, elMin: Double, pasMs: Long = 300_000L): List<FenetreCommune> {
        val out = ArrayList<FenetreCommune>()
        var t0 = -1L; var tPic = 0L; var pic = -999.0; var elA = 0.0; var elB = 0.0
        fun ferme(fin: Long) {
            if (t0 < 0) return
            val p = point(lat, lon, altM, tPic, 144.0)
            val (dpol, perte) = decalagePolarisation(lat, lon, latDx, lonDx, tPic)
            out += FenetreCommune(t0, fin, tPic, elA, elB, p.degradeDb, dpol, perte); t0 = -1L; pic = -999.0
        }
        var t = debut
        val fin = debut + jours * 86_400_000L
        while (t <= fin) {
            val a = Lune.azElDistance(lat, lon, altM, t); val b = Lune.azElDistance(latDx, lonDx, 0.0, t)
            val ea = a[1] + Astres.refraction(a[1]); val eb = b[1] + Astres.refraction(b[1])
            if (ea >= elMin && eb >= elMin) {
                if (t0 < 0) t0 = t
                val m = minOf(ea, eb)
                if (m > pic) { pic = m; tPic = t; elA = ea; elB = eb }
            } else ferme(t - pasMs)
            t += pasMs
        }
        ferme(fin)
        return out
    }

    /**
     * Where the Moon is overhead at [ms] and how far around that point it is seen: latitude, longitude (degrees, −180 to 180) of
     * the sublunar point, and the angular radius (degrees, about 89°) of the cap of the Earth that has the Moon's centre above the
     * geometric horizon: acos(R / distance), the Moon being close enough that it is not quite a half Earth.
     */
    fun sousLunaire(ms: Long): DoubleArray {
        val e = Lune.equatoriale(ms)
        val lon = (((e[0] - Lune.tsmg(ms)) % 360.0) + 540.0) % 360.0 - 180.0
        return doubleArrayOf(e[1], lon, Math.toDegrees(acos(1.0 / e[2])))
    }

    /** Two-way Doppler (Hz) for a range rate [vitesseKmS] (positive when receding) at [fMHz]. */
    fun doppler(vitesseKmS: Double, fMHz: Double): Double = -2.0 * fMHz * 1e6 * vitesseKmS / C_KM_S

    /** Geocentric longitude of the Sun (degrees), a few hundredths of a degree. */
    private fun longitudeSoleil(ms: Long): Double {
        val d = ms / 86_400_000.0 + 2_440_587.5 - 2_451_545.0
        val g = Math.toRadians((357.528 + 0.9856003 * d) % 360.0)
        val l = 280.460 + 0.9856474 * d + 1.915 * sin(g) + 0.020 * sin(2 * g)
        return ((l % 360.0) + 360.0) % 360.0
    }

    /** Moon minus Sun, geocentric ecliptic longitude (degrees, 0 at new Moon, 180 at full). */
    fun elongation(ms: Long): Double = (((Lune.ecliptique(ms)[0] - longitudeSoleil(ms)) % 360.0) + 360.0) % 360.0

    fun illumination(ms: Long): Double = (1 - cos(Math.toRadians(elongation(ms)))) / 2

    private fun separation(az1: Double, el1: Double, az2: Double, el2: Double): Double {
        val a = Math.toRadians(el1); val b = Math.toRadians(el2); val d = Math.toRadians(az1 - az2)
        return Math.toDegrees(acos((sin(a) * sin(b) + cos(a) * cos(b) * cos(d)).coerceIn(-1.0, 1.0)))
    }

    fun point(lat: Double, lon: Double, altM: Double, ms: Long, fMHz: Double): Point {
        val m = Lune.azElDistance(lat, lon, altM, ms)
        val el = m[1] + Astres.refraction(m[1])
        // The range rate from the distance half a minute either side.
        val avant = Lune.azElDistance(lat, lon, altM, ms - 30_000)[2]
        val apres = Lune.azElDistance(lat, lon, altM, ms + 30_000)[2]
        val sol = BruitSolaire.soleil(lat, lon, ms)
        return Point(ms, m[0], el, m[2], degrade(m[2]), doppler((apres - avant) / 60.0, fMHz), Lune.equatoriale(ms)[1],
            separation(m[0], el, sol.first, sol.second), sol.first, sol.second, illumination(ms))
    }

    /** Sagittarius A* (the galactic centre's radio source), J2000: right ascension 17h45m40.04s, declination −29°00′28.1″ (degrees). */
    const val SGR_A_RA_J2000 = 266.41684
    const val SGR_A_DEC_J2000 = -29.00781

    /** Sagittarius A* carried to the equator and equinox of date by the precession (IAU 1976), as right ascension and declination (degrees). */
    fun sgrAAuJour(ms: Long): Pair<Double, Double> {
        val t = Lune.siecles(ms)
        val zeta = Math.toRadians((2306.2181 * t + 0.30188 * t * t) / 3600.0)
        val z = Math.toRadians((2306.2181 * t + 1.09468 * t * t) / 3600.0)
        val theta = Math.toRadians((2004.3109 * t - 0.42665 * t * t) / 3600.0)
        val a0 = Math.toRadians(SGR_A_RA_J2000); val d0 = Math.toRadians(SGR_A_DEC_J2000)
        val a = cos(d0) * sin(a0 + zeta)
        val b = cos(theta) * cos(d0) * cos(a0 + zeta) - sin(theta) * sin(d0)
        val c = sin(theta) * cos(d0) * cos(a0 + zeta) + cos(theta) * sin(d0)
        return (((Math.toDegrees(kotlin.math.atan2(a, b) + z)) % 360.0 + 360.0) % 360.0) to Math.toDegrees(kotlin.math.asin(c.coerceIn(-1.0, 1.0)))
    }

    /**
     * Angle (degrees) between the Moon seen from the station and Sagittarius A*, the strongest part of the galactic noise below 1 GHz:
     * the Moon's own parallax is kept (it is about a degree), the radio source being at infinity.
     */
    fun sepSgrA(lat: Double, lon: Double, altM: Double, ms: Long): Double {
        val e = Lune.equatoriale(ms)
        val ra = Math.toRadians(e[0]); val de = Math.toRadians(e[1]); val rm = e[2]
        val th = Math.toRadians(Lune.tsmg(ms) + lon); val ph = Math.toRadians(lat); val rs = 1.0 + altM / 6_378_137.0
        val mx = rm * cos(de) * cos(ra) - rs * cos(ph) * cos(th)
        val my = rm * cos(de) * sin(ra) - rs * cos(ph) * sin(th)
        val mz = rm * sin(de) - rs * sin(ph)
        val n = Math.sqrt(mx * mx + my * my + mz * mz)
        val (sa, sd) = sgrAAuJour(ms)
        val sx = cos(Math.toRadians(sd)) * cos(Math.toRadians(sa)); val sy = cos(Math.toRadians(sd)) * sin(Math.toRadians(sa)); val sz = sin(Math.toRadians(sd))
        return Math.toDegrees(acos(((mx * sx + my * sy + mz * sz) / n).coerceIn(-1.0, 1.0)))
    }

    fun serie(lat: Double, lon: Double, altM: Double, debut: Long, fin: Long, pasMs: Long, fMHz: Double): List<Point> {
        val l = ArrayList<Point>()
        var t = debut
        while (t <= fin) { l += point(lat, lon, altM, t, fMHz); t += pasMs }
        return l
    }

    /** The windows from [debut] over [jours] days when the elevation is at least [elMin], sampled every [pasMs]. */
    fun fenetres(lat: Double, lon: Double, altM: Double, debut: Long, jours: Int, elMin: Double, fMHz: Double = 144.0, pasMs: Long = 300_000L): List<Fenetre> {
        val out = ArrayList<Fenetre>()
        var courant = ArrayList<Point>()
        fun ferme() {
            if (courant.isEmpty()) return
            val pic = courant.maxBy { it.el }
            out += Fenetre(courant.first().t, courant.last().t, pic.el, pic.t, pic.degradeDb, pic.sepSoleilDeg, pic.illumination)
            courant = ArrayList()
        }
        var t = debut
        val fin = debut + jours * 86_400_000L
        while (t <= fin) {
            val p = point(lat, lon, altM, t, fMHz)
            if (p.el >= elMin) courant += p else ferme()
            t += pasMs
        }
        ferme()
        return out
    }

    /** Perigees, apogees and the four phases from [debut] over [jours] days. */
    fun evenements(debut: Long, jours: Int): List<Evenement> {
        val out = ArrayList<Evenement>()
        val pas = 3 * 3_600_000L
        val fin = debut + jours * 86_400_000L
        fun dist(ms: Long) = Lune.equatoriale(ms)[2] * 6378.137
        // The distance's extrema: three samples with the middle one beyond both, refined by a parabola.
        var t = debut + pas
        while (t < fin) {
            val a = dist(t - pas); val b = dist(t); val c = dist(t + pas)
            if ((b < a && b <= c) || (b > a && b >= c)) {
                val den = a - 2 * b + c
                val dt = if (abs(den) > 1e-9) 0.5 * (a - c) / den * pas else 0.0
                val tm = t + dt.toLong()
                out += Evenement(tm, if (b < a) "perigee" else "apogee", dist(tm))
            }
            t += pas
        }
        // The phases: the elongation crossing 0, 90, 180 and 270 degrees, found by bisection.
        val noms = listOf("nouvelle", "premier", "pleine", "dernier")
        var ta = debut
        var ea = elongation(ta)
        while (ta < fin) {
            val tb = ta + 6 * 3_600_000L
            val eb = elongation(tb)
            for (k in 0 until 4) {
                val cible = 90.0 * k
                // Unwrapped: the elongation rises about 12° a day, a 6 h step crosses at most one target.
                var x0 = ea; var x1 = eb
                if (x1 < x0) x1 += 360.0
                var c = cible; while (c < x0) c += 360.0
                if (c in x0..x1) {
                    var lo = ta; var hi = tb
                    while (hi - lo > 30_000L) {
                        val mid = (lo + hi) / 2
                        var em = elongation(mid); if (em < x0 - 180) em += 360.0
                        val ecart = (((em - cible) % 360.0) + 540.0) % 360.0 - 180.0
                        if (ecart < 0) lo = mid else hi = mid
                    }
                    out += Evenement((lo + hi) / 2, noms[k])
                }
            }
            ta = tb; ea = eb
        }
        return out.sortedBy { it.t }
    }
}

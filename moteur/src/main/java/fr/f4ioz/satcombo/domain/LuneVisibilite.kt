/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

/**
 * When the Moon is up at a station: its rises, sets and highest points, to the second.
 *
 * « Up » is the centre of the disc at or above [elMin], apparent elevation (refraction included, as in [EmeLune]). The almanac's
 * rise uses the upper limb, so at 0° this one comes a minute or two later.
 *
 * Three things a plain sampling gets wrong, handled here:
 * - a Moon **already up** at the start of the search: its real rise is looked for backwards (and the set of one still up at the
 *   end, forwards), so a window is the same whatever time it is asked;
 * - the **peak** is searched over the whole window, not over the part after the start;
 * - a **short** window (a highest point just above the limit) or a **short** dip (a lowest point just below it, near the poles)
 *   that falls between two samples: when two samples are close to the limit, the extremum between them is looked for.
 *
 * A calculation only: nothing moves.
 */
object LuneVisibilite {

    /** One window: the Moon up from [lever] to [coucher], highest at [tPic] ([elPic] degrees). */
    data class Fenetre(val lever: Long, val coucher: Long, val tPic: Long, val elPic: Double, val azLever: Double, val azCoucher: Double) {
        val dureeMs: Long get() = coucher - lever
    }

    /** The longest the Moon stays up (or down) that the search follows: near the poles it is up for about a fortnight. */
    private const val PORTEE_MS = 20L * 86_400_000L
    /** The Moon's elevation changes by at most about a quarter of a degree a minute (the Earth's turn). */
    private const val VITESSE_MAX_DEG_MIN = 0.27

    /** The apparent elevation (degrees, refraction included) of the Moon's centre. */
    fun elevation(lat: Double, lon: Double, altM: Double, ms: Long): Double {
        val e = Lune.azElDistance(lat, lon, altM, ms)[1]
        return e + Astres.refraction(e)
    }

    private fun azimut(lat: Double, lon: Double, altM: Double, ms: Long): Double = Lune.azElDistance(lat, lon, altM, ms)[0]

    /**
     * Every window overlapping [[debut], [fin]], earliest first, with its real rise and set even when they lie outside;
     * [pasMs] the sampling step (five minutes is plenty), [annule] asked now and then to give up a long search.
     */
    fun fenetres(lat: Double, lon: Double, altM: Double, debut: Long, fin: Long, elMin: Double,
                 pasMs: Long = 300_000L, annule: () -> Boolean = { false }): List<Fenetre> {
        if (fin <= debut || !lat.isFinite() || !lon.isFinite()) return emptyList()
        val el = { t: Long -> elevation(lat, lon, altM, t) }
        val haut = { t: Long -> el(t) >= elMin }
        val marge = VITESSE_MAX_DEG_MIN * pasMs / 60_000.0 + 0.05
        // Start where the Moon is down (the real rise of a Moon already up), end where it is down again.
        var a = debut
        while (haut(a) && debut - a < PORTEE_MS) a -= pasMs
        var b = fin
        while (haut(b) && b - fin < PORTEE_MS) b += pasMs
        val out = ArrayList<Fenetre>()
        var lever: Long? = if (haut(a)) a else null
        var t0 = a; var e0 = el(t0)
        var n = 0
        while (t0 < b) {
            if (++n % 256 == 0 && annule()) return out
            val t1 = minOf(t0 + pasMs, b); val e1 = el(t1)
            val h0 = e0 >= elMin; val h1 = e1 >= elMin
            when {
                !h0 && h1 -> lever = bascule(el, elMin, t0, t1, versHaut = true)
                h0 && !h1 -> { lever?.let { out += fenetre(lat, lon, altM, it, bascule(el, elMin, t0, t1, versHaut = false), pasMs) }; lever = null }
                !h0 && maxOf(e0, e1) >= elMin - marge -> {
                    // A highest point just above the limit between two samples below it: a short window.
                    val p = extremum(el, t0, t1, max = true)
                    if (el(p) >= elMin) out += fenetre(lat, lon, altM, bascule(el, elMin, t0, p, versHaut = true), bascule(el, elMin, p, t1, versHaut = false), pasMs)
                }
                h0 && minOf(e0, e1) <= elMin + marge -> {
                    // A lowest point just below the limit between two samples above it: the window is cut in two.
                    val p = extremum(el, t0, t1, max = false)
                    if (el(p) < elMin) {
                        lever?.let { out += fenetre(lat, lon, altM, it, bascule(el, elMin, t0, p, versHaut = false), pasMs) }
                        lever = bascule(el, elMin, p, t1, versHaut = true)
                    }
                }
            }
            t0 = t1; e0 = e1
        }
        lever?.let { out += fenetre(lat, lon, altM, it, b, pasMs) }
        return out.filter { it.coucher >= debut && it.lever <= fin }
    }

    /** The windows when the Moon is up at both stations: the overlaps of two lists, earliest first. */
    fun communes(a: List<Fenetre>, b: List<Fenetre>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        var i = 0; var j = 0
        while (i < a.size && j < b.size) {
            val d = maxOf(a[i].lever, b[j].lever); val f = minOf(a[i].coucher, b[j].coucher)
            if (f > d) out += d to f
            if (a[i].coucher < b[j].coucher) i++ else j++
        }
        return out
    }

    private fun fenetre(lat: Double, lon: Double, altM: Double, lever: Long, coucher: Long, pasMs: Long): Fenetre {
        // The highest sample over the whole window, then refined between its neighbours.
        var best = lever; var eb = Double.NEGATIVE_INFINITY
        var t = lever
        while (t <= coucher) { val e = elevation(lat, lon, altM, t); if (e > eb) { eb = e; best = t }; t += pasMs }
        val p = extremum({ elevation(lat, lon, altM, it) }, maxOf(lever, best - pasMs), minOf(coucher, best + pasMs), max = true)
        val ep = elevation(lat, lon, altM, p)
        val (tp, e) = if (ep >= eb) p to ep else best to eb
        return Fenetre(lever, coucher, tp, e, azimut(lat, lon, altM, lever), azimut(lat, lon, altM, coucher))
    }

    /** The moment between [t0] and [t1] when the elevation crosses [elMin] (to a second): the first time up, or the last time up. */
    private fun bascule(el: (Long) -> Double, elMin: Double, t0: Long, t1: Long, versHaut: Boolean): Long {
        var lo = t0; var hi = t1
        while (hi - lo > 1_000L) {
            val m = (lo + hi) / 2
            if ((el(m) >= elMin) == versHaut) hi = m else lo = m
        }
        return if (versHaut) hi else lo
    }

    /** The highest (or lowest) point between [t0] and [t1], by a ternary search (the elevation has one extremum there). */
    private fun extremum(el: (Long) -> Double, t0: Long, t1: Long, max: Boolean): Long {
        var lo = t0; var hi = t1
        while (hi - lo > 2_000L) {
            val a = lo + (hi - lo) / 3; val b = hi - (hi - lo) / 3
            val ea = el(a); val eb = el(b)
            if (if (max) ea < eb else ea > eb) lo = a else hi = b
        }
        return (lo + hi) / 2
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import kotlin.math.roundToInt

/**
 * The EME planner: the Moon over 14, 30 or 90 days, each window given a score out of 100, the best ones ranked, each day
 * coloured by its best window. Alone (the Moon above the limit here) or with a correspondent (above the limit at both ends).
 *
 * The score is SatMe's own blend of what makes an EME window good, each part from 0 (bad) to 1 (good):
 * - **élévation**: the Moon's height at the window's best moment (the lower of the two for a schedule): out of the ground's
 *   noise and the obstacles; full from 40°;
 * - **dégradation**: the path loss against the perigee ([EmeLune.degrade], 0 to about 2.4 dB, the same difference that
 *   [LiaisonEme] gives on the echo's signal-to-noise ratio between two distances);
 * - **ciel**: the Sun's noise when it is close to the Moon, and below 1 GHz the galactic centre's (Sagittarius A*), the worse
 *   of the two; full from 30° (25° for Sgr A*), counted half from 250 MHz up, not at all from 1 GHz;
 * - **Doppler**: the echo's spread from the libration ([EmeLibration]): the narrower, the easier to decode;
 * - **durée**: a longer window is easier to meet in;
 * - **polarisation** (schedule only): the geometric loss between two fixed linear polarisations ([EmeLune.decalagePolarisation]).
 *
 * The weights are a choice, said in [POIDS]: a guide to rank windows, not a prediction of signals.
 * A calculation only: nothing moves, nothing keys.
 */
object EmePlanificateur {

    val DUREES_JOURS = listOf(14, 30, 90)

    /** The weights of the parts (alone, then with a correspondent); each list sums to 1. */
    val POIDS = mapOf(
        "seul" to mapOf("elevation" to 0.25, "degradation" to 0.20, "ciel" to 0.25, "doppler" to 0.15, "duree" to 0.15),
        "commun" to mapOf("elevation" to 0.22, "degradation" to 0.18, "ciel" to 0.22, "doppler" to 0.12, "duree" to 0.12, "polarisation" to 0.14),
    )

    /** The parts of a window's score, each 0 to 1. */
    data class Parts(val elevation: Double, val degradation: Double, val ciel: Double, val doppler: Double, val duree: Double, val polarisation: Double?) {
        fun score(): Int {
            val w = POIDS[if (polarisation == null) "seul" else "commun"]!!
            val s = w["elevation"]!! * elevation + w["degradation"]!! * degradation + w["ciel"]!! * ciel + w["doppler"]!! * doppler +
                w["duree"]!! * duree + (polarisation?.let { w["polarisation"]!! * it } ?: 0.0)
            return (s * 100).roundToInt().coerceIn(0, 100)
        }
    }

    /**
     * One window: from [debut] to [fin], its best moment [tPic] (the highest Moon, or the highest of the lower of the two), the
     * elevations there, the path loss, the Sun's and Sgr A*'s distance from the Moon, the spread of the echo (mine, or the
     * correspondent's signal heard here), the polarisation's turn and loss (schedule), the echo's expected signal-to-noise ratio
     * for [Station] (when given) and the score.
     */
    data class Fenetre(
        val debut: Long, val fin: Long, val tPic: Long, val elMoi: Double, val elDx: Double?, val degradeDb: Double,
        val sepSoleil: Double, val sepSgr: Double, val largeurHz: Double, val decalageDeg: Double?, val perteDb: Double?,
        val snrEchoDb: Double?, val parts: Parts, val score: Int,
    )

    /** One day: its start, the best score of the windows that touch it (0 when none), how many, the perigee/apogee or phase that falls in it. */
    data class Jour(val debut: Long, val score: Int, val nb: Int, val meilleure: Fenetre?, val evenements: List<String>)

    data class Plan(val debut: Long, val fin: Long, val jours: List<Jour>, val classees: List<Fenetre>, val commun: Boolean, val annule: Boolean)

    /** The station's figures for the expected echo ([LiaisonEme]); absent, no figure is given. */
    data class Station(val puissanceW: Double, val gtDbi: Double, val grDbi: Double, val tsysK: Double, val pertesDb: Double)

    // ---- the parts
    fun partElevation(el: Double): Double = ((el - 5.0) / 35.0).coerceIn(0.0, 1.0)
    fun partDegradation(db: Double): Double = (1.0 - db / 2.5).coerceIn(0.0, 1.0)
    fun partSoleil(sepDeg: Double): Double = ((sepDeg - 3.0) / 27.0).coerceIn(0.0, 1.0)
    fun partSgr(sepDeg: Double, fMHz: Double): Double {
        val poids = when { fMHz >= 1000.0 -> 0.0; fMHz >= 250.0 -> 0.5; else -> 1.0 }
        return 1.0 - poids * (1.0 - ((sepDeg - 3.0) / 22.0).coerceIn(0.0, 1.0))
    }
    /**
     * The spread's part, from the apparent libration rate (rad/s) so that it does not depend on the band: at the usual rates
     * (a few tenths of a microradian a second) it is good, and it falls to 0 at 2 µrad/s (the stations near the equator with a
     * high Moon, the fastest).
     */
    fun partDoppler(tauxRadS: Double): Double = (1.0 - (tauxRadS - 0.2e-6) / 1.8e-6).coerceIn(0.0, 1.0)
    fun partDuree(ms: Long): Double = (ms / 3_600_000.0 / 8.0).coerceIn(0.0, 1.0)
    fun partPolarisation(perteDb: Double): Double = (1.0 - perteDb / 6.0).coerceIn(0.0, 1.0)

    /**
     * The plan for the days starting at [debutsJours] (each day ends where the next starts, the last 24 h long: the page's local
     * midnights), [dx] the correspondent (latitude, longitude) or none, [elMin] the limit at both ends, [fMHz] the band.
     * [annule] is asked as it goes: a plan given up comes back with what was done and [Plan.annule] set.
     */
    fun calcule(lat: Double, lon: Double, altM: Double, dx: Pair<Double, Double>?, debutsJours: List<Long>, elMin: Double, fMHz: Double,
                station: Station? = null, annule: () -> Boolean = { false }): Plan {
        require(debutsJours.isNotEmpty())
        val debut = debutsJours.first(); val fin = debutsJours.last() + 86_400_000L
        val miennes = LuneVisibilite.fenetres(lat, lon, altM, debut, fin, elMin, annule = annule)
        val spans: List<Triple<Long, Long, Long>> = if (dx == null) miennes.map { Triple(it.lever, it.coucher, it.tPic) } else {
            val siennes = LuneVisibilite.fenetres(dx.first, dx.second, 0.0, debut, fin, elMin, annule = annule)
            LuneVisibilite.communes(miennes, siennes).map { (d, f) -> Triple(d, f, meilleurMoment(lat, lon, altM, dx, d, f)) }
        }
        val fen = ArrayList<Fenetre>()
        for ((d, f, tp) in spans) {
            if (annule()) return plan(debut, fin, debutsJours, fen, dx != null, true)
            fen += mesure(lat, lon, altM, dx, d, f, tp, fMHz, station)
        }
        return plan(debut, fin, debutsJours, fen, dx != null, false)
    }

    private fun plan(debut: Long, fin: Long, debutsJours: List<Long>, fen: List<Fenetre>, commun: Boolean, annule: Boolean): Plan {
        val evts = EmeLune.evenements(debut, ((fin - debut) / 86_400_000L).toInt() + 1)
        val jours = debutsJours.mapIndexed { i, j0 ->
            val j1 = debutsJours.getOrNull(i + 1) ?: (j0 + 86_400_000L)
            val l = fen.filter { it.fin > j0 && it.debut < j1 }
            val m = l.maxByOrNull { it.score }
            Jour(j0, m?.score ?: 0, l.size, m, evts.filter { it.t in j0 until j1 }.map { it.genre })
        }
        return Plan(debut, fin, jours, fen.sortedWith(compareByDescending<Fenetre> { it.score }.thenBy { it.debut }), commun, annule)
    }

    /** The best moment of a window: where the Moon (the lower of the two, with a correspondent) is highest, sampled every 2 min. */
    fun meilleurMoment(lat: Double, lon: Double, altM: Double, dx: Pair<Double, Double>?, d: Long, f: Long): Long {
        var best = d; var eb = Double.NEGATIVE_INFINITY
        var t = d
        while (t <= f) {
            val e = minOf(LuneVisibilite.elevation(lat, lon, altM, t), dx?.let { LuneVisibilite.elevation(it.first, it.second, 0.0, t) } ?: 90.0)
            if (e > eb) { eb = e; best = t }
            t += 120_000L
        }
        return best
    }

    /** A window's figures at its best moment, and its score. */
    fun mesure(lat: Double, lon: Double, altM: Double, dx: Pair<Double, Double>?, d: Long, f: Long, tPic: Long, fMHz: Double, station: Station? = null): Fenetre {
        val p = EmeLune.point(lat, lon, altM, tPic, fMHz)
        val elDx = dx?.let { LuneVisibilite.elevation(it.first, it.second, 0.0, tPic) }
        val sgr = minOf(EmeLune.sepSgrA(lat, lon, altM, tPic), dx?.let { EmeLune.sepSgrA(it.first, it.second, 0.0, tPic) } ?: 180.0)
        val wMoi = EmeLibration.rotationApparente(lat, lon, altM, tPic)
        val (taux, largeur) = if (dx == null) EmeLibration.norme3(wMoi) to EmeLibration.largeurHz(fMHz, EmeLibration.norme3(wMoi)) else {
            val wDx = EmeLibration.rotationApparente(dx.first, dx.second, 0.0, tPic)
            // The pair's spread, told as the equivalent rate of one station so that both cases share the same scale.
            val l = EmeLibration.largeurPaireHz(fMHz, wMoi, wDx)
            (l / EmeLibration.largeurHz(fMHz, 1.0)) to l
        }
        val pol = dx?.let { EmeLune.decalagePolarisation(lat, lon, it.first, it.second, tPic) }
        val parts = Parts(partElevation(minOf(p.el, elDx ?: p.el)), partDegradation(p.degradeDb), minOf(partSoleil(p.sepSoleilDeg), partSgr(sgr, fMHz)),
            partDoppler(taux), partDuree(f - d), pol?.let { partPolarisation(it.second) })
        val snr = station?.let { LiaisonEme.calcule(fMHz, it.puissanceW, it.gtDbi, it.grDbi, it.tsysK, it.pertesDb, p.distKm).snr2500Db }
        return Fenetre(d, f, tPic, p.el, elDx, p.degradeDb, p.sepSoleilDeg, sgr, largeur, pol?.first, pol?.second, snr, parts, parts.score())
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.SatPass
import kotlin.math.abs

/**
 * The automatic mode, so no pass is missed: the satellites chosen, their
 * passes (some set aside by hand), each followed in turn — the rig and the
 * mast with it — from a few minutes before AOS, and recorded from a little
 * before AOS to a little after LOS. Two passes at once: the earlier goes on,
 * the later is lost (set the earlier aside to keep the later).
 *
 * A pass chosen by hand (« 📌 », any satellite, any height) comes before the
 * automatic ones it overlaps; what is reserved (the SSTV campaigns' passes)
 * comes before both.
 */
object VeilleAuto {

    /** Followed from this long before AOS: the mast's time to go and wait. */
    const val AVANT_SUIVI_MS = 5 * 60_000L
    const val AVANT_SON_MS = EnregistrementAuto.AVANT_MS
    const val APRES_MS = 30_000L
    /** A pass set aside is the same pass again when its AOS moved less than this (new elements). */
    const val TOLERANCE_MS = 5 * 60_000L

    /**
     * [choisi]: this very pass chosen by hand; [libre]: only shown (a favourite the mode does not follow),
     * neither followed nor lost.
     */
    class Ligne(val passage: SatPass, val garde: Boolean, val ecarte: Boolean, val perdu: String? = null,
                val choisi: Boolean = false, val libre: Boolean = false)

    /** A time already taken by something else (an SSTV campaign's pass), and its name. */
    class Reserve(val deMs: Long, val aMs: Long, val nom: String)

    /** A pass's key, to set it aside: "catnum:AOS ms". */
    fun cle(p: SatPass): String = "${p.catalogNumber}:${p.aosEpochMs}"

    fun ecarte(p: SatPass, ecartes: Set<String>): Boolean = ecartes.any { k ->
        val n = k.substringBefore(':').toIntOrNull(); val t = k.substringAfter(':').toLongOrNull()
        n == p.catalogNumber && t != null && abs(t - p.aosEpochMs) <= TOLERANCE_MS
    }

    /** The keys still worth keeping (passes not over). */
    fun purge(ecartes: Set<String>, maintenant: Long): Set<String> =
        ecartes.filter { (it.substringAfter(':').toLongOrNull() ?: 0L) > maintenant - 24 * 3_600_000L }.toSet()

    /**
     * The plan: the chosen satellites' passes not over, from [elMin] up,
     * soonest first; those set aside, and those a kept pass overlaps (lost,
     * with the name of the one that goes on). [choisis]: passes chosen by hand
     * (their keys), placed first; [reserves]: times no pass may take;
     * [montres]: satellites whose passes are only shown, to choose from.
     */
    fun plan(passages: List<SatPass>, sats: Set<Int>, elMin: Double, ecartes: Set<String>, maintenant: Long,
             choisis: Set<String> = emptySet(), reserves: List<Reserve> = emptyList(), montres: Set<Int> = emptySet()): List<Ligne> {
        val voulus = passages.filter { it.losEpochMs + APRES_MS > maintenant }
            .map { it to (choisis.isNotEmpty() && ecarte(it, choisis)) }
            .filter { (p, main) -> main || (p.maxElevationDeg >= elMin && (p.catalogNumber in sats || p.catalogNumber in montres)) }
            .sortedBy { it.first.aosEpochMs }
        val pris = ArrayList(reserves)
        fun place(p: SatPass): String? {
            val fin = p.losEpochMs + APRES_MS
            pris.firstOrNull { p.aosEpochMs < it.aMs && it.deMs < fin }?.let { return it.nom }
            pris += Reserve(p.aosEpochMs, fin, p.satName)
            return null
        }
        // Those chosen by hand take their place first, then the automatic ones, each in time order.
        val perdus = java.util.IdentityHashMap<SatPass, String?>()
        for ((p, main) in voulus) if (main) perdus[p] = place(p)
        for ((p, main) in voulus) if (!main && p.catalogNumber in sats && !ecarte(p, ecartes)) perdus[p] = place(p)
        return voulus.map { (p, main) ->
            when {
                perdus.containsKey(p) -> perdus[p].let { Ligne(p, garde = it == null, ecarte = false, perdu = it, choisi = main) }
                p.catalogNumber in sats -> Ligne(p, garde = false, ecarte = true)
                else -> Ligne(p, garde = false, ecarte = false, libre = true)
            }
        }
    }

    /** The kept pass to follow now: from [AVANT_SUIVI_MS] before AOS to [APRES_MS] after LOS. */
    fun aSuivre(plan: List<Ligne>, maintenant: Long): SatPass? = plan.firstOrNull {
        it.garde && maintenant >= it.passage.aosEpochMs - AVANT_SUIVI_MS && maintenant <= it.passage.losEpochMs + APRES_MS
    }?.passage

    /** The kept pass to record now: from [AVANT_SON_MS] before AOS to [APRES_MS] after LOS. */
    fun aEnregistrer(plan: List<Ligne>, maintenant: Long): SatPass? = plan.firstOrNull {
        it.garde && maintenant >= it.passage.aosEpochMs - AVANT_SON_MS && maintenant <= it.passage.losEpochMs + APRES_MS
    }?.passage

    /** The recording windows of the kept passes not over (5 s before AOS to 30 s after LOS), with their satellite. */
    fun fenetres(plan: List<Ligne>, maintenant: Long): List<Triple<Long, Long, String>> =
        plan.filter { it.garde && it.passage.losEpochMs + APRES_MS > maintenant }
            .map { Triple(it.passage.aosEpochMs - AVANT_SON_MS, it.passage.losEpochMs + APRES_MS, it.passage.satName) }
            .take(EnregistrementAuto.MAX)

    /** A pass set aside ([on]) or kept again: the keys of that pass (any AOS close to it) replaced. */
    fun bascule(ecartes: Set<String>, cle: String, on: Boolean, maintenant: Long): Set<String> {
        val n = cle.substringBefore(':').toIntOrNull() ?: return ecartes
        val t = cle.substringAfter(':').toLongOrNull() ?: return ecartes
        val p = SatPass("", n, t, t, 0.0, 0.0, 0.0, false, false)
        val reste = purge(ecartes, maintenant).filterNot { ecarte(p, setOf(it)) }.toSet()
        return if (on) reste + cle else reste
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import kotlin.math.abs
import kotlin.math.ln

/**
 * Which synthetic voice says an over (« auto »), so that the listener hears who speaks: a low voice for a low speaker, a
 * high one for a high speaker, the same voice for the same station from one over to the next, and — when two stations
 * of the same kind of voice answer each other — two different voices.
 *
 * A speaker is recognised by his callsign when one was heard ([cle]), else by his pitch: within [ECART_DT] semitones of a
 * speaker heard in the last [OUBLI_MS], it is him. The pitch measured on one short phrase wavers: each speaker's is followed
 * as a running mean. Between 150 and 180 Hz (either kind) the voice nearest in pitch is taken.
 */
class ChoixVoix(private val horloge: () -> Long = System::currentTimeMillis) {

    private class Locuteur(var cle: String, var f0: Double, var voix: String, var vuMs: Long)
    private val locuteurs = ArrayList<Locuteur>()
    /** The speaker of the last over (to tell the next one apart). */
    private var dernier: Locuteur? = null

    /**
     * The voice among [voix] (those of the target language, installed) for an over whose speaker's pitch is [f0Hz] (0: not
     * measured) and callsign [cle] ("" when none was heard). Null when [voix] is empty.
     */
    @Synchronized fun choisit(voix: List<ParoleTraduite.Voix>, f0Hz: Double, cle: String = ""): ParoleTraduite.Voix? {
        if (voix.isEmpty()) return null
        val maintenant = horloge()
        locuteurs.removeAll { maintenant - it.vuMs > OUBLI_MS }
        val l = trouve(f0Hz, cle)
        if (l != null) {
            if (f0Hz > 0) l.f0 = l.f0 * 0.7 + f0Hz * 0.3
            if (cle.isNotBlank()) l.cle = cle
            l.vuMs = maintenant
            val v = voix.firstOrNull { it.id == l.voix }
            if (v != null) { dernier = l; return v }
        }
        // A new speaker (or his voice gone): the kind of voice from the pitch, another than the last speaker's when possible.
        val genre = if (f0Hz <= 0) null else if (f0Hz < 150) true else if (f0Hz > 180) false else null
        val candidates = (if (genre == null) voix else voix.filter { it.masculine == genre }.ifEmpty { voix })
            .sortedBy { if (f0Hz > 0) abs(ln(it.f0Hz / f0Hz)) else 0.0 }
        val pris = locuteurs.filter { it !== l }.map { it.voix }.toSet()
        val v = candidates.firstOrNull { it.id != dernier?.voix && it.id !in pris } ?: candidates.firstOrNull { it.id != dernier?.voix } ?: candidates.first()
        val n = l ?: Locuteur(cle, f0Hz, v.id, maintenant).also { locuteurs += it }
        n.voix = v.id; n.vuMs = maintenant
        dernier = n
        return v
    }

    private fun trouve(f0Hz: Double, cle: String): Locuteur? {
        if (cle.isNotBlank()) locuteurs.firstOrNull { it.cle == cle }?.let { return it }
        if (f0Hz <= 0) return dernier?.takeIf { it in locuteurs }
        return locuteurs.filter { (cle.isBlank() || it.cle.isBlank()) && it.f0 > 0 && abs(HauteurVoix.demiTons(f0Hz) - HauteurVoix.demiTons(it.f0)) <= ECART_DT }
            .minByOrNull { abs(it.f0 - f0Hz) }
    }

    /** Forgets the speakers (the listening stops). */
    @Synchronized fun oublie() { locuteurs.clear(); dernier = null }

    companion object {
        /** The same speaker within this many semitones. */
        const val ECART_DT = 2.5
        /** A speaker unheard this long is forgotten. */
        const val OUBLI_MS = 5 * 60_000L
    }
}

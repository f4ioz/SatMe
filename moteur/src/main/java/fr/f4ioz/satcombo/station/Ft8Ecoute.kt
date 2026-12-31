/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.domain.Ft8Decodeur
import org.json.JSONObject

/** One decoded FT8/FT4 line. */
data class Ft8Entendu(
    /** Start of its slot, UTC ms. */
    val tranche: Long,
    val texte: String,
    val appelant: String?,
    val appele: String?,
    val locator: String?,
    val frequenceHz: Int,
    val rapportDb: Int,
    val decalageS: Double,
    val mode: String,
    /** Read by expectation during a QSO (see `Ft8Decodeur.Apriori`). */
    val ap: Boolean = false,
)

/** What the FT8/FT4 transmitter ([Ft8EmissionCoeur]) needs from the decoder that listens. */
interface Ft8Ecoute {
    /** "FT4" or "FT8". */
    val mode: String
    /** The lines decoded, newest first. */
    val entendus: List<Ft8Entendu>
    val enMarche: Boolean
    /** Transmit armed: a quick decode rather than a deep one. */
    var presse: Boolean
    /** The start (UTC ms) of the last slot decoded, -1 before any. */
    val derniereTrancheDecodee: Long
    /** Set by the transmitter when the automation waits for the lines of a slot to answer in the next: the decoder gives a first quick pass at once (the deep one follows). */
    var reponseRapide: Boolean
        get() = false
        set(_) {}
    /**
     * Set by the transmitter: the slot may be read a first time before it ends (FT4: once the stations on time have finished), its lines
     * published at once; the whole slot is read at its end as always. A decoder that does not do it leaves this alone.
     */
    var anticipe: Boolean
        get() = false
        set(_) {}
    /** The start (UTC ms) of the slot whose lines so far come from that early reading only, -1 when none: the sequence waits for the whole slot. */
    val trancheAnticipee: Long get() = -1L
    /** The contact the transmitter works, for decoding with what it lets us expect. */
    var qsoEnCours: Ft8Decodeur.Apriori?
    /**
     * Set by the transmitter: false while a satellite was worked and its pass is not under way (see `Ft8Hypothese`). The decoder then
     * guesses nobody, not even the station that called last. A decoder without such a guess leaves this alone.
     */
    var aprioriPermis: Boolean
        get() = true
        set(_) {}
    /** The transmitter sent in the slot that began at [debutTrancheMs] (UTC ms): the decoder guesses nothing in a slot where we transmit. */
    fun noteEmission(debutTrancheMs: Long) {}
    /**
     * The receive chain heard now ([fr.f4ioz.satcombo.domain.SourceFt8.SDR] or [fr.f4ioz.satcombo.domain.SourceFt8.POSTE], "" unknown):
     * the measures of our own return (time, frequency) are kept per chain, the receiver's offset is not the rig's.
     */
    val sourceRx: String get() = ""
    /** Since when (UTC ms) [sourceRx] has been heard: a measure from before belongs to the other chain. */
    val sourceDepuisMs: Long get() = 0L
}

/** What the transmitter needs from the rig's TX (its PTT, its guards, its sound path). No rig-specific code behind it in the logic. */
interface Ft8Poste {
    /** Why the rig cannot be keyed now, or null. */
    fun refus(): String?
    /** Keys for [client]; null once keyed, else why not. */
    fun appuie(client: String, distant: Boolean, adresse: String): String?
    fun vie(client: String): Boolean
    fun relache(raison: String)
    fun tenuPar(client: String): Boolean
    /** Why the PTT was let go by a guard, empty when none. */
    fun raisonEtat(): String
    /** Samples for [client], the PTT holder, to the rig's sound path; null when taken, else why not. */
    fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String?
    /** The sound sent so far, for the page. */
    fun sonVers(): JSONObject
    /** Opens the sound path (silent, no key) so that the next message's first samples find it running; the path closes by itself if not asked again. Nothing by default. */
    fun prechauffe() {}
}

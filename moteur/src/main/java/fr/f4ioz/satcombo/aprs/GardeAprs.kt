/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import fr.f4ioz.satcombo.i18n.t
import fr.f4ioz.satcombo.station.ArmementSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The guard every APRS transmission goes through on Android, whatever the way
 * (audio + PTT, KISS) and whatever starts it (a button, the ISS beacon): the
 * session must be armed ([ArmementSession]: the word ARMER, never stored, off at
 * every start, off when the callsign changes), and each attempt, refused or
 * not, is written in the journal. The rig-side checks stay in [AprsEmission].
 */
class GardeAprs(val armement: ArmementSession) {

    /** What a transmission came to (the text is for the page). */
    data class Resultat(val envoye: Boolean, val texte: String)

    private val _version = MutableStateFlow(0)
    /** Changes whenever the arming or the journal changes (the page redraws). */
    val version: StateFlow<Int> = _version.asStateFlow()
    private fun change() { _version.value++ }

    /** Called by STOP (the way in progress is cut by the owner of the job). */
    @Volatile var surStop: () -> Unit = {}

    val armee: Boolean get() = armement.armee

    /** Arms (word ARMER typed); null when armed, else why not. */
    fun arme(mot: String): String? = armement.arme(mot).also { change() }

    /** STOP: disarms at once and cuts any transmission under way. */
    fun stop(pourquoi: String = "STOP") {
        armement.journalise("STOP", pourquoi)
        armement.desarme("désarmé : $pourquoi")
        runCatching { surStop() }
        change()
    }

    /** Disarms without a transmission to cut (the callsign changed, a way was left). */
    fun desarme(pourquoi: String) { armement.desarme(pourquoi); change() }

    /** The attempt's journal line label. */
    private fun quoi(voie: String, origine: String, tnc2: String) = voie + (if (origine.isBlank()) "" else " ($origine)") + " " + tnc2

    /**
     * Sends through [envoie] only when armed. [envoie] does the way's own work (rig checks, key, audio…) and says what came of it;
     * it is NEVER called when disarmed. Every attempt is journaled.
     */
    suspend fun emet(voie: String, origine: String, tnc2: String, envoie: suspend () -> Resultat): Resultat {
        val q = quoi(voie, origine, tnc2)
        val etait = armement.armee
        val refus = armement.refus()
        if (refus != null) {
            armement.journalise(q, "refusé : $refus"); change()
            return Resultat(false, t(if (etait) "aprs_garde_indicatif" else "aprs_garde_non_armee"))
        }
        val r = try { envoie() } catch (e: kotlinx.coroutines.CancellationException) {
            armement.journalise(q, "interrompu (STOP)"); change(); throw e
        }
        armement.journalise(q, (if (r.envoye) "envoyé" else "refusé ou raté") + " : " + r.texte); change()
        return r
    }
}

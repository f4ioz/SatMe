/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import org.json.JSONArray
import org.json.JSONObject

/**
 * The explicit arming of the session: the operator, on this PC's page,
 * arms transmitting with the callsign of the station, for this run of
 * SatMe-PC only. **Never stored**: every start is disarmed, a changed
 * callsign disarms, and nothing arms by itself (not a setting, not a
 * reconnection, not a remote page, not a voice command). Every
 * transmission it covers is logged ([journal]), refused or not.
 */
class ArmementSession(private val indicatifDesReglages: () -> String, private val horloge: () -> Long = System::currentTimeMillis, private val manuel: Boolean = true) {

    /** One line of the log: when, what, and what came of it. */
    data class Ligne(val quandMs: Long, val quoi: String, val resultat: String)

    @Volatile private var arme: String? = null
    /** The callsign transmitting is armed with; with [manuel] = false (SatMe-PC) the settings' own valid callsign, always. */
    val indicatif: String? get() = if (manuel) arme else courant().takeIf { it.isNotBlank() && !it.startsWith("N0CALL") }
    @Volatile var depuisMs = 0L; private set
    private val lignes = java.util.concurrent.CopyOnWriteArrayList<Ligne>()

    val armee: Boolean get() = indicatif != null

    private fun courant() = indicatifDesReglages().trim().uppercase()
    /** The callsign the settings give now (what arming would use): for a preview, armed or not. */
    fun indicatifPrevu(): String = courant()

    /** Arms with the callsign of the settings; [confirmation] must be the word ARMER. Null when armed, else why not. */
    fun arme(confirmation: String): String? {
        val c = courant()
        if (c.isBlank() || c.startsWith("N0CALL")) return "indicatif de la station manquant (Réglages › Station) : impossible d'armer"
        if (confirmation.trim().uppercase() != MOT) return "pour armer, taper $MOT"
        arme = c; depuisMs = horloge()
        journalise("armement", "armé pour $c")
        return null
    }

    fun desarme(pourquoi: String = "désarmé") {
        if (arme != null) journalise("armement", pourquoi)
        arme = null
    }

    /** Why transmitting is refused now (not armed, or the callsign changed since), or null. */
    fun refus(): String? {
        if (!manuel) return if (indicatif == null) "indicatif de la station manquant (Réglages › Station) : rien n'est émis" else null
        val a = arme ?: return "émission non armée : armer d'abord la session (indicatif, mot $MOT)"
        if (courant() != a) { desarme("indicatif changé : désarmé"); return "l'indicatif a changé depuis l'armement : armer de nouveau" }
        return null
    }

    fun journalise(quoi: String, resultat: String) {
        lignes += Ligne(horloge(), quoi, resultat)
        while (lignes.size > MAX_LIGNES) lignes.removeAt(0)
    }

    fun journal(): List<Ligne> = lignes.toList()

    fun json(): JSONObject = JSONObject().put("armee", armee).put("indicatif", indicatif ?: JSONObject.NULL).also { if (manuel) it.put("mot", MOT) }
        .put("journal", JSONArray(lignes.takeLast(20).reversed().map { JSONObject().put("t", it.quandMs).put("quoi", it.quoi).put("resultat", it.resultat) }))

    companion object {
        const val MOT = "ARMER"
        const val MAX_LIGNES = 200
    }
}

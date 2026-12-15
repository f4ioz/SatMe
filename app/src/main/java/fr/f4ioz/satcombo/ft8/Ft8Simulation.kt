/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.ft8

import android.content.Context
import fr.f4ioz.satcombo.data.LogStore
import fr.f4ioz.satcombo.data.SettingsStore
import fr.f4ioz.satcombo.data.stockage
import fr.f4ioz.satcombo.domain.Ft8Qso
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The simulated FT8/FT4 transmitter, driven from the app's own loop (no
 * maximum-priority thread on Android: the core's `tic()` is called here).
 * It runs while the FT screen is shown; leaving the screen stops it, and
 * anything armed is cancelled.
 */
object Ft8Simulation {

    /** One caller of the short list. */
    data class Appelant(val indicatif: String, val locator: String?, val snrDb: Int, val texte: String, val frequenceHz: Int, val tranche: Long)

    /** What the screen draws. */
    data class Vue(
        val arme: Boolean = false,
        val prochain: String = "",
        val etape: String = "",
        val appelants: List<Appelant> = emptyList(),
        val simules: Int = 0,
        val raison: String = "",
    )

    private val _vue = MutableStateFlow(Vue())
    val vue = _vue.asStateFlow()

    /** Counts the contacts logged by the core, so the app reloads its log. */
    private val _carnetModifie = MutableStateFlow(0)
    val carnetModifie = _carnetModifie.asStateFlow()

    @Volatile private var coeur: Ft8EmissionSimulee? = null
    private var boucle: Job? = null

    /** Starts the loop (idempotent); [ctx] gives the phone's preferences and the operator's callsign and locator. */
    fun demarre(ctx: Context) {
        if (boucle?.isActive == true) return
        val app = ctx.applicationContext
        val reglages = SettingsStore(app)
        val c = coeur ?: Ft8EmissionSimulee(stockage(app, "satcombo_ft8_emission"), EcouteHub(),
            { reglages.callsign }, { reglages.manualLocator },
            carnet = CarnetFt8(LogStore(app), { reglages.manualLocator }, apres = { _carnetModifie.value++ })).also { coeur = it }
        boucle = CoroutineScope(Dispatchers.Default).launch {
            while (isActive) {
                runCatching { c.vie(); c.tic(); _vue.value = vueDe(c) }
                delay(50)
            }
        }
    }

    /** Stops the loop and cancels whatever was armed. */
    fun arrete() {
        boucle?.cancel(); boucle = null
        coeur?.arrete("écran quitté")
        coeur?.let { _vue.value = vueDe(it) }
    }

    /** « Répondre » to a caller of the list: arms its next message, once. Null when armed, else why not. */
    fun repond(a: Appelant): String? = coeur?.let { c ->
        val pair = Ft8Qso.estPaire(Ft8Qso.tranche(a.tranche, EcouteHub().mode == "FT4"))
        c.repond(Ft8Qso.Recu(a.texte, a.indicatif, null, a.locator, a.snrDb, a.frequenceHz, a.tranche, pair))
    }

    fun appelleCq(): String? = coeur?.appelleCq()

    /** STOP, from anyone, always. */
    fun stop() { coeur?.arrete("STOP") ; coeur?.let { _vue.value = vueDe(it) } }

    /** For tests: the core and its refused-key counter. */
    internal fun coeurPourTest() = coeur

    internal fun vueDe(c: Ft8EmissionSimulee): Vue = Vue(
        arme = c.arme,
        prochain = c.qso.aEnvoyer().orEmpty(),
        etape = c.qso.etape.libelle,
        appelants = c.file().take(5).map { Appelant(it.appel.indicatif, it.appel.locator, it.appel.snrDb, it.appel.texte, it.appel.hz, it.appel.derniere) },
        simules = c.envois,
        raison = c.raison,
    )
}

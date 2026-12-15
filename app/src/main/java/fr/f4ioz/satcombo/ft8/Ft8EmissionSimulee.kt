/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.ft8

import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.station.Ft8EmissionCoeur
import fr.f4ioz.satcombo.station.Ft8Ecoute
import fr.f4ioz.satcombo.station.Ft8Entendu
import fr.f4ioz.satcombo.station.Ft8Poste
import org.json.JSONObject

/**
 * FT8/FT4 transmit on Android, SIMULATION ONLY (step 2): the shared core
 * ([Ft8EmissionCoeur]) runs for real (arming, one message per click, caller
 * queue, STOP, slot timing) but nothing is ever keyed nor played: the core is
 * built with `simule` and `demo` forced on, and the only rig it is given
 * ([PosteSimule]) refuses every key request. The real path comes later.
 */
class Ft8EmissionSimulee(
    stockage: Stockage,
    ecoute: Ft8Ecoute,
    moi: () -> String,
    carre: () -> String,
    horloge: () -> Long = System::currentTimeMillis,
    val posteSimule: PosteSimule = PosteSimule(),
    /** The log: a finished contact is noted by itself (the core does it once); null: no log. */
    carnet: CarnetFt8? = null,
) : Ft8EmissionCoeur(stockage, ecoute, posteSimule, moi, carre, horloge = horloge, simule = { true }, demo = { true },
    noteur = carnet?.let { c -> { f, mode, note, origine -> c.note(f, mode, note, origine) } } ?: { _, _, _, _ -> "carnet indisponible" }) {
    init { if (carnet != null) locatorCarnet = { carnet.locatorConnu(it) } }
}

/** A rig that cannot be keyed: every request is refused and counted. */
class PosteSimule : Ft8Poste {
    /** Key requests refused (must stay 0 in simulation: the core never asks). */
    @Volatile var demandes = 0; private set
    override fun refus(): String? = RAISON
    override fun appuie(client: String, distant: Boolean, adresse: String): String? { demandes++; return RAISON }
    override fun vie(client: String) = false
    override fun relache(raison: String) {}
    override fun tenuPar(client: String) = false
    override fun raisonEtat() = RAISON
    override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? { demandes++; return RAISON }
    override fun sonVers(): JSONObject = JSONObject().put("carte", "simulation")
    companion object { const val RAISON = "simulation : rien n'est émis" }
}

/** The hub's decoder seen by the core. */
class EcouteHub(private val etat: () -> Ft8Hub.Etat = { Ft8Hub.state.value }) : Ft8Ecoute {
    override val mode: String get() = etat().mode
    override val entendus: List<Ft8Entendu> get() = etat().entendus.map {
        Ft8Entendu(it.tranche, it.texte, it.appelant, it.appele, it.locator, it.frequenceHz, it.rapportDb, it.decalageS, it.mode, it.ap)
    }
    override val enMarche: Boolean get() = etat().enMarche
    override var presse = false
    override val derniereTrancheDecodee: Long get() = etat().derniereTranche
    override var qsoEnCours: Ft8Decodeur.Apriori? = null
}

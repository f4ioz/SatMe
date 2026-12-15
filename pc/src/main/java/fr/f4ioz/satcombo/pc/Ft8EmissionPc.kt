/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.Stockage
import fr.f4ioz.satcombo.domain.Ft8Qso
import fr.f4ioz.satcombo.station.Ft8EmissionCoeur
import fr.f4ioz.satcombo.station.Ft8EmissionCoeur.Liaison
import fr.f4ioz.satcombo.station.Ft8EmissionCoeur.ModeDonnees
import fr.f4ioz.satcombo.station.Ft8Poste
import org.json.JSONObject

/**
 * FT8 and FT4 on the air from SatMe-PC: the shared core ([Ft8EmissionCoeur]) fitted to the
 * PC: the decoder [Ft8Pc], the rig SatMe already keys ([EmissionPostePc]: its PTT, its
 * guards, its way to the rig's USB sound card or the network link), and the demonstration
 * ([ModeDemo]) which never keys anything: it simulates, fake stations answering ([Ft8DemoPc]).
 */
class Ft8EmissionPc(
    stockage: Stockage,
    ft8: Ft8Pc,
    /** The rig's TX; null: nothing can be keyed (the tests of the sequence alone). */
    poste: EmissionPostePc?,
    moi: () -> String,
    carre: () -> String,
    /** Where the rig is: a satellite and its transponder, or terrestrial. */
    liaison: () -> Liaison = { Liaison() },
    horloge: () -> Long = System::currentTimeMillis,
    /** True: simulated (the demonstration), never a key. */
    simule: () -> Boolean = { ModeDemo.actif },
    /** Notes a finished contact in the log; null when noted, else why not. */
    noteur: (Ft8Qso.Fin, String, String, String?) -> String? = { _, _, _, _ -> "carnet indisponible" },
    /** The rig's data mode (USB-D); null: not switched (the tests of the sequence alone). */
    modeDonnees: ModeDonnees? = null,
    cadence: Int = 48_000,
) : Ft8EmissionCoeur(stockage, ft8, poste?.let { PostePcAdaptateur(it) }, moi, carre, liaison, horloge, simule, noteur, modeDonnees, cadence, { ModeDemo.actif })

/** The PC's rig TX seen by the core. */
private class PostePcAdaptateur(private val p: EmissionPostePc) : Ft8Poste {
    override fun refus() = p.refus()
    override fun appuie(client: String, distant: Boolean, adresse: String) = p.appuie(client, distant, adresse)
    override fun vie(client: String) = p.vie(client)
    override fun relache(raison: String) = p.relache(raison)
    override fun tenuPar(client: String) = p.poste.tenuPar(client)
    override fun raisonEtat() = p.poste.etat.raison
    override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int) = p.sonInterne(client, pcm, n, taux)
    override fun sonVers(): JSONObject = p.sonVers()
    override fun prechauffe() = p.prechauffeSortie()
}

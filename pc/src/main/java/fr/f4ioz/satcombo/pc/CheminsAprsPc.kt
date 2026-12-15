/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.CheminsSatellite
import fr.f4ioz.satcombo.aprs.Paquet
import fr.f4ioz.satcombo.demo.ApiTelemesureAprs
import fr.f4ioz.satcombo.plateforme.Stockage
import org.json.JSONObject

/**
 * The path each satellite digipeater is sent through ([CheminsSatellite]),
 * with the operator's own choice per satellite kept in the settings
 * (`pc_aprs_chemin_<key>`). It sends nothing: the two ways of sending (KISS
 * radio, the satellite rig) ask it for the path of the frame they build.
 */
class CheminsAprsPc(private val stockage: Stockage, private val paquets: () -> List<Paquet>, private val suivi: () -> String) {

    private fun cleStockage(cle: String) = "pc_aprs_chemin_" + cle.uppercase()

    fun perso(cle: String): String? = stockage.getString(cleStockage(cle), null)?.takeIf { it.isNotBlank() }

    /** The path for the satellite named [nom] by the catalogue. */
    fun chemin(nom: String): List<String> = CheminsSatellite.chemin(nom, ::perso)

    /** The path of the table's entry [cle] ("ISS", "NO-44"…), or null when there is no such entry. */
    fun parCle(cle: String): List<String>? = CheminsSatellite.parCle(cle)?.let { e -> perso(e.cle)?.let { CheminsSatellite.valide(it) } ?: e.chemin }

    /** Sets (or, with an empty [texte], forgets) the operator's path for [cle]; null when done, else why not. */
    fun regle(cle: String, texte: String): String? {
        val e = CheminsSatellite.parCle(cle) ?: return "satellite inconnu de la table"
        if (texte.isBlank()) { stockage.edit().remove(cleStockage(e.cle)).apply(); return null }
        val c = CheminsSatellite.valide(texte) ?: return "chemin refusé : un ou deux indicatifs, séparés par une virgule (ARISS ou W3ADO-1,WIDE2-1)"
        stockage.edit().putString(cleStockage(e.cle), c.joinToString(",")).apply()
        return null
    }

    fun json(): JSONObject = ApiTelemesureAprs.chemins(paquets(), runCatching { suivi() }.getOrDefault(""), ::perso)
}

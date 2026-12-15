/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.CarnetEnLigne
import fr.f4ioz.satcombo.domain.LieuxStation
import fr.f4ioz.satcombo.domain.LieuxStation.Lieu
import fr.f4ioz.satcombo.domain.ProfilsStation
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The station's places on SatMe-PC ([LieuxStation]), kept in `lieux.json`:
 * read from the online log (Wavelog, a read key is enough), or typed by
 * hand; the operator picks the one he is at (the station's locator, the
 * passes computed again) and brings in the satellite contacts of the
 * marked ones ([ImportPc]). Nothing is written to the online log.
 */
class LieuxPc(private val station: StationPc, private val carnet: CarnetPc, private val importe: ImportPc, private val fichier: File,
              private val horloge: () -> Long = System::currentTimeMillis) {

    @Volatile private var lieux: List<Lieu> = runCatching { LieuxStation.lit(fichier.readText()) }.getOrDefault(emptyList())
    @Volatile private var releveMs = 0L
    @Volatile private var dernierImport = ""

    @Synchronized private fun garde(l: List<Lieu>) {
        lieux = l
        runCatching { val tmp = File(fichier.path + ".tmp"); tmp.writeText(LieuxStation.ecrit(l)); tmp.renameTo(fichier) || run { fichier.writeText(LieuxStation.ecrit(l)); true } }
    }

    /** The online log's station locations read again; null when done, else why not. */
    suspend fun releve(): String? {
        val s = station.settings
        if (s.carnetUrl.isBlank() || s.carnetCle.isBlank()) return "renseigne d'abord l'adresse et la clé du carnet en ligne (Réglages)"
        val lus = runCatching { CarnetEnLigne.lieux(s.carnetUrl, s.carnetCle) }.getOrElse { return "le carnet en ligne ne répond pas : " + (it.message ?: it.javaClass.simpleName) }
        val l = lus.mapNotNull { LieuxStation.depuisWavelog(it) }
        if (l.isEmpty()) return "aucun lieu de station dans le carnet en ligne"
        garde(LieuxStation.fusionne(lieux, l)); releveMs = horloge()
        return null
    }

    fun marque(cle: String, actif: Boolean): String? {
        if (lieux.none { it.cle == cle }) return "lieu inconnu"
        garde(lieux.map { if (it.cle == cle) it.copy(actif = actif) else it }); return null
    }

    /** The station goes to this place: its locator becomes the station's. */
    fun choisit(cle: String): String? {
        val l = lieux.firstOrNull { it.cle == cle } ?: return "lieu inconnu"
        return if (station.poseLocator(LieuxStation.locator(l))) null else "« " + LieuxStation.locator(l) + " » n'est pas un locator"
    }

    fun ajoute(nom: String, carres: String, indicatif: String): String? {
        LieuxStation.refus(nom, carres)?.let { return it }
        val c = carres.split(',').joinToString(",") { it.trim().uppercase() }
        if (lieux.any { it.carres.equals(c, true) && it.nom.equals(nom.trim(), true) }) return "ce lieu existe déjà"
        garde(lieux + Lieu(LieuxStation.cleLibre(lieux), nom.trim(), c, indicatif.trim().uppercase(), "", false)); return null
    }

    /** Only a place typed by hand goes: a Wavelog location comes back at the next reading. */
    fun supprime(cle: String): String? {
        val l = lieux.firstOrNull { it.cle == cle } ?: return "lieu inconnu"
        if (l.profil.isNotEmpty()) return "ce lieu vient du carnet en ligne : décoche-le plutôt"
        garde(lieux.filter { it.cle != cle }); return null
    }

    /** The satellite contacts of the marked Wavelog places brought into the log. */
    suspend fun importeMarques(): JSONObject {
        val ids = lieux.filter { it.actif && it.profil.isNotEmpty() }.map { it.profil }
        if (ids.isEmpty()) return JSONObject().put("ok", false).put("erreur", "coche au moins un lieu venu du carnet en ligne")
        val b = importe.depuisEnLigne(ids)
        dernierImport = if (b.message.isNotBlank() && b.lus == 0) b.message
            else b.lus.toString() + " contact(s) lus, " + b.ajoutes + " ajouté(s), " + b.passages + " passage(s) reconstitué(s)" +
                (if (b.inconnus > 0) ", dont " + b.inconnus + " sur des satellites absents du bulletin" else "")
        return JSONObject().put("ok", b.message.isBlank() || b.lus > 0).put("erreur", if (b.lus == 0) b.message else "").put("bilan", dernierImport)
    }

    fun json(): JSONObject {
        val ici = carnet.ici()
        val loc = station.etat.value.locator.uppercase()
        val contacts = carnet.contacts()
        val parLieu = contacts.groupingBy { ProfilsStation.emplacement(it.myLocator, it.myGrids) }.eachCount()
        // The place the station is at: the same locator when one matches, else the same squares.
        val exact = lieux.firstOrNull { LieuxStation.locator(it) == loc }?.cle ?: lieux.firstOrNull { LieuxStation.carres4(it) == ici }?.cle
        return JSONObject().put("locator", loc).put("ici", exact ?: JSONObject.NULL).put("releveMs", releveMs).put("import", dernierImport)
            .put("carnetRegle", station.settings.carnetUrl.isNotBlank() && station.settings.carnetCle.isNotBlank())
            .put("lieux", JSONArray(lieux.map { l ->
                JSONObject().put("cle", l.cle).put("nom", l.nom).put("carres", l.carres).put("indicatif", l.indicatif).put("enLigne", l.profil.isNotEmpty())
                    .put("actif", l.actif).put("contacts", parLieu[LieuxStation.carres4(l)] ?: 0)
                    .put("elements", JSONArray(l.elements.map { JSONArray(listOf(it.key, it.value)) }))
            }))
    }
}

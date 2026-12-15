/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.PrereglageFt
import fr.f4ioz.satcombo.data.PrereglageFt.Prereglage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The « Fréquences FT4/FT8 » presets of this PC ([PrereglageFt]): those delivered and what the operator changed in them, his own, kept in
 * `prereglages-ft.json` beside the catalogue's files. Nothing goes on the network.
 */
class PrereglagesFtPc(private val dossier: File) {
    private val fichier = File(dossier, "prereglages-ft.json")
    private val verrou = Any()
    @Volatile private var garde: PrereglageFt.Fichier? = null

    private fun fichierActuel(): PrereglageFt.Fichier = synchronized(verrou) {
        garde ?: (if (fichier.isFile) PrereglageFt.lis(fichier.readText()) else PrereglageFt.Fichier()).also { garde = it }
    }

    private fun ecrit(f: PrereglageFt.Fichier) = synchronized(verrou) {
        dossier.mkdirs(); fichier.writeText(PrereglageFt.json(f)); garde = f
    }

    fun toutes(): List<Prereglage> = PrereglageFt.fusion(fichierActuel())

    fun trouve(id: String): Prereglage? = toutes().firstOrNull { it.id == id }

    /** Keeps [p] (a new id when it has none): a delivered one is changed apart, an own one replaced or added. Returns why not, or null. */
    fun enregistre(p: Prereglage): String? = synchronized(verrou) {
        val f = fichierActuel()
        val livre = PrereglageFt.LIVRES.any { it.id == p.id }
        val q = if (p.id.isBlank()) p.copy(id = "u-" + java.lang.Long.toString(System.currentTimeMillis(), 36)) else p
        PrereglageFt.verifie(q)?.let { return it }
        if (livre && q.id !in f.supprimes) ecrit(f.copy(modifies = f.modifies + (q.id to q.copy(livre = false, modifie = false))))
        else if (livre) return "préréglage livré supprimé : le rétablir d'abord"
        else ecrit(f.copy(ajoutes = f.ajoutes.filterNot { it.id == q.id } + q.copy(livre = false, modifie = false)))
        null
    }

    /** A copy of [id], as one of the operator's own (« copie » in its name); the new one's id, or null. */
    fun duplique(id: String): String? = synchronized(verrou) {
        val p = trouve(id) ?: return null
        val n = "u-" + java.lang.Long.toString(System.currentTimeMillis(), 36)
        val f = fichierActuel()
        ecrit(f.copy(ajoutes = f.ajoutes + p.copy(id = n, nom = (p.nom + " copie").take(40), livre = false, modifie = false)))
        n
    }

    /** An own preset is removed; a delivered one is hidden (and can be put back). */
    fun supprime(id: String): Boolean = synchronized(verrou) {
        val f = fichierActuel()
        when {
            PrereglageFt.LIVRES.any { it.id == id } -> { ecrit(f.copy(supprimes = f.supprimes + id, modifies = f.modifies - id)); true }
            f.ajoutes.any { it.id == id } -> { ecrit(f.copy(ajoutes = f.ajoutes.filterNot { it.id == id })); true }
            else -> false
        }
    }

    /** A delivered preset put back as delivered (changes and removal forgotten). */
    fun retablis(id: String): Boolean = synchronized(verrou) {
        if (PrereglageFt.LIVRES.none { it.id == id }) return false
        val f = fichierActuel()
        ecrit(f.copy(modifies = f.modifies - id, supprimes = f.supprimes - id)); true
    }

    /** The list for the page; [emetteursConnus]: what is known of each satellite's transmitters, to show the uplink worked out. */
    fun json(emetteursConnus: (Int) -> List<fr.f4ioz.satcombo.data.Transmitter>): JSONObject = JSONObject()
        .put("presets", JSONArray(toutes().map { p ->
            val r = PrereglageFt.resout(p, emetteursConnus(p.norad))
            JSONObject().put("id", p.id).put("norad", p.norad).put("nom", p.nom).put("mode", p.mode).put("descenteHz", p.descenteHz)
                .put("monteeHz", p.monteeHz ?: JSONObject.NULL).put("modePoste", p.modePoste).put("note", p.note).put("inverse", p.inverse)
                .put("livre", p.livre).put("modifie", p.modifie)
                .put("monteeResolueHz", r?.monteeHz ?: JSONObject.NULL).put("inverseResolu", r?.inverse ?: false).put("calculee", r?.calculee ?: false)
        }))
        .put("supprimesLivres", JSONArray(PrereglageFt.LIVRES.filter { l -> toutes().none { it.id == l.id } }.map { it.id }))
}

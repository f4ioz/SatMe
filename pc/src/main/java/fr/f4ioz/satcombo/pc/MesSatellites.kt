/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.data.SatellitePerso
import fr.f4ioz.satcombo.data.SatellitePerso.Entree
import fr.f4ioz.satcombo.data.ServeurGp
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.data.Transmitter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * « Mes satellites » on the PC ([SatellitePerso]): the satellites typed by hand, kept in `mes-satellites.json` beside the
 * catalogue's files, and the transmitters the GP server's group « extra » brings (`extra-emetteurs.json`, downloaded with the
 * elements when that source is ticked). Their elements win over the catalogue's for the same number: a bad or missing entry
 * can be put right here. Nothing is sent anywhere.
 */
class MesSatellites(private val dossier: File, private val telecharge: (String) -> String?, private val serveur: () -> String) {
    private val fichier = File(dossier, "mes-satellites.json")
    private val fichierExtra = File(dossier, "extra-emetteurs.json")
    @Volatile private var liste: List<Entree>? = null
    private val verrou = Any()

    fun toutes(): List<Entree> = synchronized(verrou) {
        liste ?: (if (fichier.isFile) SatellitePerso.lis(fichier.readText()) else emptyList()).also { liste = it }
    }

    private fun ecrit(l: List<Entree>) = synchronized(verrou) {
        dossier.mkdirs(); fichier.writeText(SatellitePerso.json(l)); liste = l
    }

    /** The elements of the entries that have some, for the catalogue (each under its number). */
    fun elements(): List<TleEntry> = toutes().mapNotNull { runCatching { SatellitePerso.elements(it) }.getOrNull() }

    /** The transmitters typed for [catnum], then those of the server's group « extra ». */
    fun emetteurs(catnum: Int): List<Transmitter> =
        (toutes().filter { it.norad == catnum }.flatMap { it.emetteurs } + extra()[catnum].orEmpty()).map { SatellitePerso.transmitter(it) }

    /** Every number with transmitters of its own, for the SDR scale. */
    fun emetteursConnus(): Map<Int, List<Transmitter>> {
        val m = HashMap<Int, List<Transmitter>>()
        for (e in toutes()) if (e.emetteurs.isNotEmpty()) m[e.norad] = emetteurs(e.norad)
        for (n in extra().keys) m.putIfAbsent(n, emetteurs(n))
        return m
    }

    @Volatile private var extraGarde: Pair<Long, Map<Int, List<SatellitePerso.Emetteur>>>? = null
    private fun extra(): Map<Int, List<SatellitePerso.Emetteur>> {
        extraGarde?.let { (t, m) -> if (fichierExtra.lastModified() == t) return m }
        val m = if (fichierExtra.isFile) SatellitePerso.lisExtra(fichierExtra.readText()) else emptyMap()
        extraGarde = fichierExtra.lastModified() to m
        return m
    }

    /** The GP server's `extra-emetteurs.json`, asked with the elements when the group « extra » is a source ticked; what is on disk stays when it does not answer. */
    fun actualiseExtra(sourcesCochees: Set<String>) {
        if ("extra" !in sourcesCochees) return
        val base = ServeurGp.normalise(serveur()); if (base.isEmpty()) return
        val t = runCatching { telecharge("$base/gp/extra-emetteurs.json") }.getOrNull() ?: return
        if (SatellitePerso.lisExtra(t).isEmpty() && !t.contains("\"satellites\"")) return
        runCatching { dossier.mkdirs(); fichierExtra.writeText(t) }
    }

    /**
     * The entries asked by number or address have their elements asked again (the server first: `/gp/catnr/N.json`). Returns
     * how many came; an entry whose source does not answer keeps what it had.
     */
    fun actualise(): Int {
        var n = 0
        val l = toutes().map { e ->
            val t = elementsDe(e) ?: return@map e
            n++; e.copy(elements = t, majMs = System.currentTimeMillis())
        }
        if (n > 0) ecrit(l)
        return n
    }

    private fun elementsDe(e: Entree): String? {
        val adresse = when (e.source) {
            "numero" -> ServeurGp.normalise(serveur()).takeIf { it.isNotEmpty() }?.let { ServeurGp.catnr(it, e.norad) }
            "url" -> e.url.takeIf { it.startsWith("http") && !Catalogue.interdit(it) }
            else -> null
        } ?: return null
        val t = runCatching { telecharge(adresse) }.getOrNull() ?: return null
        return t.takeIf { fr.f4ioz.satcombo.data.LectureElements.lis(it).isNotEmpty() }
    }

    /** Résultat d'un ajout : l'état de la liste ou une erreur à dire. */
    class Resultat(val erreur: String?, val dit: String = "")

    /**
     * Adds or replaces (by number) a satellite. [source]: « elements » (the TLE or OMM in [texte]), « url » ([url]) or « numero »
     * (the GP server's lookup). [emetteurs]: the lines [SatellitePerso.lisEmetteurs] reads.
     */
    fun ajoute(nom: String, norad: Int?, source: String, texte: String, url: String, emetteurs: String): Resultat {
        val nomNet = nom.trim().take(40).replace(Regex("[<>\"]"), "")
        val (em, fautes) = SatellitePerso.lisEmetteurs(emetteurs)
        if (fautes.isNotEmpty()) return Resultat("émetteurs : " + fautes.first() + if (fautes.size > 1) " (+${fautes.size - 1})" else "")
        var elements = ""
        var numero = norad ?: 0
        when (source) {
            "elements" -> {
                if (texte.length > 20_000) return Resultat("texte trop long")
                val lus = fr.f4ioz.satcombo.data.LectureElements.lis(texte)
                if (lus.isEmpty()) return Resultat("éléments illisibles : un TLE (3 lignes avec le nom, ou 2) ou un OMM JSON, avec les sommes de contrôle justes")
                val t = lus.firstOrNull { norad == null || it.catalogNumber == norad } ?: return Resultat("le numéro ${norad} n'est pas dans ces éléments (${lus.first().catalogNumber})")
                numero = t.catalogNumber; elements = texte.trim()
            }
            "url" -> {
                if (!url.startsWith("http")) return Resultat("adresse http(s) attendue")
                if (Catalogue.interdit(url)) return Resultat("jamais CelesTrak depuis SatMe : passez par le serveur GP")
                val t = runCatching { telecharge(url) }.getOrNull() ?: return Resultat("l'adresse ne répond pas")
                val lus = fr.f4ioz.satcombo.data.LectureElements.lis(t)
                if (lus.isEmpty()) return Resultat("rien d'utilisable à cette adresse")
                val c = lus.firstOrNull { norad == null || it.catalogNumber == norad } ?: return Resultat("le numéro ${norad} n'est pas à cette adresse")
                numero = c.catalogNumber; elements = t
            }
            "numero" -> {
                if (norad == null || norad <= 0) return Resultat("numéro NORAD à donner")
                val probe = Entree(nomNet, norad, "numero", "", "", 0L, emptyList())
                elements = elementsDe(probe).orEmpty()
            }
            else -> return Resultat("source inconnue")
        }
        if (numero <= 0 || numero > 999_999_999) return Resultat("numéro NORAD à donner")
        if (nomNet.isEmpty() && source == "numero") return Resultat("un nom à donner")
        val e = Entree(nomNet, numero, source, if (source == "url") url else "", elements, if (elements.isEmpty()) 0L else System.currentTimeMillis(), em)
        ecrit(toutes().filterNot { it.norad == numero } + e)
        val dit = if (elements.isEmpty()) "enregistré, mais le serveur n'a pas (encore) les éléments du $numero : ils seront redemandés à chaque mise à jour" else "enregistré"
        return Resultat(null, dit)
    }

    fun supprime(norad: Int): Boolean { val l = toutes(); if (l.none { it.norad == norad }) return false; ecrit(l.filterNot { it.norad == norad }); return true }

    /** The list for the page: what each entry has. */
    fun json(): JSONObject = JSONObject().put("satellites", JSONArray(toutes().map { e ->
        JSONObject().put("nom", e.nom).put("norad", e.norad).put("source", e.source).put("url", e.url)
            .put("elements", e.elements.isNotEmpty()).put("maj", e.majMs)
            .put("emetteurs", SatellitePerso.texteEmetteurs(e.emetteurs)).put("nbEmetteurs", e.emetteurs.size)
            .put("texte", if (e.source == "elements") e.elements else "")
    })).put("extra", JSONArray(extra().keys.sorted()))
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

/**
 * « Prêt pour le passage » : what the station has ready for the satellite
 * followed, one line per thing (rig, mast, sound source, decoders,
 * recording), and what is missing.
 *
 * Read only: it tells, it never starts anything. « Préparer le passage » is
 * the gesture that mends the sound source, the decoders and the recording.
 */
object FichePret {

    /** [SANS]: not needed here (no mast, no decoder for this transmitter) — neither ready nor missing. */
    enum class Etat { PRET, MANQUE, SANS }

    class Ligne(val cle: String, val nom: String, val etat: Etat, val texte: String)

    /**
     * The station as it stands. [sourceVoulue]: the source the pass calls for
     * (the one « Préparer » would take), null when whatever feeds now will do.
     * [decodeursVoulus]: those the transmitter chosen calls for.
     */
    class Station(
        val posteConnecte: Boolean, val posteSimule: Boolean = false, val posteNom: String = "",
        val rotorConnecte: Boolean = false, val rotorSuit: Boolean = false,
        val sonActif: Boolean = false, val source: String = "", val sourceVoulue: String? = null,
        val decodeursVoulus: List<String> = emptyList(), val decodeursActifs: Set<String> = emptySet(),
        val enregistre: Boolean = false, val enregistrementArme: Boolean = false, val enregistrementAuto: Boolean = false,
    )

    fun lignes(s: Station): List<Ligne> {
        val poste = when {
            !s.posteConnecte -> Ligne("poste", "Poste", Etat.MANQUE, "non connecté : le Doppler n'est pas corrigé sur le poste")
            else -> Ligne("poste", "Poste", Etat.PRET, (s.posteNom.ifBlank { "connecté" }) + if (s.posteSimule) " (simulé)" else "")
        }
        val rotor = when {
            s.rotorConnecte && s.rotorSuit -> Ligne("rotor", "Rotor", Etat.PRET, "connecté, il suit le satellite")
            s.rotorConnecte -> Ligne("rotor", "Rotor", Etat.MANQUE, "connecté, mais le suivi est coupé")
            s.rotorSuit -> Ligne("rotor", "Rotor", Etat.MANQUE, "non connecté")
            else -> Ligne("rotor", "Rotor", Etat.SANS, "pas de rotor en service (antenne fixe ou pointée à la main)")
        }
        val voulue = s.sourceVoulue?.takeIf { it.isNotBlank() }
        val source = when {
            !s.sonActif -> Ligne("source", "Source", Etat.MANQUE, "aucun son reçu" + (voulue?.let { " (à prendre : $it)" } ?: ""))
            voulue != null && voulue != s.source -> Ligne("source", "Source", Etat.MANQUE, s.source.ifBlank { "une autre source" } + " écoutée, ce satellite s'entend par $voulue")
            else -> Ligne("source", "Source", Etat.PRET, s.source.ifBlank { "son reçu" })
        }
        val absents = s.decodeursVoulus.filter { it !in s.decodeursActifs }
        val decodeurs = when {
            s.decodeursVoulus.isEmpty() -> Ligne("decodeurs", "Décodeurs", Etat.SANS, "aucun pour cet émetteur")
            absents.isEmpty() -> Ligne("decodeurs", "Décodeurs", Etat.PRET, SourceAudio.liste(s.decodeursVoulus))
            else -> Ligne("decodeurs", "Décodeurs", Etat.MANQUE, "à lancer : " + SourceAudio.liste(absents))
        }
        val enregistrement = when {
            s.enregistre -> Ligne("enregistrement", "Enregistrement", Etat.PRET, "en cours")
            s.enregistrementArme -> Ligne("enregistrement", "Enregistrement", Etat.PRET, "prévu pour le début du passage")
            s.enregistrementAuto && s.sonActif -> Ligne("enregistrement", "Enregistrement", Etat.PRET, "automatique à chaque passage")
            else -> Ligne("enregistrement", "Enregistrement", Etat.MANQUE, "non prévu")
        }
        return listOf(poste, rotor, source, decodeurs, enregistrement)
    }

    /** What is missing, in the list's order. */
    fun manques(lignes: List<Ligne>): List<Ligne> = lignes.filter { it.etat == Etat.MANQUE }

    /** « Prêt » or « Il manque : le poste, la source » — the card's first words. */
    fun resume(lignes: List<Ligne>): String {
        val m = manques(lignes)
        return if (m.isEmpty()) "Prêt" else "Il manque : " + m.joinToString(", ") { it.nom.lowercase() }
    }
}

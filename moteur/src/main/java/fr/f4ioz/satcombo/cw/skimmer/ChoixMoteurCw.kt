/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

/**
 * **Which CW reader runs**, chosen from the setting and from what the machine can do (pure: the hardware is passed in, so
 * the choice is tested with a simulated one).
 *
 * The setting « IA » of the CW page: `auto`, `gpu`, `cpu`, `classique` or `aucune`.
 *
 * - `auto`: the graphics card when it can be used; else the neural network on the processor when the network is there and
 *   the processor has four cores or more; else the classic decoder.
 * - `gpu`: the card; when it cannot be used, the processor (say so); no network at all: the classic decoder.
 * - `cpu`: the network on the processor (no network at all: the classic decoder).
 * - `classique`: the skimmer's classic decoders only, no neural second stage.
 * - `aucune`: no skimmer: only the single-note classic decoder of the Carnet's card.
 *
 * The fall back when the card fails or is busy later is [fr.f4ioz.satcombo.cw.skimmer.MaterielIa]'s (the processor reads on
 * from the very window that failed); this object only decides what to start with, and how many traces the network follows
 * at once for the power it has.
 */
object ChoixMoteurCw {
    val REGLAGES = listOf("auto", "gpu", "cpu", "classique", "aucune")

    /** What the machine offers. */
    data class Materiel(val gpuUtilisable: Boolean, val gpuNom: String = "", val gpuRaison: String = "", val modeleDisponible: Boolean = true, val coeurs: Int = 4)

    /**
     * [moteur]: what is meant to run (`gpu`, `cpu`, `classique`, `aucune`); [neurones] / [materiel] what to give the skimmer's settings
     * (`materiel` is `auto`, `gpu` or `cpu`); [skimmer] whether the skimmer runs at all; [traces] how many traces the network reads at once;
     * [repli]: it is not what was asked for; [dit]: in words, French.
     */
    data class Choix(val reglage: String, val moteur: String, val neurones: Boolean, val materiel: String, val skimmer: Boolean, val traces: Int,
                     val repli: Boolean, val dit: String)

    fun valide(r: String?): String = if (r in REGLAGES) r!! else if (r == "coupe") "classique" else "auto"

    /** How many traces the network follows at once: a card reads many, the processor few, by cores. */
    fun traces(moteur: String, coeurs: Int): Int = when (moteur) {
        "gpu" -> 12
        "cpu" -> (coeurs / 4).coerceIn(1, ReglagesSkimmer.NEURONES_MAX)
        else -> 0
    }

    fun decide(reglage: String?, m: Materiel): Choix {
        val r = valide(reglage)
        fun c(moteur: String, repli: Boolean, dit: String) = Choix(r, moteur, moteur == "gpu" || moteur == "cpu", if (moteur == "gpu") "gpu" else "cpu",
            moteur != "aucune", traces(moteur, m.coeurs), repli, dit)
        val sansReseau = !m.modeleDisponible
        val cpuOk = m.modeleDisponible
        return when (r) {
            "aucune" -> c("aucune", false, "pas de skimmer : le décodeur classique d'une seule note")
            "classique" -> c("classique", false, "décodeur classique (réseau de neurones coupé)")
            "cpu" -> if (cpuOk) c("cpu", false, "IA sur le processeur (choisi)") else c("classique", true, "réseau de neurones absent : décodeur classique")
            "gpu" -> when {
                m.gpuUtilisable -> c("gpu", false, "IA sur la carte graphique" + (if (m.gpuNom.isNotBlank()) " (" + m.gpuNom + ")" else ""))
                cpuOk -> c("cpu", true, "carte graphique non utilisable" + (if (m.gpuRaison.isNotBlank()) " (" + m.gpuRaison + ")" else "") + " : IA sur le processeur")
                else -> c("classique", true, "ni carte ni réseau de neurones : décodeur classique")
            }
            else -> when { // auto
                m.gpuUtilisable -> c("gpu", false, "automatique : IA sur la carte graphique" + (if (m.gpuNom.isNotBlank()) " (" + m.gpuNom + ")" else ""))
                cpuOk && m.coeurs >= 4 -> c("cpu", false, "automatique : pas de carte utilisable, IA sur le processeur")
                sansReseau -> c("classique", false, "automatique : réseau de neurones absent, décodeur classique")
                else -> c("classique", false, "automatique : processeur trop modeste pour l'IA, décodeur classique")
            }
        }
    }
}

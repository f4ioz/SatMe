/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.json.JSONObject

/**
 * **Where the network runs** (« Skimmer IA » : auto / GPU / CPU): the processor ([ModeleCw]) or, when the program that
 * hosts the skimmer offers one ([fabriqueGpu]: SatMe-PC's CUDA reader), a graphics card.
 *
 * - `auto`: the card when it can be used, else the processor; `gpu`: the card, and the processor when it cannot be
 *   used (the page says so); `cpu`: the processor only.
 * - The card is tried once, on first use. If it fails later (a driver reset, no memory), it is let go for good in
 *   this run and the processor reads on, from the very window that failed: a text is never lost to a card.
 * - What is in use, and why not the card, is always told in words ([etat]).
 */
class MaterielIa(private val cpu: ModeleCw, private val fabriqueGpu: (() -> LecteurCw)? = null) : LecteurCw {
    /** « auto », « gpu » or « cpu » (the setting; changed live). */
    @Volatile var choix: String = "auto"
    @Volatile private var carte: LecteurCw? = null
    @Volatile private var essaye = false
    /** Why the card is not used (empty: it is, or it was not asked for). */
    @Volatile var raisonGpu: String = ""; private set

    /** The reader in use now. */
    fun actif(): LecteurCw {
        if (choix == "cpu" || fabriqueGpu == null) {
            if (choix != "cpu" && raisonGpu.isEmpty()) raisonGpu = "pas de lecteur de carte graphique dans ce programme"
            return cpu
        }
        if (!essaye) synchronized(this) {
            if (!essaye) {
                essaye = true
                try { carte = fabriqueGpu.invoke(); raisonGpu = "" } catch (e: Throwable) { carte = null; raisonGpu = (e.message ?: e.javaClass.simpleName).take(200) }
            }
        }
        return carte ?: cpu
    }

    val utiliseGpu: Boolean get() = actif().gpu
    override val nom: String get() = actif().nom
    override val gpu: Boolean get() = actif().gpu

    private fun <R> avecRepli(f: (LecteurCw) -> R, g: () -> R): R {
        val l = actif()
        if (!l.gpu) return g()
        return try { f(l) } catch (e: Throwable) {
            synchronized(this) { carte = null; raisonGpu = "la carte a échoué en route : " + (e.message ?: e.javaClass.simpleName).take(150) }
            runCatching { (l as? AutoCloseable)?.close() }
            g()
        }
    }

    override fun probabilites(x: FloatArray, t: Int): FloatArray = avecRepli({ it.probabilites(x, t) }, { cpu.probabilites(x, t) })
    override fun probabilitesLot(xs: List<FloatArray>, t: Int): List<FloatArray> = avecRepli({ it.probabilitesLot(xs, t) }, { xs.map { cpu.probabilites(it, t) } })

    /** For the page: the setting, what is used, in words, and why not the card. */
    fun etat(): JSONObject {
        val l = actif()
        val dit = when {
            choix == "cpu" -> "processeur (choisi)"
            l.gpu -> l.nom
            else -> "processeur" + (if (raisonGpu.isNotEmpty()) " — carte non utilisée : $raisonGpu" else "")
        }
        return JSONObject().put("choix", choix).put("utilise", if (l.gpu) "gpu" else "cpu").put("nom", l.nom).put("dit", dit).put("raison", if (choix == "cpu") "" else raisonGpu)
            .put("gpuPossible", fabriqueGpu != null)
    }

    fun ferme() { (carte as? AutoCloseable)?.let { runCatching { it.close() } }; carte = null }

    companion object {
        val CHOIX = listOf("auto", "gpu", "cpu")
        fun choixValide(c: String?) = if (c in CHOIX) c!! else "auto"
    }
}

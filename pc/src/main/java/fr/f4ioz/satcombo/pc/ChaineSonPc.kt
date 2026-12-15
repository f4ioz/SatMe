/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.MemoirePoste
import fr.f4ioz.satcombo.station.ChaineSon
import fr.f4ioz.satcombo.station.Ft8EmissionCoeur
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The PC's side of « Pourquoi pas de modulation ? »: the output card SatMe sends FT8/FT4 to (set, or the rig's found by name, its number
 * now, held by another program) and that card's own playback volume, read with `amixer` (Linux; the card found by its name, never by a
 * number that may have changed). Reading never changes anything; [prendCarte] and [regleMixer] are only called on a click (or by
 * « Tester en émission », which the operator started).
 */
class ChaineSonPc(
    private val emission: () -> EmissionPostePc?,
    /** The cards present now (Java's names). */
    private val cartes: () -> List<String>,
    /** The rig's card as recognised (its USB place), null when none. */
    private val carteDuPoste: () -> String?,
    /** The sound goes through the network link / the rig is simulated: no card of the PC. */
    private val reseau: () -> Boolean,
    private val simule: () -> Boolean,
    private val racine: File = File("/"),
    /** Runs `amixer` with these arguments; its output, null when it failed. Replaced by the tests. */
    private val amixer: (List<String>) -> String? = ::lanceAmixer,
) : Ft8EmissionCoeur.CoteCarte {

    override fun carte(): ChaineSon.Carte? {
        val em = emission() ?: return null
        if (simule()) return ChaineSon.Carte(ChaineSon.EtatCarte.SIMULE)
        if (reseau()) return ChaineSon.Carte(ChaineSon.EtatCarte.RESEAU)
        val voulue = em.carteVoulue()
        if (voulue.isBlank()) return ChaineSon.Carte(ChaineSon.EtatCarte.AUCUNE)
        val noms = runCatching { cartes().distinct() }.getOrDefault(emptyList())
        val poste = runCatching { carteDuPoste() }.getOrNull().orEmpty()
        val index = { n: String -> runCatching { CartesSonLinux.indexParNom(racine, n) }.getOrNull() }
        return when (val c = MemoirePoste.carteActuelle(voulue, noms, "de sortie")) {
            is MemoirePoste.Carte.Trouvee -> {
                val err = em.erreurSortie
                when {
                    c.nom != voulue -> ChaineSon.Carte(ChaineSon.EtatCarte.RENUMEROTEE, voulue,
                        place(voulue) + " → " + place(c.nom), c.nom, index(c.nom))
                    CarteOccupee.estOccupee(err) -> ChaineSon.Carte(ChaineSon.EtatCarte.OCCUPEE, voulue, err, index = index(voulue))
                    err.isNotBlank() && err.contains("carte") -> ChaineSon.Carte(ChaineSon.EtatCarte.ERREUR, voulue, err,
                        if (poste.isNotBlank() && poste != voulue) poste else "", index(voulue))
                    else -> ChaineSon.Carte(ChaineSon.EtatCarte.OK, voulue, index = index(voulue))
                }
            }
            is MemoirePoste.Carte.Absente -> {
                val occ = runCatching { CarteOccupee.diagnostic(racine, voulue, emptyList()) }.getOrNull()
                if (occ != null) ChaineSon.Carte(ChaineSon.EtatCarte.OCCUPEE, voulue, occ)
                else ChaineSon.Carte(ChaineSon.EtatCarte.ABSENTE, voulue, c.message, poste.takeIf { it.isNotBlank() && it in noms && it != voulue }.orEmpty())
            }
            MemoirePoste.Carte.Aucune -> ChaineSon.Carte(ChaineSon.EtatCarte.AUCUNE)
        }
    }

    /** « hw:2 » from « CODEC [plughw:2,0] ». */
    private fun place(n: String) = CartesSonLinux.numero(n)?.let { "hw:" + it.first } ?: n

    /** The ALSA number of the output card, by its name. */
    private fun indexSortie(): Int? {
        val em = emission() ?: return null
        if (reseau() || simule()) return null
        val v = em.carteVoulue().ifBlank { return null }
        val present = fr.f4ioz.satcombo.audio.RepriseCarte.retrouve(v, runCatching { cartes().distinct() }.getOrDefault(emptyList())) ?: v
        return CartesSonLinux.indexParNom(racine, present)
    }

    override fun mixer(): ChaineSon.Mixer? {
        val n = indexSortie() ?: return null
        val sortie = amixer(listOf("-c", n.toString(), "scontents")) ?: return null
        return ChaineSon.choisitMixer(ChaineSon.litAmixer(sortie))
    }

    override fun carteReglee(): String = emission()?.carte.orEmpty()

    override fun prendCarte(nom: String?): String? {
        val em = emission() ?: return "émission du poste indisponible"
        val cible = nom ?: carte()?.let { c -> c.proposee.ifBlank { null } } ?: return "aucune carte du poste trouvée à sa place"
        em.prendCarte(cible)
        return null
    }

    override fun regleMixer(pourcent: Int, actif: Boolean): String? {
        val n = indexSortie() ?: return "carte de sortie inconnue : volume non changé"
        val m = mixer() ?: return "volume de la carte non lu : rien changé"
        val p = pourcent.coerceIn(0, 100)
        amixer(listOf("-c", n.toString(), "sset", m.controle, "$p%", if (actif) "unmute" else "mute"))
            ?: return "amixer a refusé de changer « ${m.controle} »"
        return null
    }

    companion object {
        /** `amixer` with a time limit (2 s); null when absent or failed. Never a shell: the arguments as they are. */
        fun lanceAmixer(args: List<String>): String? = runCatching {
            val p = ProcessBuilder(listOf("amixer") + args).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().use { it.readText() }
            if (!p.waitFor(2, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            if (p.exitValue() != 0) null else sortie
        }.getOrNull()
    }
}

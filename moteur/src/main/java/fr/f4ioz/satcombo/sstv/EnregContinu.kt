/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

/**
 * « Toujours enregistrer le son pendant le décodage SSTV »: the sound the decoder hears is kept, one file per
 * listening session cut into slices of an hour at most, so that a picture that did not come out can be decoded
 * again. What it keeps is bounded: 14 days and 20 GB by default.
 *
 * Only a recording made by this function is ever a candidate, never a pass's recording, and never one that holds a
 * picture kept, that the operator marked to keep, or that the passage journal names.
 */
object EnregContinu {

    const val TRANCHE_MS = 3_600_000L
    const val JOURS_DEFAUT = 14
    const val GO_DEFAUT = 20

    /** A listening session as it should be cut: true when a recording started at [debutMs] must give way to a new one at [maintenantMs]. */
    fun trancheFinie(debutMs: Long, maintenantMs: Long): Boolean = maintenantMs - debutMs >= TRANCHE_MS

    data class Reglages(
        /** Kept this many days (0: no limit of age). */
        val jours: Int = JOURS_DEFAUT,
        /** Kept under this size in all, GB (0: no limit of size). */
        val maxGo: Int = GO_DEFAUT,
    ) { val actif: Boolean get() = jours > 0 || maxGo > 0 }

    enum class Raison { EN_COURS, IMAGE, GARDE, JOURNAL }

    data class Plan(
        /** To delete, oldest first. */
        val supprimer: List<RetentionSon.Fichier>,
        /** Kept although old or heavy, and why. */
        val proteges: Map<String, Raison>,
        val total: Int, val octets: Long,
    ) { val octetsLiberes: Long get() = supprimer.sumOf { it.octets } }

    /**
     * What [r] would delete among [fichiers] (the recordings this function made, nothing else).
     * [liees]: each recording's pictures (their sidecars); [gardes]: pictures and recordings marked to keep;
     * [journal]: recordings the passage journal names; [enCours]: the one being written.
     */
    fun plan(r: Reglages, fichiers: List<RetentionSon.Fichier>, liees: Map<String, List<String>>, gardes: Set<String>,
             journal: Set<String>, enCours: Set<String>, maintenant: Long): Plan {
        val l = fichiers.sortedBy { RetentionSon.debut(it) }
        val proteges = LinkedHashMap<String, Raison>()
        val libres = l.filter { f ->
            val images = liees[f.nom].orEmpty()
            val raison = when {
                f.nom in enCours -> Raison.EN_COURS
                images.isNotEmpty() -> Raison.IMAGE
                f.nom in gardes -> Raison.GARDE
                f.nom in journal -> Raison.JOURNAL
                else -> null
            }
            if (raison != null) proteges[f.nom] = raison
            raison == null
        }
        val out = ArrayList<RetentionSon.Fichier>()
        if (r.jours > 0) out += libres.filter { maintenant - maxOf(RetentionSon.debut(it), it.modifieMs) > r.jours * 86_400_000L }
        if (r.maxGo > 0) {
            val max = r.maxGo * 1_073_741_824L
            var total = l.sumOf { it.octets } - out.sumOf { it.octets }
            for (f in libres) {
                if (total <= max) break
                if (f in out) continue
                out += f; total -= f.octets
            }
        }
        return Plan(out.sortedBy { RetentionSon.debut(it) }, proteges, l.size, l.sumOf { it.octets })
    }

    /** The names of the recordings this function made (one per line, # for a comment). */
    fun lit(t: String?): Set<String> = t.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toCollection(LinkedHashSet())
}

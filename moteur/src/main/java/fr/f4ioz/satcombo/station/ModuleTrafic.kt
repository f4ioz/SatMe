/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

/**
 * One way of working at a time on one rig (one sound card): CW and FT4 are not done together. The decoders that listen to the
 * rig's sound, and the rig's modes each one can work in. Activating a module stops, on the same rig only, the decoders that
 * cannot work in the mode it asks for; the rig's mode follows the module activated (see the PC's station).
 *
 * FT8 and FT4 decoded together (« + FT4 ») are one decoder here: compatible with each other.
 */
object ModuleTrafic {

    /** The rig's modes, by family: what a decoder needs, not the exact sideband (that is the transponder's). */
    enum class Famille { CW, BLU, BLU_DONNEES, FM }

    enum class Decodeur(val nom: String, val voulu: Famille, val compatibles: Set<Famille>) {
        CW("CW", Famille.CW, setOf(Famille.CW)),
        FT("FT4/FT8", Famille.BLU_DONNEES, setOf(Famille.BLU, Famille.BLU_DONNEES)),
        PHONIE("phonie", Famille.BLU, setOf(Famille.BLU, Famille.FM)),
        APRS("APRS", Famille.FM, setOf(Famille.FM)),
        SSTV_FM("SSTV (FM)", Famille.FM, setOf(Famille.FM)),
        SSTV_BLU("SSTV (BLU)", Famille.BLU, setOf(Famille.BLU, Famille.BLU_DONNEES)),
    }

    /** The decoders of [actifs] to stop when [active] is switched on: those that cannot work in the mode it asks for. */
    fun aArreter(active: Decodeur, actifs: Collection<Decodeur>): List<Decodeur> =
        actifs.filter { it != active && active.voulu !in it.compatibles }

    /** The page's line: « décodeur CW arrêté : le poste passe en USB pour le FT4 ». Null when nothing was stopped. */
    fun ligneArret(arretes: List<Decodeur>, mode: String, pour: String): String? =
        if (arretes.isEmpty()) null
        else "décodeur" + (if (arretes.size > 1) "s " else " ") + arretes.joinToString(", ") { it.nom } +
            (if (arretes.size > 1) " arrêtés" else " arrêté") + " : le poste passe en $mode pour $pour"
}

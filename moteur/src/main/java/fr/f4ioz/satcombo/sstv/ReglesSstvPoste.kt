/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import java.util.Locale
import kotlin.math.roundToInt

/**
 * The rules an SSTV picture sent through the rig obeys (the sound to its USB card, its PTT held by SatMe's rig chain),
 * on top of the rig chain's own guards: an explicit confirmation, a callsign, the rig's transmit frequency known and in
 * an amateur band, never the ISS's 145.800, the satellite sub-bands only when « vers un satellite » is ticked, a sound
 * level bounded, and a programme shorter than the rig's time-out (the PTT would drop in the middle of the picture).
 */
object ReglesSstvPoste {

    /** The sound sent to the rig: between these levels (dB below full scale), never louder (ALC, splatter). */
    const val NIVEAU_MIN_DB = -40
    const val NIVEAU_MAX_DB = -3

    data class Demande(
        val frequenceHz: Long?,
        val secondes: Double,
        val indicatif: String,
        val niveauDb: Int,
        /** The rig's time-out (s): the PTT is released after it whatever is being sent. */
        val totS: Int,
        val versSatellite: Boolean,
        val confirme: Boolean,
    )

    /** Why [d] may not go out through the rig, or null. */
    fun refus(d: Demande): String? {
        val f = d.frequenceHz
        val dans = { b: ReglesSstvRf.Bande -> f != null && f in b.basHz..b.hautHz }
        return when {
            !d.confirme -> "émission non confirmée"
            !ReglesSstvRf.indicatifValide(d.indicatif) -> "indicatif manquant : le donner dans Réglages › Station avant toute émission"
            d.niveauDb !in NIVEAU_MIN_DB..NIVEAU_MAX_DB -> "niveau du son vers le poste hors de $NIVEAU_MIN_DB…$NIVEAU_MAX_DB dB"
            d.secondes <= 0.0 -> "rien à émettre"
            f == null -> "fréquence d'émission du poste inconnue (CAT) : rien n'est émis"
            ReglesSstvRf.BANDES.none(dans) -> "fréquence du poste hors des bandes amateur (" + "%.4f".format(Locale.FRANCE, f / 1e6) + " MHz)"
            kotlin.math.abs(f - ReglesSstvRf.ISS_HZ) < ReglesSstvRf.ISS_DEMI_CANAL_HZ -> "145,800 MHz (ISS) : jamais d'émission sur cette fréquence"
            ReglesSstvRf.SATELLITES.any(dans) && !d.versSatellite ->
                "le poste est dans la sous-bande " + ReglesSstvRf.SATELLITES.first(dans).nom + " : seulement en choisissant « vers un satellite »"
            d.secondes + 2 > d.totS -> "le programme dure %d s : le poste relâche son PTT au bout de %d s (Réglages › Poste, temps maximal d'émission) ; un mode plus court"
                .format(Locale.FRANCE, d.secondes.roundToInt(), d.totS)
            d.secondes + 1 > ReglesSstvRf.DUREE_MAX_S -> "le programme dure %d s : %d s au plus".format(Locale.FRANCE, d.secondes.roundToInt(), ReglesSstvRf.DUREE_MAX_S)
            else -> null
        }
    }
}

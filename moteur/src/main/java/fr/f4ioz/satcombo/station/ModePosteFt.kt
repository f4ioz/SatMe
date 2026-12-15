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
 * The rig's mode when the operator starts FT8/FT4 on a linear satellite: who has the last word between the CW tab and the
 * FT8/FT4 tab. The rule is the operator's **last gesture**:
 *  - starting the FT8/FT4 decoder (or choosing FT8/FT4 in its tab) puts both legs back in the transponder's mode (USB/LSB,
 *    with -D when the transmission wants it) and gives back an uplink held in CW by the CW tab — when SatMe-PC drives the rig;
 *  - « Passer la montée en CW » in the CW tab afterwards holds the uplink in CW again, and FT8/FT4 then only warns.
 *
 * Never a write while the rig is keyed or holds its own CW text, nor while the operator holds the dial (« Maintien », QO-100 at
 * the rig): then it only says what to do. Pure: the station reads the rig and writes it.
 */
object ModePosteFt {

    enum class Action {
        /** Give back the uplink held in CW (if it is) and arm the rig again in the transponder's modes. */
        REMET,
        /** Nothing written: the rig is the operator's (or keyed); [Decision.texte] says what to do. */
        AVERTIT,
        /** Nothing to do (not a linear satellite, nothing in CW, nothing known). */
        RIEN,
    }

    data class Decision(val action: Action, val texte: String? = null)

    /** CW, as the rig's mode is read (« CW », « CW-R »). */
    fun estCw(mode: String?): Boolean = mode != null && mode.uppercase().startsWith("CW")

    /**
     * The operator starts FT8/FT4 ([modeFt]). [lineaire]: the satellite followed has a linear transponder (an SSB downlink);
     * [pilote]: SatMe-PC drives the rig (Doppler loop on, no hold); [emission]: keyed or a CW text going out; [monteeTenue]:
     * the CW tab holds the uplink in CW; [descente], [montee]: the modes read on each leg (null: not read); [voulu]: the
     * transponder's modes, said for the page (« USB », « USB (montée en LSB) »).
     */
    fun auDemarrage(lineaire: Boolean, pilote: Boolean, emission: Boolean, monteeTenue: Boolean,
                    descente: String?, montee: String?, voulu: String, modeFt: String): Decision {
        if (!lineaire) return Decision(Action.RIEN)
        val enCw = monteeTenue || estCw(descente) || estCw(montee)
        if (!enCw) return Decision(Action.RIEN)
        if (emission) return Decision(Action.AVERTIT, "le poste émet : son mode n'est pas changé maintenant ; " + aFaire(descente, montee, monteeTenue, voulu))
        if (!pilote) return Decision(Action.AVERTIT, aFaire(descente, montee, monteeTenue, voulu))
        return Decision(Action.REMET, "poste remis en $voulu pour le $modeFt")
    }

    /**
     * The warning of the FT8/FT4 tab while the decoder runs ([enMarche]) and the rig stays in CW: a cause of « strong signals,
     * nothing decoded » (a CW filter lets no FT4 through) or of an FT4 transmission keyed in CW. Null when nothing to say.
     */
    fun avertissement(enMarche: Boolean, lineaire: Boolean, monteeTenue: Boolean, descente: String?, montee: String?, voulu: String): String? {
        if (!enMarche || !lineaire) return null
        if (!monteeTenue && !estCw(descente) && !estCw(montee)) return null
        return aFaire(descente, montee, monteeTenue, voulu)
    }

    private fun aFaire(descente: String?, montee: String?, monteeTenue: Boolean, voulu: String): String = when {
        estCw(descente) -> "le poste est en CW (filtre CW : le FT4/FT8 ne passe pas) : repasse-le en $voulu, ou rends la main au pilote"
        monteeTenue -> "la montée est tenue en CW par l'onglet CW : l'émission FT4/FT8 partirait en CW ; « Remettre le mode d'origine » dans l'onglet CW, ou relance l'écoute FT4/FT8"
        else -> "la montée du poste est en CW : l'émission FT4/FT8 partirait en CW ; repasse-la en $voulu, ou rends la main au pilote"
    }
}

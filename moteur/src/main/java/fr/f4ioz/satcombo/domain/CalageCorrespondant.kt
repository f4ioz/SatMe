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
 * « Se caler sur le correspondant » on a linear transponder: the uplink shift that makes my echo fall on the note of a station heard.
 * Pure: it computes, it never keys nor writes; the caller applies the shift on the operator's click and the Doppler loop holds it.
 *
 * My echo is where it was last measured, moved by any uplink change since (non-inverting transponder: the echo follows the uplink;
 * inverting: it goes the other way; LSB or CW-R reception turns the audio round). Without a measure, my echo is taken at my own CW
 * note — where it sounds once the uplink is aligned. The shift itself is [AlignementMontee.evalue] with the station's note as target.
 */
object CalageCorrespondant {
    /** An echo measured earlier: its pitch (Hz, audio) and the uplink shift in force when it was measured (Hz). */
    data class EchoMesure(val hz: Double, val txHz: Long)

    /** The audio pitch of my echo now, from [echo] measured under another uplink shift, else my own note [monTonHz]. */
    fun echoMaintenant(echo: EchoMesure?, monTonHz: Double, txActuelHz: Long, inverse: Boolean, signeRx: Int): Double =
        if (echo == null) monTonHz else echo.hz + (txActuelHz - echo.txHz).toDouble() * (if (inverse) -1 else 1) * signeRx

    /** The verdict: [decision] as [AlignementMontee.Decision], my echo now [echoHz], the station's note [noteHz], the shift to add. */
    data class Calage(
        val decision: AlignementMontee.Decision, val echoHz: Double, val noteHz: Double,
        val deltaHz: Long, val nouveauTxHz: Long, val depuisEcho: Boolean,
    )

    /**
     * The uplink shift that brings my echo onto [saNoteHz]: [echo] the last echo measured (null: none, my note [monTonHz] is used),
     * [inverse] the transponder inverts (null: unknown, nothing proposed), [signeRx] from [AlignementMontee.signeReception],
     * [txActuelHz] the uplink shift now, [plafondHz] its ceiling.
     */
    fun calcule(saNoteHz: Double, echo: EchoMesure?, monTonHz: Double, inverse: Boolean?, signeRx: Int?, txActuelHz: Long, plafondHz: Int): Calage {
        if (inverse == null || signeRx == null || signeRx == 0 || !saNoteHz.isFinite() || saNoteHz <= 0)
            return Calage(AlignementMontee.Decision.INVALIDE, monTonHz, saNoteHz, 0L, txActuelHz, echo != null)
        val e = echoMaintenant(echo, monTonHz, txActuelHz, inverse, signeRx)
        val ev = AlignementMontee.evalue(e, saNoteHz, inverse, signeRx, txActuelHz, plafondHz)
        return Calage(ev.decision, e, saNoteHz, ev.deltaHz, ev.nouveauTxHz, echo != null)
    }
}

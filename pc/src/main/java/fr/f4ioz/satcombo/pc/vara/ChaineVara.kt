/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import fr.f4ioz.satcombo.domain.GardeQo100
import fr.f4ioz.satcombo.domain.MonteeQo100
import fr.f4ioz.satcombo.domain.Qo100
import fr.f4ioz.satcombo.pc.EmissionBandeEtroitePc
import org.json.JSONObject

/**
 * The transmit chain VARA SAT's sound goes through: what SatMe-PC already has for QO-100's narrow band (the Pluto on
 * 2.4 GHz, [EmissionBandeEtroitePc]), seen as the few things the session needs. The modem's `PTT ON` keys **this**
 * and nothing else; its audio (the virtual card [PontSonVara.TX]) is the chain's sound source.
 */
interface ChaineVara {
    /** Null when the chain could be keyed now (callsign, band plan, no other transmission, no LEILA…), else why not. */
    fun refus(): String?
    /** Sets the chain for VARA: digital mode, the modem's sound as source, the level guard on. Null when done, else why not. */
    fun prepare(): String?
    /** Keys for the modem; [confirme]: the operator confirmed an over on the air. Null once keyed, else why not. */
    fun appuie(distant: Boolean, adresse: String, confirme: Boolean): String?
    /** The modem is still keyed: feeds the chain's watchdog. */
    fun vie(): Boolean
    fun relache(raison: String)
    val emet: Boolean
    /** What the card shows: where it goes (« charge », « air », « simulation »), the gain, the level against the beacon, the uplink. */
    fun etat(): JSONObject
}

/** The Pluto's chain, through the narrow-band transmitter. */
class ChaineBePluto(private val be: EmissionBandeEtroitePc) : ChaineVara {
    private val client = "vara-sat"

    private fun descenteHz() = Qo100.descenteDepuisMontee(be.cadranHz)

    override fun refus(): String? {
        // The digital segment only (the mixed one, where Mode.NUM would also go, is for contests and voice), 2.7 kHz at most.
        val d = descenteHz()
        if (!GardeQo100.numerique(d)) return "VARA SAT n'émet que dans le segment numérique de QO-100 (descente ${MonteeQo100.mhz(d)} MHz : accorder le cockpit sur un signal numérique)"
        val seg = Qo100.segment(d)
        if (seg != null && seg.largeurMaxHz in 1 until LARGEUR_HZ) return "le segment (${seg.largeurMaxHz} Hz) est plus étroit que VARA SAT"
        return be.refus(MonteeQo100.Mode.NUM, be.cadranHz)
    }

    override fun prepare(): String? {
        if (be.emet) return "la chaîne émet déjà"
        // The level guard (the signal must not come back stronger than the beacon) is turned on for the session; the gain stays under
        // every cap of the chain (its own, the shared one, the profile's, −40 dB on a dummy load).
        val r = be.reglage(mapOf("mode" to "num", "source" to "carte", "carte" to PontSonVara.CARTE_TX, "garde" to "1", "gardeSeuil" to "0"), local = true)
        return if (r.optBoolean("ok", true)) null else r.optString("erreur", "chaîne non réglée")
    }

    override fun appuie(distant: Boolean, adresse: String, confirme: Boolean): String? = be.appuie(client, distant, adresse, confirme)
    override fun vie(): Boolean = be.vie(client)
    override fun relache(raison: String) = be.relache(raison)
    override val emet: Boolean get() = be.emet

    override fun etat(): JSONObject {
        val j = be.json(client)
        return JSONObject().put("destination", j.optString("destination")).put("gainDb", j.opt("gainEffectif") ?: JSONObject.NULL)
            .put("niveau", j.opt("niveau") ?: JSONObject.NULL).put("garde", j.opt("garde") ?: JSONObject.NULL)
            .put("descente", descenteHz()).put("montee", be.cadranHz)
    }

    companion object {
        /** The widest VARA SAT signal asked of a segment (Hz): the narrow band allows 2.7 kHz. */
        const val LARGEUR_HZ = 1_500
    }
}

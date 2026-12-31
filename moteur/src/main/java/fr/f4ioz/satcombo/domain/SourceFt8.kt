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
 * Where the FT8/FT4 decoder takes its sound, apart from the other decoders (SSTV, the QO-100 channels): « Auto » (the decoders'
 * common input, as before), « SDR » (the receiver's demodulated sound, whatever the common input carries) or « Son du poste »
 * (the rig's own sound card, opened for FT8 alone when the common input carries the receiver). A source that does not play
 * is said, with the one gesture that mends it; never a silent switch to the other one. Receive only: nothing here retunes the
 * receiver nor touches the rig.
 */
object SourceFt8 {

    const val AUTO = "auto"
    const val SDR = "sdr"
    const val POSTE = "poste"
    val CHOIX = listOf(AUTO, SDR, POSTE)

    /** A stored or asked value, [AUTO] when unknown. */
    fun lit(v: String?): String = v?.trim()?.lowercase()?.takeIf { it in CHOIX } ?: AUTO

    /** How the sound reaches the decoder. */
    enum class Voie {
        /** The decoders' common input (the card or the receiver it carries). */
        COMMUNE,
        /** The receiver's sound, straight from it. */
        SDR,
        /** The rig's card, opened for FT8 alone. */
        POSTE_PROPRE,
        /** Nothing: [Decision.message] says why. */
        AUCUNE,
    }

    /** The gesture that mends a source that does not play: the rig's sound settings, the SDR tab, nothing. */
    const val GESTE_SON_POSTE = "son-poste"
    const val GESTE_SDR = "sdr"

    /** What is known now. */
    data class Etat(
        /** The decoders' common input runs. */
        val entreeActive: Boolean = false,
        /** It carries the receiver (the dongle took it). */
        val entreeEstSdr: Boolean = false,
        /** The card it carries (its name), "" when none or the receiver. */
        val entreeCarte: String = "",
        /** The receiver's sound came lately. */
        val sdrJoue: Boolean = false,
        /** The rig's card (recognised, else the one chosen in « Son du poste »), null when none is known. */
        val cartePoste: String? = null,
        /** The rig's sound is not a card but its network audio: it opens only as the common input. */
        val posteVirtuel: Boolean = false,
        /** The rig's card would not open for FT8 (why), "" when it did or was not tried. */
        val erreurPoste: String = "",
        /** « Libérer la carte son » was asked: SatMe holds the rig's card no more until it is connected again. */
        val carteLiberee: Boolean = false,
    )

    /**
     * The way chosen, the chain it is ([cle]: [SDR] or [POSTE], "" when nothing plays) and, when nothing plays, why and the
     * gesture that mends it.
     */
    data class Decision(val voie: Voie, val cle: String, val message: String = "", val geste: String = "")

    fun decide(choix: String, e: Etat): Decision = when (lit(choix)) {
        SDR -> if (e.sdrJoue) Decision(Voie.SDR, SDR)
            else Decision(Voie.AUCUNE, "", "Source SDR choisie, mais le récepteur SDR ne joue pas : le démarrer (onglet SDR), ou choisir « Son du poste ».", GESTE_SDR)
        POSTE -> when {
            e.entreeActive && !e.entreeEstSdr && e.cartePoste != null && e.entreeCarte == e.cartePoste -> Decision(Voie.COMMUNE, POSTE)
            e.cartePoste == null -> Decision(Voie.AUCUNE, "",
                "Source « Son du poste » choisie, mais aucune carte son du poste n'est connue : la brancher, puis la choisir dans Réglages › Son du poste.", GESTE_SON_POSTE)
            e.carteLiberee -> Decision(Voie.AUCUNE, "",
                "La carte son du poste a été libérée : « Connecter » dans Réglages › Son du poste pour la reprendre.", GESTE_SON_POSTE)
            e.posteVirtuel -> Decision(Voie.AUCUNE, "",
                "Le son du poste arrive par le réseau : il ne s'ouvre que comme entrée des décodeurs (Réglages › Son du poste), ou choisir « SDR ».", GESTE_SON_POSTE)
            e.erreurPoste.isNotBlank() -> Decision(Voie.AUCUNE, "",
                "La carte son du poste ne s'ouvre pas : " + e.erreurPoste + ". La vérifier dans Réglages › Son du poste.", GESTE_SON_POSTE)
            else -> Decision(Voie.POSTE_PROPRE, POSTE)
        }
        // As before: what the common input carries, nothing said when it is stopped (the reception's own diagnosis says it).
        else -> if (!e.entreeActive) Decision(Voie.AUCUNE, "") else Decision(Voie.COMMUNE, if (e.entreeEstSdr) SDR else POSTE)
    }

    /**
     * The suffix of a setting kept per chain (the slots' lateness, the frequency offset of our own return): the receiver's chain
     * and the rig's differ. The rig's keeps the key used before this choice existed.
     */
    fun suffixe(cle: String): String = if (cle == SDR) "_sdr" else ""

    /** The choice in words, for a profile's step. */
    fun nom(choix: String): String = when (lit(choix)) { SDR -> "SDR"; POSTE -> "son du poste"; else -> "auto" }
}

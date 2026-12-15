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
 * The locator of a station when its own messages gave none: a callsign with a prefix (« SM/R1CR », type 4 message of the 77 bits) cannot
 * carry its square, so the contact would be logged with none. It is looked for, in this order, in the other FT4/FT8 messages of the same
 * station (its bare callsign), in the log, then (asked in the background) at QRZ. A typed locator is never replaced.
 */
object LocatorPartenaire {
    const val ORIGINE_FLUX = "FT4/FT8 (autre message)"
    const val ORIGINE_CARNET = "CARNET"
    const val ORIGINE_QRZ = "QRZ (indicatif de base)"

    private val CARRE = Regex("^[A-R]{2}[0-9]{2}([A-X]{2})?$")

    /** A locator of 4 or 6 characters, nothing else. */
    fun valide(s: String?): Boolean = s != null && s.trim().uppercase().let { it != "RR73" && CARRE.matches(it) }  // « RR73 » is the end of a contact, not a square

    /** The callsign without its prefix or suffix (« SM/R1CR », « F4IOZ/P », « <SM/R1CR> » → the part that is the callsign). */
    fun base(indicatif: String): String = Ft8Qso.base(indicatif)

    /** The locator of [indicatif] (or of its bare callsign) in the messages heard ([appelant], [locator]); null when none valid. */
    fun dansFlux(indicatif: String, messages: List<Pair<String?, String?>>): String? {
        val b = base(indicatif)
        return messages.firstOrNull { (de, lo) -> de != null && base(de) == b && valide(lo) }?.second?.trim()?.uppercase()
    }

    /** What the QRZ answer is worth when [indicatif] has a prefix or a suffix: the home of the bare callsign, not where it transmits from. */
    fun origineQrz(indicatif: String): String {
        val c = indicatif.trim().uppercase().removePrefix("<").removeSuffix(">")
        val b = base(c)
        return if (c == b) ORIGINE_QRZ else "$ORIGINE_QRZ : domicile de $b, pas forcément le lieu d'émission de $c"
    }
}

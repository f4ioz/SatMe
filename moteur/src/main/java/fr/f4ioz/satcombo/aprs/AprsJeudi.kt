/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

/**
 * #APRSThursday (aprsph.net/aprsthursday): a net held every Thursday, 00:00 to 23:59 UTC, to grow message
 * traffic on APRS. One checks in with an APRS message:
 *  - **to ANSRVR**, text « CQ HOTG your message »: the group server copies it to everyone who joined in the
 *    last 12 hours (« U HOTG » leaves, « K HOTG » stays subscribed without alerting the group);
 *  - **to APRSPH**, text « HOTG your message »: logged on the net's page and *not* sent on to the group —
 *    the net's own way « to help reduce the load on the APRS RF network », the right one over a satellite.
 * The hashtag is added by the net's bot; no message number or length is set by the pages (APRS: 67 characters).
 */
object AprsJeudi {

    /** One of the net's messages: the addressee, what the text starts with, and whether the operator adds words. */
    data class Modele(val cle: String, val dest: String, val prefixe: String, val libre: Boolean)

    val MODELES = listOf(
        Modele("aprsph", "APRSPH", "HOTG ", true),
        Modele("ansrvr", "ANSRVR", "CQ HOTG ", true),
        Modele("garder", "ANSRVR", "K HOTG", false),
        Modele("quitter", "ANSRVR", "U HOTG", false),
    )

    fun modele(cle: String?): Modele? = MODELES.firstOrNull { it.cle == cle }

    private const val JOUR_MS = 86_400_000L

    /** 1 January 1970 was a Thursday: a day number divisible by 7. */
    private fun jour(t: Long) = Math.floorDiv(t, JOUR_MS)

    /** It is Thursday in UTC at [t] (ms). */
    fun estJeudi(t: Long): Boolean = Math.floorMod(jour(t), 7L) == 0L

    /** The last millisecond of the Thursday [t] is in (23:59:59.999 UTC); [t] must be a Thursday. */
    fun finJeudiMs(t: Long): Long = (jour(t) + 1) * JOUR_MS - 1

    /** The start of the next Thursday after [t] (00:00 UTC), whatever day [t] is. */
    fun prochainDebutMs(t: Long): Long {
        val j = jour(t)
        val k = j + (7 - Math.floorMod(j, 7L))
        return k * JOUR_MS
    }

    /** The message text of [m] for [message]: ASCII, 67 characters at most. */
    fun texte(m: Modele, message: String): String =
        AprsEmission.ascii(m.prefixe + (if (m.libre) message.trim() else "")).take(AprsEmission.LONGUEUR_MESSAGE)

    /** How many characters the operator may add after the model's own words. */
    fun longueurLibre(m: Modele): Int = if (m.libre) AprsEmission.LONGUEUR_MESSAGE - m.prefixe.length else 0

    /** A first greeting: « Hello from JN18 via ISS ». */
    fun messageDefaut(locator: String, parSatellite: Boolean): String {
        val loc = locator.trim().uppercase().take(4)
        return ("Hello" + (if (loc.length == 4) " from $loc" else "") + (if (parSatellite) " via ISS" else "")).take(60)
    }
}

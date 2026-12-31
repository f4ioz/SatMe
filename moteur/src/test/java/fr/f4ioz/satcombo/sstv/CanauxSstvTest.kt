/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import fr.f4ioz.satcombo.domain.Qo100
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the QO-100 SSTV channels: where one may open, how many, when they close. */
class CanauxSstvTest {

    private val principal = 10_489_550_000L
    private fun o(id: Int, hz: Long, ouvert: Long = 0L, activite: Long = 0L, decode: Boolean = false) =
        CanauxSstv.Ouvert(id, hz, ouvert, activite, decode, "Martin M1")

    @Test fun `opens far from the main decoder, never twice on one signal, within the setting`() {
        assertNull(CanauxSstv.refus(10_489_595_000L, emptyList(), principal, 2))
        assertEquals(CanauxSstv.Refus.PRINCIPAL, CanauxSstv.refus(principal + 1_900L, emptyList(), principal, 2))
        assertNull(CanauxSstv.refus(principal + 2_100L, emptyList(), principal, 2))
        assertNull(CanauxSstv.refus(principal + 1_000L, emptyList(), null, 2))
        val un = listOf(o(1, 10_489_595_000L))
        assertEquals(CanauxSstv.Refus.DEJA, CanauxSstv.refus(10_489_596_400L, un, principal, 2))
        // 1.6 kHz away: another station only with another cadence (the same one's estimate wanders by kHz).
        assertNull(CanauxSstv.refus(10_489_596_600L, un, principal, 2, "Robot 36"))
        assertEquals(CanauxSstv.Refus.DEJA, CanauxSstv.refus(10_489_596_600L, un, principal, 2, "Scottie S1"))
        assertEquals(CanauxSstv.Refus.PLEIN, CanauxSstv.refus(10_489_760_000L, un, principal, 1))
        assertEquals(CanauxSstv.Refus.COUPE, CanauxSstv.refus(10_489_760_000L, emptyList(), principal, 0))
        // The setting stays within 0..4.
        assertEquals(3, CanauxSstv.borne(9)); assertEquals(3, CanauxSstv.limiteEffective(4, false)); assertEquals(2, CanauxSstv.limiteEffective(3, true)); assertEquals(1, CanauxSstv.limiteEffective(1, true)); assertEquals(0, CanauxSstv.borne(-1))
        assertEquals(CanauxSstv.Refus.PLEIN, CanauxSstv.refus(10_489_900_000L,
            (1..4).map { o(it, 10_489_600_000L + it * 10_000L) }, principal, 7))
    }

    @Test fun `never on a beacon nor off the transponder`() {
        for (b in listOf(Qo100.BALISE_MEDIANE_HZ, Qo100.BALISE_MULTIMEDIA_HZ))
            assertEquals(CanauxSstv.Refus.BALISE, CanauxSstv.refus(b - 1_500L, emptyList(), null, 4))
        assertEquals(CanauxSstv.Refus.BALISE, CanauxSstv.refus(Qo100.BALISE_MEDIANE_HZ + 1_000L, emptyList(), null, 4))
        assertNull(CanauxSstv.refus(Qo100.BALISE_MEDIANE_HZ + 5_000L, emptyList(), null, 4))
        assertEquals(CanauxSstv.Refus.HORS, CanauxSstv.refus(10_491_000_000L, emptyList(), null, 4))
        // The low beacon lies below the transponder: a dial there is out of it.
        assertEquals(CanauxSstv.Refus.HORS, CanauxSstv.refus(Qo100.BALISE_BASSE_HZ, emptyList(), null, 4))
    }

    @Test fun `closes a minute after its picture, the most recent first when too many`() {
        val t = 1_000_000L
        val l = listOf(o(1, 10_489_595_000L, ouvert = t - 200_000L, activite = t - 61_000L),
            o(2, 10_489_760_000L, ouvert = t - 100_000L, activite = t - 30_000L),
            o(3, 10_489_900_000L, ouvert = t - 90_000L, activite = t - 90_000L, decode = true),
            o(4, 10_489_620_000L, ouvert = t - 61_000L, activite = 0L))
        // 1: over a minute ago; 4: nothing ever decoded in a minute; 3 is decoding.
        assertEquals(listOf(1, 4), CanauxSstv.aFermer(l, t))
        assertEquals(4, CanauxSstv.plusRecent(l))
        assertEquals(listOf(4, 3), CanauxSstv.enTrop(l, 2))
        // Four open (before the maximum became 3): the setting bounded to 3, the most recent goes.
        assertEquals(listOf(4), CanauxSstv.enTrop(l, 4))
        assertEquals(emptyList<Int>(), CanauxSstv.enTrop(l.take(3), 4))
        // The main decoder tuned onto channel 2: it goes.
        assertEquals(listOf(2), CanauxSstv.sousPrincipal(l, 10_489_760_800L))
        assertTrue(CanauxSstv.sousPrincipal(l, null).isEmpty())
    }

    @Test fun `one station seen a few kHz apart with a neighbouring cadence is one channel, another cadence another`() {
        val un = listOf(CanauxSstv.Ouvert(1, 10_489_625_000L, 0L, 0L, false, "Martin M1"))
        // 27/12: Martin M1 on 10 489,625 then PD 50 on ,630, 44 s apart: the same station.
        assertEquals(CanauxSstv.Refus.DEJA, CanauxSstv.refus(10_489_630_000L, un, null, 4, "PD 50"))
        assertEquals(1, CanauxSstv.meme(10_489_630_000L, "PD 50", un)?.id)
        assertEquals(1, CanauxSstv.meme(10_489_619_500L, "Scottie S1", un)?.id)
        // Robot 36 5 kHz away: another station; 7 kHz away, any cadence: another.
        assertNull(CanauxSstv.refus(10_489_630_000L, un, null, 4, "Robot 36"))
        assertNull(CanauxSstv.refus(10_489_632_000L, un, null, 4, "PD 50"))
        assertTrue(CanauxSstv.voisines("Martin M1", "Scottie S1"))
        assertTrue(!CanauxSstv.voisines("Robot 36", "Martin M1"))
    }

    @Test fun `two stations close by - a channel decoding one knows where it is, the other gets its own - D1`() {
        val hz = 10_489_614_700L
        // Its picture under way, its station measured on its dial (its decoder's tuning error).
        val decode = listOf(CanauxSstv.Ouvert(1, hz, 0L, 0L, true, "Martin M1", 0L, stationHz = hz - 170L))
        // 4 kHz away, the same cadence: another station, a channel of its own (before: the same, within 6 kHz).
        assertNull(CanauxSstv.meme(hz + 4_000L, "Martin M1", decode))
        assertNull(CanauxSstv.refus(hz + 4_000L, decode, null, 3, "Martin M1"))
        // Within a channel's width of the station decoded: its own.
        assertEquals(1, CanauxSstv.meme(hz + 1_000L, "Martin M1", decode)?.id)
        assertEquals(CanauxSstv.Refus.DEJA, CanauxSstv.refus(hz + 1_000L, decode, null, 3, "Martin M1"))
        // No picture under way: the search's wandering estimates still count as the same station.
        val libre = listOf(CanauxSstv.Ouvert(1, hz, 0L, 0L, false, "Martin M1"))
        assertEquals(1, CanauxSstv.meme(hz + 4_000L, "Martin M1", libre)?.id)
    }

    @Test fun `never closed while the search still sees its station`() {
        val t = 1_000_000L
        val l = listOf(CanauxSstv.Ouvert(1, 10_489_595_000L, t - 120_000L, t - 120_000L, false, "PD 120", vuMs = t - 5_000L),
            CanauxSstv.Ouvert(2, 10_489_700_000L, t - 120_000L, t - 120_000L, false, "PD 120", vuMs = t - 61_000L))
        assertEquals(listOf(2), CanauxSstv.aFermer(l, t))
    }
}

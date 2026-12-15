/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FiltreParoleTest {

    private var maintenant = 1_000_000L
    private fun m(t: String, debut: Double = 0.0, fin: Double = 2.0, lp: Double = -0.25, nsp: Double = 0.02, compression: Double = 1.3) =
        ProtocolePhonie.Morceau(debut, fin, t, lp, nsp, compression)

    @Test fun `les phrases inventees sur le bruit ne passent pas`() {
        val f = FiltreParole { maintenant }
        listOf("Merci d'avoir regardé !", "Sous-titres réalisés par la communauté d'Amara.org", "Sous-titrage STF", "Thanks for watching!",
            "Untertitel im Auftrag des ZDF", "...", "Euh…").forEach { assertFalse(it, f.garde(m(it))) }
        assertEquals(FiltreParole.Raison.INVENTEE, f.raison(m("Sous-titrage ST' 501")))
        assertEquals(FiltreParole.Raison.VIDE, f.raison(m("Hmm.")))
        assertTrue(f.garde(m("Bonjour, ici F4IOZ, tu es 59 en JN18.")))
    }

    @Test fun `une boucle, un segment peu sur, trop court ou que le moteur croit sans parole`() {
        val f = FiltreParole { maintenant }
        assertEquals(FiltreParole.Raison.MOTEUR, f.raison(m("merci merci merci merci merci")))
        assertEquals(FiltreParole.Raison.MOTEUR, f.raison(m("la la la", compression = 3.0)))
        assertEquals(FiltreParole.Raison.MOTEUR, f.raison(m("ok merci", nsp = 0.9)))
        // exp(-1.15) = 0.32: under « normal »'s 0.33, kept by « léger ».
        assertEquals(FiltreParole.Raison.INCERTAIN, f.raison(m("quelque chose de flou", lp = -1.15), FiltreParole.Niveau.NORMAL))
        assertNull(f.raison(m("quelque chose de flou", lp = -1.15), FiltreParole.Niveau.LEGER))
        // 0.5 s at exp(-0.8) = 0.45: too short and unsure for « normal », kept by « léger ».
        assertEquals(FiltreParole.Raison.COURT, f.raison(m("roger", 0.0, 0.5, lp = -0.8), FiltreParole.Niveau.NORMAL))
        assertNull(f.raison(m("roger", 0.0, 0.5, lp = -0.8), FiltreParole.Niveau.LEGER))
        // Sure of it: said even short; « strict » wants more.
        assertNull(f.raison(m("73", 0.0, 0.5, lp = -0.1)))
        assertEquals(FiltreParole.Raison.INCERTAIN, f.raison(m("une phrase moyenne", lp = -0.75), FiltreParole.Niveau.STRICT))
        assertEquals(FiltreParole.Niveau.STRICT, FiltreParole.Niveau.de("strict"))
        assertEquals(FiltreParole.Niveau.NORMAL, FiltreParole.Niveau.de("n'importe quoi"))
    }

    @Test fun `la meme phrase deux fois n est dite qu une fois, sauf plus tard ou si elle est breve`() {
        val f = FiltreParole { maintenant }
        assertFalse(f.doublon("Ici F4IOZ, je te reçois 59 en JN18.", "sdr"))
        maintenant += 5_000
        assertTrue(f.doublon("ici F4IOZ je te reçois 59 en JN18", "sdr"))
        // Nearly the same (one word in six differs): a repeat too.
        assertTrue(f.doublon("Ici F4IOZ, je te reçois 57 en JN18.", "sdr"))
        // Another station saying it: said.
        assertFalse(f.doublon("Ici F4IOZ, je te reçois 59 en JN18.", "sdr|EA4ABC"))
        // « 73 », « QSL »: answers, always said.
        assertFalse(f.doublon("73", "sdr")); assertFalse(f.doublon("73", "sdr"))
        maintenant += FiltreParole.DOUBLON_MS + 1
        assertFalse(f.doublon("Ici F4IOZ, je te reçois 59 en JN18.", "sdr"))
        assertEquals(2, f.ecartes[FiltreParole.Raison.DOUBLON])
    }

    @Test fun `ressemblance`() {
        assertTrue(FiltreParole.ressemble("a b c d e".split(" "), "a b c d e".split(" ")))
        assertTrue(FiltreParole.ressemble("a b c d e".split(" "), "a b x d e".split(" ")))
        assertFalse(FiltreParole.ressemble("a b c d e".split(" "), "a x y d e".split(" ")))
    }

    @Test fun `un mot dit en boucle est dit une fois, CQ deux`() {
        assertEquals("Roger.", FiltreParole.resserre("Roger, roger, roger, roger."))
        assertEquals("5G, number 475. 5N. 5, 4, 9, 5.", FiltreParole.resserre("5G, number 475. 5N. 5, 4, 9, 5, 5, 5, 5, 5, 5, 5, 5, 5."))
        assertEquals("CQ, CQ, CQSAT", FiltreParole.resserre("CQ, CQ, CQ, CQ, CQSAT"))
        assertEquals("Negativo, muchas gracias.", FiltreParole.resserre("Negativo, negativo, negativo, muchas gracias."))
        assertEquals("India Oscar Zulu, QSL.", FiltreParole.resserre("India Oscar Zulu, India Oscar Zulu, India Oscar Zulu, QSL."))
        // Twice is speech, left alone.
        assertEquals("Merci, merci beaucoup.", FiltreParole.resserre("Merci, merci beaucoup."))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.data.LogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** An FT8/FT4 contact completed from the callsign directory, as one typed in phone is. */
class ComplementQrzTest {

    private val e = LogEntry(timeMs = 1L, satName = "RS-44", catnum = 44909, azimuthDeg = 0.0, elevationDeg = 0.0, callsign = "YO9HP", theirLocator = "KN35", mode = "FT4")
    private val fiche = QrzReponse.Fiche(indicatif = "YO9HP", carre = "KN35BB", nom = "Ion Popescu", qth = "Ploiesti", courriel = "yo9hp@example.org")

    @Test fun `le nom la ville et le courriel sont ajoutes le locator entendu est garde`() {
        val c = ComplementQrz.complete(e, fiche)
        assertEquals("Ion Popescu", c.nom); assertEquals("Ploiesti", c.qth); assertEquals("yo9hp@example.org", c.courriel)
        assertEquals("KN35", c.theirLocator); assertEquals(e.locatorOrigine, c.locatorOrigine)
    }

    @Test fun `sans locator entendu celui de l annuaire est pose avec son origine`() {
        val c = ComplementQrz.complete(e.copy(theirLocator = "", locatorOrigine = "INCONNU"), fiche)
        assertEquals("KN35BB", c.theirLocator); assertEquals(LocatorPartenaire.origineQrz("YO9HP"), c.locatorOrigine)
        // Un locator illisible dans l'annuaire n'est pas posé.
        assertEquals("", ComplementQrz.complete(e.copy(theirLocator = ""), fiche.copy(carre = "??")).theirLocator)
    }

    @Test fun `ce qui est deja la n est jamais remplace`() {
        val plein = e.copy(nom = "Ion", qth = "Bucarest", courriel = "a@b.c")
        assertSame(plein, ComplementQrz.complete(plein, fiche))
        assertSame(e, ComplementQrz.complete(e, QrzReponse.Fiche()))
    }

    @Test fun `on n interroge l annuaire que s il manque quelque chose`() {
        assertTrue(ComplementQrz.incomplet(e))
        assertTrue(ComplementQrz.incomplet(e.copy(nom = "Ion", qth = "Ploiesti", theirLocator = "")))
        assertFalse(ComplementQrz.incomplet(e.copy(nom = "Ion", qth = "Ploiesti")))
    }
}

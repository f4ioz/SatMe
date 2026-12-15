/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.JournalFt
import fr.f4ioz.satcombo.domain.JournalTx
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** « Bilan du passage »: read from the day's journals (nothing written), the latest stretch of transmissions or the one asked. */
class JournalFtPcBilanTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-bilan-ft-" + System.nanoTime()).apply { mkdirs() }
    @After fun fin() { dossier.deleteRecursively() }

    @Test fun le_bilan_lit_les_journaux_du_jour() {
        val t = 1796753505000L
        val jours = File(dossier, "ft8-journal").apply { mkdirs() }
        File(jours, JournalTx.nom(t)).writeText(listOf(JournalTx.ENTETE,
            JournalTx.ligneTx(t, "FT4", "RS-44", "UA9APA F4IOZ R-06", "UA9APA", 1370, 1370, 1370, "partenaire", 0, null, 0, 0, null, null),
            JournalTx.ligneRx(t, "FT4", "RS-44", "UA9APA F4IOZ R-06", 1380, 0.7, -6, 1370, 1370),
            JournalTx.ligneTx(t + 15_000, "FT4", "RS-44", "UA9APA F4IOZ R-06", "UA9APA", 1370, 1370, 1370, "partenaire", 0, null, 0, 0, null, null),
            JournalTx.ligneTx(t + 3_600_000, "FT4", "IO-117", "CQ F4IOZ JN18", "", 1370, 1370, 1370, "choisie", 0, null, 0, 0, null, null)).joinToString("\n") + "\n")
        File(jours, "20261208.tsv").writeText(JournalFt.ecritTout(listOf(JournalFt.Decode(t - 7_500, "FT4", -9, 0.5, 900, "F4IOZ UA9APA +07", "UA9APA", "F4IOZ", null, false, 44909))))
        val j = JournalFtPc(File(dossier, "journal").apply { mkdirs() }, dossier, { t + 4_000_000 })
        val dernier = j.bilanPassage("F4IOZ", null)
        assertEquals("IO-117", dernier.getString("sat"))
        val b = j.bilanPassage("F4IOZ", t + 60_000)
        assertEquals("RS-44", b.getString("sat")); assertEquals(2, b.getInt("emissions")); assertEquals(1, b.getInt("echos"))
        val ua = b.getJSONArray("inacheves").getJSONObject(0)
        assertEquals("UA9APA", ua.getString("c")); assertTrue(ua.getBoolean("perdu"))
        assertEquals("UA9APA", b.getJSONArray("stations").getJSONObject(0).getString("c"))
        // Nothing transmitted that day: said, nothing made up.
        val vide = JournalFtPc(File(dossier, "journal"), dossier, { t + 10L * 86_400_000L }).bilanPassage("F4IOZ", null)
        assertFalse(vide.getBoolean("ok"))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.JournalTx
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JournalTxPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-journal-tx-" + System.nanoTime()).apply { mkdirs() }
    @After fun fin() { dossier.deleteRecursively() }

    @Test fun une_ligne_par_envoi_dans_le_fichier_du_jour_avec_son_entete() {
        val t = 1794929085000L
        val j = JournalFtPc(File(dossier, "journal").apply { mkdirs() }, dossier, { t })
        j.ecritTx(t, JournalTx.ligneTx(t, "FT4", "RS-44", "MM9SQL F4IOZ -06", "MM9SQL", 1205, 863, 1311, "partenaire", -342, 1375, -264, -258, null, null))
        j.ecritTx(t, JournalTx.ligneRx(t, "FT4", "RS-44", "MM9SQL F4IOZ -06", 2238, 0.6, -3, 863, 1311))
        val f = File(dossier, "ft8-journal/" + JournalTx.nom(t))
        for (i in 0 until 100) { if (f.isFile && f.readLines().size >= 3) break; Thread.sleep(50) }
        val l = f.readLines()
        assertEquals(3, l.size)
        assertTrue(l[0].startsWith("#")); assertTrue(l[1].startsWith("TX\t")); assertTrue(l[2].startsWith("RX\t"))
    }
}

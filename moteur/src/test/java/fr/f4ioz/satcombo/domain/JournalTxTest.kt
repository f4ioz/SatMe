/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class JournalTxTest {
    @Test fun la_ligne_tx_a_ses_seize_champs_dans_l_ordre() {
        val l = JournalTx.ligneTx(1794929085000, "FT4", "RS-44", "MM9SQL F4IOZ -06", "MM9SQL", 1205, 863, 1311, "partenaire", -342, 1375, -264, -258, 435_608_090L, null).split("\t")
        assertEquals(16, l.size)
        assertEquals(listOf("TX", "1794929085000", "FT4", "RS-44", "MM9SQL F4IOZ -06", "MM9SQL", "1205", "863", "1311", "partenaire", "-342", "1375", "-264", "-258", "435608090", ""), l)
    }

    @Test fun la_ligne_rx_et_les_tabulations_du_texte() {
        assertEquals("RX\t1794929085000\tFT4\tRS-44\tMM9SQL F4IOZ -06\t2238\t0.61\t-3\t863\t1311",
            JournalTx.ligneRx(1794929085000, "FT4", "RS-44", "MM9SQL\tF4IOZ -06", 2238, 0.612, -3, 863, 1311))
    }

    @Test fun le_fichier_est_celui_du_jour_utc() { assertEquals("20261117-tx.tsv", JournalTx.nom(1794929085000)) }
}

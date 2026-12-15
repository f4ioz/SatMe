/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.aprs.AprsEmission
import fr.f4ioz.satcombo.aprs.Paquet
import fr.f4ioz.satcombo.aprs.TypeAprs
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the APRS transmit card reads: Thursday's net, its models, the messages sent and their acknowledgements. */
class AprsEmissionPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-aprs-em-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    @Test fun la_carte_lit_le_jeudi_les_modeles_et_les_envois_avec_leur_accuse() {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.settings.callsign = "F4IOZ"; st.settings.manualLocator = "JN18FS"
        val jeudi = 1_794_441_600_000L + 3_600_000L   // Thursday 2026-11-12, 01:00 UTC
        val emis = Paquet(AprsEmission.trame("F4IOZ", listOf("ARISS"), AprsEmission.message("APRSPH", "HOTG Hello", "7")), jeudi, TypeAprs.MESSAGE,
            destinataire = "APRSPH", message = "HOTG Hello", idMessage = "7", emis = true)
        val j = JsonPc.aprsEmission(st, listOf(emis), jeudi + 60_000L)
        assertEquals("F4IOZ", j.getString("moi"))
        assertTrue(j.getJSONObject("jeudi").getBoolean("actif"))
        assertEquals(4, j.getJSONArray("modeles").length())
        assertEquals("APRSPH", j.getJSONArray("modeles").getJSONObject(0).getString("dest"))
        val e = j.getJSONArray("envois").getJSONObject(0)
        assertEquals("attente", e.getString("etat")); assertEquals("7", e.getString("id"))
        assertTrue(j.getString("defaut").startsWith("Hello"))
        // The day after, it is not Thursday any more, and the next one is six days off.
        val vendredi = JsonPc.aprsEmission(st, emptyList(), jeudi + 24 * 3_600_000L)
        assertEquals(false, vendredi.getJSONObject("jeudi").getBoolean("actif"))
    }
}

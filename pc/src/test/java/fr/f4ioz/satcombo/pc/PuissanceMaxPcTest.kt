/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * « Puissance max (W) » on the SIMULATED IC-9700 (never the real rig, never armed): the limit read against the rig's power,
 * the PTT refused over it, the setting brought back (never a PTT), a transmission under way cut when the limit is crossed.
 */
class PuissanceMaxPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-puissance-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private fun attends(ms: Long = 8_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(20) }
    }

    private fun station(): StationPc {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.settings.manualLocator = "JN18FS"
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        return st
    }

    private fun tx(st: StationPc) = EmissionPostePc(st, { null }, System::currentTimeMillis, { _, _ -> EmissionPostePc.SortieComptee("fausse") })

    @Test fun sans_limite_rien_ne_change_et_la_puissance_se_lit() {
        val st = station(); val p = tx(st)
        attends { st.garde.lue != null }
        assertEquals("libre", st.garde.json().getString("etat"))
        assertNull(st.refusPuissance()); assertNull(p.refus())
        assertEquals(100.0, st.garde.lue!!.watts!!, 40.0)
        assertNull(p.appuie("a", false, ""))
        p.relache("fin")
    }

    @Test fun au_dessus_de_la_limite_aucun_ptt_et_le_message_est_clair() {
        val st = station(); val p = tx(st); val sim = st.posteSimule!!
        sim.puissanceMain = 255; sim.puissanceSub = 255
        assertTrue(p.reglage(mapOf("pwmax" to "20"), local = true).getBoolean("ok"))
        attends { st.refusPuissance() != null }
        val r = p.appuie("a", false, "")
        assertNotNull(r); assertTrue(r!!, r.contains("puissance du poste") && r.contains("max 20 W"))
        assertTrue(sim.commandesPtt.isEmpty()); assertFalse(sim.transmitting)
        // The FT8/FT4, CW and traffic paths ask the same refusal first.
        assertNotNull(p.refus())
        // Not from another machine.
        assertFalse(p.reglage(mapOf("pwmax" to "100"), local = false).getBoolean("ok"))
        // The page's state says it.
        val j = p.json("a").getJSONObject("puissanceMax")
        assertEquals("depasse", j.getString("etat")); assertTrue(j.getBoolean("bloque"))
    }

    @Test fun ramener_le_poste_ecrit_la_puissance_sans_jamais_emettre_puis_l_emission_passe() {
        val st = station(); val p = tx(st); val sim = st.posteSimule!!
        sim.puissanceMain = 255; sim.puissanceSub = 255
        p.reglage(mapOf("pwmax" to "20"), local = true)
        attends { st.refusPuissance() != null }
        assertTrue(p.reglage(mapOf("pwramene" to "1"), local = true).getBoolean("ok"))
        attends { st.refusPuissance() == null && st.garde.verdict().etat == fr.f4ioz.satcombo.station.GardePuissance.Etat.OK }
        // Only the band that transmits is written (SUB in satellite mode, MAIN otherwise).
        assertTrue(st.garde.lue!!.watts!! <= 20.0 && minOf(sim.puissanceMain, sim.puissanceSub) < 255)
        assertTrue(sim.commandesPtt.toString(), sim.commandesPtt.isEmpty())
        assertNull(p.appuie("a", false, ""))
        p.relache("fin")
    }

    @Test fun une_emission_en_cours_est_coupee_quand_la_limite_est_depassee() {
        val st = station(); val p = tx(st); val sim = st.posteSimule!!
        sim.puissanceMain = 255; sim.puissanceSub = 255
        assertNull(p.appuie("a", false, ""))
        assertTrue(sim.transmitting)
        p.reglage(mapOf("pwmax" to "20"), local = true)
        attends { p.tic(); !p.poste.etat.emet }
        assertFalse(sim.transmitting)
        assertTrue(p.poste.etat.raison, p.poste.etat.raison.contains("puissance du poste"))
    }

    @Test fun case_non_verifiable_decochee_ne_bloque_pas() {
        val st = station(); val p = tx(st)
        st.garde.reglage.maxW = 20.0
        st.garde.oublie()
        // Nothing read yet (just forgotten): shown as unverifiable, not blocked.
        assertEquals("inverifiable", st.garde.json().getString("etat"))
        assertNull(st.garde.refus())
        st.garde.reglage.bloqueSiInverifiable = true
        assertNotNull(st.garde.refus())
    }
}

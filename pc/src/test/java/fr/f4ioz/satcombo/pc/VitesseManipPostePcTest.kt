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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The rig keyer's speed: written at the connection and when the operator changes it, never refreshed by the clock, and never
 * when the keyer is not enabled here. Against the simulated IC-9700 (no real rig, nothing keyed: `14 0C` only sets a speed).
 */
class VitesseManipPostePcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-vitesse-" + System.nanoTime()).apply {
        File(this, "emetteurs").mkdirs(); File(this, "amsat-tle.txt").writeText("")
    }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private fun attends(ms: Long = 10_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(50) }
    }

    private fun station(): Pair<StationPc, fr.f4ioz.satcombo.cat.Ic9700Sim> {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        return st to st.posteSimule!!
    }

    /** The `14 0C` frames the rig received so far. */
    private fun vitesses(sim: fr.f4ioz.satcombo.cat.Ic9700Sim): Int {
        while (true) runCatching {
            return sim.received.count { it.getOrElse(4) { 0 }.toInt() == 0x14 && it.getOrElse(5) { 0 }.toInt() == 0x0C }
        }
    }

    @Test fun la_vitesse_part_une_fois_a_la_connexion_et_pas_avant_chaque_message() = runBlocking {
        val (st, sim) = station()
        st.cwVitesseVoulue = { 22 }
        val n0 = vitesses(sim)
        assertTrue(st.vitesseCwAuPosteDedans())                 // the connection's push
        assertEquals(n0 + 1, vitesses(sim))
        assertFalse(st.vitesseCwAuPosteDedans())                // already the rig's: nothing
        repeat(3) { st.texteCwEntreDeuxTours("E", 22) }   // the text itself is the rig simulator's business here
        assertEquals("messages at the same speed write nothing", n0 + 1, vitesses(sim))
        // The operator changes it: written once.
        st.cwVitesseVoulue = { 25 }
        assertTrue(st.vitesseCwAuPosteDedans())
        st.texteCwEntreDeuxTours("E", 25)
        assertEquals(n0 + 2, vitesses(sim))
    }

    @Test fun manipulateur_desactive_la_vitesse_n_est_jamais_ecrite() = runBlocking {
        val (st, sim) = station()
        st.cwManipActif = { false }
        st.cwVitesseVoulue = { 22 }
        val n0 = vitesses(sim)
        assertFalse(st.vitesseCwAuPosteDedans())
        st.texteCwEntreDeuxTours("E", 22)
        st.texteCwEntreDeuxTours("E", 30)
        assertEquals(n0, vitesses(sim))
    }

    private fun cw(st: StockageMemoire = StockageMemoire()) =
        CwEmissionPc(st, ArmementSession({ "F4IOZ" }, manuel = false), { CwEmissionPc.CleSimulee() })

    @Test fun le_manipulateur_du_poste_est_actif_par_defaut_et_se_retient() {
        val st = StockageMemoire()
        val c = cw(st)
        assertTrue(c.manipPoste)
        c.manipPoste = false
        assertFalse(cw(st).manipPoste)
        assertEquals(false, c.json().getBoolean("manipPoste"))
    }

    @Test fun le_hook_n_est_appele_que_pour_un_vrai_changement() {
        val c = cw()
        var n = 0
        c.apresReglageManip = { n++ }
        c.wpm = c.wpm            // same speed: nothing
        c.manipPoste = true      // same box: nothing
        assertEquals(0, n)
        c.wpm = c.wpm + 2; assertEquals(1, n)
        c.manipPoste = false; assertEquals(2, n)
    }
}

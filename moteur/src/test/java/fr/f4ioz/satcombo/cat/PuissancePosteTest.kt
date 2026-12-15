/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

import fr.f4ioz.satcombo.station.GardePuissance
import fr.f4ioz.satcombo.station.ReglagePuissance
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rig's set power read over CAT (simulated rigs only: no port, never the real rig) and « Puissance max »'s verdicts.
 * Reading only; the writes are settings, never a PTT.
 */
class PuissancePosteTest {

    private var t = 1_000_000L
    private fun garde(modele: String, max: Double? = null, bloque: Boolean = false): GardePuissance {
        val r = ReglagePuissance(StockageMemoire())
        r.maxW = max; r.bloqueSiInverifiable = bloque
        return GardePuissance(r) { t }.also { it.modele = modele }
    }

    @Test fun les_tables_par_modele() {
        assertEquals(100.0, PuissancePostes.maxWatts("IC9700", 145_900_000L)!!, 0.01)
        assertEquals(75.0, PuissancePostes.maxWatts("IC9700", 435_000_000L)!!, 0.01)
        assertEquals(10.0, PuissancePostes.maxWatts("IC705", 14_074_000L)!!, 0.01)
        assertEquals(100.0, PuissancePostes.maxWatts("IC7000", 14_074_000L)!!, 0.01)
        assertEquals(50.0, PuissancePostes.maxWatts("IC7000", 435_000_000L)!!, 0.01)
        assertEquals(5.0, PuissancePostes.maxWatts("FT817", null)!!, 0.01)
        assertEquals(5.0, PuissancePostes.maxWatts("THD72", null)!!, 0.01)
        // An Icom's knob: an estimate ; the level for a limit is rounded down.
        val p = PuissancePostes.deIcom("IC9700", 128, 145_900_000L)
        assertEquals(50.2, p.watts!!, 0.1); assertTrue(p.approx); assertEquals("128/255", p.brut)
        assertEquals(127, PuissancePostes.niveauIcom("IC9700", 50.0, 145_900_000L))
        assertTrue(PuissancePostes.deIcom("IC9700", 127, 145_900_000L).watts!! <= 50.0)
        // The band unknown: the highest full power (the safe side).
        assertEquals(100.0, PuissancePostes.deIcom("IC9700", 255, null).watts!!, 0.01)
        assertEquals(0.5, PuissancePostes.deThd72(1)!!.watts!!, 0.001)
        assertNull(PuissancePostes.deThd72(7))
        assertTrue(PuissancePostes.lisible("TS2000")); assertFalse(PuissancePostes.lisible("FT817")); assertFalse(PuissancePostes.lisible("BRICK2"))
    }

    @Test fun un_ts2000_donne_ses_watts_et_se_ramene() = runBlocking {
        val sim = Ts2000Sim(); val lien = Ts2000Lien().also { it.attach(sim); it.pacingMs = 0 }
        val tx = Ts2000Cote(lien, false)
        sim.puissance = 100
        val p = tx.lisPuissance(145_900_000L)!!
        assertEquals(100.0, p.watts!!, 0.001); assertFalse(p.approx); assertEquals("100 W", p.brut)
        assertTrue(tx.ramenePuissance(50.0, 145_900_000L))
        assertEquals(50, sim.puissance)
        // Under the rig's lowest (5 W): not met, nothing written.
        sim.ecritures.clear()
        assertFalse(tx.ramenePuissance(2.0, 145_900_000L)); assertTrue(sim.ecritures.isEmpty())
        // No transmit command ever sent.
        assertEquals(0, sim.tentativesEmission)
        // The rig that does not answer PC: not readable, nothing invented.
        sim.puissance = null
        assertNull(tx.lisPuissance(null))
    }

    @Test fun un_th_d72_donne_son_niveau_et_se_ramene() = runBlocking {
        val sim = Thd72Sim(); val lien = Thd72Lien().also { it.attach(sim); it.pacingMs = 0 }
        val b = Thd72Bande(lien, 0)
        val p = b.lisPuissance(null)!!
        assertEquals(5.0, p.watts!!, 0.001); assertFalse(p.approx)
        assertTrue(b.ramenePuissance(1.0, null))
        assertEquals(1, sim.puissances[0])
        assertEquals(0.5, b.lisPuissance(null)!!.watts!!, 0.001)
        assertFalse(b.ramenePuissance(0.01, null))
    }

    @Test fun un_icom_se_lit_se_ramene_et_son_indicateur_po() = runBlocking {
        val sim = Ic9700Sim(); val civ = CivController().apply { pacingMs = 0L; attach(sim) }
        val poste = PosteCatCiv(civ)
        sim.puissanceMain = 255; sim.puissanceSub = 255
        assertEquals(100.0, poste.lisPuissance(145_900_000L)!!.watts!!, 0.01)
        assertTrue(poste.ramenePuissance(50.0, 145_900_000L))
        assertTrue(poste.lisPuissance(145_900_000L)!!.watts!! <= 50.0)
        // The output meter: 0 at rest, the rig's own scale while keyed. No PTT sent by these reads.
        assertEquals(0, civ.readPoMeter())
        assertTrue(sim.commandesPtt.isEmpty())
    }

    @Test fun un_ft817_n_est_pas_lisible() = runBlocking {
        val ft = Ft817Cat()
        assertNull(ft.lisPuissance(145_900_000L)); assertFalse(ft.ramenePuissance(1.0, null))
    }

    @Test fun sans_limite_rien_ne_change() {
        val g = garde("IC9700")
        g.note(PuissancePostes.deIcom("IC9700", 255, 145_900_000L))
        assertEquals(GardePuissance.Etat.LIBRE, g.verdict().etat)
        assertNull(g.refus())
    }

    @Test fun au_dessus_de_la_limite_l_emission_est_refusee_avec_le_message() {
        val g = garde("IC9700", 50.0)
        g.note(PuissancePostes.deIcom("IC9700", 255, 145_900_000L))
        val r = g.refus()
        assertNotNull(r)
        assertTrue(r, r!!.contains("100 W") && r.contains("50 W") && r.contains("puissance du poste"))
        // Brought back: allowed.
        g.note(PuissancePostes.deIcom("IC9700", 127, 145_900_000L))
        assertNull(g.refus()); assertEquals(GardePuissance.Etat.OK, g.verdict().etat)
        // Exactly at the limit passes ; a level a hair above does not.
        assertNull(garde("TS2000", 50.0).also { it.note(PuissancePostes.deKenwood("TS2000", 50, null)) }.refus())
        assertNotNull(garde("TS2000", 50.0).also { it.note(PuissancePostes.deKenwood("TS2000", 51, null)) }.refus())
    }

    @Test fun une_limite_par_poste_s_ajoute_a_la_generale_la_plus_basse_compte() {
        val r = ReglagePuissance(StockageMemoire())
        r.maxW = 80.0; r.reglePoste("IC9700", 30.0); r.reglePoste("TS2000", 200.0)
        assertEquals(30.0, r.limite("IC9700")!!, 0.0); assertEquals(80.0, r.limite("TS2000")!!, 0.0); assertEquals(80.0, r.limite("IC705")!!, 0.0)
        r.maxW = null; r.reglePoste("IC9700", null)
        assertNull(r.limite("IC9700"))
        // « 12,5 » typed with a comma; garbage and zero: no limit.
        r.reglePoste("IC705", 12.5); assertEquals(12.5, r.limite("IC705")!!, 0.0)
        r.maxW = 0.0; assertNull(r.maxW)
    }

    @Test fun non_lisible_n_est_pas_bloque_sauf_case_cochee() {
        // The FT-817 cannot say its power (and gives up to 5 W): a limit of 2 W cannot be checked.
        val g = garde("FT817", 2.0)
        val v = g.verdict()
        assertEquals(GardePuissance.Etat.INVERIFIABLE, v.etat); assertFalse(v.bloque); assertNull(g.refus())
        assertTrue(v.message, v.message.contains("FT-817"))
        val b = garde("FT817", 2.0, bloque = true)
        assertNotNull(b.refus()); assertTrue(b.refus()!!.contains("non vérifiable"))
        // A limit at or over the rig's own full power: it cannot exceed it.
        assertEquals(GardePuissance.Etat.OK, garde("FT817", 5.0, bloque = true).verdict().etat)
        assertNull(garde("FT817", 10.0, bloque = true).refus())
        // The Brick2 (receive only, drive never reported back): unverifiable, nothing shown.
        assertEquals(GardePuissance.Etat.INVERIFIABLE, garde("BRICK2", 10.0).verdict().etat)
        assertFalse(garde("BRICK2", 10.0).json().has("watts"))
    }

    @Test fun une_lecture_trop_ancienne_ne_compte_plus() {
        val g = garde("IC9700", 50.0, bloque = true)
        g.note(PuissancePostes.deIcom("IC9700", 100, 145_900_000L))
        assertNull(g.refus())
        t += GardePuissance.AGE_MAX_MS + 1
        assertNotNull(g.refus())
        assertFalse(g.json().has("watts"))
        // Not blocked by default.
        val d = garde("IC9700", 50.0); d.note(null)
        assertNull(d.refus()); assertEquals(GardePuissance.Etat.INVERIFIABLE, d.verdict().etat)
    }

    @Test fun la_puissance_suit_la_bande_TX_jamais_la_descente() {
        val vhf = 145_990_000L; val uhf = 435_600_000L
        fun w(modele: String, tx: Long?) = PuissancePostes.deIcom(modele, 255, tx).watts!!
        // RS-44: uplink VHF, downlink UHF: 100 W.
        assertEquals(100.0, w("IC9700", PuissancePostes.frequenceTx(vhf, true, uhf)), 0.01)
        // The reverse: uplink UHF, downlink VHF: 75 W.
        assertEquals(75.0, w("IC9700", PuissancePostes.frequenceTx(uhf, true, vhf)), 0.01)
        // Satellite followed, uplink unknown: not guessed, the highest (100 W), band unknown.
        assertNull(PuissancePostes.frequenceTx(null, true, uhf))
        assertEquals(100.0, w("IC9700", PuissancePostes.frequenceTx(null, true, uhf)), 0.01)
        assertNull(PuissancePostes.nomBande(null))
        // Terrestrial: the rig's dial.
        assertEquals(uhf, PuissancePostes.frequenceTx(null, false, uhf))
        assertEquals(75.0, w("IC9700", PuissancePostes.frequenceTx(null, false, uhf)), 0.01)
        assertEquals("VHF", PuissancePostes.nomBande(vhf)); assertEquals("UHF", PuissancePostes.nomBande(uhf))
        // « Ramener » uses the TX band: 50 W is level 127 on VHF, 170 on UHF.
        assertEquals(127, PuissancePostes.niveauIcom("IC9700", 50.0, vhf)); assertEquals(170, PuissancePostes.niveauIcom("IC9700", 50.0, uhf))
        assertEquals(127, PuissancePostes.niveauIcom("IC9700", 50.0, null))
        // The others unchanged.
        assertEquals(5.0, PuissancePostes.maxWatts("FT817", uhf)!!, 0.01)
        assertEquals(50.0, PuissancePostes.maxWatts("TS2000", uhf)!!, 0.01)
        assertEquals(100.0, PuissancePostes.maxWatts("IC7000", vhf)!!, 0.01)
    }
}

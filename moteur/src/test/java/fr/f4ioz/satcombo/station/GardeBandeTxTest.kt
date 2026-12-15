/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.station.GardeBandeTx.Attendu
import fr.f4ioz.satcombo.station.GardeBandeTx.Ecart
import fr.f4ioz.satcombo.station.GardeBandeTx.Lu
import fr.f4ioz.satcombo.station.GardeBandeTx.Verdict
import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.Ic9700Sim
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The look at the rig before a satellite transmission: it refuses only what the rig said twice, and never what a pass does. */
class GardeBandeTxTest {

    private val t = 1_000_000L
    /** RS-44: uplink 145.935–145.995 (V), downlink on 70 cm, inverting. */
    private val rs44 = Attendu("RS-44", 145_950_000L, GardeBandeTx.tolerance(145_935_000L, 145_995_000L), modeSatellite = true, mainPrise = true)
    /** An U/V FM satellite: uplink 435.150. */
    private val uv = Attendu("AO-91", 435_250_000L, GardeBandeTx.tolerance(435_250_000L, null), modeSatellite = true)
    /** The ISS APRS digipeater, one band, split. */
    private val vv = Attendu("ISS", 145_825_000L, GardeBandeTx.tolerance(145_825_000L, null), modeSatellite = false)

    /** A reading: out of satellite mode the split was asked too ([split]: what the rig said of it). */
    private fun lu(sat: Boolean?, hz: Long?, age: Long = 3_000L, confirme: Boolean = true, split: Boolean? = if (sat == false) false else null) = Lu(sat, split, hz, t - age, confirme)
    private fun decide(a: Attendu?, l: Lu?) = GardeBandeTx.decide(a, l, t)

    @Test fun rien_d_attendu_rien_de_verifie() {
        assertEquals(Verdict.SansAttente, decide(null, null))
        assertEquals(Verdict.SansAttente, decide(null, lu(false, 432_200_000L)))
        assertNull(GardeBandeTx.ecart(null, lu(false, 432_200_000L)))
        assertEquals("", GardeBandeTx.ligne(Verdict.SansAttente, "RS-44"))
    }

    @Test fun un_passage_normal_n_est_jamais_refuse() {
        // V/U linear (inverting or not: the uplink is where the loop computed it), SUB read anywhere in the passband, Doppler included.
        for (hz in listOf(145_935_000L - 3_700L, 145_950_000L, 145_995_000L + 3_700L))
            assertTrue("$hz", decide(rs44, lu(true, hz)) is Verdict.Conforme)
        // The reading is ten seconds old and the operator crossed the whole passband meanwhile.
        assertTrue(decide(rs44.copy(monteeHz = 145_936_000L), lu(true, 145_994_000L, age = 10_000L)) is Verdict.Conforme)
        // U/V FM, the Doppler of 70 cm at both ends of the pass.
        for (d in listOf(-11_000L, 0L, 11_000L)) assertTrue(decide(uv, lu(true, 435_250_000L + d)) is Verdict.Conforme)
        // L/V: 23 cm uplink, its Doppler (32 kHz).
        val lv = Attendu("AO-92", 1_267_350_000L, GardeBandeTx.tolerance(1_267_350_000L, null), modeSatellite = true)
        for (d in listOf(-32_000L, 32_000L)) assertTrue(decide(lv, lu(true, 1_267_350_000L + d)) is Verdict.Conforme)
        // One band: out of satellite mode, split on, the VFO that transmits read where the uplink is (the dial is elsewhere on the band, or on it).
        assertTrue(decide(vv, lu(false, 145_825_000L, split = true)) is Verdict.Conforme)
        assertTrue(decide(vv.copy(monteeHz = 145_200_000L), lu(false, 145_203_000L, split = true)) is Verdict.Conforme)
        // The same on one frequency with the split off (the dial transmits).
        assertTrue(decide(vv, lu(false, 145_825_000L)) is Verdict.Conforme)
        // The leg that transmits is named.
        assertEquals("SUB", (decide(rs44, lu(true, 145_950_000L)) as Verdict.Conforme).voie)
        assertEquals("MAIN", (decide(vv, lu(false, 145_825_000L)) as Verdict.Conforme).voie)
        assertTrue((decide(vv, lu(false, 145_825_000L, split = true)) as Verdict.Conforme).voie.contains("split"))
        assertEquals(3_000L, (decide(rs44, lu(true, 145_950_000L)) as Verdict.Conforme).ageMs)
    }

    @Test fun la_tolerance_tient_la_bande_passante_le_doppler_et_une_marge() {
        // RS-44: 60 kHz + 3.7 kHz + 50 kHz.
        assertEquals(113_700.0, GardeBandeTx.tolerance(145_935_000L, 145_995_000L).toDouble(), 100.0)
        assertEquals(GardeBandeTx.tolerance(145_935_000L, 145_995_000L), GardeBandeTx.tolerance(145_995_000L, 145_935_000L))
        // An FM channel on 70 cm: 11 kHz + 50 kHz.
        assertEquals(61_000.0, GardeBandeTx.tolerance(435_250_000L, null).toDouble(), 200.0)
    }

    @Test fun hors_mode_satellite_le_poste_emettrait_de_main() {
        val v = decide(rs44, lu(false, 435_650_000L)) as Verdict.Refus
        assertTrue(v.message, v.message.contains("n'est plus en mode satellite") && v.message.contains("70 cm (MAIN, 435,650 MHz, lu il y a 3 s)") &&
            v.message.contains("la montée de RS-44 (2 m, 145,950 MHz)") && v.message.contains("rien n'est émis") &&
            v.message.contains("« Rendre la main au pilote » dans l'onglet Poste"))
        // MAIN on the uplink's own band: still not the leg SatMe set (and nothing is received): refused.
        assertEquals(Ecart.HORS_MODE_SATELLITE, GardeBandeTx.ecart(rs44, lu(false, 145_950_000L)))
        // The loop drives (no hold): the gesture is the one that has it set the rig up again.
        val w = decide(rs44.copy(mainPrise = false), lu(false, 435_650_000L)) as Verdict.Refus
        assertTrue(w.message, w.message.contains("« Reprendre la main » puis « Rendre la main au pilote »"))
    }

    @Test fun main_et_sub_echanges_la_montee_est_sur_une_autre_bande() {
        val v = decide(rs44, lu(true, 435_650_000L)) as Verdict.Refus
        assertTrue(v.message, v.message.startsWith("Le poste émettrait sur 70 cm (SUB, 435,650 MHz, lu il y a 3 s) alors que la montée de RS-44 est sur 2 m (145,950 MHz)"))
        assertEquals(Ecart.AUTRE_BANDE, GardeBandeTx.ecart(uv, lu(true, 145_950_000L)))
        // Split expected, the rig in satellite mode with SUB on 70 cm, or out of it with the dial on 23 cm.
        assertEquals(Ecart.AUTRE_BANDE, GardeBandeTx.ecart(vv, lu(true, 435_000_000L)))
        assertEquals(Ecart.AUTRE_BANDE, GardeBandeTx.ecart(vv, lu(false, 1_296_200_000L)))
        // Split expected and the rig in satellite mode with SUB on the uplink: it transmits where it must.
        assertNull(GardeBandeTx.ecart(vv, lu(true, 145_825_000L)))
    }

    @Test fun la_bonne_bande_mais_loin_de_la_montee() {
        // SUB left on a terrestrial frequency of the band.
        val v = decide(rs44, lu(true, 145_500_000L)) as Verdict.Refus
        assertTrue(v.message, v.message.contains("145,500 MHz (SUB, lu il y a 3 s), à 450 kHz de la montée de RS-44 (145,950 MHz)"))
        assertEquals(Ecart.LOIN, GardeBandeTx.ecart(uv, lu(true, 432_200_000L)))
        // Just inside and just outside the tolerance.
        assertNull(GardeBandeTx.ecart(rs44, lu(true, 145_950_000L + rs44.toleranceHz)))
        assertEquals(Ecart.LOIN, GardeBandeTx.ecart(rs44, lu(true, 145_950_000L + rs44.toleranceHz + 1)))
        // One band, the split switched off on the rig: the dial (the downlink, 600 kHz away) would transmit.
        assertEquals(Ecart.LOIN, GardeBandeTx.ecart(vv.copy(monteeHz = 145_200_000L), lu(false, 145_800_000L)))
        val w = decide(vv.copy(monteeHz = 145_200_000L), lu(false, 145_800_000L)) as Verdict.Refus
        assertTrue(w.message, w.message.contains("145,800 MHz (MAIN, lu il y a 3 s), à 600 kHz de la montée de ISS (145,200 MHz)"))
    }

    @Test fun un_etat_inconnu_ne_refuse_jamais() {
        fun raison(l: Lu?, a: Attendu = rs44) = (decide(a, l) as Verdict.NonVerifie).raison
        assertTrue(raison(null).contains("pas été relu"))
        // Stale: even a reading that deviates.
        assertTrue(raison(lu(false, 435_650_000L, age = GardeBandeTx.FRAICHEUR_MS + 1_000L)).contains("il y a 31 s"))
        assertTrue(decide(rs44, lu(false, 435_650_000L, age = GardeBandeTx.FRAICHEUR_MS)) is Verdict.Refus)
        // Unreadable: the satellite mode, or the frequency.
        assertTrue(raison(lu(null, 435_650_000L)).contains("mode satellite"))
        assertTrue(raison(lu(true, null)).contains("fréquence d'émission"))
        // Out of satellite mode with the split unread: which VFO transmits is not known.
        assertTrue(raison(lu(false, 435_650_000L, split = null)).contains("split"))
        assertNull(GardeBandeTx.ecart(rs44, lu(false, 435_650_000L, split = null)))
        // A deviation read once only (a frame lost while SUB was selected reads MAIN's frequency): not believed.
        assertTrue(raison(lu(true, 435_650_000L, confirme = false)).contains("une seule fois"))
        assertTrue(raison(lu(false, 435_650_000L, confirme = false)).contains("une seule fois"))
        // A conforming reading needs no confirmation.
        assertTrue(decide(rs44, lu(true, 145_950_000L, confirme = false)) is Verdict.Conforme)
        // A clock that went back: the reading is not older than now.
        assertTrue(decide(rs44, lu(true, 145_950_000L, age = -5_000L)) is Verdict.Conforme)
        val l = GardeBandeTx.ligne(decide(rs44, null), "RS-44")
        assertTrue(l, l.contains("poste non vérifié") && l.contains("n'est pas bloquée"))
    }

    @Test fun deux_lectures_qui_disent_la_meme_chose() {
        assertTrue(GardeBandeTx.memeEtat(lu(false, 435_650_000L), lu(false, 435_650_400L)))
        assertTrue(!GardeBandeTx.memeEtat(lu(false, 435_650_000L), lu(true, 435_650_000L)))
        assertTrue(!GardeBandeTx.memeEtat(lu(true, 435_650_000L), lu(true, 145_950_000L)))
        assertTrue(!GardeBandeTx.memeEtat(lu(null, 435_650_000L), lu(null, 435_650_000L)))
        assertTrue(!GardeBandeTx.memeEtat(lu(true, null), lu(true, null)))
        assertTrue(!GardeBandeTx.memeEtat(lu(false, 145_825_000L, split = true), lu(false, 145_825_000L, split = false)))
    }

    @Test fun les_bandes_et_la_ligne_de_la_page() {
        assertEquals("2 m", GardeBandeTx.bande(145_950_000L)); assertEquals("70 cm", GardeBandeTx.bande(435_000_000L))
        assertEquals("23 cm", GardeBandeTx.bande(1_267_000_000L)); assertEquals("28 MHz", GardeBandeTx.bande(28_500_000L))
        // A converter's IF outside the three bands: compared as a band of its own, then by the distance.
        val fi = Attendu("X", 28_500_000L, 100_000L, modeSatellite = false)
        assertNull(GardeBandeTx.ecart(fi, lu(false, 28_590_000L)))
        assertEquals(Ecart.LOIN, GardeBandeTx.ecart(fi, lu(false, 28_900_000L)))
        assertEquals(Ecart.AUTRE_BANDE, GardeBandeTx.ecart(fi, lu(false, 145_000_000L)))
        val ok = GardeBandeTx.ligne(decide(rs44, lu(true, 145_950_000L)), "RS-44")
        assertTrue(ok, ok.contains("poste vérifié il y a 3 s") && ok.contains("SUB"))
        assertTrue(GardeBandeTx.ligne(decide(rs44, lu(false, 435_650_000L)), "RS-44").contains("refusée"))
    }

    /** The CI-V frames of a reading, as (command, first data byte or -1). */
    private fun trames(sim: Ic9700Sim, depuis: Int) = sim.received.drop(depuis).map { (it[4].toInt() and 0xFF) to (if (it.size > 6) it[5].toInt() and 0xFF else -1) }

    @Test fun la_lecture_du_poste_dit_la_voie_qui_emet_sans_rien_changer() = runBlocking {
        val sim = Ic9700Sim()
        val cat = CivController().also { it.attach(sim) }
        // Satellite mode: SUB selected for the reading, MAIN again after — the frames of the power reading, nothing more.
        sim.satMode = true
        var n = sim.received.size
        var e = cat.readEtatTx()
        val lecture = trames(sim, n)
        assertEquals(true, e.satellite); assertNull(e.split); assertEquals(sim.subHz, e.txHz); assertEquals(sim.subHz, e.hz); assertEquals(sim.puissanceSub, e.niveau)
        n = sim.received.size
        assertEquals(sim.puissanceSub to sim.subHz, cat.readRfPowerTxEtBande())
        assertEquals(trames(sim, n), lecture)
        assertFalse(sim.onSub)
        // Out of satellite mode: the dial transmits; the split is asked (0F), nothing selected.
        sim.satMode = false
        n = sim.received.size
        e = cat.readEtatTx()
        assertEquals(false, e.satellite); assertEquals(false, e.split); assertEquals(sim.mainHz, e.txHz)
        assertTrue(trames(sim, n).none { it.first == 0x07 })
        // Split: the VFO not shown transmits, read by 25 01, the dial left alone.
        cat.setSplitOn(true)
        n = sim.received.size
        e = cat.readEtatTx()
        assertEquals(true, e.split); assertEquals(sim.subHz, e.txHz); assertEquals(sim.mainHz, e.hz)
        assertTrue(trames(sim, n).none { it.first == 0x07 || it.first == 0x05 || it.first == 0x06 })
        assertEquals(0x25 to 0x01, trames(sim, n).last())
        // Only reads and the two band selections ever went out; the rig was never keyed.
        assertTrue(sim.commandesPtt.isEmpty()); assertEquals(0, sim.refusals)
    }
}

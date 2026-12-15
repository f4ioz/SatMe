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
import fr.f4ioz.satcombo.station.GardeBandeTx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * The rig read before a satellite transmission, on the simulated IC-9700 with the real Doppler loop: a pass the loop
 * drives is never refused, whatever the transponder's layout; a rig the dial left elsewhere under « Maintien » is, with
 * no PTT sent; the hand given back puts it right. The simulated rig's PTT only, no port, no card.
 */
class GardeBandeTxPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-gardebande-" + System.nanoTime()).apply {
        File(this, "emetteurs").mkdirs()
        File(this, "amsat-tle.txt").writeText(PartagePcTest.TLE)
        File(this, "emetteurs/25544.json").writeText("""[
          {"description":"FM V/U","mode":"FM","uplink_low":145990000,"downlink_low":437800000,"alive":true,"invert":false,"type":"Transceiver"},
          {"description":"FM U/V","mode":"FM","uplink_low":435250000,"downlink_low":145960000,"alive":true,"invert":false,"type":"Transceiver"},
          {"description":"Lineaire V/U inverseur","mode":"USB","uplink_low":145935000,"uplink_high":145995000,"downlink_low":435610000,"downlink_high":435670000,"alive":true,"invert":true,"type":"Transponder"},
          {"description":"Lineaire U/V","mode":"USB","uplink_low":435100000,"uplink_high":435160000,"downlink_low":145900000,"downlink_high":145960000,"alive":true,"invert":false,"type":"Transponder"},
          {"description":"APRS V/V","mode":"AFSK","baud":1200,"uplink_low":145825000,"downlink_low":145825000,"alive":true,"invert":false,"type":"Transceiver"},
          {"description":"FM V/V split","mode":"FM","uplink_low":145200000,"downlink_low":145800000,"alive":true,"invert":false,"type":"Transceiver"},
          {"description":"Balise","mode":"CW","downlink_low":437525000,"alive":true,"invert":false,"type":"Transmitter"}]""")
    }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private val t = Catalogue.lisTle(PartagePcTest.TLE).first().epochMs!!

    private fun attends(ms: Long = 20_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(20) }
    }

    private class Fausse : EmissionPostePc.Sortie {
        override val nom = "fausse"
        override fun pousse(pcm: ShortArray, n: Int, taux: Int): String? = null
        override fun ferme() {}
    }

    private fun station(): StationPc {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee, horloge = { t })
        st.settings.manualLocator = "JN18FS"; st.demarre()
        st.catSousHorizon = true
        attends { st.suis(25544) }
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        attends(30_000) { st.etat.value.position != null && st.etat.value.emetteurs.isNotEmpty() }
        return st
    }

    private fun tx(st: StationPc) = EmissionPostePc(st, { null }, System::currentTimeMillis, { _, _ -> Fausse() })

    private fun conforme(st: StationPc) = st.verdictBandeTx() is GardeBandeTx.Verdict.Conforme

    @Test fun un_passage_pilote_n_est_jamais_refuse_quelle_que_soit_la_disposition() {
        val st = station()
        val sim = st.posteSimule!!
        val p = tx(st)
        // Every verdict the guard gives while the loop drives, changes of transponder included: never a refusal.
        val refus = CopyOnWriteArrayList<String>()
        var veille = true
        val guet = thread(isDaemon = true) {
            while (veille) { (st.verdictBandeTx() as? GardeBandeTx.Verdict.Refus)?.let { refus += it.message }; Thread.sleep(2) }
        }
        var ptt = 0
        for ((nom, satellite, bandeTx) in listOf(
            Triple("FM V/U", true, 144_000_000L..146_000_000L), Triple("FM U/V", true, 430_000_000L..440_000_000L),
            Triple("Lineaire V/U inverseur", true, 144_000_000L..146_000_000L), Triple("Lineaire U/V", true, 430_000_000L..440_000_000L),
            Triple("APRS V/V", false, 144_000_000L..146_000_000L), Triple("FM V/V split", false, 144_000_000L..146_000_000L),
            Triple("FM V/U", true, 144_000_000L..146_000_000L))) {
            assertTrue(nom, st.suisEmetteur(25544, nom))
            // Keyed at once, before the rig was even read again: never refused by this guard.
            val tot = p.appuie("moi", false, "")
            assertTrue("$nom : $tot", tot == null || !tot.contains("montée"))
            if (tot == null) { ptt++; p.relache("fin") }
            attends { st.pilotageDoppler() && st.attenduTx()?.let { a -> a.modeSatellite == satellite && a.monteeHz in bandeTx } == true && conforme(st) }
            assertEquals(nom, satellite, sim.satMode)
            if (satellite) assertTrue(nom, sim.subHz in bandeTx)
            // The reading is the loop's: it says the leg that transmits.
            val voie = (st.verdictBandeTx() as GardeBandeTx.Verdict.Conforme).voie
            assertTrue("$nom : $voie", if (satellite) voie == "SUB" else voie.startsWith("MAIN"))
            assertNull(nom, p.refus())
            assertNull(nom, p.appuie("moi", false, ""))
            assertTrue(nom, sim.transmitting)
            // Keyed: the loop goes on, the guard never releases.
            repeat(5) { p.tic(); Thread.sleep(40) }
            assertTrue(nom, p.poste.etat.emet)
            p.relache("fin"); ptt++
            assertFalse(sim.transmitting)
            Thread.sleep(300)
        }
        // A beacon: nothing expected, nothing checked.
        assertTrue(st.suisEmetteur(25544, "Balise"))
        attends { st.verdictBandeTx() == GardeBandeTx.Verdict.SansAttente }
        veille = false; guet.join(2_000)
        assertTrue(refus.toString(), refus.isEmpty())
        assertEquals(ptt, sim.commandesPtt.count { it })
    }

    @Test fun sous_maintien_un_poste_laisse_ailleurs_est_refuse_sans_ptt_puis_remis_en_ordre() {
        val st = station()
        val sim = st.posteSimule!!
        val p = tx(st)
        assertTrue(st.suisEmetteur(25544, "FM V/U"))
        attends { st.pilotageDoppler() && sim.satMode && conforme(st) }
        // « Maintien » alone changes nothing: the rig is where the loop left it.
        st.maintien(true)
        Thread.sleep(300)
        assertTrue(conforme(st)); assertNull(p.refus())
        assertNull(p.appuie("moi", false, "")); p.relache("fin")
        val avant = sim.commandesPtt.size
        // Satellite mode left from the dial: MAIN (70 cm, the downlink) would transmit.
        var r = runBlocking { st.manoeuvreCadran(ManoeuvrePoste(ManoeuvrePoste.Quoi.SATELLITE, on = false)) }
        assertTrue(r.toString(), r.isSuccess); assertFalse(sim.satMode)
        // Known as soon as the gesture is done: no ten seconds during which a transmission would go.
        var refus = p.appuie("moi", false, "")
        assertTrue(refus, refus != null && refus.contains("n'est plus en mode satellite") && refus.contains("70 cm (MAIN") &&
            refus.contains("la montée de ISS (2 m") && refus.contains("« Rendre la main au pilote »"))
        assertEquals(refus, p.refus())
        val j = p.json("moi")
        assertFalse(j.getBoolean("pret")); assertEquals(refus, j.getString("pourquoi")); assertEquals("refus", j.getJSONObject("gardeBande").getString("etat"))
        assertTrue(p.armement.journal().any { it.quoi == "PTT" && it.resultat.startsWith("refusé : Le poste n'est plus en mode satellite") })
        // Satellite mode again, the receivers exchanged: SUB transmits, on 70 cm.
        r = runBlocking { st.manoeuvreCadran(ManoeuvrePoste(ManoeuvrePoste.Quoi.SATELLITE, on = true)) }
        assertTrue(r.toString(), r.isSuccess)
        assertNull(p.refus())
        r = runBlocking { st.manoeuvreCadran(ManoeuvrePoste(ManoeuvrePoste.Quoi.ECHANGE)) }
        assertTrue(r.toString(), r.isSuccess); assertTrue(sim.subHz in 430_000_000L..440_000_000L)
        refus = p.appuie("moi", false, "")
        assertTrue(refus, refus != null && refus.startsWith("Le poste émettrait sur 70 cm (SUB") && refus.contains("la montée de ISS est sur 2 m"))
        // Nothing was keyed, not even for an instant.
        assertEquals(avant, sim.commandesPtt.size); assertFalse(sim.transmitting)
        // The hand given back: the loop sets the rig up again, and the transmission goes.
        st.maintien(false)
        attends { sim.satMode && sim.subHz in 144_000_000L..146_000_000L && conforme(st) }
        assertNull(p.refus())
        assertNull(p.appuie("moi", false, "")); assertTrue(sim.transmitting)
        p.relache("fin")
        assertEquals("ok", p.json("moi").getJSONObject("gardeBande").getString("etat"))
    }

    @Test fun un_poste_bouge_a_la_main_est_vu_par_la_lecture_suivante_et_un_etat_inconnu_ne_bloque_pas() {
        val st = station()
        val sim = st.posteSimule!!
        val p = tx(st)
        assertTrue(st.suisEmetteur(25544, "FM V/U"))
        attends { st.pilotageDoppler() && sim.satMode && conforme(st) }
        st.maintien(true)
        Thread.sleep(300)
        // The rig's own front panel (nothing tells SatMe): satellite mode off. Seen by the loop's next reading, asked here as the page does.
        sim.satMode = false
        st.puissanceARelire = true
        attends { st.verdictBandeTx() is GardeBandeTx.Verdict.Refus }
        assertTrue(p.appuie("moi", false, "")!!.contains("n'est plus en mode satellite"))
        // Put right on the rig: seen within the two seconds of the fast reading, without any gesture in SatMe.
        sim.satMode = true
        attends { conforme(st) }
        assertNull(p.appuie("moi", false, "")); p.relache("fin")
        // No satellite followed: nothing expected, whatever the rig does.
        sim.satMode = false
        st.neSuisRien()
        attends { st.verdictBandeTx() == GardeBandeTx.Verdict.SansAttente }
        assertNull(p.refus())
        assertEquals("", p.json("moi").getJSONObject("gardeBande").getString("etat"))
    }
}

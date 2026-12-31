/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.Qo100
import fr.f4ioz.satcombo.domain.SstvQo100
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

/** « SSTV QO-100 » against an rtl_tcp of a few lines: one gesture receives, tunes and feeds the decoder; the chain is said. */
class SstvQo100PcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-sstvqo-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val serveur = ServerSocket(0)
    @Volatile private var fini = false

    @After fun fin() { fini = true; runCatching { serveur.close() }; portee.cancel(); dossier.deleteRecursively() }

    private fun fauxRtlTcp() = thread(isDaemon = true) {
        while (!fini) runCatching {
            val c = serveur.accept()
            thread(isDaemon = true) {
                c.use {
                    val o = c.getOutputStream()
                    o.write("RTL0".toByteArray() + byteArrayOf(0, 0, 0, 5, 0, 0, 0, 29)); o.flush()
                    thread(isDaemon = true) { runCatching { val e = DataInputStream(c.getInputStream()); while (true) { e.readUnsignedByte(); e.readInt() } } }
                    val bloc = ByteArray(16_384) { (127 + (it % 7) - 3).toByte() }
                    runCatching { while (!fini && !c.isClosed) { o.write(bloc); Thread.sleep(7) } }
                }
            }
        }
    }

    private class Banc(val st: StationPc, val sdr: SdrPc, val son: SonStation, val trafic: TraficQo100Pc, val x: SstvQo100Pc)

    private fun banc(): Banc {
        val stockage = StockageMemoire()
        val st = StationPc(stockage, Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.settings.manualLocator = "JN18FS"
        st.settings.sdrAudio = false
        st.demarre()
        val sdr = SdrPc(st, SonPc(), stockage, portee).apply { lance = false; port = serveur.localPort; recepteur = SdrPc.RTL }
        val son = SonStation(SonPc(), st, File(dossier, "enregistrements"), File(dossier, "sstv"))
        son.sstv.stationQo100 = { SstvPc.StationQo100(sdr.etat.value.actif && st.qo100.etat.value.aLaCle, false) }
        val t = TraficQo100Pc(st, sdr)
        return Banc(st, sdr, son, t, SstvQo100Pc(st, sdr, son, t, null))
    }

    @Test fun `one gesture receives QO-100, tunes for pictures and feeds the decoder`() {
        fauxRtlTcp()
        val b = banc()
        // Without « QO-100 en parallèle »: the main decoder itself goes to QO-100, as before (see the test below for the second one).
        b.son.sstvQo100.actif = false
        b.sdr.modeChoisi = "NFM"
        b.st.settings.sdrBandwidthHz = 500
        b.son.sstv.source = SstvPc.CARTE
        b.son.sstvActif = false
        val avant = b.x.json()
        assertEquals("pret", avant.getString("reglage"))
        assertFalse(avant.getBoolean("recoit"))
        assertEquals(SstvQo100.CADRAN_DEFAUT_HZ, avant.getLong("cadran"))
        assertTrue(avant.getString("chaine"), avant.getString("chaine").startsWith("clé RTL-SDR"))
        assertTrue(avant.getString("chaine").contains("rtl_tcp 127.0.0.1:" + serveur.localPort))
        assertTrue(avant.getLong("ol") > 0)
        assertEquals(SstvQo100.CADRAN_DEFAUT_HZ - avant.getLong("ol"), avant.getLong("accord"))

        val j = b.x.ecoute()
        assertTrue(j.toString(), j.getBoolean("ok"))
        assertTrue(b.trafic.recoit)
        assertEquals(SstvQo100.CADRAN_DEFAUT_HZ, b.st.qo100.etat.value.descenteHz)
        assertEquals("USB", b.sdr.modeEffectif())
        assertEquals(2_700, b.st.settings.sdrBandwidthHz)
        assertEquals("SSTV", b.st.settings.qo100ModeCarnet)
        assertTrue(b.son.sstvActif)
        // The setting chosen by hand is not written over: the gesture holds only in memory.
        assertEquals(SstvPc.CARTE, b.son.sstv.source)
        assertTrue(b.son.sstv.gesteQo100)
        // The rig is never put on QO-100 by this.
        assertFalse(b.st.qo100.etat.value.auPoste)

        // The receiver's sound reaches the decoder although « carte » is set.
        b.son.sstv.ecouteSdr(ShortArray(2048), 2048, 48_000)
        assertEquals(SstvPc.SDR, b.son.sstv.sourceActive)
        val apres = b.x.json()
        assertTrue(apres.getBoolean("recoit")); assertTrue(apres.getBoolean("surCadran")); assertTrue(apres.getBoolean("sourceSdr"))
        assertTrue(apres.getString("raison"), apres.getString("raison").contains("SSTV QO-100"))

        // The calibration on the beacon moves the receiver's tuning with it.
        b.st.qo100.calage(1_250L)
        assertEquals(avant.getLong("accord") + 1_250L, b.x.json().getLong("accord"))
        assertEquals(1_250L, b.x.json().getLong("calage"))

        // The receiver leaves QO-100: the gesture is over, « carte » counts again.
        b.st.qo100.aLaCle(false)
        b.son.sstv.ecouteSdr(ShortArray(2048), 2048, 48_000)
        assertFalse(b.son.sstv.gesteQo100)
        b.sdr.arrete()
    }

    @Test fun `with QO-100 in parallel the gesture starts the second decoder and leaves the main one free`() {
        fauxRtlTcp()
        val b = banc()
        b.son.sstv.source = SstvPc.CARTE
        assertTrue(b.son.sstvQo100.actif)
        val j = b.x.ecoute()
        assertTrue(j.toString(), j.getBoolean("ok"))
        assertTrue(j.toString(), j.getJSONArray("fait").join(" ").contains("QO-100 en parallèle"))
        // The main decoder is not moved: its setting, no gesture of its own.
        assertFalse(b.son.sstv.gesteQo100)
        assertTrue(b.son.sstvQo100.demandeQo100)
        // The receiver's sound goes to the second decoder, never to the main one.
        b.son.sstv.ecouteSdr(ShortArray(2048), 2048, 48_000)
        assertEquals("", b.son.sstv.sourceActive)
        assertEquals(SstvPc.SDR, b.son.sstvQo100.sourceActive)
        val p = b.x.json().getJSONObject("parallele")
        assertTrue(p.getBoolean("actif")); assertTrue(p.getBoolean("ecoute")); assertFalse(p.getBoolean("principal"))
        assertTrue(b.x.json().getBoolean("sourceSdr"))
        // A source chosen for the main decoder (a pass) does not stop it.
        b.son.sstv.source = SstvPc.AUTO
        b.son.sstv.ecouteSdr(ShortArray(2048), 2048, 48_000)
        assertTrue(b.son.sstvQo100.demandeQo100)
        assertEquals(SstvPc.SDR, b.son.sstvQo100.sourceActive)
        // The receiver leaves QO-100: the request is over, the second decoder lets go.
        b.st.qo100.aLaCle(false)
        b.son.sstv.ecouteSdr(ShortArray(2048), 2048, 48_000)
        assertFalse(b.son.sstvQo100.demandeQo100)
        assertEquals("", b.son.sstvQo100.sourceActive)
        b.sdr.arrete()
    }

    @Test fun `a dial kept by the operator is the one tuned, and a picture already tuned is not left`() {
        fauxRtlTcp()
        val b = banc()
        b.st.qo100.descente(10_489_880_000L)
        b.x.garde(null)
        assertEquals(10_489_880_000L, b.x.cadranGarde)
        b.st.qo100.balise()
        assertTrue(b.x.ecoute().getBoolean("ok"))
        assertEquals(10_489_880_000L, b.st.qo100.etat.value.descenteHz)
        // A picture clicked in the waterfall (its own dial, log mode SSTV): the gesture stays on it.
        b.trafic.accorde(10_489_613_900L, "sstv")
        assertTrue(b.x.ecoute().getBoolean("ok"))
        assertEquals(10_489_612_000L, b.st.qo100.etat.value.descenteHz)
        // Outside the transponder: back to the default.
        b.x.garde(Qo100.WB.centreDescenteHz)
        assertEquals(0L, b.x.cadranGarde)
        b.sdr.arrete()
    }

    @Test fun `no receiver or no LNB line is said, and nothing starts`() {
        val b = banc()
        val sans = SstvQo100Pc(b.st, null, b.son, null, null)
        assertEquals("sans_recepteur", sans.json().getString("reglage"))
        assertFalse(sans.ecoute().getBoolean("ok"))
        // The converters' table emptied: a dongle cannot tune 10 GHz.
        b.st.settings.convBandes = "[]"
        val j = b.x.json()
        if (j.getLong("ol") == 0L) {
            assertEquals("sans_conversion", j.getString("reglage"))
            val r = b.x.ecoute()
            assertFalse(r.getBoolean("ok")); assertTrue(r.getString("erreur").contains("10 489 MHz"))
            assertFalse(b.sdr.etat.value.actif)
            assertFalse(b.st.qo100.etat.value.aLaCle)
        }
    }
}

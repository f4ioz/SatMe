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
import fr.f4ioz.satcombo.sdr.Dsp
import fr.f4ioz.satcombo.sstv.SstvMode
import fr.f4ioz.satcombo.sstv.SstvTestSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.random.Random

/**
 * « QO-100 en parallèle »: a second SSTV decoder keeps the receiver's QO-100 sound while the main one hears the card
 * (a pass): each its own picture, never mixed nor twice; the main one leaving for a pass does not stop it; switched off,
 * it stops and the main decoder takes QO-100 again as before. Receive only.
 */
class SstvParallelePcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-sstvparallele-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private var t = 1_800_000_000_000L
    private val rateCarte = 48_000
    private val rateSdr = Dsp.AUDIO_RATE
    private val robot36 = SstvMode.byName("Robot 36")!!

    private fun sonStation(): Pair<SonStation, SonPc> {
        val son = SonPc().apply { horloge = { t } }
        val st = StationPc(StockageMemoire(), Catalogue(File(dossier, "cache"), enLigne = false), PortsSeriePc(), portee, { t })
        val s = SonStation(son, st, File(dossier, "enregistrements"), File(dossier, "sstv"), { t })
        // The receiver on QO-100 and playing; the satellite of the pass up (its sound through the card).
        s.sstv.stationQo100 = { SstvPc.StationQo100(cleSurQo100 = true, satelliteLeve = true) }
        s.sstv.satelliteDe = { src -> if (src == SstvPc.SDR) SstvPc.QO100 else "UMKA-1" }
        return s to son
    }

    /** A picture dark above and light below ([hautNoir]), or the other way round. */
    private fun signal(rate: Int, hautNoir: Boolean): ShortArray {
        val m = robot36
        val img = IntArray(m.width * m.height) { i -> if ((i / m.width < m.height / 2) == hautNoir) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return SstvTestSignal.encode(m, img, rate)
    }

    private fun bruit(n: Int, graine: Int) = Random(graine).let { r -> ShortArray(n) { r.nextInt(-200, 200).toShort() } }

    /**
     * Both sounds at once, as the card's thread and the receiver's give them: blocks of the same length in time, the
     * made-up clock moving with them. [chaqueBloc] runs between two blocks.
     */
    private fun ensemble(son: SonPc, s: SonStation, carte: ShortArray, sdr: ShortArray, chaqueBloc: (Int) -> Unit = {}) {
        val bc = ShortArray(2048)
        val ns = 2048 * rateSdr / rateCarte
        val bs = ShortArray(ns)
        var ic = 0; var isd = 0; var k = 0
        while (ic < carte.size || isd < sdr.size) {
            if (ic < carte.size) {
                val n = minOf(bc.size, carte.size - ic); System.arraycopy(carte, ic, bc, 0, n); son.distribue(bc, n, rateCarte); ic += n
            }
            if (isd < sdr.size) {
                val n = minOf(bs.size, sdr.size - isd); System.arraycopy(sdr, isd, bs, 0, n); s.sstv.ecouteSdr(bs, n, rateSdr); isd += n
            }
            t += 2048 * 1000L / rateCarte
            chaqueBloc(k++)
        }
    }

    /** Dark above (true) or below (false). */
    private fun hautSombre(f: File): Boolean {
        val img = ImageIO.read(f)
        fun l(y: Int) = (0 until img.width).map { x -> img.getRGB(x, y) and 0xFF }.average()
        return l(img.height / 4) < l(3 * img.height / 4)
    }

    @Test fun `two sources at once - each its own picture, no mix nor double`() {
        val (s, son) = sonStation()
        ensemble(son, s, signal(rateCarte, hautNoir = true) + bruit(rateCarte, 1), signal(rateSdr, hautNoir = false) + bruit(rateSdr, 2))
        val l = s.images()
        assertEquals(l.joinToString { it.fileName }, 2, l.size)
        val qo = l.single { it.satName == SstvPc.QO100 }
        val pass = l.single { it.satName == "UMKA-1" }
        assertTrue(qo.fileName.startsWith("SatMe_SSTV_QO-100_"))
        assertEquals(SstvPc.SDR, qo.entree); assertEquals(SstvPc.CARTE, pass.entree)
        // Each one's picture, not the other's.
        assertFalse(hautSombre(File(s.sstv.dossier, qo.fileName)))
        assertTrue(hautSombre(File(s.sstv.dossier, pass.fileName)))
        // Each decoder its own sound, its own recording, kept apart.
        assertEquals(SstvPc.CARTE, s.sstv.sourceActive)
        assertEquals(SstvPc.SDR, s.sstvQo100.sourceActive)
        assertTrue(s.continuQo100Nom, s.continuQo100Nom.startsWith("SatMe_QO-100_"))
        assertTrue(s.continuNom, s.continuNom.startsWith("SatMe_UMKA-1_"))
        assertEquals(qo.recording, s.continuQo100Nom)
        // The pass's journal finds no QO-100 picture.
        assertFalse(fr.f4ioz.satcombo.domain.JournalPassage.memeSatellite(qo.satName, "UMKA-1"))
        s.arreteContinu()
    }

    @Test fun `the main decoder leaves for a pass while QO-100 goes on`() {
        val (s, son) = sonStation()
        // The operator had the receiver as the main decoder's source: QO-100 is the main one's, the second waits.
        s.sstv.source = SstvPc.SDR
        s.sstvQo100.demandeQo100 = true
        val qo = signal(rateSdr, hautNoir = false)
        ensemble(son, s, bruit(rateCarte * 3, 3), bruit(rateSdr * 3, 4))
        assertEquals(SstvPc.SDR, s.sstv.sourceActive)
        assertEquals("", s.sstvQo100.sourceActive)
        // A pass: the auto-pilot puts the main decoder on the card, its mode forced; QO-100's picture starts meanwhile.
        s.sstv.source = SstvPc.CARTE
        s.sstv.force = SstvMode.byName("PD 120")
        ensemble(son, s, signal(rateCarte, hautNoir = true) + bruit(rateCarte, 5), qo + bruit(rateSdr, 6)) { k ->
            // Half-way through, the main decoder changes source again (the pass's own choice): QO-100 goes on.
            if (k == 60) s.sstv.source = SstvPc.AUTO
        }
        val l = s.images()
        val q = l.filter { it.satName == SstvPc.QO100 }
        assertEquals(l.joinToString { it.fileName }, 1, q.size)
        assertEquals("Robot 36", q.single().mode)
        assertFalse(hautSombre(File(s.sstv.dossier, q.single().fileName)))
        assertEquals(SstvPc.SDR, s.sstvQo100.sourceActive)
        assertTrue(s.sstvQo100.demandeQo100)
        s.arreteContinu()
    }

    @Test fun `switched off, the second decoder stops and the main one takes QO-100 again`() {
        val (s, son) = sonStation()
        s.sstv.stationQo100 = { SstvPc.StationQo100(cleSurQo100 = true, satelliteLeve = false) }
        val qo = signal(rateSdr, hautNoir = false)
        // Off half-way through a picture: it is let go, nothing kept from it.
        ensemble(son, s, bruit(qo.size * rateCarte / rateSdr, 7), qo.copyOf(qo.size / 2))
        assertEquals(SstvPc.SDR, s.sstvQo100.sourceActive)
        assertTrue(s.sstvQo100.recoit())
        s.sstvQo100.actif = false
        assertFalse(s.sstvQo100.recoit())
        assertEquals("", s.sstvQo100.sourceActive)
        assertFalse(s.sstv.paralleleEcoute())
        // Without it, « Auto » takes the receiver on QO-100 as before: the main decoder decodes the next picture.
        ensemble(son, s, bruit(rateCarte, 8), qo + bruit(rateSdr, 9))
        assertEquals(SstvPc.SDR, s.sstv.sourceActive)
        assertEquals("", s.sstvQo100.sourceActive)
        assertEquals(1, s.images().size)
        // Its recording closed with it.
        t += 10_000L; s.tic()
        assertEquals("", s.continuQo100Nom)
        // The SSTV decoding switched off as a whole: neither hears anything.
        s.sstvQo100.actif = true
        s.sstvActif = false
        ensemble(son, s, bruit(rateCarte, 10), bruit(rateSdr, 11))
        assertEquals("", s.sstvQo100.sourceActive)
        s.arreteContinu()
    }

    @Test fun `the setting is on by default and kept`() {
        val st = StockageMemoire()
        val p = SstvPc.enParallele(st, File(dossier, "sstv"), { SstvPc.Contexte() }) { t }
        assertTrue(p.actif)
        p.actif = false
        assertFalse(SstvPc.enParallele(st, File(dossier, "sstv"), { SstvPc.Contexte() }) { t }.actif)
        // Its own switch: the main decoder's stays on; a mode forced on the main one is never the second's.
        assertTrue(SstvPc(st, File(dossier, "sstv"), { SstvPc.Contexte() }) { t }.actif)
        SstvPc(st, File(dossier, "sstv"), { SstvPc.Contexte() }) { t }.force = robot36
        assertEquals(null, p.force)
    }

    /**
     * The load of both decoders at once, measured on the sound of one picture each: written to the test's output
     * (the PC's real margin is read on `/api/son/bilan`, « perdus »). Both together must stay far below real time.
     */
    @Test fun `both decoders together stay far below real time`() {
        val (s, son) = sonStation()
        val carte = signal(rateCarte, true) + bruit(rateCarte * 2, 12)
        val sdr = signal(rateSdr, false) + bruit(rateSdr * 2, 13)
        // Warm-up (the JIT), then measured.
        ensemble(son, s, carte, sdr)
        val t0 = System.nanoTime()
        ensemble(son, s, carte, sdr)
        val ms = (System.nanoTime() - t0) / 1e6
        val sonMs = carte.size * 1000.0 / rateCarte
        val part = ms / sonMs
        println("SSTV en parallèle : ${"%.0f".format(ms)} ms de calcul pour ${"%.0f".format(sonMs)} ms de son à deux décodeurs (${"%.1f".format(part * 100)} % d'un cœur)")
        assertTrue("charge ${part * 100} %", part < 0.5)
        assertEquals(4, s.images().size)
        s.arreteContinu()
    }

    @Test fun `the receiver feeding the card - QO-100 heard by the second decoder, once - D5`() {
        // QO-100, 27/12/2026 16:43–17:37: the Son tab fed by the receiver, « Auto »; the main decoder took QO-100 through
        // the card, the second one never heard a thing (derniereMs 0 for 54 min).
        val (s, son) = sonStation()
        s.sstv.stationQo100 = { SstvPc.StationQo100(cleSurQo100 = true, satelliteLeve = false) }
        s.sstv.carteEstLaCle = { true }
        s.sstv.satelliteDe = { SstvPc.QO100 }
        s.sstvQo100.satelliteDe = { SstvPc.QO100 }
        val qo = signal(rateSdr, hautNoir = false) + bruit(rateSdr, 5)
        // The same sound both ways, as SatMe-PC gives it: the receiver's blocks to the decoders, and to the Son tab.
        val b = ShortArray(1024)
        var i = 0
        while (i < qo.size) {
            val n = minOf(b.size, qo.size - i); System.arraycopy(qo, i, b, 0, n)
            son.distribue(b, n, rateSdr)
            s.sstv.ecouteSdr(b, n, rateSdr)
            i += n
            t += n * 1000L / rateSdr
        }
        val l = s.images()
        println("D5 : ${l.joinToString { it.fileName + " " + it.entree }}, principal « ${s.sstv.sourceActive} », parallèle « ${s.sstvQo100.sourceActive} »")
        // One picture, the second decoder's, from the receiver.
        assertEquals(l.joinToString { it.fileName }, 1, l.size)
        assertEquals(SstvPc.SDR, l.single().entree)
        assertEquals(SstvPc.SDR, s.sstvQo100.sourceActive)
        assertTrue(s.sstvQo100.derniereMs > 0)
        assertTrue(s.sstv.paralleleEcoute())
        // The main decoder heard none of it (never twice) — the very first block only, before the receiver was seen —
        // free for a pass when the receiver leaves QO-100.
        assertTrue("principal entendu il y a ${t - s.sstv.derniereMs} ms", t - s.sstv.derniereMs > 30_000L)
        s.arreteContinu()
    }

    @Test fun `QO-100 started again - its SSTV decoding back on without a click, a cut by hand kept while it stays on`() {
        // QO-100, 27/12/2026 20:25: QO-100 switched off to free the receiver for FT4 on a LEO, then on again: its
        // pictures were no longer decoded until « SSTV QO-100 » was clicked.
        val (s, _) = sonStation()
        var qo = true
        s.sstv.stationQo100 = { SstvPc.StationQo100(cleSurQo100 = qo, satelliteLeve = false) }
        // The main decoder on the card by hand (a pass): QO-100 reaches the second only when asked.
        s.sstv.source = SstvPc.CARTE
        fun sdr(sig: ShortArray) {
            val b = ShortArray(1024); var i = 0
            while (i < sig.size) { val n = minOf(b.size, sig.size - i); System.arraycopy(sig, i, b, 0, n); s.sstv.ecouteSdr(b, n, rateSdr); i += n; t += n * 1000L / rateSdr }
        }
        // QO-100 on: the second decoder asked at once.
        sdr(bruit(rateSdr, 6))
        assertTrue(s.sstvQo100.demandeQo100)
        assertTrue(s.sstvQo100.actif)
        // Cut by hand: it stays off while QO-100 stays on, a short hole in the receiver's sound included.
        s.sstvActif = false
        sdr(bruit(rateSdr * 2, 7))
        t += 5_000L
        sdr(bruit(rateSdr, 7))
        assertFalse(s.sstvActif)
        // QO-100 switched off (the receiver on a LEO), then on again: back on, asked, and its picture decoded.
        qo = false; sdr(bruit(rateSdr * 2, 8))
        assertFalse(s.sstvActif)
        qo = true
        sdr(signal(rateSdr, hautNoir = false) + bruit(rateSdr, 9))
        assertTrue(s.sstvActif)
        assertTrue(s.sstvQo100.demandeQo100)
        val l = s.images()
        println("réactivation QO-100 : ${l.joinToString { it.fileName + " " + it.entree }}")
        assertEquals(1, l.count { it.satName == SstvPc.QO100 && it.entree == SstvPc.SDR })
        // The receiver stopped a while and started again on QO-100: the same.
        s.sstvActif = false
        t += 60_000L
        sdr(bruit(rateSdr, 10))
        assertTrue(s.sstvActif)
        // « Garder QO-100 en parallèle » unticked is a setting: kept, and the main decoder not taken from a pass.
        s.sstvQo100.actif = false
        t += 60_000L
        sdr(bruit(rateSdr, 11))
        assertFalse(s.sstvQo100.actif)
        assertFalse(s.sstv.gesteQo100)
        s.arreteContinu()
    }
}

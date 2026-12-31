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
import fr.f4ioz.satcombo.sstv.BandeQo100Synthetique
import fr.f4ioz.satcombo.sstv.ClassementSstv
import fr.f4ioz.satcombo.sstv.DemodCanalSstv
import fr.f4ioz.satcombo.sstv.RechercheLargeSstv
import fr.f4ioz.satcombo.sstv.RechercheTransponderSstv
import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.SstvMode
import fr.f4ioz.satcombo.sstv.TenueAllerSstv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * « Tout le transpondeur », the case of 27/12/2026 11:05: a Robot 72 seen 75 kHz from where the receiver listens,
 * its header gone by, the train hunt off (as for a weak picture whose pulses never make a train): found by the
 * search over the synthetic transponder, gone to (« Aller écouter », [RechercheLargeSstvPc.allerSur]: the receiver's
 * sound moved onto it), decoded — started on it without its header, then decoded again whole from the IQ kept — and
 * the receiver held there: no other move nor the way back until the picture is over and a picture's length gone by;
 * then the way back puts the dial where it was. Receive only.
 */
class AllerSstvPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-allersstv-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private val fs = Dsp.RTL_RATE.toDouble()
    private var t = 1_800_000_000_000L
    private val dial = 10_489_550_000L
    private val robot = SstvMode.byName("Robot 72")!!

    private fun images(): List<SstvMeta.SstvShot> = (dossier.listFiles { f -> f.name.endsWith(".png") } ?: emptyArray())
        .map { SstvMeta.decode(it.name, File(dossier, SstvMeta.sidecarName(it.name)).readText()) }

    private fun note(s: SstvMeta.SstvShot): Int {
        val img = ImageIO.read(File(dossier, s.fileName))
        val px = IntArray(img.width * img.height); img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
        return ClassementSstv.analyse(px, img.width, img.height, SstvMode.byName(s.mode)!!.height, s.complete).note
    }

    @Test fun `found, gone to, decoded, and the way back only after the picture`() {
        val hz = dial + 75_000L
        val b = BandeQo100Synthetique(fs, dial, 7)
        b.balises()
        b.sstv(hz.toDouble(), 25.0, robot, debutS = 3.0)

        // The transponder's stream kept (the « Canaux SSTV simultanés » ring, no channel opened).
        val stc = StockageMemoire()
        val canaux = CanauxSstvPc(stc, dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t }, filAuto = false)
        canaux.limite = 0
        canaux.tamponS = 30
        canaux.journal = { println(it) }
        canaux.prepare()

        // The decoder hearing the receiver; no train hunt: only the header or the search starts a picture.
        val st = StockageMemoire()
        st.edit().putString("pc_sstv_source", SstvPc.SDR).putBoolean("pc_sstv_continu", false).apply()
        val principal = SstvPc(st, dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t })
        principal.satelliteDe = { SstvPc.QO100 }
        principal.journal = { println(it) }

        // The receiver: its sound demodulated from the stream where QO-100's dial is.
        val d = RechercheTransponderSstv.decimateur(fs)
        val live = DemodCanalSstv(d.cadence).also { it.decalageHz = (dial - RechercheTransponderSstv.CENTRE_HZ).toDouble() }
        var cadran = dial
        val accordes = ArrayList<Long>()

        val stockage = StockageMemoire()
        val station = StationPc(stockage, Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        val sdr = SdrPc(station, SonPc(), stockage, portee).apply { lance = false }
        val rl = RechercheLargeSstvPc(sdr, principal, stockage, { true }, { t })
        // « Prise en route » chosen (off by default).
        rl.priseEnRoute = true
        rl.journal = { println(it) }
        rl.cadranQo100 = { cadran }
        rl.qo100AuPoste = { false }
        rl.accordeQo100 = { x -> cadran = x; accordes += x; live.decalageHz = (x - RechercheTransponderSstv.CENTRE_HZ).toDouble() }
        val reprise = RepriseIqPc(canaux, principal, { t })
        reprise.principalHz = { cadran }
        reprise.execute = { it.run() }
        principal.reprise = reprise
        rl.surRecentrage = { x -> reprise.signaleSaut(x) }

        val r = RechercheTransponderSstv(d.cadence, d::gain)
        val conf = RechercheLargeSstv.Confirmation(seuilHz = 0.0)
        val dialIq = (RechercheTransponderSstv.CENTRE_HZ - b.pllHz).toDouble()
        val bloc = 16_384
        val i = FloatArray(bloc); val q = FloatArray(bloc)
        val oi = FloatArray(bloc / d.facteur + 1); val oq = FloatArray(bloc / d.facteur + 1)
        val son = ShortArray(live.maxSortie(oi.size))
        var k = 0L; var seconde = 1
        var allerS = -1
        var tenuPendant = false; var refusPendant = 0; var decodait = false
        val fin = ((3.0 + robot.frameSeconds + TenueAllerSstv.MARGE_MS / 1000.0 + 12.0) * fs).toLong()
        canaux.marqueCalage(0L)
        while (k < fin) {
            val n = minOf(bloc.toLong(), fin - k).toInt()
            b.bloc(k, i, q, n)
            val m = d.pousse(i, q, null, null, n, dialIq, 1, oi, oq)
            canaux.flux(oi, oq, m)
            if (allerS < 0) r.ajoute(oi, oq, m)
            val p = live.traite(oi, oq, m, son)
            if (p > 0) principal.ecouteSdr(son, p, live.cadenceSon)
            k += n
            t += (n * 1000L / fs).toLong().coerceAtLeast(1L)
            if (k < seconde * fs) continue
            val s = seconde++
            canaux.tic(); while (canaux.pompe()) {}
            rl.priseSiBesoin()
            if (principal.decodeMaintenant()) decodait = true
            if (allerS < 0) {
                // « Trouvé »: seen twice, far from where the receiver listens; « aller ».
                val ok = conf.observe(r.cherche(RechercheTransponderSstv.interdites())) ?: continue
                val ciel = RechercheTransponderSstv.CENTRE_HZ + ok.decalageHz
                assertEquals(hz.toDouble(), ciel, 150.0)
                assertTrue(RechercheTransponderSstv.loin(ciel, dial.toDouble()))
                assertFalse(principal.decodeMaintenant())
                assertTrue(rl.allerSur(Math.round(ciel), ok.mode))
                println("Trouvé à ${s} s : ${RechercheLargeSstvPc.mhz(Math.round(ciel))} MHz, ${ok.mode}, ${ok.tops} tops ; allé")
                allerS = s
                continue
            }
            // Held under the picture: neither the way back nor another move.
            if (s < 3 + robot.frameSeconds - 2) {
                tenuPendant = rl.tenuS() > 0
                if (!rl.retour()) refusPendant++
                assertFalse(rl.allerSur(dial + 200_000L, "Scottie S1"))
                assertEquals(1, accordes.size)
            }
        }
        assertTrue("trouvé et allé", allerS in 4..20)
        assertTrue("le décodeur pris en route", decodait)
        assertTrue("tenu pendant l'image", tenuPendant)
        assertTrue("retour refusé pendant l'image", refusPendant > 50)
        // The picture over and its length gone by: the way back, to the dial before.
        assertEquals(0L, rl.tenuS())
        assertTrue(rl.retour())
        assertEquals(dial, cadran)
        assertEquals(2, accordes.size)
        assertEquals(hz.toDouble(), accordes[0].toDouble(), 150.0)

        val l = images().sortedBy { it.fileName }
        println(l.joinToString("\n") { "${it.fileName} « ${it.note} » complète ${it.complete} note ${note(it)}" })
        val direct = l.firstOrNull { !it.fileName.contains("_r") }
        assertNotNull("décodé en direct (pris en route)", direct)
        assertEquals("Robot 72", direct!!.mode)
        // Joined at the move, then decoded again whole from the IQ kept before it.
        val r2 = l.single { it.fileName.endsWith("_r2.png") }
        assertEquals(SstvMeta.NOTE_REPRISE_IQ, r2.note)
        assertTrue(r2.complete)
        assertTrue("note ${note(r2)}", note(r2) >= 85)
    }

    @Test fun `listening to a channel under its picture - the channel keeps it whole, the main decoder goes there after`() {
        val r36 = SstvMode.byName("Robot 36")!!
        val hz = dial + 60_000L
        val b = BandeQo100Synthetique(fs, dial, 11)
        b.balises()
        b.sstv(hz.toDouble(), 25.0, r36, debutS = 1.0)
        val st = StockageMemoire()
        val canaux = CanauxSstvPc(st, dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t }, filAuto = false)
        canaux.limite = 1
        canaux.tamponS = 10
        var cadran = dial
        canaux.principalHz = { cadran }
        canaux.journal = { println(it) }
        canaux.configure = { x -> x.satelliteDe = { SstvPc.QO100 }; x.journal = { println(it) } }
        canaux.prepare()
        val principal = SstvPc(StockageMemoire(), dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t })
        val stockage = StockageMemoire()
        val station = StationPc(stockage, Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        val sdr = SdrPc(station, SonPc(), stockage, portee).apply { lance = false }
        val rl = RechercheLargeSstvPc(sdr, principal, stockage, { true }, { t })
        // « Prise en route » chosen (off by default).
        rl.priseEnRoute = true
        rl.journal = { println(it) }
        rl.canauxSstv = canaux
        rl.cadranQo100 = { cadran }
        rl.qo100AuPoste = { false }
        val accordes = ArrayList<Pair<Int, Long>>()
        var s = 0
        rl.accordeQo100 = { x -> cadran = x; accordes += s to x }
        val d = RechercheTransponderSstv.decimateur(fs)
        val dialIq = (RechercheTransponderSstv.CENTRE_HZ - b.pllHz).toDouble()
        val bloc = 16_384
        val i = FloatArray(bloc); val q = FloatArray(bloc)
        val oi = FloatArray(bloc / d.facteur + 1); val oq = FloatArray(bloc / d.facteur + 1)
        var k = 0L; var seconde = 1
        var differe = false; var decodaitAuClic = false
        val fin = ((1.0 + r36.frameSeconds + 8.0) * fs).toLong()
        canaux.marqueCalage(0L)
        while (k < fin) {
            val n = minOf(bloc.toLong(), fin - k).toInt()
            b.bloc(k, i, q, n)
            val m = d.pousse(i, q, null, null, n, dialIq, 1, oi, oq)
            canaux.flux(oi, oq, m)
            k += n
            t += (n * 1000L / fs).toLong().coerceAtLeast(1L)
            if (k < seconde * fs) continue
            s = seconde++
            // The channel opened on the picture (as the search proposes it), then « Écouter ce canal » halfway.
            if (s == 3) assertEquals(null, canaux.propose(hz, r36.name))
            canaux.tic(); while (canaux.pompe()) {}
            if (s == 20) {
                decodaitAuClic = canaux.occupe(hz)
                assertFalse(rl.allerSur(hz, r36.name))
                differe = rl.allerApres(hz, r36.name)
            }
            rl.allerDiffere()
        }
        assertTrue("le canal décodait au clic", decodaitAuClic)
        assertTrue("clic accepté, différé", differe)
        // Moved once, after the picture (it ends at 37 s).
        assertEquals(1, accordes.size)
        assertTrue("allé à ${accordes[0].first} s", accordes[0].first >= 36)
        assertEquals(hz, accordes[0].second)
        val l = images().sortedBy { it.fileName }
        println(l.joinToString("\n") { "${it.fileName} complète ${it.complete} note ${note(it)}" })
        // One picture, whole, from the channel; no half from the main decoder.
        assertEquals(1, l.size)
        assertTrue(l[0].complete)
        assertEquals(1, l[0].canal)
    }
}

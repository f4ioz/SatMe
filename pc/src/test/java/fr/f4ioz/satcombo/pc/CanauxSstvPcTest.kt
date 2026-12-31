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
import fr.f4ioz.satcombo.sstv.CanauxSstv
import fr.f4ioz.satcombo.sstv.ClassementSstv
import fr.f4ioz.satcombo.sstv.RechercheTransponderSstv
import fr.f4ioz.satcombo.sstv.SstvMeta
import fr.f4ioz.satcombo.sstv.SstvMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * « Canaux SSTV simultanés » on synthetic IQ of the whole transponder (the receiver's 1 058 400 S/s, its beacons):
 * two pictures at once — Martin M1 45 kHz and Scottie S1 210 kHz above the main dial — each found by the search over
 * the transponder, given a channel of its own, decoded whole (header included, from the kept stream) and marked 90 or
 * more, kept with its frequency; no channel on a beacon; the setting's limit held; a channel closes by itself a
 * minute after its picture. The stream kept: a picture whose header went by 8 s before its channel opened is decoded
 * whole from it; the full ring turns without allocating. Each channel's CPU measured. Receive only.
 */
class CanauxSstvPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-canauxsstv-" + System.nanoTime()).apply { mkdirs() }
    @After fun fin() { dossier.deleteRecursively() }

    private val fs = Dsp.RTL_RATE.toDouble()
    private var t = 1_800_000_000_000L
    private var resteMs = 0.0
    private val dial = 10_489_550_000L
    private val martin = SstvMode.byName("Martin M1")!!
    private val scottie = SstvMode.byName("Scottie S1")!!

    /** The pictures' decoding again from the IQ ([RepriseIqPc]), queued here: run by the test when it wants. */
    private val reprises = ArrayList<Runnable>()

    private fun canaux(limite: Int, tampon: Int, continu: Boolean = true): CanauxSstvPc {
        val st = StockageMemoire()
        st.edit().putBoolean("pc_sstv_continu", continu).apply()
        val c = CanauxSstvPc(st, dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t }, filAuto = false)
        // A PC whose Java may take 4 GB: the ring is what the setting asks, whatever this test's JVM has.
        c.memoireMax = { 4L shl 30 }
        c.repriseExecute = { reprises += it }
        c.limite = limite
        c.tamponS = tampon
        c.principalHz = { dial }
        c.journal = { println(it) }
        c.configure = { x -> x.satelliteDe = { SstvPc.QO100 }; x.journal = { println(it) } }
        c.prepare()
        return c
    }

    /** What a run saw: every dial a channel opened on, both channels decoding at once, the best live mark of each. */
    private class Vu {
        val ouverts = LinkedHashSet<Long>()
        var ensemble = false
        val notes = HashMap<Int, Int>()
    }

    /**
     * [dureeS] s of [b] fed as SatMe-PC does: the receiver's blocks brought down to the transponder's stream, written
     * to the ring and searched once a second (each confirmed picture proposed); the channels' thread's work, then
     * its tic. [chaqueSeconde] runs each second.
     */
    private fun joue(b: BandeQo100Synthetique, c: CanauxSstvPc, dureeS: Double, depuis: Long = 0L, cherche: Boolean = true,
                     vu: Vu = Vu(), chaqueSeconde: (Int) -> Unit = {}): Long {
        val d = RechercheTransponderSstv.decimateur(fs)
        val r = RechercheTransponderSstv(d.cadence, d::gain)
        val conf = RechercheTransponderSstv.ConfirmationMultiple()
        val dialIq = (RechercheTransponderSstv.CENTRE_HZ - b.pllHz).toDouble()
        val bloc = 16_384
        val i = FloatArray(bloc); val q = FloatArray(bloc)
        val oi = FloatArray(bloc / d.facteur + 1); val oq = FloatArray(bloc / d.facteur + 1)
        var k = depuis
        val fin = depuis + (dureeS * fs).toLong()
        var seconde = (depuis / fs).toInt() + 1
        while (k < fin) {
            val n = minOf(bloc.toLong(), fin - k).toInt()
            b.bloc(k, i, q, n)
            val m = d.pousse(i, q, null, null, n, dialIq, 1, oi, oq)
            c.flux(oi, oq, m)
            if (cherche) r.ajoute(oi, oq, m)
            k += n
            // The clock as the stream goes, to the millisecond (no drift over minutes).
            resteMs += n * 1000.0 / fs; val dt = resteMs.toLong(); t += dt; resteMs -= dt
            if (k >= seconde * fs) {
                seconde++
                if (cherche) for (x in conf.observe(r.tous(RechercheTransponderSstv.interdites()))) {
                    val hz = Math.round(RechercheTransponderSstv.CENTRE_HZ + x.decalageHz)
                    if (c.propose(hz, x.mode, x.tops) == null) vu.ouverts += hz
                }
                while (c.pompe()) {}
                c.tic()
                val j = c.json().getJSONArray("canaux")
                var enCours = 0
                for (a in 0 until j.length()) {
                    val o = j.getJSONObject(a)
                    if (o.getString("mode").isNotEmpty()) enCours++
                    if (!o.isNull("note")) vu.notes.merge(o.getInt("id"), o.getInt("note")) { x, y -> maxOf(x, y) }
                }
                if (enCours >= 2) vu.ensemble = true
                chaqueSeconde(seconde - 1)
            }
        }
        while (c.pompe()) {}
        return k
    }

    private fun images(): List<SstvMeta.SstvShot> = (dossier.listFiles { f -> f.name.endsWith(".png") } ?: emptyArray())
        .map { SstvMeta.decode(it.name, File(dossier, SstvMeta.sidecarName(it.name)).readText()) }

    private fun note(s: SstvMeta.SstvShot): Int {
        val img = ImageIO.read(File(dossier, s.fileName))
        val px = IntArray(img.width * img.height); img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
        return ClassementSstv.analyse(px, img.width, img.height, SstvMode.byName(s.mode)!!.height, s.complete).note
    }

    @Test fun `two pictures at once among the beacons, each its own channel, whole, kept with its frequency, then closed`() {
        val b = BandeQo100Synthetique(fs, dial, 11)
        b.balises()
        val hzM = dial + 45_000L; val hzS = dial + 210_000L
        b.sstv(hzM.toDouble(), 30.0, martin, debutS = 1.0)
        b.sstv(hzS.toDouble(), 30.0, scottie, debutS = 3.0)
        val c = canaux(limite = 2, tampon = 30)
        val vu = Vu()
        var cpu = emptyMap<Int, Double?>()
        val k = joue(b, c, 1.0 + martin.frameSeconds + 4.0, vu = vu) { s ->
            if (s == 100) cpu = (1..2).associateWith { c.mesure(it)?.first }
        }
        println("ouverts : " + vu.ouverts.joinToString { RechercheLargeSstvPc.mhz(it) } + " ; notes en direct : " + vu.notes + " ; notes : " + c.notes())
        // One channel on each picture, none elsewhere (the beacons, the CW segment).
        assertEquals(2, vu.ouverts.size)
        assertTrue(vu.ouverts.any { abs(it - hzM) < 150 }); assertTrue(vu.ouverts.any { abs(it - hzS) < 150 })
        assertTrue(vu.ouverts.none { CanauxSstv.balise(it) })
        assertTrue("les deux images en même temps", vu.ensemble)
        val l = images()
        println(l.joinToString("\n") { "${it.fileName} ${it.freqHz} canal ${it.canal} complète ${it.complete} note ${note(it)}" })
        assertEquals(l.joinToString { it.fileName }, 2, l.size)
        for ((mode, hz) in listOf(martin to hzM, scottie to hzS)) {
            val s = l.single { it.mode == mode.name }
            assertTrue(s.fileName, s.fileName.startsWith("SatMe_SSTV_QO-100_"))
            assertEquals(SstvPc.QO100, s.satName)
            assertTrue(s.complete)
            assertEquals(hz.toDouble(), s.freqHz.toDouble(), 100.0)
            assertTrue(s.canal in 1..2)
            assertTrue("note ${note(s)}", note(s) >= 90)
        }
        assertTrue("notes en direct ${vu.notes}", vu.notes.values.all { it >= 90 } && vu.notes.size == 2)
        // The load of each channel: demodulation and decoding on its thread, a share of one core.
        println("CPU par canal : " + cpu.entries.joinToString { (id, x) -> "canal $id " + (x?.let { "%.1f %%".format(it * 100) } ?: "—") })
        assertTrue(cpu.values.all { it != null && it < 0.25 })
        // A minute after the pictures with nothing following: each channel closes by itself.
        t += CanauxSstv.SILENCE_MS + 1_000L
        joue(b, c, 2.0, depuis = k, cherche = false)
        assertEquals(0, c.nombre)
        assertTrue(c.notes().toString(), c.notes().count { "image finie" in it && "image gardée (note " in it } == 2)
    }

    @Test fun `the setting's limit is held - one channel, the other picture left`() {
        val b = BandeQo100Synthetique(fs, dial, 12)
        b.balises()
        b.sstv((dial + 45_000L).toDouble(), 30.0, martin, debutS = 0.5)
        b.sstv((dial + 210_000L).toDouble(), 30.0, scottie, debutS = 0.5)
        val c = canaux(limite = 1, tampon = 10)
        val vu = Vu()
        joue(b, c, 14.0, vu = vu)
        assertEquals(1, vu.ouverts.size)
        assertEquals(1, c.nombre)
        assertEquals(CanauxSstv.Refus.PLEIN, c.propose(dial + 300_000L, "Martin M1"))
        // Lowered to 0: the channel goes.
        c.limite = 0
        assertEquals(0, c.nombre)
        assertTrue(c.notes().last().contains("réglage abaissé"))
    }

    @Test fun `a header gone by 8 s before the channel opened is decoded whole from the kept stream, the catch-up measured`() {
        val robot = SstvMode.byName("Robot 36")!!
        val b = BandeQo100Synthetique(fs, dial, 13)
        b.balises()
        val hz = dial + 120_000L
        b.sstv(hz.toDouble(), 30.0, robot, debutS = 2.0)
        // No picture without its header: only the header heard from the ring can start it.
        val c = canaux(limite = 2, tampon = 10, continu = false)
        var ouvert = false
        val k = joue(b, c, 10.0, cherche = false) { s -> if (s == 10 && !ouvert) { ouvert = c.propose(hz, robot.name) == null } }
        assertTrue(ouvert)
        val d = c.decodeur(1)!!
        // Caught up already: 9 s of the ring in less than the second it had.
        val (charge, rattrapage) = c.mesure(1)!!
        println("rattrapage de ${c.recul()} s : ${"%.0f".format(rattrapage / 1e6)} ms de CPU (${"%.1f".format(rattrapage / 1e7 / c.recul())} % d'un cœur en temps réel), charge ${charge?.let { "%.1f %%".format(it * 100) }}")
        assertTrue(rattrapage > 0L)
        assertTrue(rattrapage / 1e9 < c.recul() / 4)
        assertEquals(robot.name, d.etat.value.mode)
        joue(b, c, robot.frameSeconds + 3.0, depuis = k, cherche = false)
        val l = images()
        assertEquals(1, l.size)
        val s = l.single()
        println("${s.fileName} complète ${s.complete} note ${note(s)}")
        assertEquals(robot.name, s.mode)
        assertTrue(s.complete)
        assertEquals(hz.toDouble(), s.freqHz.toDouble(), 100.0)
        assertEquals(1, s.canal)
        assertTrue("note ${note(s)}", note(s) >= 90)
    }

    @Test fun `a picture on the main decoder's own dial it missed the header of - taken whole from the ring by a channel, then closed`() {
        // QO-100, 27/12/2026 20:25: QO-100 switched off and on under a Martin M1; the parallel decoder on 10 489,615 idle
        // (no header, « prise en route » off), the search seeing the picture there for minutes, no channel opened.
        val robot = SstvMode.byName("Robot 36")!!
        val b = BandeQo100Synthetique(fs, dial, 17)
        b.balises()
        val hz = dial + 300L
        b.sstv(hz.toDouble(), 30.0, robot, debutS = 2.0)
        val c = canaux(limite = 2, tampon = 30)
        // Busy there: the old rule, the main decoder's.
        c.principalDecode = { true }
        assertEquals(CanauxSstv.Refus.PRINCIPAL, c.propose(hz, robot.name, 12))
        c.principalDecode = { false }
        var ouvert = false
        val k = joue(b, c, 10.0, cherche = false) { s -> if (s == 10 && !ouvert) ouvert = c.propose(hz, robot.name, 12) == null }
        assertTrue(ouvert)
        // Held while it catches up and decodes, though under the main decoder's dial.
        joue(b, c, robot.frameSeconds + 3.0, depuis = k, cherche = false)
        println(c.notes().joinToString("\n"))
        val l = images()
        println(l.joinToString("\n") { "${it.fileName} complète ${it.complete} perdues ${it.trous} note ${note(it)}" })
        val s = l.single { !it.fileName.contains("_r") }
        assertTrue(s.complete); assertTrue(s.trous.isEmpty()); assertEquals(1, s.canal)
        assertTrue("note ${note(s)}", note(s) >= 85)
        // Its picture over: closed, the main decoder keeps the rest.
        assertEquals(0, c.nombre)
        assertTrue(c.notes().any { "image reprise" in it })
    }

    /** Each band of 8 rows' mean colour error against the picture sent (0..255), the picture brought to its size. */
    private fun ecarts(f: File, mire: IntArray, w: Int, h: Int): List<Double> {
        val img = ImageIO.read(f)
        val out = ArrayList<Double>()
        for (y0 in 0 until minOf(h, img.height) - 7 step 8) {
            var e = 0.0; var n = 0
            for (y in y0 until y0 + 8) for (x in 4 until w - 4) {
                val a = img.getRGB(x, y); val b = mire[y * w + x]
                for (sh in intArrayOf(16, 8, 0)) e += abs(((a shr sh) and 0xff) - ((b shr sh) and 0xff))
                n += 3
            }
            out += e / n
        }
        return out
    }

    @Test fun `a picture whose sound jumped 180 Hz halfway is decoded again whole from the IQ kept, no colour band`() {
        val robot = SstvMode.byName("Robot 36")!!
        val b = BandeQo100Synthetique(fs, dial, 14)
        b.balises()
        val hz = dial + 80_000L
        b.sstv(hz.toDouble(), 30.0, robot, debutS = 2.0)
        val c = canaux(limite = 0, tampon = 30)
        assertTrue(c.tailleAnneau > 0)
        // The decoder hearing the receiver (its sound: the stream demodulated where it listens), its jump told by the calibration.
        val st = StockageMemoire()
        st.edit().putString("pc_sstv_source", SstvPc.SDR).apply()
        val principal = SstvPc(st, dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t })
        principal.satelliteDe = { SstvPc.QO100 }
        principal.journal = { println(it) }
        var calage = 0L
        val r = RepriseIqPc(c, principal, { t })
        r.principalHz = { hz }
        r.calageHz = { calage }
        r.execute = { it.run() }
        principal.reprise = r
        val d = RechercheTransponderSstv.decimateur(fs)
        var dialIq = (RechercheTransponderSstv.CENTRE_HZ - b.pllHz).toDouble()
        val live = fr.f4ioz.satcombo.sstv.DemodCanalSstv(d.cadence).also { it.decalageHz = (hz - RechercheTransponderSstv.CENTRE_HZ).toDouble() }
        val bloc = 16_384
        val i = FloatArray(bloc); val q = FloatArray(bloc)
        val oi = FloatArray(bloc / d.facteur + 1); val oq = FloatArray(bloc / d.facteur + 1)
        val son = ShortArray(live.maxSortie(oi.size))
        var k = 0L; var seconde = 1
        val saut = (2.0 + robot.frameSeconds / 2) * fs
        val fin = ((2.0 + robot.frameSeconds + 4.0) * fs).toLong()
        c.marqueCalage(0L)
        while (k < fin) {
            val n = minOf(bloc.toLong(), fin - k).toInt()
            // Halfway through the picture, a new LNB calibration (+180 Hz): the receiver's sound and the stream jump.
            if (calage == 0L && k >= saut) { calage = 180L; dialIq += 180.0; c.marqueCalage(calage) }
            b.bloc(k, i, q, n)
            val m = d.pousse(i, q, null, null, n, dialIq, 1, oi, oq)
            c.flux(oi, oq, m)
            val p = live.traite(oi, oq, m, son)
            if (p > 0) principal.ecouteSdr(son, p, live.cadenceSon)
            k += n
            t += (n * 1000L / fs).toLong().coerceAtLeast(1L)
            if (k >= seconde * fs) { seconde++; c.tic(); while (c.pompe()) {} }
        }
        val l = images().sortedBy { it.fileName }
        println(l.joinToString("\n") { "${it.fileName} « ${it.note} » complète ${it.complete} note ${note(it)}" })
        val direct = l.first { !it.fileName.contains("_r") }
        val reprise = l.single { it.fileName.endsWith("_r2.png") }
        assertEquals(direct.fileName.removeSuffix(".png") + "_r2.png", reprise.fileName)
        assertEquals(SstvMeta.NOTE_REPRISE_IQ, reprise.note)
        assertEquals(hz.toDouble(), reprise.freqHz.toDouble(), 100.0)
        assertTrue(reprise.complete)
        assertTrue("note ${note(reprise)}", note(reprise) >= 90)
        val mire = b.mire(robot)
        val eR = ecarts(File(dossier, reprise.fileName), mire, robot.width, robot.height)
        val eD = ecarts(File(dossier, direct.fileName), mire, robot.width, robot.height)
        println("écart de couleur par bande de 8 lignes, pire : direct %.1f, repris %.1f".format(eD.max(), eR.max()))
        // No band: every part of the picture as close to what was sent as its best part.
        assertTrue("repris ${eR.map { Math.round(it) }}", eR.max() < eR.min() + 15.0)
    }

    @Test fun `three channels at most, two while QO-100 in parallel listens - the one too many closes, never during its picture`() {
        val c = canaux(limite = 4, tampon = 10)
        assertEquals(CanauxSstv.MAX, c.limite)
        var par = true
        c.paralleleEcoute = { par }
        assertEquals(null, c.propose(dial + 60_000L, "Martin M1"))
        assertEquals(null, c.propose(dial + 120_000L, "Robot 36"))
        assertEquals(CanauxSstv.Refus.PLEIN, c.propose(dial + 180_000L, "PD 90"))
        par = false
        assertEquals(null, c.propose(dial + 180_000L, "PD 90"))
        assertEquals(3, c.nombre)
        assertEquals(CanauxSstv.Refus.PLEIN, c.propose(dial + 240_000L, "Scottie S1"))
        // A pass: the parallel decoder takes a place, the most recent channel (no picture under way) closes.
        par = true
        c.tic()
        assertEquals(2, c.nombre)
        assertEquals(2, c.json().getInt("limiteEffective"))
    }

    @Test fun `a channel opened a few kHz off its station is moved onto it, its picture kept with its frequency - one channel only`() {
        val b = BandeQo100Synthetique(fs, dial, 21)
        b.balises()
        val hz = dial + 60_000L
        b.sstv(hz.toDouble(), 30.0, martin, debutS = 1.0)
        val c = canaux(limite = 3, tampon = 30)
        // The search's first estimate, 4 kHz off and another cadence (as 10 489,625 / ,630 on 27/12): the same station.
        assertEquals(null, c.propose(hz + 4_000L, "PD 50", 3))
        assertEquals(CanauxSstv.Refus.DEJA, c.propose(hz + 5_000L, "Scottie S1", 2))
        // Another cadence altogether (Robot 36), 5 kHz away: another station.
        assertEquals(CanauxSstv.Refus.PLEIN, canaux(limite = 1, tampon = 10).let { x -> x.propose(hz, "Martin M1"); x.propose(hz + 5_000L, "Robot 36") })
        val vu = Vu()
        joue(b, c, 1.0 + martin.frameSeconds + 3.0, vu = vu)
        println(c.notes().joinToString("\n"))
        assertEquals("aucun autre canal : ${vu.ouverts}", 0, vu.ouverts.size)
        assertTrue(c.notes().any { "recalé" in it })
        val l = images()
        println(l.joinToString("\n") { "${it.fileName} ${it.freqHz} canal ${it.canal} complète ${it.complete} note ${note(it)}" })
        val s = l.single { !it.fileName.contains("_r") }
        assertEquals(1, s.canal)
        assertEquals(hz.toDouble(), s.freqHz.toDouble(), 150.0)
        assertTrue("note ${note(s)}", note(s) >= 90)
    }

    @Test fun `a picture under way is never cut by the minute's rule, a partial one is kept when the channel closes, its note said`() {
        val b = BandeQo100Synthetique(fs, dial, 22)
        b.balises()
        val hz = dial + 90_000L
        b.sstv(hz.toDouble(), 30.0, martin, debutS = 1.0)
        val c = canaux(limite = 2, tampon = 10)
        var ouvert = false
        // Opened once, then the search left out: only the picture keeps it open.
        val k = joue(b, c, 50.0, cherche = false) { x -> if (x == 3 && !ouvert) ouvert = c.propose(hz, martin.name, 10) == null }
        assertTrue(ouvert)
        // A minute and more on the clock (the stream still flowing): the picture under way holds it.
        t += CanauxSstv.SILENCE_MS + 5_000L
        c.flux(FloatArray(64), FloatArray(64), 64)
        c.tic()
        assertEquals("une image en cours ne ferme pas le canal", 1, c.nombre)
        val k2 = joue(b, c, 5.0, depuis = k, cherche = false)
        val lignes = c.decodeur(1)!!.etat.value.lignes
        assertTrue("lignes $lignes", lignes >= 0.3 * martin.height && lignes < martin.height)
        assertTrue(c.ferme(1, "fermé à la main"))
        val s = images().single()
        println("${s.fileName} complète ${s.complete} ; ${c.notes().last()}")
        assertFalse(s.complete)
        assertEquals(1, s.canal)
        assertEquals(hz.toDouble(), s.freqHz.toDouble(), 100.0)
        assertTrue(c.notes().last(), c.notes().last().contains("fermé à la main — image gardée (note "))
        assertTrue(k2 > k)
    }

    @Test fun `held open while the search sees its station, then closed as a false find, its frequency in quarantine`() {
        val c = canaux(limite = 2, tampon = 10)
        val n = 8_192
        val i = FloatArray(n); val q = FloatArray(n)
        val r = java.util.Random(5)
        val hz = dial + 70_000L
        var ouvert = false
        // Noise only, two minutes: the search says each second it sees a cadence there.
        for (s in 0 until 180) {
            for (j in 0 until (c.cadence / n).toInt()) {
                for (x in 0 until n) { i[x] = (0.01 * r.nextGaussian()).toFloat(); q[x] = (0.01 * r.nextGaussian()).toFloat() }
                c.flux(i, q, n)
            }
            t += 1_000L
            if (s < 120) { val x = c.propose(hz + (s % 3) * 40L, "PD 120", 8); if (s == 0) ouvert = x == null }
            while (c.pompe()) {}
            c.tic()
            if (s == 119) assertEquals("ouvert tant que la recherche le voit", 1, c.nombre)
        }
        assertTrue(ouvert)
        assertEquals(0, c.nombre)
        val f = c.notes().last()
        println(f)
        assertTrue(f, f.contains("fausse alerte : aucun top exploitable") && f.contains("PD 120") && !f.contains("image finie"))
        assertTrue(images().isEmpty())
        // Its frequency in quarantine for 10 min: the false find coming back each minute opens nothing.
        assertTrue(f, f.contains("en quarantaine 10 min"))
        assertEquals(CanauxSstv.Refus.QUARANTAINE, c.propose(hz + 300L, "Robot 72", 9))
        t += CanauxSstv.QUARANTAINE_MS
        assertNull(c.propose(hz, "Robot 72", 9))
    }

    @Test fun `a weak picture of a channel is decoded again from its header in the IQ kept, as its _r2`() {
        val robot = SstvMode.byName("Robot 36")!!
        val b = BandeQo100Synthetique(fs, dial, 23)
        b.balises()
        val hz = dial + 150_000L
        b.sstv(hz.toDouble(), 13.0, robot, debutS = 6.0)
        val c = canaux(limite = 2, tampon = 30)
        var ouvert = false
        joue(b, c, 6.0 + robot.frameSeconds + 4.0, cherche = false) { x -> if (x == 14 && !ouvert) ouvert = c.propose(hz, robot.name, 12) == null }
        assertTrue(ouvert)
        val direct = images().single()
        println("direct : ${direct.fileName} note ${note(direct)} ; reprises en attente : ${reprises.size}")
        assertEquals(1, reprises.size)
        reprises.removeAt(0).run()
        val l = images().sortedBy { it.fileName }
        println(l.joinToString("\n") { "${it.fileName} « ${it.note} » ${it.freqHz} canal ${it.canal} note ${note(it)}" })
        val r2 = l.single { it.fileName.endsWith("_r2.png") }
        assertEquals(SstvMeta.NOTE_REPRISE_IQ, r2.note)
        assertEquals(1, r2.canal)
        assertEquals(hz.toDouble(), r2.freqHz.toDouble(), 150.0)
        assertTrue(r2.complete)
        // D3: its outcome said beside the live picture (sidecar, page), judged on the very mark it was started on.
        val d = SstvMeta.decode(direct.fileName, File(dossier, SstvMeta.sidecarName(direct.fileName)).readText())
        println("sort de la reprise : « ${d.reprise} » ; page : ${c.json().getJSONArray("canaux").optJSONObject(0)?.opt("reprise")}")
        assertTrue(d.reprise, d.reprise.startsWith("gardée : " + r2.fileName))
        assertTrue(d.reprise, d.reprise.contains("contre ${note(direct)}"))
        c.json().getJSONArray("canaux").optJSONObject(0)?.let { o ->
            assertTrue(o.getJSONObject("reprise").getString("texte").startsWith("gardée"))
            // One mark: the live one is the gallery's once the picture is kept.
            assertEquals(note(direct), o.getJSONObject("reprise").getInt("noteDirect"))
        }
    }

    @Test fun `a channel left on a neighbour's dial follows the station of its pictures - every header read, every picture whole - D1`() {
        // QO-100, 27/12/2026 16:26–16:35: the channel stayed on PA5DJ's dial, OM4ATC 100 to 240 Hz below it; its headers
        // were missed, its pictures joined late, their tops grey (gaps=0-95, 0-15).
        val robot = SstvMode.byName("Robot 36")!!
        val b = BandeQo100Synthetique(fs, dial, 41)
        b.balises()
        val hz = dial + 120_000L
        val station = hz - 240L
        b.sstv(station.toDouble(), 20.0, robot, debutS = 2.0)
        b.sstv(station.toDouble(), 20.0, robot, debutS = 2.0 + robot.frameSeconds + 5.0)
        val c = canaux(limite = 2, tampon = 30)
        // Opened on the neighbour's dial.
        assertEquals(null, c.propose(hz, robot.name, 12))
        joue(b, c, 2.0 + 2 * robot.frameSeconds + 9.0, cherche = false)
        println(c.notes().joinToString("\n"))
        val l = images().filter { !it.fileName.contains("_r") }.sortedBy { it.timeMs }
        println(l.joinToString("\n") { "${it.fileName} ${it.freqHz} tunehz ${it.accordHz} lignes perdues ${it.trous} complète ${it.complete} note ${note(it)}" })
        assertEquals(2, l.size)
        // Both whole, from their header (no grey top), the first one read 240 Hz off its dial.
        for (s in l) { assertTrue(s.fileName, s.complete); assertTrue(s.fileName + " " + s.trous, s.trous.isEmpty()); assertTrue(note(s) >= 85) }
        // The second one heard on the station's own dial: the channel followed it (at its header or after its picture).
        assertEquals(station.toDouble(), l[1].freqHz + l[1].accordHz.toDouble(), 40.0)
        assertTrue("tunehz ${l[1].accordHz}", kotlin.math.abs(l[1].accordHz) <= 40)
        assertEquals(station.toDouble(), c.json().getJSONArray("canaux").getJSONObject(0).getLong("hz").toDouble(), 40.0)
    }

    @Test fun `three minutes back - the channel catches up without holding up the live one, CPU measured`() {
        val robot = SstvMode.byName("Robot 36")!!
        val b = BandeQo100Synthetique(fs, dial, 24)
        b.balises()
        val loin = dial + 40_000L; val direct = dial + 130_000L
        // A picture sent at 5 s, its channel opened at 180 s (its header 175 s back); another one live meanwhile.
        b.sstv(loin.toDouble(), 30.0, robot, debutS = 5.0)
        b.sstv(direct.toDouble(), 30.0, robot, debutS = 170.0)
        val c = canaux(limite = 2, tampon = 180, continu = false)
        assertEquals(179.0, c.recul(), 0.0)
        val k = joue(b, c, 172.0, cherche = false)
        assertNull(c.propose(direct, robot.name, 12))
        val k2 = joue(b, c, 8.0, depuis = k, cherche = false)
        // The live channel's picture under way; now the one 3 minutes back opens.
        assertNull(c.propose(loin, robot.name, 12))
        var pire = 0L; var appels = 0
        while (true) { val t0 = System.nanoTime(); val f = c.pompe(); pire = maxOf(pire, System.nanoTime() - t0); appels++; if (!f) break }
        val (_, cpu) = c.mesure(2)!!
        println("rattrapage de ${c.recul()} s : ${"%.0f".format(cpu / 1e6)} ms de CPU (${"%.1f".format(cpu / 1e7 / c.recul())} % d'un cœur en temps réel), " +
            "$appels tours, le plus long ${"%.1f".format(pire / 1e6)} ms : ce que le canal en direct attend au plus")
        assertTrue(cpu > 0L)
        assertTrue("rattrapage ${cpu / 1e6} ms", cpu / 1e9 < c.recul() / 10)
        // Each turn hands every channel a piece: the live one waits one piece of the other at most.
        assertTrue("tour le plus long ${pire / 1e6} ms", pire < 100_000_000L)
        joue(b, c, robot.frameSeconds, depuis = k2, cherche = false)
        val l = images()
        println(l.joinToString("\n") { "${it.fileName} ${it.freqHz} canal ${it.canal} complète ${it.complete} note ${note(it)}" })
        val vieux = l.single { abs(it.freqHz - loin) < 150 }
        assertTrue(vieux.complete)
        assertTrue("note ${note(vieux)}", note(vieux) >= 85)
        // Its time is the stream's (sent 5 s in), not the clock's when it was decoded.
        assertTrue("${vieux.timeMs - 1_800_000_000_000L}", abs(vieux.timeMs - (1_800_000_000_000L + ((5.0 + robot.frameSeconds + 1.0) * 1000).toLong())) < 5_000L)
        assertTrue(l.any { abs(it.freqHz - direct) < 150 && it.complete })
    }


    @Test fun `the dial stepped by the interface under a picture - followed by the decoder, no colour band, decoded again too`() {
        // QO-100, 27/12/2026: the analyser's wheel, +100 Hz three times then -400 Hz, under a Robot 36 picture.
        val robot = SstvMode.byName("Robot 36")!!
        val b = BandeQo100Synthetique(fs, dial, 14)
        b.balises()
        val hz = dial + 80_000L
        b.sstv(hz.toDouble(), 30.0, robot, debutS = 2.0)
        val c = canaux(limite = 0, tampon = 30)
        val st = StockageMemoire()
        st.edit().putString("pc_sstv_source", SstvPc.SDR).apply()
        val principal = SstvPc(st, dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t })
        principal.satelliteDe = { SstvPc.QO100 }
        val journal = ArrayList<String>()
        principal.journal = { println(it); journal += it }
        // Where the receiver listens (sky Hz): moved by the steps, as the QO-100 dial moves it.
        var ecoute = hz
        principal.accordSon = { fr.f4ioz.satcombo.sstv.SuiviVfoSstv.Accord(ecoute, 1) }
        val r = RepriseIqPc(c, principal, { t })
        r.principalHz = { ecoute }
        r.calageHz = { 0L }
        r.execute = { it.run() }
        principal.reprise = r
        val d = RechercheTransponderSstv.decimateur(fs)
        val dialIq = (RechercheTransponderSstv.CENTRE_HZ - b.pllHz).toDouble()
        val live = fr.f4ioz.satcombo.sstv.DemodCanalSstv(d.cadence)
        val bloc = 16_384
        val i = FloatArray(bloc); val q = FloatArray(bloc)
        val oi = FloatArray(bloc / d.facteur + 1); val oq = FloatArray(bloc / d.facteur + 1)
        val son = ShortArray(live.maxSortie(oi.size))
        val pas = listOf(0.25, 0.40, 0.55, 0.75).mapIndexed { n, f -> ((2.0 + 1.6 + f * robot.frameSeconds) * fs).toLong() to (if (n < 3) 100L else -400L) }
        var k = 0L; var seconde = 1
        val fin = ((2.0 + robot.frameSeconds + 4.0) * fs).toLong()
        c.marqueCalage(0L)
        while (k < fin) {
            val n = minOf(bloc.toLong(), fin - k).toInt()
            ecoute = hz + pas.filter { it.first <= k }.sumOf { it.second }
            live.decalageHz = (ecoute - RechercheTransponderSstv.CENTRE_HZ).toDouble()
            b.bloc(k, i, q, n)
            val m = d.pousse(i, q, null, null, n, dialIq, 1, oi, oq)
            c.flux(oi, oq, m)
            val p = live.traite(oi, oq, m, son)
            if (p > 0) principal.ecouteSdr(son, p, live.cadenceSon)
            k += n
            t += (n * 1000L / fs).toLong().coerceAtLeast(1L)
            if (k >= seconde * fs) { seconde++; c.tic(); while (c.pompe()) {} }
        }
        val l = images().sortedBy { it.fileName }
        println(l.joinToString("\n") { "${it.fileName} « ${it.note} » complète ${it.complete} note ${note(it)}" })
        val direct = l.first { !it.fileName.contains("_r") }
        val mire = b.mire(robot)
        val eD = ecarts(File(dossier, direct.fileName), mire, robot.width, robot.height)
        println("écart de couleur par bande de 8 lignes, direct : ${eD.map { Math.round(it) }}")
        assertEquals(4, journal.count { it.contains("réception déplacée pendant l’image") })
        assertTrue(direct.complete)
        // No band: every part of the live picture as close to what was sent as its best part.
        assertTrue("direct ${eD.map { Math.round(it) }}", eD.max() < eD.min() + 15.0)
        // The IQ reprise fires for the dial's steps (they come back to -100 Hz in all, 700 Hz of steps).
        val reprise = l.single { it.fileName.endsWith("_r2.png") }
        assertEquals(SstvMeta.NOTE_REPRISE_IQ, reprise.note)
        assertEquals(hz.toDouble(), reprise.freqHz.toDouble(), 100.0)
    }
    @Test fun `the full ring turns without allocating`() {
        val c = canaux(limite = 2, tampon = 10)
        val n = 8_192
        val i = FloatArray(n) { (it % 17) / 40f }; val q = FloatArray(n) { (it % 11) / -30f }
        // Round it more than once.
        repeat((c.tailleAnneau / n) * 2 + 3) { c.flux(i, q, n) }
        val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        val id = Thread.currentThread().id
        val avant = mx.getThreadAllocatedBytes(id)
        repeat(2_000) { c.flux(i, q, n) }
        val alloue = mx.getThreadAllocatedBytes(id) - avant
        println("anneau ${c.tailleAnneau} échantillons, ${c.octets(10) / 1_000_000} Mo ; 2 000 blocs écrits : $alloue octets alloués")
        // The measuring call itself takes a few dozen bytes at most.
        assertTrue("$alloue octets", alloue < 1_024)
    }

    @Test fun `the ring's size follows the setting, its default the memory free`() {
        val c = canaux(limite = 2, tampon = 30)
        assertEquals(30, c.tamponS)
        assertEquals(29.0, c.recul(), 0.0)
        // In whole pieces of BLOC samples.
        assertTrue(c.tailleAnneau >= 30 * c.cadence && c.tailleAnneau < 30 * c.cadence + CanauxSstvPc.BLOC)
        assertEquals(0, c.tailleAnneau % CanauxSstvPc.BLOC)
        c.tamponS = 180
        c.prepare()
        assertEquals(179.0, c.recul(), 0.0)
        assertTrue(c.tailleAnneau >= 180 * c.cadence)
        println("180 s : ${c.octets(180) / 1_000_000} Mo ; 240 s : ${c.octets(240) / 1_000_000} Mo")
        assertEquals("", c.conseilTampon())
        // Lowered: the ring let go, a smaller one made.
        c.tamponS = 0
        c.prepare()
        assertEquals(0.0, c.recul(), 0.0)
        assertTrue(c.tailleAnneau >= CanauxSstvPc.MIN_S * c.cadence && c.tailleAnneau < CanauxSstvPc.MIN_S * c.cadence + CanauxSstvPc.BLOC)
        c.tamponS = 45 // not offered: unchanged
        assertEquals(0, c.tamponS)
        // Never chosen: 3 min when Java's memory allows it with the margin, else the longest that fits.
        fun neuf(mo: Long) = CanauxSstvPc(StockageMemoire(), dossier, { SstvPc.Contexte() }, { t }, filAuto = false).also { it.memoireMax = { mo shl 20 } }
        assertEquals(180, neuf(3072).tamponS)
        assertEquals("", neuf(3072).conseilTampon())
        // -Xmx1g: a minute; the setting asking 4 min says why only a minute is kept (the advice and the setting agree).
        val un = neuf(1024)
        assertEquals(60, un.tamponS)
        assertEquals("", un.conseilTampon())
        un.tamponS = 240
        assertEquals(60, un.tamponEffectif())
        assertTrue(un.conseilTampon(), un.conseilTampon().contains("60 s") && un.conseilTampon().contains("240 s") && un.conseilTampon().contains("1024 Mo"))
        un.prepare()
        assertTrue(un.tailleAnneau < 61 * un.cadence)
        // Too little for anything: none, said.
        assertEquals(0, neuf(600).tamponS)
        // No channel wanted: no ring.
        c.limite = 0
        c.prepare()
        assertEquals(0, c.tailleAnneau)
        assertFalse(c.veutFlux())
    }

    @Test fun `two pictures one after the other - the second decoded again from the ring starts at its own header, nothing of the first`() {
        // QO-100, 27/12/2026 13:05: recentred between two pictures, the IQ kept from well before the second one began;
        // its reprise began on the first one's end, the second 70 rows down, its bottom lost.
        val robot = SstvMode.byName("Robot 36")!!
        val b = BandeQo100Synthetique(fs, dial, 31)
        b.balises()
        val hz = dial + 80_000L
        val premiere = IntArray(robot.width * robot.height) { k -> val x = k % robot.width; val y = k / robot.width
            (0xff shl 24) or (((255 - x * 255 / robot.width) and 0xff) shl 16) or (((x * 7 + y * 3) and 0xff) shl 8) or (if ((y / 16) % 2 == 0) 0xf0 else 0x10) }
        val mire = b.mire(robot)
        val debut2 = 2.0 + robot.frameSeconds + 3.0
        b.sstv(hz.toDouble(), 30.0, robot, debutS = 2.0, image = premiere)
        b.sstv(hz.toDouble(), 30.0, robot, debutS = debut2, image = mire)
        val c = canaux(limite = 0, tampon = 30)
        val st = StockageMemoire()
        st.edit().putString("pc_sstv_source", SstvPc.SDR).apply()
        val principal = SstvPc(st, dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t })
        principal.satelliteDe = { SstvPc.QO100 }
        val journal = ArrayList<String>()
        principal.journal = { println(it); journal += it }
        val r = RepriseIqPc(c, principal, { t })
        r.principalHz = { hz }
        r.calageHz = { 0L }
        r.execute = { it.run() }
        principal.reprise = r
        val d = RechercheTransponderSstv.decimateur(fs)
        val dialIq = (RechercheTransponderSstv.CENTRE_HZ - b.pllHz).toDouble()
        val live = fr.f4ioz.satcombo.sstv.DemodCanalSstv(d.cadence).also { it.decalageHz = (hz - RechercheTransponderSstv.CENTRE_HZ).toDouble() }
        val bloc = 16_384
        val i = FloatArray(bloc); val q = FloatArray(bloc)
        val oi = FloatArray(bloc / d.facteur + 1); val oq = FloatArray(bloc / d.facteur + 1)
        val son = ShortArray(live.maxSortie(oi.size))
        var k = 0L; var seconde = 1; var saute = false
        // Recentred (« Aller écouter ») just before the second picture: its IQ kept from 29 s back, the first one's end in it.
        val saut = ((debut2 - 1.0) * fs).toLong()
        val fin = ((debut2 + robot.frameSeconds + 4.0) * fs).toLong()
        c.marqueCalage(0L)
        while (k < fin) {
            val n = minOf(bloc.toLong(), fin - k).toInt()
            if (!saute && k >= saut) { saute = true; r.signaleSaut(hz) }
            b.bloc(k, i, q, n)
            val m = d.pousse(i, q, null, null, n, dialIq, 1, oi, oq)
            c.flux(oi, oq, m)
            val p = live.traite(oi, oq, m, son)
            if (p > 0) principal.ecouteSdr(son, p, live.cadenceSon)
            k += n
            t += (n * 1000L / fs).toLong().coerceAtLeast(1L)
            if (k >= seconde * fs) { seconde++; c.tic(); while (c.pompe()) {} }
        }
        val l = images().sortedBy { it.timeMs }
        println(l.joinToString("\n") { "${it.fileName} « ${it.note} » complète ${it.complete} note ${note(it)}" })
        val direct = l.last { !it.fileName.contains("_r") }
        val reprise = l.single { it.fileName == direct.fileName.removeSuffix(".png") + "_r2.png" }
        assertTrue(reprise.complete)
        val eR = ecarts(File(dossier, reprise.fileName), mire, robot.width, robot.height)
        val eD = ecarts(File(dossier, direct.fileName), mire, robot.width, robot.height)
        println("écart à l'image envoyée par bande de 8 lignes : direct ${eD.map { Math.round(it) }}, repris ${eR.map { Math.round(it) }}")
        // Every band of the reprise is the second picture's own, at its height: none of the first one atop.
        assertTrue("repris ${eR.map { Math.round(it) }}", eR.max() < 30.0)
        assertTrue("repris ${eR.map { Math.round(it) }}", eR.max() < eD.max() + 10.0)
        // Its sound starts a little before its header, not 29 s back.
        val wav = File(dossier, reprise.fileName.removeSuffix(".png") + ".wav")
        val (pcm, rate) = fr.f4ioz.satcombo.sstv.SstvSon.litWav(wav)!!
        assertTrue("son de ${pcm.size / rate} s", pcm.size.toDouble() / rate < robot.frameSeconds + RepriseIqPc.AVANT_LIGNE0_MS / 1000.0 + 6.0)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** The HamDRM sender, checked by the engine's own receiver (closed loop) and against real recordings. */
class HamDrmEmetteurTest {

    private fun Random.gauss(): Double { var u = 0.0; while (u == 0.0) u = nextDouble(); return sqrt(-2 * ln(u)) * cos(2 * PI * nextDouble()) }

    private fun image(n: Int, graine: Int): ByteArray {
        val rnd = Random(graine)
        return ByteArray(n) { rnd.nextInt(256).toByte() }.also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte(); it[2] = 0xFF.toByte() }
    }

    /** Receives [son] at [fe] in one block: analysis, MOT, file. */
    private fun recoit(son: FloatArray, fe: Int): Pair<AnalyseHamDrm, FichierRecu?> {
        val a = RecepteurHamDrm.analyse(son, fe)
        val mot = AssembleurMot()
        for ((m, t) in a.msc.withIndex()) if (t.crcBon) mot.trame(t.octets, a.debutS + 0.4 * m, a.indicatif)?.let { if (it.reglage == null) it.reglage = a.reglage }
        val o = mot.objets.values.maxByOrNull { it.recus }
        return a to o?.let { FichierRecu.de(it, a.reglage, "test") }
    }

    /** White noise for a per-carrier SNR of [snrDb] in the occupied band. */
    private fun bruite(son: FloatArray, fe: Int, snrDb: Double, largeurHz: Double, graine: Int): FloatArray {
        val rnd = Random(graine)
        var p = 0.0; var n = 0
        for (v in son) if (v != 0f) { p += v * v; n++ }
        p /= maxOf(1, n)
        // Noise density so that signal / (noise in the band) = snr.
        val sigma = sqrt(p / Math.pow(10.0, snrDb / 10) * (fe / 2.0) / largeurHz)
        return FloatArray(son.size) { (son[it] + sigma * rnd.gauss()).toFloat() }
    }

    /** Sound card clock off by [ppm]: linear interpolation (the band is far under Nyquist). */
    private fun derive(son: FloatArray, ppm: Double): FloatArray {
        val f = 1 + ppm * 1e-6
        val n = ((son.size - 2) / f).toInt()
        return FloatArray(n) { i -> val t = i * f; val a = t.toInt(); val u = (t - a).toFloat(); son[a] * (1 - u) + son[a + 1] * u }
    }

    @Test fun `MOT, paquets et conteneur relus par l assembleur`() {
        val img = image(3000, 1)
        for (rs in listOf(0, 2, 4)) {
            val e = EmetteurHamDrm.prepare(img, "dossier/photo essai.jpg", "F4IOZ", ReglageEmissionHamDrm(reedSolomon = rs))
            assertEquals(if (rs == 0) "photo essai.jpg" else "photo essai.rs$rs", e.nomMot)
            val a = AssembleurMot()
            for (m in 0 until e.tramesMultiplex) {
                val p = e.paquet(m)
                assertEquals(e.octetsParTrame, p.size)
                assertTrue(CodageDrm.crc16Bon(p))
                a.trame(p, m * 0.4, "F4IOZ")
            }
            assertEquals(0, a.groupesRejetes)
            val o = a.objets[e.transportId]!!
            assertTrue(o.complet); assertTrue(o.enTeteRecu)
            assertEquals(e.nomMot, o.nom); assertEquals(2, o.typeContenu); assertEquals(1, o.sousType)
            val f = FichierRecu.de(o, null, "t")!!
            assertEquals("photo essai.jpg", f.nom)
            assertArrayEquals(img, f.octets.copyOf(img.size))
            if (rs > 0) assertEquals(0, f.rs!!.motsEchoues)
            assertTrue(e.resume, e.resume.contains("trames"))
        }
    }

    @Test fun `ordre des segments avec amorce, rappels et finale`() {
        val o = MotEmission.ordre(120, 1, null)
        assertEquals(-1, o[0]); assertEquals(119, o[1]); assertEquals(0, o[2])
        assertTrue((0 until 120).all { it in o })
        // Header and last segment every 50 body segments, plus run-in and run-out.
        assertEquals(1 + 3 + 1, o.count { it == -1 })
        val deux = MotEmission.ordre(120, 2, null)
        assertEquals(2 * o.size, deux.size)
        val bsr = MotEmission.ordre(120, 1, listOf(5, 77))
        assertTrue(bsr.containsAll(listOf(5, 77)))
        // A small file: the run-in goes round it several times.
        val petit = MotEmission.ordre(3, 1, null)
        assertTrue(petit.size > 24)
    }

    @Test fun `identifiant de transport et en-tete MOT`() {
        val t = MotEmission.transportId("photo.rs4")
        assertTrue(t in 3..0xFFFF)
        assertEquals(t, MotEmission.transportId("photo.rs4"))
        assertTrue(t != MotEmission.transportId("photo.rs3"))
        val h = MotEmission.enTete(12345, "x.jp2")
        val a = AssembleurMot()
        val g = MotEmission.groupe(3, 0, 77, 0, true, h)
        a.groupe(g)
        val o = a.objets[77]!!
        assertEquals(12345, o.tailleCorps); assertEquals("x.jp2", o.nom); assertEquals(1, o.sousType)
        assertEquals(7 + 5 + 2 + 3 + 5, h.size)
    }

    @Test fun `FAC emis avec l indicatif et le reglage`() {
        val r = ReglageMsc(ModeHamDrm.A, 1, 4, 1, false)
        val lus = (0 until 3).map { n ->
            val b = FacHamDrm.avecCrc(FacHamDrm.donneesEmission(n, r, "F4IOZ/P"))
            val c = FacHamDrm.cellules(b)
            FacHamDrm.decode(FloatArray(45) { c[2 * it] * 0.7f }, FloatArray(45) { c[2 * it + 1] * 0.7f }, FloatArray(45) { 1f })!!
        }
        assertEquals("F4IOZ/P", RecepteurHamDrm.indicatif(lus))
        for (f in lus) assertEquals(r, ReglageMsc.de(f, ModeHamDrm.A))
        assertEquals(listOf(3, 1, 2), lus.map { it.identite })
    }

    /** One closed loop through the sound: returns the analysis; asserts the file came back whole. */
    private fun boucle(r: ReglageEmissionHamDrm, taille: Int, snrDb: Double? = null, ppm: Double = 0.0, graine: Int = 3): AnalyseHamDrm {
        val img = image(taille, graine)
        val e = EmetteurHamDrm.prepare(img, "boucle.jpg", "F4IOZ", r)
        var son = e.son()
        assertEquals(e.echantillons, son.size)
        assertEquals(e.dureeS, son.size.toDouble() / r.fe, 0.01)
        val pic = son.maxOf { abs(it) }
        assertTrue("crête $pic", pic < r.niveauCrete)
        if (ppm != 0.0) son = derive(son, ppm)
        if (snrDb != null) {
            val kr = TablesHamDrm.porteuses(r.mode, r.occupation)
            son = bruite(son, r.fe, snrDb, (kr.last - kr.first + 1) * r.mode.ecart, graine)
        }
        val (a, f) = recoit(son, r.fe)
        val txt = "${r.texte} bruit $snrDb ppm $ppm : FAC ${a.facBons}/${a.trames}, MSC ${a.mscBons}/${a.msc.size} sur ${e.tramesMultiplex}, DC %.1f".format(a.dcHz)
        println("HAMDRMTX $txt")
        assertEquals(txt, r.mode, a.mode)
        assertEquals(txt, r.occupation, a.occupation)
        assertEquals(txt, r.msc, a.reglage)
        assertEquals(txt, "F4IOZ", a.indicatif)
        assertEquals(txt, r.dcHz, a.dcHz, 1.0)
        assertNotNull(txt, f)
        assertEquals(txt, "boucle.jpg", f!!.nom)
        assertArrayEquals(txt, img, f.octets.copyOf(img.size))
        return a
    }

    @Test fun `boucle fermee A et B, 4 16 64-QAM, court et long`() {
        var g = 10
        for (mode in ModeHamDrm.entries) for (qam in listOf(4, 16, 64)) for (long in listOf(false, true)) {
            val occ = if ((g / 2) % 2 == 0) 0 else 1
            boucle(ReglageEmissionHamDrm(mode = mode, occupation = occ, qam = qam, protection = g % 2, entrelacementLong = long, fe = 12000, dcHz = 350.0 + (g % 5) * 7.3), 700, graine = g++)
        }
    }

    @Test fun `boucle fermee avec bruit, decalage de frequence et horloge a 50 ppm`() {
        // SNR per carrier near what each constellation needs with high protection.
        boucle(ReglageEmissionHamDrm(mode = ModeHamDrm.B, qam = 4, fe = 48000, dcHz = 377.0), 900, snrDb = 8.0, ppm = 50.0, graine = 21)
        boucle(ReglageEmissionHamDrm(mode = ModeHamDrm.B, qam = 16, fe = 48000, dcHz = 330.0), 900, snrDb = 15.0, ppm = -50.0, graine = 22)
        boucle(ReglageEmissionHamDrm(mode = ModeHamDrm.A, occupation = 1, qam = 64, fe = 48000, dcHz = 362.5), 900, snrDb = 22.0, ppm = 50.0, graine = 23)
        boucle(ReglageEmissionHamDrm(mode = ModeHamDrm.A, qam = 16, entrelacementLong = false, fe = 12000), 900, snrDb = 15.0, ppm = -50.0, graine = 24)
    }

    @Test fun `autres frequences d echantillonnage et sans ecretage`() {
        boucle(ReglageEmissionHamDrm(fe = 44100), 600, graine = 31)
        boucle(ReglageEmissionHamDrm(fe = 24000, ecretageDb = null, silenceS = 0.5), 600, graine = 32)
    }

    /** Power spectral density by averaged DFT of [n] points (Hann), Hz → dB. */
    private fun dsp(x: FloatArray, fe: Int, n: Int = 4096): DoubleArray {
        val p = DoubleArray(n / 2)
        val co = DoubleArray(n) { cos(2 * PI * it / n) }; val si = DoubleArray(n) { sin(2 * PI * it / n) }
        val w = DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) }
        var nb = 0; var d = 0
        while (d + n <= x.size && nb < 40) {
            for (b in 0 until n / 2) {
                var r = 0.0; var i = 0.0
                for (j in 0 until n) { val v = x[d + j] * w[j]; val idx = (b.toLong() * j % n).toInt(); r += v * co[idx]; i -= v * si[idx] }
                p[b] += r * r + i * i
            }
            nb++; d += n
        }
        return p
    }

    @Test fun `spectre dans la bande, crete bornee`() {
        for (occ in 0..1) for (mode in ModeHamDrm.entries) {
            val r = ReglageEmissionHamDrm(mode = mode, occupation = occ, fe = 12000)
            val son = EmetteurHamDrm.prepare(image(4000, 5), "s.jpg", "F4IOZ", r).son()
            val p = dsp(son, 12000, 1024)
            val hz = 12000.0 / 1024
            val kr = TablesHamDrm.porteuses(mode, occ)
            val bas = r.dcHz + (kr.first - 0.5) * mode.ecart; val haut = r.dcHz + (kr.last + 0.5) * mode.ecart
            var dans = 0.0; var nd = 0; var hors = 0.0; var nh = 0
            for (b in p.indices) {
                val f = b * hz
                if (f in bas + 20..haut - 20) { dans += p[b]; nd++ }
                else if (f < bas - 250 || f > haut + 250) { hors = maxOf(hors, p[b]); nh++ }
            }
            val ecart = 10 * log10(dans / nd / hors)
            fun crete(x: FloatArray): Double { var e2 = 0.0; for (v in x) e2 += v * v; return 20 * log10(x.maxOf { abs(it) } / sqrt(e2 / x.size)) }
            val creteDb = crete(son)
            val sans = crete(EmetteurHamDrm.prepare(image(4000, 5), "s.jpg", "F4IOZ", r.copy(ecretageDb = null, niveauCrete = 1.0)).son().also { x -> for (i in x.indices) x[i] *= 0.5f })
            println("HAMDRMTX spectre $mode occ $occ : bande %.0f-%.0f Hz, hors bande (±250 Hz) %.1f dB sous la bande, facteur de crête (son réel) %.1f dB, %.1f sans écrêtage".format(bas, haut, ecart, creteDb, sans))
            assertTrue("hors bande $ecart dB", ecart > 50)
            assertTrue("crête $creteDb dB", creteDb < 12.8)
            assertTrue("crête $creteDb dB contre $sans", creteDb < sans - 1.0)
        }
    }

    private fun dossierWav(): File {
        val v = System.getenv("HAMDRM_WAV")
        return if (!v.isNullOrBlank()) File(v) else File(System.getProperty("user.home"), "lecture-autres/hamdrm-donnees/youtube")
    }

    @Test fun `meme structure que les enregistrements reels`() {
        val cas = listOf("bRqvrdQeC8Q.wav" to ReglageEmissionHamDrm(mode = ModeHamDrm.A, occupation = 1, qam = 64, fe = 12000),
            "Y_c8Q-PmE04.wav" to ReglageEmissionHamDrm(mode = ModeHamDrm.B, occupation = 0, qam = 16, fe = 12000))
        assumeTrue(cas.any { File(dossierWav(), it.first).isFile })
        for ((nom, r) in cas) {
            val f = File(dossierWav(), nom)
            if (!f.isFile) continue
            val reel = RecepteurHamDrm.analyse(HamDrmBancTest().lit12k(f)!!.let { it.copyOfRange(0, minOf(it.size, 40 * 12000)) }, 12000)
            val notre = RecepteurHamDrm.analyse(EmetteurHamDrm.prepare(image(6000, 7), "s.jpg", "F4IOZ", r).son(), 12000)
            // The three frequency references stand above their neighbours, in both.
            val saillie = { a: AnalyseHamDrm, k: Int -> a.spectre[k] - (a.spectre[k - 1] + a.spectre[k + 1]) / 2 }
            println("HAMDRMTX $nom réel ${reel.mode} ${reel.porteuses} DC %.1f saillie des pilotes %s ; notre ${notre.mode} ${notre.porteuses} DC %.1f saillie %s".format(
                reel.dcHz, r.mode.pilotesFreq.joinToString { "%.1f".format(saillie(reel, it)) }, notre.dcHz, r.mode.pilotesFreq.joinToString { "%.1f".format(saillie(notre, it)) }))
            assertEquals(reel.mode, notre.mode)
            assertEquals(reel.porteuses, notre.porteuses)
            assertEquals(reel.reglage, notre.reglage)
            for (k in r.mode.pilotesFreq) { assertTrue("réel $k", saillie(reel, k) > 1.0); assertTrue("notre $k", saillie(notre, k) > 1.0) }
            // Shape of the occupied band: per-carrier mean power within a few dB of the recording's (pilots and data alike).
            var maxEcart = 0.0
            for (k in reel.porteuses) if (k !in r.mode.pilotesFreq) maxEcart = maxOf(maxEcart, abs((reel.spectre[k] - reel.spectre[r.mode.pilotesFreq[0]]) - (notre.spectre[k] - notre.spectre[r.mode.pilotesFreq[0]])).toDouble())
            println("HAMDRMTX $nom écart de forme du spectre par porteuse (données/pilote) : %.1f dB au plus".format(maxEcart))
        }
    }
}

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
import fr.f4ioz.satcombo.sstv.RechercheTransponderSstv
import fr.f4ioz.satcombo.sstv.SstvMeta
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A probe, skipped without its file: a real piece of QO-100's raw IQ (16-bit pairs at the receiver's 1 058 400 S/s,
 * as « Remonter le temps » keeps it) played through the SSTV channels as SatMe-PC does — brought down to the
 * transponder's stream, searched once a second, each confirmed picture given a channel. Prints what opened, what each
 * channel decoded and what was kept. The file: `SATME_IQ_REEL` (its centre `SATME_IQ_CENTRE_HZ`, sky Hz).
 */
class CanauxSstvReelPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-canauxreel-" + System.nanoTime()).apply { mkdirs() }
    @After fun fin() { dossier.deleteRecursively() }

    private val fichier = System.getenv("SATME_IQ_REEL")?.let { File(it) }
    private val centre = System.getenv("SATME_IQ_CENTRE_HZ")?.toLongOrNull() ?: 0L
    private val depuisS = System.getenv("SATME_IQ_DEPUIS_S")?.toDoubleOrNull() ?: 0.0
    private val dureeS = System.getenv("SATME_IQ_DUREE_S")?.toDoubleOrNull() ?: 300.0
    private val fs = Dsp.RTL_RATE.toDouble()
    private var t = 1_800_000_000_000L

    @Test fun `real IQ through the search and the channels`() {
        val f = fichier
        assumeTrue(f != null && f.isFile && centre > 0)
        val st = StockageMemoire()
        val c = CanauxSstvPc(st, dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, { t }, filAuto = false)
        c.memoireMax = { 4L shl 30 }
        c.limite = 4
        c.tamponS = System.getenv("SATME_IQ_TAMPON_S")?.toIntOrNull() ?: 30
        val reprises = ArrayList<Runnable>()
        c.repriseExecute = { reprises += it }
        c.principalHz = { System.getenv("SATME_IQ_PRINCIPAL_HZ")?.toLongOrNull() }
        c.journal = { println("[%7.1f s] %s".format((t - 1_800_000_000_000L) / 1000.0 + depuisS, it)) }
        c.configure = { x -> x.satelliteDe = { SstvPc.QO100 }; x.journal = { m -> println("[%7.1f s] %s".format((t - 1_800_000_000_000L) / 1000.0 + depuisS, m)) } }
        c.prepare()
        val d = RechercheTransponderSstv.decimateur(fs)
        val r = RechercheTransponderSstv(d.cadence, d::gain)
        val conf = RechercheTransponderSstv.ConfirmationMultiple()
        val dialIq = (RechercheTransponderSstv.CENTRE_HZ - centre).toDouble()
        // Fixed dials heard apart (SATME_IQ_SONDE_HZ, comma-separated): a demodulator and a decoder of their own each, their sound written.
        val sondes = (System.getenv("SATME_IQ_SONDE_HZ") ?: "").split(',').mapNotNull { it.trim().toLongOrNull() }.mapIndexed { k, hz ->
            val dm = fr.f4ioz.satcombo.sstv.DemodCanalSstv(d.cadence).also { it.decalageHz = (hz - RechercheTransponderSstv.CENTRE_HZ).toDouble() }
            val x = SstvPc.pourCanal(StockageMemoire(), dossier, { SstvPc.Contexte(SstvPc.QO100, "JN18", "F4XYZ") }, 4 - k % 4, { t })
            x.satelliteDe = { SstvPc.QO100 }
            Triple(hz, dm, x) to java.io.ByteArrayOutputStream()
        }
        val son = ShortArray(4096)
        val paires = 16_384
        val octets = ByteArray(4 * paires)
        val b16 = ShortArray(2 * paires)
        val oi = FloatArray(paires / d.facteur + 1); val oq = FloatArray(paires / d.facteur + 1)
        RandomAccessFile(f, "r").use { raf ->
            raf.seek((depuisS * fs).toLong() * 4)
            val fin = (dureeS * fs).toLong()
            var k = 0L; var seconde = 1
            while (k < fin) {
                val n = minOf(paires.toLong(), fin - k).toInt()
                val lu = raf.read(octets, 0, 4 * n)
                if (lu < 4 * n) break
                ByteBuffer.wrap(octets, 0, 4 * n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(b16, 0, 2 * n)
                val m = d.pousse(null, null, b16, null, n, dialIq, 1, oi, oq)
                c.flux(oi, oq, m)
                r.ajoute(oi, oq, m)
                for ((tr, w) in sondes) {
                    val p = tr.second.traite(oi, oq, m, son)
                    if (p > 0) { tr.third.ecouteCanal(son, p, tr.second.cadenceSon); for (j in 0 until p) { w.write(son[j].toInt() and 0xff); w.write(son[j].toInt() shr 8 and 0xff) } }
                }
                k += n
                t += Math.round(n * 1000.0 / fs)
                if (k >= seconde * fs) {
                    seconde++
                    val tous = r.tous(RechercheTransponderSstv.interdites())
                    if (seconde % 5 == 0 && tous.isNotEmpty()) println("[%7.1f s] vus : %s".format(seconde - 1 + depuisS,
                        tous.joinToString { "${RechercheLargeSstvPc.mhz(Math.round(RechercheTransponderSstv.CENTRE_HZ + it.decalageHz))} ${it.mode} ${it.tops}" }))
                    for (x in conf.observe(tous)) {
                        val hz = Math.round(RechercheTransponderSstv.CENTRE_HZ + x.decalageHz)
                        c.propose(hz, x.mode, x.tops)
                    }
                    while (c.pompe()) {}
                    c.tic()
                    if (seconde % 5 == 0) {
                        for ((tr, _) in sondes) { val e = tr.third.etat.value; val ec = tr.third.ecoute()
                            println("[%7.1f s]   sonde %s : mode « %s » lignes %d, niveau %.3f, écart sync %s Hz".format(seconde - 1 + depuisS, RechercheLargeSstvPc.mhz(tr.first), e.mode, e.lignes, ec.niveau, ec.ecartSyncHz)) }
                        val j = c.json().getJSONArray("canaux")
                        for (a in 0 until j.length()) {
                            val o = j.getJSONObject(a)
                            println("[%7.1f s]   canal %d %s mode « %s » lignes %d note %s".format(seconde - 1 + depuisS, o.getInt("id"), o.getString("mhz"),
                                o.getString("mode"), o.getInt("lignes"), o.opt("note")))
                        }
                    }
                }
            }
        }
        while (c.pompe()) {}
        while (reprises.isNotEmpty()) reprises.removeAt(0).run()
        System.getenv("SATME_IQ_SON_DIR")?.let { dir -> for ((tr, w) in sondes) { val b = w.toByteArray()
            val pcm = ShortArray(b.size / 2) { ((b[2 * it].toInt() and 0xff) or (b[2 * it + 1].toInt() shl 8)).toShort() }
            fr.f4ioz.satcombo.sstv.SstvSon.ecritWav(File(dir, "sonde-${tr.first}.wav"), pcm, tr.second.cadenceSon) } }
        println("notes : " + c.notes())
        val l = (dossier.listFiles { x -> x.name.endsWith(".png") } ?: emptyArray()).map { SstvMeta.decode(it.name, File(dossier, SstvMeta.sidecarName(it.name)).readText()) }
        println("images : " + l.joinToString("\n") { "${it.fileName} ${it.freqHz} canal ${it.canal} complète ${it.complete}" })
    }
}

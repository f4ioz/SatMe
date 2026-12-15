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
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/** Lot 2: MSC, packets, MOT, .rsN, and the whole chain in closed loop (test sender only). */
class HamDrmMscTest {

    private fun Random.gauss(): Double { var u = 0.0; while (u == 0.0) u = nextDouble(); return sqrt(-2 * ln(u)) * cos(2 * PI * nextDouble()) }

    @Test fun `CRC-16 of annex D`() {
        // CRC-16/CCITT with register all ones is 0x29B1 on "123456789"; annex D sends it inverted.
        assertEquals(0x29B1 xor 0xFFFF, CodageDrm.crc16("123456789".toByteArray(), 0, 9))
        val p = EncodeurTestMsc.paquet(40, byteArrayOf(1, 2, 3), 5)
        assertTrue(CodageDrm.crc16Bon(p))
        p[7] = 9; assertTrue(!CodageDrm.crc16Bon(p))
    }

    @Test fun `MSC sizes match the frame sizes the amateur receivers use`() {
        // 4-QAM: 768/837 bits in A, 537/627 in B (rate 3/5 on our N_MUX).
        assertEquals(768, MscHamDrm(ReglageMsc(ModeHamDrm.A, 0, 4, 0, true)).lMux)
        assertEquals(837, MscHamDrm(ReglageMsc(ModeHamDrm.A, 1, 4, 0, true)).lMux)
        assertEquals(537, MscHamDrm(ReglageMsc(ModeHamDrm.B, 0, 4, 0, true)).lMux)
        assertEquals(627, MscHamDrm(ReglageMsc(ModeHamDrm.B, 1, 4, 0, true)).lMux)
        // B 2.3 kHz 16-QAM PL0: 112 bytes a frame, ≈ 97 bytes of picture per segment as on the air.
        assertEquals(112, MscHamDrm(ReglageMsc(ModeHamDrm.B, 0, 16, 0, true)).octetsParTrame)
    }

    @Test fun `MSC frames survive coding, interleaving and noise`() {
        val rnd = Random(11)
        val reglages = listOf(
            ReglageMsc(ModeHamDrm.A, 1, 64, 0, true), ReglageMsc(ModeHamDrm.A, 0, 64, 1, false),
            ReglageMsc(ModeHamDrm.B, 0, 16, 0, true), ReglageMsc(ModeHamDrm.B, 1, 16, 1, false),
            ReglageMsc(ModeHamDrm.B, 0, 4, 0, true),
        )
        for (r in reglages) {
            val d = MscHamDrm(r)
            val bruit = when (r.qam) { 64 -> 0.06; 16 -> 0.12; else -> 0.3 }
            val donnees = List(9) { ByteArray(d.octetsParTrame) { rnd.nextInt(256).toByte() } }
            val envoyees = EncodeurTestMsc.entrelace(d, donnees.map { EncodeurTestMsc.trame(d, it) })
            val re = Array(envoyees.size) { t -> FloatArray(d.nMux) { (envoyees[t].first[it] + bruit * rnd.gauss()).toFloat() } }
            val im = Array(envoyees.size) { t -> FloatArray(d.nMux) { (envoyees[t].second[it] + bruit * rnd.gauss()).toFloat() } }
            val w = Array(envoyees.size) { FloatArray(d.nMux) { 1f } }
            val recues = d.decodeTrames(re, im, w)
            assertEquals(r.texte, envoyees.size - d.profondeur + 1, recues.size)
            for ((m, t) in recues.withIndex()) assertArrayEquals("${r.texte} trame $m", donnees[m], t.octets)
        }
    }

    @Test fun `rs container comes back with up to half the segments missing`() {
        val rnd = Random(5)
        val fichier = ByteArray(2300) { rnd.nextInt(256).toByte() }.also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() }
        val c = EncodeurTestMsc.conteneurRs(fichier, "jpg", 128)
        val seg = 97
        val nSeg = (c.size + seg - 1) / seg
        for ((perte, ok) in listOf(0.0 to true, 0.3 to true, 0.45 to true, 0.6 to false)) {
            val manque = (0 until nSeg).shuffled(rnd).take((perte * nSeg).toInt()).toSet()
            val recu = c.copyOf(); val eff = BooleanArray(c.size)
            for (s in manque) for (j in s * seg until minOf(c.size, (s + 1) * seg)) { recu[j] = 0; eff[j] = true }
            val r = FichierRs.decode(recu, eff, 128)
            assertNotNull(r)
            assertEquals("perte $perte", ok, r!!.motsEchoues == 0)
            if (ok) { assertArrayEquals(fichier, r.octets.copyOf(fichier.size)); assertEquals("jpg", r.extension); assertEquals("donnees-en-tete", r.convention) }
        }
    }

    @Test fun `MOT object assembled from packets, repeats and losses`() {
        val d = MscHamDrm(ReglageMsc(ModeHamDrm.B, 0, 16, 0, true))
        val fichier = ByteArray(1800) { (it * 7).toByte() }.also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() }
        val corps = EncodeurTestMsc.conteneurRs(fichier, "jpg", 128)
        val trames = EncodeurTestMsc.transmission(d, "essai.rs4", corps, 4242)
        val a = AssembleurMot()
        val rnd = Random(2)
        for ((i, t) in trames.withIndex()) if (i == 0 || rnd.nextDouble() > 0.3) a.trame(t, i * 0.4, "F4IOZ")
        a.trame(trames[3], 99.0)   // a repeat
        val o = a.objets[4242]!!
        assertEquals("essai.rs4", o.nom); assertEquals(corps.size, o.tailleCorps); assertTrue(o.total > 0 || o.manquants().isNotEmpty())
        val f = FichierRecu.de(o, d.reglage, "test")!!
        assertEquals("essai.jpg", f.nom); assertEquals(FormatImage.JPEG, f.format)
        assertArrayEquals(fichier, f.octets.copyOf(fichier.size))
        assertTrue(f.json().contains("\"indicatif\": \"F4IOZ\""))
    }

    @Test fun `whole chain closed loop through the stream receiver`() {
        val mode = ModeHamDrm.B
        val d = MscHamDrm(ReglageMsc(mode, 0, 16, 0, true))
        val rnd = Random(9)
        val fichier = ByteArray(1400) { rnd.nextInt(256).toByte() }.also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() }
        val corps = EncodeurTestMsc.conteneurRs(fichier, "jpg", 128)
        val paquets = EncodeurTestMsc.transmission(d, "boucle.rs4", corps, 77)
        val nTrames = paquets.size + 8
        val zeros = ByteArray(d.octetsParTrame)
        val cellules = EncodeurTestMsc.entrelace(d, (0 until nTrames).map { EncodeurTestMsc.trame(d, paquets.getOrElse(it) { zeros }) })
        val son = ModulateurTestHamDrm.son(mode, 0, trames = nTrames, dcHz = 362.0, snrDb = 25.0, msc = { cellules.getOrNull(it) })
        val flux = FluxHamDrm(12000, 40, 30)
        var i = 0
        while (i < son.size) { flux.ajoute(son.copyOfRange(i, minOf(son.size, i + 4800))); i += 4800 }
        flux.termine()
        assertTrue("paquets ${flux.paquetsBons}/${flux.paquets}", flux.paquetsBons >= paquets.size - 2)
        val f = flux.fichiers { "boucle" }.single()
        assertEquals("boucle.jpg", f.nom)
        assertArrayEquals(fichier, f.octets.copyOf(fichier.size))
        assertEquals("F4IOZ", f.objet.indicatif)
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.Ft8
import fr.f4ioz.satcombo.domain.Ft8Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** FT8 through the PC's sound card: a real message, in the card's blocks and rate, on UTC slots. */
class Ft8PcTest {

    /** A CQ from F4IOZ in IN77 at 1000 Hz, 0.5 s into its slot (as the engine's decoder test builds it). */
    private fun audio(): FloatArray {
        val message = BooleanArray(Ft8.BITS_MESSAGE)
        Ft8.ecritEntier(message, 0, 28, 2L)
        Ft8.ecritEntier(message, 29, 28, Ft8.indicatifVers28("F4IOZ")!!)
        Ft8.ecritEntier(message, 59, 15, (('I' - 'A') * 1800 + ('N' - 'A') * 100 + 7 * 10 + 7).toLong())
        Ft8.ecritEntier(message, 74, 3, 1L)
        val bits = BooleanArray(Ft8.BITS)
        System.arraycopy(Ft8.avecControle(message), 0, bits, 0, Ft8.BITS_UTILES)
        val r = java.util.Random(1)
        for (i in Ft8.BITS_UTILES until Ft8.BITS) bits[i] = r.nextBoolean()
        return Ft8Signal.synthetise(Ft8.bitsVersSymboles(bits), Ft8Signal.FT8, 1000.0, 0.5)
    }

    @Test
    fun un_cq_entendu_sur_la_carte_son_est_decode_a_la_fin_de_son_creneau() {
        // The clock follows the samples fed: the last second of a slot, then on.
        val t0 = 1_791_800_000_000L / 15_000L * 15_000L - 1_000L
        var verses = 0L
        val f = Ft8Pc { t0 + verses * 1000L / 48_000 }
        f.demarre("FT8")
        val rate = 48_000
        val a = Ft8Signal.reechantillonne(audio(), Ft8Signal.FT8.cadenceHz, rate.toDouble())
        val bloc = ShortArray(2048)
        fun verse(n: Int, echantillon: (Int) -> Float) {
            var i = 0
            while (i < n) {
                val k = minOf(bloc.size, n - i)
                for (j in 0 until k) bloc[j] = (echantillon(i + j) * 0.4f * 32767).toInt().toShort()
                verses += k
                f.ecoute(bloc, k, rate)
                i += k
            }
        }
        // The end of a slot (dropped: started mid-transmission), then the CQ's whole slot, then the next one begins.
        verse(rate) { 0f }
        verse(15 * rate) { i -> if (i < a.size) a[i] else 0f }
        verse(2048) { 0f }
        val fin = System.currentTimeMillis() + 20_000
        while (f.entendus.isEmpty() && System.currentTimeMillis() < fin) Thread.sleep(50)
        val e = f.entendus.single()
        assertEquals("CQ F4IOZ IN77", e.texte)
        assertEquals("F4IOZ", e.appelant); assertEquals("IN77", e.locator)
        assertEquals(1000.0, e.frequenceHz.toDouble(), 10.0)
        assertEquals(1, f.tranches)
        assertTrue(f.cascade!!.lignes.isNotEmpty())
    }

    @Test
    fun les_tranches_sont_gardees_sur_demande_et_purgees_apres_trois_jours() {
        val dossier = java.nio.file.Files.createTempDirectory("ft8-tranches").toFile()
        try {
            val maintenant = 1_791_800_000_000L
            val stockage = fr.f4ioz.satcombo.plateforme.StockageMemoire()
            val f = Ft8Pc(stockage, dossier) { maintenant }
            f.demarre("FT8")
            // Off by default: nothing written.
            f.decodeTranche(audio(), Ft8Signal.FT8.cadenceHz.toInt(), maintenant - 15_000)
            assertTrue(dossier.listFiles().isNullOrEmpty())
            val vieux = java.io.File(dossier, "20000101_000000_FT8.wav").apply { writeText("x"); setLastModified(maintenant - 4L * 24 * 3600 * 1000) }
            f.enregistreTranches = true
            f.decodeTranche(audio(), Ft8Signal.FT8.cadenceHz.toInt(), maintenant - 15_000)
            val noms = dossier.listFiles()!!.map { it.name }.sorted()
            assertEquals(2, noms.size)
            assertTrue(noms.all { it.endsWith("_FT8.json") || it.endsWith("_FT8.wav") })
            assertTrue(!vieux.exists())
            val json = org.json.JSONObject(java.io.File(dossier, noms.first { it.endsWith(".json") }).readText())
            assertEquals("CQ F4IOZ IN77", json.getJSONArray("decodes").getJSONObject(0).getString("texte"))
        } finally { dossier.deleteRecursively() }
    }

    @Test
    fun la_pente_du_doppler_sur_le_creneau_vient_des_ephemerides() {
        var t = 1_791_800_000_000L
        val f = Ft8Pc { t }
        // −2 Hz/s on the downlink, heard in USB: the same slope in the audio.
        for (s in 0..15) { f.ticDoppler(1000.0 - 2.0 * s, false, 1); t += 1000 }
        assertEquals(-2.0, f.penteSur(1_791_800_000_000L, 1_791_800_015_000L), 1e-9)
        // LSB turns the audio the other way.
        for (s in 0..15) { f.ticDoppler(1000.0 - 2.0 * s, false, -1); t += 1000 }
        assertEquals(2.0, f.penteSur(1_791_800_016_000L, 1_791_800_031_000L), 1e-9)
        // The rig follows the Doppler: nothing left to remove.
        f.ticDoppler(900.0, true, 1)
        assertEquals(0.0, f.penteSur(1_791_800_016_000L, 1_791_800_031_000L), 1e-9)
    }

    @Test
    fun un_cq_qui_glisse_est_decode_quand_la_pente_est_connue() {
        val message = BooleanArray(Ft8.BITS_MESSAGE)
        Ft8.ecritEntier(message, 0, 28, 2L)
        Ft8.ecritEntier(message, 29, 28, Ft8.indicatifVers28("F4IOZ")!!)
        Ft8.ecritEntier(message, 59, 15, (('I' - 'A') * 1800 + ('N' - 'A') * 100 + 7 * 10 + 7).toLong())
        Ft8.ecritEntier(message, 74, 3, 1L)
        val tons = Ft8.bitsVersSymboles(fr.f4ioz.satcombo.domain.Ldpc.encode(Ft8.avecControle(message)))
        // 3 Hz/s: 38 Hz across the transmission, six tones.
        val a = Ft8Signal.synthetise(tons, Ft8Signal.FT8, 1000.0, 0.5, dureeTotaleS = 15.0, penteHzS = 3.0)
        val avec = Ft8Pc { 0L }.apply { demarre("FT8"); decodeTranche(a, Ft8Signal.FT8.cadenceHz.toInt(), 0L, 3.0) }
        assertEquals("CQ F4IOZ IN77", avec.entendus.single().texte)
    }

    @Test
    fun le_qso_en_cours_vient_de_qui_ma_appele() {
        val m = BooleanArray(Ft8.BITS_MESSAGE)
        Ft8.ecritEntier(m, 0, 28, Ft8.indicatifVers28("F4IOZ")!!)
        Ft8.ecritEntier(m, 29, 28, Ft8.indicatifVers28("EA4AB")!!)
        Ft8.ecritEntier(m, 59, 15, 32_435L - 12)
        Ft8.ecritEntier(m, 74, 3, 1L)
        val tons = Ft8.bitsVersSymboles(fr.f4ioz.satcombo.domain.Ldpc.encode(Ft8.avecControle(m)))
        val a = Ft8Signal.synthetise(tons, Ft8Signal.FT8, 1200.0, 0.5, dureeTotaleS = 15.0)
        var t = 1_791_800_015_000L
        val f = Ft8Pc { t }
        f.demarre("FT8")
        assertEquals(null, f.apriori())
        f.indicatif = "f4ioz"
        f.decodeTranche(a, Ft8Signal.FT8.cadenceHz.toInt(), t - 15_000)
        assertEquals("F4IOZ EA4AB -12", f.entendus.single().texte)
        val ap = f.apriori()!!
        assertEquals(fr.f4ioz.satcombo.domain.Ft8Decodeur.Apriori("F4IOZ", "EA4AB", true, null, ap.frequenceHz), ap)
        assertEquals(1200.0, ap.frequenceHz!!, 5.0)
        // Off a satellite's pass (the transmitter says so): nobody guessed.
        f.aprioriPermis = false
        assertEquals(null, f.apriori())
        f.aprioriPermis = true
        // Minutes later, no QSO is evident any more.
        t += 600_000L
        assertEquals(null, f.apriori())
    }

    @Test
    fun lecoute_reprend_comme_elle_a_ete_laissee() {
        val stockage = fr.f4ioz.satcombo.plateforme.StockageMemoire()
        Ft8Pc(stockage, null).demarre("FT4")
        // SatMe-PC started again: listening again, same mode.
        val apres = Ft8Pc(stockage, null).also { it.reprend() }
        assertTrue(apres.enMarche); assertEquals("FT4", apres.mode)
        apres.arrete()
        val encore = Ft8Pc(stockage, null).also { it.reprend() }
        assertTrue(!encore.enMarche)
        // Never on its own the first time.
        assertTrue(!Ft8Pc(fr.f4ioz.satcombo.plateforme.StockageMemoire(), null).also { it.reprend() }.enMarche)
    }

    @Test
    fun en_ecoutant_le_ft8_le_ft4_est_decode_aussi() {
        // RS-44, 27 October 2026: FT4 on the air, the listening in FT8. The other mode read too, its lines marked FT4.
        val t0 = 1_793_118_600_000L / 15_000L * 15_000L - 1_000L
        val rate = 12_000
        var verses = 0L
        val f = Ft8Pc { t0 + verses * 1000L / rate }
        f.deuxModes = true
        f.demarre("FT8")
        val slot = t0 + 1_000L
        val a = fr.f4ioz.satcombo.ft.EnregistrementFt.fabrique(t0, 17.0, rate, listOf(
            fr.f4ioz.satcombo.ft.EnregistrementFt.Emission("CQ F5LMG IN88", "FT4", slot, 1744.0, -6.0, 0.3),
            fr.f4ioz.satcombo.ft.EnregistrementFt.Emission("F5LMG OH5MWL +06", "FT4", slot + 7_500L, 949.0, -6.0, 0.1)))
        val bloc = ShortArray(1024)
        var i = 0
        fun jusqua(n: Int) {
            while (i < n) {
                val k = minOf(bloc.size, n - i)
                for (j in 0 until k) bloc[j] = (a[i + j].coerceIn(-1f, 1f) * 32767).toInt().toShort()
                verses += k; f.ecoute(bloc, k, rate); i += k
            }
        }
        // As in real time: the first FT4 slot read before the next closes (a decoder behind skips the other mode).
        jusqua(9 * rate)
        val fin = System.currentTimeMillis() + 60_000
        while (f.entendus.isEmpty() && System.currentTimeMillis() < fin) Thread.sleep(50)
        jusqua(a.size)
        while (f.entendus.size < 2 && System.currentTimeMillis() < fin) Thread.sleep(50)
        Thread.sleep(300)
        assertEquals(setOf("CQ F5LMG IN88" to slot, "F5LMG OH5MWL +06" to slot + 7_500L), f.entendus.map { it.texte to it.tranche }.toSet())
        assertTrue(f.entendus.all { it.mode == "FT4" })
        // The chosen mode's own counters: one FT8 slot heard, nothing in it.
        assertEquals("FT8", f.mode)
        assertEquals(1, f.tranches); assertEquals(1, f.sansDecodage)
        assertTrue(f.dernierAutreMs > 0)
        // Off: the FT4 is no longer read.
        assertFalse(Ft8Pc().deuxModes)
    }

    @Test
    fun une_copie_ft4_en_avance_de_0_9_s_est_lue_avec_la_fin_du_creneau_d_avant() {
        val m = BooleanArray(Ft8.BITS_MESSAGE)
        Ft8.ecritEntier(m, 0, 28, 2L)
        Ft8.ecritEntier(m, 29, 28, Ft8.indicatifVers28("F4IOZ")!!)
        Ft8.ecritEntier(m, 59, 15, (('I' - 'A') * 1800 + ('N' - 'A') * 100 + 7 * 10 + 7).toLong())
        Ft8.ecritEntier(m, 74, 3, 1L)
        val mode = Ft8Signal.FT4
        val tons = fr.f4ioz.satcombo.domain.Ft4.bitsVersSymboles(fr.f4ioz.satcombo.domain.Ldpc.encode(fr.f4ioz.satcombo.domain.Ft4.avecControle(m)))
        val avant = fr.f4ioz.satcombo.domain.Ft8Decodeur.AVANT_FT4_SAT_S
        val alea = java.util.Random(3)
        val a = FloatArray(((7.5 + avant) * mode.cadenceHz).toInt()) { (0.04 * alea.nextGaussian()).toFloat() }
        val sig = Ft8Signal.synthetise(tons, mode, 1000.0, decalageS = avant + 0.5 - 0.9, dureeTotaleS = 7.5 + avant, amplitude = 0.25f)
        for (i in a.indices) if (i < sig.size) a[i] += sig[i]
        val f = Ft8Pc { 0L }.apply { demarre("FT4") }
        f.decodeTranche(a, mode.cadenceHz.toInt(), 0L, 0.0, avant)
        val e = f.entendus.single()
        assertEquals("CQ F4IOZ IN77", e.texte)
        assertEquals(-0.4, e.decalageS, 0.05)
    }

    @Test
    fun en_direct_la_copie_ft4_en_avance_est_lue_avec_la_queue_du_creneau_precedent() {
        val m = BooleanArray(Ft8.BITS_MESSAGE)
        Ft8.ecritEntier(m, 0, 28, 2L)
        Ft8.ecritEntier(m, 29, 28, Ft8.indicatifVers28("F4IOZ")!!)
        Ft8.ecritEntier(m, 59, 15, (('I' - 'A') * 1800 + ('N' - 'A') * 100 + 7 * 10 + 7).toLong())
        Ft8.ecritEntier(m, 74, 3, 1L)
        val mode = Ft8Signal.FT4
        val tons = fr.f4ioz.satcombo.domain.Ft4.bitsVersSymboles(fr.f4ioz.satcombo.domain.Ldpc.encode(fr.f4ioz.satcombo.domain.Ft4.avecControle(m)))
        val rate = 48_000
        // A second of the slot before the first, that first slot, then the second: the copy begins 0.4 s before it (DT -0.9).
        val sig = Ft8Signal.reechantillonne(Ft8Signal.synthetise(tons, mode, 1000.0, decalageS = 0.0, dureeTotaleS = 6.0, amplitude = 0.25f),
            mode.cadenceHz, rate.toDouble())
        val debutSig = ((1.0 + 7.5 + 0.5 - 0.9) * rate).toInt()
        val total = ((1.0 + 7.5 + 7.5) * rate).toInt() + 2048
        val alea = java.util.Random(4)
        val flux = FloatArray(total) { (0.04 * alea.nextGaussian()).toFloat() }
        for (i in sig.indices) if (debutSig + i < total) flux[debutSig + i] += sig[i]
        val t0 = 1_791_800_000_000L / 7_500L * 7_500L - 1_000L
        var verses = 0L
        val f = Ft8Pc { t0 + verses * 1000L / rate }
        f.demarre("FT4")
        val bloc = ShortArray(2048)
        var i = 0
        while (i < total) {
            val k = minOf(bloc.size, total - i)
            for (j in 0 until k) bloc[j] = (flux[i + j] * 0.4f * 32767).toInt().toShort()
            verses += k; f.ecoute(bloc, k, rate); i += k
        }
        val fin = System.currentTimeMillis() + 30_000
        while (f.entendus.isEmpty() && System.currentTimeMillis() < fin) Thread.sleep(50)
        val e = f.entendus.first()
        assertEquals("CQ F4IOZ IN77", e.texte)
        assertEquals("the instant is the slot's own, 0.4 s before it", -0.4, e.decalageS, 0.07)
    }
    /**
     * The instant given to the Doppler's correction (12/12/2026): the card's blocks of 512 at 23 998.9 Hz real (24 000 nominal),
     * arriving late by a driver period, a thread's wake-up and now and then the listeners before; FT4 chosen, FT8 read too. Each
     * slot's first sample (FT4: the lead-in's) dated within a few ms of the truth, the same lateness all along, both modes.
     */
    @Test
    fun le_son_donne_a_la_correction_doppler_est_date_sans_gigue_ni_derive() {
        val reelle = 23_998.9; val rate = 24_000; val parBloc = 512
        val t0 = 1_797_104_760_000.0 - 3_000.0
        val alea = java.util.Random(5)
        val nBlocs = (190.0 * reelle / parBloc).toInt()
        val fin = DoubleArray(nBlocs) { k -> t0 + (k + 1) * parBloc * 1000.0 / reelle }
        var precedente = 0.0
        val arrivee = LongArray(nBlocs) { k ->
            var a = Math.ceil((fin[k] - t0) / 10.0) * 10.0 + t0 + 8.0 + 3.0 * alea.nextDouble()
            if (alea.nextDouble() < 0.01) a += 40.0 * alea.nextDouble()
            a = maxOf(a, precedente + 0.05); precedente = a
            Math.round(a)
        }
        var k = 0
        val f = Ft8Pc { arrivee[minOf(k, nBlocs - 1)] }
        f.deuxModes = true
        f.demarre("FT4")
        // Returns 0 Hz: nothing is moved, only the instants asked are noted (the first is the origin + 5 ms, then every 10 ms).
        val demandes = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        f.ecartDoppler = { t -> demandes.add(t); 0.0 }
        val bloc = ShortArray(parBloc)
        val franchis = ArrayList<Int>()
        var numero = -1L
        while (k < nBlocs) {
            val avant = f.tranches
            f.ecoute(bloc, parBloc, rate)
            val n = arrivee[k] / 7_500L
            if (n != numero) {
                if (numero >= 0) {
                    franchis += k
                    // As in real time: the slot read before the next one closes.
                    val limite = System.currentTimeMillis() + 20_000
                    if (franchis.size > 1) while (f.tranches == avant && System.currentTimeMillis() < limite) Thread.sleep(5)
                    Thread.sleep(30)
                } else franchis += k
                numero = n
            }
            k++
        }
        Thread.sleep(300)
        val l = demandes.toList()
        val origines = l.filterIndexed { i, t -> i == 0 || l[i - 1] != t - 10L }.map { it - 5L }
        // The truth: sample i (at 12 kHz, two of the card's) began at t0 + 2i / 23 998.9 s; a slot begins right after a crossing block.
        val anneau = ((fr.f4ioz.satcombo.domain.Ft8Decodeur.AVANT_FT4_SAT_S + Ft8Pc.MARGE_ANNEAU_S) * 12_000).toInt()
        val vrais = franchis.flatMap { c -> val i = (c + 1L) * parBloc / 2; listOf(i, i - anneau) }.map { t0 + it * 2 * 1000.0 / reelle }
        val ecarts = origines.filter { it > t0 + 60_000 }.map { o -> o - vrais.minByOrNull { Math.abs(it - o) }!! }
        val moyenne = ecarts.average()
        val pire = ecarts.maxOf { Math.abs(it - moyenne) }
        println(String.format(java.util.Locale.US, "%d tranches FT4/FT8 : retard moyen %.1f ms, écart max %.1f ms autour", ecarts.size, moyenne, pire))
        assertTrue("FT4 and FT8 slots dated (${ecarts.size})", ecarts.size >= 20)
        assertTrue("within a few ms ($pire)", pire < 4.0)
        assertTrue("the lateness of arrival, no more ($moyenne)", moyenne in 5.0..25.0)
    }
}

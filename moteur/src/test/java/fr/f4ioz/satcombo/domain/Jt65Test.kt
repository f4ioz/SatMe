package fr.f4ioz.satcombo.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class Jt65Test {
    /** The three worked examples of the specification (Fig. 2): the message, the packed symbols, the 63 channel symbols. */
    private val EXEMPLES = listOf(
        Triple("G3LTF DL9KR JO40", intArrayOf(61, 37, 30, 28, 9, 27, 61, 58, 26, 3, 49, 16),
            intArrayOf(14, 16, 9, 18, 4, 60, 41, 18, 22, 63, 43, 5, 30, 13, 15, 9, 25, 35, 50, 21, 0, 36, 17, 42, 33, 35, 39, 22, 25, 39, 46, 3, 47, 39, 55, 23, 61, 25, 58, 47, 16, 38,
                39, 17, 2, 36, 4, 56, 5, 16, 15, 55, 18, 41, 7, 26, 51, 17, 18, 49, 10, 13, 24)),
        Triple("G3LTE DL9KR JO40", intArrayOf(61, 37, 30, 28, 5, 27, 61, 58, 26, 3, 49, 16),
            intArrayOf(20, 34, 19, 5, 36, 6, 30, 15, 22, 20, 3, 62, 57, 59, 19, 56, 17, 35, 2, 9, 41, 10, 23, 24, 41, 35, 39, 60, 48, 33, 34, 49, 54, 53, 55, 23, 24, 59, 7, 9, 39, 51,
                23, 17, 2, 12, 49, 6, 46, 7, 61, 49, 18, 41, 50, 16, 40, 8, 45, 55, 45, 7, 24)),
        Triple("G3LTF DL9KR JO41", intArrayOf(61, 37, 30, 28, 9, 27, 61, 58, 26, 3, 49, 17),
            intArrayOf(47, 27, 46, 50, 58, 26, 38, 24, 22, 3, 14, 54, 10, 58, 36, 23, 63, 35, 41, 56, 53, 62, 11, 49, 14, 35, 39, 60, 40, 44, 15, 45, 7, 44, 55, 23, 12, 49, 39, 11, 18, 36,
                26, 17, 2, 8, 60, 44, 37, 5, 48, 44, 18, 41, 32, 63, 4, 49, 55, 57, 37, 13, 25)))

    @Test fun les_trois_exemples_de_la_specification_sont_reproduits() {
        for ((msg, emballe, canal) in EXEMPLES) {
            assertArrayEquals(msg, emballe, Jt65.pack(msg))
            assertArrayEquals(msg, canal, Jt65.symboles(msg))
            assertEquals(msg, Jt65.unpack(emballe))
        }
    }

    @Test fun le_vecteur_de_synchro_a_126_elements_dont_63_zeros() {
        assertEquals(126, Jt65.SYNC.size); assertEquals(63, Jt65.SYNC.count { it == 0 })
    }

    @Test fun les_messages_courants_font_l_aller_retour() {
        for (m in listOf("CQ K1JT FN20", "K1JT G3LTF JO01", "G3LTF K1JT -12", "K1JT G3LTF R-07", "G3LTF K1JT RRR", "K1JT G3LTF 73", "G3LTF K1JT RO", "CQ 113 K1JT FN20", "QRZ F4IOZ JN18", "F4IOZ K1JT"))
            assertEquals(m, Jt65.unpack(Jt65.pack(m)!!))
        assertNull(Jt65.pack("CECI N EST PAS UN MESSAGE STANDARD"))
    }

    @Test fun le_decodeur_reed_solomon_corrige_erreurs_et_effacements() {
        val r = Random(1)
        val d = IntArray(12) { r.nextInt(64) }
        val mot = Jt65.rsEncode(d)
        // 25 errors (the limit), no erasure.
        var b = mot.copyOf(); val pos = (0 until 63).shuffled(r)
        for (i in 0 until 25) b[pos[i]] = b[pos[i]] xor (1 + r.nextInt(63))
        assertArrayEquals(mot, Jt65.rsDecode(b))
        // 20 errors and 11 erasures.
        b = mot.copyOf(); for (i in 0 until 20) b[pos[i]] = b[pos[i]] xor (1 + r.nextInt(63))
        val eff = pos.subList(20, 31).toSet(); for (e in eff) b[e] = r.nextInt(64)
        assertArrayEquals(mot, Jt65.rsDecode(b, eff))
        // 51 erasures: still the codeword (the 12 left are the data).
        b = mot.copyOf(); val e51 = pos.subList(0, 51).toSet(); for (e in e51) b[e] = 0
        assertArrayEquals(mot, Jt65.rsDecode(b, e51))
        // Too many errors: nothing (or something else, never the message).
        b = mot.copyOf(); for (i in 0 until 40) b[pos[i]] = b[pos[i]] xor (1 + r.nextInt(63))
        val x = Jt65.rsDecode(b)
        assertTrue(x == null || !x.contentEquals(mot))
    }

    private fun minute(message: String, snrDb: Double, dfHz: Double, dt: Double, graine: Long, m: Int = 1): FloatArray {
        val rate = 12_000
        val sig = Jt65.onde(message, Jt65.SYNC_HZ + dfHz, m, rate, 1.0)!!
        val x = FloatArray(60 * rate)
        val deb = ((Jt65.DEBUT_S + dt) * rate).toInt()
        // Noise in 2500 Hz: variance = rate/2 / 2500 times the per-Hz level; the signal's power is 1/2 of its peak squared.
        val puissanceSignal = 0.5
        val sigma = Math.sqrt(puissanceSignal / Math.pow(10.0, snrDb / 10.0) * (rate / 2.0) / 2500.0)
        val rnd = Random(graine)
        for (i in x.indices) x[i] = (rnd.nextGaussian() * sigma).toFloat()
        for (i in sig.indices) x[deb + i] += sig[i]
        return x
    }

    @Test fun un_signal_clair_est_decode_avec_son_decalage() {
        val r = Jt65.decode(minute("CQ K1JT FN20", -10.0, 37.0, 0.3, 5))
        assertTrue(r.toString(), r.isNotEmpty())
        assertEquals("CQ K1JT FN20", r[0].texte)
        assertEquals(37.0, r[0].dfHz, 1.5); assertEquals(0.3, r[0].dtS, 0.06)
        assertEquals("S/N annoncé " + r[0].snrDb, -10.0, r[0].snrDb, 3.5)
    }

    @Test fun un_signal_faible_est_decode_vers_moins_20_db() {
        var bons = 0
        for (g in 1L..4L) { val r = Jt65.decode(minute("K1JT G3LTF JO01", -20.0, -60.0, -0.2, g)); if (r.any { it.texte == "K1JT G3LTF JO01" }) bons++ }
        assertTrue("décodés : $bons sur 4", bons >= 3)
    }

    @Test fun le_bruit_seul_ne_donne_rien() {
        val rnd = Random(9)
        val x = FloatArray(60 * 12_000) { (rnd.nextGaussian() * 0.3).toFloat() }
        assertTrue(Jt65.decode(x).isEmpty())
    }

    @Test fun deux_signaux_a_des_frequences_differentes_sont_lus() {
        val a = minute("CQ K1JT FN20", -8.0, -120.0, 0.1, 21); val b = minute("CQ G3LTF JO01", -8.0, 150.0, 0.25, 22)
        val x = FloatArray(a.size) { a[it] + b[it] }
        val t = Jt65.decode(x).map { it.texte }.toSet()
        assertTrue(t.toString(), "CQ K1JT FN20" in t && "CQ G3LTF JO01" in t)
    }

    @Test fun un_message_ooo_se_decode_avec_son_suffixe() {
        val rate = 12_000
        val sig = Jt65.onde("K1JT G3LTF JO01", Jt65.SYNC_HZ + 10, 1, rate, 1.0, ooo = true)!!
        val x = FloatArray(60 * rate); val rnd = Random(3)
        for (i in x.indices) x[i] = (rnd.nextGaussian() * 0.5).toFloat()
        val deb = (Jt65.DEBUT_S * rate).toInt(); for (i in sig.indices) x[deb + i] += sig[i]
        val r = Jt65.decode(x)
        assertTrue(r.toString(), r.any { it.texte == "K1JT G3LTF JO01 OOO" })
    }

    @Test fun les_messages_courts_ont_deux_tons_et_46_8_secondes() {
        val rate = 12_000
        for ((nom, n) in Jt65.COURTS) {
            val w = Jt65.ondeCourte(nom, Jt65.SYNC_HZ, 1, rate, 1.0)!!
            assertEquals(46.8, w.size / rate.toDouble(), 0.1)
            // The first interval at the base tone, the second 26.917·n Hz above.
            fun e(a: Int, hz: Double): Double { var re = 0.0; var im = 0.0; for (i in a until a + 8000) { val ph = 2 * Math.PI * hz * i / rate; re += w[i] * Math.cos(ph); im += w[i] * Math.sin(ph) }; return re * re + im * im }
            val t2 = (Jt65.DUREE_COURT_S * rate).toInt() + 4000
            assertTrue(nom, e(1000, Jt65.SYNC_HZ) > 20 * e(1000, Jt65.SYNC_HZ + 26.917 * n))
            assertTrue(nom, e(t2, Jt65.SYNC_HZ + 26.917 * n) > 20 * e(t2, Jt65.SYNC_HZ))
        }
        assertNull(Jt65.ondeCourte("XYZ"))
    }

    @Test fun la_recherche_profonde_lit_un_signal_sous_le_decodeur_et_ne_trouve_rien_dans_le_bruit() {
        val msg = "K1JT G3LTF JO01"
        var profond = 0; var seul = 0
        for (g in 1L..6L) {
            val x = minute(msg, -27.0, 20.0, 0.1, 300 + g)
            if (Jt65.decode(x).any { it.texte == msg }) seul++
            val r = Jt65.decodeDetaille(x, candidats = listOf(msg, "CQ K1JT FN20", "G3LTF K1JT JO01", "K1JT G3LTF RRR"))
            if (r.decodes.any { it.texte == msg }) profond++
        }
        assertTrue("profond $profond, seul $seul", profond >= seul && profond >= 3)
        val rnd = Random(77); val bruit = FloatArray(60 * 12_000) { (rnd.nextGaussian() * 0.3).toFloat() }
        assertTrue(Jt65.decodeDetaille(bruit, candidats = listOf(msg, "CQ K1JT FN20", "G3LTF K1JT JO01")).decodes.isEmpty())
    }

    @Test fun des_minutes_additionnees_lisent_ce_qu_une_seule_ne_lit_pas() {
        val msg = "CQ K1JT FN20"
        var somme: Array<DoubleArray>? = null; var n = 0; var seuls = 0
        for (g in 1L..5L) {
            val r = Jt65.decodeDetaille(minute(msg, -25.0, 15.0, 0.2, 500 + g))
            if (r.decodes.any { it.texte == msg }) seuls++
            // The candidate that is the signal's (its offset and delay), found again from one minute to the next.
            val e = r.echecs.filter { Math.abs(it.dfHz - 15.0) < 3.0 && Math.abs(it.dtS - 0.2) < 0.2 }.minByOrNull { Math.abs(it.dfHz - 15.0) } ?: continue
            if (somme == null) somme = Array(63) { e.en[it].copyOf() } else for (s in 0 until 63) for (t in 0 until 64) somme!![s][t] += e.en[s][t]
            n++
        }
        val lu = somme?.let { Jt65.lisEnergies(it, 1) }
        assertTrue("seuls $seuls, additionnés $n minutes : $lu", n >= 2 && lu?.first == msg)
    }
}

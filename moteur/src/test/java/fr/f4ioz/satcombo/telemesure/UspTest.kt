package fr.f4ioz.satcombo.telemesure

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class UspTest {
    private fun ax25(n: Int, graine: Long): ByteArray { val r = Random(graine); return ByteArray(n) { r.nextInt(256).toByte() } }
    private fun bloc(taille: Int, ax: ByteArray): ByteArray {
        val b = ByteArray(taille)
        b[0] = 0x08; b[1] = 0xFF.toByte(); b[2] = (ax.size and 0xFF).toByte(); b[3] = (ax.size shr 8).toByte()
        System.arraycopy(ax, 0, b, 4, ax.size)
        return b
    }

    @Test fun un_bloc_codé_se_relit_a_l_identique() {
        for (taille in listOf(48, 223)) for (inv in listOf(true, false)) {
            val ax = ax25(minOf(taille - 4, 40), 1)
            val b = bloc(taille, ax)
            val t = Usp.lisBloc(Usp.codeBloc(b, inv), 0, taille, inv)
            assertNotNull("taille $taille inversion $inv", t)
            assertArrayEquals(b, t!!.bloc); assertEquals(0, t.corriges)
            assertArrayEquals(ax, t.ax25())
        }
    }

    @Test fun des_erreurs_de_bits_sont_corrigees_par_viterbi_et_reed_solomon() {
        val b = bloc(48, ax25(30, 2))
        val bits = Usp.codeBloc(b, true)
        val r = Random(7)
        // About 3 % of the coded bits wrong.
        for (i in bits.indices) if (r.nextInt(100) < 3) bits[i] = bits[i] xor 1
        val t = Usp.lisBloc(bits, 0, 48, true)
        assertNotNull(t); assertArrayEquals(b, t!!.bloc)
    }

    @Test fun avec_la_mauvaise_taille_ou_la_mauvaise_inversion_rien_ne_sort() {
        val b = bloc(48, ax25(30, 3))
        assertNull(Usp.lisBloc(Usp.codeBloc(b, true), 0, 48, false))
        val b2 = bloc(223, ax25(60, 4))
        assertNull(Usp.lisBloc(Usp.codeBloc(b2, true), 0, 48, true))
    }

    @Test fun le_deframeur_trouve_la_trame_dans_un_flux_de_bruit_dans_les_deux_polarites() {
        for (polaire in listOf(false, true)) {
            val ax = ax25(36, 5); val b = bloc(48, ax)
            val r = Random(11)
            val flux = ArrayList<Int>()
            repeat(500) { flux += r.nextInt(2) }
            for (x in intArrayOf(1, 0, 1, 0, 1, 0, 1, 0) + IntArray(24) { (it % 2) }) flux += x   // a preamble
            flux += Usp.trameBits(b, true).toList()
            repeat(300) { flux += r.nextInt(2) }
            val lus = ArrayList<Usp.Trame>()
            val d = Usp.Deframeur { lus += it }
            for (x in flux) d.bit(if (polaire) x xor 1 else x)
            assertEquals("polarité $polaire", 1, lus.size)
            assertArrayEquals(b, lus[0].bloc); assertArrayEquals(ax, lus[0].ax25())
        }
    }

    @Test fun le_mot_de_synchro_tolere_treize_erreurs_et_pas_vingt() {
        val b = bloc(48, ax25(20, 6))
        val trame = Usp.trameBits(b, true)
        fun essai(erreurs: Int): Int {
            val c = trame.copyOf(); val r = Random(erreurs.toLong())
            val pos = (0 until 64).shuffled(r).take(erreurs); for (p in pos) c[p] = c[p] xor 1
            val lus = ArrayList<Usp.Trame>(); val d = Usp.Deframeur { lus += it }
            for (x in c) d.bit(x); for (i in 0 until 200) d.bit(i % 2)
            return lus.size
        }
        assertEquals(1, essai(10)); assertEquals(0, essai(22))
    }

    @Test fun une_longueur_incoherente_ne_donne_pas_de_paquet_ax25() {
        val b = bloc(48, ax25(30, 8)); b[2] = 0xFF.toByte(); b[3] = 0x7F
        val t = Usp.lisBloc(Usp.codeBloc(b, true), 0, 48, true)!!
        assertNull(t.ax25())
    }

    @Test fun de_bout_en_bout_par_le_recepteur_de_paquets_a_2400_bauds() {
        for (inverse in listOf(false, true)) {
            // An AX.25 frame without its FCS (USP sends none), in a 223-byte block.
            val complete = SignalPaquets.trameTelemesure(7); val ax = complete.copyOf(complete.size - 2)
            val b = bloc(223, ax)
            val preambule = IntArray(64) { 1 - (it % 2) }            // 0x55… as the line carries it
            val bits = preambule + Usp.trameBits(b, true) + IntArray(200) { it % 2 }
            val son = SignalPaquets.bandeBase(bits, 48_000, 2_400, 14.0, graine = 5, inverse = inverse, silenceS = 0.5)
            val r = RecepteurPaquets(null)
            r.contexte = { RecepteurPaquets.Contexte(essai = true) }
            r.debit = 2400
            var k = 0
            while (k < son.size) { val m = minOf(2048, son.size - k); r.traiteSon(son.copyOfRange(k, k + m), m, 48_000); k += m }
            assertEquals("inversé $inverse : " + r.etat, 1, r.etat.uspTrames)
            val t = r.trames.first { it.format == RecepteurPaquets.FORMAT_USP }
            assertArrayEquals(ax, t.octets)
        }
    }
}

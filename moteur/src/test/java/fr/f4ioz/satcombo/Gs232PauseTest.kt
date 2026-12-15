/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.cat.SerialLink
import fr.f4ioz.satcombo.data.SettingsStore
import fr.f4ioz.satcombo.rotor.Gs232Rotor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Pause entre commandes »: the quiet time left to a slow GS-232 interface; 0 behaves as before, the stop never waits. */
class Gs232PauseTest {

    /** A box that answers `C2`, and notes when each frame was written. */
    private class Lien : SerialLink {
        val ecrits = ArrayList<Pair<String, Long>>()
        private val sortie = ArrayDeque<Byte>()
        override fun write(bytes: ByteArray, timeoutMs: Int): Boolean {
            val s = String(bytes, Charsets.US_ASCII).trim()
            ecrits += s to System.nanoTime() / 1_000_000
            if (s.startsWith("C")) "AZ=155EL=016\r".forEach { sortie.addLast(it.code.toByte()) }
            return true
        }
        override fun read(buf: ByteArray, timeoutMs: Int): Int {
            var n = 0
            while (n < buf.size && sortie.isNotEmpty()) buf[n++] = sortie.removeFirst()
            return n
        }
        override fun close() {}
    }

    private fun rotor(pause: Long): Pair<Gs232Rotor, Lien> {
        val l = Lien()
        val r = Gs232Rotor(null).apply { pacingMs = 0L; attach(l); pauseCommandesMs = pause }
        return r to l
    }

    @Test fun sans_pause_les_commandes_partent_tout_de_suite_comme_avant() = runBlocking {
        val (r, l) = rotor(0)
        assertTrue(r.moveTo(180.0, 45.0)); assertTrue(r.moveTo(181.0, 45.0)); r.readPosition(); assertTrue(r.moveTo(182.0, 45.0))
        val t = l.ecrits.map { it.second }
        assertEquals(4, t.size)
        assertTrue("no wait: " + (t.last() - t.first()), t.last() - t.first() < 100)
    }

    @Test fun avec_une_pause_un_deplacement_attend_la_fin_de_la_derniere_trame_ou_de_sa_reponse() = runBlocking {
        val (r, l) = rotor(200)
        assertTrue(r.moveTo(180.0, 45.0))
        assertTrue(r.moveTo(181.0, 45.0))
        val ecart = l.ecrits[1].second - l.ecrits[0].second
        assertTrue("the second move waited the pause: $ecart ms", ecart >= 190)
        // After a position query and its answer, the next move waits too.
        val pos = r.readPosition()
        assertTrue(pos != null)
        val avant = System.nanoTime() / 1_000_000
        assertTrue(r.moveTo(182.0, 45.0))
        val dernier = l.ecrits.last().second
        assertTrue("move after the report waited: ${dernier - avant} ms", dernier - avant >= 150)
    }

    @Test fun l_arret_n_attend_jamais() = runBlocking {
        val (r, l) = rotor(800)
        assertTrue(r.moveTo(180.0, 45.0))
        val avant = System.nanoTime() / 1_000_000
        assertTrue(r.stop())
        assertTrue("STOP went at once", l.ecrits.last().second - avant < 100)
        assertEquals("S", l.ecrits.last().first)
    }

    @Test fun le_reglage_est_borne_et_vaut_zero_par_defaut() {
        val s = SettingsStore(fr.f4ioz.satcombo.plateforme.StockageMemoire())
        assertEquals(0, s.rotorPauseMs)
        s.rotorPauseMs = 5000; assertEquals(1000, s.rotorPauseMs)
        s.rotorPauseMs = -4; assertEquals(0, s.rotorPauseMs)
        s.rotorPauseMs = 250; assertEquals(250, s.rotorPauseMs)
    }
}

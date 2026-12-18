/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.rotor.RotctldRotor
import fr.f4ioz.satcombo.rotor.RotctldSonde
import fr.f4ioz.satcombo.rotor.SondeRotctld
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.Collections
import java.util.Locale

/**
 * The `rotctld` client's edges, against local fake servers only (a system-chosen
 * port on 127.0.0.1): never the real rotator.
 */
class RotctldRobustesseTest {

    /** What the fake does with a connection. Accepts any number of clients, one after the other. */
    private class Faux(
        private val reponse: (String) -> List<String>?,   // null: say nothing
        private val raccrocheApres: Int = Int.MAX_VALUE,  // hangs up after n lines received
        private val accepteurSeulement: Boolean = false   // accepts and never answers
    ) {
        private val server = ServerSocket(0)
        val port: Int get() = server.localPort
        val recu: MutableList<String> = Collections.synchronizedList(ArrayList())
        @Volatile var connexions = 0

        init {
            Thread {
                runCatching {
                    while (true) {
                        val s = server.accept()
                        connexions++
                        Thread { servir(s) }.also { it.isDaemon = true }.start()
                    }
                }
            }.also { it.isDaemon = true }.start()
        }

        private fun servir(s: java.net.Socket) {
            runCatching {
                val r = s.getInputStream().bufferedReader(Charsets.US_ASCII)
                val w = s.getOutputStream().writer(Charsets.US_ASCII)
                var n = 0
                while (true) {
                    val l = r.readLine() ?: break
                    recu += l
                    if (++n >= raccrocheApres) { s.close(); return }
                    if (accepteurSeulement) continue
                    reponse(l.trim())?.forEach { w.write(it + "\n") }
                    w.flush()
                }
            }
        }

        fun ferme() { runCatching { server.close() } }
    }

    private fun simple(az: Double, el: Double): (String) -> List<String>? = { t ->
        when {
            t == "p" -> listOf(String.format(Locale.US, "%.6f", az), String.format(Locale.US, "%.6f", el))
            t == "S" -> listOf("RPRT 0")
            t.startsWith("P ") -> listOf("RPRT 0")
            else -> listOf("RPRT -1")
        }
    }

    // ---- stop on close ----------------------------------------------------

    @Test
    fun la_fermeture_envoie_un_arret_avant_de_couper() = runBlocking {
        val f = Faux(simple(100.0, 20.0))
        val r = RotctldRotor()
        assertTrue(r.open("127.0.0.1", f.port))
        assertTrue(r.stopAndClose())
        assertFalse(r.isOpen)
        assertEquals(listOf("S"), f.recu.toList())
        f.ferme()
    }

    @Test
    fun la_fermeture_ne_reste_pas_pendue_a_un_serveur_muet() = runBlocking {
        val f = Faux(simple(0.0, 0.0), accepteurSeulement = true)
        val r = RotctldRotor()
        assertTrue(r.open("127.0.0.1", f.port))
        val t0 = System.currentTimeMillis()
        assertFalse(r.stopAndClose())
        assertTrue("trop long : ${System.currentTimeMillis() - t0} ms", System.currentTimeMillis() - t0 < 1500)
        assertFalse(r.isOpen)
        f.ferme()
    }

    @Test
    fun fermer_une_prise_deja_fermee_ne_plante_pas() = runBlocking {
        val r = RotctldRotor()
        assertFalse(r.stopAndClose())
        r.close(); r.close()
    }

    // ---- read-only link test ---------------------------------------------

    @Test
    fun le_test_de_liaison_lit_sans_jamais_bouger_le_rotor() = runBlocking {
        val f = Faux(simple(123.0, 45.0))
        val s = RotctldSonde.lit("127.0.0.1", f.port)
        assertTrue(s.ok)
        assertEquals(123.0, s.pos!!.azDeg, 1e-6)
        assertEquals(45.0, s.pos!!.elDeg, 1e-6)
        // Only a position query went out: no P, no S.
        assertEquals(listOf("p"), f.recu.toList())
        f.ferme()
    }

    @Test
    fun le_test_de_liaison_comprend_le_mode_etendu() = runBlocking {
        val f = Faux({ t -> if (t == "p") listOf("get_pos:", "Azimuth: 10.500000", "Elevation: 3.000000", "RPRT 0") else listOf("RPRT -1") })
        val s = RotctldSonde.lit("127.0.0.1", f.port)
        assertTrue(s.ok); assertEquals(10.5, s.pos!!.azDeg, 1e-6)
        f.ferme()
    }

    @Test
    fun le_test_de_liaison_dit_pourquoi_il_echoue() = runBlocking {
        // Nobody listens.
        val port = ServerSocket(0).use { it.localPort }
        assertEquals(SondeRotctld.Cause.INJOIGNABLE, RotctldSonde.lit("127.0.0.1", port, connectMs = 300).cause)
        // The server hangs up at once (a second client refused).
        val coupe = Faux(simple(0.0, 0.0), raccrocheApres = 1)
        assertEquals(SondeRotctld.Cause.FIN_DE_FLUX, RotctldSonde.lit("127.0.0.1", coupe.port).cause)
        coupe.ferme()
        // Silent.
        val muet = Faux(simple(0.0, 0.0), accepteurSeulement = true)
        assertEquals(SondeRotctld.Cause.MUET, RotctldSonde.lit("127.0.0.1", muet.port, readMs = 300).cause)
        muet.ferme()
        // The controller refuses.
        val refuse = Faux({ listOf("RPRT -6") })
        val s = RotctldSonde.lit("127.0.0.1", refuse.port)
        assertEquals(SondeRotctld.Cause.REFUS, s.cause); assertEquals(-6, s.rprt)
        refuse.ferme()
    }

    @Test
    fun deux_tests_de_suite_ne_se_servent_pas_d_un_cache() = runBlocking {
        val az = java.util.concurrent.atomic.AtomicReference(10.0)
        val f = Faux({ t -> if (t == "p") listOf(String.format(Locale.US, "%.1f", az.get()), "0.0") else listOf("RPRT 0") })
        assertEquals(10.0, RotctldSonde.lit("127.0.0.1", f.port).pos!!.azDeg, 1e-6)
        az.set(99.0)
        assertEquals(99.0, RotctldSonde.lit("127.0.0.1", f.port).pos!!.azDeg, 1e-6)
        assertEquals(2, f.connexions)
        assertEquals(listOf("p", "p"), f.recu.toList())
        f.ferme()
    }

    // ---- end of stream ----------------------------------------------------

    @Test
    fun une_fin_de_flux_ferme_la_liaison_au_lieu_de_la_laisser_ouverte() = runBlocking {
        val f = Faux(simple(5.0, 5.0), raccrocheApres = 1)
        val r = RotctldRotor()
        assertTrue(r.open("127.0.0.1", f.port))
        assertNull(r.readPosition())
        assertFalse("la prise morte doit se dire fermée", r.isOpen)
        // And everything after fails at once, quietly.
        assertFalse(r.moveTo(10.0, 10.0))
        assertNull(r.readPosition())
        assertFalse(r.stop())
        f.ferme()
    }

    @Test
    fun un_delai_garde_la_liaison_ouverte() = runBlocking {
        val muet = java.util.concurrent.atomic.AtomicBoolean(true)
        val f = Faux({ t -> if (muet.get()) null else simple(7.0, 8.0)(t) })
        val r = RotctldRotor()
        assertTrue(r.open("127.0.0.1", f.port, readTimeoutMs = 200))
        assertNull(r.readPosition())
        assertTrue("un silence n'est pas une coupure", r.isOpen)
        muet.set(false)
        // The late replies of the silent period are drained, never read as the next answer.
        Thread.sleep(100)
        val p = r.readPosition()
        assertNotNull(p); assertEquals(7.0, p!!.azDeg, 1e-6)
        r.close(); f.ferme()
    }

    @Test
    fun un_deplacement_sans_reponse_n_est_pas_pris_pour_accepte() = runBlocking {
        val f = Faux(simple(0.0, 0.0), accepteurSeulement = true)
        val r = RotctldRotor()
        assertTrue(r.open("127.0.0.1", f.port, readTimeoutMs = 200))
        assertFalse(r.moveTo(10.0, 10.0))
        r.close(); f.ferme()
    }
}

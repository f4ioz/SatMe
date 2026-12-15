/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.cat.SerialLink
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * How long a CW message waits between the operator's click and the rig's `17` frame, on the PC station's own CAT loop
 * against a simulated IC-9700 answering as the real one does over USB (pacing 40 ms, about 15 ms per answer), nothing
 * followed (the operator's case of 13/12: rig already in CW, one character).
 */
class CwRapidePcTest {
    /** The simulated rig behind a line that answers late, as a real USB link does; every frame written is dated. */
    private class LigneLente(val sim: Ic9700Sim, val latenceMs: Long) : SerialLink {
        val ecrits = java.util.concurrent.CopyOnWriteArrayList<Pair<Long, ByteArray>>()
        @Volatile private var pretNs = 0L
        override fun write(bytes: ByteArray, timeoutMs: Int): Boolean = synchronized(this) {
            ecrits += System.nanoTime() to bytes
            pretNs = System.nanoTime() + latenceMs * 1_000_000L
            sim.write(bytes, timeoutMs)
        }
        override fun read(buf: ByteArray, timeoutMs: Int): Int {
            val attente = (pretNs - System.nanoTime()) / 1_000_000L
            if (attente > 0) { Thread.sleep(minOf(attente, timeoutMs.toLong())); if (pretNs > System.nanoTime()) return 0 }
            val n = synchronized(this) { sim.read(buf, timeoutMs) }
            if (n == 0) Thread.sleep(minOf(2L, timeoutMs.toLong()))
            return n
        }
        override fun close() {}
    }

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-cwrapide-" + System.nanoTime()).apply {
        File(this, "emetteurs").mkdirs()
        File(this, "amsat-tle.txt").writeText("")
    }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var fini = false
    @After fun fin() { fini = true; portee.cancel(); dossier.deleteRecursively() }

    private fun attends(ms: Long = 10_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long" }; Thread.sleep(20) }
    }

    private class Mesure(val delaisMs: List<Long>, val trames: List<Int>)

    /** [n] one-letter messages, the CW panel shown; for each, the time from the request to the `17` frame and the frames before it. */
    private fun mesure(breakIn: Int, laisse: Boolean, n: Int = 8): Mesure {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte && st.posteSimule != null }
        val sim = st.posteSimule!!
        val ligne = LigneLente(sim, 15)
        st.civCat.pacingMs = 40L
        st.civCat.attach(ligne)
        val poste = CwEmissionPc.PosteStation(st)
        assertNull(runBlocking { poste.monteeCw(true) })
        sim.breakIn = breakIn
        // The rig's keyer as ClePoste drives it (the guard « poste simulé » aside: this rig is the simulator).
        val cle = object : CwEmissionPc.Cle {
            override val nom = "IC-9700 simulé, ligne lente"; override val simulee = false
            override fun refus(): String? = null
            override suspend fun envoie(texte: String, wpm: Int) = st.texteCwEntreDeuxTours(texte, wpm)
            override suspend fun arrete() = st.cwPosteArrete()
        }
        val a = ArmementSession({ "F4IOZ" }, manuel = false)
        val c = CwEmissionPc(StockageMemoire(), a, { cle }, { "JN18FS" }, { 145_950_000L }, System::currentTimeMillis, poste)
        c.simulation = false
        c.breakInLaisse = laisse
        // The panel's poll and the emission's own ticks, as on the station.
        Thread({ while (!fini) { runCatching { c.vuPanneau(); c.tic() }; Thread.sleep(100) } }, "essai-tic").apply { isDaemon = true }.start()
        Thread.sleep(3_500)
        val delais = ArrayList<Long>(); val trames = ArrayList<Int>()
        val hasard = java.util.Random(7)
        repeat(n) {
            val avant = ligne.ecrits.size
            val t0 = System.nanoTime()
            assertNull(c.envoie(null, "A", true, true))
            val l = ligne.ecrits.toList()
            val i = (avant until l.size).first { (l[it].second.getOrElse(4) { 0 }.toInt() and 0xFF) == 0x17 }
            delais += (l[i].first - t0) / 1_000_000L
            trames += i - avant
            attends { c.etat() != CwEmissionPc.Etat.EN_EMISSION }
            Thread.sleep(400L + hasard.nextInt(900))
        }
        val dixSept = ligne.ecrits.count { (it.second.getOrElse(4) { 0 }.toInt() and 0xFF) == 0x17 }
        println("CW rapide (break-in $breakIn) : " + texte(Mesure(delais, trames)))
        println("CW rapide, trames 17 écrites : $dixSept, messages pris par le poste : " + sim.messagesCw + ", émis : " + sim.messagesCwEmis.size)
        assertEquals("one 17 frame per message: " + sim.messagesCw, n, dixSept)
        return Mesure(delais, trames)
    }

    private fun texte(m: Mesure) = "délais " + m.delaisMs + " ms (moyenne " + m.delaisMs.average().toLong() + ", max " + m.delaisMs.max() + "), trames avant le 17 : " + m.trames

    @Test fun le_message_part_vite_quand_le_break_in_est_deja_mis() {
        val m = mesure(breakIn = 1, laisse = false)
        System.out.flush(); println("CW rapide, break-in déjà en semi : " + texte(m))
        // Most go at once; the worst waits for one step of the loop under way (a few frames), never for a whole round.
        assertTrue(texte(m), m.delaisMs.sorted()[m.delaisMs.size / 2] < 100)
        assertTrue(texte(m), m.delaisMs.max() < 400)
        assertTrue(texte(m), m.trames.max() <= 4)
    }

    @Test fun le_break_in_coupe_n_est_mis_qu_une_fois_tant_que_le_panneau_est_ouvert() {
        val m = mesure(breakIn = 0, laisse = false)
        println("CW rapide, break-in coupé au départ : " + texte(m))
        // The first message writes the break-in (and reads it back); the next ones find it on.
        val suite = m.delaisMs.drop(1)
        assertTrue(texte(m), suite.sorted()[suite.size / 2] < 100)
        assertTrue(texte(m), suite.max() < 400)
    }
}

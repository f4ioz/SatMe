/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.domain.MemoireLiaison
import fr.f4ioz.satcombo.plateforme.Ouverture
import fr.f4ioz.satcombo.plateforme.Lignes
import fr.f4ioz.satcombo.plateforme.PortSerie
import fr.f4ioz.satcombo.plateforme.PortsSerie
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The rig and the mast connected for real are opened again at the start, in simulation: fake ports (no port is ever
 * opened for real), the adapter found by its identity whatever its number, a clean give-up when absent, nothing when the
 * operator disconnected on purpose or switched it off.
 */
class ReconnexionPcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-reco-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    private var diagnostic: () -> String = { "" }
    
    private fun attends(ms: Long = 8_000, quoi: () -> Boolean) {
        val fin = System.currentTimeMillis() + ms
        while (!quoi()) { check(System.currentTimeMillis() < fin) { "trop long : " + diagnostic() }; Thread.sleep(20) }
    }

    /** Ports as a test says; opening is refused (and noted): a rig that never answers, nothing real touched. */
    private class Faux(var liste: List<PortSerie>) : PortsSerie by PortsSeriePc() {
        val ouverts = java.util.Collections.synchronizedList(ArrayList<Int>())
        override fun liste() = liste
        override fun autorise(p: PortSerie) = true
        override fun demande(p: PortSerie) {}
        override suspend fun demandeEtAttends(p: PortSerie) = true
        override suspend fun ouvre(p: PortSerie, baud: Int, lignes: Lignes, deuxArrets: Boolean): Ouverture { ouverts += p.index; return Ouverture(null, "faux port") }
    }

    private fun port(i: Int, cle: String, port: Int) = PortSerie(i, 0, port, 2, "/dev/faux$i", cle, 0x10C4, "CP2105", cle, "/dev/faux$i")

    private fun station(f: Faux, memo: Boolean = true, voulu: Boolean = true): StationPc {
        val s = StockageMemoire()
        if (memo) s.edit().putString(StationPc.CLE_CAT_MEMO, MemoireLiaison.versJson(MemoireLiaison.Poste("IC9700", "IC-9700 13012155 A", 0, 19200)))
            .putBoolean(StationPc.CLE_CAT_VOULU, voulu).apply()
        return StationPc(s, Catalogue(dossier, enLigne = false), f, portee)
    }

    @Test
    fun le_poste_est_rouvert_sur_le_port_qui_a_change_de_numero() {
        // Remembered as 3: it is 1 today (the list's order changed).
        val f = Faux(listOf(port(0, "AUTRE", 0), port(1, "IC-9700 13012155 A", 0), port(2, "IC-9700 13012155 A", 1)))
        val st = station(f)
        diagnostic = { st.recoCat.toString() + " " + st.etat.value.catStatut + " ouverts=" + f.ouverts }
        st.reconnecteAuDemarrage(attend = {})
        attends(60_000) { st.recoCat.etat == "abandon" || st.recoCat.etat == "ok" }
        assertTrue(f.ouverts.isNotEmpty())
        assertTrue("seulement le port retrouvé : ${f.ouverts}", f.ouverts.all { it == 1 })
        // The rig never answers here: a clean give-up, with the reason in words, after every try.
        assertEquals("abandon", st.recoCat.etat); assertEquals(MemoireLiaison.DELAIS_MS.size, st.recoCat.essai)
        assertTrue(st.recoCat.texte.isNotBlank())
        assertFalse(st.etat.value.catConnecte)
    }

    @Test
    fun un_adaptateur_absent_n_ouvre_aucun_port_et_l_abandon_le_dit() {
        val f = Faux(listOf(port(0, "IC-9700 AUTRE 1 A", 0), port(1, "FTDI", 0)))
        val st = station(f)
        st.reconnecteAuDemarrage(attend = {})
        attends { st.recoCat.etat == "abandon" }
        assertEquals("absent", st.recoCat.texte)
        assertTrue("aucun port ouvert : ${f.ouverts}", f.ouverts.isEmpty())
    }

    @Test
    fun rien_n_est_tente_si_deconnecte_a_la_main_ou_interrupteur_coupe_ou_rien_de_memorise() {
        val ports = listOf(port(0, "IC-9700 13012155 A", 0))
        listOf(station(Faux(ports), voulu = false), station(Faux(ports), memo = false),
            station(Faux(ports)).also { it.reconnexionAuto = false }).forEach { st ->
            st.reconnecteAuDemarrage(attend = {})
            Thread.sleep(300)
            assertEquals("", st.recoCat.etat)
            assertTrue((st.ports as Faux).ouverts.isEmpty())
        }
        // The disconnection asked on purpose forgets the wish.
        val st = station(Faux(ports))
        assertTrue(st.catMemorise != null)
        st.deconnecteCatVoulu()
        assertTrue(st.catMemorise == null)
    }

    @Test
    fun un_poste_simule_ou_l_essai_a_la_main_n_est_jamais_memorise() {
        val st = station(Faux(emptyList()), memo = false)
        st.connecteCat("SIM", 0, 0)
        attends { st.etat.value.catConnecte }
        assertTrue(st.catMemorise == null)
    }

    @Test
    fun le_rotor_n_est_jamais_rouvert_au_demarrage_sans_reglage() {
        val f = Faux(listOf(port(0, "ARDUINO 1", 0)))
        val s = StockageMemoire()
        s.edit().putString(StationPc.CLE_ROTOR_MEMO, MemoireLiaison.versJson(MemoireLiaison.Poste("GS232", "ARDUINO 1", 0, 9600))).putBoolean(StationPc.CLE_ROTOR_VOULU, true).apply()
        val st = StationPc(s, Catalogue(dossier, enLigne = false), f, portee)
        assertFalse(st.reconnexionRotor)
        st.reconnecteAuDemarrage(attend = {})
        Thread.sleep(400)
        assertEquals("", st.recoRotor.etat); assertTrue(f.ouverts.isEmpty())
        // Asked for: it tries (the port is found by identity), here refused by the fake port.
        st.reconnexionRotor = true
        st.reconnecteAuDemarrage(attend = {})
        attends(30_000) { st.recoRotor.etat == "abandon" }
        assertTrue(f.ouverts.all { it == 0 })
    }
}

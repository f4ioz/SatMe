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
import fr.f4ioz.satcombo.station.ChaineSon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The PC's side of the sound chain: the output card found by its name when its number changed (« CODEC [plughw:1,0] » set, the card is
 * now number 2), its ALSA volume read and set with amixer by that card's number of now. amixer and /proc are fakes: nothing real is touched.
 */
class ChaineSonPcTest {
    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-chaineson-" + System.nanoTime()).apply { mkdirs() }
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun fin() { portee.cancel(); dossier.deleteRecursively() }

    /** /proc/asound as on the operator's PC: the IC-9700's codec is card 2. */
    private val racine = File(dossier, "racine").apply {
        for ((n, id) in listOf(0 to "PCH", 1 to "NVidia", 2 to "CODEC", 3 to "Device")) File(this, "proc/asound/card$n").apply { mkdirs(); File(this, "id").writeText(id + "\n") }
    }

    private fun station(): StationPc {
        val st = StationPc(StockageMemoire(), Catalogue(dossier, enLigne = false), PortsSeriePc(), portee)
        st.settings.manualLocator = "JN18FS"
        return st
    }

    private val presentes = listOf("PCH [plughw:0,0]", "CODEC [plughw:2,0]", "Port CODEC [hw:2]")
    private val appels = ArrayList<List<String>>()
    private var sortieAmixer: String? = """
        Simple mixer control 'PCM',0
          Capabilities: pvolume pswitch pswitch-joined
          Playback channels: Front Left - Front Right
          Limits: Playback 0 - 128
          Mono:
          Front Left: Playback 105 [82%] [-23.00dB] [on]
          Front Right: Playback 105 [82%] [-23.00dB] [on]
    """.trimIndent()

    private fun chaine(em: EmissionPostePc, reseau: Boolean = false) =
        ChaineSonPc({ em }, { presentes }, { "CODEC [plughw:2,0]" }, { reseau }, { false }, racine) { a -> appels += a; sortieAmixer }

    @Test fun numero_alsa_par_le_nom_de_la_carte() {
        assertEquals(2, CartesSonLinux.indexParNom(racine, "CODEC [plughw:1,0]"))
        assertEquals(2, CartesSonLinux.indexParNom(racine, "CODEC [plughw:2,0]"))
        assertEquals(7, CartesSonLinux.indexParNom(racine, "Inconnue [plughw:7,0]"))
        assertNull(CartesSonLinux.indexParNom(racine, "Inconnue"))
    }

    @Test fun carte_renumerotee_dite_et_reprise_par_son_nom() {
        val em = EmissionPostePc(station(), { "CODEC [plughw:2,0]" }, cartesPresentes = { presentes })
        em.carte = "CODEC [plughw:1,0]"
        val c = chaine(em)
        val k = c.carte()!!
        assertEquals(ChaineSon.EtatCarte.RENUMEROTEE, k.etat)
        assertEquals("hw:1 → hw:2", k.message)
        assertEquals("CODEC [plughw:2,0]", k.proposee); assertEquals(2, k.index)
        assertNull(c.prendCarte(null))
        assertEquals("CODEC [plughw:2,0]", em.carte)
        assertEquals(ChaineSon.EtatCarte.OK, c.carte()!!.etat)
    }

    @Test fun volume_lu_et_regle_sur_la_carte_de_maintenant() {
        val em = EmissionPostePc(station(), { "CODEC [plughw:2,0]" }, cartesPresentes = { presentes })
        em.carte = "CODEC [plughw:1,0]"
        val c = chaine(em)
        assertEquals(ChaineSon.Mixer("PCM", 82, -23.0, true), c.mixer())
        assertEquals(listOf("-c", "2", "scontents"), appels.last())
        assertNull(c.regleMixer(80, true))
        assertEquals(listOf("-c", "2", "sset", "PCM", "80%", "unmute"), appels.last())
        sortieAmixer = null
        assertNull(c.mixer())
        assertTrue(c.regleMixer(80, true)!!.contains("non lu"))
    }

    @Test fun par_le_reseau_ni_carte_ni_volume() {
        val st = station()
        val em = EmissionPostePc(st, { null }, cartesPresentes = { presentes })
        val c = chaine(em, reseau = true)
        assertEquals(ChaineSon.EtatCarte.RESEAU, c.carte()!!.etat)
        assertNull(c.mixer())
        assertTrue(appels.isEmpty())
    }

    @Test fun la_sortie_s_ouvre_sur_la_carte_retrouvee_par_son_nom() {
        val st = station()
        st.connecteCat("SIM", 0, 0)
        val fin = System.currentTimeMillis() + 5_000
        while (!(st.etat.value.catConnecte && st.posteSimule != null)) { check(System.currentTimeMillis() < fin); Thread.sleep(20) }
        var ouverte: String? = null
        val em = EmissionPostePc(st, { null }, fabriqueSortie = { _, carte -> ouverte = carte; EmissionPostePc.SortieComptee("x") }, cartesPresentes = { presentes })
        em.carte = "CODEC [plughw:1,0]"
        assertNull(em.appuie("a", false, ""))
        assertEquals("CODEC [plughw:2,0]", ouverte)
        em.relache("fin")
    }
}

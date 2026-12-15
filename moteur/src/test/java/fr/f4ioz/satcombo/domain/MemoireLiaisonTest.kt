/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.domain

import fr.f4ioz.satcombo.domain.MemoireLiaison.Essai
import fr.f4ioz.satcombo.plateforme.PortSerie
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The last connection kept by the adapter's identity, found again whatever its number, tried again with spaced waits. */
class MemoireLiaisonTest {

    private fun port(i: Int, cle: String, port: Int, nb: Int = 2) = PortSerie(i, 0, port, nb, "/dev/ttyUSB$i", cle, 0x10C4, "CP2105", cle)

    @Test
    fun le_port_est_retrouve_par_l_identite_pas_par_le_numero() {
        val avant = listOf(port(0, "FTDI-X", 0, 1), port(3, "IC-9700 13012155 A", 0), port(4, "IC-9700 13012155 A", 1))
        val m = MemoireLiaison.Poste("IC9700", avant[1].cle, avant[1].port, 19200)
        // Replugged: the same rig is now 5 and 6.
        val apres = listOf(port(0, "FTDI-X", 0, 1), port(1, "AUTRE", 0, 1), port(5, "IC-9700 13012155 A", 0), port(6, "IC-9700 13012155 A", 1))
        assertEquals(5, MemoireLiaison.retrouve(apres, m.cle, m.port)?.index)
        assertEquals(6, MemoireLiaison.retrouve(apres, m.cle, 1)?.index)
        // Linux spells it ID_SERIAL_SHORT: the same adapter.
        assertEquals(5, MemoireLiaison.retrouve(apres, "IC-9700_13012155_A", 0)?.index)
        // Not plugged, or another adapter, or a port it does not have: nothing, never another's number.
        assertNull(MemoireLiaison.retrouve(listOf(port(3, "IC-9700 99999999 A", 0)), m.cle, 0))
        assertNull(MemoireLiaison.retrouve(listOf(port(3, "IC-9700 13012155 A", 0, 1)), m.cle, 1))
        assertNull(MemoireLiaison.retrouve(apres, "", 0))
    }

    @Test
    fun la_memoire_fait_l_aller_retour_et_refuse_le_vide() {
        val p = MemoireLiaison.Poste("PAIRE", "A", 0, 9600, "B", 1, rxIc705 = true, bandeTx = 1)
        assertEquals(p, MemoireLiaison.deJson(MemoireLiaison.versJson(p)))
        assertNull(MemoireLiaison.deJson("")); assertNull(MemoireLiaison.deJson("pas du json")); assertNull(MemoireLiaison.deJson("{}"))
    }

    @Test
    fun les_essais_sont_espaces_et_s_arretent_au_premier_succes() = runBlocking {
        val attentes = ArrayList<Long>(); val etats = ArrayList<String>()
        val r = MemoireLiaison.reconnecte(attend = { attentes += it }, maj = { etats += it.etat }, essai = { n -> if (n < 3) Essai.Absent else Essai.Connecte })
        assertEquals("ok", r.etat); assertEquals(3, r.essai)
        assertEquals(MemoireLiaison.DELAIS_MS.drop(1).take(2), attentes)
        assertTrue(etats.contains("attente") && etats.contains("essai") && etats.last() == "ok")
    }

    @Test
    fun l_abandon_est_propre_avec_la_derniere_raison_et_une_connexion_a_la_main_annule() = runBlocking {
        val r = MemoireLiaison.reconnecte(attend = {}, maj = {}, essai = { Essai.Echec("poste muet") })
        assertEquals("abandon", r.etat); assertEquals("poste muet", r.texte); assertEquals(MemoireLiaison.DELAIS_MS.size, r.essai)
        assertEquals("absent", MemoireLiaison.reconnecte(attend = {}, maj = {}, essai = { Essai.Absent }).texte)
        val c = MemoireLiaison.reconnecte(attend = {}, maj = {}, essai = { Essai.Annule })
        assertEquals("annule", c.etat); assertEquals(1, c.essai)
        assertEquals(0L, MemoireLiaison.DELAIS_MS.first())
        assertTrue(MemoireLiaison.DELAIS_MS.zipWithNext().all { (a, b) -> b >= a })
    }
}

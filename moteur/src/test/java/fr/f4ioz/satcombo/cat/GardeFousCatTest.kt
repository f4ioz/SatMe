/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

import fr.f4ioz.satcombo.plateforme.Lignes
import fr.f4ioz.satcombo.plateforme.Ouverture
import fr.f4ioz.satcombo.plateforme.PortSerie
import fr.f4ioz.satcombo.plateforme.PortsSerie
import fr.f4ioz.satcombo.station.RepriseCat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The CAT link's guard rails, on fake lines (no port, no rig, nothing sent anywhere): a read that fails keeps the
 * last known state, three writes refused in a row close the port and the same adapter is opened again.
 */
class GardeFousCatTest {

    // ---- reads that fail

    @Test
    fun une_lecture_ratee_garde_le_dernier_etat_et_ne_donne_rien_a_reecrire() {
        val l = LectureCat<Long>(seuil = 3)
        assertEquals(145_900_000L, l.note(145_900_000L, 1_000L))
        assertEquals(145_900_000L, l.fraiche)
        assertFalse(l.incertaine)
        // Failed reads: the last value stays for the screen, but nothing fresh is offered for a write.
        l.note(null, 1_100L); l.note(null, 1_200L)
        assertEquals(145_900_000L, l.dernier)
        assertNull("a stale value is never offered to be written back", l.fraiche)
        assertFalse("two failures are not yet 'uncertain'", l.incertaine)
        l.note(null, 1_300L)
        assertTrue(l.incertaine)
        assertEquals(145_900_000L, l.dernier)
        // The first good read clears it.
        l.note(145_901_000L, 1_400L)
        assertFalse(l.incertaine)
        assertEquals(145_901_000L, l.fraiche)
    }

    @Test
    fun un_nouveau_satellite_oublie_ce_qui_a_ete_lu() {
        val l = LectureCat<Int>()
        l.note(5, 1L); l.note(null, 2L)
        l.oublie()
        assertNull(l.dernier); assertNull(l.fraiche); assertFalse(l.incertaine)
    }

    // ---- writes that fail

    /** A cable whose writes can be refused (the port gone stale) while the line stays 'open'. */
    private class Cable(val rig: SerialLink) : SerialLink {
        @Volatile var refuse = false
        var ecritures = 0
        override fun write(bytes: ByteArray, timeoutMs: Int): Boolean { ecritures++; return if (refuse) false else rig.write(bytes, timeoutMs) }
        override fun read(buf: ByteArray, timeoutMs: Int): Int = if (refuse) 0 else rig.read(buf, timeoutMs)
        override fun close() {}
    }

    private class Ports(val cable: Cable) : PortsSerie {
        val port = PortSerie(0, 0, 0, 1, "/dev/faux — IC-9700", "IC9700-1", 0x10C4, "IC-9700")
        var ouvertures = 0
        override fun liste() = listOf(port)
        override fun autorise(p: PortSerie) = true
        override fun demande(p: PortSerie) {}
        override suspend fun demandeEtAttends(p: PortSerie) = true
        override suspend fun ouvre(p: PortSerie, baud: Int, lignes: Lignes, deuxArrets: Boolean): Ouverture { ouvertures++; return Ouverture(cable, "") }
    }

    @Test
    fun trois_ecritures_refusees_de_suite_ferment_le_port_une_seule_fois() = runBlocking {
        val cable = Cable(Ic9700Sim())
        val civ = CivController(Ports(cable)).apply { pacingMs = 0L; attach(cable) }
        var fermes = 0
        civ.surPortFerme = { fermes++ }
        cable.refuse = true
        civ.setFrequency(145_900_000L); civ.setFrequency(145_900_100L)
        assertTrue("two failures: still open", civ.isOpen); assertEquals(0, fermes)
        civ.setFrequency(145_900_200L)
        assertFalse("the third closes the port", civ.isOpen)
        assertEquals(1, fermes)
        assertTrue("the reason is in words", civ.lastError.isNotBlank())
        // A closed link writes nothing more.
        val avant = cable.ecritures
        civ.setFrequency(145_900_300L)
        assertEquals(avant, cable.ecritures)
    }

    @Test
    fun une_ecriture_reussie_remet_le_compte_a_zero() = runBlocking {
        val cable = Cable(Ic9700Sim())
        val civ = CivController(Ports(cable)).apply { pacingMs = 0L; attach(cable) }
        cable.refuse = true; civ.setFrequency(1L); civ.setFrequency(2L)
        cable.refuse = false; civ.setFrequency(145_900_000L)
        cable.refuse = true; civ.setFrequency(3L); civ.setFrequency(4L)
        assertTrue("2 + success + 2: never three in a row", civ.isOpen)
    }

    @Test
    fun un_refus_du_poste_n_est_pas_un_echec_d_ecriture() = runBlocking {
        val sim = Ic9700Sim()
        val cable = Cable(sim)
        val civ = CivController(Ports(cable)).apply { pacingMs = 0L; attach(cable) }
        // The frame goes out and the rig answers (even a refusal): the port is fine.
        repeat(6) { civ.setFrequency(0L) }
        assertTrue(civ.isOpen)
        assertEquals(0, civ.echecsEcriture.fermetures)
    }

    @Test
    fun apres_la_fermeture_le_meme_adaptateur_est_rouvert_tout_de_suite_sans_lignes_hautes() = runBlocking {
        val cable = Cable(Ic9700Sim())
        val ports = Ports(cable)
        val civ = CivController(ports).apply { pacingMs = 0L }
        assertTrue(civ.open(0, 19_200))
        var t = 10_000L
        val g = GardeLiaisonCat(); g.ouvert(t)
        civ.surPortFerme = { g.portFerme(t, "port fermé après 3 échecs") }
        var rouvert = 0
        val ouverturesAvant = ports.ouvertures
        val r = RepriseCat(g, reponduMs = { civ.derniereReponseMs }, sonde = { civ.readFrequency() != null },
            portPresent = { ports.liste().any { it.cle == ports.port.cle } },
            rouvre = { rouvert++; civ.ouvrePort(ports.port, 19_200) }, horloge = { t })
        cable.refuse = true
        repeat(3) { civ.setFrequency(145_900_000L + it) }
        assertFalse(civ.isOpen)
        assertTrue(g.muet)
        assertTrue(g.message(t).contains("port fermé"))
        // The cable works again (re-plugged / handle fresh): the very next round reopens the port, no waiting.
        cable.refuse = false
        t += 100
        assertTrue("the rounds resume once the rig answers", r.avantTour())
        assertEquals(1, rouvert)
        assertEquals(ouverturesAvant + 1, ports.ouvertures)
        assertTrue(civ.isOpen)
        assertFalse(g.muet)
        assertEquals("", g.fermeture)
    }

    @Test
    fun la_garde_demande_la_reouverture_immediate_apres_une_fermeture() {
        val g = GardeLiaisonCat(); g.ouvert(0L)
        g.portFerme(5_000L, "x")
        assertEquals(GardeLiaisonCat.Geste.ROUVRE, g.decide(5_000L, 4_900L, true, true))
        // Not reopenable here (a network link): a plain read instead.
        val h = GardeLiaisonCat(); h.ouvert(0L); h.portFerme(5_000L, "x")
        assertEquals(GardeLiaisonCat.Geste.SONDE, h.decide(5_000L, 4_900L, true, false))
    }
}

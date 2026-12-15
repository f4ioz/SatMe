/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sound card's guard rails, with made-up lines (no card is opened): the « carte muette » alert, and a USB card
 * that drops and is opened again by the same identity without restarting anything.
 */
class SonPcGardeFousTest {

    private class Ligne(val octets: ByteArray = ByteArray(4096)) : LigneCapture {
        @Volatile var fermee = false
        override fun lit(b: ByteArray, off: Int, len: Int): Int { if (fermee) return -1; System.arraycopy(octets, 0, b, off, minOf(len, octets.size)); return minOf(len, octets.size) }
        override fun enAttente() = -1
        override val tampon = -1
        override fun ferme() { fermee = true }
    }

    private fun bloc(niveau: Int) = ShortArray(2048) { niveau.toShort() }

    // ---- mute card

    @Test
    fun la_carte_muette_declenche_le_bandeau_apres_10_s_et_se_tait_quand_le_son_revient() {
        var t = 1_000_000L
        val son = SonPc().apply { horloge = { t } }
        son.lance(Ligne(), 48_000, "Mauvaise carte", threads = false)
        repeat(240) { t += 40; son.distribue(bloc(6), 2048, 48_000) }      // 9.6 s
        assertFalse(son.alerteMuette(t))
        repeat(20) { t += 40; son.distribue(bloc(6), 2048, 48_000) }
        assertTrue(son.alerteMuette(t))
        val texte = son.alerteTexte(t)
        assertTrue(texte, texte.contains("Mauvaise carte") && texte.contains("-60"))
        // Switched off in the settings: nothing shown.
        son.reglageAlerte = { false }
        assertFalse(son.alerteMuette(t)); assertEquals("", son.alerteTexte(t))
        son.reglageAlerte = { true }
        // Sound comes back.
        t += 40; son.distribue(bloc(900), 2048, 48_000)
        assertFalse(son.alerteMuette(t))
    }

    @Test
    fun une_carte_arretee_n_alerte_pas() {
        var t = 1_000_000L
        val son = SonPc().apply { horloge = { t } }
        son.lance(Ligne(), 48_000, "Carte", threads = false)
        repeat(400) { t += 40; son.distribue(bloc(0), 2048, 48_000) }
        assertTrue(son.alerteMuette(t))
        son.arrete()
        assertFalse(son.alerteMuette(t))
    }

    // ---- dropped card

    @Test
    fun une_carte_usb_qui_decroche_est_rouverte_sous_la_meme_identite_sans_redemarrer() {
        var t = 5_000_000L
        val journal = ArrayList<String>()
        val son = SonPc().apply { horloge = { t }; this.journal = { journal += it } }
        val ouverts = ArrayList<String>()
        var disponibles = listOf("USB Audio CODEC [plughw:4,0]")      // renumbered after the replug
        son.nomsDisponibles = { disponibles }
        son.ouvreCarte = { nom -> ouverts += nom; son.lance(Ligne(), 48_000, nom, threads = false); true }
        val recu = ArrayList<Int>()
        son.auditeurs += { _, n, _ -> recu += n }

        val c1 = son.lance(Ligne(), 48_000, "USB Audio CODEC [plughw:2,0]", threads = false)
        repeat(10) { t += 40; c1.pasLecture(); c1.pasDistribution(0) }
        assertTrue(recu.isNotEmpty())
        son.surveille(t)
        assertTrue("alive: nothing done", ouverts.isEmpty())

        // Unplugged: the capture ends.
        c1.arrete()
        t += 100
        son.surveille(t)
        assertEquals(listOf("USB Audio CODEC [plughw:4,0]"), ouverts)
        assertEquals("the message is gone once back", "", son.messageReprise())
        assertEquals(1, son.reprise.reprises)
        assertTrue(journal.any { it.contains("décrochée") })
        assertTrue(journal.any { it.contains("reprise") })

        // The same listeners get the new card's blocks: the decoders go on by themselves.
        val avant = recu.size
        val c2 = son.capture!!
        c2.pasLecture(); c2.pasDistribution(0)
        assertTrue(recu.size > avant)

        // And it follows the card by its new name when it drops again.
        c2.arrete()
        disponibles = listOf("USB Audio CODEC [plughw:5,0]")
        t += 100
        son.surveille(t)
        assertEquals("USB Audio CODEC [plughw:5,0]", ouverts.last())
    }

    @Test
    fun une_carte_absente_est_reessayee_avec_un_message_clair_et_jamais_abandonnee() {
        var t = 5_000_000L
        val journal = ArrayList<String>()
        val son = SonPc().apply { horloge = { t }; this.journal = { journal += it } }
        var disponibles = emptyList<String>()
        val ouverts = ArrayList<String>()
        son.nomsDisponibles = { disponibles }
        son.ouvreCarte = { nom -> ouverts += nom; son.lance(Ligne(), 48_000, nom, threads = false); true }
        val c = son.lance(Ligne(), 48_000, "USB Audio CODEC [plughw:2,0]", threads = false)
        c.arrete()
        t += 100; son.surveille(t)
        assertTrue(ouverts.isEmpty())
        assertTrue("clear message: " + son.messageReprise(), son.messageReprise().contains("USB Audio CODEC"))
        // Plugged again 40 s later.
        disponibles = listOf("USB Audio CODEC [plughw:3,0]")
        // (blocks arrive once the card is back, as a running capture would hand them out)
        repeat(500) { t += 100; if (ouverts.isNotEmpty()) son.distribue(bloc(100), 2048, 48_000); son.surveille(t) }
        assertEquals(listOf("USB Audio CODEC [plughw:3,0]"), ouverts)
        assertEquals("", son.messageReprise())
    }

    @Test
    fun une_carte_arretee_a_la_main_n_est_jamais_reprise() {
        var t = 5_000_000L
        val son = SonPc().apply { horloge = { t } }
        var ouverts = 0
        son.nomsDisponibles = { listOf("Carte") }
        son.ouvreCarte = { ouverts++; true }
        son.lance(Ligne(), 48_000, "Carte", threads = false)
        son.arrete()
        repeat(100) { t += 1_000; son.surveille(t) }
        assertEquals(0, ouverts)
    }
}

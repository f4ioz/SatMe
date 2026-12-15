/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.ft8

import fr.f4ioz.satcombo.domain.Ft8Qso
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The simulated FT8/FT4 transmitter: the glue on the hub's state, and nothing ever keyed. */
class Ft8EmissionSimuleeTest {

    private var t = 1_700_000_010_000L  // an even FT8 slot's start
    private var etat = Ft8Hub.Etat(enMarche = true, mode = "FT8", derniereTranche = Long.MAX_VALUE / 2)
    private val c = Ft8EmissionSimulee(StockageMemoire(), EcouteHub { etat }, { "F4IOZ" }, { "JN18FS" }, horloge = { t })

    // These tests are the single click: the box (ticked by default) is unticked first.
    init { c.metAuto(false, true) }

    private fun entendu(texte: String, appelant: String, locator: String?, tranche: Long) =
        Ft8Hub.Entendu("12:00:00", texte, 1500, -8, 0.2, "FT8", tranche, appelant, null, locator)

    private fun avance(ms: Long) {
        val fin = t + ms
        while (t < fin) { t += 20; c.vie(); c.tic(t) }
    }

    @Test fun l_ecoute_du_hub_arrive_au_noyau() {
        etat = etat.copy(entendus = listOf(entendu("F4IOZ DL1ABC JO31", "DL1ABC", "JO31", t - 15_000)))
        c.tic(t)
        val f = c.file(t)
        assertEquals(1, f.size)
        assertEquals("DL1ABC", f[0].appel.indicatif)
    }

    @Test fun un_clic_un_message_simule_rien_n_est_emis() {
        etat = etat.copy(entendus = listOf(entendu("F4IOZ DL1ABC JO31", "DL1ABC", "JO31", t - 15_000)))
        c.tic(t)
        assertFalse(c.arme)
        val a = c.file(t)[0].appel
        assertNull(c.repond(Ft8Qso.Recu(a.texte, a.indicatif, null, a.locator, a.snrDb, a.hz, a.derniere, false)))
        assertTrue(c.arme)
        avance(40_000)
        assertFalse("désarmé après un message", c.arme)
        assertEquals(1, c.envois)
        assertFalse(c.emet)
        assertFalse(c.autoMarche)
        assertEquals("jamais de demande de PTT ni de son", 0, c.posteSimule.demandes)
    }

    @Test fun le_poste_simule_refuse_tout() {
        val p = PosteSimule()
        assertNotNull(p.appuie("x", false, ""))
        assertNotNull(p.sonInterne("x", ShortArray(4), 4, 48_000))
        assertFalse(p.tenuPar("x"))
    }

    @Test fun stop_desarme_et_l_ecoute_arretee_refuse() {
        c.appelleCq()?.let { /* armed or refused: either way nothing leaves */ }
        c.arrete("STOP")
        assertFalse(c.arme)
        etat = etat.copy(enMarche = false)
        assertNotNull(c.appelleCq())
        assertEquals(0, c.posteSimule.demandes)
    }
}

/** A finished FT8/FT4 contact is logged by itself on Android, once, in the usual file (org.json needs Robolectric). */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class CarnetFt8Test {
    private val fichier = java.io.File.createTempFile("qso", ".json").also { it.delete(); it.deleteOnExit() }
    private val store = fr.f4ioz.satcombo.data.LogStore(fichier)
    private var modifs = 0
    private val carnet = CarnetFt8(store, { "JN18FS" }, horloge = { 1_700_000_000_000L }, frequenceHz = { 144_174_000L }, apres = { modifs++ })
    private val fin = Ft8Qso.Fin("DL1ABC", "JO31", "-08", "-12", 1_700_000_000_000L)

    @Test fun un_contact_fini_est_note_avec_les_bons_champs() {
        assertNull(carnet.note(fin, "FT4", "FT4 -08 / -12", "ft8-flux"))
        val e = store.load().single()
        assertEquals("DL1ABC", e.callsign); assertEquals("JO31", e.theirLocator)
        assertEquals("FT4", e.mode); assertEquals("-08", e.rstSent); assertEquals("-12", e.rstRcvd)
        assertEquals("JN18FS", e.myLocator); assertEquals("", e.satName)
        assertEquals(144.174, e.downlinkMhz, 1e-9); assertEquals("ft8-flux", e.locatorOrigine)
        assertEquals(1, modifs)
    }

    @Test fun sans_locator_inconnu_puis_complete_par_le_carnet() {
        assertNull(carnet.note(fin.copy(carre = ""), "FT8", "", null))
        assertEquals("INCONNU", store.load().single().locatorOrigine)
        assertEquals(null, carnet.locatorConnu("DL1ABC"))
        carnet.note(fin, "FT8", "", null)
        assertEquals("JO31", carnet.locatorConnu("DL1ABC/P"))
    }

    @Test fun le_noyau_note_une_seule_fois() {
        var t = 1_700_000_010_000L
        val etat = Ft8Hub.Etat(enMarche = true, mode = "FT8", derniereTranche = Long.MAX_VALUE / 2)
        val c = Ft8EmissionSimulee(StockageMemoire(), EcouteHub { etat }, { "F4IOZ" }, { "JN18FS" }, horloge = { t }, carnet = carnet)
        // A contact run to its end (our 73 sent): the core notes it by itself, however often it ticks.
        c.qso.repond(Ft8Qso.Recu("F4IOZ DL1ABC JO31", "DL1ABC", null, "JO31", -8, 1500, t - 15_000, false), t)
        c.qso.envoye(5, t)
        repeat(5) { t += 100; c.tic(t) }
        val e = store.load().single()
        assertEquals("DL1ABC", e.callsign); assertEquals("FT8", e.mode); assertEquals("JO31", e.theirLocator)
        assertEquals(1, modifs)
    }
}

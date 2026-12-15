/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.station.ReglageNiveau.Fin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * « Tester en émission » on a fake station: nothing keyed before the click, one fix at a time in the chain's order (card, volume,
 * USB MOD Level, then the level climb), every change put back on « Remettre comme avant », the caps on keyed time, STOP at once.
 */
class TestSonEmissionTest {

    /** A fake rig and PC: the power comes only once every fault set here is fixed. */
    private class Faux : TestSonEmission.Banc {
        var t = 0L
        var carteMauvaise = false
        var mixerMuet = false
        var usb = 128                    // USB MOD Level, 0..255
        var horsPoste = false            // a fault SatMe cannot fix (DATA MOD on MIC)
        var dureeEssaiMs = 4_000L        // keyed time of one try
        var finForcee: Fin? = null
        val lances = ArrayList<Boolean>()
        val arrets = ArrayList<String>()
        var cle = false
        private var finEssai = Long.MIN_VALUE
        private var fin: Fin? = null
        var carte = "CODEC [plughw:1,0]"
        var mixer = ChaineSon.Mixer("PCM", 82, -23.0, true)
        val ecritsUsb = ArrayList<Int>()
        override var niveauDb = -12
        override var donnees = true

        private fun puissance() = !carteMauvaise && !mixerMuet && usb > 13 && !horsPoste
        override fun lance(usbMod50: Boolean): String? {
            lances += usbMod50
            if (usbMod50) { usb = 128; ecritsUsb += 128 }
            cle = true; finEssai = t + dureeEssaiMs
            fin = finForcee ?: if (puissance()) (if (usb in 64..191) Fin.ALC else Fin.MAX_SANS_ALC) else Fin.SANS_MODULATION
            if (fin == Fin.ALC) niveauDb = -11
            return null
        }
        fun avance(ms: Long) { t += ms; if (cle && t >= finEssai) cle = false }
        override fun enCours() = cle
        override fun emet() = cle
        override fun fin() = if (cle) null else fin
        override fun message() = when (fin) { Fin.ALC -> "niveau réglé à -11 dB"; Fin.SANS_MODULATION -> "le poste ne module pas"; else -> "fini" }
        override fun arrete(pourquoi: String) { arrets += pourquoi; cle = false; fin = null }
        override fun diagnostic(): List<ChaineSon.Maillon> = ChaineSon.diagnostique(ChaineSon.Entrees(emis = true, echantillons = 1000, creteDb = -3.0,
            carte = if (carteMauvaise) ChaineSon.Carte(ChaineSon.EtatCarte.RENUMEROTEE, carte, "hw:1 → hw:2", "CODEC [plughw:2,0]") else ChaineSon.Carte(ChaineSon.EtatCarte.OK, carte),
            mixer = mixer, pttVu = true, modePoste = "USB-D", menus = menus(), po = if (puissance()) 100 else 0, alc = 0))
        override fun menus() = MenusModulation(if (horsPoste) 0 else 3, usb)
        override fun usbModEcrivable() = true
        override fun ecritUsbMod(valeur: Int): Boolean { usb = valeur; ecritsUsb += valeur; return true }
        override fun carteReglee() = carte
        override fun prendCarte(nom: String?): String? { carte = nom ?: "CODEC [plughw:2,0]"; carteMauvaise = carte.contains("1,0"); return null }
        override fun mixer() = mixer
        override fun regleMixer(pourcent: Int, actif: Boolean): String? { mixer = ChaineSon.Mixer("PCM", pourcent, null, actif); mixerMuet = !actif || pourcent <= 25; return null }
    }

    private val f = Faux()
    private val test = TestSonEmission(f, { f.t })

    /** Runs the test as its thread would (50 ms steps) until it ends or [maxMs] passes. */
    private fun deroule(maxMs: Long = 120_000L) {
        var n = 0L
        while (test.actif && n < maxMs) { f.avance(50); test.pas(); n += 50 }
    }

    @Test fun rien_n_est_emis_sans_le_clic() {
        repeat(100) { f.avance(50); test.pas() }
        assertTrue(f.lances.isEmpty()); assertFalse(f.cle)
        assertEquals(TestSonEmission.Phase.REPOS, test.phase)
    }

    @Test fun tout_va_bien_un_seul_essai() {
        assertNull(test.demarre())
        deroule()
        assertEquals(listOf(false), f.lances)
        assertEquals(true, test.ok)
        assertTrue(test.changements.isEmpty())
        assertFalse(f.cle)
    }

    @Test fun corrections_une_a_la_fois_dans_l_ordre_carte_volume_usb_mod() {
        f.carteMauvaise = true; f.mixerMuet = true; f.mixer = ChaineSon.Mixer("PCM", 82, -23.0, false); f.usb = 5
        assertNull(test.demarre())
        deroule()
        assertEquals("un essai, puis un nouvel essai après chaque correction", listOf(false, false, false, true), f.lances)
        assertEquals(listOf("Carte de sortie", "Volume ALSA", "USB MOD Level"), test.changements.map { it.quoi })
        assertEquals("CODEC [plughw:1,0]", test.changements[0].avant); assertEquals("CODEC [plughw:2,0]", test.changements[0].apres)
        assertEquals("82 %, muet", test.changements[1].avant); assertEquals("2 %", test.changements[2].avant)
        assertEquals("50 %", test.changements[2].apres)
        assertEquals(true, test.ok)
        val j = test.journal.joinToString("\n")
        assertTrue(j, j.contains("carte de sortie : « CODEC [plughw:1,0] » → « CODEC [plughw:2,0] »") && j.contains("volume ALSA « PCM » : 82 %, muet → 80 %, actif"))
        assertTrue(test.emisTotalMs <= test.capTotalMs)
    }

    @Test fun remettre_comme_avant_defait_tout() {
        f.carteMauvaise = true; f.mixerMuet = true; f.mixer = ChaineSon.Mixer("PCM", 82, -23.0, false); f.usb = 5
        test.demarre(); deroule()
        assertEquals(-11, f.niveauDb)
        assertNull(test.remet())
        assertEquals("CODEC [plughw:1,0]", f.carte)
        assertEquals(ChaineSon.Mixer("PCM", 82, null, false), f.mixer)
        assertEquals(5, f.usb)
        assertEquals(-12, f.niveauDb)
        assertTrue(test.changements.isEmpty())
    }

    @Test fun mode_donnees_coche_pour_le_test_puis_remis() {
        f.donnees = false
        test.demarre(); deroule()
        assertTrue(f.donnees)
        test.remet()
        assertFalse(f.donnees)
    }

    @Test fun panne_hors_de_portee_de_satme_dite_a_l_operateur() {
        f.horsPoste = true
        test.demarre(); deroule()
        assertEquals(false, test.ok)
        assertTrue(test.message, test.message.contains("à faire à la main") && test.message.contains("DATA MOD"))
        assertFalse(f.cle)
    }

    @Test fun usb_mod_loin_de_50_avec_puissance_corrige_puis_niveau() {
        f.usb = 230            // 90 %: power, but no ALC
        test.demarre(); deroule()
        assertEquals(listOf(false, true), f.lances)
        assertEquals(true, test.ok); assertEquals(128, f.usb)
    }

    @Test fun plafond_par_essai_coupe_le_ptt() {
        f.dureeEssaiMs = 60_000L
        test.demarre(); deroule()
        assertEquals(false, test.ok)
        assertEquals(1, f.arrets.size); assertFalse(f.cle)
        assertTrue(test.emisEtapeMs in 10_000L..10_100L)
        assertTrue(test.message.contains("durée d'émission maximale"))
    }

    @Test fun plafond_total_aucun_essai_au_dela_de_30_s() {
        f.horsPoste = false; f.finForcee = Fin.SANS_MODULATION; f.dureeEssaiMs = 9_000L
        f.carteMauvaise = true; f.mixerMuet = true; f.mixer = ChaineSon.Mixer("PCM", 10, null, true); f.usb = 5
        test.demarre(); deroule()
        assertTrue(test.emisTotalMs <= 30_000L)
        assertTrue(f.lances.size <= 3)
        assertEquals(false, test.ok)
        assertFalse(f.cle)
    }

    @Test fun stop_arrete_tout_de_suite_et_relache() {
        f.carteMauvaise = true
        test.demarre()
        repeat(20) { f.avance(50); test.pas() }
        assertTrue(f.cle)
        test.stop("arrêt demandé")
        assertFalse("PTT relâché", f.cle)
        assertEquals(listOf("arrêt demandé"), f.arrets)
        repeat(200) { f.avance(50); test.pas() }
        assertEquals("plus aucun essai après STOP", 1, f.lances.size)
        assertEquals(false, test.ok)
        assertTrue(test.message.contains("arrêté"))
        // A second stop (the core calling back) does nothing more.
        test.stop("encore"); assertEquals(1, f.arrets.size)
    }

    @Test fun pas_deux_tests_a_la_fois_et_rien_a_remettre_sans_test() {
        assertNotNull(test.remet())
        test.demarre()
        assertNotNull(test.demarre())
        assertNotNull(test.remet())
    }
}

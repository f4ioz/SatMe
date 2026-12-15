/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.station.ChaineSon.Carte
import fr.f4ioz.satcombo.station.ChaineSon.Entrees
import fr.f4ioz.satcombo.station.ChaineSon.Etat
import fr.f4ioz.satcombo.station.ChaineSon.EtatCarte
import fr.f4ioz.satcombo.station.ChaineSon.Mixer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Pourquoi pas de modulation ? »: amixer read safely, each broken link found first in the sound's own order. */
class ChaineSonTest {

    // ------------------------------------------------------------ amixer

    private val pcmReel = """
        Simple mixer control 'PCM',0
          Capabilities: pvolume pswitch pswitch-joined
          Playback channels: Front Left - Front Right
          Limits: Playback 0 - 128
          Mono:
          Front Left: Playback 105 [82%] [-23.00dB] [on]
          Front Right: Playback 105 [82%] [-23.00dB] [on]
    """.trimIndent()

    @Test fun amixer_reel_de_l_ic9700() {
        val l = ChaineSon.litAmixer(pcmReel)
        assertEquals(listOf(Mixer("PCM", 82, -23.0, true)), l)
    }

    @Test fun amixer_muet_et_canal_le_plus_bas() {
        val t = pcmReel.replace("Front Right: Playback 105 [82%] [-23.00dB] [on]", "Front Right: Playback 40 [31%] [-60.50dB] [off]")
        assertEquals(Mixer("PCM", 31, -60.5, false), ChaineSon.litAmixer(t).single())
    }

    @Test fun amixer_plusieurs_controles_capture_ignoree_et_choix_du_pcm() {
        val t = """
            Simple mixer control 'Mic',0
              Capabilities: cvolume cswitch
              Mono: Capture 10 [50%] [on]
            Simple mixer control 'Auto Gain Control',0
              Capabilities: pswitch pswitch-joined
              Mono: Playback [off]
            $pcmReel
            Simple mixer control 'Speaker',0
              Mono: Playback 3 [5%] [on]
        """.trimIndent()
        val l = ChaineSon.litAmixer(t)
        assertEquals(listOf("Auto Gain Control", "PCM", "Speaker"), l.map { it.controle })
        assertEquals(Mixer("Auto Gain Control", null, null, false), l[0])
        assertEquals("PCM", ChaineSon.choisitMixer(l)!!.controle)
        assertEquals("Speaker", ChaineSon.choisitMixer(l.filter { it.controle != "PCM" })!!.controle)
    }

    @Test fun amixer_illisible_ne_plante_pas() {
        assertTrue(ChaineSon.litAmixer("").isEmpty())
        assertTrue(ChaineSon.litAmixer("amixer: Invalid card number '9'.\n  Front Left: Playback 1 [2%]").isEmpty())
        assertTrue(ChaineSon.litAmixer("Simple mixer control 'X',0\n  Front Left: Playback [abc%] [dB]").isEmpty())
        assertNull(ChaineSon.choisitMixer(emptyList()))
    }

    // ------------------------------------------------------------ the order of the links

    /** Everything right: the IC-9700 by USB as on the operator's station. */
    private val bon = Entrees(emis = true, echantillons = 48_000, creteDb = -25.0, carte = Carte(EtatCarte.OK, "CODEC [plughw:2,0]", index = 2),
        mixer = Mixer("PCM", 82, -23.0, true), pttVu = true, modePoste = "USB-D", donneesCoche = true, menus = MenusModulation(3, 194),
        reseau = false, alc = 40, po = 120)

    private fun premier(e: Entrees) = ChaineSon.premier(ChaineSon.diagnostique(e))

    @Test fun tout_va_bien() {
        val l = ChaineSon.diagnostique(bon)
        assertTrue(l.all { it.etat == Etat.OK })
        assertEquals(listOf("son", "carte", "mixer", "ptt", "mode", "datamod", "usbmod", "rf"), l.map { it.id })
        assertNull(ChaineSon.premier(l))
        assertEquals("chaîne du son correcte", ChaineSon.resume(l))
    }

    @Test fun chaque_panne_donne_son_premier_maillon() {
        // Each fault on its own, plus the symptom it causes downstream (no power): the fault comes out first.
        val cas = listOf(
            "son" to bon.copy(echantillons = 0, po = 0, alc = 0),
            "son" to bon.copy(creteDb = null, po = 0, alc = 0),
            "carte" to bon.copy(carte = Carte(EtatCarte.RENUMEROTEE, "CODEC [plughw:1,0]", "hw:1 → hw:2", "CODEC [plughw:2,0]"), po = 0, alc = 0),
            "carte" to bon.copy(carte = Carte(EtatCarte.ABSENTE, "CODEC [plughw:1,0]", "carte son de sortie « CODEC » absente"), po = 0, alc = 0),
            "carte" to bon.copy(carte = Carte(EtatCarte.OCCUPEE, "CODEC", "carte « CODEC » occupée par un autre logiciel (TellusMe, processus 12)"), po = 0, alc = 0),
            "carte" to bon.copy(carte = Carte(EtatCarte.AUCUNE), po = 0, alc = 0),
            "mixer" to bon.copy(mixer = Mixer("PCM", 82, -23.0, false), po = 0, alc = 0),
            "mixer" to bon.copy(mixer = Mixer("PCM", 10, -70.0, true), po = 0, alc = 0),
            "ptt" to bon.copy(pttVu = false, po = 0, alc = 0),
            "mode" to bon.copy(modePoste = "USB", po = 0, alc = 0),
            "datamod" to bon.copy(menus = MenusModulation(0, 194), po = 0, alc = 0),
            "usbmod" to bon.copy(menus = MenusModulation(3, 0), po = 0, alc = 0),
            "usbmod" to bon.copy(menus = MenusModulation(3, 10), po = 0, alc = 0),
            "rf" to bon.copy(po = 0, alc = 0),
            "rf" to bon.copy(po = 1, alc = 90),
        )
        for ((id, e) in cas) assertEquals(e.toString(), id, premier(e)?.id)
    }

    @Test fun messages_clairs_et_actions_proposees() {
        val l = ChaineSon.diagnostique(bon.copy(po = 0, alc = 0))
        assertTrue(l.last().detail, l.last().detail.contains("n'arrive pas au poste"))
        assertTrue(premier(bon.copy(po = 1, alc = 90))!!.detail.contains("puissance RF à 0"))
        assertEquals("carte", premier(bon.copy(carte = Carte(EtatCarte.RENUMEROTEE, "CODEC [plughw:1,0]", "hw:1 → hw:2", "CODEC [plughw:2,0]")))!!.action)
        assertEquals("mixer", premier(bon.copy(mixer = Mixer("PCM", 82, null, false)))!!.action)
        assertEquals("usbmod", premier(bon.copy(menus = MenusModulation(3, 0)))!!.action)
        // Only the operator can: no button.
        assertEquals("", premier(bon.copy(menus = MenusModulation(0, 194)))!!.action)
        assertTrue(premier(bon.copy(menus = MenusModulation(0, 194)))!!.detail.contains("SET > Connectors"))
    }

    @Test fun sans_emission_rien_de_faux_mais_non_lu_et_reseau_sans_objet() {
        val l = ChaineSon.diagnostique(Entrees(carte = Carte(EtatCarte.RESEAU), menus = MenusModulation(5, 0), reseau = true))
        assertNull(ChaineSon.premier(l))
        assertEquals(Etat.NON_LU, l.first { it.id == "son" }.etat)
        assertEquals(Etat.SANS_OBJET, l.first { it.id == "carte" }.etat)
        assertEquals(Etat.SANS_OBJET, l.first { it.id == "mixer" }.etat)
        assertEquals(Etat.SANS_OBJET, l.first { it.id == "usbmod" }.etat)
        assertTrue(ChaineSon.resume(l).startsWith("rien de faux trouvé ; non lu : "))
    }

    @Test fun mode_donnees_decoche_reste_non_lu() {
        assertEquals(Etat.NON_LU, ChaineSon.diagnostique(bon.copy(modePoste = "USB", donneesCoche = false)).first { it.id == "mode" }.etat)
    }

    // ------------------------------------------------------------ the level sent

    @Test fun crete_et_rms_d_un_sinus_connu() {
        val a = Math.pow(10.0, -20.0 / 20)         // −20 dBFS of peak
        val pcm = ShortArray(48_000) { (Math.sin(2 * Math.PI * 1_000 * it / 48_000.0) * a * 32768).toInt().toShort() }
        val (c, r) = NiveauEmis.mesure(pcm)
        assertEquals(-20.0, NiveauEmis.dbfs(c), 0.05)
        assertEquals(-23.01, NiveauEmis.dbfs(r), 0.05)
        val n = NiveauEmis()
        var t = 1_000L
        for (i in 0 until 10) { n.pousse(pcm.copyOfRange(i * 960, i * 960 + 960), 960, t); t += 20 }
        val l = n.lecture(t)!!
        assertEquals(-20.0, l.creteDb, 0.1); assertEquals(-23.0, l.rmsDb, 0.1)
        assertEquals(-20.0, n.creteMaxOverDb, 0.1); assertEquals(9_600L, n.echantillonsOver)
        assertNull("au repos : plus de lecture", n.lecture(t + 1_000))
        assertTrue(NiveauEmis.dbfs(NiveauEmis.mesure(ShortArray(100)).first).isInfinite())
        assertNull(NiveauEmis.arrondi(Double.NEGATIVE_INFINITY))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 */
package fr.f4ioz.satcombo.pc

import javax.sound.sampled.Line
import javax.sound.sampled.Mixer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

/** Lot « fuiteson »: Java's card list is read rarely (each reading leaks in PipeWire's ALSA plugin). */
class CartesJavaTest {
    private var t = 1_000_000L
    private var liste = arrayOf(info("CODEC [plughw:2,0]"), info("PCH [plughw:0,0]"))
    private var fabriques = 0

    private class Info(nom: String) : Mixer.Info(nom, "", "", "")
    private fun info(nom: String): Mixer.Info = Info(nom)
    private fun fauxMixer(): Mixer = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Mixer::class.java)) { _, m, _ ->
        when (m.name) { "hashCode" -> 1; "equals" -> false; "toString" -> "faux"; "getSourceLineInfo", "getTargetLineInfo" -> arrayOf<Line.Info>(); else -> null }
    } as Mixer

    @Before fun avant() {
        CartesJava.remet()
        CartesJava.horloge = { t }
        CartesJava.lecture = { liste }
        CartesJava.fabrique = { fabriques++; fauxMixer() }
    }

    @After fun apres() {
        CartesJava.horloge = System::currentTimeMillis
        CartesJava.lecture = { javax.sound.sampled.AudioSystem.getMixerInfo() }
        CartesJava.fabrique = { javax.sound.sampled.AudioSystem.getMixer(it) }
        CartesJava.remet()
    }

    @Test fun la_liste_est_relue_au_plus_toutes_les_30_s() {
        repeat(500) { CartesJava.infos(); CartesJava.noms(); CartesJava.info("CODEC [plughw:2,0]") }
        assertEquals(1, CartesJava.lectures)
        t += CartesJava.DUREE_MS - 1; CartesJava.infos()
        assertEquals(1, CartesJava.lectures)
        t += 1; CartesJava.infos()
        assertEquals(2, CartesJava.lectures)
    }

    @Test fun une_carte_inconnue_fait_relire_la_liste_mais_pas_a_chaque_fois() {
        CartesJava.infos()
        repeat(100) { assertNull(CartesJava.info("Device [plughw:3,0]")) }
        assertEquals(1, CartesJava.lectures)
        // Plugged in: found once the short pause has passed, without waiting for the 30 s.
        liste += info("Device [plughw:3,0]")
        t += CartesJava.RELECTURE_MIN_MS
        assertEquals("Device [plughw:3,0]", CartesJava.info("Device [plughw:3,0]")?.name)
        assertEquals(2, CartesJava.lectures)
    }

    @Test fun le_mixer_est_garde_par_nom_et_oublie_sur_demande() {
        val i = CartesJava.info("CODEC [plughw:2,0]")!!
        val m = CartesJava.mixer(i)
        repeat(100) { assertSame(m, CartesJava.mixer(i)) }
        assertEquals(1, fabriques)
        CartesJava.oublieMixer(i.name)
        assertNotSame(m, CartesJava.mixer(i))
        assertEquals(2, fabriques)
    }

    @Test fun une_liste_qui_change_fait_oublier_les_mixers() {
        val i = CartesJava.info("CODEC [plughw:2,0]")!!
        val m = CartesJava.mixer(i)
        liste = arrayOf(info("CODEC [plughw:1,0]"), info("PCH [plughw:0,0]"))
        t += CartesJava.DUREE_MS
        CartesJava.infos()
        val j = CartesJava.info("CODEC [plughw:1,0]")!!
        assertNotSame(m, CartesJava.mixer(j))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The music engine, with FAKE scripts only: nothing real ever runs here. */
class MusiqueGenereePcTest {
    private fun racine(): File = File.createTempFile("satme-mus", "").let { it.delete(); it.also { d -> d.mkdirs() } }

    /** An engine as installed (script, venv, weights) whose script is [corps]. */
    private fun installe(d: File, corps: String): File {
        File(d, "venv/bin").mkdirs(); File(d, "venv/bin/python").writeText("")
        File(d, "modeles").mkdirs(); File(d, "modeles/poids.bin").writeText("x")
        return File(d, "genere.sh").also { it.writeText("#!/bin/bash\n$corps\n"); it.setExecutable(true) }
    }

    private fun attend(m: MusiqueGenereePc, ms: Long = 8000) { val fin = System.currentTimeMillis() + ms; while (m.travail?.etat == "cours" && System.currentTimeMillis() < fin) Thread.sleep(20) }

    private val st = MusiqueGenereePc.style("spatial")!!

    @Test fun succesEtBibliotheque() {
        val d = racine()
        try {
            // The fake writes a "wav" at its third argument and checks it was given the prompt and the length.
            val s = installe(d, "[ \"\$2\" = 30 ] && [[ \"\$1\" == *ambient* ]] && head -c 5000 /dev/zero > \"\$3\"")
            val m = MusiqueGenereePc(File(d, "bib"), { s })
            assertTrue(m.disponible())
            assertNull(m.genere(st, 30, "Mon essai"))
            attend(m)
            assertEquals(m.travail!!.message, "fini", m.travail!!.etat)
            val b = m.bibliotheque()
            assertEquals(1, b.size); assertEquals("Mon essai", b[0].nom); assertEquals("spatial", b[0].style); assertEquals(30, b[0].dureeS)
            assertNotNull(m.morceau(b[0].id)); assertNull(m.morceau("../x"))
            assertTrue(m.supprime(b[0].id)); assertTrue(m.bibliotheque().isEmpty())
        } finally { d.deleteRecursively() }
    }

    @Test fun refusDuScriptPendantUnPassage() {
        val d = racine()
        try {
            val s = installe(d, "echo 'Refus : un passage est en cours.' >&2; exit 1")
            val m = MusiqueGenereePc(File(d, "bib"), { s })
            assertNull(m.genere(st, 30, "x")); attend(m)
            assertEquals("echec", m.travail!!.etat); assertEquals("Refus : un passage est en cours.", m.travail!!.message)
            assertTrue(m.bibliotheque().isEmpty()); assertTrue(File(d, "bib").listFiles()?.none { it.name.endsWith(".wav") } != false)
        } finally { d.deleteRecursively() }
    }

    @Test fun refusDeSatMeAvantMemeDeLancer() {
        val d = racine()
        try {
            val s = installe(d, "touch \"$d/lance\"")
            val m = MusiqueGenereePc(File(d, "bib"), { s }, { "Refus : passage de ISS dans 4 min (ou en cours)." })
            assertEquals("Refus : passage de ISS dans 4 min (ou en cours).", m.genere(st, 30, "x"))
            Thread.sleep(200); assertTrue(!File(d, "lance").exists()); assertNull(m.travail)
        } finally { d.deleteRecursively() }
    }

    @Test fun absentOuInterdit() {
        val d = racine()
        try {
            val m = MusiqueGenereePc(File(d, "bib"), { File(d, "nexiste/genere.sh") })
            assertTrue(!m.disponible()); assertEquals("absent", m.genere(st, 30, "x"))
            // Script without its weights: not installed either.
            val s = installe(d, "exit 0"); File(d, "modeles/poids.bin").delete()
            assertTrue(!MusiqueGenereePc(File(d, "bib"), { s }).disponible())
            File(d, "modeles/poids.bin").writeText("x")
            val ok = MusiqueGenereePc(File(d, "bib"), { s }); assertTrue(ok.disponible())
            ok.autorise = false; assertTrue(!ok.disponible()); assertEquals("absent", ok.genere(st, 30, "x"))
        } finally { d.deleteRecursively() }
    }

    @Test fun delaiEtAnnulationEtUnSeulTravail() {
        val d = racine()
        try {
            val s = installe(d, "sleep 30")
            val court = MusiqueGenereePc(File(d, "bib"), { s }, delaiMs = 400)
            assertNull(court.genere(st, 30, "x")); attend(court)
            assertEquals("echec", court.travail!!.etat); assertEquals("timeout", court.travail!!.message)
            val m = MusiqueGenereePc(File(d, "bib2"), { s })
            assertNull(m.genere(st, 30, "x"))
            assertEquals("deja", m.genere(st, 30, "y"))
            Thread.sleep(150); m.annule(); attend(m)
            assertEquals("annule", m.travail!!.etat)
        } finally { d.deleteRecursively() }
    }

    @Test fun leCreditSurLaCarteDeFin() {
        // No scene needed for the card itself: a session of the test's own scenes is in SessionRenduPcTest; here the styles and texts.
        assertEquals(6, MusiqueGenereePc.STYLES.size)
        assertTrue(MusiqueGenereePc.STYLES.all { it.prompt.length > 20 && !it.prompt.contains("vocal", true) })
        assertEquals(listOf(30, 60, 120), MusiqueGenereePc.DUREES)
    }
}

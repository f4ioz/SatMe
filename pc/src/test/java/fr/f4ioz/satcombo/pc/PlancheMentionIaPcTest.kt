/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.sstv.Planche
import fr.f4ioz.satcombo.sstv.SstvMeta
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** « Mentionner « IA » sur les planches »: the sheet says « IA » by default, and not once switched off. Sheets in `build/planches-mention-ia/`. */
class PlancheMentionIaPcTest {

    private val sortie = File("build/planches-mention-ia").apply { mkdirs() }

    private fun images(n: Int, ia: Boolean): Map<Int, Pair<BufferedImage, SstvMeta.SstvShot>> {
        val dossier = listOf("../moteur/src/test/resources/sstv-reel", "moteur/src/test/resources/sstv-reel").map { File(it) }.first { it.isDirectory }
        val f = dossier.listFiles { x -> x.name.endsWith(".png") }!!.sortedBy { it.name }
        return (0 until n).associateWith { i ->
            val x = f[i % f.size]
            ImageIO.read(x) to SstvMeta.SstvShot(x.name, "ISS", 1_792_000_000_000L + i * 600_000L, mode = "Robot36", locator = "JN18du", callsign = "F4IOZ",
                retoucheIa = ia && i % 2 == 0, traitement = if (ia && i % 2 == 0) fr.f4ioz.satcombo.i18n.t("sstv_planche_ia") else "")
        }
    }

    private fun rendu(legende: Boolean, mention: Boolean, ia: Boolean): BufferedImage {
        val m = Planche.genereGrille("g", "Démo").copy(legende = legende)
        // Chosen for this export only: the setting itself stays on.
        val b = PlancheRenduPc.dessine(m, null, 1600, images(m.cases.size, ia), PlancheRenduPc.Valeurs("F4IOZ", "Olivier", "JN18DU", "2026-10-23", "ISS · SSTV"), logo = null, mentionIa = mention)
        assertFalse(Planche.mentionIa)
        return b
    }

    private fun egal(a: BufferedImage, b: BufferedImage): Boolean {
        for (y in 0 until a.height) for (x in 0 until a.width) if (a.getRGB(x, y) != b.getRGB(x, y)) return false
        return true
    }

    @Test
    fun la_planche_dit_IA_seulement_si_le_reglage_est_actif() {
        assertFalse(Planche.mentionIa)
        for ((nom, legende) in listOf("legende" to true, "coin" to false)) {
            val avec = rendu(legende, true, true); val sans = rendu(legende, false, true)
            ImageIO.write(avec, "png", File(sortie, "planche-$nom-avec-IA.png")); ImageIO.write(sans, "png", File(sortie, "planche-$nom-sans-IA.png"))
            assertFalse(nom, egal(avec, sans))
            // Pictures without the IA: the same sheet whatever the setting.
            assertTrue(nom, egal(rendu(legende, true, false), rendu(legende, false, false)))
        }
    }
}

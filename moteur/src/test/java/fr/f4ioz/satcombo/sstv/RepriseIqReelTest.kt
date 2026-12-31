/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.sstv

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/**
 * The reprise from the IQ of QO-100, 27/12/2026 13:05 (F4EPU to 3B8FA, Martin M1): its sound (« _r2.wav », the IQ
 * kept heard at the end's dial, 145 s for a 114 s picture) decoded as before and as now, each judged against the
 * live picture. Probe: read from ~/.satme/sstv (or SATME_SSTV_DIR), skipped without it; nothing written there.
 */
class RepriseIqReelTest {

    @Test
    fun reprise_130534Z() {
        val dir = (System.getenv("SATME_SSTV_DIR") ?: (System.getProperty("user.home") + "/.satme/sstv")).let(::File)
        val base = "SatMe_SSTV_QO-100_20261227_130534Z_MartinM1"
        val wav = File(dir, base + "_r2.wav"); val png = File(dir, "$base.png")
        assumeTrue("son de la reprise absent", wav.isFile && png.isFile)
        val (pcm, rate) = SstvSon.litWav(wav)!!
        val m = SstvMode.byName("Martin M1")!!
        val img = ImageIO.read(png)
        val pd = IntArray(img.width * img.height).also { img.getRGB(0, 0, img.width, img.height, it, 0, img.width) }
        val direct = ClassementSstv.analyse(pd, img.width, img.height, m.height, true)
        fun dit(nom: String, r: RedecodageSstv.Resultat?) {
            if (r == null) { println("$nom : rien"); return }
            val px = SstvNettoyage.nettoie(r.pixels, m.width, m.height, r.lignes).copyOf(m.width * r.lignes.coerceIn(1, m.height))
            val a = ClassementSstv.analyse(px, m.width, r.lignes.coerceIn(1, m.height), m.height, r.complete)
            println(String.format(java.util.Locale.US, "%s : début %.1f s, en-tête %s, %d lignes, horloge %.0f ppm, accord %.0f Hz, note %d (direct %d) → %s",
                nom, (r.debuts.firstOrNull() ?: 0.0) / rate, r.entete, r.lignes, r.derivePpm, r.ecartHz, a.note, direct.note,
                VerdictReprise.juge(direct, a) ?: "gardée"))
        }
        // As before: the whole sound, the clock searched ±4000 ppm, the tones ±150 Hz.
        dit("avant", RedecodageSstv.decode(pcm, rate, m, RedecodageSstv.optionsPour(0.0, 0.0)))
        // As now: the live picture's row 0 is about its length (and the decoder's last lines) before the sound's end.
        val l0 = pcm.size - (m.frameSeconds + 1.5) * rate
        val coupe = (l0 - 3.5 * rate).toInt().coerceAtLeast(0)
        val p = pcm.copyOfRange(coupe, pcm.size)
        dit("maintenant", RedecodageSstv.decode(p, rate, m, RedecodageSstv.optionsPour(0.0, 0.0, 150.0, 50.0, l0 - coupe)))
    }
}

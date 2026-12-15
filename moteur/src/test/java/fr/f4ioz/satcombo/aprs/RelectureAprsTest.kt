/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.aprs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

/** A recording read again for APRS: the frames found, their place, and which of them the log lacks. */
class RelectureAprsTest {

    private val rate = 24_000
    private fun trame(src: String, texte: String) = Trame(Adresse("APRS"), Adresse(src), listOf(Adresse("ARISS")), texte.toByteArray(Charsets.ISO_8859_1))
    private fun octets(pcm: ShortArray) = ByteArray(pcm.size * 2).also { b -> pcm.forEachIndexed { i, s -> b[2 * i] = s.toByte(); b[2 * i + 1] = (s.toInt() shr 8).toByte() } }

    /** Two frames, the second 8 s after the first, with silence around. */
    private fun son(): ShortArray {
        val a = Afsk.module(listOf(Ax25.encode(trame("F4AAA", ">un"))), rate)
        val b = Afsk.module(listOf(Ax25.encode(trame("F4BBB", ">deux"))), rate)
        val s = ShortArray(rate * 12)
        a.copyInto(s, rate * 1); b.copyInto(s, rate * 9)
        return s
    }

    @Test fun `les trames d un enregistrement sont retrouvees a leur place`() {
        val l = RelectureAprs.relit(ByteArrayInputStream(octets(son())), rate)
        assertEquals(listOf("F4AAA", "F4BBB"), l.map { it.trame.source.indicatif })
        assertTrue(l[0].dansMs.toString(), l[0].dansMs in 1_000..3_000)
        assertTrue(l[1].dansMs.toString(), l[1].dansMs in 9_000..11_000)
    }

    @Test fun `un nombre impair d octets par bloc ne decale pas les echantillons`() {
        val b = octets(son())
        val flux = object : java.io.InputStream() {
            var i = 0
            override fun read(): Int = if (i < b.size) b[i++].toInt() and 0xFF else -1
            override fun read(d: ByteArray, off: Int, len: Int): Int { if (i >= b.size) return -1; val n = minOf(len, 1001, b.size - i); b.copyInto(d, off, i, i + n); i += n; return n }
        }
        assertEquals(2, RelectureAprs.relit(flux, rate).size)
    }

    @Test fun `seules les trames absentes du carnet de trames sont nouvelles`() {
        val l = RelectureAprs.relit(ByteArrayInputStream(octets(son())), rate)
        val debut = 1_795_000_000_000L
        // The first was heard live (logged a few seconds off the recording's clock), the second never was.
        val n = RelectureAprs.nouvelles(l, debut, listOf(trame("F4AAA", ">un") to debut + l[0].dansMs + 4_000))
        assertEquals(listOf("F4BBB"), n.map { it.trame.source.indicatif })
        // The same frame heard an hour earlier is another reception: it does not hide this one.
        assertEquals(2, RelectureAprs.nouvelles(l, debut, listOf(trame("F4AAA", ">un") to debut - 3_600_000)).size)
    }

    @Test fun `la porteuse se voit pendant une trame et pas dans le bruit ni le silence`() {
        val son = son()
        val bruit = java.util.Random(7)
        // White noise as loud as the tones over the whole recording but the frames' own places.
        val bruite = ShortArray(son.size) { i -> if (son[i].toInt() != 0) son[i] else (bruit.nextGaussian() * 5000).toInt().coerceIn(-32000, 32000).toShort() }
        for ((nom, s) in listOf("silence" to son, "bruit" to bruite)) {
            val occ = RelectureAprs.Occupation()
            val l = RelectureAprs.relit(ByteArrayInputStream(octets(s)), rate, occupation = occ)
            assertEquals(nom, 2, l.size)
            // Each frame is inside a span of carrier; outside the frames the detector stays quiet nearly all the time.
            for (t in l) assertTrue(nom + " " + t.dansMs, occ.plages.any { p -> p[0] <= t.dansMs - 100 && p[1] >= t.dansMs - 100 })
            val trames = l.size * 1200L
            assertTrue(nom + " occupé " + occ.occupeMs + " ms", occ.occupeMs < trames + 600)
        }
    }

    /** On demand: SATME_APRS_RELIT=dir (recordings) SATME_APRS_SORTIE=file: what a second reading finds, file by file. */
    @Test fun `mesure sur de vrais enregistrements`() {
        val dir = System.getenv("SATME_APRS_RELIT") ?: return
        val sortie = File(System.getenv("SATME_APRS_SORTIE") ?: return)
        val sb = StringBuilder()
        File(dir).listFiles { f -> f.name.matches(Regex(System.getenv("SATME_APRS_MOTIF") ?: ".*\\.wav")) }!!.sortedBy { it.name }.forEach { f ->
            runCatching {
                val ais = javax.sound.sampled.AudioSystem.getAudioInputStream(f)
                val r = ais.format.sampleRate.toInt()
                val occ = RelectureAprs.Occupation()
                val l = ais.use { RelectureAprs.relit(it, r, occupation = occ) }
                // Carrier detect: its share of the time, its spans, and whether each frame found lay inside one (it ends at dansMs).
                val couvertes = l.count { t -> occ.plages.any { p -> p[0] <= t.dansMs - 150 && p[1] >= t.dansMs - 150 } }
                sb.append("#occ\t").append(f.name).append('\t').append(occ.occupeMs).append('\t').append(occ.totalMs).append('\t').append(occ.plages.size)
                    .append('\t').append(couvertes).append('/').append(l.size).append('\t').append(occ.plages.count { it[1] - it[0] < 200 }).append('\n')
                if (l.isNotEmpty()) sb.append(f.name).append('\t').append(l.size).append('\t').append(l.joinToString(" | ") { (it.dansMs / 1000).toString() + "s " + it.trame.tnc2() + (it.marque?.let { m -> " [" + m + "]" } ?: "") }).append('\n')
                else sb.append(f.name).append("\t0\n")
            }.onFailure { sb.append(f.name).append("\tERREUR ").append(it.message).append('\n') }
        }
        sortie.writeText(sb.toString())
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

import fr.f4ioz.satcombo.sdr.Dsp
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream

/**
 * Bench on real recordings (read only: samples, nothing executed). Folder in
 * HAMDRM_WAV, else ~/lecture-autres/hamdrm-donnees/youtube; skipped when
 * absent. Prints, per file and per minute: mode, frequency, SNR, FAC blocks
 * with a good CRC, the fields read.
 */
class HamDrmBancTest {

    private fun dossier(): File {
        val v = System.getenv("HAMDRM_WAV")
        return if (!v.isNullOrBlank()) File(v) else File(System.getProperty("user.home"), "lecture-autres/hamdrm-donnees/youtube")
    }

    @Test fun `banc HamDRM sur les enregistrements`() {
        val d = dossier()
        val tous = listOf("bRqvrdQeC8Q.wav", "Y_c8Q-PmE04.wav", "F7afTzP45Mc.wav")
        val noms = System.getenv("HAMDRM_FICHIERS")?.split(',')?.filter { it.isNotBlank() } ?: tous
        assumeTrue(noms.any { File(d, it).isFile })
        val bons = HashMap<String, Int>()
        val complets = HashMap<String, Int>()
        System.getenv("HAMDRM_LISSAGE")?.let { RecepteurHamDrm.lissageTemps = it.toInt() }
        System.getenv("HAMDRM_ITER")?.let { RecepteurHamDrm.iterationsMsd = it.toInt() }
        System.getenv("HAMDRM_BRUIT")?.let { RecepteurHamDrm.ponderationBruit = it == "1" }
        for (nom in noms) {
            val f = File(d, nom)
            if (!f.isFile) continue
            val t0 = System.nanoTime()
            val son = lit12k(f) ?: continue
            // Through the stream receiver, fed one second at a time (as a sound card would).
            val flux = FluxHamDrm(12000, (System.getenv("HAMDRM_FENETRE") ?: "40").toInt(), (System.getenv("HAMDRM_PAS") ?: "30").toInt())
            var i = 0
            while (i < son.size) { flux.ajoute(son.copyOfRange(i, minOf(son.size, i + 12000))); i += 12000 }
            flux.termine()
            var total = 0; var trames = 0
            for (w in flux.fenetres) {
                val r = w.analyse
                total += r.facBons; trames += r.trames
                println("HAMDRM %-18s %5.0f s  mode %s (garde %.2f)  DC %.1f Hz  occ %d  SNR %s  FAC %d/%d  « %s »  MSC %s : %d bons sur %d nouveaux, TEB avant Viterbi %.3f".format(
                    nom, w.debutS, r.mode ?: "-", r.correlation, r.dcHz, r.occupation,
                    if (r.snrDb.isNaN()) "-" else "%.1f dB".format(r.snrDb), r.facBons, r.trames, r.indicatif,
                    r.reglage?.texte ?: "-", w.nouveauxBons, w.nouvellesTrames, r.tebAvantViterbi))
            }
            val mot = flux.mot
            println("HAMDRM %s : FAC bons %d sur %d trames, paquets MSC %d/%d au CRC bon, groupes MOT %d (rejetés %d), objets %d (%.0f s de calcul)".format(
                nom, total, trames, flux.paquetsBons, flux.paquets, mot.groupesBons, mot.groupesRejetes, mot.objets.size, (System.nanoTime() - t0) / 1e9))
            complets[nom] = sauve(nom, flux)
            bons[nom] = total
        }
        for (n in tous.take(2)) bons[n]?.let { assertTrue("$n : $it FAC", it >= 100) }
        // Criterion of lot 2: a whole picture from each of the two clean recordings.
        for (n in tous.take(2)) complets[n]?.let { assertTrue("$n : aucune image complète", it >= 1) }
    }

    /** Every object: its file (after Reed-Solomon if any) and a JSON, in images-decodees/. Returns the whole pictures. */
    private fun sauve(wav: String, flux: FluxHamDrm): Int {
        val dir = File(System.getProperty("user.home"), "lecture-autres/hamdrm-donnees/images-decodees")
        dir.mkdirs()
        var complets = 0
        for (o in flux.mot.objets.values) {
            val f = FichierRecu.de(o, flux.reglage, "%s +%.1f s".format(wav, o.premierS))
            println("HAMDRM   objet %5d « %s » corps %d o (en-tête %s), segments %d/%d%s, répétitions %d, %.0f-%.0f s, de « %s »%s".format(
                o.transportId, o.nom, o.tailleCorps, if (o.enTeteRecu) "oui" else "non", o.recus, o.attendus,
                if (o.total > 0) "" else " (dernier non vu)", o.repetitions, o.premierS, o.dernierS, o.indicatif,
                if (f == null) "" else " → ${f.nom} ${f.format} ${f.octets.size} o" + (f.rs?.let { r -> " RS ${r.convention} corrigés ${r.motsCorriges} échecs ${r.motsEchoues}" } ?: "")))
            // Only what can be shown: a picture whose Reed-Solomon words all came back, or a whole plain file.
            if (f == null || f.format == FormatImage.AUTRE) continue
            val entier = if (f.rs != null) f.rs.motsEchoues == 0 && o.enTeteRecu else o.complet
            if (entier) complets++
            val base = wav.substringBeforeLast('.') + "-" + o.transportId + "-" + f.nom.replace(Regex("[^A-Za-z0-9._-]"), "_")
            File(dir, base).writeBytes(f.octets)
            File(dir, "$base.json").writeText(f.json())
            if (f.format == FormatImage.JPEG) {
                val img = runCatching { javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(f.octets)) }.getOrNull()
                println("HAMDRM     JPEG lu par ImageIO : " + (img?.let { "${it.width}x${it.height}" } ?: "non"))
            }
        }
        return complets
    }

    /** RIFF PCM 16 bits, any channel count, mixed to mono and brought to 12 kHz as it is read. */
    internal fun lit12k(f: File): FloatArray? {
        DataInputStream(BufferedInputStream(FileInputStream(f), 1 shl 20)).use { s ->
            fun u32(): Long { val b = ByteArray(4); s.readFully(b); return (b[0].toLong() and 0xFF) or ((b[1].toLong() and 0xFF) shl 8) or ((b[2].toLong() and 0xFF) shl 16) or ((b[3].toLong() and 0xFF) shl 24) }
            fun u16(): Int { val b = ByteArray(2); s.readFully(b); return (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) }
            val id = ByteArray(4); s.readFully(id); if (String(id) != "RIFF") return null
            u32(); s.readFully(id); if (String(id) != "WAVE") return null
            var canaux = 1; var fe = 0; var bits = 16
            while (true) {
                s.readFully(id); val taille = u32()
                when (String(id)) {
                    "fmt " -> {
                        val fmt = u16(); canaux = u16(); fe = u32().toInt(); u32(); u16(); bits = u16()
                        if (fmt != 1 && fmt != 0xFFFE || bits != 16) return null
                        s.skipBytes((taille - 16).toInt())
                    }
                    "data" -> break
                    else -> s.skipBytes(((taille + 1) / 2 * 2).toInt())
                }
            }
            require(fe % 12000 == 0) { "fréquence $fe" }
            val r = fe / 12000
            val h = Dsp.lowPass(if (r > 1) 127 else 1, 3200.0, fe.toDouble())
            val hist = FloatArray(h.size)
            var pos = 0; var n = 0L
            val out = ArrayList<FloatArray>(); var cur = FloatArray(1 shl 20); var c = 0
            val buf = ByteArray(canaux * 2 * 4096)
            try {
                while (true) {
                    val lu = s.readNBytes(buf, 0, buf.size); if (lu <= 0) break
                    var i = 0
                    while (i + canaux * 2 <= lu) {
                        var m = 0f
                        for (ch in 0 until canaux) { m += ((buf[i] .toInt() and 0xFF) or (buf[i + 1].toInt() shl 8)).toShort() / 32768f; i += 2 }
                        hist[pos] = m / canaux; pos = (pos + 1) % h.size; n++
                        if (n % r == 0L) {
                            var acc = 0f
                            for (j in h.indices) acc += h[j] * hist[(pos + j) % h.size]
                            cur[c++] = acc
                            if (c == cur.size) { out += cur; cur = FloatArray(1 shl 20); c = 0 }
                        }
                    }
                }
            } catch (_: EOFException) {}
            val total = out.sumOf { it.size } + c
            val res = FloatArray(total); var o = 0
            for (a in out) { a.copyInto(res, o); o += a.size }
            cur.copyInto(res, o, 0, c)
            return res
        }
    }
}

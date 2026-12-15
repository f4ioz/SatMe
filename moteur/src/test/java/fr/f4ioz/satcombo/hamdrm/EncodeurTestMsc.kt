/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.hamdrm

import fr.f4ioz.satcombo.aprs.Gf256

/**
 * TEST ONLY: the sending side of the MSC, MOT and .rsN layers, to check the
 * receiver in closed loop. Lives in src/test, never part of the application,
 * no route to any transmitter. Like the test modulator, it shares the
 * receiver's reading of the format: the real recordings are the proof.
 */
object EncodeurTestMsc {

    /** The N_MUX cells (re, im) of one multiplex frame carrying [octets] (padded with zeros). */
    fun trame(d: MscHamDrm, octets: ByteArray): Pair<FloatArray, FloatArray> = d.code(octets)

    /** Cell interleaving over the frames (§7.6): sent frame n, position i = cell Π(i) of frame n − Γ(i). */
    fun entrelace(d: MscHamDrm, trames: List<Pair<FloatArray, FloatArray>>): List<Pair<FloatArray, FloatArray>> =
        trames.indices.map { n ->
            val re = FloatArray(d.nMux); val im = FloatArray(d.nMux)
            for (i in 0 until d.nMux) {
                val src = n - d.retard(i)
                if (src >= 0) { re[i] = trames[src].first[d.permCellules[i]]; im[i] = trames[src].second[d.permCellules[i]] }
            }
            re to im
        }

    /** One packet filling a frame of [taille] bytes: header (first, last, PPI), length, data, padding, CRC. */
    fun paquet(taille: Int, donnees: ByteArray, continuite: Int): ByteArray {
        require(donnees.size <= taille - 4)
        val p = ByteArray(taille)
        p[0] = (0x80 or 0x40 or 0x08 or (continuite and 7)).toByte()
        p[1] = donnees.size.toByte()
        donnees.copyInto(p, 2)
        val c = CodageDrm.crc16(p, 0, taille - 2)
        p[taille - 2] = (c shr 8).toByte(); p[taille - 1] = c.toByte()
        return p
    }

    /** An MSC data group with CRC, session header and transport id (MOT header: type 3, body: type 4). */
    fun groupe(type: Int, transportId: Int, numero: Int, dernier: Boolean, segment: ByteArray): ByteArray {
        val b = java.io.ByteArrayOutputStream()
        b.write(0x40 or 0x20 or 0x10 or type); b.write(0)
        b.write((if (dernier) 0x80 else 0) or (numero shr 8)); b.write(numero and 0xFF)
        b.write(0x12); b.write(transportId shr 8); b.write(transportId and 0xFF)
        b.write(segment.size shr 8); b.write(segment.size and 0xFF)
        b.write(segment)
        val g = b.toByteArray()
        val c = CodageDrm.crc16(g + byteArrayOf(0, 0), 0, g.size)
        return g + byteArrayOf((c shr 8).toByte(), c.toByte())
    }

    /** MOT header core + ContentName. */
    fun enTete(tailleCorps: Int, nom: String): ByteArray {
        val n = nom.toByteArray(Charsets.ISO_8859_1)
        val b = java.io.ByteArrayOutputStream()
        b.write(tailleCorps shr 20); b.write(tailleCorps shr 12); b.write(tailleCorps shr 4)
        val tailleEnTete = 7 + 2 + 1 + n.size
        b.write(((tailleCorps and 0xF) shl 4) or (tailleEnTete shr 9)); b.write(tailleEnTete shr 1)
        b.write(((tailleEnTete and 1) shl 7) or (2 shl 1)); b.write(0)   // content type 2 (image)
        b.write(0xC0 or 0x0C); b.write(n.size + 1); b.write(0); b.write(n)
        return b.toByteArray()
    }

    /** A .rsN container of [fichier] (K data bytes per word, "data first" layout), sent column by column. */
    fun conteneurRs(fichier: ByteArray, extension: String, k: Int): ByteArray {
        val nk = 255 - k
        val nMots = (fichier.size + 7 + k - 1) / k
        val plat = ByteArray(nMots * k)
        plat[0] = (k - fichier.size % k).toByte(); plat[1] = (nMots and 0xFF).toByte(); plat[2] = (nMots shr 8).toByte()
        extension.toByteArray().copyInto(plat, 3, 0, 3)
        fichier.copyInto(plat, 7)
        // Generator g(x) = Π (x + α^i), i = 1..nk, coefficients low degree first.
        var g = intArrayOf(1)
        for (i in 1..nk) {
            val q = IntArray(g.size + 1)
            for (j in g.indices) { q[j + 1] = q[j + 1] xor g[j]; q[j] = q[j] xor Gf256.mul(g[j], Gf256.alpha(i)) }
            g = q
        }
        val mots = Array(nMots) { m ->
            // c(x) = d(x)·x^nk + (d(x)·x^nk mod g): data byte j is x^(nk+j), parity byte j is x^j.
            val r = IntArray(255)
            for (j in 0 until k) r[nk + j] = plat[m * k + j].toInt() and 0xFF
            for (deg in 254 downTo nk) {
                val c = r[deg]; if (c == 0) continue
                for (j in g.indices) r[deg - nk + j] = r[deg - nk + j] xor Gf256.mul(c, g[j])
            }
            IntArray(255) { j -> if (j < k) plat[m * k + j].toInt() and 0xFF else r[j - k] }
        }
        return ByteArray(nMots * 255) { t -> mots[t % nMots][t / nMots].toByte() }
    }

    /**
     * The frames (bytes) of a whole transmission of [fichier] named [nom]:
     * the MOT header, then the body in segments of what one packet holds.
     */
    fun transmission(d: MscHamDrm, nom: String, corps: ByteArray, transportId: Int): List<ByteArray> {
        val utile = d.octetsParTrame - 4 - 11
        val res = ArrayList<ByteArray>()
        var ci = 0
        res += paquet(d.octetsParTrame, groupe(3, transportId, 0, true, enTete(corps.size, nom)), ci++)
        val n = (corps.size + utile - 1) / utile
        for (s in 0 until n) {
            val seg = corps.copyOfRange(s * utile, minOf(corps.size, (s + 1) * utile))
            res += paquet(d.octetsParTrame, groupe(4, transportId, s, s == n - 1, seg), ci++)
        }
        return res
    }
}

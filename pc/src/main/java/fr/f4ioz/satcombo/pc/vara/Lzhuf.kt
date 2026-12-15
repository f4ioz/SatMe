/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import java.io.ByteArrayOutputStream

/**
 * LZHUF, as Winlink's B2F compresses its messages: the algorithm of Haruyasu Yoshizaki and Haruhiko Okumura (LZSS with an
 * adaptive Huffman code, 1988, public domain), with the sizes FBB and Winlink use (a 2048-byte window, matches of 3 to 60
 * bytes), written again here from the algorithm's description. Read to understand, not copied: the Go package `lzhuf` of
 * wl2k-go (github.com/la5nta/wl2k-go, MIT licence, used by the client Pat), whose test vectors are this file's tests,
 * and F6FBB's protocol page (www.f6fbb.org/protocole.html).
 *
 * The B2 form ([compresse], [decompresse]): a CRC-16 (CCITT, polynomial 0x1021, initial 0, the « XMODEM » kind) of what
 * follows, low byte first; the size of the text, 4 bytes, low byte first; then the code.
 */
object Lzhuf {
    private const val N = 2048
    private const val F = 60
    private const val SEUIL = 2
    private const val NIL = N
    private const val N_CHAR = 256 - SEUIL + F
    private const val T = N_CHAR * 2 - 1
    private const val R = T - 1
    private const val MAX_FREQ = 0x8000

    /** The upper 6 bits of a position: the length and the code of their prefix (Okumura's tables). */
    private val P_LEN = IntArray(64) { i -> when { i < 1 -> 3; i < 4 -> 4; i < 12 -> 5; i < 24 -> 6; i < 48 -> 7; else -> 8 } }
    private val P_CODE = IntArray(64).also { c ->
        // Each prefix follows the previous one (a canonical code): 0x00, 0x20, 0x30, 0x40, 0x50, 0x58…, 0xFF.
        var v = 0
        for (i in 0 until 64) { c[i] = v; if (i < 63) v += 1 shl (8 - P_LEN[i]) }
    }
    /** The reverse: a byte read → which prefix, of what length. */
    private val D_CODE = IntArray(256); private val D_LEN = IntArray(256)
    init { for (i in 0 until 64) for (k in 0 until (1 shl (8 - P_LEN[i]))) { D_CODE[P_CODE[i] + k] = i; D_LEN[P_CODE[i] + k] = P_LEN[i] } }

    /** The adaptive Huffman tree, the same on both sides. */
    private class Arbre {
        val freq = IntArray(T + 1); val prnt = IntArray(T + N_CHAR); val son = IntArray(T)
        init {
            for (i in 0 until N_CHAR) { freq[i] = 1; son[i] = i + T; prnt[i + T] = i }
            var i = 0; var j = N_CHAR
            while (j <= R) { freq[j] = freq[i] + freq[i + 1]; son[j] = i; prnt[i] = j; prnt[i + 1] = j; i += 2; j++ }
            freq[T] = 0xffff; prnt[R] = 0
        }

        private fun reconstruit() {
            var j = 0
            for (i in 0 until T) if (son[i] >= T) { freq[j] = (freq[i] + 1) / 2; son[j] = son[i]; j++ }
            var i = 0; j = N_CHAR
            while (j < T) {
                val f = freq[i] + freq[i + 1]; freq[j] = f
                var k = j - 1; while (f < freq[k]) k--; k++
                System.arraycopy(freq, k, freq, k + 1, j - k); freq[k] = f
                System.arraycopy(son, k, son, k + 1, j - k); son[k] = i
                i += 2; j++
            }
            for (x in 0 until T) { val k = son[x]; if (k >= T) prnt[k] = x else { prnt[k] = x; prnt[k + 1] = x } }
        }

        fun majour(c0: Int) {
            if (freq[R] == MAX_FREQ) reconstruit()
            var c = prnt[c0 + T]
            do {
                val k = ++freq[c]
                var l = c + 1
                if (k > freq[l]) {
                    while (k > freq[++l]) {}
                    l--
                    freq[c] = freq[l]; freq[l] = k
                    val i = son[c]; prnt[i] = l; if (i < T) prnt[i + 1] = l
                    val j = son[l]; son[l] = i
                    prnt[j] = c; if (j < T) prnt[j + 1] = c
                    son[c] = j
                    c = l
                }
                c = prnt[c]
            } while (c != 0)
        }
    }

    // ------------------------------------------------------------------ compressing

    private class Codeur {
        val sortie = ByteArrayOutputStream()
        private var tampon = 0; private var n = 0
        /** The [l] upper bits of the 16-bit [c]. */
        fun met(l: Int, c: Int) {
            tampon = (tampon or (c ushr n)) and 0xffff
            n += l
            if (n >= 8) {
                sortie.write(tampon ushr 8)
                n -= 8
                if (n >= 8) { sortie.write(tampon and 0xff); n -= 8; tampon = (c shl (l - n)) and 0xffff }
                else tampon = (tampon shl 8) and 0xffff
            }
        }
        fun fin() { if (n > 0) sortie.write(tampon ushr 8) }
    }

    /** [texte] → the bare code (no CRC, no size). */
    private fun code(texte: ByteArray): ByteArray {
        val arbre = Arbre(); val out = Codeur()
        val buf = IntArray(N + F - 1)
        val lson = IntArray(N + 1); val rson = IntArray(N + 257); val dad = IntArray(N + 1)
        for (i in N + 1..N + 256) rson[i] = NIL
        for (i in 0 until N) dad[i] = NIL
        var matchPos = 0; var matchLen = 0

        fun insere(r: Int) {
            var cmp = 1; var p = N + 1 + buf[r]
            rson[r] = NIL; lson[r] = NIL; matchLen = 0
            while (true) {
                if (cmp >= 0) { if (rson[p] != NIL) p = rson[p] else { rson[p] = r; dad[r] = p; return } }
                else { if (lson[p] != NIL) p = lson[p] else { lson[p] = r; dad[r] = p; return } }
                var i = 1
                while (i < F) { cmp = buf[r + i] - buf[p + i]; if (cmp != 0) break; i++ }
                if (i > SEUIL) {
                    if (i > matchLen) { matchPos = ((r - p) and (N - 1)) - 1; matchLen = i; if (matchLen >= F) break }
                    if (i == matchLen) { val c = ((r - p) and (N - 1)) - 1; if (c < matchPos) matchPos = c }
                }
            }
            dad[r] = dad[p]; lson[r] = lson[p]; rson[r] = rson[p]
            dad[lson[p]] = r; dad[rson[p]] = r
            if (rson[dad[p]] == p) rson[dad[p]] = r else lson[dad[p]] = r
            dad[p] = NIL
        }
        fun retire(p: Int) {
            if (dad[p] == NIL) return
            var q: Int
            if (rson[p] == NIL) q = lson[p]
            else if (lson[p] == NIL) q = rson[p]
            else {
                q = lson[p]
                if (rson[q] != NIL) {
                    do { q = rson[q] } while (rson[q] != NIL)
                    rson[dad[q]] = lson[q]; dad[lson[q]] = dad[q]
                    lson[q] = lson[p]; dad[lson[p]] = q
                }
                rson[q] = rson[p]; dad[rson[p]] = q
            }
            dad[q] = dad[p]
            if (rson[dad[p]] == p) rson[dad[p]] = q else lson[dad[p]] = q
            dad[p] = NIL
        }
        fun caractere(c: Int) {
            var i = 0; var j = 0; var k = arbre.prnt[c + T]
            do { i = i ushr 1; if (k and 1 != 0) i += 0x8000; j++; k = arbre.prnt[k] } while (k != R)
            out.met(j, i)
            arbre.majour(c)
        }
        fun position(c: Int) { val i = c ushr 6; out.met(P_LEN[i], P_CODE[i] shl 8); out.met(6, (c and 0x3f) shl 10) }

        if (texte.isEmpty()) return ByteArray(0)
        var lu = 0
        var s = 0; var r = N - F
        for (i in s until r) buf[i] = ' '.code
        var len = 0
        while (len < F && lu < texte.size) { buf[r + len] = texte[lu++].toInt() and 0xff; len++ }
        for (i in 1..F) insere(r - i)
        insere(r)
        do {
            if (matchLen > len) matchLen = len
            if (matchLen <= SEUIL) { matchLen = 1; caractere(buf[r]) }
            else { caractere(255 - SEUIL + matchLen); position(matchPos) }
            val dernier = matchLen
            var i = 0
            while (i < dernier && lu < texte.size) {
                val c = texte[lu++].toInt() and 0xff
                retire(s); buf[s] = c
                if (s < F - 1) buf[s + N] = c
                s = (s + 1) and (N - 1); r = (r + 1) and (N - 1)
                insere(r)
                i++
            }
            while (i++ < dernier) {
                retire(s); s = (s + 1) and (N - 1); r = (r + 1) and (N - 1)
                if (--len != 0) insere(r)
            }
        } while (len > 0)
        out.fin()
        return out.sortie.toByteArray()
    }

    // ------------------------------------------------------------------ expanding

    private fun decode(code: ByteArray, de: Int, taille: Int): ByteArray {
        val arbre = Arbre()
        var pos = de; var bits = 0; var nb = 0
        fun bit(): Int {
            if (nb == 0) { bits = if (pos < code.size) code[pos].toInt() and 0xff else 0; pos++; nb = 8 }
            nb--; return (bits ushr nb) and 1
        }
        fun octet(): Int { var v = 0; repeat(8) { v = (v shl 1) or bit() }; return v }
        fun caractere(): Int {
            var c = arbre.son[R]
            while (c < T) c = arbre.son[c + bit()]
            c -= T; arbre.majour(c); return c
        }
        fun position(): Int {
            var i = octet(); val c = D_CODE[i] shl 6
            var j = D_LEN[i] - 2
            while (j-- > 0) i = (i shl 1) + bit()
            return c or (i and 0x3f)
        }
        val buf = IntArray(N) { if (it < N - F) ' '.code else 0 }
        var r = N - F
        val out = ByteArray(taille); var n = 0
        while (n < taille) {
            if (pos > code.size + 8) throw IllegalArgumentException("code LZHUF tronqué")
            val c = caractere()
            if (c < 256) { out[n++] = c.toByte(); buf[r] = c; r = (r + 1) and (N - 1) }
            else {
                val i = (r - position() - 1) and (N - 1)
                val j = c - 255 + SEUIL
                for (k in 0 until j) { if (n >= taille) break; val x = buf[(i + k) and (N - 1)]; out[n++] = x.toByte(); buf[r] = x; r = (r + 1) and (N - 1) }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ the B2 form

    /** CRC-16, polynomial 0x1021, initial 0 (« XMODEM »). */
    fun crc16(b: ByteArray, de: Int = 0, a: Int = b.size): Int {
        var crc = 0
        for (x in de until a) {
            crc = crc xor ((b[x].toInt() and 0xff) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) ((crc shl 1) xor 0x1021) and 0xffff else (crc shl 1) and 0xffff }
        }
        return crc
    }

    /** [texte] in B2's compressed form: CRC-16, size, code. */
    fun compresse(texte: ByteArray): ByteArray {
        val c = code(texte)
        val corps = ByteArray(4 + c.size)
        for (k in 0 until 4) corps[k] = (texte.size ushr (8 * k)).toByte()
        System.arraycopy(c, 0, corps, 4, c.size)
        val crc = crc16(corps)
        return byteArrayOf(crc.toByte(), (crc ushr 8).toByte()) + corps
    }

    /** B2's compressed form → the text; an exception when the CRC or the size is wrong. */
    fun decompresse(b: ByteArray, max: Int = 4 * 1024 * 1024): ByteArray {
        require(b.size >= 6) { "message compressé trop court" }
        val crc = (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)
        require(crc16(b, 2) == crc) { "contrôle CRC faux : message abîmé" }
        var taille = 0L
        for (k in 0 until 4) taille = taille or ((b[2 + k].toLong() and 0xff) shl (8 * k))
        require(taille in 0..max.toLong()) { "taille annoncée impossible ($taille octets)" }
        return decode(b, 6, taille.toInt())
    }
}

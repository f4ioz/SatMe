/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc.vara

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** LZHUF in B2's form: the vectors of wl2k-go's lzhuf_test.go (MIT, github.com/la5nta/wl2k-go), and round trips. */
class LzhufTest {
    private fun hex(s: String) = s.split(' ').filter { it.isNotEmpty() }.map { it.toInt(16).toByte() }.toByteArray()
    private val vecteurs = listOf(
        "\n" to "0e 8f 01 00 00 00 cb 00",
        "foo" to "b6 47 03 00 00 00 f9 7e f1 00",
        "bar" to "c7 ef 03 00 00 00 f7 7b 7f c0",
        "The quick brown fox jumps over the lazy dog\r\nThe quick brown fox jumps over the lazy dog" to
            "76 25 58 00 00 00 f0 7d 3e 3a cf e8 0f d7 df f7 c2 f7 7f bf 60 7f ab 7f 2b a0 4b 7f 6c 0f cf f3 ff 55 60 2c 3b ba 80 23 03 df 8f 68 30 2d 3f 0a ff 3c ce 5b f2 2c",
    )

    @Test fun `les vecteurs connus se compressent a l octet pres`() {
        for ((t, h) in vecteurs) assertArrayEquals(t, hex(h), Lzhuf.compresse(t.toByteArray(Charsets.ISO_8859_1)))
    }

    @Test fun `les vecteurs connus se decompressent`() {
        for ((t, h) in vecteurs) assertEquals(t, String(Lzhuf.decompresse(hex(h)), Charsets.ISO_8859_1))
    }

    @Test fun `aller-retour sur des textes et des octets quelconques`() {
        val r = java.util.Random(42)
        val textes = listOf(ByteArray(0), ByteArray(1) { 65 }, ByteArray(5_000) { 32 }, ByteArray(70_000) { r.nextInt(256).toByte() },
            ("Bonjour de F4IOZ par QO-100. ".repeat(400)).toByteArray(), ByteArray(20_000) { (it % 17 + it / 900).toByte() })
        for (t in textes) assertArrayEquals(t, Lzhuf.decompresse(Lzhuf.compresse(t)))
        // Text compresses.
        assertTrue(Lzhuf.compresse(textes[4]).size < textes[4].size / 5)
    }

    @Test fun `un message abime est refuse`() {
        val c = Lzhuf.compresse("message de test".toByteArray()); c[c.size - 1] = (c[c.size - 1] + 1).toByte()
        assertTrue(runCatching { Lzhuf.decompresse(c) }.exceptionOrNull()!!.message!!.contains("CRC"))
    }
}

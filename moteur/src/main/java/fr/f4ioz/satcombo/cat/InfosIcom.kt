/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cat

/**
 * The receiver settings of an Icom (IC-9700's CI-V reference guide) that can be **read**, one question each
 * ([LECTEURS]), for a slow rotation: the CW pitch, the filter's width and shape, the twin passband tuning, the
 * preamp and attenuator, the AGC, the noise reduction and blanker, the notches, the squelch, the AF and RF gains,
 * VOX and compressor states. Read only: nothing here is ever written. A rig that refuses a question (NAK) or does not
 * answer simply has no such value.
 */
object InfosIcom {

    /** One question: [cmd] [sub] (−1: none), its answer decoded by [decode] (null: not understood). */
    class Lecteur(val cle: String, val cmd: Int, val sub: Int, val decode: (ByteArray) -> Any?)

    private fun bcd(b: Byte): Int { val v = b.toInt() and 0xFF; return if ((v and 0x0F) > 9 || (v shr 4) > 9) -1 else (v shr 4) * 10 + (v and 0x0F) }

    /** Two BCD bytes, 0000 to 0255 (the rig's level scale), as 0..100 %. */
    fun niveau(p: ByteArray): Int? {
        if (p.size < 2) return null
        val a = bcd(p[0]); val b = bcd(p[1])
        if (a < 0 || b < 0) return null
        val v = a * 100 + b
        return if (v in 0..255) v else null
    }
    private fun pct(p: ByteArray): Int? = niveau(p)?.let { Math.round(it * 100f / 255f) }
    private fun bool(p: ByteArray): Boolean? = p.firstOrNull()?.let { (it.toInt() and 0xFF) != 0 }

    /** CW pitch: 0000..0255 is 300..900 Hz. */
    fun noteCwHz(p: ByteArray): Int? = niveau(p)?.let { 300 + Math.round(it * 600f / 255f) }

    /**
     * The filter width of the index `1A 03` gives (00..49): SSB, CW and data 50..500 Hz by 50 (00..09) then 600..3600 Hz by
     * 100 (10..40); AM 200 Hz..10 kHz by 200 (00..49); null in FM (fixed).
     */
    fun largeurHz(indice: Int, mode: String?): Int? {
        val m = mode?.uppercase().orEmpty()
        return when {
            m.startsWith("FM") || m.startsWith("DATA-FM") -> null
            m.startsWith("AM") -> (indice + 1) * 200
            indice in 0..9 -> (indice + 1) * 50
            indice in 10..40 -> 600 + (indice - 10) * 100
            else -> null
        }
    }

    val LECTEURS: List<Lecteur> = listOf(
        Lecteur("noteCwHz", 0x14, 0x09, ::noteCwHz),
        Lecteur("largeurIndice", 0x1A, 0x03) { p -> p.firstOrNull()?.let { bcd(it) }?.takeIf { it in 0..49 } },
        Lecteur("pbtInterne", 0x14, 0x07) { p -> niveau(p) },
        Lecteur("pbtExterne", 0x14, 0x08) { p -> niveau(p) },
        Lecteur("formeFiltre", 0x16, 0x56) { p -> p.firstOrNull()?.let { if ((it.toInt() and 0xFF) == 0) "sharp" else "soft" } },
        Lecteur("preampli", 0x16, 0x02) { p -> p.firstOrNull()?.let { bcd(it) }?.takeIf { it >= 0 } },
        Lecteur("attenuateurDb", 0x11, -1) { p -> p.firstOrNull()?.let { bcd(it) }?.takeIf { it >= 0 } },
        Lecteur("agc", 0x16, 0x12) { p -> p.firstOrNull()?.let { bcd(it) }?.let { when (it) { 1 -> "fast"; 2 -> "mid"; 3 -> "slow"; else -> null } } },
        Lecteur("nr", 0x16, 0x40, ::bool),
        Lecteur("nrNiveau", 0x14, 0x06, ::pct),
        Lecteur("nb", 0x16, 0x22, ::bool),
        Lecteur("nbNiveau", 0x14, 0x12, ::pct),
        Lecteur("notchAuto", 0x16, 0x41, ::bool),
        Lecteur("notchManuel", 0x16, 0x48, ::bool),
        Lecteur("squelchNiveau", 0x14, 0x03, ::pct),
        Lecteur("squelchOuvert", 0x15, 0x01, ::bool),
        Lecteur("afGain", 0x14, 0x01, ::pct),
        Lecteur("rfGain", 0x14, 0x02, ::pct),
        Lecteur("vox", 0x16, 0x46, ::bool),
        Lecteur("compression", 0x16, 0x44, ::bool),
    )
}

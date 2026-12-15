/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.led

/** What the station knows, for the light strip (filled by SatMe-PC; leave out what does not apply). */
data class ContexteLed(
    val maintenantMs: Long,
    /** A rig is transmitting (any mode). */
    val emission: Boolean = false,
    /** The followed satellite's next or current pass. */
    val aosMs: Long? = null, val losMs: Long? = null,
    /** The followed satellite's elevation now; null outside its pass. */
    val elevationDeg: Double? = null,
    /** True when the followed satellite is in the sun, false in eclipse, null when unknown. */
    val auSoleil: Boolean? = null,
    /** The FT4/FT8 stations calling us now. */
    val appelants: Set<String> = emptySet(),
    /** Every country (« P:France ») and locator square (« C:JN18 ») worked so far: a key that appears is news. */
    val connus: Set<String> = emptySet(),
)

/** The effects the operator ticked, all off at first. */
data class OptionsLed(
    val emission: Boolean = false, val passage: Boolean = false, val compte: Boolean = false, val appel: Boolean = false, val nouveau: Boolean = false,
    /** The most the lamp is ever asked, % of its brightness. */
    val lumMax: Int = 60,
) {
    companion object { val NOMS = listOf("emission", "passage", "compte", "appel", "nouveau") }
}

/**
 * Chooses what the strip shows. Priority: on the air > flashes (a caller, a new country or square, the test) > the countdown before a pass >
 * the colour of the pass; nothing wanted gives null (the strip goes back to what it was). A display only: it reads the station, it never
 * acts on it.
 */
class EffetsLed {
    /** A flash lasts from the moment the lamp was given it ([debutMs], told by [flashApplique]): the lamp may take a few seconds to answer. [limiteMs]: given up if it never does. */
    private class Flash(val consigne: Consigne.Sequence, val limiteMs: Long, var debutMs: Long? = null) {
        fun finMs(): Long = debutMs?.let { it + consigne.dureeMs + 100 } ?: limiteMs
    }
    private var flash: Flash? = null
    private var appelantsAvant: Set<String>? = null
    private var connusAvant: Set<String>? = null

    @Synchronized fun essai(maintenantMs: Long, lumMax: Int) {
        val l = lumMax.coerceIn(1, 100)
        flash = Flash(Consigne.Sequence(listOf(Pas(500, 0xFFFFFF, l), Pas(500, 0xFFFFFF, 1)), 4), maintenantMs + LIMITE_MS)
    }

    /** The lamp took [c] at [maintenantMs]: if it is the flash under way, its duration starts now. */
    @Synchronized fun flashApplique(c: Consigne?, maintenantMs: Long) { flash?.let { if (it.debutMs == null && it.consigne == c) it.debutMs = maintenantMs } }

    @Synchronized fun essaiEnCours(maintenantMs: Long) = flash?.let { maintenantMs < it.finMs() } == true

    @Synchronized fun consigne(c: ContexteLed, o: OptionsLed): Consigne? {
        val t = c.maintenantMs; val lum = o.lumMax.coerceIn(1, 100)
        // Events are looked for whatever the priority, so that none is replayed later.
        val appelsAvant = appelantsAvant; val connusPrec = connusAvant
        appelantsAvant = c.appelants; connusAvant = c.connus
        if (o.appel && appelsAvant != null && (c.appelants - appelsAvant).isNotEmpty() && !c.emission) flash = Flash(flashs(0xA040FF, lum), t + LIMITE_MS)
        if (o.nouveau && connusPrec != null && (c.connus - connusPrec).isNotEmpty() && !c.emission) flash = Flash(arcEnCiel(lum), t + LIMITE_MS)
        if (o.emission && c.emission) return Consigne.Fixe(ROUGE, lum)
        flash?.let { if (t < it.finMs()) return it.consigne else flash = null }
        if (o.compte && c.aosMs != null && c.aosMs > t && c.aosMs - t <= COMPTE_MS) return pulsation(c.aosMs - t, lum)
        if (o.passage && c.elevationDeg != null) return couleurPassage(c.elevationDeg, c.auSoleil, lum)
        return null
    }

    companion object {
        const val ROUGE = 0xFF0000
        const val COMPTE_MS = 120_000L
        const val LIMITE_MS = 15_000L

        /** Three flashes of [rgb]: six state changes. */
        fun flashs(rgb: Int, lum: Int) = Consigne.Sequence(listOf(Pas(200, rgb, lum), Pas(200, rgb, 1)), 6)

        /** A turn of the colour wheel in two seconds. */
        fun arcEnCiel(lum: Int) = Consigne.Sequence((0 until 6).map { Pas(if (it % 3 == 2) 334 else 333, Yeelight.hsv(it * 60.0, 1.0, 1.0), lum) }, 6)

        /** A pulse that speeds up as the pass comes (the period is cut in steps of ten seconds: the lamp takes few orders). */
        fun pulsation(resteMs: Long, lum: Int): Consigne.Sequence {
            val palier = ((resteMs + 9_999L) / 10_000L).coerceIn(1, 12)
            val periode = (500 + (2_400 - 500) * (palier - 1) / 11).toInt()
            return Consigne.Sequence(listOf(Pas(periode / 2, 0x3399FF, lum), Pas(periode / 2, 0x3399FF, maxOf(1, lum / 8))), 0)
        }

        /**
         * The colour of the pass, from the horizon to the zenith: in the sun from orange to yellow, in eclipse a cold blue (violet at the horizon,
         * cyan at the zenith), cyan to green when unknown. The brightness grows with the elevation. Quantized (5° of hue, 5 % of light): the
         * lamp is not asked for a new colour every second.
         */
        fun couleurPassage(elevDeg: Double, auSoleil: Boolean?, lumMax: Int): Consigne.Fixe {
            val t = (elevDeg / 90.0).coerceIn(0.0, 1.0)
            val teinte = when (auSoleil) { true -> 20 + 40 * t; false -> 260 - 70 * t; null -> 140 + 40 * t }
            val h = Math.round(teinte / 5) * 5.0
            val l = (Math.round(lumMax * (0.35 + 0.65 * t) / 5) * 5).toInt().coerceIn(1, lumMax.coerceIn(1, 100))
            return Consigne.Fixe(Yeelight.hsv(h, 1.0, 1.0), l)
        }
    }
}

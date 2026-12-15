/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.horloge

import fr.f4ioz.satcombo.sstv.Gif
import java.io.ByteArrayOutputStream

/**
 * The 8×8 pictures of the little display clock: the three mascots (their colours are the site's: Gamma the blue robot, Kepler the
 * scholar satellite with its solar panels, Doppler with his headphones and his sliding waves) and a few signs. Each is two or three
 * frames; the clock plays them as an animated icon (a GIF in its ICONS folder, see [TeleverseIcones]) or, failing that, as a bitmap
 * drawn by the app itself ([bitmap]).
 */
object SpritesHorloge {
    class Sprite(val nom: String, val palette: Map<Char, Int>, val images: List<List<String>>, val delaisCs: List<Int>) {
        init { require(images.all { it.size == 8 && it.all { r -> r.length == 8 } }) { "8×8" } }
        fun pixels(i: Int): IntArray = IntArray(64) { k -> palette[images[i][k / 8][k % 8]] ?: 0 }
    }

    private val GAMMA = mapOf('.' to 0, 'B' to 0x4FC3FF, 'D' to 0x2A7FAF, 'K' to 0x0B1730, 'R' to 0xFF6FAE)
    private val KEPLER = mapOf('.' to 0, 'Y' to 0xF2B544, 'O' to 0xB07A1A, 'P' to 0x2D4FA8, 'L' to 0x8FB0FF, 'G' to 0x8C99AD, 'R' to 0xFF6FAE, 'K' to 0x0B1730)
    private val DOPPLER = mapOf('.' to 0, 'O' to 0xFF7A59, 'H' to 0x8E9AC9, 'K' to 0x14213D, 'B' to 0x4F8BFF)
    private val ALERTE = mapOf('.' to 0, 'R' to 0xFF5A5A, 'W' to 0xFFFFFF)
    private val OK = mapOf('.' to 0, 'G' to 0x3DDC84, 'W' to 0xFFFFFF)
    private val APPEL = mapOf('.' to 0, 'V' to 0xC792FF, 'W' to 0xFFFFFF)
    private val LOGO = mapOf('.' to 0, 'E' to 0x2F7BE0, 'G' to 0x3DDC84, 'W' to 0xFFFFFF, 'C' to 0x3FE0C8, 'c' to 0x1E7A70, 'd' to 0x124A44)
    private val CALENDRIER = mapOf('.' to 0, 'B' to 0x4DA3FF, 'K' to 0x14213D, 'W' to 0xE8F0F7, 'C' to 0x3FE0C8)

    /** The logo: the Earth and a satellite going round it (seven positions on the edge of the 8×8 square, a trail of three pixels behind). */
    private fun orbite(): List<List<String>> {
        val anneau = (0..7).map { 0 to it } + (1..7).map { it to 7 } + (6 downTo 0).map { 7 to it } + (6 downTo 1).map { it to 0 }
        val terre = listOf(2 to 3, 2 to 4, 3 to 2, 3 to 3, 3 to 4, 3 to 5, 4 to 2, 4 to 3, 4 to 4, 4 to 5, 5 to 3, 5 to 4)
        val terres = setOf(3 to 3, 4 to 4, 2 to 4)
        return (0 until 7).map { f ->
            val g = Array(8) { CharArray(8) { '.' } }
            for ((r, c) in terre) g[r][c] = if ((r to c) in terres) 'G' else 'E'
            val p = f * 4
            for ((k, ch) in listOf(3 to 'd', 2 to 'c', 1 to 'C', 0 to 'W')) { val (r, c) = anneau[Math.floorMod(p - k, anneau.size)]; g[r][c] = ch }
            g.map { String(it) }
        }
    }

    val TOUS: List<Sprite> = listOf(
        Sprite("satme_logo", LOGO, orbite(), List(7) { 14 }),
        Sprite("satme_gamma", GAMMA, listOf(
            listOf("...R....", "...D....", ".BBBBBB.", "BBKBBKBB", "BBKBBKBB", "BRBBBBRB", ".BBBBBB.", ".D....D."),
            listOf("...D....", "...R....", ".BBBBBB.", "BBBBBBBB", "BKKBBKKB", "BRBBBBRB", ".BBBBBB.", ".D....D.")), listOf(70, 12)),
        Sprite("satme_kepler", KEPLER, listOf(
            listOf("...R....", "...G....", "PP.YY.PP", "PPYKKYPP", "PPYKKYPP", "PP.YY.PP", "....G...", "........"),
            listOf("...K....", "...G....", "PL.YY.LP", "PPYKKYPP", "PPYKKYPP", "PL.YY.LP", "....G...", "........")), listOf(50, 50)),
        Sprite("satme_doppler", DOPPLER, listOf(
            listOf("..HHHH..", ".H.OO.H.", ".HOKKOH.", "..OKKO..", "..OOOO..", ".B....B.", "B.B..B.B", ".B....B."),
            listOf("..HHHH..", ".H.OO.H.", ".HOKKOH.", "..OKKO..", "..OOOO..", "B.B..B.B", ".B....B.", "B.B..B.B")), listOf(30, 30)),
        Sprite("satme_alerte", ALERTE, listOf(
            listOf("...RR...", "..RRRR..", "..RWWR..", ".RRWWRR.", ".RRWWRR.", "RRRRRRRR", "RRRWWRRR", "........"),
            listOf("........", "........", "........", "........", "........", "........", "........", "........")), listOf(40, 25)),
        Sprite("satme_ok", OK, listOf(
            listOf("........", ".......G", "......GG", "G....GG.", "GG..GG..", ".GGGG...", "..GG....", "........")), listOf(100)),
        Sprite("satme_appel", APPEL, listOf(
            listOf(".VVVVVV.", "VVVWWVVV", "VVVWWVVV", "VVVWWVVV", "VVVVVVVV", "VVVWWVVV", ".VVVVVV.", "..V....."),
            listOf(".VVVVVV.", "VVVVVVVV", "VVVWWVVV", "VVVWWVVV", "VVVWWVVV", "VVVVVVVV", ".VVWWVV.", "..V.....")), listOf(40, 40)),
    )

    /** The calendar of the date app (a still picture, drawn by the app: the day and the month are written beside it). */
    val CALENDRIER_IMAGE = Sprite("satme_calendrier", CALENDRIER, listOf(listOf("..K..K..", "BBBBBBBB", "BBBBBBBB", "WWWWWWWW", "WKWKWKWW", "WWWWWWWW", "WKWKWCWW", "WWWWWWWW")), listOf(100))

    private val PAR_NOM = TOUS.associateBy { it.nom }
    fun sprite(nom: String): Sprite? = PAR_NOM[nom]

    /** The sprite as an animated GIF (looping), black = pixel off. */
    fun gif(s: Sprite): ByteArray {
        val toutes = s.images.indices.flatMap { s.pixels(it).toList() }.toIntArray()
        val sortie = ByteArrayOutputStream()
        val e = Gif.Ecrivain(sortie, 8, 8, Gif.palette(toutes))
        for (i in s.images.indices) e.trame(s.pixels(i), 0, 8, s.delaisCs[i.coerceAtMost(s.delaisCs.size - 1)])
        e.fin()
        return sortie.toByteArray()
    }

    /** A frame as the `draw` instruction of an app (the fallback when the icons are not on the clock): `{"db":[x,y,8,8,[…]]}`. */
    fun bitmap(nom: String, image: Int = 0, x: Int = 0, y: Int = 0): String? = sprite(nom)?.let { bitmap(it, image, x, y) }

    fun bitmap(s: Sprite, image: Int = 0, x: Int = 0, y: Int = 0): String =
        "{\"db\":[$x,$y,8,8,[" + s.pixels(image.coerceIn(0, s.images.size - 1)).joinToString(",") + "]]}"
}

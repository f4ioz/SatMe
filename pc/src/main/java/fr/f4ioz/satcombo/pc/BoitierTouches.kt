/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import java.awt.image.BufferedImage
import java.io.Closeable

/**
 * A box of keys on the desk (Stream-Deck style): keys with a small screen, plain buttons, knobs.
 * The engine behind (Mirabox N3 over hidraw today, another box or another transport on Windows
 * tomorrow) is swapped by implementing this interface; [GestionnaireBoitierPc] only knows this.
 */
interface BoitierTouches : Closeable {

    /** What the box has. */
    data class Description(
        val nom: String,
        /** Keys with a screen: indexes 0 until [touchesEcran]. */
        val touchesEcran: Int,
        /** Plain buttons (no screen): indexes [touchesEcran] until [touchesEcran] + [boutons]. */
        val boutons: Int,
        val rotatifs: Int,
        /** The screen of a key, in pixels (square). */
        val tailleImage: Int,
    ) {
        val touches: Int get() = touchesEcran + boutons
    }

    /** What the box tells. */
    sealed class Evenement {
        /** A key or button pressed ([appuyee]) or released. */
        data class Touche(val index: Int, val appuyee: Boolean) : Evenement()
        /** A knob turned: [crans] > 0 clockwise. */
        data class Rotation(val rotatif: Int, val crans: Int) : Evenement()
        /** A knob pressed or released. */
        data class Appui(val rotatif: Int, val appuye: Boolean) : Evenement()
    }

    val description: Description

    /** False once the box is gone (unplugged) or closed. */
    val connecte: Boolean

    /** The next event, waiting [attenteMs] at most; null when none (or the box is gone: see [connecte]). */
    fun prochain(attenteMs: Long): Evenement?

    /** An image on the screen of key [touche] (any size: it is fitted). */
    fun afficher(touche: Int, image: BufferedImage)

    /** 0 to 100. */
    fun luminosite(pourcent: Int)

    /** One key's screen dark, or every screen when [touche] is null. */
    fun efface(touche: Int? = null)
}

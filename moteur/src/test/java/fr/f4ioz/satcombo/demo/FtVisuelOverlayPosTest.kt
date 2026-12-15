/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The QSO overlay opens in the middle of the screen and remembers where it was dragged. */
class FtVisuelOverlayPosTest {
    private val html = PagePc.HTML

    @Test fun superpositionCentreeEtPositionRetenue() {
        val css = Regex("""\.ftv-ov \{ position:fixed;[^}]*\}""").find(html)!!.value
        assertFalse(css.contains("right:14px"))
        assertFalse(css.contains("bottom:44px"))
        assertTrue(css.contains("top:18vh"))
        assertTrue(html.contains("satme-ftv-pos"))
        assertTrue(html.contains("pointercancel"))
        assertTrue(html.contains("dblclick"))
    }
}

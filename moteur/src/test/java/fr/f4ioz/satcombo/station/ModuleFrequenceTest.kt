/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.data.PrereglageFt
import fr.f4ioz.satcombo.data.Transmitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModuleFrequenceTest {
    private val transpondeur = Transmitter(description = "Mode V/U Linear", mode = "USB", uplinkLowHz = 145_935_000L, uplinkHighHz = 145_995_000L,
        downlinkLowHz = 435_610_000L, downlinkHighHz = 435_670_000L, invert = true, alive = true, type = "Transponder")
    private val ft4 = Transmitter(description = "FT4 · préréglage", mode = "USB-D", uplinkLowHz = 145_994_000L, uplinkHighHz = null,
        downlinkLowHz = 435_611_000L, downlinkHighHz = null, invert = true, alive = true, type = PrereglageFt.TYPE)

    @Test fun la_duree_est_bornee_et_un_avertissement_reste_plus_longtemps() {
        assertEquals(2_000L, ModuleFrequence.dureeMs(ModuleFrequence.DUREE_DEFAUT_S, false))
        assertEquals(5_000L, ModuleFrequence.dureeMs(2, true))
        assertEquals(16_000L, ModuleFrequence.dureeMs(8, true))
        assertEquals(0L, ModuleFrequence.dureeMs(0, true))
        assertEquals(10_000L, ModuleFrequence.dureeMs(60, false))
        assertEquals(0, ModuleFrequence.borneDuree(-4)); assertEquals(10, ModuleFrequence.borneDuree(99))
    }

    @Test fun le_prereglage_du_mode_et_le_retour() {
        val l = listOf(transpondeur, ft4)
        assertEquals(1, ModuleFrequence.indexPrereglage(l, "FT4"))
        assertNull(ModuleFrequence.indexPrereglage(l, "FT8"))
        assertEquals("FT4", ModuleFrequence.modePrereglage(ft4)); assertNull(ModuleFrequence.modePrereglage(transpondeur))
        assertEquals(0, ModuleFrequence.indexRetour(l, ModuleFrequence.Retour(44909, "Mode V/U Linear", 435_640_000L)))
        assertNull(ModuleFrequence.indexRetour(l, ModuleFrequence.Retour(44909, "parti", null)))
    }

    @Test fun le_texte_des_voies() {
        assertEquals("descente 435,6110 MHz USB-D · montée 145,9940 MHz LSB-D",
            ModuleFrequence.voies(435_611_000L, "USB-D", 145_994_000L, "LSB-D"))
        assertEquals("descente 435,6110 MHz CW", ModuleFrequence.voies(435_611_000L, "CW", null, null))
        assertEquals("", ModuleFrequence.voies(null, null, null, null))
    }
}

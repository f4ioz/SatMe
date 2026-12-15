/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.station.ModuleTrafic.Decodeur
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModuleTraficTest {
    @Test fun la_cw_et_le_ft4_s_excluent() {
        assertEquals(listOf(Decodeur.FT), ModuleTrafic.aArreter(Decodeur.CW, listOf(Decodeur.FT, Decodeur.CW)))
        assertEquals(listOf(Decodeur.CW), ModuleTrafic.aArreter(Decodeur.FT, listOf(Decodeur.CW)))
        assertEquals(emptyList<Decodeur>(), ModuleTrafic.aArreter(Decodeur.FT, listOf(Decodeur.FT)))
    }

    @Test fun la_table_des_autres_decodeurs() {
        // FT4 asks for USB-D: SSB SSTV goes on, FM SSTV and APRS stop, voice-to-text (SSB or FM) too only if in FM.
        assertEquals(listOf(Decodeur.APRS, Decodeur.SSTV_FM, Decodeur.CW),
            ModuleTrafic.aArreter(Decodeur.FT, listOf(Decodeur.APRS, Decodeur.SSTV_FM, Decodeur.SSTV_BLU, Decodeur.CW)))
        assertEquals(listOf(Decodeur.FT, Decodeur.SSTV_BLU), ModuleTrafic.aArreter(Decodeur.APRS, listOf(Decodeur.FT, Decodeur.SSTV_BLU, Decodeur.PHONIE)))
    }

    @Test fun la_ligne_de_la_page() {
        assertEquals("décodeur CW arrêté : le poste passe en USB pour le FT4", ModuleTrafic.ligneArret(listOf(Decodeur.CW), "USB", "le FT4"))
        assertNull(ModuleTrafic.ligneArret(emptyList(), "USB", "le FT4"))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.cw.skimmer

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guard against false callsigns, on what the skimmer really gave on 144 MHz (13 snapshots of the TellusMe's
 * `/api/skimmer`, 52 « stations » of which 4 real: F6DWG/P, F8ATS, F8KID, F8NTID): the rules must refuse every false one
 * and keep the real ones.
 */
class QualiteCwTest {
    private val vrais = setOf("F6DWG/P", "F8ATS", "F8KID", "F8NTID")
    private val donnees = JSONObject(QualiteCwTest::class.java.getResourceAsStream("/fr/f4ioz/satcombo/cw/skimmer/instantanes-reels.json")!!.reader().readText())

    private fun refuse(wpm: Double, trait: Double, call: String) = QualiteCw.vitesseHors(wpm) || QualiteCw.rythmeIncoherent(trait) || QualiteCw.indicatifDeBruit(call)

    @Test fun aucun_faux_indicatif_et_les_vrais_gardes() {
        val st = donnees.getJSONArray("stations")
        var avant = 0; var apres = 0; var vraisGardes = 0
        for (i in 0 until st.length()) {
            val s = st.getJSONObject(i); val call = s.getString("call")
            if (call !in vrais) avant++
            val r = refuse(s.getDouble("wpm"), s.getDouble("trait"), call)
            if (call in vrais) { assertFalse("$call refusé à tort", r); vraisGardes++ } else if (!r) { apres++; println("FAUX PASSE : $call") }
        }
        println("QUALITE faux indicatifs : $avant avant, $apres après ; vrais gardés $vraisGardes/${vrais.size}")
        assertEquals(0, apres)
        assertEquals(vrais.size, vraisGardes)
    }

    @Test fun textes_de_bruit_refuses_et_vrai_texte_garde() {
        val tr = donnees.getJSONArray("traces")
        var bruitReel = 0
        for (i in 0 until tr.length()) {
            val t = tr.getJSONObject(i); val call = t.getString("call")
            val vraie = call in vrais && t.getString("txt").contains(call.substringBefore('/').takeLast(3))
            val bruit = QualiteCw.vitesseHors(t.getDouble("wpm")) || QualiteCw.texteBruit(t.getString("txt"))
            // (A real station's trace read at the decoder's top speed for a moment is garbled: its speed alone may hide it.)
            if (vraie) assertFalse("trace de $call prise pour du bruit : ${t.getString("txt")}", QualiteCw.texteBruit(t.getString("txt")))
            if (bruit) bruitReel++
        }
        println("QUALITE traces de bruit repérées : $bruitReel / ${tr.length()}")
        assertTrue(bruitReel > 0)
    }

    @Test fun regles_de_base() {
        assertTrue(QualiteCw.texteBruit("EE** EHEHIEEEEESEISESEHESSE S EHS*E5EE"))
        assertFalse(QualiteCw.texteBruit("CQ CQ DE F6DWG/P F6DWG/P K"))
        assertTrue(QualiteCw.vitesseHors(100.0)); assertTrue(QualiteCw.vitesseHors(3.0)); assertFalse(QualiteCw.vitesseHors(20.0)); assertFalse(QualiteCw.vitesseHors(0.0))
        assertTrue(QualiteCw.rythmeIncoherent(2.0)); assertFalse(QualiteCw.rythmeIncoherent(3.0))
        for (c in listOf("EE5H", "E5E", "S5E", "I5EEEE", "5II5H", "HH5H", "TM5O")) assertTrue(c, QualiteCw.indicatifDeBruit(c))
        for (c in listOf("F6DWG/P", "F8ATS", "OH2TO", "N4ZR", "DL1ABC")) assertFalse(c, QualiteCw.indicatifDeBruit(c))
        assertTrue(QualiteCw.contexteIndicatif("CQ CQ DE F6DWG F6DWG K", "F6DWG"))
        assertTrue(QualiteCw.contexteIndicatif("QRZ DE F6DWG", "F6DWG"))
        assertFalse(QualiteCw.contexteIndicatif("XX F6DWG YY", "F6DWG"))
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import fr.f4ioz.satcombo.sdr.EmetteurDatv
import fr.f4ioz.satcombo.sdr.EtatEmission
import fr.f4ioz.satcombo.sdr.PlutoEmission
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The paddles and the straight key from the page on the Pluto's CW, offline: a fake transmitter pulls the samples by hand. Only a
 * gesture of this PC's page keys; from afar, refused; the dead man and the STOP release. No radio is ever touched.
 */
class PalettesPlutoPcTest {
    private class FauxTx(val r: PlutoEmission.Reglage, val max: Double, val producteur: (ShortArray) -> Unit) : EmetteurDatv {
        @Volatile var emet = true
        override val nom = "faux Pluto"
        override fun etatCommun() = EtatEmission(emet, 0, 0, r.frequenceHz, r.gainDb, 0, 0, "", "")
        override fun arrete(raison: String) { emet = false }
        override fun regleGain(db: Double): Double? = db
        /** [ms] of samples as the Pluto would take them: true when any is keyed. */
        fun sonne(ms: Int): Boolean {
            val b = ShortArray(2 * ((fr.f4ioz.satcombo.domain.MonteeQo100.PlanPluto.DEBIT / 1000).toInt()) * ms)
            producteur(b)
            return b.any { kotlin.math.abs(it.toInt()) > 1000 }
        }
    }

    private class Banc(var t: Long = 1_000_000L, val stockage: StockageMemoire = StockageMemoire()) {
        val txs = ArrayList<FauxTx>()
        val tx get() = txs.last()
        val b = EmissionBandeEtroitePc(stockage, { "F4IOZ" }, gainMaxDb = { -10.0 }, descenteCockpit = { 10_489_800_000L }, horloge = { t },
            fabrique = { r, max, p -> FauxTx(r, max, p).also { txs += it } to null }, sonde = { false })
        init { b.reglage(mapOf("lie" to "0"), local = true); b.reglage(mapOf("mode" to "cw"), local = true) }
    }

    @Test fun `a distance pas de manipulation directe`() {
        val k = Banc()
        assertNull(k.b.appuie("page", false, "", true))
        for (q in listOf(mapOf("dit" to "1"), mapOf("dah" to "1"), mapOf("touche" to "1"))) {
            val r = k.b.cw("page", q, geste = false)
            assertFalse(r.getBoolean("ok"))
            assertTrue(r.getString("erreur"), r.getString("erreur").contains("à distance"))
        }
        assertFalse(k.tx.sonne(300))
        // Releasing is always accepted, from anywhere.
        assertTrue(k.b.cw("page", mapOf("dit" to "0", "dah" to "0"), geste = false).getBoolean("ok"))
    }

    @Test fun `les palettes de la page manipulent, pas sans le PTT ni hors CW`() {
        val k = Banc()
        // No PTT held: refused.
        assertFalse(k.b.cw("page", mapOf("dit" to "1"), geste = true).getBoolean("ok"))
        assertNull(k.b.appuie("page", false, "", true))
        assertFalse(k.b.cw("autre", mapOf("dit" to "1"), geste = true).getBoolean("ok"))
        assertTrue(k.b.cw("page", mapOf("dit" to "1", "dah" to "1"), geste = true).getBoolean("ok"))
        assertTrue(k.tx.sonne(200))
        assertTrue(k.b.json("page").getBoolean("cwOccupe"))
        k.b.cw("page", mapOf("dit" to "0", "dah" to "0"), geste = true)
        k.tx.sonne(400)
        assertFalse(k.tx.sonne(300))
        // Break-in held, then over: the page may give the PTT back.
        k.tx.sonne(CwEmissionPc.maintien(k.stockage) + 50)
        assertFalse(k.b.json("page").getBoolean("cwOccupe"))
        k.b.relache("fin")
        k.b.reglage(mapOf("mode" to "blu"), local = true)
        assertNull(k.b.appuie("page", false, "", true))
        assertFalse(k.b.cw("page", mapOf("dah" to "1"), geste = true).getBoolean("ok"))
    }

    @Test fun `homme mort palettes muettes relachees`() {
        val k = Banc()
        assertNull(k.b.appuie("page", false, "", true))
        assertTrue(k.b.cw("page", mapOf("dah" to "1"), geste = true).getBoolean("ok"))
        assertTrue(k.tx.sonne(100))
        // Said again in time: still keyed.
        k.t += 1_000; k.b.cw("page", mapOf("dah" to "1"), geste = true)
        assertTrue(k.tx.sonne(500))
        // Then nothing for longer than the dead man: released, the dah stream ends by itself.
        k.t += 1_600
        k.tx.sonne(300)
        assertFalse(k.tx.sonne(300))
        // The straight key too.
        k.t += 10; k.b.cw("page", mapOf("touche" to "1"), geste = true)
        assertTrue(k.tx.sonne(100))
        k.t += 1_600
        k.tx.sonne(20)
        assertFalse(k.tx.sonne(200))
    }

    @Test fun `STOP relache tout`() {
        val k = Banc()
        assertNull(k.b.appuie("page", false, "", true))
        k.b.cw("page", mapOf("dit" to "1", "dah" to "1"), geste = true)
        k.b.cw("page", mapOf("texte" to "PARIS PARIS"))
        assertTrue(k.tx.sonne(100))
        k.b.relache("STOP")
        assertFalse(k.b.emet)
        // Pressed again: nothing was left held, nothing queued.
        assertNull(k.b.appuie("page", false, "", true))
        k.tx.sonne(20)
        assertFalse(k.tx.sonne(500))
        assertFalse(k.b.json("page").getBoolean("cwOccupe"))
    }

    @Test fun `les reglages de l onglet CW`() {
        val k = Banc()
        k.stockage.edit().putString(CwEmissionPc.CLE_PALETTES, "pioche").apply()
        assertEquals("pioche", k.b.json("page").getJSONObject("palettes").getString("mode"))
        k.stockage.edit().putString(CwEmissionPc.CLE_PALETTES, "n'importe").putInt(CwEmissionPc.CLE_MAINTIEN, 99_999).apply()
        assertEquals("B", CwEmissionPc.palettes(k.stockage))
        assertEquals(fr.f4ioz.satcombo.cw.emission.Manipulateur.MAINTIEN_MAX_MS, CwEmissionPc.maintien(k.stockage))
    }
}

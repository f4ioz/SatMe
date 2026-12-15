/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.station

import fr.f4ioz.satcombo.cat.CivController
import fr.f4ioz.satcombo.cat.Ic9700Sim
import fr.f4ioz.satcombo.domain.Ft8Decodeur
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** « Régler le niveau », the menu warning and the read-only menu/meter reads, on fake rigs: nothing is ever keyed for real. */
class ReglageNiveauTest {

    // ---------------------------------------------------------------- the pure rule

    /** A rig whose ALC moves from [alcDes] dB and whose Po follows the level (or stays 0 when [muet]). */
    private fun monte(r: ReglageNiveau, alcDes: Int = -10, muet: Boolean = false, tMax: Long = 12_000): Long {
        var t = 1_000L
        r.demarre(t)
        while (r.fin == ReglageNiveau.Fin.EN_COURS && t < 1_000L + tMax) {
            val n = r.niveauDb
            r.pas(t, Mesure(if (n >= alcDes) 40 else 0, if (muet) 0 else (n + 31) * 8))
            t += 50
        }
        return t - 1_000L
    }

    @Test fun monte_jusqu_a_l_alc_puis_recule_d_un_cran() {
        val r = ReglageNiveau()
        val duree = monte(r, alcDes = -10)
        assertEquals(ReglageNiveau.Fin.ALC, r.fin)
        assertEquals(-11, r.retenuDb)
        assertTrue("dans les 8 s : $duree", duree <= 8_000)
        // About 10 % under the level at which it moved (1 dB = 11 % of the amplitude).
        assertTrue(r.message.contains("-11"))
    }

    @Test fun alc_des_le_depart_garde_le_plancher() {
        val r = ReglageNiveau()
        monte(r, alcDes = -100)
        assertEquals(ReglageNiveau.Fin.ALC, r.fin)
        assertEquals(-30, r.retenuDb)
    }

    @Test fun une_lecture_isolee_d_alc_ne_conclut_pas() {
        val r = ReglageNiveau()
        r.demarre(0)
        r.pas(10, Mesure(50, 100)); r.pas(60, Mesure(0, 100))
        assertEquals(ReglageNiveau.Fin.EN_COURS, r.fin)
    }

    @Test fun po_nul_au_maximum_le_poste_ne_module_pas() {
        val r = ReglageNiveau()
        monte(r, alcDes = 99, muet = true)
        assertEquals(ReglageNiveau.Fin.SANS_MODULATION, r.fin)
        assertNull(r.retenuDb)
        assertTrue(r.message.contains("le poste ne module pas"))
        assertTrue(r.message.contains("USB MOD Level") && r.message.contains("DATA MOD") && r.message.contains("USB Audio CODEC"))
    }

    @Test fun po_present_sans_alc_garde_le_maximum() {
        val r = ReglageNiveau()
        monte(r, alcDes = 99)
        assertEquals(ReglageNiveau.Fin.MAX_SANS_ALC, r.fin)
        assertEquals(0, r.retenuDb)
    }

    @Test fun po_jamais_lu_ne_pretend_rien() {
        val r = ReglageNiveau()
        r.demarre(0); var t = 0L
        while (r.fin == ReglageNiveau.Fin.EN_COURS && t < 9_000) { r.pas(t, null); t += 50 }
        assertEquals(ReglageNiveau.Fin.PO_ILLISIBLE, r.fin); assertNull(r.retenuDb)
    }

    @Test fun le_temps_est_borne_a_huit_secondes() {
        val r = ReglageNiveau(departDb = -30, pasDb = 1, intervalleMs = 1_000L)
        r.demarre(0); var t = 0L
        while (r.fin == ReglageNiveau.Fin.EN_COURS && t < 20_000) { r.pas(t, Mesure(0, 50)); t += 50 }
        assertEquals(ReglageNiveau.Fin.TEMPS, r.fin); assertNull(r.retenuDb)
        assertTrue(t <= 8_100)
    }

    // ---------------------------------------------------------------- the warning

    @Test fun avertissement_data_mod_et_niveau_usb() {
        assertNull(AvertissementNiveau.texte(null, false))
        assertNull(AvertissementNiveau.texte(MenusModulation(3, 128), false))
        assertNull(AvertissementNiveau.texte(MenusModulation(4, 128), false))
        assertTrue(AvertissementNiveau.texte(MenusModulation(0, 128), false)!!.contains("DATA MOD du poste est sur MIC"))
        assertTrue(AvertissementNiveau.texte(MenusModulation(5, 128), false)!!.contains("il faut USB"))
        assertTrue(AvertissementNiveau.texte(MenusModulation(3, 0), false)!!.contains("USB MOD Level est à 0 %"))
        assertTrue(AvertissementNiveau.texte(MenusModulation(3, 10), false)!!.contains("très bas"))
        assertNull(AvertissementNiveau.texte(MenusModulation(3, 40), false))
        // Over the network link: LAN is right, USB is not, and the USB level does not matter.
        assertNull(AvertissementNiveau.texte(MenusModulation(5, 0), true))
        assertTrue(AvertissementNiveau.texte(MenusModulation(3, 128), true)!!.contains("il faut LAN"))
        // A menu not read: no false alarm.
        assertNull(AvertissementNiveau.texte(MenusModulation(null, null), false))
    }

    // ---------------------------------------------------------------- the rig's menus and meters (fake IC-9700)

    @Test fun lecture_des_menus_et_de_l_alc_sans_rien_ecrire_ni_emettre() = runBlocking {
        val sim = Ic9700Sim(); val civ = CivController().apply { pacingMs = 0L; attach(sim) }
        sim.menuDataMod = 3; sim.menuUsbModLevel = 128
        assertEquals(3, civ.readDataMod())
        assertEquals(128, civ.readUsbModLevel())
        // Output Select (AF/IF) of the USB (0105) and LAN (0110) outputs, read only.
        assertEquals(0, civ.readOutputSelect(false)); assertEquals(0, civ.readOutputSelect(true))
        sim.menuSortieUsb = 1; sim.menuSortieLan = 0
        assertEquals(1, civ.readOutputSelect(false)); assertEquals(0, civ.readOutputSelect(true))
        sim.menuSortieUsb = 0; sim.menuSortieLan = 1
        assertEquals(0, civ.readOutputSelect(false)); assertEquals(1, civ.readOutputSelect(true))
        assertTrue("jamais d'écriture de menu", sim.ecrituresMenu.isEmpty())
        sim.menuDataMod = 5; sim.menuUsbModLevel = 0
        assertEquals(5, civ.readDataMod()); assertEquals(0, civ.readUsbModLevel())
        // The meters answer 0 at rest and the rig's value while keyed (a test-side flag: no PTT sent by SatMe here).
        sim.alcMeter = 77; sim.poMeter = 90
        assertEquals(0, civ.readAlcMeter()); assertEquals(0, civ.readPoMeter())
        sim.transmitting = true
        assertEquals(77, civ.readAlcMeter()); assertEquals(90, civ.readPoMeter())
        assertTrue(sim.ecrituresMenu.isEmpty())
        assertTrue(sim.commandesPtt.isEmpty())
    }

    // ---------------------------------------------------------------- the whole thing in the transmit core (fake rig TX)

    private class Ecoute(override var mode: String = "FT8") : Ft8Ecoute {
        override var entendus: List<Ft8Entendu> = emptyList()
        override var enMarche = true
        override var presse = false
        override var derniereTrancheDecodee = Long.MAX_VALUE / 2
        override var qsoEnCours: Ft8Decodeur.Apriori? = null
    }

    private class Poste : Ft8Poste {
        var cle = false; var appuis = 0; var crete = 0
        override fun refus(): String? = null
        override fun appuie(client: String, distant: Boolean, adresse: String): String? { cle = true; appuis++; return null }
        override fun vie(client: String) = cle
        override fun relache(raison: String) { cle = false }
        override fun tenuPar(client: String) = cle
        override fun raisonEtat() = ""
        override fun sonInterne(client: String, pcm: ShortArray, n: Int, taux: Int): String? {
            for (i in 0 until n) crete = maxOf(crete, Math.abs(pcm[i].toInt())); return null
        }
        override fun sonVers() = JSONObject().put("carte", "fausse")
    }

    private var t = 1_700_000_010_000L
    private val poste = Poste()
    private val lectures = ArrayList<Mesure?>()
    private var menus: MenusModulation? = MenusModulation(3, 128)
    private var reseau = false
    private var alcDes = -10; private var muet = false
    private var coeur: Ft8EmissionCoeur? = null

    private fun coeur(simule: Boolean = false, avecRig: Boolean = true): Ft8EmissionCoeur {
        val c = Ft8EmissionCoeur(StockageMemoire(), Ecoute(), poste, { "F4IOZ" }, { "JN18FS" }, horloge = { t }, simule = { simule })
        c.metAuto(false, true)
        if (avecRig) c.mesuresPoste = object : Ft8EmissionCoeur.MesuresPoste {
            override fun menus() = menus
            override fun metres(): Mesure? {
                val n = coeur!!.json().getJSONObject("reglageNiveau").getDouble("niveauDb")
                return Mesure(if (n >= alcDes) 40 else 0, if (muet) 0 else ((n + 31) * 8).toInt()).also { lectures += it }
            }
            override fun surVoieTx(bloc: () -> Unit) = bloc()
            override fun reseau() = reseau
        }
        coeur = c
        return c
    }

    /** Time runs 20 ms at a time, the core ticks, and the level setting reads and steps every 40 ms (what its thread does). */
    private fun deroule(c: Ft8EmissionCoeur, ms: Long) {
        val fin = t + ms; var k = 0
        while (t < fin) { t += 20; c.vie(); c.tic(t); if (++k % 2 == 0) c.pasReglage() }
    }

    @Test fun le_reglage_monte_recule_garde_et_relache_le_ptt() {
        val c = coeur()
        assertEquals(-12, c.niveauDb)
        assertNull(c.regleNiveau(avecFil = false))
        assertTrue(poste.cle); assertEquals(1, poste.appuis)
        assertTrue(c.json().getJSONObject("reglageNiveau").getBoolean("actif"))
        deroule(c, 8_800)
        assertEquals(-11, c.niveauDb)
        assertFalse(poste.cle); assertFalse(c.emet)
        val r = c.json().getJSONObject("reglageNiveau")
        assertFalse(r.getBoolean("actif")); assertTrue(r.getBoolean("ok"))
        assertTrue(r.getString("message").contains("-11"))
        assertTrue("le son est parti, à un niveau croissant", poste.crete > 0)
        assertTrue("jamais au-dessus du niveau trouvé + un pas", poste.crete <= 32768 * Math.pow(10.0, -8.0 / 20) + 1)
        assertEquals(1, poste.appuis)
    }

    @Test fun po_nul_au_maximum_message_et_niveau_inchange() {
        muet = true; alcDes = 99
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        deroule(c, 8_800)
        assertEquals(-12, c.niveauDb)
        assertFalse(poste.cle)
        val r = c.json().getJSONObject("reglageNiveau")
        assertFalse(r.getBoolean("ok"))
        assertTrue(r.getString("message").startsWith("le poste ne module pas : vérifier USB MOD Level / DATA MOD / volume Windows de USB Audio CODEC"))
    }

    @Test fun stop_pendant_le_reglage_relache_et_laisse_le_niveau() {
        val c = coeur()
        assertNull(c.regleNiveau(avecFil = false))
        deroule(c, 1_000)
        c.arrete()
        assertFalse(poste.cle)
        deroule(c, 200)
        assertEquals(-12, c.niveauDb)
        assertFalse(c.json().getJSONObject("reglageNiveau").getBoolean("actif"))
    }

    @Test fun refus_en_demonstration_sans_poste_lisible_ou_sur_un_message_arme() {
        val d = coeur(simule = true)
        assertTrue(d.regleNiveau(avecFil = false)!!.startsWith("démonstration"))
        assertEquals(0, poste.appuis)
        val s = coeur(avecRig = false)
        assertNotNull(s.regleNiveau(avecFil = false)); assertEquals(0, poste.appuis)
        val c = coeur()
        assertNull(c.appelleCq())
        assertNotNull(c.regleNiveau(avecFil = false))
        assertEquals(0, poste.appuis)
    }

    @Test fun l_avertissement_suit_les_menus_lus() {
        val c = coeur()
        menus = MenusModulation(0, 0)
        // Read in the background (never while keyed): wait for it.
        c.json()
        val fin = System.currentTimeMillis() + 3_000
        var av = ""
        while (av.isEmpty() && System.currentTimeMillis() < fin) { Thread.sleep(20); av = c.json().getJSONObject("menusPoste").getString("avertissement") }
        assertTrue(av, av.contains("DATA MOD"))
        assertTrue(c.json().getJSONObject("menusPoste").getBoolean("lus"))
        assertEquals(0, poste.appuis)
    }
}

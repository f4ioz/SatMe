/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo

import fr.f4ioz.satcombo.data.Observer
import fr.f4ioz.satcombo.data.TleEntry
import fr.f4ioz.satcombo.domain.FichePlanning
import fr.f4ioz.satcombo.domain.FuseauPlanning
import fr.f4ioz.satcombo.domain.LieuPlanning
import fr.f4ioz.satcombo.domain.LieuxPlanning
import fr.f4ioz.satcombo.domain.LieuxPlanning.Carnet
import fr.f4ioz.satcombo.domain.LieuxPlanning.Choix
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.domain.PlanningDemo
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

/** The planning for another place than the usual station: locators, saved places, other passes, headers. */
class LieuPlanningTest {
    private val iss = TleEntry("ISS (ZARYA)",
        "1 25544U 98067A   24001.50000000  .00016717  00000-0  30777-3 0  9990",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.49512407430303")
    private val p = PassPredictor()
    private val t0 = 1704110400000L
    private val h = 3_600_000L
    private val paris = Observer(48.80, 2.48, 50.0, "JN18FS")

    @Test fun un_locator_de_4_ou_6_caracteres_est_valide_et_les_autres_refuses() {
        val l = LieuxPlanning.depuisLocator("jn18fs", "Maison")!!
        assertEquals("JN18FS", l.locator); assertEquals(48.77, l.latDeg, 0.01); assertEquals(2.4583, l.lonDeg, 0.01)
        assertEquals("Maison (JN18FS)", l.etiquette)
        assertNotNull(LieuxPlanning.depuisLocator("JN18"))
        for (mauvais in listOf("", "JN1", "JN185", "ZZ18", "JN18YY", "1N18FS", "JN18FSAB")) assertNull(mauvais, LieuxPlanning.depuisLocator(mauvais))
        assertNull(LieuxPlanning.depuisLocator("JN18FS", altM = 99999.0))
    }

    @Test fun latitude_longitude_donne_le_locator_et_refuse_l_hors_limites() {
        val l = LieuxPlanning.depuisLatLon(48.8049, 2.4836, "Paris")!!
        assertEquals("JN18FT", l.locator)
        assertEquals("JN18FS", LieuxPlanning.depuisLatLon(48.77, 2.46)!!.etiquette)
        assertNull(LieuxPlanning.depuisLatLon(91.0, 0.0)); assertNull(LieuxPlanning.depuisLatLon(0.0, 181.0)); assertNull(LieuxPlanning.depuisLatLon(Double.NaN, 0.0))
        val champs = LieuxPlanning.depuisChamps(null, "-33,9", "151,2", "", "Sydney", 40.0)!!
        assertEquals(-33.9, champs.latDeg, 1e-9); assertEquals(40.0, champs.altM, 0.0)     // comma accepted, altitude by default
        assertEquals(12.0, LieuxPlanning.depuisChamps("QF56", null, null, "12", "", 40.0)!!.altM, 0.0)
        assertNull(LieuxPlanning.depuisChamps(null, "abc", "2", "", "", 0.0)); assertNull(LieuxPlanning.depuisChamps("JN18", null, null, "x", "", 0.0))
    }

    @Test fun le_carnet_ajoute_renomme_supprime_et_se_relit() {
        val v = LieuxPlanning.depuisLocator("IN88", "Vacances", 120.0)!!
        val c = Carnet().ajoute(v)!!.ajoute(LieuxPlanning.depuisLocator("QF56", "Sydney")!!)!!
        assertEquals(listOf("Sydney", "Vacances"), c.lieux.map { it.nom })
        assertNull("unnamed place refused", Carnet().ajoute(LieuxPlanning.depuisLocator("IN88")!!))
        assertEquals(2, c.ajoute(LieuxPlanning.depuisLocator("IN89", "vacances")!!)!!.lieux.size)   // same name (any case) replaced
        val r = c.renomme("Vacances", "Corse")!!
        assertEquals("IN88", r.trouve("corse")!!.locator); assertNull(r.trouve("Vacances"))
        assertNull(c.renomme("Vacances", "Sydney")); assertNull(c.renomme("Vacances", " ")); assertNull(c.renomme("Absent", "X"))
        assertEquals(listOf("Sydney"), c.supprime("VACANCES").lieux.map { it.nom })
        // Kept on the device (a storage) and read back, altitude and locator included.
        val s = StockageMemoire(); LieuxPlanning.enregistre(s, c)
        val lu = Carnet.charge(s)
        assertEquals(c.lieux.map { it.nom to it.locator }, lu.lieux.map { it.nom to it.locator })
        assertEquals(120.0, lu.trouve("Vacances")!!.altM, 0.0)
        assertTrue(Carnet.depuisJson("pas du json").lieux.isEmpty()); assertTrue(Carnet.depuisJson(null).lieux.isEmpty())
        assertEquals(LieuxPlanning.MAX, (1..LieuxPlanning.MAX + 5).fold(Carnet()) { acc, k -> acc.ajoute(LieuxPlanning.depuisLocator("IN88", "L$k")!!) ?: acc }.lieux.size)
    }

    @Test fun le_choix_donne_le_lieu_voulu() {
        val c = Carnet().ajoute(LieuxPlanning.depuisLocator("IN88", "Vacances", 120.0)!!)!!
        fun r(ch: Choix, nom: String = "", loc: String = "", lat: String = "", lon: String = "", alt: String = "") = LieuxPlanning.resout(ch, c, nom, loc, lat, lon, alt, "", 50.0)
        assertNull(r(Choix.HABITUEL))
        assertEquals(120.0, r(Choix.ENREGISTRE, "Vacances")!!.altM, 0.0)
        assertEquals(10.0, r(Choix.ENREGISTRE, "Vacances", alt = "10")!!.altM, 0.0)
        assertNull(r(Choix.ENREGISTRE, "Absent"))
        assertEquals(50.0, r(Choix.LOCATOR, loc = "JN18")!!.altM, 0.0)       // the usual altitude by default
        assertNull(r(Choix.LOCATOR, loc = "JN1")); assertNull(r(Choix.LATLON, lat = "10", lon = "x"))
        assertTrue(r(Choix.LATLON, lat = "0.5", lon = "-0,5")!!.locator.startsWith("IJ"))
    }

    @Test fun on_reconnait_la_station_habituelle() {
        assertTrue(LieuxPlanning.estHabituel(LieuxPlanning.depuisLocator("JN18FS")!!, Observer(48.7, 2.0, 0.0), "jn18fs"))
        assertTrue(LieuxPlanning.estHabituel(LieuxPlanning.depuisLatLon(48.8001, 2.4801)!!, paris, "JN18FS"))
        assertFalse(LieuxPlanning.estHabituel(LieuxPlanning.depuisLocator("IN88", "Vacances")!!, paris, "JN18FS"))
    }

    @Test fun changer_de_lieu_change_les_passages_et_les_azimuts() {
        val sydney = LieuxPlanning.depuisLocator("QF56", "Sydney")!!
        val a = PlanningDemo.calcule(p, paris, listOf(iss), t0, t0 + 24 * h, 10.0)
        val b = PlanningDemo.calcule(p, sydney.observer, listOf(iss), t0, t0 + 24 * h, 10.0)
        assertTrue(a.isNotEmpty() && b.isNotEmpty())
        assertNotEquals(a.map { it.pass.aosEpochMs }, b.map { it.pass.aosEpochMs })
        assertNotEquals(a.first().pass.aosAzimuthDeg.toInt(), b.first().pass.aosAzimuthDeg.toInt())
        // the engine is pure: the same place twice gives the same passes
        assertEquals(a.map { it.pass.aosEpochMs }, PlanningDemo.calcule(p, paris, listOf(iss), t0, t0 + 24 * h, 10.0).map { it.pass.aosEpochMs })
    }

    @Test fun l_entete_et_les_textes_disent_le_lieu_et_avertissent() {
        val vac = LieuxPlanning.depuisLocator("IN88", "Vacances")!!
        val l = PlanningDemo.calcule(p, vac.observer, listOf(iss), t0, t0 + 24 * h, 10.0)
        val zone = ZoneId.of("Europe/Paris")
        val ailleurs = FichePlanning.construit(p, vac.observer, listOf(iss), l, t0, t0 + 24 * h, 10.0, zone, t0, "F4IOZ", vac.locator, lieuNom = vac.nom, lieuAutre = true)
        assertEquals("Vacances (IN88)", ailleurs.lieu)
        val wa = FichePlanning.texteWhatsApp(ailleurs)
        assertTrue(wa, wa.contains("Lieu : Vacances (IN88)"))
        assertTrue(FichePlanning.avertissement(ailleurs)!!.contains("Vacances (IN88)"))
        assertTrue(FichePlanning.texteX(ailleurs).contains("@IN88")); assertTrue(FichePlanning.texteX(ailleurs).length <= FichePlanning.LIMITE_X)
        val txt = PlanningDemo.texte(l, t0, t0 + 24 * h, 10.0, listOf("ISS"), zone, "F4IOZ", vac.locator, vac.nom, true)
        assertTrue(txt.contains("Lieu : Vacances (IN88)") && txt.contains("ATTENTION"))
        // The usual station: « Lieu : JN18FS », no warning about the place.
        val maison = FichePlanning.construit(p, paris, listOf(iss), PlanningDemo.calcule(p, paris, listOf(iss), t0, t0 + 24 * h, 10.0), t0, t0 + 24 * h, 10.0, zone, t0, "F4IOZ", "JN18FS")
        assertTrue(FichePlanning.texteWhatsApp(maison).contains("Lieu : JN18FS"))
        assertFalse(FichePlanning.texteWhatsApp(maison).contains("Vacances"))
        assertFalse(FichePlanning.avertissement(maison)?.contains("Lieu différent") ?: false)
        assertFalse(FichePlanning.texteX(maison).contains("@"))
    }
}

/** The zone of the planning's local hours: automatic, chosen, summer/winter, headers and texts. */
class FuseauPlanningTest {
    private val iss = TleEntry("ISS (ZARYA)",
        "1 25544U 98067A   24001.50000000  .00016717  00000-0  30777-3 0  9990",
        "2 25544  51.6416 247.4627 0006703 130.5360 325.0288 15.49512407430303")
    private val p = PassPredictor()
    private val paris = Observer(48.80, 2.48, 50.0, "JN18FS")
    private val hiver = 1704110400000L      // 2024-01-01 12:00 UTC
    private val ete = 1719835200000L        // 2024-07-01 12:00 UTC

    @Test fun automatique_quand_rien_n_est_choisi_ou_que_le_choix_est_inconnu() {
        val auto = ZoneId.of("Europe/Paris")
        assertEquals(auto, FuseauPlanning.resout("", auto)); assertEquals(auto, FuseauPlanning.resout(null, auto))
        assertEquals(auto, FuseauPlanning.resout("Nulle/Part", auto))
        assertFalse(FuseauPlanning.valide("Nulle/Part")); assertTrue(FuseauPlanning.valide("Indian/Reunion"))
    }

    @Test fun un_fuseau_choisi_est_gere_par_java_time_ete_et_hiver() {
        val z = FuseauPlanning.resout("Europe/Paris", ZoneId.of("UTC"))
        assertEquals("UTC+1", FuseauPlanning.decalage(z, hiver)); assertEquals("UTC+2", FuseauPlanning.decalage(z, ete))
        val re = FuseauPlanning.resout("Indian/Reunion", ZoneId.of("UTC"))
        assertEquals("UTC+4", FuseauPlanning.decalage(re, hiver)); assertEquals("UTC+4", FuseauPlanning.decalage(re, ete))
        assertEquals("UTC", FuseauPlanning.decalage(ZoneId.of("UTC"), hiver))
        assertEquals("UTC+5:30", FuseauPlanning.decalage(ZoneId.of("Asia/Kolkata"), hiver))
        assertEquals("heure locale Europe/Madrid (UTC+2)", FuseauPlanning.libelle(ZoneId.of("Europe/Madrid"), ete))
    }

    @Test fun la_liste_vient_de_la_plateforme_et_se_recherche() {
        val ids = FuseauPlanning.ids()
        assertTrue("Europe/Paris" in ids && "Indian/Reunion" in ids && "America/New_York" in ids)
        assertTrue(ids.none { it.startsWith("Etc/") })
        assertTrue(FuseauPlanning.filtre("new york").contains("America/New_York"))
        assertTrue(FuseauPlanning.filtre("madr").contains("Europe/Madrid")); assertEquals(ids, FuseauPlanning.filtre(" "))
    }

    @Test fun le_choix_est_memorise_sans_toucher_au_reste() {
        val s = StockageMemoire()
        assertEquals("", FuseauPlanning.charge(s))
        FuseauPlanning.enregistre(s, " Indian/Reunion "); assertEquals("Indian/Reunion", FuseauPlanning.charge(s))
        FuseauPlanning.enregistre(s, ""); assertEquals("", FuseauPlanning.charge(s))
        LieuxPlanning.enregistre(s, Carnet()); FuseauPlanning.enregistre(s, "Europe/Paris")
        assertTrue(Carnet.charge(s).lieux.isEmpty())
    }

    @Test fun les_entetes_et_les_textes_disent_le_fuseau_utilise_et_les_heures_suivent() {
        val l = PlanningDemo.calcule(p, paris, listOf(iss), hiver, hiver + 24 * 3_600_000L, 10.0)
        fun fiche(z: String) = FichePlanning.construit(p, paris, listOf(iss), l, hiver, hiver + 24 * 3_600_000L, 10.0, ZoneId.of(z), hiver, "F4IOZ", "JN18FS")
        val re = fiche("Indian/Reunion"); val pa = fiche("Europe/Paris")
        val wa = FichePlanning.texteWhatsApp(re)
        assertTrue(wa, wa.contains("heure locale Indian/Reunion (UTC+4)") && wa.contains("UTC"))
        assertTrue(FichePlanning.texteX(re).contains("(h Indian/Reunion)"))
        val txt = PlanningDemo.texte(l, hiver, hiver + 24 * 3_600_000L, 10.0, listOf("ISS"), ZoneId.of("Europe/Madrid"), "F4IOZ", "JN18FS")
        assertTrue(txt.contains("heure locale Europe/Madrid (UTC+1)") && txt.contains("UTC"))
        // the first pass is shown 3 h later in Réunion than in Paris
        assertNotEquals(FichePlanning.texteWhatsApp(re).lines().first { it.startsWith("•") }, FichePlanning.texteWhatsApp(pa).lines().first { it.startsWith("•") })
    }
}

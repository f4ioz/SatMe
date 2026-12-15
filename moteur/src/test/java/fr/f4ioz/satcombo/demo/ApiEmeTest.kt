package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ApiEmeTest {
    private val now = Instant.parse("2026-03-10T12:00:00Z").toEpochMilli()

    @Test fun la_reponse_contient_les_series_les_fenetres_et_les_evenements() {
        val j = ApiEme.json(48.77, 2.46, 80.0, now, 432.0, 10.0, "JN18FS")
        assertEquals(432.0, j.getDouble("bande"), 0.0)
        assertEquals(289, j.getJSONArray("serie").length())
        assertEquals(121, j.getJSONArray("mois").length())
        assertEquals(30, j.getJSONArray("jours").length())
        assertTrue(j.getJSONArray("fenetres").length() >= 3)
        assertTrue(j.getJSONArray("evenements").length() >= 4)
        val m = j.getJSONObject("maintenant")
        assertTrue(m.getInt("dist") in 349_000..413_500)
        assertTrue(m.getDouble("illum") in 0.0..1.0)
    }

    @Test fun une_bande_absurde_retombe_sur_144_et_le_minimum_est_borne() {
        val j = ApiEme.json(48.77, 2.46, 0.0, now, 99999.0, 400.0)
        assertEquals(144.0, j.getDouble("bande"), 0.0); assertEquals(60.0, j.getDouble("elMin"), 0.0)
    }

    @Test fun la_reponse_porte_libration_largeur_doppler_et_ecarts_soleil_et_sgr_a() {
        val j = ApiEme.json(48.77, 2.46, 80.0, now, 1296.0, 10.0, "JN18FS", "FN42")
        val m = j.getJSONObject("maintenant")
        assertTrue(m.getDouble("lib") > 0.0 && m.getDouble("largeur") > 0.0)
        assertTrue(m.getDouble("sepSgr") in 0.0..180.0)
        // 30 days: [t, distance, loss, declination, Moon–Sun, Moon–Sgr A*].
        val p = j.getJSONArray("mois").getJSONArray(5)
        assertEquals(6, p.length()); assertTrue(p.getDouble(4) in 0.0..180.0 && p.getDouble(5) in 0.0..180.0)
        // The DX: its own libration, the relative one and the spread, and the curves over each common window.
        val dx = j.getJSONObject("dx")
        assertTrue(dx.getDouble("libDx") > 0.0 && dx.getDouble("largeurPaire") > 0.0 && dx.getDouble("relLib") >= 0.0)
        val c = dx.getJSONArray("communes")
        if (c.length() > 0) {
            val k = c.getJSONObject(0).getJSONArray("courbe")
            assertTrue(k.length() >= 1 && k.getJSONArray(0).length() == 4)
        }
        // Twice the frequency, twice the spread.
        val l = ApiEme.json(48.77, 2.46, 80.0, now, 144.0, 10.0, "JN18FS").getJSONObject("maintenant").getDouble("largeur")
        assertEquals(9.0, m.getDouble("largeur") / l, 0.25)
    }

    @Test fun le_planificateur_donne_une_carte_par_jour_et_les_fenetres_classees() {
        val z = java.time.ZoneId.of("Europe/Paris")
        val j = ApiEme.plan(48.77, 2.46, 80.0, now, 14, 144.0, 10.0, "", z)
        assertEquals(14, j.getJSONArray("parJour").length())
        // The days start at local midnights.
        val t0 = j.getJSONArray("parJour").getJSONObject(0).getLong("t")
        assertEquals(0, java.time.Instant.ofEpochMilli(t0).atZone(z).hour)
        val f = j.getJSONArray("fenetres")
        assertTrue(f.length() >= 8)
        assertTrue(f.getJSONObject(0).getInt("score") >= f.getJSONObject(f.length() - 1).getInt("score"))
        assertTrue(!j.getBoolean("commun") && f.getJSONObject(0).isNull("elDx") && f.getJSONObject(0).isNull("snr"))
        // An unknown length falls back on 30 days; a locator makes the windows common ones.
        val k = ApiEme.plan(48.77, 2.46, 80.0, now, 7, 432.0, 10.0, "fn42", z, ApiEme.stationLiaison(mapOf("p" to "500")))
        assertEquals(30, k.getInt("jours")); assertTrue(k.getBoolean("commun")); assertEquals("FN42", k.getString("dx"))
        assertTrue(!k.getJSONArray("fenetres").getJSONObject(0).isNull("snr"))
        assertTrue(ApiEme.plan(48.77, 2.46, 80.0, now, 14, 144.0, 10.0, "ZZ", z).getBoolean("dxInvalide"))
    }

    @Test fun un_sked_s_exporte_en_ics_avec_le_meme_ecrivain_que_les_passages() {
        val d = now + 3_600_000L; val f = d + 2 * 3_600_000L
        val s = ApiEme.skedIcs(48.77, 2.46, 80.0, d, f, 144.0, "FN42", now)
        assertTrue(s.startsWith("BEGIN:VCALENDAR\r\n") && s.contains("BEGIN:VEVENT") && s.trimEnd().endsWith("END:VCALENDAR"))
        assertTrue(s.contains("DTSTART:20260310T130000Z") && s.contains("DTEND:20260310T150000Z"))
        assertTrue(s.contains("SUMMARY:EME 144 MHz · FN42"))
        assertTrue(s.contains("UID:satme-eme-"))
        // Every line folded at 75 octets.
        assertTrue(s.split("\r\n").all { it.toByteArray().size <= 75 })
    }

    @Test fun sur_la_carte_la_lune_est_au_zenith_de_son_point_et_a_l_horizon_au_bord_de_sa_zone() {
        val j = ApiEme.carte(48.77, 2.46, 80.0, now, "fn42")
        val la = j.getDouble("lat"); val lo = j.getDouble("lon"); val rr = j.getDouble("rayon")
        assertTrue(la in -30.0..30.0 && lo in -180.0..180.0 && rr in 88.8..89.2)
        // Overhead at the sublunar point; on the geometric horizon at the cap's edge (north of the point, along its meridian).
        assertEquals(90.0, fr.f4ioz.satcombo.domain.Lune.azElDeg(la, lo, 0.0, now).second, 0.05)
        val bordLat = if (la + rr <= 90.0) la + rr else 180.0 - la - rr
        val bordLon = if (la + rr <= 90.0) lo else lo + 180.0
        assertEquals(0.0, fr.f4ioz.satcombo.domain.Lune.azElDeg(bordLat, bordLon, 0.0, now).second, 0.05)
        assertEquals("FN42", j.getJSONObject("dx").getString("loc"))
        assertTrue(j.getJSONObject("moi").getDouble("el") in -90.0..90.0)
        // No station, no locator: the Moon alone.
        val k = ApiEme.carte(null, null, 0.0, now, "")
        assertTrue(!k.has("moi") && !k.has("dx"))
    }

    @Test fun les_levers_de_la_lune_donnent_le_vrai_lever_d_une_lune_deja_levee() {
        val a = ApiEme.levers(48.77, 2.46, 80.0, now - 12 * 3_600_000L, 0.0, 36).getJSONArray("fenetres")
        // A moment inside one of those windows: asked then, the window is the same, its rise in the past.
        val w = a.getJSONObject(0)
        val dedans = (w.getLong("lever") + w.getLong("coucher")) / 2
        val b = ApiEme.levers(48.77, 2.46, 80.0, dedans, 0.0).getJSONArray("fenetres").getJSONObject(0)
        assertTrue(b.getLong("lever") < dedans)
        assertEquals(w.getLong("lever").toDouble(), b.getLong("lever").toDouble(), 2_000.0)
        assertEquals(w.getLong("coucher").toDouble(), b.getLong("coucher").toDouble(), 2_000.0)
        assertEquals(w.getLong("tPic").toDouble(), b.getLong("tPic").toDouble(), 60_000.0)
        val tr = b.getJSONArray("trace")
        assertTrue(tr.length() > 10 && tr.getJSONArray(0).length() == 2)
        // A higher limit: shorter windows, inside the others.
        val c = ApiEme.levers(48.77, 2.46, 80.0, dedans, 20.0).getJSONArray("fenetres")
        if (c.length() > 0) assertTrue(c.getJSONObject(0).getLong("lever") >= b.getLong("lever"))
        assertEquals(60.0, ApiEme.levers(48.77, 2.46, 80.0, now, 99.0).getDouble("elMin"), 0.0)
    }
}

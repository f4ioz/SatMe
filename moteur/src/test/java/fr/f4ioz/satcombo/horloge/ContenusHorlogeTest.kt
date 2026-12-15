package fr.f4ioz.satcombo.horloge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContenusHorlogeTest {
    private val t0 = 1_800_000_000_000L
    private val o = OptionsHorloge()
    private fun ctx(dt: Long = 0, p: PassageHorloge? = PassageHorloge("RS-44", t0 + 243_000, t0 + 900_000), f: (ContexteHorloge) -> ContexteHorloge = { it }) =
        f(ContexteHorloge(t0 + dt, passage = p))

    @Test fun `le passage a venir est bleu avec son compte a rebours`() {
        val a = ContenusHorloge.construit(ctx(), o).apps.single { it.nom == ContenusHorloge.APP_PASSAGE }
        assertEquals("RS-44 AOS 4:03", a.texte); assertEquals(ContenusHorloge.BLEU, a.couleur)
    }

    @Test fun `pendant le passage elevation et LOS vert puis ambre a moins d'une minute`() {
        val vert = ContenusHorloge.construit(ctx(300_000) { it.copy(elevationDeg = 34.4) }, OptionsHorloge(passageFixe = false)).apps.single { it.nom == ContenusHorloge.APP_PASSAGE }
        assertEquals("RS-44 El 34° LOS 10:00", vert.texte); assertEquals(ContenusHorloge.VERT, vert.couleur)
        val ambre = ContenusHorloge.construit(ctx(850_000), o).apps.single { it.nom == ContenusHorloge.APP_PASSAGE }
        assertEquals("RS-44 LOS 0:50", ambre.texte); assertEquals(ContenusHorloge.AMBRE, ambre.couleur)
        assertTrue("passage fini : retiré", ContenusHorloge.APP_PASSAGE in ContenusHorloge.construit(ctx(901_000), o).retire)
    }

    @Test fun `frequence QSO et FT4 avec la station la plus pressee et le mot demo`() {
        val c = ContexteHorloge(t0, demo = true, rxHz = 435_612_000, txHz = 145_993_000, mode = "USB-D", qsoJour = 12, dernierQso = "F0GOW",
            stationsFt = 37, cqFt = 9, appelants = listOf("F0GOW" to 42L, "PD7JVW" to null))
        val r = ContenusHorloge.construit(c, o).apps.associateBy { it.nom }
        assertEquals("RX 435.612 TX 145.993 USB-D (démo)", r[ContenusHorloge.APP_FREQ]!!.texte)
        assertEquals("QSO 12 F0GOW (démo)", r[ContenusHorloge.APP_QSO]!!.texte)
        assertEquals("FT 37 st 9 CQ F0GOW 0:42 (démo)", r[ContenusHorloge.APP_FT]!!.texte)
        assertTrue(r.values.all { it.vie == 30 })
    }

    @Test fun `une case decochee retire l'application rien a dire retire aussi`() {
        val c = ContexteHorloge(t0, rxHz = 435_612_000)
        val r = ContenusHorloge.construit(c, OptionsHorloge(freq = false))
        assertTrue(ContenusHorloge.APP_FREQ in r.retire && r.apps.none { it.nom == ContenusHorloge.APP_FREQ })
        assertTrue(ContenusHorloge.APP_QSO in ContenusHorloge.construit(c, o).retire)
    }

    @Test fun `les indicateurs TX rouge tout deverrouille ambre probleme rouge`() {
        val i = ContenusHorloge.construit(ContexteHorloge(t0, emission = true, autoActive = true, probleme = true), o).indicateurs.associateBy { it.n }
        assertEquals(ContenusHorloge.ROUGE, i[1]!!.couleur); assertEquals(ContenusHorloge.AMBRE, i[2]!!.couleur); assertEquals(ContenusHorloge.ROUGE, i[3]!!.couleur)
        val e = ContenusHorloge.construit(ContexteHorloge(t0), o).indicateurs
        assertTrue(e.all { it.couleur == null })
        assertTrue(ContenusHorloge.construit(ContexteHorloge(t0, emission = true), OptionsHorloge(indicateurs = false)).indicateurs.isEmpty())
    }

    @Test fun `les evenements partent une fois et le premier regard est muet`() {
        val d = DetecteurEvenements()
        val p = PassageHorloge("RS-44", t0 + 400_000, t0 + 900_000)
        assertTrue("premier regard : muet", d.evenements(ContexteHorloge(t0, passage = p, qsoJour = 3, dernierQso = "A", appelants = listOf("X" to null)), o).isEmpty())
        assertTrue(d.evenements(ContexteHorloge(t0 + 50_000, passage = p, qsoJour = 3, dernierQso = "A", appelants = listOf("X" to null)), o).isEmpty())
        assertEquals(listOf("AOS 5 MIN RS-44"), d.evenements(ContexteHorloge(t0 + 100_000, passage = p, qsoJour = 3, dernierQso = "A"), o).map { it.texte })
        assertTrue("une seule fois", d.evenements(ContexteHorloge(t0 + 110_000, passage = p, qsoJour = 3, dernierQso = "A"), o).isEmpty())
        assertEquals(listOf("AOS RS-44"), d.evenements(ContexteHorloge(t0 + 401_000, passage = p, qsoJour = 3, dernierQso = "A"), o).map { it.texte })
        assertEquals(listOf("QSO F0GOW NOTE"), d.evenements(ContexteHorloge(t0 + 402_000, passage = p, qsoJour = 4, dernierQso = "F0GOW"), o).map { it.texte })
        assertEquals(listOf("PD7JVW M'APPELLE"), d.evenements(ContexteHorloge(t0 + 403_000, passage = p, qsoJour = 4, dernierQso = "F0GOW", appelants = listOf("PD7JVW" to 30L)), o).map { it.texte })
        assertEquals(listOf("STOP"), d.evenements(ContexteHorloge(t0 + 404_000, passage = p, qsoJour = 4, dernierQso = "F0GOW", appelants = listOf("PD7JVW" to 30L), stops = 1), o).map { it.texte })
        assertTrue(d.evenements(ContexteHorloge(t0 + 405_000, passage = p, qsoJour = 4, dernierQso = "F0GOW", stops = 1), OptionsHorloge(notifAppel = false)).isEmpty())
    }

    @Test fun `un passage deja en cours au premier regard n'est pas annonce`() {
        val d = DetecteurEvenements(); val p = PassageHorloge("ISS", t0 - 10_000, t0 + 400_000)
        assertTrue(d.evenements(ContexteHorloge(t0, passage = p), o).isEmpty())
        assertTrue(d.evenements(ContexteHorloge(t0 + 1_000, passage = p), o).isEmpty())
    }

    @Test fun `les comptes a rebours`() {
        assertEquals("0:05", ContenusHorloge.compte(5_000)); assertEquals("4:03", ContenusHorloge.compte(243_000)); assertEquals("1h12", ContenusHorloge.compte(4_320_000))
    }

    // ---- the fixed pass page
    private fun enPassage(dt: Long = 300_000, el: Double? = 45.0) = ctx(dt) { it.copy(elevationDeg = el) }

    @Test fun `la barre d'elevation va du vert en bas au rouge en haut`() {
        assertEquals(1, ContenusHorloge.rangeesElevation(0.0)); assertEquals(4, ContenusHorloge.rangeesElevation(45.0)); assertEquals(8, ContenusHorloge.rangeesElevation(90.0))
        assertEquals(ContenusHorloge.VERT, ContenusHorloge.couleurElevation(3.0)); assertEquals(ContenusHorloge.ROUGE, ContenusHorloge.couleurElevation(88.0))
        assertEquals(8, ContenusHorloge.ECHELLE_ELEVATION.toSet().size)
        val d = org.json.JSONArray(ContenusHorloge.dessinPassage(45.0, 243_000))
        assertEquals(10, d.length())
        assertEquals("[0,7,2,1,\"#3DDC84\"]", d.getJSONObject(0).getJSONArray("df").toString())
        assertEquals("#14202E", d.getJSONObject(7).getJSONArray("df").getString(4))   // row 5 from the bottom: unlit at 45°
        assertEquals("45", d.getJSONObject(8).getJSONArray("dt").getString(2)); assertEquals("4:03", d.getJSONObject(9).getJSONArray("dt").getString(2))
        assertEquals(17, d.getJSONObject(9).getJSONArray("dt").getInt(0))
    }

    @Test fun `pendant un passage suivi une seule page fixe reste, les autres sont retirees`() {
        val r = ContenusHorloge.construit(enPassage().copy(rxHz = 435_612_000, qsoJour = 3, dernierQso = "F0GOW", emission = true), o)
        assertEquals(listOf(ContenusHorloge.APP_PASSAGE), r.apps.map { it.nom })
        assertTrue(r.apps.single().dessin != null && r.apps.single().rapide)
        assertTrue(ContenusHorloge.APP_HEURE in r.retire && ContenusHorloge.APP_FREQ in r.retire && ContenusHorloge.APP_PASSAGE !in r.retire)
        assertEquals(ContenusHorloge.ROUGE, r.indicateurs.first { it.n == 1 }.couleur)
        // The option unticked, or no elevation known, or the pass not begun: the loop as before.
        assertTrue(ContenusHorloge.construit(enPassage(), OptionsHorloge(passageFixe = false)).apps.size > 1)
        assertTrue(ContenusHorloge.construit(enPassage(el = null), o).apps.size > 1)
        assertTrue(ContenusHorloge.construit(enPassage(dt = 0), o).apps.size > 1)
    }

    @Test fun `le temps restant devient ambre sous une minute`() {
        assertEquals("0:50", ContenusHorloge.texteLos(50_000)); assertEquals(ContenusHorloge.AMBRE, ContenusHorloge.couleurLos(50_000)); assertEquals(ContenusHorloge.BLANC, ContenusHorloge.couleurLos(61_000))
    }

    @Test fun `sur la page fixe seuls un contact note qui clignote et STOP passent`() {
        val d = DetecteurEvenements()
        val p = PassageHorloge("RS-44", t0 - 100_000, t0 + 900_000)
        fun c(dt: Long, f: (ContexteHorloge) -> ContexteHorloge = { it }) = f(ContexteHorloge(t0 + dt, passage = p, elevationDeg = 40.0, qsoJour = 3, dernierQso = "A"))
        d.evenements(c(0), o)
        val l = d.evenements(c(1000) { it.copy(qsoJour = 4, dernierQso = "F0GOW", appelants = listOf("PD7JVW" to 30L), stops = 1) }, o)
        assertEquals(listOf("F0GOW", "STOP"), l.map { it.texte })
        assertEquals(300, l[0].clignoteMs); assertEquals(null, l[0].icone); assertTrue(l[0].json().contains("\"blinkText\":300"))
        assertTrue("indicatif trop long : défile, sans clignoter", ContenusHorloge.flashContact("DL1ABC/MM/P").let { it.clignoteMs == null && it.vitesse == 60 })
        // Without the fixed page the old messages come back.
        val d2 = DetecteurEvenements(); val o2 = OptionsHorloge(passageFixe = false)
        d2.evenements(c(0), o2)
        assertEquals(listOf("QSO F0GOW NOTE", "PD7JVW M'APPELLE"), d2.evenements(c(1000) { it.copy(qsoJour = 4, dernierQso = "F0GOW", appelants = listOf("PD7JVW" to 30L)) }, o2).map { it.texte })
    }
}

class ContenusHorlogeSuiteTest {
    private val t0 = 1_800_000_000_000L

    @Test fun `le passage porte Kepler et une barre de progression de l'AOS au LOS`() {
        val p = PassageHorloge("RS-44", t0 - 300_000, t0 + 300_000)
        val a = ContenusHorloge.construit(ContexteHorloge(t0, passage = p), OptionsHorloge()).apps.single { it.nom == ContenusHorloge.APP_PASSAGE }
        assertEquals(ContenusHorloge.ICONE_KEPLER, a.icone); assertEquals(50, a.progression)
        val j = org.json.JSONObject(a.json()); assertEquals(50, j.getInt("progress")); assertEquals("satme_kepler", j.getString("icon"))
    }

    @Test fun `l'heure et la date sont des applications SatMe, en UTC ou en heure locale`() {
        val paris = java.util.TimeZone.getTimeZone("Europe/Paris")
        val c = ContexteHorloge(t0, fuseau = paris)
        val utc = ContenusHorloge.construit(c, OptionsHorloge(utc = true)).apps.associateBy { it.nom }
        assertEquals("08:00", utc[ContenusHorloge.APP_HEURE]!!.texte); assertEquals(ContenusHorloge.ICONE_LOGO, utc[ContenusHorloge.APP_HEURE]!!.icone)
        assertEquals(ContenusHorloge.CYAN, utc[ContenusHorloge.APP_HEURE]!!.couleur)
        val loc = ContenusHorloge.construit(c, OptionsHorloge(utc = false)).apps.associateBy { it.nom }
        assertEquals(ContenusHorloge.heure(c, OptionsHorloge(utc = false)), loc[ContenusHorloge.APP_HEURE]!!.texte)
        assertEquals(ContenusHorloge.BLANC, loc[ContenusHorloge.APP_HEURE]!!.couleur)
        // The date is drawn (a calendar, the day, the month), never a text.
        val j = org.json.JSONObject(utc[ContenusHorloge.APP_DATE]!!.json())
        assertTrue(!j.has("text")); assertEquals(3, j.getJSONArray("draw").length()); assertTrue(utc[ContenusHorloge.APP_DATE]!!.texte.matches(Regex("\\d\\d [A-Z]{3}")))
    }

    @Test fun `sans les icones a gauche le texte a toute la largeur, le signe TX garde le sien`() {
        val c = ContexteHorloge(t0, emission = true, rxHz = 435_612_000)
        val avec = ContenusHorloge.construit(c, OptionsHorloge()).apps.associateBy { it.nom }
        assertEquals(ContenusHorloge.ICONE_LOGO, avec[ContenusHorloge.APP_HEURE]!!.icone); assertEquals(3, org.json.JSONObject(avec[ContenusHorloge.APP_DATE]!!.json()).getJSONArray("draw").length())
        val sans = ContenusHorloge.construit(c, OptionsHorloge(icones = false)).apps.associateBy { it.nom }
        assertTrue(sans.values.filter { it.nom != ContenusHorloge.APP_TX }.all { it.icone == null })
        assertEquals(ContenusHorloge.ICONE_ALERTE, sans[ContenusHorloge.APP_TX]!!.icone)
        // The date is drawn without the calendar: two texts, no bitmap.
        val d = org.json.JSONObject(sans[ContenusHorloge.APP_DATE]!!.json()).getJSONArray("draw")
        assertEquals(2, d.length()); assertTrue(!d.toString().contains("\"db\""))
    }

    @Test fun `le style du texte et la vitesse de defilement sont envoyes, pas sur une couleur d'etat`() {
        val p = PassageHorloge("RS-44", t0 - 300_000, t0 + 20_000)
        val c = ContexteHorloge(t0, passage = p, rxHz = 435_612_000)
        val arc = ContenusHorloge.construit(c, OptionsHorloge(style = "arcenciel", vitesse = 150)).apps.associateBy { it.nom }
        assertTrue(org.json.JSONObject(arc[ContenusHorloge.APP_FREQ]!!.json()).getBoolean("rainbow"))
        assertEquals(150, org.json.JSONObject(arc[ContenusHorloge.APP_FREQ]!!.json()).getInt("scrollSpeed"))
        assertTrue("less than a minute to LOS: the amber stays", !org.json.JSONObject(arc[ContenusHorloge.APP_PASSAGE]!!.json()).has("rainbow"))
        val deg = ContenusHorloge.construit(c, OptionsHorloge(style = "degrade")).apps.associateBy { it.nom }
        assertEquals(2, org.json.JSONObject(deg[ContenusHorloge.APP_FREQ]!!.json()).getJSONArray("gradient").length())
        assertTrue(!org.json.JSONObject(ContenusHorloge.construit(c, OptionsHorloge()).apps.single { it.nom == ContenusHorloge.APP_FREQ }.json()).has("scrollSpeed"))
    }

    @Test fun `azimut elevation, Doppler et indicatif sont des applications a choisir`() {
        val c = ContexteHorloge(t0, rxHz = 435_612_000, elevationDeg = 41.6, azimutDeg = 123.4, dopplerHz = -3_240, indicatif = "F4IOZ", locator = "JN18eu")
        val r = ContenusHorloge.construit(c, OptionsHorloge(station = true)).apps.associateBy { it.nom }
        assertEquals("AZ 123 EL 42", r[ContenusHorloge.APP_AZEL]!!.texte)
        assertEquals("DOP -3.2K", r[ContenusHorloge.APP_DOPPLER]!!.texte)
        assertEquals("F4IOZ JN18EU".uppercase(), r[ContenusHorloge.APP_STATION]!!.texte.uppercase())
        // The callsign line is off by default; nothing without a pass or a Doppler reading.
        val d = ContenusHorloge.construit(ContexteHorloge(t0, indicatif = "F4IOZ"), OptionsHorloge())
        assertTrue(ContenusHorloge.APP_STATION in d.retire && ContenusHorloge.APP_AZEL in d.retire && ContenusHorloge.APP_DOPPLER in d.retire)
    }

    @Test fun `la barre sous l'heure suit les secondes de la minute`() {
        val a = ContenusHorloge.construit(ContexteHorloge(t0 + 30_000), OptionsHorloge()).apps.single { it.nom == ContenusHorloge.APP_HEURE }
        assertEquals(50, a.progression)
    }

    @Test fun `le signe TX est une application, avec le signe d'alerte, seulement a l'emission`() {
        val r = ContenusHorloge.construit(ContexteHorloge(t0, emission = true), OptionsHorloge()).apps.associateBy { it.nom }
        assertEquals("TX", r[ContenusHorloge.APP_TX]!!.texte); assertEquals(ContenusHorloge.ICONE_ALERTE, r[ContenusHorloge.APP_TX]!!.icone)
        assertTrue(ContenusHorloge.APP_TX in ContenusHorloge.construit(ContexteHorloge(t0), OptionsHorloge()).retire)
    }

    @Test fun `la duree de chaque application se regle`() {
        val a = ContenusHorloge.construit(ContexteHorloge(t0, rxHz = 435_612_000), OptionsHorloge(durees = mapOf(ContenusHorloge.APP_FREQ to 9))).apps.single { it.nom == ContenusHorloge.APP_FREQ }
        assertEquals(9, a.duree); assertEquals(ContenusHorloge.ICONE_DOPPLER, a.icone)
    }

    @Test fun `une blague des mascottes toutes les vingt minutes, jamais pendant une emission, desactivable`() {
        val d = DetecteurEvenements(); val o = OptionsHorloge()
        assertTrue(d.evenements(ContexteHorloge(t0), o).isEmpty())
        assertTrue(d.evenements(ContexteHorloge(t0 + 19 * 60_000L), o).isEmpty())
        val b = d.evenements(ContexteHorloge(t0 + 20 * 60_000L), o).single()
        assertTrue(b.texte, b.texte.contains(":")); assertEquals(6, b.duree)
        assertTrue(d.evenements(ContexteHorloge(t0 + 25 * 60_000L), o).isEmpty())
        assertTrue("pas en émission", d.evenements(ContexteHorloge(t0 + 41 * 60_000L, emission = true), o).isEmpty())
        assertEquals(1, d.evenements(ContexteHorloge(t0 + 42 * 60_000L), o).size)
        val s = DetecteurEvenements(); s.evenements(ContexteHorloge(t0), OptionsHorloge(humour = false))
        assertTrue(s.evenements(ContexteHorloge(t0 + 21 * 60_000L), OptionsHorloge(humour = false)).isEmpty())
    }

    @Test fun `les salutations`() {
        assertEquals("SATME PRET", ContenusHorloge.bienvenue().texte); assertEquals("A BIENTOT", ContenusHorloge.auRevoir().texte)
    }

    @Test fun `les sprites sont des 8 par 8, en GIF et en bitmap`() {
        assertEquals(7, SpritesHorloge.TOUS.size)
        for (s in SpritesHorloge.TOUS) {
            assertEquals(s.nom, 64, s.pixels(0).size)
            val g = SpritesHorloge.gif(s)
            assertEquals("GIF89a", g.copyOfRange(0, 6).toString(Charsets.US_ASCII)); assertTrue(s.nom, g.size < 2_000)
        }
        val b = org.json.JSONObject(SpritesHorloge.bitmap("satme_gamma")!!).getJSONArray("db")
        assertEquals(8, b.getInt(2)); assertEquals(64, b.getJSONArray(4).length()); assertEquals(0x4FC3FF, b.getJSONArray(4).getInt(17))
        assertEquals(null, SpritesHorloge.bitmap("inconnu"))
    }
}

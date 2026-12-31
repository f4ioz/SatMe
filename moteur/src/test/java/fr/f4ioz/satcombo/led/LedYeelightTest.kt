package fr.f4ioz.satcombo.led

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LedYeelightTest {
    /** A pretend lamp: keeps the orders and answers like the real one. */
    private class Lampe(var etat: List<String> = listOf("on", "30", "255", "4000", "2", "0", "0")) : CanalYeelight {
        val ordres = ArrayList<Pair<Long, String>>(); var casse = false; var fermee = false; var t = { 0L }
        override fun requete(ligne: String, id: Int): JSONObject {
            if (casse) throw IOException("coupé")
            val o = JSONObject(ligne); ordres += t() to o.getString("method") + " " + o.getJSONArray("params").toString()
            return if (o.getString("method") == "get_prop") JSONObject().put("id", id).put("result", JSONArray(etat)) else JSONObject().put("id", id).put("result", JSONArray(listOf("ok")))
        }
        override fun ferme() { fermee = true }
        fun noms() = ordres.map { it.second.substringBefore(' ') }
    }

    private var t = 1_000_000L
    private fun pilote(l: Lampe, ouvre: () -> Boolean = { true }): PiloteYeelight { l.t = { t }; return PiloteYeelight({ if (ouvre()) l else null }, { t }) }
    private fun avance(p: PiloteYeelight, secondes: Int, surveille: Boolean = false) = repeat(secondes * 4) { p.tic(surveille); t += 250 }

    private class Disque(var v: String? = null) : MemoirePose { override fun lis() = v; override fun ecris(v: String?) { this.v = v } }
    private fun piloteM(l: Lampe, m: MemoirePose): PiloteYeelight { l.t = { t }; return PiloteYeelight({ l }, { t }, memoire = m) }
    private val orange = listOf("on", "25", "${0xFF5500}", "4000", "1", "0", "0", "0")

    @Test fun `apres un redemarrage la couleur posee par SatMe est reconnue et l'etat d'avant remis`() {
        val disque = Disque(); val l = Lampe(listOf("on", "30", "255", "3200", "2", "0", "0", "0"))
        val p1 = piloteM(l, disque); p1.demande(Consigne.Fixe(0xFF5500, 25)); avance(p1, 5)
        assertNotNull("posee avant le premier ordre", disque.v)
        // the program dies here (no arrete); the lamp stays orange
        l.etat = orange; l.ordres.clear()
        val p2 = piloteM(l, disque); avance(p2, 6)
        assertEquals(listOf("get_prop", "set_scene"), l.noms()); assertEquals("set_scene [\"ct\",3200,30]", l.ordres.last().second)
        assertNull("pose oubliee", disque.v)
    }

    @Test fun `une couleur posee a la main n'est jamais touchee`() {
        val disque = Disque(Pose(setOf(0xFF5500), 25, false, EtatBande(false, 50, 0xFFFFFF, 4000, true)).json())
        val l = Lampe(listOf("on", "80", "${0x00FF00}", "4000", "1", "0", "0", "0")); val p = piloteM(l, disque)
        avance(p, 10); assertEquals(listOf("get_prop"), l.noms()); assertNull(disque.v)
        val l2 = Lampe(listOf("on", "100", "255", "4000", "2", "0", "0", "0")); disque.v = Pose(setOf(0xFF5500), 25, false, null).json()
        avance(piloteM(l2, disque), 10); assertEquals("blanc de l'utilisateur", listOf("get_prop"), l2.noms())
    }

    @Test fun `sans avant connu la couleur de SatMe est eteinte et un flux orphelin est arrete`() {
        val disque = Disque(Pose(setOf(0x3399FF), null, true, null).json())
        val l = Lampe(listOf("on", "20", "${0x3399FF}", "4000", "1", "1", "0", "0")); avance(piloteM(l, disque), 8)
        assertEquals(listOf("get_prop", "stop_cf", "set_power"), l.noms())
    }

    @Test fun `la bande est relue une fois par minute au plus et pas pendant une consigne qui change`() {
        val l = Lampe(); val p = pilote(l); avance(p, 150, surveille = true)
        assertEquals(3, l.noms().count { it == "get_prop" })
        val l2 = Lampe(); val p2 = pilote(l2); p2.demande(Consigne.Fixe(0xFF0000, 50)); avance(p2, 125)
        assertEquals("avant puis une relecture par minute", 3, l2.noms().count { it == "get_prop" })
    }

    @Test fun `une liaison refaite relit l'etat tout de suite`() {
        val l = Lampe(); var ouvert = true; val p = pilote(l) { ouvert }
        avance(p, 5, surveille = true); assertEquals(1, l.noms().count { it == "get_prop" })
        l.casse = true; p.demandeLecture(); avance(p, 5, surveille = true); l.casse = false; avance(p, 8, surveille = true)
        assertEquals(2, l.noms().count { it == "get_prop" })
    }

    @Test fun `un refus de la bande sur l'ordre de retour est reessaye`() {
        val l = object : CanalYeelight {
            val noms = ArrayList<String>(); var refus = 2
            override fun requete(ligne: String, id: Int): JSONObject {
                val o = JSONObject(ligne); noms += o.getString("method")
                if (o.getString("method") == "get_prop") return JSONObject().put("id", id).put("result", JSONArray(listOf("on", "30", "255", "3200", "2", "0")))
                if (o.getString("method") == "set_scene" && o.getJSONArray("params")[0] == "ct" && refus-- > 0) return JSONObject().put("id", id).put("error", JSONObject().put("message", "busy"))
                return JSONObject().put("id", id).put("result", JSONArray(listOf("ok")))
            }
            override fun ferme() {}
        }
        val p = PiloteYeelight({ l }, { t }); p.demande(Consigne.Fixe(0xFF0000, 60)); avance(p, 4); p.demande(null); avance(p, 12)
        assertEquals(3, l.noms.count { it == "set_scene" } - 1); assertFalse(p.aSauvegarde)
    }

    @Test fun `un ordre par seconde au plus et la derniere consigne gagne`() {
        val l = Lampe(); val p = pilote(l)
        p.demande(Consigne.Fixe(0xFF0000, 50)); avance(p, 1)
        p.demande(Consigne.Fixe(0x00FF00, 50)); p.demande(Consigne.Fixe(0x0000FF, 40)); p.demande(Consigne.Fixe(0xFFFF00, 30))
        avance(p, 10)
        val temps = l.ordres.map { it.first }
        assertTrue(temps.zipWithNext().all { (a, b) -> b - a >= 1000 })
        assertTrue(l.ordres.last().second, l.ordres.last().second.contains("16776960,30"))
        assertFalse("les consignes écrasées ne partent pas", l.ordres.any { it.second.contains("65280") })
        assertTrue(l.ordres.size <= 5)
    }

    @Test fun `l'etat d'avant est lu puis remis quand l'effet finit`() {
        val l = Lampe(listOf("on", "30", "255", "3200", "2", "0", "0")); val p = pilote(l)
        p.demande(Consigne.Fixe(0xFF0000, 60)); avance(p, 4)
        assertEquals(listOf("get_prop", "set_scene"), l.noms().take(2)); assertTrue(p.aSauvegarde)
        p.demande(null); avance(p, 4)
        assertEquals("set_scene [\"ct\",3200,30]", l.ordres.last().second); assertFalse(p.aSauvegarde)
        val n = l.ordres.size; avance(p, 20); assertEquals("au repos, rien ne part", n, l.ordres.size)
    }

    @Test fun `une bande eteinte est eteinte de nouveau et une couleur est remise`() {
        val l = Lampe(listOf("off", "50", "255", "4000", "2", "0", "0")); val p = pilote(l)
        p.demande(Consigne.Fixe(0xFF0000, 60)); avance(p, 3); p.demande(null); avance(p, 3)
        assertTrue(l.ordres.last().second, l.ordres.last().second.startsWith("set_power [\"off\""))
        val l2 = Lampe(listOf("on", "80", "65280", "4000", "1", "120", "100")); val p2 = pilote(l2)
        p2.demande(Consigne.Fixe(0xFF0000, 60)); avance(p2, 3); p2.demande(null); avance(p2, 3)
        assertEquals("set_scene [\"color\",65280,80]", l2.ordres.last().second)
    }

    @Test fun `une sequence en cours est arretee avant la remise en place`() {
        val l = Lampe(); val p = pilote(l)
        p.demande(EffetsLed.pulsation(60_000, 50)); avance(p, 4)
        assertTrue(l.noms().contains("start_cf"))
        p.demande(null); avance(p, 4)
        assertEquals(listOf("stop_cf", "set_scene"), l.noms().takeLast(2))
    }

    @Test fun `une bande qui ne repond pas est reessayee puis tout reprend`() {
        val l = Lampe(); var ouverte = false; val p = pilote(l) { ouverte }
        p.demande(Consigne.Fixe(0xFF0000, 60)); avance(p, 8)
        assertEquals(false, p.joignable); assertTrue(l.ordres.isEmpty()); assertEquals("ne répond pas", p.texteEtat())
        ouverte = true; avance(p, 8)
        assertEquals(true, p.joignable); assertTrue(l.noms().contains("set_scene"))
        // The link breaks in the middle: closed, opened again, the order is sent again.
        l.casse = true; p.demande(Consigne.Fixe(0x00FF00, 60)); avance(p, 4); assertEquals(false, p.joignable); assertTrue(l.fermee)
        l.casse = false; avance(p, 10); assertTrue(l.ordres.any { it.second.contains("65280") })
    }

    @Test fun `la lecture de l'etat se dit en francais`() {
        val l = Lampe(listOf("on", "60", "65280", "4000", "1", "120", "100")); val p = pilote(l)
        p.demandeLecture(); avance(p, 3)
        assertEquals("répond : allumée, 60 %, vert", p.texteEtat())
        assertEquals("pas encore lue", pilote(Lampe()).texteEtat())
        assertEquals("allumée, 30 %, blanc chaud", EtatBande(true, 30, 0, 2700, true).texte())
        assertEquals("éteinte", EtatBande(false, 30, 0, 2700, true).texte())
    }

    @Test fun `arrete remet l'etat d'avant tout de suite`() {
        val l = Lampe(); val p = pilote(l)
        p.demande(Consigne.Fixe(0xFF0000, 60)); avance(p, 3)
        p.arrete(); assertEquals("set_scene [\"ct\",4000,30]", l.ordres.last().second); assertFalse(p.aSauvegarde)
    }

    @Test fun `un quota depasse met en pause sans perdre l'ordre`() {
        var quota = true
        val l = object : CanalYeelight {
            val vus = ArrayList<String>()
            override fun requete(ligne: String, id: Int): JSONObject {
                val m = JSONObject(ligne).getString("method"); vus += m
                return when {
                    m == "get_prop" -> JSONObject().put("id", id).put("result", JSONArray(listOf("on", "30", "255", "4000", "2", "0", "0")))
                    quota -> { quota = false; JSONObject().put("id", id).put("error", JSONObject().put("code", -1).put("message", "client quota exceeded")) }
                    else -> JSONObject().put("id", id).put("result", JSONArray(listOf("ok")))
                }
            }
            override fun ferme() {}
        }
        val p = PiloteYeelight({ l }, { t }); p.demande(Consigne.Fixe(0xFF0000, 60)); avance(p, 12)
        assertEquals(listOf("get_prop", "set_scene", "set_scene"), l.vus)
    }

    // ---- the effects

    private fun c(t: Long, f: ContexteLed.() -> ContexteLed = { this }) = ContexteLed(t).f()
    private val tout = OptionsLed(true, true, true, true, true, 60)

    @Test fun `tout est coche a zero et rien ne s'allume`() {
        val e = EffetsLed(); val o = OptionsLed()
        assertEquals(OptionsLed(false, false, false, false, false, 60), o)
        assertNull(e.consigne(ContexteLed(0, emission = true, elevationDeg = 40.0, aosMs = 50_000), o))
    }

    @Test fun `les priorites sont emission puis flashs puis compte a rebours puis passage`() {
        val e = EffetsLed()
        val passage = ContexteLed(1_000, elevationDeg = 45.0, auSoleil = true, aosMs = 500)
        assertTrue(e.consigne(passage, tout) is Consigne.Fixe)
        val attente = ContexteLed(1_000, aosMs = 61_000)
        assertTrue(e.consigne(attente, tout) is Consigne.Sequence)
        // A caller: flash over the countdown, then the countdown again.
        e.consigne(attente.copy(appelants = emptySet()), tout)
        val f = e.consigne(attente.copy(appelants = setOf("F1ABC")), tout) as Consigne.Sequence
        assertEquals(6, f.compte)
        // On the air: red over the flash.
        assertEquals(Consigne.Fixe(EffetsLed.ROUGE, 60), e.consigne(attente.copy(appelants = setOf("F1ABC"), emission = true), tout))
        assertEquals(f, e.consigne(attente.copy(maintenantMs = 1_500, appelants = setOf("F1ABC")), tout))
        e.flashApplique(f, 1_000)
        assertTrue(e.consigne(attente.copy(maintenantMs = 3_000, appelants = setOf("F1ABC")), tout) is Consigne.Sequence)
        assertNull(e.consigne(ContexteLed(100_000), tout))
    }

    @Test fun `chaque effet a sa case`() {
        val passage = ContexteLed(1_000, elevationDeg = 45.0, aosMs = 5_000, emission = true)
        assertNull(EffetsLed().consigne(passage, OptionsLed()))
        assertTrue(EffetsLed().consigne(passage, OptionsLed(emission = true)) is Consigne.Fixe)
        assertNull(EffetsLed().consigne(passage.copy(emission = false), OptionsLed(emission = true)))
        val e = EffetsLed(); val o = OptionsLed(appel = true)
        assertNull(e.consigne(ContexteLed(1, appelants = setOf("A")), o))
        assertNull("la première lecture n'est pas une nouveauté", e.consigne(ContexteLed(2, appelants = setOf("A")), o))
        assertNotNull(e.consigne(ContexteLed(3, appelants = setOf("A", "B")), o))
        val n = EffetsLed(); val on = OptionsLed(nouveau = true)
        n.consigne(ContexteLed(1, connus = setOf("P:France")), on)
        val r = n.consigne(ContexteLed(2, connus = setOf("P:France", "C:JN18")), on) as Consigne.Sequence
        assertEquals(6, r.pas.size); assertEquals(2_000, r.pas.sumOf { it.dureeMs }) // a turn of the wheel in 2 s (333 ms × 6)
    }

    @Test fun `la teinte suit l'elevation et l'eclipse est bleue`() {
        val bas = EffetsLed.couleurPassage(2.0, true, 60); val haut = EffetsLed.couleurPassage(88.0, true, 60)
        assertTrue(haut.lum > bas.lum)
        assertEquals("orange", Yeelight.nomCouleur(bas.rgb)); assertEquals("jaune", Yeelight.nomCouleur(haut.rgb))
        assertTrue(Yeelight.nomCouleur(EffetsLed.couleurPassage(45.0, false, 60).rgb) in setOf("bleu", "violet", "cyan"))
        assertTrue(EffetsLed.couleurPassage(90.0, true, 30).lum <= 30)
    }

    @Test fun `la pulsation s'accelere et ne change qu'a chaque palier de dix secondes`() {
        fun periode(r: Long) = EffetsLed.pulsation(r, 50).pas.sumOf { it.dureeMs }
        assertTrue(periode(110_000) > periode(60_000)); assertTrue(periode(60_000) > periode(5_000))
        assertEquals(EffetsLed.pulsation(53_000, 50), EffetsLed.pulsation(51_000, 50))
    }

    @Test fun `l'essai est un flash de deux secondes sans les cases`() {
        val e = EffetsLed(); e.essai(1_000, 40)
        val s = e.consigne(ContexteLed(1_500), OptionsLed()) as Consigne.Sequence
        assertEquals(2_000L, s.dureeMs)
        // The lamp is slow to answer: the two seconds count from the moment it took the flash.
        assertTrue(e.essaiEnCours(6_000)); e.flashApplique(s, 6_000)
        assertTrue(e.essaiEnCours(7_900)); assertFalse(e.essaiEnCours(8_200)); assertNull(e.consigne(ContexteLed(8_500), OptionsLed()))
    }

    @Test fun `la recherche SSDP lit la reponse et refuse une adresse publique`() {
        val ok = "HTTP/1.1 200 OK\r\nCache-Control: max-age=3584\r\nLocation: yeelight://127.0.0.1:55443\r\nid: 0x1\r\nmodel: strip1\r\nname: Bureau\r\n\r\n"
        assertEquals(Yeelight.Trouvee("127.0.0.1:55443", "strip1", "Bureau"), Yeelight.analyseSsdp(ok))
        assertNull(Yeelight.analyseSsdp(ok.replace("127.0.0.1", "8.8.8.8"))); assertNull(Yeelight.analyseSsdp("HTTP/1.1 200 OK\r\n\r\n"))
    }

    @Test fun `les ordres sont ceux de la specification`() {
        val o = JSONObject(Yeelight.commande(3, "get_prop", listOf("power", "bright")))
        assertEquals(3, o.getInt("id")); assertEquals("get_prop", o.getString("method")); assertEquals("[\"power\",\"bright\"]", o.getJSONArray("params").toString())
        assertEquals(listOf<Any>(6, 1, "200,1,10502384,60,200,1,10502384,1"), Yeelight.parametresFlux(EffetsLed.flashs(0xA040F0, 60)))
    }
}

package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.horloge.ContexteHorloge
import fr.f4ioz.satcombo.horloge.PassageHorloge
import fr.f4ioz.satcombo.horloge.TransportAwtrix
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HorlogeAwtrixPcTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Faux : TransportAwtrix {
        val posts = ArrayList<Pair<String, String>>(); val fichiers = ArrayList<String>()
        val settings = JSONObject("""{"ATIME":7,"TIM":true,"DAT":false,"HUM":true,"TEMP":true,"BAT":true,"ABRI":true,"ATRANS":true,"VOL":25,"BRI":1011,"TCOL":16777215,"WD":true}""")
        override fun post(url: String, corps: String): Int {
            posts += url to corps
            if (url.endsWith("/api/settings")) { val o = JSONObject(corps); for (k in o.keys()) settings.put(k, o.get(k)) }
            return 200
        }
        override fun get(url: String): String? = when {
            url.endsWith("/api/settings") -> settings.toString(); url.contains("/list?dir=/ICONS") -> "[]"; url.contains("/ICONS/") -> "GIF89a"
            url.endsWith("/api/stats") -> """{"version":"0.98"}"""; url.endsWith("/api/apps") -> """[{"name":"Time"}]"""; else -> "{}"
        }
        override fun envoieFichier(url: String, chemin: String, octets: ByteArray): Int { fichiers += chemin; return 200 }
    }

    private var t = 1_800_000_000_000L
    private var module = true
    private fun hz(f: Faux, st: StockageMemoire = StockageMemoire(), ctx: ContexteHorloge = ContexteHorloge(t, rxHz = 435_612_000L, passage = PassageHorloge("RS-44", t + 243_000, t + 900_000))) =
        HorlogeAwtrixPc(st, tmp.root, contexte = { ctx.copy(maintenantMs = t) }, moduleActif = { module }, transport = f, horloge = { t })

    private fun tours(h: HorlogeAwtrixPc, n: Int) { repeat(n) { h.tour(); t += 1_000 } }

    @Test fun `rien ne part tant que l'horloge n'est pas activee, ni si le module est coupe`() {
        val f = Faux(); val h = hz(f)
        assertFalse(h.actif)
        tours(h, 5); assertTrue(f.posts.isEmpty() && f.fichiers.isEmpty())
        h.actif = true; h.adresse = "192.168.0.50"; module = false
        tours(h, 5); assertTrue("module coupé : rien", f.posts.isEmpty())
        module = true; h.adresse = ""
        tours(h, 5); assertTrue("pas d'adresse : rien", f.posts.isEmpty())
        h.adresse = "8.8.8.8"; tours(h, 5); assertTrue("adresse publique : rien", f.posts.isEmpty())
    }

    @Test fun `activee elle installe les icones, salue, affiche les applications et les indicateurs sans aucun son`() {
        val f = Faux(); val h = hz(f); h.actif = true; h.adresse = "192.168.0.50"
        tours(h, 14)
        assertEquals(7, f.fichiers.size)
        val urls = f.posts.map { it.first.substringAfter("192.168.0.50") }
        assertTrue(urls.toString(), "/api/notify" in urls && "/api/custom?name=satme_passage" in urls && "/api/custom?name=satme_freq" in urls && "/api/custom?name=satme_heure" in urls && "/api/custom?name=satme_date" in urls)
        assertTrue(f.posts.none { it.second.contains("sound") || it.second.contains("rtttl") })
        val passage = JSONObject(f.posts.first { it.first.endsWith("name=satme_passage") }.second)
        assertTrue(passage.getString("text"), passage.getString("text").startsWith("RS-44 AOS 4:0") || passage.getString("text").startsWith("RS-44 AOS 3:5")); assertEquals("satme_kepler", passage.getString("icon")); assertEquals(30, passage.getInt("lifetime"))
        assertTrue(f.posts.none { it.first.contains("/api/settings") })
        assertEquals("SATME PRET", JSONObject(f.posts.first { it.first.endsWith("/api/notify") }.second).getString("text"))
    }

    @Test fun `desactivee elle retire ses applications et eteint ses indicateurs puis dit au revoir`() {
        val f = Faux(); val st = StockageMemoire(); val ctx = ContexteHorloge(t, rxHz = 435_612_000L, emission = true)
        val h = hz(f, st, ctx); h.actif = true; h.adresse = "192.168.0.50"
        tours(h, 14)
        f.posts.clear(); h.actif = false
        tours(h, 14)
        val urls = f.posts.map { it.first.substringAfter("192.168.0.50") }
        assertTrue(urls.toString(), "/api/custom?name=satme_freq" in urls && "/api/indicator1" in urls)
        assertEquals("", f.posts.first { it.first.endsWith("name=satme_freq") }.second)
        assertEquals("A BIENTOT", JSONObject(f.posts.last { it.first.endsWith("/api/notify") }.second).getString("text"))
        f.posts.clear(); tours(h, 5); assertTrue("puis le silence", f.posts.isEmpty())
    }

    @Test fun `les ordres de la page se font sur cette page seulement et refusent une adresse publique`() {
        val f = Faux(); val h = hz(f)
        assertEquals(false, h.action(mapOf("actif" to "1"), local = false).getBoolean("ok")); assertFalse(h.actif)
        assertEquals(false, h.action(mapOf("adresse" to "8.8.8.8"), local = true).getBoolean("ok")); assertEquals("", h.adresse)
        assertTrue(h.action(mapOf("adresse" to "192.168.0.50", "actif" to "1", "opt_humour" to "0", "duree_satme_freq" to "9"), local = true).optBoolean("ok", true))
        assertTrue(h.actif); assertEquals("192.168.0.50", h.adresse); assertFalse(h.options().humour); assertEquals(9, h.options().duree("satme_freq"))
    }

    @Test fun `Tester affiche SatMe 3 secondes meme desactive`() {
        val f = Faux(); val h = hz(f); h.adresse = "192.168.0.50"
        val r = h.action(mapOf("test" to "1"), true)
        assertTrue(r.toString(), r.optBoolean("ok", true))
        val o = JSONObject(f.posts.single().second); assertEquals("SatMe", o.getString("text")); assertEquals(3, o.getInt("duration")); assertFalse(o.has("sound"))
        assertEquals("0.98", h.json().getString("version"))
    }

    @Test fun `le profil station sauvegarde l'origine une fois, ecrit, relit, et Retablir la remet`() {
        val f = Faux(); val h = hz(f); h.adresse = "192.168.0.50"
        assertNull(h.avant())
        val r = h.action(mapOf("profil" to "1"), true)
        assertTrue(r.toString(), r.getBoolean("ok")); assertTrue(r.getString("dit").contains("redémarrage"))
        assertNotNull(h.avant()); assertEquals(7, JSONObject(tmp.root.resolve("horloge-awtrix-avant.json").readText()).getJSONObject("settings").getInt("ATIME"))
        assertEquals(6, f.settings.getInt("ATIME")); assertEquals(0, f.settings.getInt("VOL")); assertFalse(f.settings.getBoolean("HUM")); assertFalse(f.settings.getBoolean("DAT")); assertFalse(f.settings.getBoolean("TIM"))
        assertEquals(7, f.fichiers.size)
        // A second application does not overwrite the original copy.
        h.action(mapOf("profil" to "1"), true)
        assertEquals(7, JSONObject(tmp.root.resolve("horloge-awtrix-avant.json").readText()).getJSONObject("settings").getInt("ATIME"))
        val b = h.action(mapOf("retablir" to "1"), true)
        assertTrue(b.toString(), b.getBoolean("ok"))
        assertEquals(7, f.settings.getInt("ATIME")); assertEquals(25, f.settings.getInt("VOL")); assertTrue(f.settings.getBoolean("HUM")); assertFalse(f.settings.getBoolean("DAT"))
        assertTrue("jamais de redémarrage tout seul", f.posts.none { it.first.endsWith("/api/reboot") })
    }

    @Test fun `le redemarrage demande une confirmation`() {
        val f = Faux(); val h = hz(f); h.adresse = "192.168.0.50"
        assertEquals(false, h.action(mapOf("redemarre" to "1"), true).getBoolean("ok")); assertTrue(f.posts.isEmpty())
        assertTrue(h.action(mapOf("redemarre" to "1", "confirme" to "1"), true).getBoolean("ok")); assertTrue(f.posts.single().first.endsWith("/api/reboot"))
    }

    @Test fun `sans sauvegarde lisible le profil ne change rien`() {
        val f = object : TransportAwtrix { val posts = ArrayList<String>()
            override fun post(url: String, corps: String): Int { posts += url; return 200 }
            override fun get(url: String): String? = null }
        val h = HorlogeAwtrixPc(StockageMemoire(), tmp.root, contexte = { ContexteHorloge(t) }, moduleActif = { true }, transport = f, horloge = { t }); h.adresse = "192.168.0.50"
        val r = h.action(mapOf("profil" to "1"), true)
        assertFalse(r.getBoolean("ok")); assertTrue(f.posts.isEmpty())
    }

    @Test fun `pendant un passage la page fixe est dessinee, les autres retirees, et un contact note clignote`() {
        val f = Faux(); var ctx = ContexteHorloge(t, rxHz = 435_612_000L, passage = PassageHorloge("RS-44", t - 60_000, t + 600_000), elevationDeg = 30.0, qsoJour = 1, dernierQso = "A")
        val h = HorlogeAwtrixPc(StockageMemoire(), tmp.root, contexte = { ctx.copy(maintenantMs = t) }, moduleActif = { true }, transport = f, horloge = { t })
        h.actif = true; h.adresse = "192.168.0.50"
        assertTrue(h.json().getJSONObject("options").getBoolean("passageFixe"))
        tours(h, 20)
        val corps = f.posts.filter { it.first.endsWith("name=satme_passage") }.map { JSONObject(it.second) }
        assertTrue(corps.isNotEmpty() && corps.all { it.has("draw") && !it.has("icon") })
        assertTrue("les autres applications ne sont plus montrées", f.posts.none { it.first.endsWith("name=satme_heure") && it.second.isNotEmpty() })
        f.posts.clear(); ctx = ctx.copy(qsoJour = 2, dernierQso = "F0GOW")
        tours(h, 4)
        val n = JSONObject(f.posts.first { it.first.endsWith("/api/notify") }.second)
        assertEquals("F0GOW", n.getString("text")); assertEquals(300, n.getInt("blinkText"))
        assertTrue(f.posts.none { it.first.contains("/api/settings") || it.first.contains("/api/reboot") })
    }
}

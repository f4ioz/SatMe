package fr.f4ioz.satcombo.horloge

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress

class ClientAwtrixTest {
    private class Faux : TransportAwtrix {
        val posts = ArrayList<Pair<String, String>>()
        var panne: Exception? = null
        var code = 200
        override fun post(url: String, corps: String): Int { panne?.let { throw it }; posts += url to corps; return code }
        override fun get(url: String): String? = """{"version":"0.98"}"""
    }

    private var t = 1_000_000L
    private fun client(f: Faux, hote: String = "192.168.0.50") = ClientAwtrix(f, { hote }, { t })

    @Test fun `seules les adresses du reseau local sont permises`() {
        for (ok in listOf("192.168.0.50", "10.1.2.3", "172.16.0.9", "172.31.255.1", "awtrix.local", "127.0.0.1:8080", "localhost")) assertTrue(ok, AdresseAwtrix.valide(ok))
        for (non in listOf("8.8.8.8", "172.32.0.1", "172.15.0.1", "example.com", "http://192.168.0.50", "192.168.0.50/api", "", "192.168.0.256", "192.168.0.50:99999", "a@192.168.0.1")) assertFalse(non, AdresseAwtrix.valide(non))
    }

    @Test fun `le JSON envoye est celui de l'API sans son`() {
        val a = JSONObject(AppHorloge("satme_passage", "RS-44 AOS 4:03", 0x4DA3FF, null, 5, 30).json())
        assertEquals("RS-44 AOS 4:03", a.getString("text")); assertEquals("#4DA3FF", a.getString("color")); assertEquals(5, a.getInt("duration")); assertEquals(30, a.getInt("lifetime"))
        val n = JSONObject(Notification("QSO F0GOW", 0xE8F0F7, null, 5).json())
        assertEquals("QSO F0GOW", n.getString("text")); assertTrue(n.getBoolean("stack")); assertFalse(n.getBoolean("wakeup"))
        for (k in listOf("sound", "rtttl", "loopSound")) assertFalse(k, n.has(k))
        assertEquals("[255,0,0]", JSONObject(Indicateur(1, 0xFF0000).json()).getJSONArray("color").toString())
        assertEquals("0", JSONObject(Indicateur(2, null).json()).getString("color"))
    }

    @Test fun `une application part a son URL un seul envoi a la fois une seconde au plus`() {
        val f = Faux(); val c = client(f)
        c.app(AppHorloge("satme_passage", "A")); c.app(AppHorloge("satme_freq", "B"))
        assertTrue(c.tic())
        assertEquals("http://192.168.0.50/api/custom?name=satme_passage", f.posts.single().first)
        assertFalse("pas deux envois dans la même seconde", c.tic())
        t += 1_000; assertTrue(c.tic()); assertEquals(2, f.posts.size)
        t += 1_000; assertFalse("rien de nouveau à dire", c.tic())
    }

    @Test fun `un texte qui change n'est renvoye qu'apres cinq secondes un texte inchange est garde en vie a la moitie de sa vie`() {
        val f = Faux(); val c = client(f)
        c.app(AppHorloge("satme_passage", "A", vie = 30)); assertTrue(c.tic())
        t += 1_000; c.app(AppHorloge("satme_passage", "B", vie = 30)); assertFalse(c.tic())
        t += 4_000; assertTrue(c.tic()); assertEquals("B", JSONObject(f.posts.last().second).getString("text"))
        t += 10_000; assertFalse("inchangé, pas encore à la moitié de sa vie", c.tic())
        t += 5_000; assertTrue("à 15 s : renvoyé pour que l'horloge ne l'efface pas", c.tic()); assertEquals(3, f.posts.size)
    }

    @Test fun `injoignable le delai double de 5 a 60 s et tout est renvoye au retour`() {
        val f = Faux(); val c = client(f)
        c.app(AppHorloge("satme_passage", "A")); c.indicateur(Indicateur(1, 0xFF0000))
        f.panne = java.io.IOException("timeout")
        assertTrue(c.tic()); assertEquals(false, c.etat().joignable)
        t += 4_000; assertFalse(c.tic()); t += 1_001; assertTrue("5 s plus tard", c.tic())
        var attentes = ArrayList<Long>()
        repeat(6) { val avant = t; while (!c.tic()) t += 500; attentes += t - avant }
        assertTrue(attentes.toString(), attentes.max() <= 60_500L && attentes.max() >= 59_000L)
        assertTrue(c.texteEtat(t).startsWith("injoignable depuis"))
        f.panne = null; t += 61_000; assertTrue(c.tic()); assertEquals(true, c.etat().joignable)
        t += 1_000; assertTrue(c.tic()); assertEquals(2, f.posts.size)
        assertEquals("connectée", c.texteEtat(t))
    }

    @Test fun `une adresse publique ne recoit rien`() {
        val f = Faux(); val c = client(f, "8.8.8.8")
        c.app(AppHorloge("satme_passage", "A"))
        assertFalse(c.tic()); assertTrue(f.posts.isEmpty())
        assertNotNull(c.teste()); assertTrue(c.texteEtat().contains("refusée"))
    }

    @Test fun `nettoyer retire les applications et eteint les indicateurs allumes seulement`() {
        val f = Faux(); val c = client(f)
        c.app(AppHorloge("satme_passage", "A")); c.indicateur(Indicateur(1, 0xFF0000)); c.indicateur(Indicateur(2, null))
        repeat(4) { c.tic(); t += 1_000 }
        f.posts.clear()
        c.nettoie()
        repeat(6) { c.tic(); t += 1_000 }
        val urls = f.posts.map { it.first.substringAfter("192.168.0.50") }
        assertTrue(urls.toString(), "/api/custom?name=satme_passage" in urls && "/api/indicator1" in urls)
        assertEquals("", f.posts.first { it.first.endsWith("name=satme_passage") }.second)
        assertEquals("0", JSONObject(f.posts.first { it.first.endsWith("/api/indicator1") }.second).getString("color"))
        assertFalse("l'indicateur jamais allumé n'est pas touché", urls.any { it.endsWith("indicator2") })
        assertFalse(c.occupe())
    }

    @Test fun `un indicateur jamais allume qu'on eteint n'envoie rien`() {
        val f = Faux(); val c = client(f)
        c.indicateur(Indicateur(3, null)); assertFalse(c.tic()); assertTrue(f.posts.isEmpty())
    }

    @Test fun `les notifications partent une par une cinq au plus en attente`() {
        val f = Faux(); val c = client(f)
        repeat(8) { c.notifie(Notification("N$it")) }
        repeat(8) { c.tic(); t += 1_000 }
        assertEquals(listOf("N3", "N4", "N5", "N6", "N7"), f.posts.map { JSONObject(it.second).getString("text") })
        assertTrue(f.posts.all { it.first.endsWith("/api/notify") })
    }

    @Test fun `le bouton Tester affiche SatMe 3 s sans son`() {
        val f = Faux(); val c = client(f)
        assertNull(c.teste())
        val o = JSONObject(f.posts.single().second)
        assertEquals("SatMe", o.getString("text")); assertEquals(3, o.getInt("duration")); assertFalse(o.has("sound")); assertFalse(o.has("rtttl"))
        f.code = 500; assertEquals("l'horloge a répondu 500", c.teste())
        f.panne = java.io.IOException("refusé"); assertTrue(c.teste()!!.startsWith("injoignable"))
    }

    @Test fun `en vrai contre un petit serveur local via OkHttp`() {
        val recu = ArrayList<Triple<String, String, String>>()
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex -> recu += Triple(ex.requestMethod, ex.requestURI.toString(), ex.requestBody.readBytes().toString(Charsets.UTF_8)); ex.sendResponseHeaders(200, -1); ex.close() }
        s.start()
        try {
            val c = ClientAwtrix(TransportHttpAwtrix(1_000), { "127.0.0.1:" + s.address.port }, { t })
            c.app(AppHorloge("satme_freq", "RX 435.612", 0x3FE0C8)); assertTrue(c.tic())
            assertEquals("POST", recu.single().first); assertEquals("/api/custom?name=satme_freq", recu.single().second)
            assertEquals("RX 435.612", JSONObject(recu.single().third).getString("text"))
            assertNull(c.teste("SatMe", 3))
            assertEquals("0.98", ClientAwtrix(object : TransportAwtrix { override fun post(url: String, corps: String) = 200; override fun get(url: String) = """{"version":"0.98"}""" }, { "192.168.0.50" }, { t }).version())
        } finally { s.stop(0) }
    }

    @Test fun `un delai depasse est une panne pas un blocage`() {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex -> Thread.sleep(3_000); ex.sendResponseHeaders(200, -1); ex.close() }
        s.start()
        try {
            val c = ClientAwtrix(TransportHttpAwtrix(300), { "127.0.0.1:" + s.address.port }, { t })
            c.app(AppHorloge("satme_freq", "X"))
            val avant = System.nanoTime(); assertTrue(c.tic()); assertTrue((System.nanoTime() - avant) / 1_000_000 < 2_000)
            assertEquals(false, c.etat().joignable)
        } finally { s.stop(0) }
    }
}

class ReglagesAwtrixTest {
    private class Faux(var settings: JSONObject) : TransportAwtrix {
        val posts = ArrayList<Pair<String, String>>(); val fichiers = ArrayList<String>()
        var presents = "[]"; var ignore = emptySet<String>()
        override fun post(url: String, corps: String): Int {
            posts += url to corps
            if (url.endsWith("/api/settings")) { val o = JSONObject(corps); for (k in o.keys()) if (k !in ignore) settings.put(k, o.get(k)) }
            return 200
        }
        override fun get(url: String): String? = when {
            url.endsWith("/api/settings") -> settings.toString()
            url.contains("/list?dir=/ICONS") -> presents
            url.contains("/ICONS/") -> abimees.firstOrNull { url.endsWith(it) }?.let { "\r\nGIF89a" } ?: "GIF89a"
            url.endsWith("/api/apps") -> """[{"name":"Time"}]"""; else -> "{}"
        }
        val abimees = ArrayList<String>()
        override fun envoieFichier(url: String, chemin: String, octets: ByteArray): Int { fichiers += chemin; return 200 }
    }
    private val origine = """{"ATIME":7,"TIM":true,"DAT":false,"HUM":true,"TEMP":true,"BAT":true,"ABRI":true,"ATRANS":true,"VOL":25,"WIFI_PASS":"secret","TCOL":16777215,"BRI":1011}"""

    @Test fun `le profil station s'ecrit puis se relit, ce qui attend un redemarrage est dit`() {
        val f = Faux(JSONObject(origine))
        val r = ReglagesAwtrix.applique(f, "http://x", ReglagesAwtrix.PROFIL_STATION)
        assertTrue(r.texte(), r.ok); assertTrue(r.redemarrage.containsAll(listOf("DAT", "HUM", "TEMP", "BAT")))
        assertEquals(6, f.settings.getInt("ATIME")); assertEquals(0, f.settings.getInt("VOL")); assertFalse(f.settings.getBoolean("HUM"))
        assertTrue(r.texte().contains("redémarrage"))
    }

    @Test fun `un reglage non pris en compte est signale`() {
        val f = Faux(JSONObject(origine)); f.ignore = setOf("ATIME")
        val r = ReglagesAwtrix.applique(f, "http://x", mapOf("ATIME" to 6, "VOL" to 0))
        assertFalse(r.ok); assertTrue(r.ecarts.single().startsWith("ATIME")); assertTrue(r.texte().contains("pas pris en compte"))
    }

    @Test fun `seules les cles d'affichage passent, jamais le reseau`() {
        val f = Faux(JSONObject(origine))
        ReglagesAwtrix.applique(f, "http://x", mapOf("WIFI_PASS" to "x", "SSID" to "y", "MQTT_HOST" to "z", "ATIME" to 6))
        assertEquals(setOf("ATIME"), JSONObject(f.posts.single().second).keys().asSequence().toSet())
        assertTrue(ReglagesAwtrix.applique(f, "http://x", mapOf("WIFI_PASS" to "x")).ok && f.posts.size == 1)
    }

    @Test fun `retablir remet les reglages d'origine, sauf ce qui n'est pas de l'affichage`() {
        val f = Faux(JSONObject(origine))
        val avant = ReglagesAwtrix.sauvegarde(f, "http://x", 1L)
        assertTrue(ReglagesAwtrix.utilisable(avant))
        ReglagesAwtrix.applique(f, "http://x", ReglagesAwtrix.PROFIL_STATION)
        val r = ReglagesAwtrix.retablit(f, "http://x", avant)
        assertTrue(r.texte(), r.ok)
        assertEquals(7, f.settings.getInt("ATIME")); assertEquals(25, f.settings.getInt("VOL")); assertTrue(f.settings.getBoolean("HUM")); assertFalse(f.settings.getBoolean("DAT"))
        assertFalse("le mot de passe n'est jamais réécrit", f.posts.any { it.second.contains("WIFI_PASS") })
        assertFalse(ReglagesAwtrix.utilisable(JSONObject("{\"settings\":null}")))
    }

    @Test fun `les chemins dangereux sont interdits`() {
        for (p in listOf("/api/reboot", "/api/erase", "/api/resetSettings", "/api/doupdate", "/api/update", "/api/sleep", "/api/sound", "/api/rtttl", "/api/power")) assertTrue(p, ReglagesAwtrix.interdit(p))
        for (p in listOf("/api/custom?name=x", "/api/notify", "/api/indicator1", "/api/settings", "/edit")) assertFalse(p, ReglagesAwtrix.interdit(p))
    }

    @Test fun `une icone abimee (octets avant GIF8) est redeposee, une saine reste`() {
        val f = Faux(JSONObject(origine)); f.abimees += "satme_kepler.gif"
        f.presents = """[{"type":"file","size":"927","name":"satme_kepler.gif"},{"type":"file","size":"179","name":"satme_gamma.gif"}]"""
        val (n, erreur) = TeleverseIcones.assure(f, "http://x")
        // Kepler is put again (the check after the put still reads it damaged here: the fake keeps the same answer), Gamma stays.
        assertTrue(f.fichiers.contains("/ICONS/satme_kepler.gif")); assertFalse(f.fichiers.any { it.endsWith("satme_gamma.gif") })
        // The logo (not there) is put first, then Kepler's is put again and still reads damaged: the error.
        assertNotNull(erreur); assertEquals(1, n)
    }

    @Test fun `les icones manquantes seulement sont deposees`() {
        val f = Faux(JSONObject(origine)); f.presents = """[{"type":"file","size":"179","name":"satme_gamma.gif"}]"""
        val (n, erreur) = TeleverseIcones.assure(f, "http://x")
        assertNull(erreur); assertEquals(SpritesHorloge.TOUS.size - 1, n)
        assertFalse(f.fichiers.any { it.endsWith("satme_gamma.gif") }); assertTrue(f.fichiers.all { it.startsWith("/ICONS/satme_") && it.endsWith(".gif") })
        f.fichiers.clear(); f.presents = "pas du json"
        assertEquals(0, TeleverseIcones.assure(f, "http://x").first); assertTrue(f.fichiers.isEmpty())
    }

    @Test fun `le redemarrage ne part que sur demande explicite`() {
        val f = Faux(JSONObject(origine))
        ReglagesAwtrix.applique(f, "http://x", ReglagesAwtrix.PROFIL_STATION); TeleverseIcones.assure(f, "http://x")
        assertFalse(f.posts.any { it.first.endsWith("/api/reboot") })
        assertNull(ReglagesAwtrix.redemarre(f, "http://x")); assertTrue(f.posts.last().first.endsWith("/api/reboot"))
    }
}

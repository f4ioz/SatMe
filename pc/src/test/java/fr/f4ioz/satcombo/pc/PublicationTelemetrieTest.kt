/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import com.sun.net.httpserver.HttpServer
import fr.f4ioz.satcombo.demo.ModulesStation
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/**
 * « Publication web » of the telemetry: the document v1 (docs/publication-web.md, « Télémétrie »; its example
 * docs/exemples/publication-web/telemetrie.json is this test's, the site's test takes it), what goes and when (Sur clic by
 * default, Automatique at most every N s and only with something new), the errors, the settings.
 */
class PublicationTelemetrieTest {

    @get:Rule val tmp = TemporaryFolder()

    private class Recu(val chemin: String, val entetes: Map<String, String>, val corps: ByteArray)
    private val recus = CopyOnWriteArrayList<Recu>()
    @Volatile private var code = 201
    private lateinit var serveur: HttpServer
    private var t = T0

    @Before fun demarre() {
        serveur = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        serveur.createContext("/") { ex ->
            val e = ex.requestHeaders.keys.associate { it.lowercase() to ex.requestHeaders.getFirst(it) }
            recus += Recu(ex.requestURI.toString(), e, ex.requestBody.readBytes())
            val ping = ex.requestURI.toString().endsWith("/ping")
            val b = (if (ping) "{\"ok\":true,\"site\":\"x\"}" else "{\"ok\":true,\"type\":\"telemetrie\"}").toByteArray()
            ex.sendResponseHeaders(if (ping) 200 else code, b.size.toLong()); ex.responseBody.use { it.write(b) }; ex.close()
        }
        serveur.start()
    }

    @After fun arrete() { serveur.stop(0) }

    private lateinit var st: StockageFichier

    private fun site(on: Boolean = true, regle: Boolean = true): SitePc {
        st = StockageFichier(tmp.newFile("r-" + System.nanoTime() + ".properties"))
        if (on) ModulesStation.pose(st, emptySet())
        val s = SitePc(st, tmp.newFolder(), { false }, { t })
        if (regle && on) {
            s.sert("/api/site/reglages", "POST") { k -> when (k) { "url" -> "http://127.0.0.1:" + serveur.address.port + "/api/publication/{type}"; "jeton" -> "le-jeton"; else -> "" } }
            assertTrue(s.essai().startsWith("ok"))
            recus.clear()
        }
        return s
    }

    private fun publication(s: SitePc): PublicationTelemetrie {
        val p = PublicationTelemetrie(st, s) { t }
        demonstration(p)
        s.sources = { g, ref -> if (g == SitePc.Genre.TELEMETRIE) p.contenu(ref) else null }
        s.telemetrie = p
        return p
    }

    /** The document's [cle] in the queue's multipart: its `fichier` part, JSON. */
    private fun document(r: Recu): JSONObject {
        val ct = r.entetes["content-type"].orEmpty()
        val f = ct.substringAfter("boundary=")
        val texte = String(r.corps, Charsets.ISO_8859_1)
        val debut = texte.indexOf("name=\"fichier\"")
        val corps = texte.substring(texte.indexOf("\r\n\r\n", debut) + 4, texte.indexOf("\r\n--$f--"))
        return JSONObject(String(corps.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8))
    }

    @Test fun `the kind is Sur clic by default, and nothing goes by itself then`() {
        val s = site(); val p = publication(s)
        assertEquals(SitePc.Mode.CLIC, s.mode(SitePc.Genre.TELEMETRIE))
        assertEquals("Télémétrie", SitePc.Genre.TELEMETRIE.libelle)
        assertFalse(p.tic())
        assertEquals(0, s.envoieDus())
        assertTrue(recus.isEmpty())
        // The defaults: curves, pictures, sounds on; the excerpt off; a minute.
        assertTrue(p.courbes); assertTrue(p.images); assertTrue(p.sons); assertFalse(p.extraits); assertEquals(60, p.periodeS)
    }

    @Test fun `the document v1 - satellite, pass, counters, series, states, pictures, sounds, log, and nothing of the station`() {
        val s = site(); val p = publication(s)
        val d = p.document("HADES-SA" to 0, t)
        assertEquals(1, d.getInt("version")); assertEquals("telemetrie", d.getString("type")); assertEquals(t, d.getLong("t"))
        assertEquals("HADES-SA", d.getJSONObject("satellite").getString("nom"))
        val pa = d.getJSONObject("passage")
        assertEquals(AOS, pa.getLong("aos")); assertEquals(LOS, pa.getLong("los")); assertEquals(31.4, pa.getDouble("elevationMax"), 1e-9)
        assertTrue(pa.getJSONArray("trace").length() in 2..120)
        val c = d.getJSONObject("compteurs")
        assertEquals(64L, c.getLong("trames")); assertEquals(3L, c.getLong("crcFaux")); assertEquals(1L, c.getLong("images")); assertEquals(1L, c.getLong("voix"))
        val series = d.getJSONArray("series")
        val vbat = (0 until series.length()).map { series.getJSONObject(it) }.first { it.getString("cle") == "g1_vbat1" }
        assertEquals("mV", vbat.getString("unite")); assertEquals("Énergie", vbat.getString("groupe")); assertEquals("Power", vbat.getString("groupeEn"))
        val pts = vbat.getJSONArray("points")
        assertEquals(8, pts.length())
        assertTrue(pts.getJSONArray(0).getLong(0) < pts.getJSONArray(7).getLong(0))
        // The satellite's own 87-minute series: 30 points 3 min apart, the last at the frame.
        val s2 = (0 until series.length()).map { series.getJSONObject(it) }.first { it.getString("cle") == "s2" }
        assertEquals(30, s2.getJSONArray("points").length())
        assertEquals(180_000L, s2.getJSONArray("points").getJSONArray(29).getLong(0) - s2.getJSONArray("points").getJSONArray(28).getLong(0))
        val etats = d.getJSONArray("etats")
        val pa2 = (0 until etats.length()).map { etats.getJSONObject(it) }
        assertEquals("ok", pa2.first { it.getString("cle") == "g3_batterie" }.getString("niveau"))
        assertEquals("alerte", pa2.first { it.getString("cle") == "g3_pa" }.getString("niveau"))
        val im = d.getJSONArray("images").getJSONObject(0)
        assertEquals(144, im.getInt("numero")); assertEquals(40, im.getInt("pourcent")); assertFalse(im.getBoolean("complete"))
        val jpeg = java.util.Base64.getDecoder().decode(im.getString("jpeg"))
        assertEquals(0xFF, jpeg[0].toInt() and 0xFF); assertEquals(0xD8, jpeg[1].toInt() and 0xFF)
        val lu = javax.imageio.ImageIO.read(jpeg.inputStream())
        assertTrue(lu.width <= PublicationTelemetrie.MINIATURE_PX && lu.height <= PublicationTelemetrie.MINIATURE_PX)
        val son = d.getJSONArray("sons").getJSONObject(0)
        assertEquals("voix", son.getString("genre")); assertEquals("audio/ogg", son.getString("type"))
        assertTrue(String(java.util.Base64.getDecoder().decode(son.getString("donnees")), Charsets.ISO_8859_1).startsWith("OggS"))
        assertTrue(d.getJSONArray("journal").length() > 0)
        // Nothing of the station: no callsign, no position, no address (whatever the readings carried).
        val tout = d.toString()
        for (k in listOf("\"station\"", "\"indicatif\"", "\"locator\"", "\"lat\"", "\"lon\"", "\"observateur\"", "F4IOZ", "JN18")) assertFalse(k, tout.contains(k))
        // Bounded as the site takes it.
        assertTrue(tout.length < 4 * 1024 * 1024)
    }

    @Test fun `what is sent follows the boxes`() {
        val s = site(); val p = publication(s)
        p.courbes = false; p.images = false; p.sons = false
        val d = p.document("HADES-SA" to 0, t)
        assertFalse(d.has("series")); assertFalse(d.has("images")); assertFalse(d.has("sons"))
        assertTrue(d.has("compteurs")); assertTrue(d.has("etats"))
        p.sons = true; p.extraits = true
        p.extrait = { _, _, _ -> opusEssai() }
        val g = p.document("HADES-SA" to 0, t).getJSONArray("sons")
        assertEquals(2, g.length()); assertEquals("extrait", g.getJSONObject(1).getString("genre"))
    }

    @Test fun `Publier maintenant puts the pass's document in the queue, then it goes as the kind telemetrie`() {
        val s = site(); val p = publication(s)
        assertNull(p.publieMaintenant(attendre = true))
        assertEquals(1, s.envoieDus())
        val r = recus.single()
        assertEquals("/api/publication/telemetrie", r.chemin)
        assertEquals("telemetrie", r.entetes["x-satme-type"])
        assertEquals("Bearer le-jeton", r.entetes["authorization"])
        val d = document(r)
        assertEquals("telemetrie", d.getString("type")); assertEquals("HADES-SA", d.getJSONObject("satellite").getString("nom"))
        assertNotNull(s.publication(SitePc.Genre.TELEMETRIE, p.ref("HADES-SA" to 0, t)))
        // The page's route: the same, by its POST.
        recus.clear()
        val o = JSONObject(String(s.sert("/api/site/telemetrie/publie", "POST") { "" }.corps))
        assertTrue(o.toString(), o.getBoolean("ok"))
    }

    @Test fun `Automatique - at most once every N seconds, only when something new came, one waiting version a pass`() {
        val s = site(); val p = publication(s)
        s.regleMode(SitePc.Genre.TELEMETRIE, SitePc.Mode.AUTO)
        var sig = 1L
        p.signature = { sig }
        assertTrue(p.tic())
        // Again at once: too soon; later without anything new: nothing.
        t += 10_000L; sig++
        assertFalse(p.tic())
        t += 60_000L; sig--
        p.tic()
        t += 60_000L
        assertFalse(p.tic())
        // Something new after the period: a new version of the same pass, replacing the one waiting (the site did not answer yet).
        sig += 5
        assertTrue(p.tic())
        val file = s.json().getJSONArray("file")
        assertEquals(1, (0 until file.length()).count { file.getJSONObject(it).getString("genre") == "telemetrie" })
        assertEquals(1, s.envoieDus())
    }

    @Test fun `an error of the site keeps the document for later, a refusal drops it, and nothing throws`() {
        val s = site(); val p = publication(s)
        code = 503
        assertNull(p.publieMaintenant(attendre = true))
        assertEquals(0, s.envoieDus())
        assertEquals(1, s.json().getJSONArray("file").length())
        assertTrue(s.json().getJSONArray("file").getJSONObject(0).getString("erreur").contains("503"))
        // The site back: the same document goes on the next try.
        code = 201; t += 3_600_000L
        assertEquals(1, s.envoieDus())
        // Refused for good (the site does not take the kind): dropped, said.
        code = 403; t += 60_000L
        assertNull(p.publieMaintenant(attendre = true))
        assertEquals(0, s.envoieDus())
        assertEquals(0, s.json().getJSONArray("file").length())
        // Readers that fail: no document, no exception.
        p.lectures = { throw IllegalStateException("décodeur") }; p.photos = { throw IllegalStateException("x") }
        assertEquals("aucune télémétrie décodée depuis 24 h", p.publieMaintenant(attendre = true))
    }

    @Test fun `off - the module off, never, nothing decoded`() {
        val s = site(on = false)
        val p = PublicationTelemetrie(st, s) { t }
        demonstration(p)
        assertEquals(SitePc.MODULE_COUPE, p.publieMaintenant(attendre = true))
        s.regleMode(SitePc.Genre.TELEMETRIE, SitePc.Mode.AUTO)
        assertFalse(p.tic())
        val s2 = site(); val p2 = publication(s2)
        s2.regleMode(SitePc.Genre.TELEMETRIE, SitePc.Mode.JAMAIS)
        assertTrue(p2.publieMaintenant(attendre = true)!!.contains("jamais"))
        s2.regleMode(SitePc.Genre.TELEMETRIE, SitePc.Mode.CLIC)
        p2.lectures = { emptyList() }; p2.photos = { emptyList() }
        assertEquals("aucune télémétrie décodée depuis 24 h", p2.publieMaintenant(attendre = true))
    }

    @Test fun `the settings by the page`() {
        val s = site(); val p = publication(s)
        val o = JSONObject(String(s.sert("/api/site/telemetrie/reglages", "POST") { k -> when (k) { "images" -> "0"; "extraits" -> "1"; "periode" -> "5"; else -> "" } }.corps))
        assertFalse(o.getBoolean("images")); assertTrue(o.getBoolean("extraits")); assertTrue(o.getBoolean("courbes"))
        assertEquals(PublicationTelemetrie.PERIODE_MIN, o.getInt("periode"))
        assertFalse(p.images)
        val g = JSONObject(String(s.sert("/api/site/telemetrie", "GET") { "" }.corps))
        assertEquals("clic", g.getString("mode")); assertEquals("HADES-SA", g.getString("satellite")); assertTrue(g.getBoolean("pret"))
    }

    @Test fun `the readers - a GENESIS reading, a FUNcube value, a state's level`() {
        assertEquals(4810.0 to "mV", PublicationTelemetrie.nombre("4810 mV"))
        assertEquals(12.3 to "°C", PublicationTelemetrie.nombre("12,3 °C"))
        assertNull(PublicationTelemetrie.nombre("oui")); assertNull(PublicationTelemetrie.nombre("MPPT"))
        assertEquals("alerte", PublicationTelemetrie.niveau("en défaut failed")); assertEquals("ok", PublicationTelemetrie.niveau("déployées deployed"))
        assertEquals("info", PublicationTelemetrie.niveau("FSK régénératif regenerative FSK"))
        val leo = JSONObject().put("trames", JSONArray().put(JSONObject().put("t", T0).put("valide", true).put("essai", false)
            .put("mesures", JSONArray().put(JSONObject().put("g", "Énergie").put("n", "Tension batterie").put("v", "8190 mV"))
                .put(JSONObject().put("g", "Antennes").put("n", "Antenne 0 déployée").put("v", "oui"))))
            .put(JSONObject().put("t", T0).put("valide", true).put("essai", true).put("mesures", JSONArray())))
        val l = PublicationTelemetrie.lecturesFuncube(leo, "AO-73")
        assertEquals(1, l.size); assertEquals("AO-73", l[0].satellite)
        assertEquals(8190.0, l[0].mesures[0].v!!, 0.0); assertEquals("oui", l[0].mesures[1].texte)
    }

    /**
     * The example of the documentation and of the site's test: the document of the demonstration below. Written when it is
     * missing (or SATME_REGENERE=1); else it must be the same, so the doc, SatMe and the site stay in step.
     */
    @Test fun `the example of the documentation is what SatMe-PC sends`() {
        val s = site(); val p = publication(s)
        val d = p.document("HADES-SA" to 0, t).put("logiciel", "SatMe-PC/2026.11")
        val f = File("../docs/exemples/publication-web/telemetrie.json")
        if (!f.isFile || System.getenv("SATME_REGENERE") == "1") f.writeText(d.toString(2) + "\n")
        assertEquals(JSONObject(f.readText()).toString(), JSONObject(d.toString()).toString())
    }

    companion object {
        /** 8 Nov 2026 14:50 UTC, a HADES-SA pass from 14:35 to 14:47. */
        const val T0 = 1_794_150_600_000L
        const val AOS = 1_794_149_700_000L
        const val LOS = 1_794_150_420_000L

        fun opusEssai(): ByteArray = ("OggS" + "\u0000".repeat(24) + "OpusHead" + "\u0001\u0001" + "\u0000".repeat(60)).toByteArray(Charsets.ISO_8859_1)

        fun jpegEssai(): ByteArray {
            val im = java.awt.image.BufferedImage(320, 240, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = im.createGraphics()
            for (y in 0 until 240 step 16) for (x in 0 until 320 step 16) { g.color = java.awt.Color((x * 3) % 255, (y * 5) % 255, 120); g.fillRect(x, y, 16, 16) }
            g.dispose()
            return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(im, "jpg", it) }.toByteArray()
        }

        /**
         * A realistic HADES-SA pass: energy frames every 90 s (battery 3,95 → 3,90 V, panels by the Sun), temperatures,
         * a state frame (battery full, PA in fault), the satellite's own battery series, picture n° 144 at 40 %, a voice
         * message — with words of the station the document must leave out (its callsign, its square).
         */
        fun demonstration(p: PublicationTelemetrie) {
            val l = ArrayList<PublicationTelemetrie.Lecture>()
            for (i in 0 until 8) {
                val ti = AOS + 60_000L + i * 90_000L
                l += PublicationTelemetrie.Lecture(ti, "HADES-SA", 0, listOf(
                    PublicationTelemetrie.Mesure("g1_vbat1", "Tension batterie 1", "Battery voltage 1", "Énergie", "Power", "mV", ti, 3950.0 - i * 7),
                    PublicationTelemetrie.Mesure("g1_ibat", "Courant batterie", "Battery current", "Énergie", "Power", "mA", ti, 112.0 - i * 9),
                    PublicationTelemetrie.Mesure("g1_psol", "Puissance des panneaux", "Panels' power", "Énergie", "Power", "mW", ti, 820.0 + (i % 3) * 140)))
                l += PublicationTelemetrie.Lecture(ti + 20_000L, "HADES-SA", 0, listOf(
                    PublicationTelemetrie.Mesure("g2_tcpu", "Processeur", "Processor", "Températures", "Temperatures", "°C", ti + 20_000L, 18.5 + i * 0.5),
                    PublicationTelemetrie.Mesure("g2_tbat", "Batterie", "Battery", "Températures", "Temperatures", "°C", ti + 20_000L, 12.0 + i * 0.5)))
            }
            l += PublicationTelemetrie.Lecture(AOS + 300_000L, "HADES-SA", 0, listOf(
                PublicationTelemetrie.Mesure("g3_batterie", "État de la batterie", "Battery state", "État", "Status", "", AOS + 300_000L, null, "pleine (≥ 3925 mV)", "full (≥ 3925 mV)"),
                PublicationTelemetrie.Mesure("g3_pa", "Amplificateur", "Power amplifier", "État", "Status", "", AOS + 300_000L, null, "en défaut", "failed"),
                PublicationTelemetrie.Mesure("g3_transpondeur", "Transpondeur", "Transponder", "État", "Status", "", AOS + 300_000L, null, "FSK régénératif", "regenerative FSK")))
            val ts = AOS + 400_000L
            l += PublicationTelemetrie.Lecture(ts, "HADES-SA", 0, (0 until 30).map { i ->
                PublicationTelemetrie.Mesure("s2", "Batterie", "Battery", "Série temporelle", "Time series", "mV", ts - (29 - i) * 180_000L, 3890.0 + (i % 10) * 6) })
            p.lectures = { l }
            val jpeg = jpegEssai()
            p.photos = { listOf(PublicationTelemetrie.Photo("EA4RCT-144", "HADES-SA", 144, AOS + 450_000L, 40, false) { jpeg }) }
            p.voix = { listOf(PublicationTelemetrie.Voix("voix-20261108-1441", "HADES-SA", AOS + 360_000L, 4.8, 12) { opusEssai() to "audio/ogg" }) }
            p.passage = { PublicationTelemetrie.Passage("HADES-SA", 59112, AOS, LOS, 31.4, (0..48).map { i -> (200.0 + i * 3.1) to (31.4 * Math.sin(Math.PI * i / 48)) }) }
            p.compteurs = { mapOf("paquets" to 67L, "trames" to 64L, "crcFaux" to 3L, "ssdv" to 22L, "station" to 1L) }
            p.reception = { JSONObject().put("mode", "GENESIS").put("debit", 200).put("snrDb", 11.5).put("derniere", AOS + 700_000L).put("indicatif", "F4IOZ").put("locator", "JN18FS") }
        }
    }
}

/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.pc

import fr.f4ioz.satcombo.phonie.ProtocolePhonie
import fr.f4ioz.satcombo.phonie.ProtocolePhonie.Message
import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/**
 * « Sous-titres de la phonie » of the live parts: off by default; text only, the same message as TellusMe's; one over at most
 * every 2 s; none while the station transmits, none of what was said before the box was ticked, none while « Phonie → texte » is
 * off, none to a folder; and the callsigns' certainty in SatMe-PC's own bubbles.
 */
class PhonieSitePcTest {

    @get:Rule val tmp = TemporaryFolder()

    private var t = 1_800_000_000_000L
    private var emet = false
    private var liste: List<PhonieSitePc.Replique>? = emptyList()
    private fun banc() = PhonieSitePc({ liste }, { emet })
    private fun replique(id: Long, texte: String = "CQ de F4IOZ", debut: Long = t - 4_000L, marques: List<PhonieSitePc.Marque> = emptyList(), de: String? = null, sat: String = "RS-44") =
        PhonieSitePc.Replique(id, debut, 3_000L, sat, "fr", 0.8, texte, marques, de)

    @Test fun `the message - the analysed text and its marks, nothing else`() {
        val texte = "CQ de F4IOZ en JN18, 59"
        val m = PhonieSitePc.sousTitre(replique(7, texte, marques = listOf(
            PhonieSitePc.Marque("INDICATIF", "F4IOZ", 6, 11, "probable", "Foxtrot quatre India Oscar Zoulou", null),
            PhonieSitePc.Marque("CARRE", "JN18", 15, 19), PhonieSitePc.Marque("REPORT", "59", 21, 23),
            // Out of the text, overlapping, of an unknown kind: left out.
            PhonieSitePc.Marque("INDICATIF", "F1ABC", 22, 40), PhonieSitePc.Marque("AUTRE", "X", 23, 24)), de = "F4IOZ"))!!
        assertEquals(setOf("id", "t", "dureeMs", "mode", "texte", "langue", "conf", "elements", "de"), m.keySet())
        assertEquals("RS-44", m.getString("mode")); assertEquals("fr", m.getString("langue")); assertEquals(0.8, m.getDouble("conf"), 1e-9); assertEquals("F4IOZ", m.getString("de"))
        val el = m.getJSONArray("elements")
        assertEquals(3, el.length())
        val i = el.getJSONObject(0)
        assertEquals("INDICATIF", i.getString("g")); assertEquals("F4IOZ", i.getString("v")); assertEquals(6, i.getInt("d")); assertEquals(11, i.getInt("f"))
        assertEquals("probable", i.getString("c")); assertEquals("Foxtrot quatre India Oscar Zoulou", i.getString("dit")); assertFalse(i.has("p"))
        assertEquals(setOf("g", "v", "d", "f"), el.getJSONObject(1).keySet())
        // A doubtful one with another reading proposed; a proposal that is no callsign is not sent.
        val d = PhonieSitePc.sousTitre(replique(8, "F4IOS", marques = listOf(PhonieSitePc.Marque("INDICATIF", "F4IOS", 0, 5, "incertain", null, "F4IOZ"))))!!.getJSONArray("elements").getJSONObject(0)
        assertEquals("incertain", d.getString("c")); assertEquals("F4IOZ", d.getString("p"))
        assertFalse(PhonieSitePc.sousTitre(replique(9, "F4IOS", marques = listOf(PhonieSitePc.Marque("INDICATIF", "F4IOS", 0, 5, "incertain", null, "<script>"))))!!.toString().contains("script"))
        // Bounded: 280 characters, 12 marks, a control character a space, a long satellite name left out, no text no message.
        val long = PhonieSitePc.sousTitre(replique(10, "mot ".repeat(200), marques = (0 until 40).map { PhonieSitePc.Marque("REPORT", "59", it * 4, it * 4 + 3) }, sat = "GREENCUBE (IO-117)"))!!
        assertEquals(280, long.getString("texte").length); assertEquals(12, long.getJSONArray("elements").length()); assertEquals("", long.getString("mode"))
        assertEquals("CQ  de F5SIM", PhonieSitePc.sousTitre(replique(11, "CQ\u0000 de F5SIM"))!!.getString("texte"))
        assertNull(PhonieSitePc.sousTitre(replique(12, "   ")))
        // Nothing of the station's: no frequency, no path, no engine, no raw text.
        for (k in listOf("hz", "freq", "brut", "modele", "chemin", "jeton")) assertFalse(k, m.has(k))
    }

    @Test fun `the pace - nothing old, one every two seconds, three waiting at most, gone after thirty seconds`() {
        val b = banc()
        // Said before the box was ticked: never sent.
        liste = listOf(replique(1, debut = t - 10_000L))
        assertNull(b.tic(t)); assertEquals("pret", b.etat)
        // Said after: goes at the next look (2 s), once.
        t += 1_000L; liste = liste!! + replique(2, "deux", debut = t)
        assertNull("not before the period", b.tic(t))
        t += 1_000L
        assertEquals("deux", b.tic(t)!!.getString("texte")); assertEquals("envoi", b.etat); assertEquals(1L, b.envoyes)
        t += 2_000L; assertNull(b.tic(t))
        // Five at once: the last three, one a look.
        liste = liste!! + (3L..7L).map { replique(it, "n$it", debut = t) }
        val sortis = ArrayList<String>()
        repeat(12) { t += 1_000L; b.tic(t)?.let { sortis += it.getString("texte") } }
        assertEquals(listOf("n5", "n6", "n7"), sortis)
        // One that waited too long (the site refusing meanwhile) is dropped, not sent late.
        liste = liste!! + replique(8, "tard", debut = t)
        t += 2_000L; assertNull(b.tic(t, peutEnvoyer = false))
        t += 2_000L; assertNull(b.tic(t))
        // The list cleared (its numbers start again): the new ones go.
        liste = listOf(replique(1, "après effacement", debut = t))
        t += 2_000L; assertEquals("après effacement", b.tic(t)!!.getString("texte"))
    }

    @Test fun `never while transmitting, never the station's own voice, nothing while phonie is off`() {
        val b = banc()
        assertNull(b.tic(t))
        // The station transmits: an over heard meanwhile is its own voice.
        emet = true; t += 1_000L; assertNull(b.tic(t))
        liste = listOf(replique(1, "ma propre voix", debut = t - 500L))
        t += 1_000L; assertNull(b.tic(t)); assertEquals("emission", b.etat)
        emet = false
        // … and one that began within the margin after it ended.
        liste = liste!! + replique(2, "encore moi", debut = t + 1_000L)
        repeat(4) { t += 1_000L; assertNull(b.tic(t)) }
        // Well after: goes.
        liste = liste!! + replique(3, "un autre", debut = t)
        t += 2_000L; assertEquals("un autre", b.tic(t)!!.getString("texte"))
        // Queued, then a transmission begins before it goes: not sent.
        liste = liste!! + replique(4, "juste avant", debut = t)
        emet = true; t += 2_000L; assertNull(b.tic(t)); emet = false
        repeat(4) { t += 1_000L; assertNull(b.tic(t)) }
        // The transmitting state unknown: taken as transmitting.
        val c = PhonieSitePc({ listOf(replique(1, debut = t)) }, { throw IllegalStateException("?") })
        c.tic(t); t += 2_000L; assertNull(c.tic(t))
        // « Phonie → texte » off: nothing read, nothing goes, and it is said.
        liste = null; t += 2_000L; assertNull(b.tic(t)); assertEquals("phonie", b.etat)
    }

    // ------------------------------------------------------------------ with the live parts and « Phonie → texte »

    private class Envoi(val url: String, val corps: ByteArray?)
    private val envois = ArrayList<Envoi>()
    private var reponse = 200 to "{\"ok\":true}"

    private fun direct(dossier: File? = null): Pair<StockageFichier, DirectSitePc> {
        val st = StockageFichier(tmp.newFile("r-" + System.nanoTime() + ".properties"))
        val site = SitePc(st, tmp.newFolder(), { false }, { t }, SitePc.Transport { _, u, _, c -> envois += Envoi(u, c?.octets()); reponse })
        fr.f4ioz.satcombo.demo.ModulesStation.pose(st, emptySet())
        if (dossier == null) site.sert("/api/site/essai", "POST") { k -> when (k) { "url" -> "https://example.org/api/publication/{type}"; "jeton" -> "le-jeton"; else -> "" } }
        else site.sert("/api/site/essai", "POST") { k -> when (k) { "cible" -> "dossier"; "dossier" -> dossier.absolutePath; else -> "" } }
        envois.clear()
        val d = DirectSitePc(st, site, { t })
        site.direct = d
        d.phonie = banc()
        return st to d
    }

    @Test fun `off by default - ticked, an over goes as direct-phonie, text only - a site refusing waits`() {
        val (st, d) = direct()
        assertFalse(d.on(DirectSitePc.Canal.PHONIE))
        val canal = { d.json().getJSONArray("canaux").let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("nom") == "phonie" } } }
        assertEquals("Sous-titres de la phonie", canal().getString("libelle")); assertFalse(canal().getBoolean("on")); assertEquals("coupe", canal().getString("etatPhonie"))
        liste = listOf(replique(1, debut = t))
        repeat(4) { t += 1_000L; d.tic() }
        assertTrue("off: nothing goes", envois.isEmpty())
        st.edit().putBoolean("site_direct_phonie", true).apply()
        // What was said while the box was off never goes.
        repeat(4) { t += 1_000L; d.tic() }
        assertTrue(envois.isEmpty())
        liste = liste!! + replique(2, "CQ de F4IOZ", debut = t, marques = listOf(PhonieSitePc.Marque("INDICATIF", "F4IOZ", 6, 11, "sur")), de = "F4IOZ")
        repeat(3) { t += 1_000L; d.tic() }
        val e = envois.single()
        assertEquals("https://example.org/api/publication/direct-phonie", e.url)
        val o = JSONObject(String(e.corps!!, Charsets.UTF_8))
        assertEquals("direct-phonie", o.getString("type")); assertEquals("CQ de F4IOZ", o.getString("texte"))
        assertEquals("sur", o.getJSONArray("elements").getJSONObject(0).getString("c"))
        assertEquals(setOf("type", "version", "id", "t", "dureeMs", "mode", "texte", "langue", "conf", "elements", "de"), o.keySet())
        assertTrue(canal().getLong("ok") > 0); assertEquals("envoi", canal().getString("etatPhonie"))
        // The site's own option off (403): said, and nothing more is tried for two minutes — the overs meanwhile are dropped.
        reponse = 403 to "{\"erreur\":\"le site ne montre pas les sous-titres de la phonie\"}"
        liste = liste!! + replique(3, "refusé", debut = t)
        repeat(3) { t += 1_000L; d.tic() }
        assertEquals(2, envois.size); assertTrue(canal().getString("erreur").contains("refusé par le site"))
        reponse = 200 to "{\"ok\":true}"
        liste = liste!! + replique(4, "pendant l'attente", debut = t)
        repeat(60) { t += 1_000L; d.tic() }
        assertEquals(2, envois.size)
        repeat(70) { t += 1_000L; d.tic() }
        liste = liste!! + replique(5, "après", debut = t)
        repeat(3) { t += 1_000L; d.tic() }
        assertEquals("après", JSONObject(String(envois.last().corps!!, Charsets.UTF_8)).getString("texte")); assertEquals(3, envois.size)
        // A site that does not know the type: left alone, without an error.
        reponse = 404 to "inconnu"
        liste = liste!! + replique(6, "inconnu", debut = t)
        repeat(3) { t += 1_000L; d.tic() }
        assertTrue(canal().getBoolean("nonPris")); assertEquals("", canal().getString("erreur"))
    }

    @Test fun `to a folder - nothing is ever written`() {
        val dos = tmp.newFolder("site-dossier")
        val (st, d) = direct(dos)
        st.edit().putBoolean("site_direct_phonie", true).apply()
        repeat(3) { t += 1_000L; d.tic() }
        liste = listOf(replique(1, "CQ de F4IOZ", debut = t))
        repeat(6) { t += 1_000L; d.tic() }
        assertTrue(envois.isEmpty())
        assertTrue(dos.walkTopDown().filter { it.isFile }.none { it.readText().contains("F4IOZ") })
    }

    // ------------------------------------------------------------------ « Phonie → texte » itself

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-phonie-site-" + System.nanoTime()).apply { mkdirs() }
    private val ouverts = ArrayList<PhoniePc>()
    @After fun fin() { ouverts.forEach { it.arrete() }; dossier.deleteRecursively() }
    @Volatile private var horloge = 1_760_000_000_000L
    private val rnd = java.util.Random(3)

    private class Faux(@Volatile var texte: String) : MoteurPhonie {
        override fun demarre() = Message.Pret("turbo", "cpu", "int8", 0.1, "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean): Message =
            Message.Reponse(id, "fr", 0.99, 0.2, listOf(ProtocolePhonie.Morceau(0.0, 3.0, texte, -0.2, 0.01, 1.2)), "")
        override fun arrete() {}
    }

    private fun parle(p: PhoniePc) {
        val rate = 48_000
        val une = (0 until rate * 4).map { i ->
            val x = i.toDouble() / rate
            val v = if (x < 2.0) 0.0 else (0.5 + 0.5 * sin(2 * PI * 4 * x)).let { s -> s * s * (0.2 * sin(2 * PI * 300 * x) + 0.1 * sin(2 * PI * 1200 * x)) }
            ((v + rnd.nextGaussian() * 0.005) * 32767).toInt().toShort()
        }.toShortArray()
        val tout = ShortArray(une.size + rate * 2) { if (it < une.size) une[it] else (rnd.nextGaussian() * 0.005 * 32767).toInt().toShort() }
        var i = 0
        while (i < tout.size) { val k = minOf(4800, tout.size - i); horloge += k * 1000L / rate; p.ecouteCarte(tout.copyOfRange(i, i + k), k, rate); i += k }
    }
    private fun attend(ms: Long, condition: () -> Boolean): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) { if (condition()) return true; Thread.sleep(20) }
        return condition()
    }

    @Test fun `the bubbles say how sure each callsign is, and the subtitles are the same overs - none while it is off`() {
        val f = Faux("CQ de Foxtrot quatre India Oscar Zoulou, à vous")
        val p = PhoniePc(StockageMemoire(), InstallPhoniePc(dossier), File(dossier, "phonie"), { horloge }, fabrique = { f }).also { ouverts += it }
        assertNull("off: no subtitle source at all", p.sousTitres())
        p.actif = true
        parle(p)
        assertTrue(attend(8_000) { p.bulles().size == 1 })
        fun elements() = p.json(0).getJSONArray("bulles").let { a -> (0 until a.length()).map { a.getJSONObject(it).getJSONArray("elements").getJSONObject(0) } }
        // Said once: likely, not confirmed; what was said beside it.
        elements().single().let { e -> assertEquals("F4IOZ", e.getString("v")); assertEquals("probable", e.getString("c")); assertEquals("Foxtrot quatre India Oscar Zoulou", e.getString("dit")) }
        // Said again in the next over: both sure.
        parle(p)
        assertTrue(attend(8_000) { p.bulles().size == 2 })
        assertEquals(listOf("sur", "sur"), elements().map { it.getString("c") })
        // Another reading one letter off, less supported: doubtful, the other proposed — its text unchanged.
        f.texte = "Foxtrot quatre India Oscar Sierra"
        parle(p)
        assertTrue(attend(8_000) { p.bulles().size == 3 })
        elements().last().let { e -> assertEquals("F4IOS", e.getString("v")); assertEquals("incertain", e.getString("c")); assertEquals("F4IOZ", e.getString("p")) }
        assertEquals("F4IOS", p.bulles().last().texte)
        // The day's file keeps the elements as before (no certainty written: it is worked out when shown).
        assertFalse(p.fichierJour(horloge).readText().contains("\"c\":"))
        // The subtitles: the same overs, their marks judged; who spoke only when not doubtful.
        val st = p.sousTitres()!!
        assertEquals(3, st.size)
        assertEquals("sur", st[0].marques.single().certitude); assertEquals("F4IOZ", st[0].de)
        assertEquals("incertain", st[2].marques.single().certitude); assertEquals("F4IOZ", st[2].marques.single().propose); assertNull(st[2].de)
        p.actif = false
        assertNull(p.sousTitres())
    }
}

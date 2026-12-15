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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.sin

/**
 * « Texte en direct »: the over written out while it goes on (provisional texts behind the closed overs, the final one in their place),
 * the overs cut shorter, the next part told what the first said; SatMe-PC's way (off, 25 s) unchanged by default. A bench in compressed
 * time with a fake engine taking the times measured on the card (faster-whisper turbo, float16): 0.6 s for a short over, 2.7 s for 24 s.
 */
class PhonieDirectTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-phonie-direct-" + System.nanoTime()).apply { mkdirs() }
    private val ouverts = ArrayList<PhoniePc>()
    @After fun fin() { ouverts.forEach { it.arrete() }; dossier.deleteRecursively() }

    /** The virtual clock: moved by the sound given; the engine's work counted in it too ([COMPRESSION] times faster on the wall). */
    @Volatile private var horloge = 1_760_000_000_000L

    /**
     * An engine taking `0.5 s + 0.09 s per second of sound` (the card's times), and writing as many words as were said (2.5 a second):
     * a longer piece of the same over, more of the same sentence.
     */
    private class Chrono(val compression: Double) : MoteurPhonie {
        val appels = CopyOnWriteArrayList<Pair<Double, String>>()
        override fun demarre(): Message.Pret = Message.Pret("turbo", "cuda", "float16", 0.1, "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean): Message = transcrit(id, pcm, langue, traduire, "", "", "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean, cible: String, prompt: String, mots: String): Message {
            val s = pcm.size / 16_000.0
            appels += s to prompt
            val calcul = 0.5 + 0.09 * s
            Thread.sleep((calcul * 1000 / compression).toLong())
            val n = (s * 2.5).toInt().coerceIn(1, MOTS.size)
            return Message.Reponse(id, "fr", 0.99, calcul, listOf(ProtocolePhonie.Morceau(0.0, s, MOTS.take(n).joinToString(" "), -0.2, 0.01, 1.2)), "")
        }
        override fun arrete() {}
        companion object {
            val MOTS = ("nous avons une belle propagation ce matin sur la bande avec des signaux forts venant du sud et une antenne verticale " +
                "posée sur le toit de la maison depuis le printemps dernier quand le vent soufflait encore très fort sur toute la côte atlantique " +
                "pendant que les voisins regardaient passer les nuages au-dessus du jardin fleuri").split(' ')
        }
    }

    private fun phonie(moteur: MoteurPhonie, maxS: Double? = null, direct: Boolean? = null): PhoniePc {
        val st = StockageMemoire()
        val p = if (maxS == null || direct == null) PhoniePc(st, InstallPhoniePc(dossier), File(dossier, "phonie"), { horloge }, fabrique = { moteur })
            else PhoniePc(st, InstallPhoniePc(dossier), File(dossier, "phonie"), { horloge }, fabrique = { moteur }, maxPassageS = maxS, directDefaut = direct)
        return p.also { ouverts += it }
    }

    private val rnd = java.util.Random(5)
    /** [s] seconds of something like speech (syllables at 4 Hz) or, [voix] false, of a quiet hiss, at 16 kHz. */
    private fun son(s: Double, voix: Boolean): ShortArray = ShortArray((s * 16_000).toInt()) { i ->
        val t = i / 16_000.0
        val v = if (!voix) 0.0 else (0.5 + 0.5 * sin(2 * PI * 4 * t)).let { y -> y * y * (0.2 * sin(2 * PI * 300 * t) + 0.1 * sin(2 * PI * 1200 * t)) }
        ((v + rnd.nextGaussian() * 0.005) * 32767).toInt().toShort()
    }

    /** [x] given 100 ms at a time, the clock moving with it, [compression] times faster than real time; [pendant] after each block. */
    private fun joue(p: PhoniePc, x: ShortArray, compression: Double, pendant: () -> Unit = {}) {
        var i = 0
        while (i < x.size) {
            val k = minOf(1_600, x.size - i)
            horloge += k * 1000L / 16_000
            p.ecouteCarte(x.copyOfRange(i, i + k), k, 16_000)
            pendant()
            Thread.sleep((100 / compression).toLong())
            i += k
        }
    }

    private fun attend(ms: Long, condition: () -> Boolean): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) { if (condition()) return true; Thread.sleep(10) }
        return condition()
    }

    private class Resultat(val apparition: Double, val finales: Int, val appels: Int, val vuProvisoire: Boolean, val p: PhoniePc, val moteur: Chrono)

    /** Overs of 10, 15, 20 and 24 s, 3 s apart: the mean time from an over's start to its first text. */
    private fun banc(maxS: Double?, direct: Boolean?): Resultat {
        val m = Chrono(COMPRESSION)
        val p = phonie(m, maxS, direct)
        p.actif = true
        assertTrue(attend(5_000) { p.etat == "prêt" })
        var vu = false
        val guette = { if (p.provisoires().isNotEmpty()) vu = true }
        joue(p, son(2.0, false), COMPRESSION)
        for (s in listOf(10.0, 15.0, 20.0, 24.0)) { joue(p, son(s, true), COMPRESSION, guette); joue(p, son(3.0, false), COMPRESSION, guette) }
        joue(p, son(3.0, false), COMPRESSION)
        assertTrue(attend(20_000) { p.enFile == 0 && p.retardS() == 0.0 })
        Thread.sleep(300)
        return Resultat(p.apparitionMoyenneS(), p.bulles().size, m.appels.size, vu, p, m)
    }

    @Test fun `satme-pc par defaut - pas de texte provisoire, passages de 25 s, comme avant`() {
        val r = banc(null, null)
        assertFalse(r.p.direct)
        assertFalse("aucun provisoire", r.vuProvisoire)
        // One call per over: none cut (24 s < 25 s), nothing provisional asked.
        assertEquals(4, r.finales); assertEquals(4, r.appels)
        val j = r.p.json(0)
        assertFalse(j.getBoolean("direct")); assertEquals(0, j.getJSONArray("provisoires").length())
        // The first text comes after the whole over.
        assertTrue("apparition ${r.apparition}", r.apparition > 10.0)
        println(String.format(Locale.FRANCE, "BANC phonie · SatMe-PC (25 s, sans direct) : texte %.1f s après le début du passage, %d appels", r.apparition, r.appels))
    }

    @Test fun `texte en direct - provisoires pendant le passage, finale a la place, rien d'autre`() {
        val r = banc(12.0, true)
        assertTrue(r.p.direct)
        assertTrue("des provisoires montrés", r.vuProvisoire)
        // The 15, 20 and 24 s overs cut at 12 s at most: more finals than overs, each at most 12 s.
        assertTrue("${r.finales} finales", r.finales in 6..9)
        r.p.bulles().forEach { assertTrue("${it.dureeS}", it.dureeS <= 12.05) }
        // Provisionals were asked besides the finals, and all are gone once the overs closed.
        assertTrue("${r.appels} appels", r.appels > r.finales)
        assertEquals(0, r.p.json(0).getJSONArray("provisoires").length())
        // The day's file holds the finals only.
        val lignes = r.p.fichierJour(horloge).readLines().map { JSONObject(it) }
        assertEquals(r.finales, lignes.size)
        assertFalse(lignes.any { it.has("provisoire") })
        // A part that goes on from a cut is told what the first part said (the end of its prompt).
        val premiere = r.p.bulles()[1].texte
        assertTrue("suite : ${r.moteur.appels.map { it.second.takeLast(60) }}", r.moteur.appels.any { it.second.endsWith(premiere.takeLast(40)) })
        assertTrue("apparition ${r.apparition}", r.apparition <= 4.0)
        println(String.format(Locale.FRANCE, "BANC phonie · TellusMe (12 s, direct) : texte %.1f s après le début du passage, %d finales, %d appels", r.apparition, r.finales, r.appels))
    }

    @Test fun `fenetre glissante - le texte en cours grandit toutes les secondes ou deux, avant la pause`() {
        val m = Chrono(COMPRESSION)
        val p = phonie(m, 12.0, true)
        p.actif = true
        assertTrue(attend(5_000) { p.etat == "prêt" })
        joue(p, son(1.0, false), COMPRESSION)
        val debut = horloge
        val vus = LinkedHashMap<String, Double>()
        joue(p, son(9.0, true), COMPRESSION) {
            p.provisoires().forEach { b -> vus.putIfAbsent(b.texte, (horloge - debut) / 1000.0) }
        }
        // Still speaking (no pause yet): several texts, each longer than the one before, the first soon.
        assertTrue("textes ${vus.keys}", vus.size >= 3)
        assertTrue("premier à ${vus.values.first()} s", vus.values.first() <= 3.5)
        val textes = vus.keys.toList()
        textes.zipWithNext().forEach { (a, b) -> assertTrue("$a -> $b", b.length >= a.length) }
        assertTrue("aucune finale avant la pause", p.bulles().isEmpty())
        // The pause: the final text takes their place.
        joue(p, son(2.0, false), COMPRESSION)
        assertTrue(attend(5_000) { p.bulles().size == 1 && p.provisoires().isEmpty() })
        println(String.format(Locale.FRANCE, "BANC fenêtre glissante : premier texte à %.1f s de la parole, %d versions avant la pause", vus.values.first(), vus.size))
    }

    @Test fun `le provisoire se montre dans le json, sans indicatifs, et se coupe`() {
        val m = Chrono(COMPRESSION)
        val p = phonie(m, 12.0, true)
        p.actif = true
        assertTrue(attend(5_000) { p.etat == "prêt" })
        joue(p, son(1.0, false), COMPRESSION)
        var j: JSONObject? = null
        joue(p, son(6.0, true), COMPRESSION) { if (j == null) p.json(0).getJSONArray("provisoires").let { a -> if (a.length() > 0) j = a.getJSONObject(0) } }
        val b = j!!
        assertTrue(b.getBoolean("provisoire")); assertTrue(b.getLong("id") < 0)
        assertEquals(0, b.getJSONArray("elements").length())
        assertTrue(b.getString("texte").startsWith("nous avons"))
        // Nothing kept, nothing among the bubbles while it lasts.
        assertTrue(p.bulles().isEmpty())
        joue(p, son(2.0, false), COMPRESSION)
        assertTrue(attend(5_000) { p.bulles().size == 1 })
        assertEquals(0, p.provisoires().size)
        assertEquals(b.getLong("t"), p.bulles()[0].t)
        // Switched off: none asked any more.
        p.action("/api/phonie", mapOf("direct" to "0"))
        assertFalse(p.direct)
        val avant = m.appels.size
        joue(p, son(6.0, true) + son(2.0, false), COMPRESSION)
        assertTrue(attend(5_000) { p.bulles().size == 2 })
        assertEquals(avant + 1, m.appels.size)
    }

    private companion object { const val COMPRESSION = 4.0 }
}

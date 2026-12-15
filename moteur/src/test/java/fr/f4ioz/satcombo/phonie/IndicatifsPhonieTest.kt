/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.phonie

import fr.f4ioz.satcombo.phonie.IndicatifsPhonie.Certitude
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The callsigns of « Phonie → texte » read exactly: a set of overs as a speech engine writes them (`phrases-indicatifs.tsv`:
 * French, English, Spanish, Italian, German, with its usual mistakes — TellusMe's measuring set of 24/11/2026) fixes how many
 * the engine reads right and that no callsign is asserted that was not said; then how sure each one is said to be, and that a
 * doubtful reading is never replaced by a known callsign. Before [IndicatifsPhonie] came into the engine it read [AVANT] of
 * them right and asserted 10 callsigns nobody said.
 */
class IndicatifsPhonieTest {

    private class Phrase(val langue: String, val brut: String, val attendus: Set<String>)

    private fun phrases(): List<Phrase> = javaClass.getResourceAsStream("phrases-indicatifs.tsv")!!.readBytes().toString(Charsets.UTF_8).lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }.map { l -> l.split('\t').let { c -> Phrase(c[0], c[1], c.getOrElse(2) { "" }.split(',').filter { it.isNotBlank() }.toSet()) } }

    private fun lis(brut: String, langue: String): Pair<String, List<AnalysePhonie.Element>> {
        val texte = LangageOm.corrige(brut, langue, LangageOm.Vocabulaire.VIDE, EpellationRadio.Contexte())
        return texte to AnalysePhonie.analyse(texte, langue)
    }
    private fun indicatifs(l: List<AnalysePhonie.Element>) = l.filter { it.genre == AnalysePhonie.Genre.INDICATIF }

    /** Every callsign the engine finds, sure or not. */
    private fun tous(p: Phrase): Set<String> = indicatifs(lis(p.brut, p.langue).second).map { it.valeur }.toSet()

    /** The callsigns the engine asserts (sure or likely) and the ones it gives as doubtful. */
    private fun affirmes(p: Phrase): Pair<Set<String>, Set<String>> {
        val (texte, els) = lis(p.brut, p.langue)
        val j = IndicatifsPhonie.juge(els, texte)
        val dits = els.indices.filter { els[it].genre == AnalysePhonie.Genre.INDICATIF }
        return dits.filter { j[it]!!.certitude != Certitude.INCERTAIN }.map { els[it].valeur }.toSet() to dits.filter { j[it]!!.certitude == Certitude.INCERTAIN }.map { els[it].valeur }.toSet()
    }

    @Test fun `the set of overs - how many are read right, and no false callsign`() {
        val l = phrases()
        assertEquals(72, l.size); assertTrue(l.map { it.langue }.toSet().containsAll(setOf("fr", "en", "es", "it", "de")))
        val sb = StringBuilder()
        var bons = 0; var faux = 0; var fauxTous = 0
        for (p in l) {
            val (z, douteux) = affirmes(p)
            if (z == p.attendus) bons++
            faux += (z - p.attendus).size; fauxTous += (tous(p) - p.attendus).size
            if (z != p.attendus) sb.append("RESTE    ").append(p.langue).append(" | ").append(p.brut).append("\n         attendu ").append(p.attendus)
                .append(" · lu ").append(z).append(if (douteux.isEmpty()) "" else " (douteux, non affirmés : $douteux)").append(" · écrit « ").append(lis(p.brut, p.langue).first).append(" »\n")
        }
        sb.append("phrases ").append(l.size).append(" · justes ").append(bons).append(" (avant : ").append(AVANT).append(") · faux indicatifs affirmés ").append(faux)
            .append(" (avant : 10) · faux en comptant les douteux ").append(fauxTous).append("\n")
        File(System.getProperty("java.io.tmpdir"), "mesure-indicatifs-moteur.txt").writeText(sb.toString())
        println(sb)
        // The rate is fixed here: a change that reads fewer overs right, or asserts a callsign that was not said, fails.
        assertTrue(sb.toString(), bons >= APRES)
        assertEquals(sb.toString(), 0, faux)
    }

    @Test fun `the engine's mistakes are put right inside a spelling only - a sentence is left alone`() {
        assertEquals("Golf four Alpha Bravo Charlie", IndicatifsPhonie.prepare("Golf for Alpha Bravo Charlie"))
        assertEquals("Echo India eight Golf Quebec", IndicatifsPhonie.prepare("Echo India ate Golf Quebec"))
        assertEquals("Sierra Mike Five Bravo Sierra Zulu", IndicatifsPhonie.prepare("Sierra Mike Five Bravo Sierra Zed"))
        assertEquals("Kilo Delta nine, Sierra Victor", IndicatifsPhonie.prepare("Kilo Delta nine, uh, Sierra Victor"))
        for (s in listOf("Thanks for the call, I ate at two and went to bed.", "Merci pour le QSO, à bientôt sur l'air.", "This one is for you and for me too.",
            "Je porte la barre du mât, il est portable.", "Der Zettel liegt auf dem Tisch, äh, glaube ich.", "Euh, je ne sais pas, peut-être demain.", "Il y a, euh, à peu près dix watts.",
            "La lettera zeta è l'ultima dell'alfabeto.", ""))
            assertEquals(s, IndicatifsPhonie.prepare(s))
    }

    private fun un(valeur: String, texte: String = valeur) = AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, valeur, texte.indexOf(valeur).coerceAtLeast(0), texte.indexOf(valeur).coerceAtLeast(0) + valeur.length)

    @Test fun `said once - likely, not confirmed - said again or known to the station - sure`() {
        val j = IndicatifsPhonie.juge(listOf(un("F4IOZ")), "F4IOZ").single()!!
        assertEquals(Certitude.PROBABLE, j.certitude); assertNull(j.propose)
        // Said twice in the over.
        assertEquals(Certitude.SUR, IndicatifsPhonie.juge(listOf(un("F4IOZ"), un("F4IOZ")), "F4IOZ F4IOZ")[0]!!.certitude)
        // Said in an over around it; with « /P » it is the same station.
        assertEquals(listOf("repete"), IndicatifsPhonie.juge(listOf(un("F4IOZ/P")), "F4IOZ/P", autour = listOf("F4IOZ")).single()!!.raisons)
        // Known on the frequency (cluster, skimmer), in the logbook, in the SCP base.
        assertEquals(Certitude.SUR, IndicatifsPhonie.juge(listOf(un("F4IOZ")), "F4IOZ", savoir = IndicatifsPhonie.Savoir(frequence = setOf("F4IOZ"))).single()!!.certitude)
        assertEquals(Certitude.SUR, IndicatifsPhonie.juge(listOf(un("F4IOZ")), "F4IOZ", savoir = IndicatifsPhonie.Savoir(carnet = setOf("F4IOZ"))).single()!!.certitude)
        assertEquals(listOf("scp"), IndicatifsPhonie.juge(listOf(un("F4IOZ")), "F4IOZ", savoir = IndicatifsPhonie.Savoir(scp = { it == "F4IOZ" })).single()!!.raisons)
        // A square or a report is not judged.
        assertNull(IndicatifsPhonie.juge(listOf(AnalysePhonie.Element(AnalysePhonie.Genre.CARRE, "JN18", 0, 4)), "JN18").single())
    }

    @Test fun `a vote between the readings - the one less supported is doubtful, the other proposed, never put in its place`() {
        // Three readings in the over: F4IOZ twice, F4IOS once.
        val texte = "F4IOZ, F4IOZ, F4IOS"
        val els = listOf(AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, "F4IOZ", 0, 5), AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, "F4IOZ", 7, 12),
            AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, "F4IOS", 14, 19))
        val j = IndicatifsPhonie.juge(els, texte)
        assertEquals(listOf(Certitude.SUR, Certitude.SUR, Certitude.INCERTAIN), j.map { it!!.certitude })
        assertEquals("F4IOZ", j[2]!!.propose); assertNull(j[0]!!.propose)
        // The element itself is untouched: what was heard stays what is shown.
        assertEquals("F4IOS", els[2].valeur)
        // The overs around vote too.
        val seul = IndicatifsPhonie.juge(listOf(un("F4IOS")), "F4IOS", autour = listOf("F4IOZ", "F4IOZ")).single()!!
        assertEquals(Certitude.INCERTAIN, seul.certitude); assertEquals("F4IOZ", seul.propose)
        // One letter off a callsign spotted on the frequency: doubtful, that one proposed — the reading is not changed into it.
        val spot = IndicatifsPhonie.juge(listOf(un("DM9EED")), "DM9EED", savoir = IndicatifsPhonie.Savoir(frequence = setOf("DM9EE"))).single()!!
        assertEquals(Certitude.INCERTAIN, spot.certitude); assertEquals("DM9EE", spot.propose)
        // One letter off a callsign of the logbook, nothing else known: still likely, the logbook's one only proposed.
        val carnet = IndicatifsPhonie.juge(listOf(un("F4IOS")), "F4IOS", savoir = IndicatifsPhonie.Savoir(carnet = setOf("F4IOZ"))).single()!!
        assertEquals(Certitude.PROBABLE, carnet.certitude); assertEquals("F4IOZ", carnet.propose)
        // Two candidates: none is proposed (nothing is guessed).
        assertNull(IndicatifsPhonie.juge(listOf(un("F4IOS")), "F4IOS", autour = listOf("F4IOZ", "F4IOZ", "F4IOX", "F4IOX")).single()!!.propose)
        // Both readings equally supported: neither is called wrong.
        assertEquals(listOf(Certitude.PROBABLE, Certitude.PROBABLE), IndicatifsPhonie.juge(listOf(un("F4IOZ"), un("F4IOS")), "F4IOZ F4IOS").map { it!!.certitude })
        // Read twice each, one more often than the other: two stations (F5SIM and F0SIM in the same QSO), not one misread.
        assertEquals(listOf(Certitude.SUR, Certitude.SUR), IndicatifsPhonie.juge(listOf(un("F5SIM"), un("F0SIM")), "F5SIM F0SIM", autour = listOf("F5SIM", "F0SIM", "F0SIM", "F0SIM")).map { it!!.certitude })
        // Two different stations that both exist on the frequency are both sure.
        assertEquals(listOf(Certitude.SUR, Certitude.SUR), IndicatifsPhonie.juge(listOf(un("F4IOZ"), un("F4IOS")), "F4IOZ F4IOS",
            savoir = IndicatifsPhonie.Savoir(frequence = setOf("F4IOZ", "F4IOS"))).map { it!!.certitude })
    }

    @Test fun `taken back by the speaker, or of an odd shape - doubtful`() {
        val texte = "F40IO, euh non, F4IOZ."
        val j = IndicatifsPhonie.juge(listOf(AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, "F40IO", 0, 5), AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, "F4IOZ", 16, 21)), texte)
        assertEquals(Certitude.INCERTAIN, j[0]!!.certitude); assertTrue("repris" in j[0]!!.raisons); assertEquals(Certitude.PROBABLE, j[1]!!.certitude)
        for (t in listOf("G4ABC, sorry, G4ABD", "DL1ABC nein, DL1ABD", "EA3JE, correction, EA3JF")) assertEquals(t, Certitude.INCERTAIN,
            IndicatifsPhonie.juge(listOf(AnalysePhonie.Element(AnalysePhonie.Genre.INDICATIF, t.substringBefore(',').substringBefore(' '), 0, t.indexOfFirst { it == ',' || it == ' ' })), t).single()!!.certitude)
        // « no » further on in the sentence is not a correction of the callsign.
        assertEquals(Certitude.PROBABLE, IndicatifsPhonie.juge(listOf(un("G4ABC")), "G4ABC you are five nine, there is no QRM here").single()!!.certitude)
        // A long suffix, no country: doubtful until something confirms it.
        assertEquals(Certitude.INCERTAIN, IndicatifsPhonie.juge(listOf(un("F4ABCD")), "F4ABCD").single()!!.certitude)
        assertEquals(Certitude.SUR, IndicatifsPhonie.juge(listOf(un("F4ABCD")), "F4ABCD", savoir = IndicatifsPhonie.Savoir(scp = { true })).single()!!.certitude)
        // A report read into the callsign after « portable »: doubtful, the callsign without it proposed.
        IndicatifsPhonie.juge(listOf(un("EA4ZK/P59")), "EA4ZK/P59", autour = listOf("EA4ZK")).single()!!.let { assertEquals(Certitude.INCERTAIN, it.certitude); assertEquals("EA4ZK/P", it.propose) }
        assertEquals(Certitude.INCERTAIN, IndicatifsPhonie.juge(listOf(un("QA1ABC")), "QA1ABC").single()!!.certitude)
        assertEquals(Certitude.PROBABLE, IndicatifsPhonie.juge(listOf(un("QA1ABC")), "QA1ABC", fictif = { true }).single()!!.certitude)
    }

    @Test fun `what was said, beside the written callsign`() {
        val brut = "CQ de Foxtrot quatre India Oscar Zoulou, ici F1ABC"
        val (texte, els) = lis(brut, "fr")
        assertEquals(listOf("F4IOZ", "F1ABC"), indicatifs(els).map { it.valeur })
        val d = IndicatifsPhonie.dits(els, brut, "fr")
        val parIndicatif = els.indices.filter { els[it].genre == AnalysePhonie.Genre.INDICATIF }.associate { els[it].valeur to d[it] }
        assertEquals("Foxtrot quatre India Oscar Zoulou", parIndicatif["F4IOZ"])
        // Said as it is written: nothing to add.
        assertNull(parIndicatif["F1ABC"])
        assertTrue(texte.contains("F4IOZ"))
        // No engine text kept (it was the same as the written one): nothing.
        assertEquals(listOf(null, null), IndicatifsPhonie.dits(indicatifs(els), "", "fr"))
        assertFalse(IndicatifsPhonie.dits(els, "x".repeat(500) + " Foxtrot quatre India Oscar Zoulou", "fr").any { (it?.length ?: 0) > IndicatifsPhonie.DIT_MAX })
    }

    @Test fun `in the writing itself - one bar for « barre portable », no report in the callsign, « Zède », « portatile »`() {
        fun ecrit(brut: String, langue: String) = LangageOm.corrige(brut, langue)
        assertEquals("Ici F6KMX/P, vous êtes 59.", ecrit("Ici Foxtrot six Kilo Mike X-ray barre portable, vous êtes cinq neuf.", "fr"))
        assertEquals("F4HWS/M, bonne route.", ecrit("Foxtrot quatre Hôtel Whisky Sierra barre mobile, bonne route.", "fr"))
        assertEquals("IW9HLM/P, grazie.", ecrit("India Whiskey nove Hotel Lima Mike barra portatile, grazie.", "it"))
        assertEquals("Ici F4IOZ, à vous.", ecrit("Ici Fox quatre India Oscar Zède, à vous.", "fr"))
        assertEquals("This is G4ABC", ecrit("This is Golf for Alpha Bravo Charlie", "en"))
        assertEquals("KD9SV, you are 59.", ecrit("Kilo Delta nine, uh, Sierra Victor, you are five nine.", "en"))
        // The report said right after « portable » stays a report.
        val t = ecrit("Eco Alfa cuatro Zeta Kilo barra portátil, cinco nueve.", "es")
        assertEquals("EA4ZK/P, 59.", t)
        assertEquals(listOf("EA4ZK/P" to AnalysePhonie.Genre.INDICATIF, "59" to AnalysePhonie.Genre.REPORT), AnalysePhonie.analyse(t, "es").map { it.valeur to it.genre })
        assertEquals(listOf("EA4ZK/P", "59"), AnalysePhonie.analyse("EA4ZK portable 59", "es").map { it.valeur })
        assertFalse(AnalysePhonie.plausible("EA4ZK/P59")); assertTrue(AnalysePhonie.plausible("EA4ZK/P")); assertTrue(AnalysePhonie.plausible("F/EA4ZK/P"))
        // A callsign between commas is read by itself; a breath in the middle of one does not cut it.
        assertEquals("CQ de F4IOZ, F4IOZ, 59", ecrit("CQ de Foxtrot quatre India Oscar Zoulou, Foxtrot quatre India Oscar Zoulou, cinq neuf", "fr"))
        assertEquals("EA3JE", ecrit("Echo Alfa trois Juliette, Echo", "fr"))
        assertEquals("IK0XBJ/M.", ecrit("India Kilo zero Xray Bravo Juliet, barra mobile.", "it"))
        // The Q code said letter by letter is still read (« Zed » is its Z there, not a spelling's).
        assertEquals("QRZ ?", ecrit("Q R Zed ?", "en"))
    }

    @Test fun `an over's elements as they are shown - judged, with what was said`() {
        val brut = "CQ de Foxtrot quatre India Oscar Zoulou, Foxtrot quatre India Oscar Zoulou, cinq neuf"
        val (texte, els) = lis(brut, "fr")
        val l = IndicatifsPhonie.lectures(els, texte, brut, "fr")
        assertEquals(els.size, l.size)
        assertEquals(texte, listOf("F4IOZ", "F4IOZ", "59"), els.map { it.valeur })
        val i = l.first { it.element.genre == AnalysePhonie.Genre.INDICATIF }
        assertEquals(Certitude.SUR, i.jugement!!.certitude); assertEquals("Foxtrot quatre India Oscar Zoulou", i.dit)
        assertEquals("sur", i.json().getString("c")); assertEquals("F4IOZ", i.json().getString("v")); assertFalse(i.json().has("p"))
        val r = l.first { it.element.genre == AnalysePhonie.Genre.REPORT }
        assertNull(r.jugement); assertNull(r.dit); assertFalse(r.json().has("c"))
        // The element's own JSON (the day's file) is what it was: nothing added to it.
        assertEquals(setOf("g", "v", "d", "f", "s", "k"), els.first().json().keySet())
        val doute = IndicatifsPhonie.lectures(listOf(un("F4IOS")), "F4IOS", "", "fr", autour = listOf("F4IOZ", "F4IOZ")).single()
        assertEquals("incertain", doute.json().getString("c")); assertEquals("F4IOZ", doute.json().getString("p"))
    }

    companion object {
        /** Overs read right before [IndicatifsPhonie] was in the engine, and at least this many now (of the set's 72). */
        const val AVANT = 55
        const val APRES = 71
    }
}

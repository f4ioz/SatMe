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
import kotlin.math.PI
import kotlin.math.sin

/** « Phonie → texte » without Python nor a GPU: a fake engine, in the process or as a child process. */
class PhoniePcTest {

    private val dossier = File(System.getProperty("java.io.tmpdir"), "satme-phonie-" + System.nanoTime()).apply { mkdirs() }
    private val ouverts = ArrayList<PhoniePc>()
    @After fun fin() { ouverts.forEach { it.arrete() }; dossier.deleteRecursively() }

    /** An engine answering [texte] for every over, after [delaiMs]; [panne]: fails the first [panne] overs as a crash. */
    private class Faux(var texte: String, val delaiMs: Long = 0, var panne: Int = 0) : MoteurPhonie {
        var demarrages = 0; var recus = 0
        /** The language asked for at each over (« » = detect, « ~fr » = the language guessed). */
        val langues = java.util.concurrent.CopyOnWriteArrayList<String>()
        override fun demarre(): Message.Pret { demarrages++; return Message.Pret("turbo", "cpu", "int8", 0.1, "") }
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean): Message {
            recus++; langues += langue
            if (panne > 0) { panne--; throw IllegalStateException("le moteur s'est arrêté (code 134)") }
            Thread.sleep(delaiMs)
            return Message.Reponse(id, "fr", 0.99, 0.2, listOf(ProtocolePhonie.Morceau(0.0, 3.0, texte, -0.2, 0.01, 1.2)),
                if (traduire) "translated" else "")
        }
        override fun arrete() {}
    }

    private fun phonie(faux: Faux): PhoniePc {
        val st = StockageMemoire()
        return PhoniePc(st, InstallPhoniePc(dossier), File(dossier, "phonie"), { horloge }, fabrique = { faux }).also { ouverts += it }
    }

    /** The clock moves with the sound given, as it would in real time. */
    @Volatile private var horloge = 1_760_000_000_000L
    private val rnd = java.util.Random(3)
    /** [n] overs of 2 s at 48 kHz with 2 s of noise between, as a sound card's blocks. */
    private fun parle(p: PhoniePc, n: Int, sdr: Boolean = false, aussiCarte: Boolean = false) {
        val rate = 48_000
        val une = (0 until rate * 4).map { i ->
            val t = i.toDouble() / rate
            val v = if (t < 2.0) 0.0 else (0.5 + 0.5 * sin(2 * PI * 4 * t)).let { s -> s * s * (0.2 * sin(2 * PI * 300 * t) + 0.1 * sin(2 * PI * 1200 * t)) }
            ((v + rnd.nextGaussian() * 0.005) * 32767).toInt().toShort()
        }.toShortArray()
        val tout = ShortArray(une.size * n + rate * 2) { if (it < une.size * n) une[it % une.size] else (rnd.nextGaussian() * 0.005 * 32767).toInt().toShort() }
        var i = 0
        while (i < tout.size) {
            val k = minOf(4800, tout.size - i)
            val bloc = tout.copyOfRange(i, i + k)
            horloge += k * 1000L / rate
            if (sdr) p.ecouteSdr(bloc, k, rate, null) else p.ecouteCarte(bloc, k, rate)
            if (aussiCarte) p.ecouteCarte(bloc, k, rate)
            i += k
        }
    }

    private fun attend(ms: Long, condition: () -> Boolean): Boolean {
        val fin = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < fin) { if (condition()) return true; Thread.sleep(20) }
        return condition()
    }

    @Test fun `un message vocal genesis ecrit sous sa source a son heure`() {
        val f = Faux("En un lugar de la Mancha")
        val p = phonie(f)
        // A made-up message: 2 s of a tone at 8 kHz, as libcodec2 gives it.
        val pcm = ShortArray(16_000) { (8_000 * sin(2 * PI * 440 * it / 8_000.0)).toInt().toShort() }
        val debut = horloge - 3_600_000L
        // Off: nothing starts for it, the reason said.
        assertTrue(p.transcritMessage(pcm, 8_000, debut, "HADES-SA (SpinnyONE)")!!.contains("coupé"))
        assertEquals(0, f.demarrages)
        p.actif = true
        assertEquals(null, p.transcritMessage(pcm, 8_000, debut, "HADES-SA (SpinnyONE)"))
        assertTrue(attend(5_000) { p.bulles().isNotEmpty() })
        val b = p.bulles().last()
        assertEquals(fr.f4ioz.satcombo.telemesure.VoixGenesis.SOURCE_PHONIE, b.source)
        assertEquals(debut, b.t)
        assertEquals("HADES-SA (SpinnyONE)", b.satellite)
        // Brought to 16 kHz, its whole length.
        assertEquals(2.0, b.dureeS, 0.25)
        // Kept with the day of the message.
        val l = p.fichierJour(debut).readLines().map { JSONObject(it) }
        assertEquals("genesis", l.last().getString("src"))
    }

    @Test fun `un message genesis fini - phonie coupee, le moteur pour lui seul puis arrete`() {
        val f = Faux("Hola desde HADES")
        val p = phonie(f)
        val pcm = ShortArray(16_000) { (8_000 * sin(2 * PI * 440 * it / 8_000.0)).toInt().toShort() }
        val debut = horloge - 600_000L
        // Asked from the journal while off: refused, as before.
        assertTrue(p.transcritMessage(pcm, 8_000, debut, "HADES-SA")!!.contains("coupé"))
        // Written down by itself, the engine not installed: nothing starts, the reason said.
        assertTrue(p.transcritMessage(pcm, 8_000, debut, "HADES-SA", seulPermis = true)!!.contains("installé"))
        assertEquals(0, f.demarrages)
        assertFalse(p.seul)
        // Installed: the engine for this message alone, « Phonie → texte » still off.
        File(dossier, "stt/bin").mkdirs(); File(dossier, "stt/bin/python").writeText("")
        assertEquals(null, p.transcritMessage(pcm, 8_000, debut, "HADES-SA", seulPermis = true))
        assertFalse(p.actif)
        assertTrue(p.seul)
        assertTrue(attend(5_000) { p.bulles().any { it.source == "genesis" } })
        assertEquals(1, f.demarrages)
        assertEquals("Hola desde HADES", p.bulles().last().texte)
        assertTrue(p.json(0).getBoolean("seul"))
        assertFalse(p.json(0).getBoolean("on"))
        // Nothing else is listened to meanwhile.
        parle(p, 2)
        Thread.sleep(300)
        assertEquals(1, p.bulles().size)
        // Written again (packets came to it since): its text takes the place of the first, in the window and the day's file.
        f.texte = "Hola desde HADES-SA, saludos"
        assertEquals(null, p.transcritMessage(pcm, 8_000, debut, "HADES-SA", seulPermis = true))
        assertTrue(attend(5_000) { p.bulles().lastOrNull()?.texte == "Hola desde HADES-SA, saludos" })
        assertEquals(1, p.bulles().count { it.source == "genesis" && it.t == debut })
        val l = p.fichierJour(debut).readLines().map { JSONObject(it) }.filter { it.getString("src") == "genesis" }
        assertEquals(listOf("Hola desde HADES-SA, saludos"), l.map { it.getString("texte") })
        assertEquals(1, f.demarrages)
        // None left for SEUL_MS: stopped.
        horloge += PhoniePc.SEUL_MS + 1_000L
        assertTrue(attend(5_000) { !p.seul })
        assertEquals("coupé", p.json(0).getString("etat"))
    }

    @Test fun `priorite basse - la commande d'origine en dernier`() {
        val c = listOf("/x/python", "satme_phonie.py", "--modele", "turbo")
        val b = PhoniePc.prioriteBasse(c)
        assertEquals(c, b.takeLast(c.size))
        if (!OutilsPc.windows && OutilsPc.trouve("nice") != null) assertTrue(b.first().endsWith("nice") && b[2] == "19")
    }

    @Test fun `coupe par defaut rien ne demarre`() {
        val f = Faux("F4IOZ")
        val p = phonie(f)
        assertFalse(p.actif)
        p.demarre()
        parle(p, 1)
        Thread.sleep(200)
        assertEquals(0, f.demarrages)
        assertEquals("coupé", p.etat)
        assertEquals(0, p.enFile)
        assertTrue(p.bulles().isEmpty())
        // Turning it on without an engine installed is refused, with a French reason.
        val r = p.action("/api/phonie", mapOf("on" to "1"))
        assertFalse(r.getBoolean("ok")); assertTrue(r.getString("erreur").contains("Installer le moteur"))
        assertFalse(p.actif)
    }

    @Test fun `une phrase devient une bulle avec ses indicatifs`() {
        val f = Faux("CQ de Fox quatre Italie Oscar Zoulou, carré Juliette Novembre un huit")
        val p = phonie(f)
        p.contexte = { src -> 10_489_750_000L to "QO-100 ($src)" }
        p.connus = { setOf("F4IOZ") }
        p.actif = true
        parle(p, 2)
        assertTrue(attend(5000) { p.bulles().size == 2 })
        val b = p.bulles().first()
        assertEquals("fr", b.langue); assertEquals(10_489_750_000L, b.freqHz); assertEquals("QO-100 (carte)", b.satellite)
        val ind = b.elements.first { it.genre.name == "INDICATIF" }
        assertEquals("F4IOZ", ind.valeur); assertTrue(ind.connu)
        assertTrue(b.elements.any { it.valeur == "JN18" })
        // Kept in the day's file, and as text.
        val j = p.jours().single()
        assertEquals(2, File(dossier, "phonie/$j.jsonl").readLines().size)
        assertTrue(p.texteJour(j)!!.contains("→ F4IOZ JN18"))
        val json = p.json(0)
        assertEquals("prêt", json.getString("etat"))
        assertEquals("FR", json.getJSONArray("bulles").getJSONObject(0).getJSONArray("elements").getJSONObject(0).getString("drapeau"))
        // Asked since the first: only the second.
        assertEquals(1, p.json(b.id).getJSONArray("bulles").length())
        // Cleared: the window only.
        p.efface(); assertTrue(p.bulles().isEmpty()); assertEquals(2, File(dossier, "phonie/$j.jsonl").readLines().size)
    }

    @Test fun `rapide - la langue de la phrase precedente est proposee, revue toutes les cinq`() {
        val off = Faux("CQ de Fox quatre India Oscar Zoulou"); val po = phonie(off); po.actif = true
        parle(po, 3); assertTrue(attend(5000) { off.recus >= 3 })
        assertTrue("sans « rapide », jamais de langue proposée : ${off.langues}", off.langues.none { it.startsWith("~") })
        val f = Faux("CQ de Fox quatre India Oscar Zoulou"); val p = phonie(f)
        p.rapide = true; p.actif = true
        parle(p, 8); assertTrue(attend(8000) { f.recus >= 8 })
        assertEquals("la première phrase est détectée", "", f.langues.first())
        assertTrue("les suivantes partent de « fr » : ${f.langues}", f.langues.drop(1).any { it == "~fr" })
        assertTrue("et la langue est revérifiée : ${f.langues}", f.langues.drop(2).any { it.isEmpty() })
        p.langue = "en"
        assertEquals("une langue choisie à la main n'est jamais devinée", "", p.langueSupposee())
    }

    /** [Faux], keeping what Whisper was told before each over. */
    private class Souffle(texte: String) : MoteurPhonie {
        val faux = Faux(texte)
        @Volatile var prompt = ""; @Volatile var mots = ""
        override fun demarre() = faux.demarre()
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean) = faux.transcrit(id, pcm, langue, traduire)
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean, cible: String, prompt: String, mots: String): Message {
            this.prompt = prompt; this.mots = mots
            return faux.transcrit(id, pcm, langue, traduire)
        }
        override fun arrete() {}
    }

    @Test fun `le langage radioamateur - epellations, reports, code Q et vocabulaire`() {
        val s = Souffle("CQ de Fox-trot quatre India Oscar Zoulou, report cinq neuf, cul est elle ? Aude cent")
        val p = PhoniePc(StockageMemoire(), InstallPhoniePc(dossier), File(dossier, "phonie"), { horloge }, fabrique = { s }).also { ouverts += it }
        p.moi = { "F4IOZ" }
        p.langue = "fr"
        // Written by SatMe itself at the first over: comments only. The user adds a correction.
        assertFalse(p.fichierVocabulaire.exists())
        p.actif = true
        parle(p, 1)
        assertTrue(attend(5000) { p.bulles().size == 1 })
        assertTrue(p.fichierVocabulaire.readText().startsWith("# Vocabulaire personnel"))
        assertTrue(s.prompt, s.prompt.contains("QSO radioamateur") && s.prompt.contains("F4IOZ, Foxtrot quatre India Oscar Zulu"))
        assertTrue(s.mots, s.mots.contains("QSL") && s.mots.contains("F4IOZ"))
        val b = p.bulles().single()
        assertEquals("CQ de F4IOZ, report 59, QSL ? Aude cent", b.texte)
        assertEquals("CQ de Fox-trot quatre India Oscar Zoulou, report cinq neuf, cul est elle ? Aude cent", b.brut)
        assertEquals(listOf("F4IOZ"), b.indicatifs)
        assertTrue(b.elements.any { it.genre.name == "REPORT" && it.valeur == "59" })
        val j = p.json(0).getJSONArray("bulles").getJSONObject(0)
        assertEquals("F4IOZ", j.getJSONArray("indicatifs").getString(0))
        assertEquals(b.brut, j.getString("brut"))
        // The day's file keeps both; the day's text shows what was heard.
        val l = JSONObject(File(dossier, "phonie/${p.jours().single()}.jsonl").readLines().single())
        assertEquals(b.brut, fr.f4ioz.satcombo.phonie.BullePhonie.depuis(l).brut)
        assertTrue(p.texteJour(p.jours().single())!!.contains("(entendu) CQ de Fox-trot"))
        // The user's correction, read at the next over without a restart.
        p.fichierVocabulaire.appendText("Aude cent => QO-100\n")
        p.fichierVocabulaire.setLastModified(System.currentTimeMillis() + 5_000)
        parle(p, 1)
        assertTrue(attend(5000) { p.bulles().size == 2 })
        assertEquals("CQ de F4IOZ, report 59, QSL ? QO-100", p.bulles().last().texte)
    }

    @Test fun `le prompt redit sur un silence ne fait pas de bulle`() {
        val s = Souffle("")
        val p = PhoniePc(StockageMemoire(), InstallPhoniePc(dossier), File(dossier, "phonie"), { horloge }, fabrique = { s }).also { ouverts += it }
        p.langue = "fr"
        s.faux.texte = fr.f4ioz.satcombo.phonie.LangageOm.prompt("fr").substringAfter(". ").substringBefore(" Report")
        p.actif = true
        parle(p, 1)
        assertTrue(attend(3000) { s.faux.recus == 1 })
        Thread.sleep(100)
        assertTrue(s.faux.texte, p.bulles().isEmpty())
    }

    @Test fun `les phrases inventees ne font pas de bulle`() {
        val f = Faux("Sous-titres réalisés par la communauté d'Amara.org")
        val p = phonie(f)
        p.actif = true
        parle(p, 1)
        assertTrue(attend(3000) { f.recus == 1 })
        Thread.sleep(100)
        assertTrue(p.bulles().isEmpty())
    }

    @Test fun `le moteur en retard perd les plus anciens`() {
        val f = Faux("bonjour", delaiMs = 400)
        val p = phonie(f)
        p.actif = true
        parle(p, PhoniePc.MAX_FILE + 6)
        assertTrue(p.perdus > 0)
        assertTrue(p.retardS() > 0)
    }

    @Test fun `apres une panne il redemarre`() {
        val f = Faux("bonjour", panne = 1)
        val p = phonie(f)
        p.actif = true
        parle(p, 1)
        assertTrue(attend(2000) { p.etat == "erreur" })
        assertTrue(p.erreur.contains("nouvel essai"))
        parle(p, 1)
        assertTrue(attend(6000) { p.bulles().isNotEmpty() })
        assertEquals("prêt", p.etat)
        assertEquals(2, f.demarrages)
        p.actif = false
        assertEquals("coupé", p.etat)
    }

    @Test fun `la cle passe avant la carte en automatique`() {
        val f = Faux("bonjour")
        val p = phonie(f)
        p.actif = true
        // The card meanwhile (the dongle as its source, the same sound): not taken twice.
        parle(p, 1, sdr = true, aussiCarte = true)
        assertTrue(attend(3000) { p.bulles().isNotEmpty() })
        Thread.sleep(200)
        assertEquals(1, p.bulles().size)
        assertEquals("sdr", p.bulles().single().source)
    }

    /** An engine translating segment by segment into the language asked (the second segment: a hallucination). */
    private class Traducteur : MoteurPhonie {
        val cibles = ArrayList<String>()
        override fun demarre() = Message.Pret("turbo", "cpu", "int8", 0.1, "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean): Message = transcrit(id, pcm, langue, traduire, "")
        override fun transcrit(id: Long, pcm: FloatArray, langue: String, traduire: Boolean, cible: String): Message {
            cibles += cible
            val tr = traduire && cible.isNotEmpty()
            return Message.Reponse(id, "pl", 0.98, 0.2, listOf(
                ProtocolePhonie.Morceau(0.0, 2.0, "Dzień dobry, tu SP9ABC", -0.2, 0.01, 1.2, if (tr) "Bonjour, ici SP9ABC" else ""),
                ProtocolePhonie.Morceau(2.0, 3.0, "Dziękuję za obejrzenie", -0.2, 0.01, 1.2, if (tr) "Merci de votre attention" else "")),
                if (tr) "Bonjour, ici SP9ABC Merci de votre attention" else "", if (tr) cible else "")
        }
        override fun arrete() {}
    }

    @Test fun `la traduction en francais sous le texte`() {
        val t = Traducteur()
        val st = StockageMemoire()
        val p = PhoniePc(st, InstallPhoniePc(dossier), File(dossier, "phonie"), { horloge }, fabrique = { t }).also { ouverts += it }
        assertEquals("fr", p.cible)
        p.actif = true
        // Off: no language asked, no translation, the text as before.
        parle(p, 1)
        assertTrue(attend(3000) { p.bulles().size == 1 })
        assertEquals("", t.cibles.last())
        val b0 = p.bulles().single()
        assertEquals("Dzień dobry, tu SP9ABC", b0.texte); assertEquals("", b0.traduction); assertEquals("", b0.langueCible)
        // On: French, the hallucinated segment's translation left out with it.
        p.action("/api/phonie", mapOf("traduire" to "1"))
        parle(p, 1)
        assertTrue(attend(3000) { p.bulles().size == 2 })
        assertEquals("fr", t.cibles.last())
        val b = p.bulles().last()
        assertEquals("Dzień dobry, tu SP9ABC", b.texte); assertEquals("Bonjour, ici SP9ABC", b.traduction); assertEquals("fr", b.langueCible)
        assertTrue(p.texteJour(p.jours().single())!!.contains("(fr) Bonjour, ici SP9ABC"))
        assertEquals("fr", p.json(0).getJSONArray("bulles").getJSONObject(1).getString("langueCible"))
        // Whisper's English: no language in the header, as before.
        p.action("/api/phonie", mapOf("cible" to "whisper"))
        parle(p, 1)
        assertTrue(attend(3000) { t.cibles.size == 3 })
        assertEquals("", t.cibles.last())
        // A language not offered is refused; the DATV subtitles' choice is kept.
        p.action("/api/phonie", mapOf("cible" to "xx", "stTraduction" to "1"))
        assertEquals("whisper", p.cible); assertTrue(p.stTraduction)
        assertTrue(p.json(0).getBoolean("stTraduction"))
    }

    @Test fun `les paires de langues a installer`() {
        assertEquals(listOf("pl_en", "en_fr", "de_en"), InstallPhoniePc.pairesPour(listOf("pl", "de", "fr"), "fr"))
        assertEquals(listOf("en_fr"), InstallPhoniePc.pairesPour(listOf("en"), "fr"))
        assertEquals(listOf("pl_en"), InstallPhoniePc.pairesPour(listOf("pl", "en"), "en"))
        val i = InstallPhoniePc(dossier)
        assertTrue(i.pairesInstallees().isEmpty())
        File(i.traduction, "pl_en/model").mkdirs(); File(i.traduction, "pl_en/model/model.bin").writeText("x"); File(i.traduction, "pl_en/sentencepiece.model").writeText("x")
        File(i.traduction, "en_fr/model").mkdirs()
        assertEquals(listOf("pl_en"), i.pairesInstallees())
        assertTrue(i.commande("python3", "turbo", "auto").containsAll(listOf("--traduction", i.traduction.absolutePath)))
        // The settings card: what is there, what is missing and its size.
        val p = phonie(Faux("x"))
        val tr = p.jsonMoteur().getJSONObject("traduction")
        assertEquals("fr", tr.getString("cible"))
        assertTrue(tr.getJSONArray("manquent").toList().contains("en_fr"))
        assertFalse(tr.getJSONArray("manquent").toList().contains("pl_en"))
        p.action("/api/phonie/moteur", mapOf("tradLangues" to "pl,zz"))
        assertEquals(listOf("pl"), p.languesTraduction)
        assertEquals(65, p.jsonMoteur().getJSONObject("traduction").getInt("mo"))
        assertTrue(i.retirePaire("pl_en")); assertFalse(i.retirePaire("../x"))
        assertTrue(i.pairesInstallees().isEmpty())
    }

    // ------------------------------------------------------------------ the child process

    private fun java() = File(System.getProperty("java.home"), "bin/java").absolutePath

    private fun faux(vararg args: String) = MoteurProcessus(listOf(java(), "-cp", System.getProperty("java.class.path"), FauxMoteurPhonie::class.java.name) + args,
        delaiChargementMs = 20_000)

    @Test fun `le processus parle le protocole`() {
        val m = faux()
        val pret = m.demarre()
        assertEquals("faux", pret.modele)
        val r = m.transcrit(5, FloatArray(16_000), "pl", true) as Message.Reponse
        assertEquals(5L, r.id); assertEquals("16000 échantillons, pl", r.texte); assertEquals("traduit", r.traduction)
        val f = m.transcrit(6, FloatArray(1600), "pl", true, "fr") as Message.Reponse
        assertEquals("fr", f.langueCible); assertEquals("traduit en fr", f.morceaux.single().traduction)
        m.arrete()
    }

    @Test fun `le processus qui tombe le dit`() {
        val m = faux()
        m.demarre()
        val e = runCatching { m.transcrit(1, FloatArray(1600), "crash", false) }.exceptionOrNull()
        assertTrue(e?.message, e?.message?.contains("code 3") == true && e.message!!.contains("panne simulée"))
        val m2 = faux("--refuse")
        val e2 = runCatching { m2.demarre() }.exceptionOrNull()
        assertEquals("modèle absent", e2?.message)
    }
}

/** A stand-in for satme_phonie.py, run as a child process by the tests. */
object FauxMoteurPhonie {
    @JvmStatic fun main(args: Array<String>) {
        if ("--refuse" in args) { println("""{"erreur":"modèle absent","fatal":true}"""); System.exit(2) }
        println("""{"pret":true,"modele":"faux","calcul":"cpu","type":"int8","charge_s":0.0}""")
        System.out.flush()
        val entree = java.io.DataInputStream(System.`in`.buffered())
        while (true) {
            val (h, pcm) = ProtocolePhonie.litTrame(entree) ?: return
            if (h.optString("langue") == "crash") { System.err.println("panne simulée"); System.err.flush(); System.exit(3) }
            val r = JSONObject().put("id", h.getLong("id")).put("langue", h.optString("langue")).put("proba", 1.0).put("calcul_s", 0.0)
                .put("segments", org.json.JSONArray().put(JSONObject().put("debut", 0).put("fin", 1).put("texte", "${pcm.size} échantillons, ${h.optString("langue")}")
                    .put("avg_logprob", -0.1).put("no_speech_prob", 0.0)
                    .apply { if (h.has("cible")) put("traduction", "traduit en " + h.getString("cible")) }))
                .put("traduction", if (h.optBoolean("traduire")) "traduit" else "")
                .apply { if (h.has("cible")) put("langue_cible", h.getString("cible")) }
            println(r.toString())
            System.out.flush()
        }
    }
}

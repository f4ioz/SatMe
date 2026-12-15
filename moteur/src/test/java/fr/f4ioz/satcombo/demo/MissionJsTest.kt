/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.plateforme.StockageMemoire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The beginner's mission « Premier contact par l’ISS »: off by default, in the page, never a transmission, its
 * facts listed with their sources, and its logic (steps, progress kept, questions and corrections) under node.
 */
class MissionJsTest {

    @Test
    fun la_mission_est_un_module_desactive_par_defaut() {
        val m = ModulesStation.module(MissionJs.MODULE)!!
        assertTrue("à activer soi-même", m.surDemande)
        assertTrue(MissionJs.MODULE in ModulesStation.SUR_DEMANDE)
        // A new station, a station migrated, every profile: off.
        assertFalse(ModulesStation.actif(StockageMemoire(), MissionJs.MODULE))
        val st = StockageMemoire()
        assertTrue(MissionJs.MODULE in ModulesStation.migre(st))
        assertFalse(ModulesStation.actif(st, MissionJs.MODULE))
        ModulesStation.PROFILS.forEach { p ->
            assertFalse(p.id, MissionJs.MODULE in p.modules)
            assertTrue(p.id, MissionJs.MODULE in ModulesStation.profil(p.id)!!)
        }
        // While it is off, the page hides its launcher and its settings block.
        assertTrue(ModulesStation.masques(setOf(MissionJs.MODULE)).containsAll(listOf("#mn-lance", "#mn-reglage")))
        assertTrue(m.onglets.isEmpty())
        // Switched on by the owner, and only then.
        ModulesStation.pose(st, ModulesStation.bascule(ModulesStation.coupes(st), MissionJs.MODULE, true))
        assertTrue(ModulesStation.actif(st, MissionJs.MODULE))
    }

    @Test
    fun la_page_porte_la_mission_cachee() {
        val h = PagePc.HTML
        listOf("id=\"mn-lance\" hidden", "id=\"mn-reglage\" hidden", "id=\"mn-panneau\" hidden", "id=\"mn-voile\" hidden", "id=\"mn-spot\" hidden",
            "function mnOuvre(", "function mnRepond(", "function mnDessin(", "m.id === '" + MissionJs.MODULE + "' && m.on").forEach {
            assertEquals(it, 1, h.split(it).size - 1)
        }
        for (s in listOf(MissionJs.CSS, MissionJs.HTML, MissionJs.CODE)) {
            assertFalse("pas de gabarit Kotlin", s.contains("$"))
        }
        // Nothing of the mission shows or opens unless the module is on.
        assertTrue(MissionJs.CODE.contains("function mnOuvre() {\n  if (!mnActif()) return;"))
        assertTrue(MissionJs.CODE.contains("L.hidden = !on || MNS.ouvert; R.hidden = !on;"))
    }

    @Test
    fun la_mission_n_emet_jamais_et_n_envoie_rien() {
        val c = MissionJs.CODE
        // No request, no command of the page: only its own functions, the tabs and the sub-tabs.
        listOf("fetch(", "post(", "XMLHttpRequest", "WebSocket", "sendBeacon", "aeEmet", "kEmet", "leoAprs", "acqNote", "acqRepond", "aaPost", "api/").forEach {
            assertFalse(it, c.contains(it))
        }
        // One click only, by the mission itself: an APRS sub-tab (navigation).
        assertEquals(1, c.split(".click()").size - 1)
        assertTrue(c.contains("const b = document.querySelector('.aq-onglets button[data-p=\"' + p + '\"]');\n  if (b && !b.hidden && b.getAttribute('aria-selected') !== 'true') b.click();"))
        // It never fills a form: the fields are read, never written.
        assertFalse(Regex("\\.value\\s*=[^=]").containsMatchIn(c))
        assertFalse(c.contains(".checked = true"))
        // The gestures are asked in the demonstration only.
        assertTrue(c.contains("const l = m.ligne, geste = o.demo && l.geste ? l.geste : ''"))
        assertTrue(c.contains("function mnDemo() { return !!document.getElementById('satme-demo'); }"))
    }

    /** The French texts of the mission, as written in the script. */
    private fun textes(): List<String> = Regex("fr: '([^']*)'").findAll(MissionContenuJs.PUR).map { it.groupValues[1] }.toList()

    @Test
    fun chaque_nombre_dit_par_la_mission_est_dans_le_fichier_des_sources() {
        val f = listOf(File("../docs"), File("docs")).map { File(it, "mission-premier-contact-sources.fr.md") }.firstOrNull { it.isFile }
        assumeTrue("docs absent", f != null)
        val sources = f!!.readText().replace(' ', ' ').replace(' ', ' ')
        val t = textes()
        assertTrue(t.size > 60)
        // A number: digits (with a space or a comma inside), not stuck to a letter (RS0ISS, QG7ISS are callsigns).
        val nombres = t.flatMap { Regex("(?<![\\p{L}\\d{])\\d+(?:[ ,]\\d+)*(?![\\p{L}\\d}])").findAll(it.replace(' ', ' ').replace(' ', ' ')).map { m -> m.value } }.toSet()
        assertTrue(nombres.toString(), nombres.containsAll(listOf("400", "90", "28 000", "145,825", "3,5", "437,825", "1 200", "1 000")))
        nombres.forEach { assertTrue("« $it » sans source dans ${f.name}", sources.contains(it)) }
        // And the names that matter.
        listOf("RS0ISS", "ARISS", "AOS", "LOS", "digipeater", "UTC").forEach { assertTrue(it, sources.contains(it) && t.any { x -> x.contains(it) }) }
    }

    @Test
    fun le_texte_reste_court_et_tutoie() {
        val lignes = Regex("t: \\{ fr: '([^']*)' \\}").findAll(MissionContenuJs.PUR).map { it.groupValues[1] }.toList()
        assertTrue(lignes.size in 40..70)
        lignes.forEach { assertTrue("trop long (${it.length}) : $it", it.length <= 215) }
        assertFalse(textes().any { Regex("\\b[Vv]ous\\b|\\b[Vv]otre\\b|\\b[Vv]os\\b").containsMatchIn(it) })
    }

    @Test
    fun la_logique_sous_node() {
        val node = listOf("/usr/bin/node", "/usr/local/bin/node").firstOrNull { File(it).canExecute() }
        assumeTrue("node absent", node != null)
        val d = File(System.getProperty("java.io.tmpdir"), "satme-mission-" + System.nanoTime()).apply { mkdirs() }
        try {
            val essai = File(d, "essai.js").apply { writeText(MissionContenuJs.PUR + """
const assert = require('assert');
const demo = { demo: true, sobre: false, maintenant: 1795000000000 }, reel = { demo: false, sobre: false, maintenant: 1795000000000 };
// Six to eight short steps, each with a title, a colour and lines of the three characters.
assert(MN.etapes.length >= 6 && MN.etapes.length <= 8);
assert.deepStrictEqual(MN.etapes.map(e => e.id), ['passage', 'doppler', 'relais', 'ecouter', 'repondre', 'carnet', 'recap']);
MN.etapes.forEach((e, i) => {
  assert(mnT(e.titre, 'fr') && /^#[0-9A-F]{6}/i.test(e.couleur), e.id);
  for (const o of [demo, reel, { demo: true, sobre: true }, { demo: false, sobre: true }]) {
    const L = mnLignes(i, o);
    assert(L.length >= 1 && L.length <= 12, e.id + ' ' + L.length);
    L.forEach(l => { assert(MN_NOMS[l.q], e.id); assert(mnT(l.t, 'fr').length > 10); assert(!l.geste || o.demo, 'un geste hors démonstration'); });
    if (o.sobre) assert(L.every(l => !l.d));
  }
  // A joke never carries a gesture; a line said in one mode only has its twin or stands alone.
  e.lignes.forEach(l => { assert(!(l.d && l.geste)); assert(!l.seul || l.seul === 'demo' || l.seul === 'reel'); assert(!l.g || l.q === 'doppler', 'les mots qui glissent sont ceux de Doppler'); });
});
// The three of them speak, and all three in the first three steps.
assert.deepStrictEqual([...new Set(MN.etapes.flatMap(e => e.lignes.map(l => l.q)))].sort(), ['doppler', 'gamma', 'kepler']);
// English is ready: a text with an « en » is read in English, French otherwise.
assert.strictEqual(mnT({ fr: 'oui', en: 'yes' }, 'en'), 'yes'); assert.strictEqual(mnT({ fr: 'oui' }, 'en'), 'oui'); assert.strictEqual(mnMot('suivant', 'en'), 'Suivant');
assert.strictEqual(mnMot('etoiles', 'fr', 1, 5), '1 étoile sur 5'); assert.strictEqual(mnMot('etoiles', 'fr', 3, 5), '3 étoiles sur 5');
// The gestures: the player's own, known, each asked once, in the demonstration.
const gestes = MN.etapes.flatMap(e => e.lignes.filter(l => l.geste).map(l => l.geste));
assert.deepStrictEqual(gestes, MN.gestes);
MN.etapes.forEach(e => e.lignes.filter(l => l.geste).forEach(l => assert.strictEqual(l.seul, 'demo')));

// ---- progress: line after line, step after step, never past an unanswered question
let p = mnNeuf();
assert.deepStrictEqual(p, { v: 1, etape: 0, ligne: 0, max: 0, gestes: [], reponses: {}, badge: 0 });
assert(mnMoment(p, demo).premier); assert.strictEqual(mnRecule(p, demo), false);
assert.strictEqual(mnVa(p, 3), false, 'une étape pas encore atteinte');
let n = 0;
while (mnMoment(p, demo).sorte === 'ligne') { assert(mnAvance(p, demo)); assert(++n < 200); }
assert.strictEqual(n, MN.etapes.reduce((s, e, i) => s + mnLignes(i, demo).length, 0));
assert.strictEqual(p.etape, 6); assert.strictEqual(p.max, 6);
// Left and resumed: the same place, from what is kept.
const garde = mnEcrit(p); assert.deepStrictEqual(mnLit(garde), p); assert.deepStrictEqual(mnLit(JSON.parse(garde)), p);
// Back to a step already seen, then forward again.
assert(mnVa(p, 2)); assert.strictEqual(p.etape, 2); assert.strictEqual(p.ligne, 0); assert.strictEqual(p.max, 6);
assert(mnRecule(p, demo)); assert.strictEqual(p.etape, 1); assert.strictEqual(p.ligne, mnLignes(1, demo).length - 1);
p = mnLit(garde);
// The questions: the explanation first, then the question; no way forward without an answer.
let m = mnMoment(p, demo);
assert.strictEqual(m.sorte, 'question'); assert.strictEqual(m.numero, 1); assert.strictEqual(m.choix, null);
assert.strictEqual(mnAvance(p, demo), false);
assert.strictEqual(mnRepond(p, 'inconnue', 0), null); assert.strictEqual(mnRepond(p, 'aos', 7), null); assert.strictEqual(mnRepond(p, 'aos', 1.5), null);
let r = mnRepond(p, 'aos', 0);
assert.strictEqual(r.juste, false); assert.strictEqual(r.bon, 1); assert(mnT(r.explication, 'fr').includes('AOS')); assert(mnT(r.pourquoi, 'fr').includes('LOS'));
// The first answer is the one kept.
r = mnRepond(p, 'aos', 1); assert.strictEqual(r.juste, false); assert.strictEqual(r.choix, 0);
assert.strictEqual(mnMoment(p, demo).choix, 0);
assert(mnAvance(p, demo)); r = mnRepond(p, 'doppler', 0); assert(r.juste); assert.strictEqual(r.pourquoi, null); assert(mnT(r.explication, 'fr').includes('3,5 kHz'));
assert(mnAvance(p, demo)); assert.strictEqual(p.badge, 0);
assert(mnMoment(p, demo).dernier); assert.strictEqual(mnAvance(p, demo), false);
assert(mnRepond(p, 'retour', 2).juste);
assert(mnAvance(p, demo)); assert.strictEqual(p.badge, 1795000000000); assert(mnMoment(p, demo).fini);
assert.strictEqual(mnAvance(p, demo), false);
// The gestures count in the demonstration only; unknown or repeated ones do not.
assert(mnGesteFait(p, 'viasat')); assert.strictEqual(mnGesteFait(p, 'viasat'), false); assert.strictEqual(mnGesteFait(p, 'emettre'), false);
assert.deepStrictEqual(mnBilan(p, demo), { justes: 2, questions: 3, gestes: 2, gestesFaits: 1, etoiles: 3, etoilesMax: 5, fini: true });
assert.deepStrictEqual(mnBilan(p, reel), { justes: 2, questions: 3, gestes: 0, gestesFaits: 0, etoiles: 2, etoilesMax: 3, fini: true });
assert.deepStrictEqual(mnLit(mnEcrit(p)), p);
// Everything again.
assert.deepStrictEqual(mnBilan(mnNeuf(), demo), { justes: 0, questions: 3, gestes: 2, gestesFaits: 0, etoiles: 0, etoilesMax: 5, fini: false });

// ---- what is kept is made sound
for (const mauvais of [null, '', 'pas du json', '[]', '{"v":2,"etape":3,"ligne":0,"max":3}', '{"v":1,"etape":99,"ligne":0,"max":0}', '{"v":1,"etape":-1,"ligne":0,"max":0}', '{"v":1,"etape":1.5,"ligne":0,"max":2}'])
  assert.deepStrictEqual(mnLit(mauvais), mnNeuf(), String(mauvais));
let q = mnLit('{"v":1,"etape":4,"ligne":2,"max":1,"gestes":["viasat","inconnu"],"reponses":{"aos":1,"doppler":9,"x":0},"badge":5}');
assert.deepStrictEqual(q, { v: 1, etape: 4, ligne: 2, max: 4, gestes: ['viasat'], reponses: { aos: 1 }, badge: 0 }, 'pas de badge sans toutes les réponses');
// A line beyond the end of its step (the jokes switched off since): the last one.
q = mnLit('{"v":1,"etape":0,"ligne":500,"max":0}'); assert.strictEqual(mnMoment(q, { demo: true, sobre: true }).k, mnLignes(0, { demo: true, sobre: true }).length - 1);

// ---- the questions: two or three, each explained before, each choice corrected
assert(MN.questions.length >= 2 && MN.questions.length <= 3);
MN.questions.forEach(x => {
  assert(mnT(x.rappel, 'fr').length > 40 && mnT(x.question, 'fr').endsWith('?') && mnT(x.explication, 'fr').length > 30, x.id);
  assert.strictEqual(x.choix.length, 3); assert.strictEqual(x.pourquoi.length, 3); assert(x.bon >= 0 && x.bon < 3);
  x.choix.forEach((c, i) => assert(i === x.bon ? mnT(x.pourquoi[i], 'fr') === '' : mnT(x.pourquoi[i], 'fr').length > 20, x.id + ' choix ' + i + ' sans correction'));
  assert(MN_NOMS[x.q]);
});
assert.deepStrictEqual([...new Set(MN.questions.map(x => x.bon))].length, 3, 'la bonne réponse change de place');
// Nothing is asked that the steps did not teach: the key words of each recall were said before, in both modes.
for (const o of [demo, reel, { demo: true, sobre: true }]) {
  const dit = MN.etapes.map((e, i) => mnLignes(i, o).map(l => mnT(l.t, 'fr')).join(' ')).join(' ');
  for (const mot of ['AOS', 'LOS', 'Élévation maximale', 'plus haut', 'plus bas', '3,5 kHz', '145,825 MHz', 'ARISS', 'RS0ISS', 'voir sa trame revenir du satellite', 'UTC', 'digipeater', '437,825 MHz'])
    assert(dit.includes(mot), mot + ' jamais expliqué (' + JSON.stringify(o) + ')');
}
console.log('ok');
""") }
            val pr = ProcessBuilder(node, essai.path).redirectErrorStream(true).start()
            val sortie = pr.inputStream.bufferedReader().readText()
            assertTrue(pr.waitFor(20, TimeUnit.SECONDS))
            assertEquals(sortie, "ok", sortie.trim())
        } finally { d.deleteRecursively() }
    }

    @Test
    fun les_mascottes_sont_celles_du_site() {
        // The three drawings in their 64-unit square and their colours (mascottes.js / mascottes.css of the author's site, as MascottesBoitier).
        val c = MissionMascottesJs.CODE; val css = MissionMascottesJs.CSS
        listOf("<rect class=\"g-corps\" x=\"7\" y=\"11\" width=\"50\" height=\"44\" rx=\"17\"/>", "<rect class=\"k-corps\" x=\"13\" y=\"13\" width=\"38\" height=\"39\" rx=\"9\"/>",
            "<circle class=\"d-corps\" cx=\"32\" cy=\"34\" r=\"20\"/>", "viewBox=\"-2 -4 68 66\"", "a³/T²", ">Γ</text>").forEach { assertTrue(it, c.contains(it)) }
        listOf("--ma-gamma:#4FC3FF", "--ma-kepler:#F2B544", "--ma-doppler:#FF7A59", "--ma-visage:#0B1730", "--ma-or:#FFC94D", "--ma-rose:#FF6FAE").forEach { assertTrue(it, css.contains(it)) }
        assertFalse(c.contains("$")); assertFalse(css.contains("$"))
        // Always switchable off: without the characters, no drawing and no joke.
        assertTrue(MissionJs.CODE.contains("A.innerHTML = MNS.sobre ? '' : mnActeurs(qui, humeur, fin);"))
        assertTrue(MissionJs.HTML.contains("id=\"mn-sobre\"") && MissionJs.HTML.contains("id=\"mn-r-sobre\""))
    }
}

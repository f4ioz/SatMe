/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The page's own dialogs (MessagesJs) in place of the browser's, and above all: every confirmation that comes before a transmission
 * is still there, still refusing by default.
 */
class MessagesJsTest {

    private val page = PagePc.HTML

    /** The questions asked right before the station transmits: kept as the browser's own blocking `confirm`, negated (no answer, no transmission). */
    private val avantEmission = listOf(
        "APRS par le satellite" to "!confirm('Émettre maintenant UNE trame APRS (' +",
        "APRS OTA, message" to "!confirm('Émettre maintenant UNE trame : « ' + apercu",
        "APRS OTA, position" to "!confirm('Émettre maintenant UNE trame de position (' +",
        "APRS par la radio KISS" to "!confirm('Émettre maintenant UNE trame : ' + quoi + ', par la radio KISS (' +",
        "CW, porteuse de réglage" to "!confirm(cw2T('al_c_tune', 'Une porteuse de quelques secondes va être émise",
        "CW facile, quitter la simulation" to "!sim && !confirm(feT('c_reel', 'Quitter la simulation",
        "FT8/FT4, test du son en émission" to "!confirm('Tester en émission : SatMe va émettre de courtes salves",
        "EME, JT65" to "!confirm('Émettre en JT65 :",
        "EME, test d’écho" to "!confirm('Émettre le test d’écho",
        "VARA SAT" to "!confirm('Émettre vers QO-100 (sur l’air, pas sur charge fictive) ?",
        "Porteuse d’essai I/Q" to "!confirm((auto ? 'Calibration automatique' : 'Porteuse d’essai') + ' : le ' + nom + ' émet une porteuse",
        "SSTV, poste de pilotage" to "if (!confirm(q)) return;\n  if (!(await txPeutDemarrer())) return;\n  txt('xc-msg', 'démarrage de l’émission…');",
        "DATV" to "!confirm((EM.simulation ? 'SIMULATION — rien ne sera émis, aucun émetteur ouvert.",
        "Émission depuis un autre appareil" to "!confirm('Émettre DEPUIS UN AUTRE APPAREIL que le PC de la station.",
        "QO-100, fréquence occupée" to "BX.occupe && !confirm(BX.occupe + '.\\n\\nÉmettre quand même ?')",
        "QO-100, première émission" to "!confirm('Émettre VERS QO-100 avec le Pluto : montée '",
    )

    /** Questions that lift a guard without transmitting (leaving a simulation, moving the rotor): the page's dialog, awaited, « no » by default. */
    private val gardes = listOf(
        "CW, quitter la simulation" to "if (!sim && !(await msgDemande(cw2T('c_reel', 'Quitter la simulation",
        "EME, quitter la simulation" to "if (!sim && !(await msgDemande('Quitter la simulation : le poste émettra vraiment",
        "QO-100, quitter l’essai sur charge" to "if (!on && !(await msgDemande('Quitter l’essai sur charge : la prochaine émission part vers QO-100",
        "EME, split du poste" to "if (on && !(await msgDemande('Mettre le poste en split",
        "Balayage du Soleil, rotor" to "if (!(await msgDemande('Le rotor va bouger :",
        "Étalonnage du rotor" to "if (!(await msgDemande('Envoyer ' + c + ' au contrôleur ?",
    )

    @Test fun chaque_confirmation_avant_une_emission_existe_toujours() {
        for ((nom, js) in avantEmission) assertEquals(nom, 1, Regex(Regex.escape(js)).findAll(page).count())
        // The SSTV question itself, built just above its confirm.
        assertTrue(page.contains("'ÉMETTRE en SSTV'") && page.contains("'TEST SUR CHARGE SSTV à '") && page.contains("'ESSAI EN INTÉRIEUR SSTV avec le '"))
        // CW: the click sends (no box); the Pluto's first-emission question is skipped for CW only.
        assertFalse(page.contains("confirm(cw2T('c_libre'") || page.contains("confirm(feT('c_libre'"))
        assertTrue(page.contains("bxAppuie(true, false, true)") && page.contains("!bxConfirme && !cw"))
    }

    @Test fun les_gardes_levees_passent_par_le_dialogue_de_la_page_attendu() {
        for ((nom, js) in gardes) assertEquals(nom, 1, Regex(Regex.escape(js)).findAll(page).count())
        // A box left ticked when the answer is no.
        assertTrue(page.contains("{ g('cw2-sim').checked = true; return; }") && page.contains("{ g('eme-tx-sim').checked = true; return; }") && page.contains("{ g('btx-charge').checked = true; return; }"))
    }

    @Test fun il_reste_moins_de_vingt_dialogues_du_navigateur_et_seulement_avant_une_emission() {
        val natifs = Regex("(?<![\\w.])(confirm|alert|prompt)\\(")
        // One more, never before a transmission: the skimmer's shared script falls back on the browser's on a page without MessagesJs.
        val repli = "(typeof msgDemande === 'function' ? msgDemande(Lx.videq) : Promise.resolve(confirm(Lx.videq)))"
        val connus = (avantEmission.map { it.second } + repli).map { js -> page.indexOf(js).let { it until it + js.length } }
        val autres = natifs.findAll(page).filter { m -> connus.none { m.range.first in it } }.map { page.substring(maxOf(0, it.range.first - 60), minOf(page.length, it.range.first + 100)) }.toList()
        assertEquals("ceux d’avant émission, rien d’autre : $autres", 0, autres.size)
        assertTrue(natifs.findAll(page).count() < 20)
        for (autre in listOf(PagePlanche.html(true), PagePlanche.html(false), PageJournal.html(), PageCommande.HTML)) {
            assertEquals(0, natifs.findAll(autre).count())
            assertTrue(autre.contains("function msgDemande(") && autre.contains(".msg-dlg {"))
        }
        assertFalse("plus de « refusé » nu quand le serveur dit non", Regex("\\|\\| 'refusé'").containsMatchIn(page))
        assertTrue(page.contains("function msgRaison(") && page.contains("pas de réponse de SatMe-PC"))
    }

    @Test fun les_annonces_vont_dans_une_seule_pile_au_dessus_de_la_barre_d_etat() {
        assertTrue(page.contains("function toast(texte) { msgAnnonce(texte, 8000); }"))
        assertTrue(page.contains("function annonce(t, tx) { msgAnnonce(t, 3200, tx); }"))
        // The status bar is 24 px high at the bottom: the stack starts above it.
        assertTrue(MessagesJs.STYLE.contains("#msg-pile { position:fixed; right:14px; bottom:34px;"))
    }

    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    private fun lance(js: String): Pair<Int, String> {
        val d = File.createTempFile("satme-msg", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val f = File(d, "essai.js"); f.writeText(js)
            val p = ProcessBuilder("node", f.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            return p.waitFor() to sortie
        } finally { d.deleteRecursively() }
    }

    @Test fun une_question_fermee_ou_un_dialogue_en_panne_repond_non() {
        assumeTrue("node absent", node())
        val (code, sortie) = lance("""
var assert = require('assert');
var boites = [], mode = 'ok';
function el(tag) {
  var e = { tag: tag, children: [], ecoute: {}, classList: { contains: function () { return false; } }, returnValue: '',
    setAttribute: function () {}, appendChild: function (c) { this.children.push(c); }, remove: function () { this.retire = true; }, focus: function () {}, select: function () {},
    addEventListener: function (n, f) { this.ecoute[n] = f; },
    showModal: function () { if (mode === 'panne') throw new Error('no dialog'); boites.push(this); },
    close: function (v) { this.returnValue = v === undefined ? '' : v; if (this.ecoute.close) this.ecoute.close(); } };
  return e;
}
var document = { documentElement: { lang: 'fr' }, activeElement: null, body: el('body'), createElement: el, contains: function () { return true; }, getElementById: function () { return null; } };
""" + MessagesJs.SCRIPT + """
function boutons(d) { return d.children.filter(function (c) { return c.className === 'msg-boutons'; })[0].children; }
(async function () {
  // Escape (the dialog closed with nothing): no.
  var p = msgDemande('Supprimer ?'); boites[0].close(); assert.strictEqual(await p, false);
  // « Annuler »: no.
  p = msgDemande('Supprimer ?'); boutons(boites[1])[0].onclick(); assert.strictEqual(await p, false);
  // « OK » too early (a key held down): nothing; later: yes.
  p = msgDemande('Supprimer ?'); var ok = boutons(boites[2])[1]; assert.strictEqual(ok.textContent, 'OK'); ok.onclick();
  assert.strictEqual(boites[2].retire, undefined);
  await new Promise(function (r) { setTimeout(r, 350); }); ok.onclick(); assert.strictEqual(await p, true);
  // A repeated Enter is swallowed.
  p = msgDemande('Encore ?'); var evite = false; boites[3].ecoute.keydown({ key: 'Enter', repeat: true, preventDefault: function () { evite = true; } }); assert.ok(evite); boites[3].close(); await p;
  // A dialog that cannot be shown: no, and null for a line to type.
  mode = 'panne';
  assert.strictEqual(await msgDemande('Émettre ?'), false);
  assert.strictEqual(await msgSaisie('Nom ?', 'x'), null);
  var fait = false; await msgSiOui('Vider ?', function () { fait = true; }); assert.strictEqual(fait, false);
  mode = 'ok';
  // A line typed, a line given up.
  p = msgSaisie('Nom ?', 'ISS'); var d = boites[boites.length - 1]; d.children[1].value = 'QO-100'; await new Promise(function (r) { setTimeout(r, 350); }); boutons(d)[1].onclick(); assert.strictEqual(await p, 'QO-100');
  p = msgSaisie('Nom ?', 'ISS'); boites[boites.length - 1].close(); assert.strictEqual(await p, null);
  // The reason of a refusal.
  assert.strictEqual(msgRaison(null), 'pas de réponse de SatMe-PC');
  assert.strictEqual(msgRaison({ ok: false, erreur: 'poste occupé' }), 'poste occupé');
  assert.ok(/sans raison/.test(msgRaison({ ok: false })));
  console.log('ok');
})().catch(function (e) { console.log('ECHEC ' + (e && e.stack || e)); process.exit(1); });
""")
        assertTrue(sortie.take(1500), code == 0 && sortie.contains("ok"))
    }

    @Test fun les_scripts_du_journal_et_de_la_page_de_commande_sont_syntaxiquement_corrects() {
        assumeTrue("node absent", node())
        for ((nom, html) in listOf("journal" to PageJournal.html(), "commande" to PageCommande.HTML)) {
            val scripts = Regex("<script[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).findAll(html).map { it.groupValues[1] }.filter { it.isNotBlank() }.toList()
            assertTrue(nom, scripts.isNotEmpty())
            val d = File.createTempFile("satme-msg-syn", "").let { it.delete(); File(it.path).apply { mkdirs() } }
            try {
                scripts.forEachIndexed { i, s ->
                    val f = File(d, "s$i.js"); f.writeText(s)
                    val p = ProcessBuilder("node", "--check", f.path).redirectErrorStream(true).start()
                    val sortie = p.inputStream.bufferedReader().readText()
                    assertTrue("$nom $i : " + sortie.take(600), p.waitFor() == 0)
                }
            } finally { d.deleteRecursively() }
        }
    }
}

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

/** « Configurer le son… »: the window, its entry points, the menus block, and the read-only reading of the rig's menus. */
class AssistantSonPageTest {
    private val html = PagePc.HTML
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun la_fenetre_et_ses_cinq_etapes_sont_dans_la_page() {
        assertTrue(html.contains("id=\"ason-dlg\"") && html.contains("id=\"ason-offre\""))
        assertTrue(html.contains("Configurer le son…"))
        listOf("Le poste et sa carte", "Écoute", "Menus du poste", "Émission", "Résumé").forEach { assertTrue(it, html.contains("'$it'")) }
        assertTrue(html.contains("Tu entends le poste ?"))
        assertTrue(html.contains("onclick=\"asonOuvre(0)\"") && html.contains("id=\"sp-config\""))
    }

    @Test fun le_reglage_du_niveau_ne_part_que_d_un_clic_dans_la_fenetre_du_son() {
        val js = AssistantSonJs.CODE
        assertEquals("plus aucun POST regleNiveau dans l'assistant", 0, Regex("regleNiveau=1").findAll(js).count())
        assertEquals("un seul POST regleNiveau côté FT8, sur le bouton de la fenêtre", 1, Regex("regleNiveau=1").findAll(Ft8EmissionJs.CODE).count())
        assertEquals(0, Regex("method: 'POST'").findAll(js).count())
        assertTrue(!html.contains("asonRegle("))
        assertTrue(html.contains("id=\"sp-regle-b\" onclick=\"f8sonOuvre()\""))
        assertTrue(js.contains("id=\"ason-regle\" onclick=\"f8sonOuvre()\""))
        // The follow-up: the steps, a big STOP while it runs, the page's sign of life twice a second.
        assertTrue(js.contains("class=\"ason-stop\"") && js.contains("f8txArret()") && js.contains("vie=1"))
        assertTrue(html.contains("id=\"sp-regle-suivi\""))
    }

    @Test fun un_seul_point_d_entree_le_grand_reglage_du_son_d_emission() {
        val entree = "Réglage du son d’émission…"
        val dlgDebut = html.indexOf("<dialog class=\"f8son\" id=\"f8son-dlg\"")
        val dlgFin = html.indexOf("</dialog>", dlgDebut)
        assertTrue(dlgDebut > 0 && dlgFin > dlgDebut)
        val horsDialogue = html.substring(0, dlgDebut) + html.substring(dlgFin)
        assertTrue("plus de bouton « Régler le niveau » hors de la fenêtre", !Regex(">🎚 Régler le niveau</button>").containsMatchIn(horsDialogue))
        assertTrue(!horsDialogue.contains("f8txRegleNiveau()\"") )
        // La fenêtre garde le réglage du niveau seul.
        val dlg = html.substring(dlgDebut, dlgFin)
        assertTrue(dlg.contains("id=\"f8tx-regle-b\" onclick=\"f8txRegleNiveau()\"") && dlg.contains("Régler le niveau seulement"))
        // Entrées : Réglages › Poste, assistant (étape 4), onglet FT8/FT4.
        assertTrue(Regex("id=\"sp-regle-b\" onclick=\"f8sonOuvre\\(\\)\"[^>]*>🎚 ${Regex.escape(entree)}").containsMatchIn(html))
        assertTrue(AssistantSonJs.CODE.contains(">🎚 Réglage du son d’émission…</button>"))
        assertTrue(Regex("id=\"f8son-entree-ft8\" onclick=\"f8sonOuvre\\(\\)\"[^>]*>🎚 Réglage du son d'émission…").containsMatchIn(html))
        // Ids uniques.
        listOf("f8son-dlg", "f8son-entree-ft8", "sp-regle-b", "f8tx-regle-b", "f8tx-regle").forEach {
            assertEquals(it, 1, Regex("id=\"$it\"").findAll(html).count())
        }
    }

    @Test fun les_menus_du_poste_ont_leur_place_et_leurs_liens() {
        assertTrue(html.contains("id=\"sp-menus-poste\" data-place=\"menus-poste\""))
        assertTrue("lien sous Pourquoi rien", html.contains("asonLien(0)"))
        assertTrue("lien quand le poste ne module pas", Ft8EmissionJs.CODE.contains("ne module pas") && Ft8EmissionJs.CODE.contains("asonLien(2)"))
        assertTrue("puce Son", html.contains("asonOuvre(0)\">Configurer le son…"))
    }

    @Test fun l_onglet_son_n_a_plus_de_liste_de_cartes() {
        assertFalse(html.contains("<select id=\"s-carte\""))
        assertTrue(html.contains("id=\"s-source\"") && html.contains("Régler dans Son du poste"))
        assertTrue(html.contains("function sonCarteADemarrer()"))
    }

    @Test fun le_suivi_montre_les_etapes_le_niveau_l_alc_et_le_stop() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-ason2", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val script = File(d, "essai.js")
            script.writeText("""
var window = {}; var document = { querySelector: function () { return null; } };
function esc(s) { return String(s); } function escA(s) { return String(s); }
var PX = null, S = null, F8TX = null, TX_CLIENT = 'x';
function g() { return {}; }
""" + AssistantSonJs.CODE.replace(Regex("setInterval\\([\\s\\S]*?\\n\\}, 3000\\);"), "").replace(Regex("setInterval\\([\\s\\S]*?\\n\\}, 500\\);"), "").replace("setInterval(asonOffre, 5000);", "") + """
var assert = require('assert');
assert.strictEqual(asonSuivi({}, ''), '');
var en = asonSuivi({ actif: true, phase: 'emission', niveauDb: -18, alcLu: 30, po: 120,
  etapes: ['garde-fous vérifiés ✓', 'mode données confirmé par le poste ✓ (USB-D)', 'émission du ton de réglage (PTT)…'] }, '');
assert.ok(/mode données confirmé par le poste \(USB-D\)/.test(en), en);
assert.ok(/-18 dB/.test(en) && /ALC/.test(en) && /Po/.test(en));
assert.ok(/ason-stop/.test(en) && /■ STOP/.test(en) && /f8txArret\(\)/.test(en));
var fin = asonSuivi({ actif: false, ok: true, message: 'niveau réglé à -11 dB : l\'ALC bouge', etapes: ['modes remis comme avant ✓'] }, '');
assert.ok(!/ason-stop/.test(fin) && /ason-res ok/.test(fin) && /-11 dB/.test(fin));
var ko = asonSuivi({ actif: false, ok: false, message: 'le poste ne module pas', etapes: [] }, '');
assert.ok(/ason-res ambre/.test(ko));
assert.ok(/ason-res ambre[^>]*>⚠ démonstration/.test(asonSuivi({}, 'démonstration : rien n\'est émis')));
console.log('ok');
""")
            val p = ProcessBuilder("node", "-e", "require(" + "'" + script.path + "')").redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(sortie.take(800), p.waitFor() == 0 && sortie.contains("ok"))
        } finally { d.deleteRecursively() }
    }

    @Test fun la_lecture_des_menus_donne_vert_ou_ambre_avec_la_consigne() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-ason", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val script = File(d, "essai.js")
            script.writeText("""
var window = {}; var document = { querySelector: function () { return null; } };
function esc(s) { return String(s); } function escA(s) { return String(s); }
var PX = null, S = null, F8TX = null, TX_CLIENT = 'x';
function g() { return {}; }
""" + AssistantSonJs.CODE.replace(Regex("setInterval\\([\\s\\S]*?\\n\\}, 3000\\);"), "").replace("setInterval(asonOffre, 5000);", "") + """
var assert = require('assert');
function m(menus, av) { F8TX = { menusPoste: Object.assign({ lus: true, avertissement: av || '' }, menus) }; ASON.am = F8TX; return asonMenus(); }
var ok = m({ dataMod: 3, usbModLevel: 128 });
assert.strictEqual(ok[0].etat, 'ok'); assert.strictEqual(ok[1].etat, 'ok'); assert.ok(/50 %/.test(ok[1].texte));
var zero = m({ dataMod: 3, usbModLevel: 0 });
assert.strictEqual(zero[1].etat, 'ambre'); assert.ok(/USB MOD Level à 0 % : mets 50 % \(MENU › SET › Connectors/.test(zero[1].texte));
var mic = m({ dataMod: 0, usbModLevel: 128 }, 'DATA MOD du poste est sur MIC : il faut USB pour que');
assert.strictEqual(mic[0].etat, 'ambre'); assert.ok(/DATA MOD sur MIC : mets USB/.test(mic[0].texte));
var nonlu = m({ dataMod: null, usbModLevel: null });
assert.strictEqual(nonlu[0].etat, 'inconnu');
var af = m({ dataMod: 3, usbModLevel: 128, sortieSon: 0, sortieSonReseau: false });
assert.strictEqual(af.length, 3); assert.strictEqual(af[2].etat, 'ok'); assert.ok(/AF/.test(af[2].texte));
var IR = { absent: false, fiChoisie: false };
var fi = m({ dataMod: 3, usbModLevel: 128, sortieSon: 1, sortieSonReseau: false });
assert.strictEqual(fi[2].etat, 'ambre'); assert.ok(/le poste envoie FI : MENU › SET › Connectors › USB AF\/IF Output › Output Select : AF\./.test(fi[2].texte));
var lan = m({ dataMod: 5, usbModLevel: 0, sortieSon: 0, sortieSonReseau: true }); IR.fiChoisie = true;
lan = m({ dataMod: 5, usbModLevel: 0, sortieSon: 0, sortieSonReseau: true });
assert.strictEqual(lan[2].etat, 'ambre'); assert.ok(/le poste envoie AF : .*LAN AF\/IF Output › Output Select : IF\./.test(lan[2].texte));
var bon = m({ dataMod: 3, usbModLevel: 128, sortieSon: 1, sortieSonReseau: false }); assert.strictEqual(bon[2].etat, 'ok');
ASON.am = { menusPoste: { lus: false } }; assert.strictEqual(asonMenus()[0].etat, 'inconnu');
assert.ok(/asonOuvre\(2\)/.test(asonLien(2)));
console.log('ok');
""")
            val p = ProcessBuilder("node", "-e", "require(" + "'" + script.path + "')").redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(sortie.take(800), p.waitFor() == 0 && sortie.contains("ok"))
        } finally { d.deleteRecursively() }
    }
}

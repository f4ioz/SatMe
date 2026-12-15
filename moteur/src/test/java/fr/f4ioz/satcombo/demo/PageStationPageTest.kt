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

/** Réglages › Poste et rotor: the station's diagram, its states (computed by a tested JS function) and the layout under it. */
class PageStationPageTest {
    private val html = PagePc.HTML
    private val js = PageStationJs.CODE
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun le_schema_a_ses_huit_noeuds_et_ses_icones() {
        listOf("pc", "cat", "poste", "sonin", "sonout", "antenne", "rotor", "pol").forEach {
            assertTrue(it, js.contains("  $it: '<") || js.contains("$it: ['"))
        }
        assertTrue(js.contains("id=\"ps-chaine\"") && js.contains("id=\"ps-compteur\"") && js.contains("id=\"ps-suite\""))
        assertTrue("l'état n'est pas porté par la couleur seule", js.contains("ok: '✓'") && js.contains("ambre: '!'") && js.contains("gris: '–'") && js.contains("rouge: '✕'"))
        assertTrue(js.contains("onclick=\"psVa(") && js.contains("title=\""))
        assertTrue("styles en trait", PageStationJs.CSS.contains("stroke:currentColor") && PageStationJs.CSS.contains(".ps-ok { --c:var(--ok)"))
        assertTrue("page : CSS et code inclus", html.contains(".ps-schema {") && html.contains("function psEtats("))
        assertFalse("pas de modèle Kotlin dans le JS", js.contains("$" + "{"))
    }

    @Test fun les_ids_et_les_blocs_sont_gardes() {
        listOf("cat-modele", "cat-baud", "cat-port", "cat-co", "cat-deco", "cat-pastille", "cat-liaison", "sp-entree", "ptxr-carte-son", "sp-meme", "sp-ecoute",
            "sp-config", "sp-menus-poste", "sp-regle-b", "sp-regle-suivi", "rot-lien", "rot-port", "rot-pastille", "rot-reg", "polr-port", "polr-pastille", "ir-panneau").forEach {
            assertTrue(it, html.contains("id=\"$it\""))
        }
        listOf("ps-poste", "sp-carte", "ps-rotor", "polr-carte").forEach { assertTrue(it, html.contains("id=\"$it\"")) }
        assertEquals("un pictogramme et une pastille par bloc", 4, Regex("class=\"ps-pas\" data-b=\"").findAll(html).count())
        assertTrue(html.contains("id=\"sp-config\" onclick=\"asonOuvre(0)\"") && html.contains("Configurer le son…</button>"))
        assertTrue("replis Avancé", html.contains("Avancé : vitesse de la liaison") && html.contains("Avancé : réglages du rotor"))
        assertTrue("Autres appareils", js.contains("Autres appareils"))
        assertTrue("rangs : poste et son, puis rotor et polarisation", js.contains("r1.appendChild(poste); r1.appendChild(son)") && js.contains("r2.appendChild(rotor); r2.appendChild(polar)"))
        assertTrue("monté à la création des catégories", html.contains("if (c.id === 'materiel') psMonte(sec);"))
    }

    @Test fun le_schema_ne_commande_rien() {
        assertFalse(js.contains("fetch(") || js.contains("method: 'POST'") || js.contains("post("))
    }

    @Test fun les_couleurs_viennent_des_etats_lus() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-ps", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val script = File(d, "essai.js")
            script.writeText("""
var window = {}; var document = {}; function escA(s) { return String(s); } function g() { return null; }
""" + js.replace("setInterval(function () { if (!document.hidden) psRend(); }, 1000);", "") + """
var assert = require('assert');
var carteP = { nom: 'IC-9700 (USB Audio CODEC)', poste: true };
function base() { return {
  cat: { connecte: true, simule: false, modele: 'IC9700', liaison: 'USB', dl: 145900000, ul: 435000000, statut: 'ok' },
  rotor: { connecte: true, simule: false, az: 120, el: 10, statut: 'ok', diag: [] },
  son: { present: true, actif: true, cartes: [carteP], appareil: carteP.nom, sonRecent: true, erreur: '' },
  px: { ok: true, absent: false, carte: '', local: true }, ic9700: true, tel: false,
  menus: [ { nom: 'DATA MOD', etat: 'ok', texte: 'USB ✓' }, { nom: 'USB MOD Level', etat: 'ok', texte: '50 % ✓' }, { nom: 'USB Output Select', etat: 'ok', texte: 'AF ✓' } ],
  pol: { connexion: 'coupe' } }; }
function par(R) { var o = {}; R.noeuds.forEach(function (n) { o[n.id] = n; }); return o; }
// Tout vert
var R = psEtats(base()), n = par(R);
assert.deepStrictEqual(R.noeuds.map(function (x) { return x.id; }), ['pc', 'cat', 'poste', 'sonin', 'sonout', 'antenne', 'rotor', 'pol']);
['pc', 'cat', 'poste', 'sonin', 'sonout', 'rotor'].forEach(function (i) { assert.strictEqual(n[i].etat, 'ok', i); });
assert.strictEqual(R.pret, 6); assert.strictEqual(R.total, 6); assert.strictEqual(R.suivant, '');
assert.strictEqual(n.pol.etat, 'gris'); assert.ok(n.pol.fac);
// USB MOD Level à 0 % : la sortie passe à l'ambre, avec la consigne
var m = base(); m.menus[1] = { nom: 'USB MOD Level', etat: 'ambre', texte: 'USB MOD Level à 0 % : mets 50 % (MENU › SET › Connectors › MOD Input › USB MOD Level).' };
R = psEtats(m); n = par(R);
assert.strictEqual(n.sonout.etat, 'ambre'); assert.strictEqual(n.sonin.etat, 'ok'); assert.strictEqual(R.pret, 5);
assert.ok(/^mets|USB MOD Level à 0 %/.test(R.suivant), R.suivant);
// Output Select : c'est l'entrée qui passe à l'ambre
m = base(); m.menus[2] = { nom: 'USB Output Select', etat: 'ambre', texte: 'le poste envoie FI : ...' };
n = par(psEtats(m)); assert.strictEqual(n.sonin.etat, 'ambre'); assert.strictEqual(n.sonout.etat, 'ok');
// Poste déconnecté : CAT et poste gris, le prochain geste est de connecter
m = base(); m.cat.connecte = false; m.cat.statut = 'déconnecté';
R = psEtats(m); n = par(R);
assert.strictEqual(n.cat.etat, 'gris'); assert.strictEqual(n.poste.etat, 'gris'); assert.ok(/connecter le poste/.test(R.suivant));
// Erreur : rouge
m = base(); m.cat.connecte = false; m.cat.statut = 'Erreur : port introuvable';
assert.strictEqual(par(psEtats(m)).cat.etat, 'rouge');
m = base(); m.rotor.connecte = false; m.rotor.statut = 'échec de connexion';
n = par(psEtats(m)); assert.strictEqual(n.rotor.etat, 'rouge');
// Le journal de connexion du rotor n'est pas une alerte (vu le 07/12 : rotor marqué « à vérifier »)
m = base(); m.rotor.diag = ['→ /dev/ttyACM0 — Arduino Mega 2560', '   le contrôleur répond : 214° / 1°'];
assert.strictEqual(par(psEtats(m)).rotor.etat, 'ok');
// Pas de carte son : gris et le geste dit la carte
m = base(); m.son = { present: true, actif: false, cartes: [carteP], appareil: '', sonRecent: false };
R = psEtats(m); assert.strictEqual(par(R).sonin.etat, 'gris'); assert.ok(/carte son du poste/.test(R.suivant));
// Carte ouverte mais silence : ambre
m = base(); m.son.sonRecent = false; assert.strictEqual(par(psEtats(m)).sonin.etat, 'ambre');
// Sans poste d'émission : la sortie est facultative, ne compte pas
m = base(); m.px = { ok: false, absent: true }; R = psEtats(m);
assert.strictEqual(par(R).sonout.etat, 'gris'); assert.ok(par(R).sonout.fac); assert.strictEqual(R.total, 5); assert.strictEqual(R.pret, 5);
// Menus pas lus : ambre
m = base(); m.menus = [{ nom: 'Menus du poste', etat: 'inconnu', texte: 'pas encore lus' }];
assert.strictEqual(par(psEtats(m)).sonout.etat, 'ambre');
// Rotor simulé : vert ; polarisation connectée : vert et l'antenne aussi
m = base(); m.rotor.simule = true; m.pol = { connexion: 'connecte', virtuel: false };
n = par(psEtats(m)); assert.strictEqual(n.rotor.etat, 'ok'); assert.strictEqual(n.pol.etat, 'ok'); assert.strictEqual(n.antenne.etat, 'ok');
// Téléphone : pas de sortie son
m = base(); m.tel = true; assert.strictEqual(par(psEtats(m)).sonout.etat, 'gris');
// Le plus faible gagne ; un nœud facultatif gris ne compte pas
assert.strictEqual(psPire([{ etat: 'ok' }, { etat: 'ambre' }]), 'ambre');
assert.strictEqual(psPire([{ etat: 'ambre' }, { etat: 'rouge' }]), 'rouge');
assert.strictEqual(psPire([{ etat: 'ok' }, { etat: 'gris', fac: true }]), 'ok');
assert.strictEqual(psPire([{ etat: 'ok' }, { etat: 'gris' }]), 'gris');
console.log('ok');
""")
            val p = ProcessBuilder("node", script.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(sortie.take(1200), p.waitFor() == 0 && sortie.contains("ok"))
        } finally { d.deleteRecursively() }
    }
}

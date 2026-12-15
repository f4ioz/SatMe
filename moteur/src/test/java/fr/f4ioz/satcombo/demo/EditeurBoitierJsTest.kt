/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The editor's script run by Node (when it is there) on a stub page: it must open on success, and say why in words
 * when it cannot (a page opened by an address that is not this PC's, a session lost, the network down) — never a mute click.
 */
class EditeurBoitierJsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun nodeOk() = runCatching { ProcessBuilder("node", "-v").redirectErrorStream(true).start().waitFor() == 0 }.getOrDefault(false)

    private val cible = """
const els = {};
const stub = () => ({ innerHTML: '', textContent: '', style: {}, dataset: {}, classList: { add() {}, remove() {}, toggle() {} }, value: '', checked: false,
  querySelector() { return stub(); }, querySelectorAll() { return []; }, scrollIntoView() {}, closest() { return null; } });
const document = { documentElement: { lang: LANG }, activeElement: null,
  getElementById(id) { return els[id] || (els[id] = stub()); }, querySelector() { return stub(); }, querySelectorAll() { return []; } };
const location = { port: '8090' };
const CAT = { ok: true, contextes: ['satme'], icones: ['satellite'], jetons: ['sat'], textes: {}, limites: { pages: 4, pas: 8, delai: 5000, total: 15000, libelle: 24 },
  actions: { satme: [{ id: 'rien', nom: 'rien', aide: '', macro: true }, { id: 'macro', nom: 'macro', aide: '', macro: false }, { id: 'sat_suiv', nom: 'suivant', aide: 'a', macro: true }] } };
const touche = () => ({ court: { id: 'rien' }, long: { id: 'rien' }, libelle: '', icone: '', fond: '', texte: '', taille: '' });
const PROFIL = { version: 1, contexte: 'satme', nom: '', pages: [{ nom: '', touches: Array.from({ length: 9 }, touche) }], molettes: [{ id: 'rien' }, { id: 'rien' }, { id: 'rien' }] };
const rep = (status, corps) => ({ ok: status < 400, status, json: async () => { if (corps === undefined) throw new Error('pas du JSON'); return corps; } });
async function essai(nom, fetchImpl) {
  const fetch = fetchImpl;
  for (const k of Object.keys(els)) delete els[k];
  const api = new Function('document', 'fetch', 'location', CODE + '\nreturn { bneInit, BNE };')(document, fetch, location);
  await api.bneInit();
  return { nom, err: els['bne-err'] ? els['bne-err'].textContent : '', bne: els['bne'] ? els['bne'].innerHTML : '', init: api.BNE.init };
}
(async () => {
  const sortie = [];
  sortie.push(await essai('succes', async u => u.includes('catalogue') ? rep(200, CAT) : u.includes('profil') ? rep(200, { ok: true, profil: PROFIL }) : rep(200, { ok: true, icones: [] })));
  sortie.push(await essai('autre_adresse', async () => rep(403, { ok: false, local: false, erreur: "réservé à l'opérateur sur place" })));
  sortie.push(await essai('session', async () => rep(401, { erreur: 'connexion requise' })));
  sortie.push(await essai('reseau', async () => { throw new TypeError('Failed to fetch'); }));
  sortie.push(await essai('pas_json', async () => rep(502, undefined)));
  console.log(JSON.stringify(sortie));
})().catch(e => { console.log('ECHEC ' + e.stack); process.exit(1); });
"""

    private fun lance(langue: String): List<JSONObject> {
        assumeTrue("Node absent", nodeOk())
        val f = tmp.newFile("editeur.js")
        // The editor's code is a Kotlin string: handed to the script as a JS string by JSON.
        val code = JSONObject.quote(EditeurBoitierJs.CODE)
        f.writeText("const CODE = $code;\nconst LANG = '$langue';\n$cible")
        val p = ProcessBuilder("node", f.absolutePath).redirectErrorStream(true).start()
        val sortie = p.inputStream.bufferedReader().readText()
        assertEquals(sortie, 0, p.waitFor())
        val a = org.json.JSONArray(sortie.trim().lines().last())
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    @Test fun leCodeDeLEditeurSeCharge() {
        assumeTrue("Node absent", nodeOk())
        val f = tmp.newFile("code.js"); f.writeText(EditeurBoitierJs.CODE)
        val p = ProcessBuilder("node", "--check", f.absolutePath).redirectErrorStream(true).start()
        assertEquals(p.inputStream.bufferedReader().readText(), 0, p.waitFor())
    }

    @Test fun ilS_ouvreEtDitPourquoiQuandIlNeLePeutPas() {
        val r = lance("fr").associateBy { it.getString("nom") }
        // Success: the box is drawn, nothing to complain about.
        assertTrue(r["succes"]!!.getString("bne").contains("bne-boitier")); assertEquals("", r["succes"]!!.getString("err")); assertTrue(r["succes"]!!.getBoolean("init"))
        // Refused for a source that is not this PC's: the way out in words, and the editor may be tried again.
        assertTrue(r["autre_adresse"]!!.getString("err").contains("http://localhost:8090/")); assertFalse(r["autre_adresse"]!!.getBoolean("init"))
        assertTrue(r["session"]!!.getString("err").contains("connexion requise"))
        assertTrue(r["reseau"]!!.getString("err").contains("Éditeur indisponible"))
        assertTrue(r["pas_json"]!!.getString("err").contains("502"))
        // Every failure leaves something readable; none leaves a blank.
        assertTrue(r.values.filter { it.getString("nom") != "succes" }.all { it.getString("err").isNotBlank() })
    }

    @Test fun lesMessagesSontAussiEnAnglais() {
        val r = lance("en").associateBy { it.getString("nom") }
        assertTrue(r["autre_adresse"]!!.getString("err").startsWith("Box programming refused"))
        assertTrue(r["reseau"]!!.getString("err").startsWith("Editor unavailable"))
    }

    @Test fun laPlaceDesErreursExisteDansLaPage() {
        assertTrue(EditeurBoitierJs.HTML.contains("id=\"bne\"") && EditeurBoitierJs.HTML.contains("id=\"bne-err\""))
        assertTrue(PagePc.HTML.contains("onclick=\"bneInit()\"") && PagePc.HTML.contains("id=\"bne-err\""))
        assertTrue("le bouton est au-dessus de l'éditeur", PagePc.HTML.indexOf("id=\"bn3-prog\"") in 1 until PagePc.HTML.indexOf("id=\"bne\""))
        assertEquals("une seule définition de bneInit", 1, Regex("async function bneInit").findAll(PagePc.HTML).count())
    }
}

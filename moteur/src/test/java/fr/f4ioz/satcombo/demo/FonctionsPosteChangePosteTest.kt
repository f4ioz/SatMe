package fr.f4ioz.satcombo.demo

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Réglages › Poste, the rig's functions: another rig connected (TS-2000 → IC-9700) while the panel is open is read afresh,
 * its name and functions shown — seen 07/12: the panel still said « Kenwood TS-2000 » with the IC-9700 connected.
 */
class FonctionsPosteChangePosteTest {
    private fun node(): Boolean = try { ProcessBuilder("node", "--version").start().also { it.waitFor() }.exitValue() == 0 } catch (e: Exception) { false }

    @Test fun un_autre_poste_connecte_recharge_le_panneau() {
        assumeTrue("node absent", node())
        val d = File.createTempFile("satme-fp", "").let { it.delete(); File(it.path).apply { mkdirs() } }
        try {
            val script = File(d, "essai.js")
            script.writeText("""
function El() { return { textContent: '', innerHTML: '', hidden: false, className: '', dataset: {}, style: { setProperty: function () {} },
  setAttribute: function () {}, addEventListener: function () {}, querySelector: function () { return El(); }, querySelectorAll: function () { return []; } }; }
var els = {}; function g(id) { return els[id] || (els[id] = El()); }
var document = { hidden: false };
function T(poste, libelle) { return { ok: true, poste: poste, libelle: libelle, simule: false, connecte: true, groupes: [{ id: 'recepteur', fr: 'Récepteur' }],
  fonctions: [{ id: 'af', groupe: 'recepteur', fr: 'Volume', type: 'curseur', ecriture: true, min: 0, max: 255, unite: '/255', valeur: 10 }], plafonds: {}, nonPilotes: [] }; }
var reponses = [], urls = [];
function fetch(u) { urls.push(u); var r = reponses.shift(); return Promise.resolve({ json: function () { return Promise.resolve(r); } }); }
""" + FonctionsPosteJs.CODE + """
var assert = require('assert');
// The first read picks the group, then reads it in full: two answers.
reponses.push(T('TS2000', 'Kenwood TS-2000'), T('TS2000', 'Kenwood TS-2000'));
fpCharge(true).then(function () {
  assert.strictEqual(g('fp-nom').textContent, 'Kenwood TS-2000');
  reponses.push(T('IC9700', 'Icom IC-9700'), T('IC9700', 'Icom IC-9700'));
  return fpCharge(false);
}).then(function () {
  assert.ok(/compact=1/.test(urls[2]), urls[2]);
  assert.ok(!/compact=1/.test(urls[3]), 'rechargé en entier : ' + urls[3]);
  assert.strictEqual(g('fp-nom').textContent, 'Icom IC-9700');
  assert.strictEqual(FP.T.poste, 'IC9700');
  console.log('ok');
}).catch(function (e) { console.log(String(e && e.stack || e)); process.exit(1); });
""")
            val p = ProcessBuilder("node", script.path).redirectErrorStream(true).start()
            val sortie = p.inputStream.bufferedReader().readText()
            assertTrue(sortie.take(1500), p.waitFor() == 0 && sortie.contains("ok"))
        } finally { d.deleteRecursively() }
    }
}

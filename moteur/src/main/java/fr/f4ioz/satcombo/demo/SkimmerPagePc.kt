/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

/**
 * The CW skimmer's panel in the CW decoder's card (SatMe-PC): every note of the sound at once — the traces with their
 * audio frequency, speed, signal-to-noise ratio, text and the callsigns believed — read from `GET api/skimmer` (the
 * shape of TellusMe's) about every 1.5 s while the panel is open, nothing otherwise. The « Skimmer IA » choice (off /
 * auto / GPU / CPU) says in words what runs. A trace the guard calls noise is hidden unless asked; a trace outside the
 * filter assumed for the mode is greyed. Reception only. Plain constants: no Kotlin template, no JS template literal.
 * French and English (the browser's language).
 */
object SkimmerPagePc {

    val CSS = """
  #sk-det { margin-top:8px; border-top:1px solid #22303C; padding-top:6px; }
  #sk-det summary { cursor:pointer; }
  #sk-liste { margin-top:6px; max-height:210px; overflow-y:auto; border-radius:8px; background:#0E1720; padding:4px 6px; font-family:ui-monospace,Consolas,monospace; font-size:13px; }
  #sk-liste .sk-l { display:grid; grid-template-columns:14px 62px 40px 34px 1fr auto; gap:6px; align-items:baseline; padding:1px 0; border-bottom:1px solid #16212B; }
  #sk-liste .sk-l.hors { opacity:.4; } #sk-liste .sk-l.bruit { opacity:.55; }
  #sk-liste .sk-t { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; letter-spacing:.5px; }
  #sk-liste .sk-c { font-weight:800; color:var(--cyan); }
  .sk-p { display:inline-block; width:10px; height:10px; border-radius:5px; background:#5C6B79; }
  .sk-p.sur { background:var(--vert); } .sk-p.probable { background:var(--ambre); } .sk-p.bruit { background:#2A3844; }
  #sk-ia-dit { margin:4px 0; }
  #sk-vues { display:inline-flex; gap:2px; margin-left:6px; } #sk-vues button { padding:1px 10px; font-size:12px; }
  #sk-vues button.actif { background:var(--cyan); color:#04140A; font-weight:700; }
  #sk-tours { display:none; max-height:210px; overflow-y:auto; margin-top:6px; border-radius:8px; background:#0E1720; padding:4px 6px; font-family:ui-monospace,Consolas,monospace; font-size:13px; }
  #sk-tours.on { display:block; } #sk-tours .sk-to { padding:1px 0; border-bottom:1px solid #16212B; } #sk-tours .sk-to b { color:var(--cyan); margin-right:6px; }
  #sk-stats { display:none; height:min(360px, 46vh); margin-top:6px; flex-direction:column; }
  #sk-stats.skc-st { display:none; } #sk-stats.on { display:flex; }
"""

    val HTML = """
      <details id="sk-det"><summary><b id="sk-titre">Skimmer CW</b> <span class="petit" id="sk-info"></span></summary>
        <div class="ligne"><label><input type="checkbox" id="sk-on" onchange="skOn(this.checked)"> <span id="sk-l-on">Toutes les notes à la fois</span></label>
          <span class="petit" id="sk-l-ia">Skimmer IA</span>
          <select id="sk-ia" style="flex:none" onchange="skRegle('ia=' + this.value)"><option value="coupe">coupé</option><option value="auto">auto</option><option value="gpu">GPU</option><option value="cpu">CPU</option></select>
          <span class="petit" id="sk-l-snr">S/B mini</span>
          <select id="sk-snr" style="flex:none" onchange="skRegle('snrMini=' + this.value)"><option value="0">aucun</option><option value="8">8 dB</option><option value="10">10 dB</option><option value="12">12 dB</option><option value="15">15 dB</option></select>
          <label class="petit"><input type="checkbox" id="sk-bruit" onchange="skRend()"> <span id="sk-l-bruit">montrer le bruit</span></label></div>
        <div class="petit" id="sk-ia-dit"></div>
        <div class="ligne"><span id="sk-vues"><button id="sk-v-traces" class="actif" onclick="skVue('traces')">Traces</button><button id="sk-v-tours" onclick="skVue('tours')">Échanges</button><button id="sk-v-stats" onclick="skVue('stats')">Statistiques</button></span>
          <span class="petit" id="sk-leg"></span></div>
        <div id="sk-liste"></div>
        <div id="sk-tours"></div>
        <div id="sk-stats"></div>
        <div class="petit" id="sk-filtre"></div>
      </details>
"""

    val JS = """
const SK_T = { fr: { titre: 'Skimmer CW', on: 'Toutes les notes à la fois', ia: 'Skimmer IA', snr: 'S/B mini', bruit: 'montrer le bruit', aucun: 'aucun',
    coupe: 'coupé', vide: 'Rien d’entendu pour l’instant.', coupeInfo: 'coupé', sur: 'sûr', probable: 'probable', douteux: 'douteux', bruitT: 'bruit', hors: 'hors du filtre',
    filtre: 'Filtre supposé du mode : ', traces: ' trace(s)', pc: 'processeur', carte: 'carte graphique', ph: 'Source : le son de la carte son. Réception seulement.' },
  en: { titre: 'CW skimmer', on: 'Every note at once', ia: 'AI skimmer', snr: 'Min S/N', bruit: 'show noise', aucun: 'none',
    coupe: 'off', vide: 'Nothing heard yet.', coupeInfo: 'off', sur: 'sure', probable: 'likely', douteux: 'doubtful', bruitT: 'noise', hors: 'outside the filter',
    filtre: 'Filter assumed for the mode: ', traces: ' trace(s)', pc: 'processor', carte: 'graphics card', ph: 'Source: the sound card. Receive only.' } };
let SK = null, SKDET = 0, SKVUE = 'traces', SKSTATS = null;
function skVue(v) {
  SKVUE = v;
  g('sk-v-traces').classList.toggle('actif', v === 'traces'); g('sk-v-stats').classList.toggle('actif', v === 'stats'); g('sk-v-tours').classList.toggle('actif', v === 'tours');
  g('sk-tours').classList.toggle('on', v === 'tours'); if (v === 'tours') skTours();
  g('sk-liste').style.display = v === 'traces' ? '' : 'none'; g('sk-stats').classList.toggle('on', v === 'stats');
  if (v === 'stats') {
    if (!SKSTATS) SKSTATS = SkC.stats(g('sk-stats'), { get: function (u) { return fetch(u).then(function (r) { return r.json(); }); }, url: 'api/skimmer/stats', traits: 'api/carte/traits',
      langue: function () { return ((navigator.language || 'fr').slice(0, 2)) === 'en' ? 'en' : 'fr'; }, peutVider: true, vide: function () { return post('api/skimmer/stats/vide'); } });
    else SKSTATS.rafraichis();
  }
}
// The last overs of the conversations: each word tinted by its reliability, a click mends it (and, if ticked, remembers it on this computer only).
async function skTours() {
  let j; try { j = await (await fetch('api/skimmer/tours')).json(); } catch (x) { return; }
  const L = skL();
  g('sk-tours').innerHTML = (j.tours || []).slice().reverse().map(function (t) {
    return '<div class="sk-to"><b>' + esc(t.de || '?') + '</b>' + t.mots.map(function (m, i) {
      return SkC.mot(m[0], m[1], m[2] || '', !!m[3], { clic: true, data: ' data-t="' + t.id + '" data-i="' + i + '" data-m="' + esc(m[0]) + '" data-lu="' + esc(m[2] || '') + '"' });
    }).join(' ') + '</div>';
  }).join('') || '<span class="petit">' + L.vide + '</span>';
  for (const e of g('sk-tours').querySelectorAll('.skc-clic')) e.onclick = function () {
    SkC.edite(e, e.dataset.m, e.dataset.lu, function (bon, retiens) {
      post('api/skimmer/corrige?tour=' + e.dataset.t + '&i=' + e.dataset.i + '&bon=' + encodeURIComponent(bon) + '&retiens=' + (retiens ? 1 : 0)).then(skTours);
    });
  };
}
// The text of a trace, word by word: each coloured by how sure it was read (and its meaning on hover).
function skMotsHtml(txt, conf) {
  const n = Math.max(0, txt.length - 48); txt = txt.slice(n); conf = (conf || '').slice(n);
  let h = '', i = 0;
  for (const w of txt.split(/( )/)) { if (w) h += w === ' ' ? ' ' : SkC.mot(w, conf.substr(i, w.length) || '9'.repeat(w.length), '', false); i += w.length; }
  return h;
}
function skL() { return SK_T[((navigator.language || 'fr').slice(0, 2)) === 'en' ? 'en' : 'fr']; }
function skOn(on) { post('api/skimmer/on?on=' + (on ? 1 : 0)).then(skTic); }
function skRegle(q) { post('api/skimmer/reglages?' + q).then(skTic); }
async function skTic() {
  const d = g('sk-det'); if (!d || !d.open) return;
  try { SK = await (await fetch('api/skimmer')).json(); } catch (x) { return; }
  skRend();
}
function skRend() {
  const j = SK, L = skL(); if (!j) return;
  const p = j.pc || {};
  txt('sk-titre', L.titre); txt('sk-l-on', L.on); txt('sk-l-ia', L.ia); txt('sk-l-snr', L.snr); txt('sk-l-bruit', L.bruit);
  const so = g('sk-ia').options; so[0].text = L.coupe;
  if (document.activeElement !== g('sk-on')) g('sk-on').checked = !!p.actif;
  if (document.activeElement !== g('sk-ia')) g('sk-ia').value = p.ia || 'coupe';
  const r = j.reglages || {};
  if (document.activeElement !== g('sk-snr')) g('sk-snr').value = String(r.snrMiniDb || 0);
  const m = p.materiel || {}, e = m.etat || {};
  let dit = L.ph + ' ';
  if (p.ia === 'coupe') dit += m.gpuUtilisable ? (m.carte + ' : ' + L.coupe) : '';
  else dit += e.dit ? e.dit : (m.gpuUtilisable ? m.carte + ' (' + m.capacite + ')' : (m.raison || ''));
  txt('sk-ia-dit', dit);
  const tr = (j.traces || []).slice().sort(function (a, b) { return a.hz - b.hz; });
  const montre = g('sk-bruit').checked;
  const lignes = tr.filter(function (t) { return montre || !t.bruit; });
  txt('sk-info', !p.actif ? L.coupeInfo : lignes.length + L.traces + (p.ia !== 'coupe' && e.utilise ? ' · IA ' + (e.utilise === 'gpu' ? L.carte : L.pc) : ''));
  g('sk-liste').innerHTML = !lignes.length ? '<span class="petit">' + L.vide + '</span>' : lignes.map(function (t) {
    const f = t.bruit ? 'bruit' : (t.fiab || 'douteux');
    return '<div class="sk-l' + (t.hors ? ' hors' : '') + (t.bruit ? ' bruit' : '') + '" title="' + esc(L[f === 'bruit' ? 'bruitT' : f] + (t.hors ? ' · ' + L.hors : '')) + '">' +
      '<span class="sk-p ' + f + '"></span><span>' + t.hz + ' Hz</span><span>' + (t.wpm || '') + ' wpm</span><span>' + t.snr + ' dB</span>' +
      '<span class="sk-t">' + skMotsHtml(t.txt || '', t.conf || '') + '</span><span class="sk-c">' + esc(t.fiab === 'bruit' || t.bruit ? '' : (t.statut === 'VALIDE' ? t.call : '')) + '</span></div>';
  }).join('');
  g('sk-leg').innerHTML = SkC.legende();
  if (SKVUE === 'stats' && SKSTATS) SKSTATS.rafraichis();
  if (SKVUE === 'tours' && !document.getElementById('skc-edit')) skTours();
  txt('sk-filtre', j.filtre ? L.filtre + j.filtre.bas + '–' + j.filtre.haut + ' Hz' : '');
}
setInterval(function () { if (!g('v-carnet').hidden || !g('v-qo100').hidden) skTic(); }, 1500);
"""
}

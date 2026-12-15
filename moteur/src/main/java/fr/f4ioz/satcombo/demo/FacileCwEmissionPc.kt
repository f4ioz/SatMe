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
 * **CW transmitting in the Facile interface** (the « Décoder › CW » pane): arming, the memories, a typed text, the speed,
 * STOP, and the state in words (INDICATIF MANQUANT / PRÊTE / EN ÉMISSION · simulé).
 *
 * It is only a simpler face on the **same server code** as the CW tab ([fr.f4ioz.satcombo.pc.CwEmissionPc], routes
 * `api/cw/tx/...`): the same readiness (a valid callsign, nothing to arm), one gesture one message, nothing
 * automatic, the longest message, the bands of the rig, the simulation ticked by default, the CI-V way only for a real
 * IC-9700 over USB. There is no second path and no looser rule: the server decides, this only asks (with the gesture
 * marker) and shows. STOP cuts the keying and disarms the CW session.
 *
 * Plain constants: no Kotlin template, and the JS uses no template literal. Texts: keys `fe_*` ([ApparencePagePc]).
 */
object FacileCwEmissionPc {

    val CSS = """
  #facile #fd-p-cw { overflow-y:auto; }
  #facile #fd-p-cw .fd-cw { flex:0 0 auto; height:96px; }
  #facile .fe { margin-top:10px; }
  #facile .fe-tete { display:flex; flex-wrap:wrap; gap:8px; align-items:center; }
  #facile .fe-etat { padding:6px 16px; border-radius:999px; font-weight:800; font-size:15px; background:var(--s3); color:var(--texte-2); }
  #facile .fe-etat.armee { background:color-mix(in srgb, var(--warn) 22%, transparent); color:var(--warn); }
  #facile .fe-etat.emission { background:var(--tx); color:#fff; }
  #facile .fe-stop { background:var(--danger); border-color:var(--danger); color:#fff; font-weight:800; }
  #facile .fe-macros { display:grid; grid-template-columns:repeat(auto-fit, minmax(120px, 1fr)); gap:8px; margin-top:8px; }
  #facile .fe.desarme .fe-envoi { opacity:.45; pointer-events:none; }
  #facile .fe-msg { color:var(--warn); font-size:14px; min-height:1.2em; }
"""

    val HTML = """
<div class="fe desarme" id="fe">
  <div class="fe-tete">
    <b data-apt="fe_titre">Émettre en CW</b><span class="pw-aff"></span>
    <span class="fe-etat" id="fe-etat" role="status" aria-live="polite">INDICATIF MANQUANT</span>
    <span class="fc-petit" id="fe-voie"></span>
    <button type="button" class="fc-btn fe-stop" id="fe-stop" onclick="feStop()" data-apt="fe_stop">■ STOP</button>
  </div>
  <div class="fc-ligne" id="fe-arme-l"><span class="fc-petit" id="fe-arme-t"></span></div>
  <div class="fe-msg" id="fe-msg" aria-live="polite"></div>
  <div class="fe-envoi">
    <div class="fe-macros" id="fe-macros"></div>
    <div class="fc-ligne"><input class="fc-champ" id="fe-saisie" maxlength="200" style="flex:1;text-transform:uppercase" autocomplete="off" spellcheck="false" placeholder="Texte à manipuler">
      <button type="button" class="fc-btn fc-primaire" onclick="feEnvoieLibre()" data-apt="fe_envoyer">Envoyer ce texte</button></div>
    <div class="fc-ligne"><span class="fc-petit" data-apt="fe_vitesse">Vitesse</span><input type="range" id="fe-v" min="5" max="50" value="18" style="flex:1" oninput="g('fe-vv').textContent = this.value" onchange="feRegle('wpm=' + this.value)"><span class="fc-petit"><b id="fe-vv">18</b> WPM</span>
      <label class="fc-petit"><input type="checkbox" id="fe-sim" onchange="feSim(this.checked)" checked> <span data-apt="fe_simulation">simulation (aucun octet vers le poste)</span></label></div>
  </div>
</div>
"""

    val JS = """
// ------------------------------------------------------------------ CW transmitting, Facile's face (FacileCwEmissionPc): the same server routes and guards as the CW tab
let FE = { tx: null, msgId: 0 };
const feT = (k, fr) => APT(['fe', k].join('_'), fr);
function feVisible() { const p = g('fd-p-cw'); return !!p && !p.hidden && p.getClientRects().length > 0; }
async function feGeste(u) { try { return await (await fetch(u, { method: 'POST', headers: { 'X-SatMe-Geste': 'clic' } })).json(); } catch (x) { return null; } }
/** The header's pill says the CW state wherever Facile is (the page's own reading of api/cw/tx). */
function feEntete() {
  const r = g('fc-rx'), c = typeof HX !== 'undefined' ? HX.cwtx : null;
  if (!r || !c || c.absent || !c.etat) return;
  const t = c.etat === 'emission' ? feT('h_emission', 'Émission CW en cours') : c.etat === 'armee' ? feT('h_armee', 'Émission CW prête') : feT('h_desarmee', 'Émission CW : indicatif manquant');
  if (r.textContent !== t) r.textContent = t;
}
async function feTic() {
  feEntete();
  if (!feVisible()) return;
  try { const r = await fetch('api/cw/tx'); if (r.ok) FE.tx = await r.json(); } catch (x) {}
  feRend();
}
async function feRegle(q) { const j = await feGeste('api/cw/tx/reglage?' + q); if (j && j.ok) FE.tx = j; feRend(); return j; }
async function feSim(sim) {
  if (!sim && !confirm(feT('c_reel', 'Quitter la simulation : le message sera manipulé par le poste (CI-V 17, USB). Continuer ?'))) { g('fe-sim').checked = true; return; }
  const j = await feRegle('simulation=' + (sim ? 1 : 0)); if (j && j.ok === false) txt('fe-msg', j.erreur || '');
}
async function feStop() { if (typeof cw2SideStop === 'function') cw2SideStop(); await fetch('api/cw/tx/stop', { method: 'POST' }).catch(() => null); feTic(); }
async function feEnvoieMemoire(n) { feApres(await feGeste('api/cw/tx/envoie?m=' + n)); }
async function feEnvoieLibre() {
  const t = g('fe-saisie').value.trim().toUpperCase(); if (!t) return;
  // No box: the click sends. The text stays in the field until the answer, the route is shown above (fe-voie), the message lands in the status line.
  const j = await feGeste('api/cw/tx/envoie?confirme=1&texte=' + encodeURIComponent(t));
  if (j && j.ok) g('fe-saisie').value = '';
  feApres(j);
}
function feApres(j) { if (j && j.tx) FE.tx = j.tx; txt('fe-msg', j && j.ok === false ? (j.erreur || '') : ''); feRend(); }
function feRend() {
  const t = FE.tx; if (!t || t.absent || !g('fe')) return;
  const e = t.etat, p = g('fe-etat');
  p.className = 'fe-etat ' + (e === 'emission' ? 'emission' : e === 'armee' ? 'armee' : '');
  p.textContent = e === 'emission' ? feT('e_emission', 'EN ÉMISSION') + (t.voieSimulee ? ' · ' + feT('simule', 'simulé') : '') : e === 'armee' ? feT('e_armee', 'ÉMISSION PRÊTE') : feT('e_desarmee', 'INDICATIF MANQUANT');
  g('fe').classList.toggle('desarme', e === 'desarmee');
  g('fe-saisie').placeholder = feT('ph_saisie', 'Texte à manipuler');
  txt('fe-arme-t', e === 'desarmee' ? feT('arm_manque', 'Indicatif manquant (Réglages › Station)') : feT('arm_pour', 'Émission pour') + ' ' + t.indicatif);
  txt('fe-voie', t.voieSimulee ? feT('voie_sim', 'simulation : aucun octet vers un poste') : feT('voie_poste', 'poste IC-9700 (CI-V 17, USB)'));
  if (document.activeElement !== g('fe-v')) { g('fe-v').value = t.wpm; txt('fe-vv', String(t.wpm)); }
  g('fe-sim').checked = !!t.simulation;
  const mac = g('fe-macros'), cle = t.memoires.map(m => m.nom + '|' + m.texte).join('~');
  if (mac.dataset.cle !== cle) {
    mac.dataset.cle = cle;
    mac.innerHTML = t.memoires.map((m, i) => '<button type="button" class="fc-btn" data-n="' + (i + 1) + '" title="' + esc(m.texte) + '">' + esc(m.nom) + '</button>').join('');
    for (const b of mac.querySelectorAll('button')) b.onclick = () => feEnvoieMemoire(+b.dataset.n);
  }
  if (t.message && FE.msgId !== t.message.id && t.message.depuisPriseMs != null) { FE.msgId = t.message.id; if (t.sidetone && typeof cw2Side === 'function') cw2Side(t.message.plan, t.message.depuisPriseMs, t.ton); }
  if (!t.message && typeof cw2SideStop === 'function' && FE.msgId) { FE.msgId = 0; cw2SideStop(); }
  if (t.dernierRefus) txt('fe-msg', t.dernierRefus);
}
setInterval(feTic, 1200);
"""
}

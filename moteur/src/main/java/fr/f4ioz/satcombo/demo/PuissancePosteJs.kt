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
 * « Puissance max »: what the rig says its power is (read only over CAT, a watts estimate for an Icom's knob) next to its
 * frequency and mode, and the settings card (Réglages › Émission). Nothing is shown for a rig that cannot say its power;
 * over the limit, the message and a « Ramener le poste à Y W » button (a power setting, never a PTT).
 *
 * The data is `E.cat.puissance` ([fr.f4ioz.satcombo.station.GardePuissance.json]). Every `.pw-aff` element of the page gets
 * the whole line ([pwRend]); the state strip's `.bd-pw` the short one ([pwCourt]).
 *
 * Plain constants: no Kotlin template in here (no dollar sign), and the JS uses no template literals.
 */
object PuissancePosteJs {

    const val CSS = """
  /* ---------------------------------------------------------------- the rig's power (PuissancePosteJs) */
  .pw-aff, .bd-pw { display:inline-flex; align-items:center; gap:6px; font-size:var(--fs-s, 12px); white-space:normal; }
  .pw-aff:empty, .bd-pw:empty, .bd-pw[hidden] { display:none; }
  .pw-v { font-family:var(--mono, ui-monospace, monospace); font-weight:700; color:var(--texte); }
  .pw-b { position:relative; display:inline-block; width:46px; height:6px; border-radius:3px; background:var(--s3, rgba(128,128,128,.25)); overflow:hidden; vertical-align:middle; }
  .pw-b u { position:absolute; left:0; top:0; bottom:0; background:var(--tx, #d46a1a); text-decoration:none; }
  .pw-b s { position:absolute; top:-1px; bottom:-1px; width:2px; background:var(--texte, #fff); opacity:.8; }
  .pw-depasse .pw-v { color:var(--danger, #d33); }
  .pw-depasse .pw-b u { background:var(--danger, #d33); }
  .pw-msg { color:var(--warn, #c80); }
  .pw-depasse .pw-msg { color:var(--danger, #d33); font-weight:700; }
  .pw-emis { color:var(--texte-2); }
  .pw-regle { display:none; align-items:center; gap:4px; margin:4px 0; }
  html[data-avec~="pft"] .pw-regle[data-plus="pft"]:not(.absent), html[data-avec~="pcar"] .pw-regle[data-plus="pcar"]:not(.absent) { display:flex; }
  .pw-regle input { flex:1; min-width:44px; } .pw-regle b { min-width:7em; text-align:right; white-space:nowrap; } .pw-regle button { padding:2px 5px; flex:none; }
"""

    /** The power's slider and presets ([k]: the option that shows it, Réglages › Blocs affichés); a setting only, never a PTT. */
    fun reglage(k: String) = """<div class="pw-regle absent" data-plus="$k" role="group" aria-label="Puissance d'émission du poste"><span class="petit">Puissance</span><input type="range" min="1" max="100" value="10" aria-label="Puissance RF du poste (%)" title="Puissance RF de l'IC-9700 (% de son réglage), sous le plafond de Réglages › Émission. Un réglage : n'émet rien." oninput="pwGlisse(this)" onchange="pwPose(this.value)"><b class="petit"></b>""" +
        listOf(5, 10, 25, 50).joinToString("") { """<button type="button" data-pp="$it" onclick="pwPose($it)" title="Puissance à $it %">$it%</button>""" } + "</div>"

    const val CODE = """
// ---- PuissancePosteJs.CODE ----
/** 50 -> '50', 0.5 -> '0,5' (one decimal under 10 W). */
function pwW(w) {
  if (w == null || !isFinite(w)) return '';
  var n = (w >= 10 || w === Math.round(w)) ? String(Math.round(w)) : w.toFixed(1);
  return n.replace('.', ',') + ' W';
}
function pwEsc(t) { return String(t == null ? '' : t).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
/** The bar: the knob's percent, the limit as a tick when the rig's full power is known. */
function pwBarre(p) {
  if (p == null || p.pct == null) return '';
  var tic = (p.limite != null && p.maxW) ? '<s style="left:' + Math.min(100, Math.round(p.limite / p.maxW * 100)) + '%"></s>' : '';
  return '<i class="pw-b" title="' + pwEsc(p.brut || '') + '"><u style="width:' + Math.max(0, Math.min(100, p.pct)) + '%"></u>' + tic + '</i>';
}
/** What the strip shows: { texte, cls, titre } or null (nothing for a rig that cannot say its power). */
function pwCourt(p) {
  if (!p) return null;
  if (p.etat === 'depasse') return { texte: 'P ' + (p.texte || '') + ' > ' + pwW(p.limite), cls: 'pw-depasse', titre: p.message || '' };
  if (p.texte) return { texte: 'P ' + p.texte, cls: '', titre: (p.limite != null ? 'max ' + pwW(p.limite) + ' · ' : '') + (p.brut || '') };
  if (p.etat === 'inverifiable') return { texte: 'P ?', cls: 'pw-inverifiable', titre: p.message || '' };
  return null;
}
/** The whole line: the power and its bar, the message when over or unverifiable, the button to bring it back. */
function pwHtml(p, local) {
  if (!p) return '';
  var o = [];
  if (p.texte) o.push('<span class="pw-v">' + pwEsc(p.texte) + '</span>' + pwBarre(p) + (p.limite != null ? '<span class="petit">max ' + pwEsc(pwW(p.limite)) + '</span>' : ''));
  if (p.texte && p.maxW != null) o.push('<span class="petit">' + (p.bande ? 'TX ' + pwEsc(p.bande) : 'bande TX inconnue') + ' \u2014 ' + pwEsc(pwW(p.maxW)) + ' max</span>');
  if (p.emis != null) o.push('<span class="pw-emis" title="Indicateur de puissance émise du poste (échelle du poste, non calibrée)">Po ' + p.emis + '/255</span>');
  if (p.etat === 'depasse' || (p.etat === 'inverifiable' && p.message)) o.push('<span class="pw-msg">' + pwEsc(p.message) + '</span>');
  if (p.etat === 'depasse' && local !== false && p.limite != null) o.push('<button type="button" onclick="pwRamene()" title="Écrit la puissance du poste (réglage seulement, jamais un PTT)">Ramener le poste à ' + pwEsc(pwW(p.limite)) + '</button>');
  if (p.ramener) o.push('<span class="petit">' + pwEsc(p.ramener) + '</span>');
  return o.join(' ');
}
"""

    const val PAGE = """
// ---- PuissancePosteJs.PAGE ----
function pwRend() {
  var p = E && E.cat && E.cat.puissance;
  var h = E && E.cat && E.cat.connecte ? pwHtml(p, true) : '';
  document.querySelectorAll('.pw-aff').forEach(function (e) { e.innerHTML = h; e.className = 'pw-aff' + (p && p.etat === 'depasse' ? ' pw-depasse' : ''); });
  pwReglagesRend(p);
  pwRegleRend(p);
}
var pwAttend = 0, pwT = null;
/** The power strips (FT8/FT4, log): the IC-9700's only, connected and read; left alone while a finger holds them or a new value is on its way. */
function pwRegleRend(p) {
  var vu = !!(E && E.cat && E.cat.connecte && p && p.modele === 'IC9700' && p.pct != null);
  document.querySelectorAll('.pw-regle').forEach(function (d) {
    d.classList.toggle('absent', !vu);
    if (!vu) return;
    var i = d.querySelector('input');
    d.querySelectorAll('[data-pp]').forEach(function (b) { b.disabled = p.limite != null && p.maxW != null && b.dataset.pp * p.maxW / 100 > p.limite; });
    if (i.dataset.tient || Date.now() < pwAttend) return;
    i.value = p.pct; d.querySelector('b').textContent = p.pct + ' % · ' + (p.texte || '').replace('environ ', '≈ ');
  });
}
function pwGlisse(i) { i.dataset.tient = '1'; i.parentNode.querySelector('b').textContent = i.value + ' %'; }
async function pwPose(pct) {
  pwAttend = Date.now() + 3000;
  document.querySelectorAll('.pw-regle').forEach(function (d) { var i = d.querySelector('input'); delete i.dataset.tient; i.value = pct; d.querySelector('b').textContent = pct + ' % …'; });
  var j = null;
  try { j = await (await fetch('api/poste/emission/reglage?client=' + TX_CLIENT + '&pct=' + encodeURIComponent(pct), { method: 'POST' })).json(); } catch (x) {}
  if (!j || j.ok === false) { pwAttend = 0; annonce('Puissance non réglée : ' + ((j && j.erreur) || 'pas de réponse'), true); }
}
async function pwRamene() {
  var j = null;
  try { j = await (await fetch('api/poste/emission/reglage?client=' + TX_CLIENT + '&pwramene=1', { method: 'POST' })).json(); } catch (x) {}
  if (j && j.ok === false) txt('pw-msg', 'Refusé : ' + j.erreur);
}
async function pwRegle(q) {
  var j = null;
  try { j = await (await fetch('api/poste/emission/reglage?client=' + TX_CLIENT + '&' + q, { method: 'POST' })).json(); } catch (x) {}
  txt('pw-msg', j && j.ok === false ? 'Refusé : ' + j.erreur : 'Enregistré.');
}
var pwRempli = false, pwModeleVu = null;
/** Réglages › Émission › Puissance max: the fields filled once from the state (never while typed in). */
function pwReglagesRend(p) {
  var k = g('pw-carte');
  if (!k || !p) return;
  if (!pwRempli) {
    pwRempli = true;
    if (document.activeElement !== g('pw-max')) g('pw-max').value = p.max == null ? '' : String(p.max).replace('.', ',');
    g('pw-bloque').checked = !!p.bloqueInverifiable;
  }
  if (p.modele !== pwModeleVu) {
    pwModeleVu = p.modele;
    if (document.activeElement !== g('pw-maxp')) g('pw-maxp').value = p.maxPoste == null ? '' : String(p.maxPoste).replace('.', ',');
  }
  g('pw-poste-l').hidden = !p.modele;
  txt('pw-modele', p.modele || '');
  var l = [];
  if (p.limite != null) l.push('Limite en vigueur : ' + pwW(p.limite) + '.');
  if (p.modele && !p.lisible) l.push('Ce poste ne dit pas sa puissance par la CAT : elle ne peut pas être vérifiée.');
  else if (p.texte) l.push('Puissance du poste : ' + p.texte + '.');
  if (p.message) l.push(p.message);
  txt('pw-etat', l.join(' '));
  g('pw-ramene').hidden = !(p.etat === 'depasse' && p.limite != null);
  txt('pw-ramene', p.limite != null ? 'Ramener le poste à ' + pwW(p.limite) : '');
}
"""

    const val HTML = """
    <div class="carte" id="pw-carte">
      <div class="t">Puissance maximale <span class="pw-aff"></span></div>
      <div class="ligne"><span class="petit" style="min-width:150px">Puissance max (W)</span><input id="pw-max" type="text" inputmode="decimal" placeholder="aucune" style="max-width:80px" title="Vide : pas de limite. Au-dessus, SatMe n'émet pas.">
        <button onclick="pwRegle('pwmax=' + enc(v('pw-max')))">Enregistrer</button></div>
      <div class="ligne" id="pw-poste-l" hidden><span class="petit" style="min-width:150px">Pour <b id="pw-modele"></b> seulement (W)</span><input id="pw-maxp" type="text" inputmode="decimal" placeholder="aucune" style="max-width:80px">
        <button onclick="pwRegle('pwposte=' + enc(v('pw-maxp')))">Enregistrer</button></div>
      <label class="petit" style="display:block"><input type="checkbox" id="pw-bloque" onchange="pwRegle('pwbloque=' + (this.checked ? 1 : 0))"> Bloquer l'émission si la puissance n'est pas vérifiable</label>
      <div class="petit" id="pw-etat"></div>
      <button type="button" id="pw-ramene" hidden onclick="pwRamene()"></button>
      <div class="petit" id="pw-msg"></div>
      <div class="petit aide">Vide au départ : aucune limite, rien ne change. Avec une valeur, SatMe lit la puissance réglée du poste par la CAT (lecture seule) : si elle dépasse la limite, plus aucune émission ne part de SatMe (PTT, FT8/FT4, CW, trafic satellite, APRS du TH-D72) et une émission en cours est coupée. « Ramener le poste » écrit la puissance du poste (jamais un PTT). Les watts d'un Icom sont une estimation (le bouton de puissance n'est pas une mesure). Un poste qui ne dit pas sa puissance (FT-817, Brick2) n'est pas bloqué, sauf case cochée ; un poste dont la pleine puissance est déjà sous la limite ne peut pas la dépasser. Ces réglages se changent seulement sur le PC de la station.</div>
    </div>
"""
}

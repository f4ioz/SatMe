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
 * The state strip's « radio » part, the same in the three interfaces (the complete and the simple one's status bar, Facile's
 * header): the rig (model, link), the **RX** and **TX** frequencies the rig is at (Doppler applied: the rig's own dial when
 * it is connected, else the sky's), the mode, the **satellite** followed (its name and where it is: rising, setting, out of
 * pass, its elevation) or, with none followed, the next pass counted down. Read only: from the station state (`cat`, `ciel`,
 * `suivi`, `position`, `passage`, `emetteurs`, `emetteur`) and the passage list the page already has; nothing is sent.
 *
 * - [CODE], pure (tested by node in BandeauEtatJsTest): `beFreq(hz, virgule)`, `beDuree(ms)`, `beDonnees(E, maintenant, prochain)`.
 * - [PAGE]: `beHtml()` the markup, `beMaj(racine, E, o)` fills every `.bd` under [racine].
 * - [STYLE]: the look; the narrower the screen the less the strip shows, a click opens the whole in a popover (`beDetail`).
 *
 * Plain constants: no Kotlin template in here, and the JS uses no template literals.
 */
object BandeauEtatJs {

    const val CODE = """
// ---- BandeauEtatJs.CODE (pure) ----
/** 145935800 Hz -> { mhz: '145', khz: '935', hz: '80', texte: '145,935 80' } (to 10 Hz); null when there is no frequency. */
function beFreq(hz, virgule) {
  if (hz == null || !isFinite(hz) || hz <= 0) return null;
  var d = Math.round(hz / 10), m = Math.floor(d / 100000), r = d % 100000, k = Math.floor(r / 100), c = r % 100;
  var K = String(k).padStart(3, '0'), C = String(c).padStart(2, '0');
  return { mhz: String(m), khz: K, hz: C, texte: m + (virgule === false ? '.' : ',') + K + ' ' + C };
}
/** 750000 ms -> '12 min', 3900000 -> '1 h 05', 42000 -> '42 s'. */
function beDuree(ms) {
  var s = Math.max(0, Math.round(ms / 1000));
  if (s < 90) return s + ' s';
  if (s < 5400) return Math.round(s / 60) + ' min';
  return Math.floor(s / 3600) + ' h ' + String(Math.floor(s % 3600 / 60)).padStart(2, '0');
}
/**
 * What the strip shows, from the station state ([E], what the server gives for the page), the time [maintenant] (ms) and [prochain] ({ nom, aos } of the next pass in the
 * list, or null). Returns { poste: { connecte, modele, simule, statut, liaison }, rx, tx (Hz or null), source: 'poste' | 'ciel' | '',
 * mode, lineaire, inverse, sat: { nom, etat: 'monte' | 'descend' | 'hors' | 'aucun', el, aos, los } , prochain }.
 */
function beDonnees(E, maintenant, prochain) {
  E = E || {};
  var c = E.cat || {}, ciel = E.ciel || {}, o = { poste: { connecte: !!c.connecte, modele: c.modele || '', simule: !!c.simule, statut: c.statut || '', liaison: c.liaison || '' } };
  var surPoste = !!c.connecte;
  o.rx = surPoste && c.dl ? c.dl : (ciel.dl || null);
  o.tx = surPoste && c.ul ? c.ul : (ciel.ul || null);
  o.source = (surPoste && (c.dl || c.ul)) ? 'poste' : (o.rx || o.tx) ? 'ciel' : '';
  var em = (E.emetteurs || [])[E.emetteur];
  o.lineaire = !!(em && em.lineaire); o.inverse = !!(em && em.inverse);
  o.mode = (surPoste && c.mode) || (em && em.mode) || '';
  o.puissance = (surPoste && c.puissance) || null;
  var sat = { nom: E.suivi ? E.suivi.nom : '', etat: 'aucun', el: null };
  if (E.suivi) {
    var p = E.position, pa = E.passage;
    if (p && p.el != null && p.el > 0) { sat.etat = (p.vitesse != null && p.vitesse > 0) ? 'descend' : 'monte'; sat.el = p.el; }
    else sat.etat = 'hors';
    if (pa) { sat.aos = pa.aos; sat.los = pa.los; }
  }
  o.sat = sat;
  o.prochain = (!E.suivi && prochain && prochain.aos) ? { nom: prochain.nom, dans: prochain.aos - maintenant } : null;
  return o;
}
"""

    const val PAGE = """
// ---- BandeauEtatJs.PAGE ----
function beHtml() {
  return '<span class="bd-sat"><i class="bd-pt"></i><b class="bd-nom"></b><span class="bd-et"></span></span>' +
    '<span class="bd-f bd-rx" title=""><em>RX</em><b class="bd-v"></b></span>' +
    '<span class="bd-f bd-tx" title=""><em>TX</em><b class="bd-v"></b></span>' +
    '<span class="bd-mode"></span><span class="bd-pw" hidden></span>';
}
function beFixe(e, v, f, titre) {
  var b = e.querySelector('.bd-v');
  if (!f) { b.textContent = '—'; e.classList.add('vide'); return; }
  e.classList.remove('vide');
  b.innerHTML = f.mhz + '<s>,</s>' + f.khz + '<small>' + f.hz + '</small>';
  e.title = titre;
}
function beEsc(t) { return String(t == null ? '' : t).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
/** The whole of the strip in a small card (the popover a click opens): rig, satellite, RX, TX, mode. Read only. */
function beDetail(E, o) {
  o = o || {};
  var T = o.T || function (c, fr) { return fr; }, now = o.maintenant || Date.now();
  var d = beDonnees(E, now, o.prochain), f = function (hz) { var x = beFreq(hz, o.virgule !== false); return x ? x.texte + ' MHz' : '\u2014'; };
  var sat = d.sat.nom ? d.sat.nom + ' \u00B7 ' + (d.sat.etat === 'monte' ? T('bd_monte', 'monte') + ' ' + Math.round(d.sat.el) + '\u00B0' : d.sat.etat === 'descend' ? T('bd_descend', 'descend') + ' ' + Math.round(d.sat.el) + '\u00B0' :
    T('bd_hors', 'hors passage') + (d.sat.aos && d.sat.aos > now ? ' \u00B7 AOS ' + beDuree(d.sat.aos - now) : '')) : d.prochain ? T('bd_prochain', 'prochain') + ' ' + d.prochain.nom + ' \u00B7 ' + beDuree(d.prochain.dans) : T('bd_aucun', 'aucun suivi');
  var poste = d.poste.connecte ? d.poste.modele + (d.poste.simule ? ' (' + T('bd_simule', 'simulé') + ')' : '') : T('bd_non_connecte', 'poste non connecté');
  var l = [[T('bd_poste', 'Poste'), poste + (d.poste.statut ? ' \u00B7 ' + d.poste.statut : '') + (d.poste.liaison ? ' \u00B7 ' + d.poste.liaison : '')],
    [T('bd_sat', 'Satellite'), sat], ['RX', f(d.rx) + (d.mode ? ' \u00B7 ' + d.mode : '')], ['TX', f(d.tx)],
    [T('bd_origine', 'Origine'), d.source === 'poste' ? T('bd_du_poste', 'lu sur le poste') : d.source === 'ciel' ? T('bd_du_ciel', 'calculé (Doppler appliqué)') : '\u2014']];
  if (d.puissance && typeof pwCourt === 'function') { var pc = pwCourt(d.puissance); if (pc) l.push([T('bd_puissance', 'Puissance'), pc.texte.replace(/^P /, '') + (d.puissance.limite != null ? ' \u00B7 max ' + pwW(d.puissance.limite) : '')]); }
  if (d.lineaire) l.push([T('bd_type', 'Type'), d.inverse ? T('bd_inverse', 'transpondeur inverseur') : T('bd_transpondeur', 'transpondeur')]);
  return '<div class="bd-pop"><div class="l">' + l.map(function (x) { return '<span>' + beEsc(x[0]) + '</span><span>' + (x[0] === 'RX' || x[0] === 'TX' ? '<b>' + beEsc(x[1]) + '</b>' : beEsc(x[1])) + '</span>'; }).join('') + '</div></div>';
}
/**
 * Fills each strip under [racine] (a `.bd` element made with beHtml()). [o]: T(cle, fr) the words, maintenant (ms),
 * prochain ({ nom, aos } or null), virgule (true: decimal comma). Nothing is sent: the data is the station state's.
 */
function beMaj(racine, E, o) {
  o = o || {};
  var T = o.T || function (c, fr) { return fr; };
  var d = beDonnees(E, o.maintenant || Date.now(), o.prochain);
  (racine || document).querySelectorAll('.bd').forEach(function (r) {
    var q = function (s) { return r.querySelector(s); };
    var sat = q('.bd-sat'), nom = d.sat.nom || (d.prochain ? d.prochain.nom : '');
    var et = '';
    if (d.sat.etat === 'monte') et = '▲ ' + T('bd_monte', 'monte') + ' ' + Math.round(d.sat.el) + '°';
    else if (d.sat.etat === 'descend') et = '▼ ' + T('bd_descend', 'descend') + ' ' + Math.round(d.sat.el) + '°';
    else if (d.sat.etat === 'hors') et = T('bd_hors', 'hors passage') + (d.sat.aos && d.sat.aos > (o.maintenant || Date.now()) ? ' · AOS ' + beDuree(d.sat.aos - (o.maintenant || Date.now())) : '');
    else if (d.prochain) et = T('bd_prochain', 'prochain') + ' ' + beDuree(d.prochain.dans);
    else et = T('bd_aucun', 'aucun suivi');
    q('.bd-nom').textContent = nom || '';
    q('.bd-et').textContent = et;
    sat.className = 'bd-sat ' + d.sat.etat + (d.sat.etat === 'aucun' && d.prochain ? ' prochain' : '');
    sat.title = (d.sat.nom ? d.sat.nom + ' : ' : '') + et;
    var src = d.source === 'poste' ? T('bd_du_poste', 'lu sur le poste') : T('bd_du_ciel', 'calculé (Doppler appliqué)');
    var dop = d.lineaire ? ' · ' + (d.inverse ? T('bd_inverse', 'transpondeur inverseur') : T('bd_transpondeur', 'transpondeur')) : '';
    beFixe(q('.bd-rx'), 'rx', beFreq(d.rx, o.virgule !== false), 'RX ' + T('bd_descente', 'descente') + ' · ' + src + dop);
    beFixe(q('.bd-tx'), 'tx', beFreq(d.tx, o.virgule !== false), 'TX ' + T('bd_montee', 'montée') + ' · ' + src + dop);
    q('.bd-mode').textContent = d.mode || '';
    var pw = q('.bd-pw'), pc = (pw && typeof pwCourt === 'function') ? pwCourt(d.puissance) : null;
    if (pw) { pw.hidden = !pc; pw.textContent = pc ? pc.texte : ''; pw.title = pc ? pc.titre : ''; pw.className = 'bd-pw ' + (pc ? pc.cls : ''); }
    r.classList.toggle('lineaire', d.lineaire);
    r.classList.toggle('sur-poste', d.source === 'poste');
    r.hidden = !(d.sat.nom || d.prochain || d.rx || d.tx);
  });
  return d;
}
"""

    const val STYLE = """
  /* ---------------------------------------------------------------- the radio part of the state strip (BandeauEtatJs) */
  .bd { display:inline-flex; align-items:center; gap:4px 10px; min-width:0; font-size:var(--fs-s, 12px); color:var(--texte-2); white-space:nowrap; }
  .bd[hidden] { display:none; }
  .bd-sat { display:inline-flex; align-items:center; gap:6px; }
  .bd-pt { width:8px; height:8px; border-radius:50%; background:var(--texte-3); flex:none; }
  .bd-sat.monte .bd-pt, .bd-sat.descend .bd-pt { background:var(--sat); box-shadow:0 0 0 3px color-mix(in srgb, var(--sat) 25%, transparent); }
  .bd-sat.hors .bd-pt { background:var(--texte-3); }
  .bd-nom { color:var(--texte); font-weight:700; }
  .bd-et { color:var(--texte-2); }
  .bd-sat.monte .bd-et, .bd-sat.descend .bd-et { color:var(--sat); }
  .bd-f { display:inline-flex; align-items:baseline; gap:4px; font-variant-numeric:tabular-nums; }
  .bd-f em { font-style:normal; font-size:10px; font-weight:800; letter-spacing:.5px; padding:0 4px; border-radius:3px; }
  .bd-rx em { color:var(--rx); background:color-mix(in srgb, var(--rx) 14%, transparent); }
  .bd-tx em { color:var(--tx); background:color-mix(in srgb, var(--tx) 14%, transparent); }
  .bd-v { color:var(--texte); font-weight:700; font-family:var(--mono, ui-monospace, monospace); }
  .bd-v s { text-decoration:none; opacity:.55; margin:0 1px; }
  .bd-v small { font-size:.8em; opacity:.7; margin-left:3px; font-weight:600; }
  .bd-f.vide .bd-v { color:var(--texte-3); font-weight:400; }
  .bd.sur-poste .bd-f .bd-v { color:var(--texte); }
  .bd:not(.sur-poste) .bd-f .bd-v { color:var(--texte-2); }
  .bd-mode { font-size:10.5px; font-weight:800; letter-spacing:.4px; padding:0 6px; border-radius:3px; color:var(--texte-2); border:1px solid var(--ligne); }
  .bd-mode:empty { display:none; }
  .bd-pw { font-weight:700; font-family:var(--mono, ui-monospace, monospace); font-size:11.5px; color:var(--texte); }
  .bd-pw.pw-depasse { color:var(--danger, #d33); }
  .bd-pw.pw-inverifiable { color:var(--warn, #c80); }
  /* Narrower: less on the strip, all of it in the popover a click opens (beDetail). */
  @media (max-width:1699px) { .bd-sb .bd-tx, .bd-sb .bd-mode { display:none; } }
  @media (max-width:1199px) { .bd-sb .bd-rx, .bd-sb .bd-et { display:none; } }
  @media (max-width:640px) { .bd-fc .bd-tx, .bd-fc .bd-mode { display:none; } }
  @media (max-width:420px) { .bd-fc .bd-rx { display:none; } }
  .bd-tete { flex-wrap:wrap; white-space:normal; }
  .bd-pop { min-width:280px; font-size:13px; line-height:1.5; }
  .bd-pop .l { display:grid; grid-template-columns:70px 1fr; gap:2px 10px; margin:2px 0 8px; }
  .bd-pop .l > span:nth-child(odd) { color:var(--texte-3); }
  .bd-pop b { font-family:var(--mono, ui-monospace, monospace); }
"""
}

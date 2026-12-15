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
 * SatMe-PC's page, the tabs that left half of the screen unused (Frise, Avions, Navires, METEOR): what the
 * operator gets there instead of a blank.
 *
 * - **Frise** — the span chosen with four buttons (6, 12, 24, 48 h, kept on this browser), rows as tall as the
 *   window allows, a line that sums the timeline up (how many passes, the next one, the highest one: a click
 *   follows the satellite), and what is under the pointer said in words (AOS, LOS, top elevation).
 * - **Avions, Navires** — the nearest and the farthest heard (the range of the receiver), and an empty state
 *   that offers to start the reception instead of an empty table.
 * - **METEOR** — while no picture exists: when the next pass is, and the two ways to get one.
 *
 * Reception and display only: nothing in here transmits. The empty states are static blocks shown or hidden
 * (never rebuilt by the one-second refresh, so a click on their buttons is never lost).
 *
 * Kept apart from [PagePc] and inserted in it. Plain constants: no Kotlin template in here, and the JS uses no
 * template literals.
 */
object OngletsCreuxPagePc {

    const val STYLE = """
  /* ---------------------------------------------------------------- the half-empty tabs (OngletsCreuxPagePc) */
  .cx-seg { display:inline-flex; gap:4px; flex:none; }
  .cx-seg button { min-height:30px; padding:3px 12px; border-radius:var(--r2); }
  .cx-seg button[aria-pressed=true] { background:color-mix(in srgb, var(--rx) 22%, transparent); border-color:var(--rx); color:var(--texte); }
  .cx-resume { display:flex; flex-wrap:wrap; gap:6px 10px; align-items:center; min-height:20px; margin-top:6px; font-size:var(--fs-s); color:var(--texte-2); }
  .cx-resume b { color:var(--texte); }
  .cx-resume:empty { display:none; }
  .cx-puce { padding:2px 10px; border-radius:20px; font-size:var(--fs-s); font-weight:400; background:var(--s3); border:1px solid var(--ligne); color:var(--texte-2); }
  .cx-puce:hover { border-color:var(--rx); }
  .cx-vide { flex:1; min-height:0; height:100%; box-sizing:border-box; display:flex; flex-direction:column; align-items:center; justify-content:center; gap:8px; padding:24px; text-align:center; color:var(--texte-2); }
  .cx-vide[hidden] { display:none; }
  .cx-vide > b { font-size:var(--fs-l); color:var(--texte); }
  .cx-vide > span { max-width:520px; line-height:1.45; }
  .cx-vide .ligne { justify-content:center; margin-top:4px; }
  .cx-frise { padding:12px 16px; }
  .cx-frise > .carte { margin:0; }
  .cx-frise-zone { position:relative; margin-top:8px; }
  .cx-bulle { position:absolute; z-index:2; pointer-events:none; padding:3px 9px; border-radius:var(--r2); background:var(--s3); border:1px solid var(--ligne-forte); font-size:var(--fs-s); white-space:nowrap; box-shadow:0 2px 10px rgba(0,0,0,.4); }
  .cx-bulle[hidden] { display:none; }
  /* METEOR: the waiting box says what to do; the quiet « waiting for a picture » stays for a reception under way. */
  .m-image:has(> .cx-vide:not([hidden]))::before { content:none; }
  .m-image > .cx-vide { position:relative; z-index:1; }
  @media (min-width:1101px) and (min-height:600px) {
    /* The timeline takes the height of the window: its rows grow with it, a long list of satellites scrolls in its frame. */
    .cx-frise { height:100%; box-sizing:border-box; display:flex; flex-direction:column; }
    .cx-frise > .carte { flex:1; min-height:0; display:flex; flex-direction:column; }
    .cx-frise-zone { flex:1; min-height:0; overflow-y:auto; }
  }
"""

    const val SCRIPT = """
// ---- OngletsCreuxPagePc.SCRIPT ----
/** A text of apparence-pc.json in the station's language (else the French one given), its {0}, {1}… filled in. */
function cxT(k, fr) { let t = APT(k, fr); for (let i = 2; i < arguments.length; i++) t = t.split('{' + (i - 2) + '}').join(arguments[i]); return t; }
/** Timeline: the span chosen (hours), kept on this browser. The hidden select stays the one place the value lives. */
function cxDuree(h) {
  g('f-h').value = String(h);
  try { localStorage.setItem('frise-h', g('f-h').value); } catch (x) {}
  cxDureeMaj(); chargeFrise();
}
function cxDureeMaj() {
  const h = g('f-h').value;
  document.querySelectorAll('#f-durees button').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.h === h)); });
}
/** The height of a row: 44 px at least, more when the window has room (never beyond 84 px, a hill stays a hill). */
function cxFriseLigne(n, haut) {
  const z = g('f-zone');
  cxFriseResume();   // first: its line takes its height before the room left is measured
  if (!z || !n || !window.matchMedia('(min-width:1101px) and (min-height:600px)').matches) return 44;
  return Math.max(44, Math.min(84, Math.floor((z.clientHeight - haut - 6) / n)));
}
/** The passes of the rows given: minutes k0 (rise) to k1 (set, excluded), the top and its minute; fixe: up the whole span (geostationary). */
function cxPassages(lignes) {
  const out = [];
  lignes.forEach(function (l) {
    const el = l.el; let k = 0;
    while (k < el.length) {
      if (el[k] <= 0) { k++; continue; }
      let j = k, top = 0, kTop = k;
      while (j < el.length && el[j] > 0) { if (el[j] > top) { top = el[j]; kTop = j; } j++; }
      out.push({ nom: l.nom, catnum: l.catnum, k0: k, k1: j, kTop: kTop, top: top, fixe: k === 0 && j >= el.length });
      k = j;
    }
  });
  return out;
}
let cxGeo = null;
/** Called by dessineFrise with the geometry it drew with: the pointer's read-out needs it, and the summary follows each drawing. */
function cxFriseDessinee(geo) { cxGeo = geo; cxFriseResume(); }
function cxFriseResume() {
  const r = g('f-resume'); if (!r || !F) return;
  const n = F.lignes.length, now = Date.now(), t = function (k) { return F.debut + k * 60000; };
  let h;
  if (!n) {
    h = '<span>' + cxT('cx_f_aucun', 'Aucun satellite sur la frise : elle montre les ★ favoris, le satellite suivi et ceux de l’agenda.') + '</span>' +
      '<button type="button" class="primaire" onclick="vue(\'station\')">' + cxT('cx_f_choisir', 'Choisir des favoris dans le Suivi') + '</button>';
  } else {
    const P = cxPassages(F.lignes).filter(function (p) { return !p.fixe; });
    const hauts = P.filter(function (p) { return p.top >= 40; }).length;
    const puce = function (p, texte) { return '<button type="button" class="cx-puce" onclick="suivre(' + p.catnum + ')" title="' + cxT('cx_suivre', 'Suivre {0}', esc(p.nom)) + '">' + texte + '</button>'; };
    h = '<span>' + (n > 1 ? cxT('cx_f_sats', '<b>{0}</b> satellites', n) : cxT('cx_f_sat', '<b>{0}</b> satellite', n)) + ' · ' +
      (P.length > 1 ? cxT('cx_f_passages', '<b>{0}</b> passages en {1} h', P.length, g('f-h').value) : cxT('cx_f_passage', '<b>{0}</b> passage en {1} h', P.length, g('f-h').value)) +
      (hauts ? cxT('cx_f_hauts', ', dont <b>{0}</b> à 40° ou plus', hauts) : '') + '</span>';
    P.filter(function (p) { return t(p.k0) <= now && t(p.k1) > now; }).slice(0, 2).forEach(function (p) {
      h += puce(p, cxT('cx_f_encours', 'En cours : <b>{0}</b>, fin à {1}', esc(p.nom), hm(t(p.k1))));
    });
    const avenir = P.filter(function (p) { return t(p.k0) > now; });
    const suivant = avenir.slice().sort(function (a, b) { return a.k0 - b.k0; })[0];
    const plusHaut = avenir.slice().sort(function (a, b) { return b.top - a.top; })[0];
    if (suivant) h += puce(suivant, cxT('cx_f_prochain', 'Prochain : <b>{0}</b> à {1}, {2}° · dans {3}', esc(suivant.nom), hm(t(suivant.k0)), Math.round(suivant.top), duree(t(suivant.k0) - now)));
    if (plusHaut && plusHaut !== suivant) h += puce(plusHaut, cxT('cx_f_plushaut', 'Le plus haut : <b>{0}</b> {1}° à {2}', esc(plusHaut.nom), Math.round(plusHaut.top), hm(t(plusHaut.kTop))));
    if (!P.length) h += '<span>' + cxT('cx_f_rien', 'Aucun passage dans cette durée : essaie une durée plus longue.') + '</span>';
  }
  if (r.dataset.vu !== h) { r.dataset.vu = h; r.innerHTML = h; }
}
/** What is under the pointer, in words: the pass (rise, set, top), or the satellite and the hour. */
function cxFriseSurvol(ev) {
  const b = g('f-bulle'), c = g('f-canvas'), G = cxGeo;
  if (!G || !F || !F.lignes.length) { b.hidden = true; return; }
  const r = c.getBoundingClientRect(), x = ev.clientX - r.left, y = ev.clientY - r.top;
  const l = F.lignes[Math.floor((y - G.haut) / G.ligneH)], large = G.w - G.gauche - 8;
  const k = (x - G.gauche) * G.minutes / large;
  if (!l || y < G.haut || k < 0 || k > G.minutes) { b.hidden = true; return; }
  const tol = 4 * G.minutes / large, t = function (m) { return F.debut + m * 60000; };
  const p = cxPassages([l]).filter(function (q) { return k >= q.k0 - tol && k <= q.k1 + tol; })[0];
  const h = '<b>' + esc(l.nom) + '</b> · ' + (!p ? hm(t(k)) : p.fixe ? cxT('cx_f_fixe', 'toujours visible, {0}°', Math.round(p.top)) :
    (p.k0 === 0 ? cxT('cx_f_en_cours', 'en cours') : hm(t(p.k0))) + ' → ' + (p.k1 >= l.el.length ? '…' : hm(t(p.k1))) + ' · ' + cxT('cx_f_top', '{0}° à {1}', Math.round(p.top), hm(t(p.kTop))));
  if (b.dataset.vu !== h) { b.dataset.vu = h; b.innerHTML = h; }
  b.hidden = false;
  const bx = c.offsetLeft + x + 14;
  b.style.left = Math.max(0, x > G.w - b.offsetWidth - 24 ? bx - b.offsetWidth - 28 : bx) + 'px';
  b.style.top = (c.offsetTop + y + 16) + 'px';
}
(function () {
  let h = null; try { h = localStorage.getItem('frise-h'); } catch (x) {}
  if (h && ['6', '12', '24', '48'].indexOf(h) >= 0) g('f-h').value = h;
  cxDureeMaj();
  g('f-canvas').addEventListener('mousemove', cxFriseSurvol);
  g('f-canvas').addEventListener('mouseleave', function () { g('f-bulle').hidden = true; });
})();

/** A table that has nothing and receives nothing gives way to the block that offers to start. */
function cxVide(cle, vide) {
  const b = g(cle + '-vide'), t = g(cle + '-liste').closest('table');
  if (b.hidden === vide) b.hidden = !vide;
  if (t.hidden !== vide) t.hidden = vide;
}
/** Avions: the nearest, the farthest (the receiver's range today) and the highest of those heard. */
function cxAvions(j) {
  const l = j.avions || [];
  cxVide('av', !l.length && !j.actif);
  const p = l.filter(function (a) { return a.km != null; }).sort(function (a, b) { return a.km - b.km; });
  const nom = function (a) { return a.indicatif || a.icao; };
  let s = '';
  if (p.length) {
    const pres = p[0], loin = p[p.length - 1];
    const haut = l.filter(function (a) { return !a.surface && a.alt != null; }).sort(function (a, b) { return b.alt - a.alt; })[0];
    s = cxT('cx_proche', 'Le plus proche : {0} à {1} km, azimut {2}°', nom(pres), Math.round(pres.km), pres.az) +
      (loin !== pres ? cxT('cx_loin', ' · le plus loin : {0} à {1} km', nom(loin), Math.round(loin.km)) : '') + (haut ? cxT('cx_haut', ' · le plus haut : {0} ft', haut.alt) : '');
  }
  txt('av-resume', s);
}
/** Navires: the nearest, the farthest, and how many are under way. */
function cxNavires(j) {
  const l = j.navires || [];
  cxVide('ai', !l.length && !j.actif);
  const p = l.filter(function (n) { return n.km != null; }).sort(function (a, b) { return a.km - b.km; });
  const nom = function (n) { return n.nom || String(n.mmsi); };
  let s = '';
  if (p.length) {
    const pres = p[0], loin = p[p.length - 1], route = l.filter(function (n) { return n.vitesse != null && n.vitesse >= 0.5; }).length;
    s = cxT('cx_proche', 'Le plus proche : {0} à {1} km, azimut {2}°', nom(pres), pres.km.toFixed(1).replace('.', ','), pres.az) +
      (loin !== pres ? cxT('cx_loin', ' · le plus loin : {0} à {1} km', nom(loin), loin.km.toFixed(1).replace('.', ',')) : '') + cxT('cx_route', ' · {0} en route', route);
  }
  txt('ai-resume', s);
}
/** METEOR with no picture yet and nothing running: when the next pass is, and what to do about it. */
function cxMeteor(m) {
  const b = g('m-vide'), vide = !m.actif && !(m.progression >= 0) && !(m.images || []).length;
  if (b.hidden === vide) b.hidden = !vide;
  if (!vide) return;
  const p = m.prochain, n = Date.now(), enVue = p && n >= p.aos && n <= p.los;
  txt('m-vide-quand', !p ? cxT('cx_m_aucun', 'Aucun passage METEOR-M connu dans les 48 h. L’enregistrement d’un passage (WAV I/Q) se décode aussi.') :
    enVue ? cxT('cx_m_envue', '{0} passe en ce moment (fin à {1}) : « Recevoir » lance la clé SDR.', p.sat, hm(p.los)) :
    m.auto ? cxT('cx_m_auto', 'La clé SDR démarrera toute seule une minute avant le passage de {0}, {1} (dans {2}, {3}° au plus haut).', p.sat, jourHeure(p.aos), duree(p.aos - n), p.el) :
    cxT('cx_m_prochain', 'Prochain passage : {0} {1} (dans {2}), {3}° au plus haut. La clé SDR peut le recevoir toute seule.', p.sat, jourHeure(p.aos), duree(p.aos - n), p.el));
  g('m-vide-rx').hidden = !enVue;
  g('m-vide-auto').hidden = !p || !!m.auto || !!enVue;
}
"""
}

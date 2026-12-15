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
 * The **contact card of the CW tab**: a callsign typed in the QSO card (after a short pause, when it looks like one) shows,
 * floating over the tab (it moves nothing, it never takes the keyboard: F1–F8 and the typing stay where they are), what the
 * Carnet shows of a station: its flag, name and place (the log, the QRZ card when the operator wants it), its square, distance
 * and bearing, the Carnet's small map, the contacts already made with it, and above all the contacts of the pass under way
 * (the same satellite, between AOS and LOS; else the pass just over, else « outside a pass ») with this callsign marked
 * when it is there already (a duplicate).
 *
 * Nothing new on the server: the Carnet's routes (`api/carnet/station`, `api/carnet/propositions`, `api/qrz` only when the
 * QRZ card is wanted) and the state's `passageCarnet`; the Carnet's functions (`base`, `plein`, `carreLL`, `versLui`,
 * `dessineCarteStation2`). Texts in two languages through `cw2T` (keys `cw_f_*` of apparence-pc.json).
 *
 * Plain constants: no Kotlin template, and the JS uses no template literal.
 */
object FicheCwPc {

    const val CSS = """
  .cwp { position:relative; }
  .cwf { position:absolute; z-index:30; width:340px; max-width:calc(100% - 8px); max-height:calc(100% - 8px); display:flex; flex-direction:column;
    background:var(--s2); border:1px solid var(--ligne-forte); border-radius:10px; box-shadow:var(--ombre-pop); font-size:12px; overflow:hidden; }
  .cwf[hidden] { display:none; }
  .cwf-tete { display:flex; align-items:center; gap:6px; padding:5px 8px; background:var(--s3); cursor:move; user-select:none; touch-action:none; }
  .cwf-call { font-size:17px; font-weight:800; letter-spacing:.5px; color:var(--rx); white-space:nowrap; }
  .cwf-dbl { padding:1px 8px; border-radius:20px; font-size:11px; font-weight:800; background:var(--danger); color:#fff; white-space:nowrap; }
  .cwf-new { padding:1px 8px; border-radius:20px; font-size:11px; font-weight:700; background:color-mix(in srgb, var(--ok) 22%, transparent); color:var(--ok); white-space:nowrap; }
  .cwf-x { margin-left:auto; padding:0 7px; line-height:18px; font-size:13px; }
  .cwf-corps { overflow-y:auto; padding:6px 8px; display:flex; flex-direction:column; gap:4px; min-height:0; }
  .cwf-nom { font-weight:700; font-size:13px; }
  .cwf-src { color:var(--texte-3); font-size:10px; margin-left:4px; font-weight:400; }
  .cwf-chif { display:flex; gap:10px; align-items:baseline; flex-wrap:wrap; }
  .cwf-chif b { font-size:15px; font-variant-numeric:tabular-nums; }
  .cwf-carte { position:relative; height:120px; border-radius:6px; overflow:hidden; }
  .cwf-carte canvas { position:absolute; inset:0; width:100%; height:100%; }
  .cwf-t { color:var(--texte-2); font-size:11px; font-weight:700; margin-top:2px; }
  .cwf-l { font-family:var(--mono); font-size:12px; background:var(--creux); border-radius:6px; padding:2px 6px; max-height:96px; overflow-y:auto; }
  .cwf-l div { display:grid; grid-template-columns:44px 1fr auto; gap:6px; }
  .cwf-l div.lui { background:color-mix(in srgb, var(--danger) 22%, transparent); font-weight:800; border-radius:3px; }
  .cwf-l .vide { display:block; color:var(--texte-2); font-family:inherit; }
  .cwf-h div { grid-template-columns:86px 1fr auto; }
"""

    const val HTML = """
  <div class="cwf" id="cwf" hidden role="dialog" aria-live="polite">
    <div class="cwf-tete" id="cwf-tete"><span class="cwf-call" id="cwf-call"></span><span id="cwf-badge"></span>
      <button type="button" class="cwf-x" id="cwf-x" tabindex="-1" aria-label="fermer">✕</button></div>
    <div class="cwf-corps">
      <div class="cwf-nom" id="cwf-nom"></div>
      <div class="petit" id="cwf-lieu"></div>
      <div class="cwf-chif" id="cwf-chif"></div>
      <div class="cwf-carte" id="cwf-carte-boite" hidden><canvas id="cwf-carte"></canvas></div>
      <div class="cwf-t" id="cwf-pt"></div>
      <div class="cwf-l" id="cwf-pl"></div>
      <div class="cwf-t" id="cwf-ht"></div>
      <div class="cwf-l cwf-h" id="cwf-hl"></div>
    </div>
  </div>
"""

    const val JS = """
// ------------------------------------------------------------------ the CW tab's contact card (FicheCwPc)
// The station typed in the QSO card, floating over the tab: the Carnet's card, the pass's contacts. It never takes the focus.
let CWF = { pour: '', h: null, ls: null, q: null, qPour: '', ferme: '', min: 0, pos: null, ou: null, vue: { cx: 0.5, cy: 0.4, z: 3 }, loc: null, carteVu: '' };
const cwfPlausible = b => b.length >= 3 && /[0-9]/.test(b) && /[A-Z]/.test(b);
/** The callsign field changed (typed, a chip clicked, cleared after noting): the card after a short pause, or none. */
function cwfSaisie(brut) {
  clearTimeout(CWF.min);
  const tout = plein(brut), b = base(tout);
  // A square filled for another callsign goes (one typed by hand stays).
  if (CWF.loc && CWF.loc.c !== tout && g('cw2-loc').value.trim().toUpperCase() === CWF.loc.l) { g('cw2-loc').value = ''; CWF.loc = null; }
  if (!cwfPlausible(b)) { CWF.pour = ''; CWF.ferme = ''; cwfRend(); return; }
  if (tout !== CWF.pour) { CWF.pour = ''; cwfRend(); }
  CWF.min = setTimeout(() => cwfCharge(tout), 400);
}
async function cwfCharge(tout) {
  const b = base(tout);
  const [h, p] = await Promise.all([cw2Get('api/carnet/station?c=' + enc(b)), cw2Get('api/carnet/propositions?c=' + enc(tout))]);
  if (plein(v('cw2-call')) !== tout) return;
  CWF.h = h || { total: 0, contacts: [], sats: [], carres: [], fiche: false };
  CWF.ls = p && p.base ? { dr: p.dr || '', py: p.py || '', op: p.op || '', clat: p.clat, clon: p.clon } : null;
  if (CWF.ferme !== tout) CWF.ferme = '';
  CWF.pour = tout;
  cwfLoc();
  cwfRend();
  // The QRZ card only when the operator wants it (Réglages › the QRZ card); the server asks nothing without an account.
  if (!CWF.h.fiche || CWF.qPour === tout) return;
  const f = await cw2Get('api/qrz?c=' + enc(tout));
  if (plein(v('cw2-call')) !== tout) return;
  CWF.q = f && f.ok ? f : null; CWF.qPour = tout;
  cwfLoc(); cwfRend();
}
/** The square of the station, into the QSO card's field when it is empty (as the Carnet does): QRZ's, else the log's last. */
function cwfLoc() {
  const e = g('cw2-loc'); if (e.value.trim()) return;
  const q = CWF.qPour === CWF.pour ? CWF.q : null, d = (CWF.h.contacts || []).find(x => x.l);
  const l = (q && q.carre && !q.identiteDe ? q.carre : d ? d.l : '').toUpperCase();
  if (l) { e.value = l; CWF.loc = { c: CWF.pour, l: l }; }
}
/** The contacts of the log's pass (the server's passageCarnet): under way, just over, or none. */
function cwfPassage(b) {
  const pc = E && E.passageCarnet, n = Date.now(), sat = E && E.suivi ? E.suivi.nom : '';
  if (!pc) return { titre: cw2T('f_hors', 'Hors passage') + (sat ? ' · ' + sat : ''), l: [], dbl: false, vide: cw2T('f_hors_d', 'Aucun passage suivi en ce moment.') };
  const enCours = n >= pc.cAos && n <= pc.cLos, fini = n > pc.cLos;
  const titre = enCours ? cw2T('f_ce_passage', 'Ce passage') + ' · ' + sat + ' · AOS ' + hm(pc.cAos) + ' → LOS ' + hm(pc.cLos) :
    fini ? cw2T('f_dernier', 'Dernier passage') + ' · ' + sat + ' · ' + hm(pc.cAos) + '–' + hm(pc.cLos) :
    cw2T('f_hors', 'Hors passage') + ' · ' + sat + ' · ' + cw2T('f_prochain', 'prochain AOS') + ' ' + hm(pc.aos);
  const l = enCours || fini ? (pc.contacts || []).slice().sort((x, y) => x.t - y.t) : [];
  return { titre: titre, l: l, dbl: l.some(c => base(c.call) === b), enCours: enCours,
    vide: enCours || fini ? cw2T('f_aucun_passage', 'Aucun contact sur ce passage.') : cw2T('f_pas_commence', 'Le passage n’a pas commencé.') };
}
function cwfRend() {
  const f = g('cwf'); if (!f) return;
  const tout = plein(v('cw2-call'));
  if (!CWF.pour || CWF.pour !== tout || CWF.ferme === tout || !cw2Ouvert()) { if (!f.hidden) { f.hidden = true; CWF.carteVu = ''; } return; }
  const h = CWF.h, q = CWF.qPour === tout ? CWF.q : null, ls = CWF.ls, b = base(tout), der = (h.contacts || [])[0];
  const pa = cwfPassage(b);
  const tete = (ls && ls.dr ? '<span class="c-dr" title="' + escA(ls.py || '') + '">' + esc(ls.dr) + '</span>' : '') + esc(q && q.indicatif ? q.indicatif : tout);
  if (g('cwf-call').innerHTML !== tete) g('cwf-call').innerHTML = tete;
  g('cwf-badge').className = pa.dbl ? 'cwf-dbl' : !h.total ? 'cwf-new' : '';
  txt('cwf-badge', pa.dbl ? (pa.enCours ? cw2T('f_doublon', 'DÉJÀ FAIT SUR CE PASSAGE') : cw2T('f_doublon_dernier', 'déjà fait au dernier passage')) : !h.total ? cw2T('f_nouveau', 'nouveau') : '');
  // Who and where: QRZ when it answered, else the log's last contact; the entity from the callsign.
  const nom = q ? (q.nom || '') + (q.surnom ? ' « ' + q.surnom + ' »' : '') : der && der.nm ? der.nm : '';
  const src = q ? 'QRZ' : der && (der.nm || der.qth) ? cw2T('f_carnet', 'carnet') : '';
  g('cwf-nom').innerHTML = esc(nom || cw2T('f_inconnu', 'Nom inconnu')) + (src ? '<span class="cwf-src">' + esc(src) + '</span>' : '');
  const lieu = q ? (q.identiteDe ? cw2T('f_opere', 'opère depuis') + ' ' + (q.lieuOpere || '') : [q.qth, q.etat, q.pays].filter(x => x).join(' · ')) :
    [der && der.qth ? der.qth : '', ls && ls.py ? ls.py : ''].filter(x => x).join(' · ');
  txt('cwf-lieu', lieu + (ls && ls.op ? ' (' + cw2T('f_opere', 'opère depuis') + ' ' + ls.op + ')' : ''));
  // The square: the one in the field (typed or filled), else QRZ's; the distance and bearing from the station.
  const moi = E && E.observateur, lt = g('cw2-loc').value.trim().toUpperCase(), ct = carreLL(lt);
  let ou = null, faible = false;
  if (lt) ou = ct && moi ? versLui(moi, ct) : null;
  else if (q && q.lat != null) ou = q;
  else if (h.lat != null && !(ls && ls.op)) ou = h;
  else if (ls && ls.clat != null && moi) { ou = versLui(moi, { lat: ls.clat, lon: ls.clon }); faible = true; }
  const loc = lt || (q && q.carre) || '';
  g('cwf-chif').innerHTML = (loc ? '<span><span class="petit">' + esc(cw2T('f_locator', 'Locator')) + '</span> <b>' + esc(loc) + '</b></span>' : '<span class="petit">' + esc(cw2T('f_sans_loc', 'Locator inconnu')) + '</span>') +
    (ou && ou.km != null ? '<span><b style="color:var(--cyan)">' + (faible ? '≈ ' : '') + ou.km.toLocaleString('fr-FR') + ' km</b></span><span><b style="color:var(--ambre)">' + ou.azimut + '° ' + esc(ou.rose) + '</b></span>' : '');
  CWF.ou = ou && ou.km != null && ou.moi ? { ou: ou, faible: faible } : null;
  g('cwf-carte-boite').hidden = !CWF.ou;
  // The pass: who was worked, when, in which mode; this callsign marked.
  txt('cwf-pt', pa.titre + (pa.l.length ? ' (' + pa.l.length + ')' : ''));
  const pl = pa.l.length ? pa.l.map(c => '<div' + (base(c.call) === b ? ' class="lui"' : '') + '><span>' + hm(c.t) + '</span><span>' + esc(c.call) + '</span><span>' + esc(c.mode || '') + '</span></div>').join('') :
    '<span class="vide">' + esc(pa.vide) + '</span>';
  if (g('cwf-pl').dataset.vu !== pl) { g('cwf-pl').dataset.vu = pl; g('cwf-pl').innerHTML = pl; g('cwf-pl').scrollTop = 1e6; }
  // Already worked: how many, since when; the last ones with their satellite, mode and reports.
  const jour = t => new Date(t).toISOString().slice(0, 10);
  txt('cwf-ht', h.total ? cw2T('f_deja', 'Déjà contacté') + ' : ' + h.total + ' · ' + jour(h.premier) + (h.total > 1 ? ' → ' + jour(h.dernier) : '') : cw2T('f_jamais', 'Jamais contacté'));
  const hl = (h.contacts || []).slice(0, 6).map(e => '<div><span>' + new Date(e.t).toISOString().slice(0, 16).replace('T', ' ') + '</span><span>' + esc(e.sat || '') + '</span><span>' + esc(e.md || '') + (e.rs ? ' ' + esc(e.rs) + '/' + esc(e.rr) : '') + '</span></div>').join('');
  g('cwf-hl').hidden = !hl;
  if (g('cwf-hl').dataset.vu !== hl) { g('cwf-hl').dataset.vu = hl; g('cwf-hl').innerHTML = hl; }
  if (f.hidden) { f.hidden = false; }
  cwfPlace();
  cwfCarte();
}
/** The Carnet's small map (the two stations, the great circle), drawn again only when the place changes or a tile comes. */
function cwfCarte(force) {
  const f = g('cwf'); if (!f || f.hidden || !CWF.ou) return;
  const c = g('cwf-carte'), cle = CWF.ou.ou.lat + ',' + CWF.ou.ou.lon + ',' + CWF.ou.faible + ',' + c.clientWidth;
  if (!force && CWF.carteVu === cle) return;
  CWF.carteVu = cle;
  dessineCarteStation2(CWF.ou.ou, CWF.ou.faible, c, CWF.vue, CWF.pour);
}
/** Beside the QSO card, over the left column (never over the field nor the sending buttons); above it on a narrow screen. */
function cwfPlace() {
  const f = g('cwf'), q = g('cw2-qso'), r = f && f.offsetParent; if (!f || f.hidden || !q || !r) return;
  const R = r.getBoundingClientRect(), Q = q.getBoundingClientRect(), w = f.offsetWidth, hh = f.offsetHeight;
  let x, y;
  if (CWF.pos) { x = CWF.pos.x; y = CWF.pos.y; }
  else if (Q.left - R.left >= w + 16) { x = Q.left - R.left - w - 8; y = Q.top - R.top; }
  else { x = Q.left - R.left; y = Q.top - R.top - hh - 6; if (y < 0) y = Q.bottom - R.top + 6; }
  x = Math.max(0, Math.min(R.width - w, x)); y = Math.max(0, Math.min(Math.max(0, R.height - hh), y));
  f.style.left = Math.round(x) + 'px'; f.style.top = Math.round(y) + 'px';
}
(function () {
  const f = g('cwf'); if (!f) return;
  // A click on the card never takes the keyboard away from the field (F1–F8, the typing).
  f.addEventListener('mousedown', ev => ev.preventDefault());
  g('cwf-x').addEventListener('click', () => { CWF.ferme = CWF.pour; cwfRend(); });
  // Moved by its title bar; it stays there until the page is reloaded.
  let pr = null;
  g('cwf-tete').addEventListener('pointerdown', ev => {
    if (ev.target.closest('button')) return;
    ev.preventDefault(); g('cwf-tete').setPointerCapture(ev.pointerId);
    pr = { x: ev.clientX, y: ev.clientY, l: f.offsetLeft, t: f.offsetTop };
  });
  g('cwf-tete').addEventListener('pointermove', ev => { if (!pr) return; CWF.pos = { x: pr.l + ev.clientX - pr.x, y: pr.t + ev.clientY - pr.y }; cwfPlace(); });
  g('cwf-tete').addEventListener('pointerup', () => { pr = null; });
  g('cw2-loc').addEventListener('input', () => { CWF.loc = null; cwfRend(); });
  window.addEventListener('resize', () => { cwfPlace(); cwfCarte(true); });
})();
"""
}

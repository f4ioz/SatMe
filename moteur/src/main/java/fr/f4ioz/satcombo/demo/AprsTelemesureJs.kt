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
 * The APRS tab's telemetry view: one small graph per analogue channel (its
 * own scale each, never two on one axis), the eight bits as a strip, a table
 * of the same points. Read from `api/aprs/telemesure`; nothing is sent.
 */
object AprsTelemesureJs {

    const val CSS = """
  .tlq { position:absolute; inset:0; z-index:6; display:flex; flex-direction:column; gap:8px; padding:10px; background:var(--s0); }
  .tlq[hidden] { display:none; }
  .tlq-tete { flex:none; border-radius:var(--r3, 12px); padding:9px 14px; color:#fff; background:linear-gradient(120deg, #0E7C86 0%, #1F9D8B 45%, #2B5BD7 100%); box-shadow:0 6px 18px rgba(20,90,120,.3); display:flex; flex-wrap:wrap; align-items:center; gap:8px; }
  .tlq-tete b { font-size:18px; font-weight:900; text-shadow:0 2px 6px rgba(0,0,0,.3); }
  .tlq-tete select, .tlq-tete button { background:rgba(255,255,255,.16); color:#fff; border:1px solid rgba(255,255,255,.4); border-radius:999px; padding:2px 10px; }
  .tlq-tete select option { color:#10151b; }
  .tlq-tete .tlq-seg { display:inline-flex; gap:2px; }
  .tlq-tete button[aria-pressed="true"] { background:#fff; color:#0E5C76; font-weight:800; }
  .tlq-tete .tlq-ferme { margin-left:auto; font-size:16px; padding:0 10px; }
  .tlq-tete .tlq-sous { flex-basis:100%; font-size:var(--fs-s); opacity:.94; }
  .tlq-grille { flex:1; min-height:0; overflow:auto; display:grid; grid-template-columns:repeat(auto-fit, minmax(300px, 1fr)); gap:8px; align-content:start; }
  .tlq-c { background:var(--s1); border:1px solid var(--ligne); border-radius:var(--r2, 8px); padding:8px 10px 4px; min-width:0; }
  .tlq-c .tlq-n { font-size:var(--fs-xs); color:var(--texte-2); text-transform:uppercase; letter-spacing:.05em; display:flex; justify-content:space-between; gap:8px; }
  .tlq-c .tlq-v { font-size:22px; font-weight:800; line-height:1.15; color:var(--texte); white-space:nowrap; }
  .tlq-c .tlq-v small { font-size:var(--fs-s); font-weight:500; color:var(--texte-2); margin-left:4px; }
  .tlq-c svg { display:block; width:100%; touch-action:none; }
  .tlq-c svg text { font-size:10.5px; fill:var(--texte-3); font-family:inherit; }
  .tlq-c .tlq-grid { stroke:var(--ligne); stroke-width:1; }
  .tlq-c .tlq-l { fill:none; stroke:var(--rx); stroke-width:2; stroke-linejoin:round; stroke-linecap:round; }
  .tlq-c .tlq-p { fill:var(--rx); }
  .tlq-c .tlq-x { stroke:var(--texte-3); stroke-width:1; stroke-dasharray:3 3; }
  .tlq-c .tlq-m { fill:var(--rx); stroke:var(--s1); stroke-width:2; }
  .tlq-c .tlq-b { fill:var(--rx); }
  .tlq-c .tlq-b0 { fill:var(--creux); }
  .tlq-vide { color:var(--texte-2); padding:18px 6px; font-size:var(--fs-s); }
  .tlq-table { flex:1; min-height:0; overflow:auto; background:var(--s1); border:1px solid var(--ligne); border-radius:var(--r2, 8px); }
  .tlq-table table { width:100%; border-collapse:collapse; font-size:var(--fs-s); font-variant-numeric:tabular-nums; }
  .tlq-table th { position:sticky; top:0; background:var(--s2); text-align:right; padding:4px 8px; color:var(--texte-2); font-weight:600; white-space:nowrap; }
  .tlq-table td { text-align:right; padding:3px 8px; border-top:1px solid var(--ligne); white-space:nowrap; }
  .tlq-table th:first-child, .tlq-table td:first-child { text-align:left; }
  .aq-puce.tlq-puce { border-color:#1F9D8B; color:var(--rx); font-weight:700; }
"""

    /** Over the map (inside `aq-boite`). */
    const val HTML = """
      <div class="tlq" id="tlq" hidden>
        <div class="tlq-tete"><b>📈 Télémesure</b>
          <select id="tlq-st" aria-label="Station" onchange="tlqChoisit(this.value)"></select>
          <span class="tlq-seg" role="group" aria-label="Période"><button type="button" data-h="6" onclick="tlqPeriode(6)">6 h</button><button type="button" data-h="24" onclick="tlqPeriode(24)">24 h</button><button type="button" data-h="168" onclick="tlqPeriode(168)">7 j</button><button type="button" data-h="720" onclick="tlqPeriode(720)">30 j</button></span>
          <button type="button" id="tlq-tab" aria-pressed="false" onclick="tlqTableau()" title="Les mêmes mesures en tableau">Tableau</button>
          <button type="button" class="tlq-ferme" onclick="tlqFerme()" aria-label="Fermer la télémesure">×</button>
          <span class="tlq-sous" id="tlq-sous"></span></div>
        <div class="tlq-grille" id="tlq-grille"></div>
        <div class="tlq-table" id="tlq-table" hidden></div>
      </div>
"""

    /** The button among the stations' filters. */
    const val BOUTON = """<button type="button" class="aq-puce tlq-puce" id="tlq-b" hidden onclick="tlqOuvre()" title="Les mesures envoyées par les stations (tension, température, compteurs…) en graphiques">📈 Télémesure</button>"""

    const val CODE = """
// ------------------------------------------------------------------ APRS telemetry (api/aprs/telemesure): small multiples, read only
let TLQ = null, tlqListe = [], tlqId = '', tlqH = 24, tlqVuListe = 0, tlqVu = 0, tlqSurvol = -1, tlqTab = false, tlqPts = [];
const tlqNb = x => x == null ? '—' : (Math.abs(x) >= 1000 ? Math.round(x) : Math.round(x * 100) / 100).toLocaleString('fr-FR');
function tlqHeure(t, long) { const d = new Date(t), p = n => String(n).padStart(2, '0'); return (long ? p(d.getDate()) + '/' + p(d.getMonth() + 1) + ' ' : '') + p(d.getHours()) + ':' + p(d.getMinutes()); }
function tlqA(id) { return tlqListe.some(s => s.id === String(id).toUpperCase()); }
async function tlqChargeListe() {
  tlqVuListe = Date.now();
  try { const j = await (await fetch('api/aprs/telemesure')).json(); tlqListe = j.stations || []; } catch (x) { return; }
  const b = g('tlq-b'); if (b) { b.hidden = !tlqListe.length; b.textContent = '📈 Télémesure (' + tlqListe.length + ')'; }
  const s = g('tlq-st'), cle = tlqListe.map(q => q.id + ':' + q.n).join(',');
  if (s && s.dataset.cle !== cle) { s.dataset.cle = cle; s.innerHTML = tlqListe.map(q => '<option value="' + escA(q.id) + '">' + esc(q.id) + ' · ' + q.n + ' mesure' + (q.n > 1 ? 's' : '') + '</option>').join(''); if (tlqId) s.value = tlqId; }
}
async function tlqCharge() {
  if (!tlqId) return;
  tlqVu = Date.now();
  try { const j = await (await fetch('api/aprs/telemesure?id=' + encodeURIComponent(tlqId))).json(); if (j && j.id === tlqId) { TLQ = j; tlqRend(); } } catch (x) {}
}
function tlqOuvre(id) {
  if (!tlqListe.length && !id) return;
  tlqId = String(id || tlqId || tlqListe[0].id).toUpperCase(); TLQ = null; tlqSurvol = -1;
  g('tlq').hidden = false; const s = g('tlq-st'); if (s) s.value = tlqId;
  tlqBoutons(); g('tlq-grille').innerHTML = '<div class="tlq-vide">Lecture…</div>'; tlqCharge();
}
function tlqFerme() { g('tlq').hidden = true; TLQ = null; }
function tlqChoisit(id) { tlqId = id; TLQ = null; tlqSurvol = -1; tlqCharge(); }
function tlqPeriode(h) { tlqH = h; tlqSurvol = -1; tlqBoutons(); tlqRend(); }
function tlqTableau() { tlqTab = !tlqTab; tlqBoutons(); tlqRend(); }
function tlqBoutons() {
  document.querySelectorAll('#tlq .tlq-seg button').forEach(b => b.setAttribute('aria-pressed', String(+b.dataset.h === tlqH)));
  g('tlq-tab').setAttribute('aria-pressed', String(tlqTab));
}
// Where the line breaks: a silence over three times the usual interval is a gap, not a slope.
function tlqTrou(P) {
  if (P.length < 3) return Infinity;
  const d = []; for (let i = 1; i < P.length; i++) d.push(P[i].t - P[i - 1].t);
  d.sort((a, b) => a - b); return Math.max(3 * d[Math.floor(d.length / 2)], 120000);
}
function tlqAxeX(t0, t1, x, H) {
  let s = ''; const n = 4;
  for (let i = 0; i <= n; i++) { const t = t0 + (t1 - t0) * i / n; s += '<text x="' + x(t).toFixed(1) + '" y="' + (H - 3) + '" text-anchor="' + (i === 0 ? 'start' : i === n ? 'end' : 'middle') + '">' + tlqHeure(t, tlqH > 24) + '</text>'; }
  return s;
}
function tlqCourbe(k, P, t0, t1, W, trou) {
  const H = 118, g0 = 44, d0 = 8, h0 = 8, b0 = 18, vals = P.map(p => p.v[k]).filter(v => v != null);
  if (!vals.length) return '<div class="tlq-vide">Aucune valeur sur la période.</div>';
  let lo = Math.min.apply(null, vals), hi = Math.max.apply(null, vals);
  if (hi - lo < 1e-9) { const m = Math.abs(hi) * 0.05 || 1; lo -= m; hi += m; } else { const m = (hi - lo) * 0.1; lo -= m; hi += m; }
  const x = t => g0 + (W - g0 - d0) * (t - t0) / (t1 - t0), y = v => h0 + (H - h0 - b0) * (1 - (v - lo) / (hi - lo));
  let s = '<svg data-k="' + k + '" viewBox="0 0 ' + W + ' ' + H + '" height="' + H + '" role="img" aria-label="' + escA(TLQ.canaux[k].nom) + ' sur la période">';
  [lo + (hi - lo) * 0.1 / 1.2, (lo + hi) / 2, hi - (hi - lo) * 0.1 / 1.2].forEach(v => { s += '<line class="tlq-grid" x1="' + g0 + '" x2="' + (W - d0) + '" y1="' + y(v).toFixed(1) + '" y2="' + y(v).toFixed(1) + '"/><text x="' + (g0 - 5) + '" y="' + (y(v) + 3.5).toFixed(1) + '" text-anchor="end">' + tlqNb(v) + '</text>'; });
  let d = '', prec = null;
  P.forEach(p => { if (p.v[k] == null) { prec = null; return; } d += (prec == null || p.t - prec > trou ? 'M' : 'L') + x(p.t).toFixed(1) + ' ' + y(p.v[k]).toFixed(1); prec = p.t; });
  s += '<path class="tlq-l" d="' + d + '"/>';
  if (P.length <= 80) P.forEach(p => { if (p.v[k] != null) s += '<circle class="tlq-p" cx="' + x(p.t).toFixed(1) + '" cy="' + y(p.v[k]).toFixed(1) + '" r="2"/>'; });
  s += '<line class="tlq-x" y1="' + h0 + '" y2="' + (H - b0) + '" x1="-9" x2="-9"/><circle class="tlq-m" r="4" cx="-9" cy="-9"/>';
  P.forEach((p, i) => { p.x = x(p.t); (p.y || (p.y = []))[k] = p.v[k] == null ? null : y(p.v[k]); });
  return s + tlqAxeX(t0, t1, x, H) + '</svg>';
}
function tlqBande(P, t0, t1, W, trou) {
  const n = TLQ.bits.length, hl = 15, g0 = 86, d0 = 8, H = n * hl + 20, x = t => g0 + (W - g0 - d0) * (t - t0) / (t1 - t0);
  let s = '<svg data-k="b" viewBox="0 0 ' + W + ' ' + H + '" height="' + H + '" role="img" aria-label="Les huit bits sur la période : plein quand le bit est actif">';
  const pas = isFinite(trou) ? trou / 3 : 600000;
  for (let i = 0; i < n; i++) {
    const yy = 2 + i * hl;
    s += '<text x="0" y="' + (yy + 10) + '">' + esc(String(TLQ.bits[i].nom).slice(0, 13)) + '</text><rect class="tlq-b0" x="' + g0 + '" y="' + (yy + 1) + '" width="' + (W - g0 - d0) + '" height="' + (hl - 4) + '" rx="2"/>';
    // One bar per run of active measures (not one per measure: no stripes).
    let deb = null, fin = 0;
    const pose = () => { if (deb != null) s += '<rect class="tlq-b" x="' + x(deb).toFixed(1) + '" y="' + (yy + 1) + '" width="' + Math.max(2, x(fin) - x(deb)).toFixed(1) + '" height="' + (hl - 4) + '" rx="2"/>'; deb = null; };
    P.forEach((p, j) => {
      const on = p.b && p.b[i] === '1', suite = j + 1 < P.length && P[j + 1].t - p.t <= trou;
      if (!on) { pose(); return; }
      if (deb == null) deb = p.t;
      fin = suite ? P[j + 1].t : Math.min(p.t + pas, t1);
      if (!suite) pose();
    });
    pose();
  }
  s += '<line class="tlq-x" y1="2" y2="' + (n * hl) + '" x1="-9" x2="-9"/>';
  P.forEach(p => { p.x = x(p.t); });
  return s + tlqAxeX(t0, t1, x, H) + '</svg>';
}
function tlqRend() {
  const G = g('tlq-grille'), T = g('tlq-table'); if (!TLQ || g('tlq').hidden) return;
  G.hidden = tlqTab; T.hidden = !tlqTab;
  const t1 = Date.now(), t0 = t1 - tlqH * 3600000, P = TLQ.points.filter(p => p.t >= t0), trou = tlqTrou(P);
  tlqPts = P;
  const dernier = TLQ.points.length ? TLQ.points[TLQ.points.length - 1] : null;
  txt('tlq-sous', (TLQ.titre ? TLQ.titre + ' · ' : '') + P.length + ' mesure' + (P.length > 1 ? 's' : '') + ' sur ' + (tlqH > 24 ? (tlqH / 24) + ' jours' : tlqH + ' h') + (dernier ? ' · dernière ' + tlqHeure(dernier.t, true) : '') +
    (TLQ.defini ? '' : ' · la station n’a pas (encore) décrit ses canaux : valeurs brutes'));
  if (!P.length) {
    const m = '<div class="tlq-vide">Aucune mesure de ' + esc(TLQ.id) + ' sur cette période' + (TLQ.points.length ? ' : essaie une période plus longue.' : '.') + '</div>';
    G.innerHTML = m; T.innerHTML = m; return;
  }
  if (tlqTab) {
    let h = '<table><thead><tr><th>Heure</th><th>N°</th>' + TLQ.canaux.map(c => '<th>' + esc(c.nom) + (c.unite ? ' (' + esc(c.unite) + ')' : '') + '</th>').join('') + (TLQ.bits.length ? '<th>Bits actifs</th>' : '') + '</tr></thead><tbody>';
    P.slice().reverse().forEach(p => { h += '<tr><td>' + tlqHeure(p.t, true) + '</td><td>' + esc(p.seq) + '</td>' + TLQ.canaux.map((c, k) => '<td>' + tlqNb(p.v[k]) + '</td>').join('') +
      (TLQ.bits.length ? '<td>' + (p.b ? esc(TLQ.bits.filter((b, i) => p.b[i] === '1').map(b => b.nom).join(', ') || 'aucun') : '—') + '</td>' : '') + '</tr>'; });
    T.innerHTML = h + '</tbody></table>'; return;
  }
  const cols = Math.max(1, Math.floor((G.clientWidth + 8) / 308)), W = Math.max(260, Math.floor((G.clientWidth - (cols - 1) * 8) / cols) - 22);
  let h = '';
  TLQ.canaux.forEach((c, k) => { h += '<div class="tlq-c"><div class="tlq-n"><span>' + esc(c.nom) + '</span><span id="tlq-t-' + k + '"></span></div><div class="tlq-v" id="tlq-v-' + k + '"></div>' + tlqCourbe(k, P, t0, t1, W, trou) + '</div>'; });
  if (TLQ.bits.length) h += '<div class="tlq-c"><div class="tlq-n"><span>États (bits)</span><span id="tlq-t-b"></span></div><div class="tlq-v" id="tlq-v-b" style="font-size:var(--fs-s);font-weight:600;white-space:normal"></div>' + tlqBande(P, t0, t1, W, trou) + '</div>';
  G.innerHTML = h; tlqMontre(-1);
}
// The readout: the hovered measure in every graph at once (the last one when nothing is hovered).
function tlqMontre(i) {
  const P = tlqPts; if (!P.length || !TLQ) return;
  tlqSurvol = i; const p = P[i < 0 ? P.length - 1 : i];
  TLQ.canaux.forEach((c, k) => {
    const e = g('tlq-v-' + k); if (!e) return;
    e.innerHTML = tlqNb(p.v[k]) + (c.unite ? '<small>' + esc(c.unite) + '</small>' : '');
    g('tlq-t-' + k).textContent = i < 0 ? 'dernière' : tlqHeure(p.t, tlqH > 24);
  });
  const eb = g('tlq-v-b'); if (eb) { eb.textContent = p.b ? (TLQ.bits.filter((b, j) => p.b[j] === '1').map(b => b.nom).join(' · ') || 'aucun bit actif') : '—'; g('tlq-t-b').textContent = i < 0 ? 'dernière' : tlqHeure(p.t, tlqH > 24); }
  document.querySelectorAll('#tlq-grille svg').forEach(s => {
    const k = s.dataset.k, l = s.querySelector('.tlq-x'), m = s.querySelector('.tlq-m'), xx = i < 0 ? -9 : p.x;
    l.setAttribute('x1', xx); l.setAttribute('x2', xx);
    if (m) { const yy = k !== 'b' && i >= 0 && p.y ? p.y[+k] : null; m.setAttribute('cx', yy == null ? -9 : xx); m.setAttribute('cy', yy == null ? -9 : yy); }
  });
}
(function () {
  const G = g('tlq-grille'); if (!G) return;
  const sur = e => {
    const s = e.target.closest ? e.target.closest('svg') : null; if (!s || !tlqPts.length) return;
    const r = s.getBoundingClientRect(), vb = s.viewBox.baseVal, xx = (e.clientX - r.left) * vb.width / r.width;
    let m = 0, dm = Infinity; tlqPts.forEach((p, i) => { const d = Math.abs(p.x - xx); if (d < dm) { dm = d; m = i; } });
    if (m !== tlqSurvol) tlqMontre(m);
  };
  G.addEventListener('pointermove', sur); G.addEventListener('pointerdown', sur);
  G.addEventListener('pointerleave', () => tlqMontre(-1));
  window.addEventListener('resize', () => { if (!g('tlq').hidden) tlqRend(); });
  document.addEventListener('keydown', e => { if (e.key === 'Escape' && !g('tlq').hidden) tlqFerme(); });
})();
setInterval(() => {
  if (typeof ouverte !== 'function' || !ouverte('aprs')) return;
  if (Date.now() - tlqVuListe > 60000) tlqChargeListe();
  if (!g('tlq').hidden && tlqSurvol < 0 && Date.now() - tlqVu > 30000) tlqCharge();
}, 2000);
"""
}

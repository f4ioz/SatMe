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
 * The SSTV tab's QO-100 zone: while the QO-100 receiver runs, a low band across the tab with the narrow-band
 * transponder's spectrum and waterfall, each SSTV reception marked on it in its decoder's colour with its number
 * (« P » the main decoder, « ∥ » QO-100 in parallel, « 1 » to « 4 » the channels); the reception cards just under it
 * carry the same colour and number. A click on a mark puts its card forward. While the main decoder follows a
 * satellite (not QO-100), the zone pauses (its WebSocket closed) and keeps its place and size; « ▾ » pauses or resumes it.
 * Not received, it keeps its place too, a line of words in it: nothing under it ever moves (SstvPageStable).
 *
 * Its lines come from the QO-100 analyser's own WebSocket (`api/qo100/analyseur/ws`, its own view: the transponder's
 * SSTV part), drawn by the analyser's pure functions ([AnalyseurQo100Js.PUR]: `qaLit`, `qaX`, `qzPlace`, `qzA`,
 * `qzCouleur`); the marks from `api/qo100/zones`. Opened only while the SSTV tab is shown, closed otherwise. Read
 * only: a click puts a card forward, nothing is tuned, nothing transmits. No Kotlin template in the script.
 */
object SstvZoneQo100Js {

    /** The zone, at the top of the receptions area. */
    const val HTML = """    <div class="sx-qo" id="sx-qo" aria-label="QO-100 : le transpondeur et ses réceptions SSTV">
      <div class="sx-qo-t"><button type="button" id="sx-qo-plie" aria-expanded="true" aria-controls="sx-qo-corps" onclick="sxQoPlie()" title="Mettre en pause ou reprendre le spectre QO-100 (en pause tout seul quand le décodeur principal suit un satellite) ; sa place reste la même">▾</button>
        <span class="sx-qo-titre">QO-100 · transpondeur</span><span class="petit" id="sx-qo-info"></span></div>
      <div class="sx-qo-corps" id="sx-qo-corps">
        <canvas id="sx-qo-spectre" class="sx-qo-spectre" role="img" aria-label="Spectre du transpondeur QO-100, les réceptions SSTV marquées à leur couleur et leur numéro ; un clic sur une marque met sa carte en avant"></canvas>
        <canvas id="sx-qo-chute" class="sx-qo-chute" role="img" aria-label="Cascade du transpondeur QO-100"></canvas>
        <div class="sx-qo-msg" id="sx-qo-msg" hidden></div>
      </div>
    </div>
"""

    const val CSS = """
  /* ---------------------------------------------------------------- SSTV tab: the QO-100 zone (SstvZoneQo100Js) */
  .sx-qo { flex:none; display:flex; flex-direction:column; gap:3px; padding:6px 10px 8px; border-radius:var(--r3); background:var(--carte); border:1px solid var(--bord); }
  .sx-qo[hidden] { display:none; }
  .sx-qo-t { display:flex; align-items:center; gap:8px; min-width:0; white-space:nowrap; overflow:hidden; }
  .sx-qo-t button { background:none; border:1px solid transparent; color:var(--gris); padding:0 6px; line-height:20px; border-radius:var(--r1); cursor:pointer; }
  .sx-qo-t button:hover, .sx-qo-t button:focus-visible { border-color:var(--bord); color:var(--clair); }
  .sx-qo-titre { color:var(--gris); font-size:11px; text-transform:uppercase; letter-spacing:.08em; font-weight:700; }
  .sx-qo-t .petit { overflow:hidden; text-overflow:ellipsis; }
  /* A fixed height, received or not, paused or not: nothing under it moves (SstvPageStable). */
  .sx-qo-corps { position:relative; display:flex; flex-direction:column; gap:0; }
  .sx-qo.plie canvas, .sx-qo.vide canvas { visibility:hidden; }
  .sx-qo-msg { position:absolute; inset:0; display:grid; place-items:center; padding:0 12px; text-align:center; color:var(--gris); font-size:12px; border-radius:var(--r2); background:var(--creux); }
  .sx-qo-msg[hidden] { display:none; }
  .sx-qo-spectre { width:100%; height:clamp(40px, 5vh, 64px); display:block; cursor:pointer; border-radius:var(--r2) var(--r2) 0 0; background:#000; }
  .sx-qo-chute { width:100%; height:clamp(26px, 3.6vh, 48px); display:block; border-radius:0 0 var(--r2) var(--r2); background:#000; }
  /* A card put forward from its mark. */
  .sx-vise { outline:3px solid var(--sx-c, var(--cyan)); outline-offset:1px; animation:sx-vise 1.2s ease-out 2; }
  @keyframes sx-vise { 50% { outline-offset:5px; } }
  @media (prefers-reduced-motion:reduce) { .sx-vise { animation:none; } }
"""

    const val JS = """
// ------------------------------------------------------------------ SSTV tab: the QO-100 zone (SstvZoneQo100Js)
// The transponder's SSTV part (sky Hz), as the server's analyser understands it.
const SXQ_B = 10489500000, SXQ_T = 10490000000;
const SXQ = { ws: null, essai: 0, vue: '', z: null, ema: null, pl: NaN, lo: NaN, b: SXQ_B, t: SXQ_T, force: null, dessin: false, boites: [] };
/** The marks: the main decoder « P », QO-100 in parallel « ∥ », a channel its number; the colours are the zones'. */
function sxqNum(z) { return z.type === 'principal' ? 'P' : z.type === 'parallele' ? '∥' : z.type === 'canal' ? String(z.id) : ''; }
/** The card a mark stands for. */
function sxqCarte(z) {
  return z.type === 'principal' ? document.querySelector('#v-sstv .sx-direct') : z.type === 'parallele' ? g('sq2-sstv') : z.type === 'canal' ? g('csg-' + z.id) : null;
}
/** The main decoder on something else than QO-100: a satellite's pass under way, or a picture from another source. */
function sxqAilleurs() {
  const q = typeof SQ1 !== 'undefined' ? SQ1 : null;
  if (q && q.recoit && q.sstv && q.sourceSdr) return false;
  const p = typeof E !== 'undefined' && E && E.passage, n = Date.now();
  return !!(p && p.aos <= n && n <= p.los) || !!(typeof S !== 'undefined' && S && S.sstvMode);
}
/** Folded on its own while the main decoder follows something else than QO-100 (a pass), unless chosen by hand. */
function sxqPlie() {
  if (SXQ.force != null) return SXQ.force;
  return sxqAilleurs();
}
function sxQoPlie() { SXQ.force = !g('sx-qo').classList.contains('plie'); sxqRend(); }
function sxqRend() {
  const s = g('sx-qo'); if (!s) return;
  const voir = !!(SXQ.z && SXQ.z.recoit);
  // Always in its place, at its size: not received or paused, a line of words where the spectrum would be.
  s.classList.toggle('vide', !voir);
  const plie = voir && sxqPlie();
  s.classList.toggle('plie', plie);
  const m = g('sx-qo-msg'), mt = !voir ? 'QO-100 n’est pas reçu : le spectre du transpondeur et ses réceptions SSTV s’affichent ici pendant la réception QO-100.'
    : plie ? (sxqAilleurs() ? 'En pause : le décodeur principal suit un satellite. ▾ pour reprendre.' : 'En pause. ▾ pour reprendre.') : '';
  if (m) { m.hidden = !mt; if (m.textContent !== mt) m.textContent = mt; }
  g('sx-qo-plie').setAttribute('aria-expanded', String(!plie)); txt('sx-qo-plie', plie ? '▸' : '▾');
  const l = voir ? SXQ.z.zones.filter(z => sxqNum(z)) : [];
  txt('sx-qo-info', !voir ? 'pas de réception' : (plie && sxqAilleurs() ? 'en pause : le décodeur principal suit un satellite · ' : '') +
    sq1Mhz(SXQ.b) + '–' + sq1Mhz(SXQ.t) + ' MHz · ' + (l.length ? l.length + ' réception' + (l.length > 1 ? 's' : '') + ' SSTV' : 'aucune réception SSTV'));
  // Each card wears its mark's colour and number.
  for (const z of l) { const c = sxqCarte(z); if (c) c.style.setProperty('--sx-c', qzCouleur(z.couleur, qaClair())); }
}
async function sxqTic() {
  const v = g('v-sstv');
  if (!v || v.hidden || document.hidden) { sxqFerme(); return; }
  try { SXQ.z = await (await fetch('api/qo100/zones')).json(); } catch (x) { SXQ.z = null; }
  sxqRend();
  if (SXQ.z && SXQ.z.recoit && !g('sx-qo').classList.contains('plie')) sxqConnecte(); else sxqFerme();
  sxqPlanifie();
}
function sxqFerme() { if (SXQ.ws) { try { SXQ.ws.close(); } catch (x) {} SXQ.ws = null; } }
function sxqConnecte() {
  if (SXQ.ws || typeof WebSocket === 'undefined' || Date.now() < SXQ.essai) { sxqVue(); return; }
  let ws; try { ws = new WebSocket(qaUrl()); } catch (x) { SXQ.essai = Date.now() + 10000; return; }
  ws.binaryType = 'arraybuffer'; SXQ.ws = ws; SXQ.vue = '';
  ws.onopen = () => sxqVue(true);
  ws.onmessage = ev => { if (typeof ev.data === 'string') return; const l = qaLit(ev.data); if (l) sxqLigne(l); };
  ws.onclose = () => { if (SXQ.ws === ws) { SXQ.ws = null; SXQ.essai = Date.now() + 3000; } };
  ws.onerror = () => {};
}
/** Its own view told to the server: the SSTV part of the transponder, a column a device pixel, a slow pace. */
function sxqVue(force) {
  const ws = SXQ.ws, c = g('sx-qo-chute'); if (!ws || ws.readyState !== 1 || !c) return;
  const n = Math.max(64, Math.min(4096, Math.round(c.clientWidth * (window.devicePixelRatio || 1))));
  const v = JSON.stringify({ bas: SXQ_B, haut: SXQ_T, n: n, v: 6 });
  if (!force && v === SXQ.vue) return;
  SXQ.vue = v; try { ws.send(v); } catch (x) {}
}
/** A palette from black through the analyser's « Turbo » colours. */
function sxqTeinte(u) {
  const p = QA_TURBO, x = Math.max(0, Math.min(1, u)) * (p.length - 1), i = Math.floor(x), f = x - i, a = p[i], b = p[Math.min(p.length - 1, i + 1)];
  return [a[0] + f * (b[0] - a[0]), a[1] + f * (b[1] - a[1]), a[2] + f * (b[2] - a[2])];
}
function sxqLigne(l) {
  SXQ.b = l.b; SXQ.t = l.t;
  if (l.pl === l.pl) SXQ.pl = SXQ.pl === SXQ.pl ? SXQ.pl + 0.2 * (l.pl - SXQ.pl) : l.pl;
  if (!SXQ.ema || SXQ.ema.length !== l.v.length) SXQ.ema = Float32Array.from(l.v);
  else for (let i = 0; i < l.v.length; i++) { const x = l.v[i], e = SXQ.ema[i]; SXQ.ema[i] = x !== x ? x : e !== e ? x : e + 0.4 * (x - e); }
  // The waterfall: one row down, the new line on top (device pixels, nothing else drawn again).
  const c = g('sx-qo-chute'); if (!c || !c.clientWidth) return;
  const r = window.devicePixelRatio || 1, W = Math.round(c.clientWidth * r), H = Math.round(c.clientHeight * r);
  if (c.width !== W || c.height !== H) { c.width = W; c.height = H; }
  const x = c.getContext('2d');
  x.drawImage(c, 0, 0, W, H - 1, 0, 1, W, H - 1);
  const im = x.createImageData(W, 1), lo = (SXQ.pl === SXQ.pl ? SXQ.pl : -100) - 2, n = l.v.length;
  for (let i = 0; i < W; i++) {
    const v = l.v[Math.min(n - 1, Math.floor(i * n / W))], k = i * 4;
    const t = v === v ? sxqTeinte((v - lo) / 40) : [0, 0, 0];
    im.data[k] = t[0]; im.data[k + 1] = t[1]; im.data[k + 2] = t[2]; im.data[k + 3] = 255;
  }
  x.putImageData(im, 0, 0);
  sxqPlanifie();
}
function sxqPlanifie() { if (SXQ.dessin) return; SXQ.dessin = true; requestAnimationFrame(() => { SXQ.dessin = false; sxqSpectre(); }); }
/** The spectrum, then each reception's band in its colour, its number in a disc at the top (the click's targets). */
function sxqSpectre() {
  const c = g('sx-qo-spectre'); if (!c || !c.clientWidth || g('sx-qo').classList.contains('vide')) return;
  const r = window.devicePixelRatio || 1, W = c.clientWidth, H = c.clientHeight;
  if (c.width !== Math.round(W * r) || c.height !== Math.round(H * r)) { c.width = Math.round(W * r); c.height = Math.round(H * r); }
  const x = c.getContext('2d'); x.setTransform(r, 0, 0, r, 0, 0);
  x.fillStyle = '#000'; x.fillRect(0, 0, W, H);
  const b = SXQ.b, t = SXQ.t, e = SXQ.ema, lo = (SXQ.pl === SXQ.pl ? SXQ.pl : -100) - 4, hi = lo + 44;
  if (e) {
    x.beginPath(); x.moveTo(0, H);
    for (let i = 0; i < e.length; i++) { const v = e[i], y = v === v ? H - Math.max(0, Math.min(1, (v - lo) / (hi - lo))) * (H - 16) : H; x.lineTo(i * W / Math.max(1, e.length - 1), y); }
    x.lineTo(W, H); x.closePath(); x.fillStyle = 'rgba(63,224,200,.22)'; x.fill(); x.strokeStyle = '#3FE0C8'; x.lineWidth = 1; x.stroke();
  }
  // The frequency every 100 kHz, discreetly.
  x.font = '10px sans-serif'; x.fillStyle = 'rgba(232,238,243,.55)'; x.textBaseline = 'bottom';
  for (let f = Math.ceil(b / 1e5) * 1e5; f <= t; f += 1e5) { const px = qaX(f, b, t, W); x.fillRect(Math.round(px), H - 4, 1, 4); x.fillText((f / 1e6).toFixed(1).replace('.', ','), Math.min(W - 40, px + 2), H - 1); }
  SXQ.boites = [];
  const l = SXQ.z && SXQ.z.zones ? SXQ.z.zones : [];
  for (const z of l) {
    const p = qzPlace(z.bas, z.haut, b, t, W); if (!p) continue;
    const col = qzCouleur(z.couleur, false), num = sxqNum(z);
    x.globalAlpha = num ? (z.enCours ? 0.42 : 0.26) : 0.14; x.fillStyle = col; x.fillRect(p[0], 0, Math.max(3, p[1] - p[0]), H);
    x.globalAlpha = 1; x.strokeStyle = col; x.lineWidth = z.principal ? 2 : 1; x.strokeRect(p[0] + .5, .5, Math.max(3, p[1] - p[0]) - 1, H - 1);
    if (!num) continue;
    const cx = (p[0] + p[1]) / 2, cy = 9;
    x.beginPath(); x.arc(cx, cy, 8, 0, 2 * Math.PI); x.fillStyle = col; x.fill(); x.strokeStyle = '#06131A'; x.stroke();
    x.fillStyle = '#06131A'; x.font = 'bold 11px sans-serif'; x.textAlign = 'center'; x.textBaseline = 'middle'; x.fillText(num, cx, cy + .5); x.textAlign = 'left';
    SXQ.boites.push({ x0: Math.min(p[0], cx - 9), x1: Math.max(p[1], cx + 9), z: z });
  }
}
/** A click on a mark: its card put forward (in view, outlined for a moment). Nothing else. */
function sxqClic(ev) {
  const c = g('sx-qo-spectre'), bb = c.getBoundingClientRect(), px = ev.clientX - bb.left;
  const k = SXQ.boites.filter(o => px >= o.x0 - 3 && px <= o.x1 + 3).sort((a, b) => (a.x1 - a.x0) - (b.x1 - b.x0))[0];
  if (!k) return;
  const el = sxqCarte(k.z); if (!el) return;
  el.classList.remove('sx-vise'); void el.offsetWidth; el.classList.add('sx-vise');
  try { el.scrollIntoView({ block: 'nearest', behavior: 'smooth' }); } catch (x) {}
  clearTimeout(el.sxVise); el.sxVise = setTimeout(() => el.classList.remove('sx-vise'), 3000);
}
document.addEventListener('DOMContentLoaded', function () {
  const c = g('sx-qo-spectre'); if (!c) return;
  c.addEventListener('click', sxqClic);
  c.addEventListener('mousemove', ev => {
    const bb = c.getBoundingClientRect(), px = ev.clientX - bb.left, k = SXQ.boites.find(o => px >= o.x0 - 3 && px <= o.x1 + 3);
    c.title = k ? qzMots(k.z).join(' · ') + ' — clic : voir sa carte' : '';
  });
  window.addEventListener('resize', () => sxqVue());
  document.addEventListener('visibilitychange', sxqTic);
  setInterval(sxqTic, 1000);
  sxqTic();
});
"""
}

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
 * The journal page's audio explorer ([PageJournal]): a pass's recording as a shape over its whole length
 * (min/max pairs worked out by the station, `/audio/explore`: the WAV itself never goes to the browser
 * for drawing), a playing cursor, a zoom that asks the station for a finer shape of the stretch looked at,
 * a click to go there, and the markers already known for the pass, in lanes under the shape.
 * Opened from the pass's list of recordings, in a dialog; the replay is paused while it plays.
 */
object PageJournalAudio {

    /** The keys the explorer's texts come from (added to the page's own list). */
    val CLES = listOf(
        "pj_ae_ouvrir", "pj_ae_titre", "pj_ae_aide", "pj_ae_charge", "pj_ae_echec", "pj_ae_aucun", "pj_ae_fermer",
        "pj_ae_lire", "pj_ae_pause", "pj_ae_plus", "pj_ae_moins", "pj_ae_tout", "pj_ae_gauche", "pj_ae_droite", "pj_ae_reperes",
        "pj_ae_k_aos", "pj_ae_k_tca", "pj_ae_k_los", "pj_ae_k_num", "pj_ae_k_ft", "pj_ae_k_phonie", "pj_ae_k_parole",
        "pj_ae_k_qso", "pj_ae_k_aprs", "pj_ae_k_sstv", "pj_ae_k_signet", "pj_ae_k_tx", "pj_ae_k_sperdu", "pj_ae_decoder_zone", "pj_ae_zone_lancee",
    )

    const val CSS = """
  /* The audio explorer: a dialog with the shape, its controls and the list of markers (only the list scrolls). */
  #dlgAudio { background:var(--carte); color:var(--clair); border:1px solid var(--bord); border-radius:12px; padding:12px 14px;
    width:min(1100px,96vw); max-height:92vh; box-sizing:border-box; }
  #dlgAudio[open] { display:flex; flex-direction:column; gap:6px; }
  #dlgAudio::backdrop { background:rgba(0,0,0,.6); }
  #dlgAudio .aeTete { display:flex; gap:8px; align-items:center; }
  #dlgAudio .aeTete b { flex:1; min-width:0; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  #dlgAudio .aeBarre { display:flex; gap:6px; flex-wrap:wrap; align-items:center; }
  #dlgAudio .aeTemps { font-family:ui-monospace,Consolas,monospace; color:var(--gris); font-size:12px; margin-left:auto; }
  #aeToile { width:100%; height:min(240px,34vh); display:block; background:#0A1118; border:1px solid var(--bord); border-radius:8px; touch-action:none; cursor:crosshair; }
  #aeInfo { font-size:12px; color:var(--gris); min-height:16px; }
  #aeListe { overflow:auto; min-height:60px; max-height:26vh; border:1px solid var(--bord); border-radius:8px; padding:2px 4px; }
  #aeListe .aeLigne { display:flex; gap:8px; align-items:center; padding:3px 4px; border-radius:6px; cursor:pointer; font-size:12px; }
  #aeListe .aeLigne:hover { background:#18232D; }
  #aeListe .aeLigne .h { font-family:ui-monospace,Consolas,monospace; color:var(--gris); }
  #aeListe .aeLigne .p { padding:0 7px; border-radius:9px; color:#06131A; font-weight:700; font-size:11px; }
  #aeListe .aeLigne .x { flex:1; min-width:0; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  @media (max-width:700px) { #dlgAudio { padding:8px; } #aeToile { height:30vh; } #aeListe { max-height:22vh; } }
"""

    const val JS = """
// ------------------------------------------------------------ the audio explorer (a recording's shape, markers, zoom, playing)
const AE_COUL = { aos:'#9AA7B4', tca:'#9AA7B4', los:'#9AA7B4', num:'#8B6CFF', ft:'#8B6CFF', phonie:'#3FE0C8', parole:'#3FE0C8',
  qso:'#FF4FA3', aprs:'#4C8DFF', sstv:'#FF8A1F', sperdu:'#FFB454', signet:'#B98CFF', tx:'#E5484D' };
// Lanes under the shape: 0 the flags (pass, contacts, pictures, frames), 1 the digital, 2 the voice, 3 the station's own transmissions.
const AE_VOIE = { aos:0, tca:0, los:0, qso:0, aprs:0, sstv:0, sperdu:0, signet:0, num:1, ft:1, phonie:2, parole:2, tx:3 };
let AE = null;
function aeOuvre(s) {
  if (joue) bascule();
  let d = g('dlgAudio');
  if (!d) {
    const lire = el('button', { class: 'primaire', id: 'aeLire', text: '▶ ' + T.ae_lire, onclick: () => aeBascule() });
    d = el('dialog', { id: 'dlgAudio' }, [
      el('div', { class: 'aeTete' }, [el('b', { id: 'aeTitre' }), el('button', { class: 'discret', text: '✕ ' + T.ae_fermer, onclick: () => d.close() })]),
      el('div', { class: 'aide', text: T.ae_aide }),
      el('div', { class: 'aeBarre' }, [lire,
        el('button', { text: '⟲', title: T.ae_gauche, onclick: () => aePan(-0.5) }), el('button', { text: '⟳', title: T.ae_droite, onclick: () => aePan(0.5) }),
        el('button', { text: '＋', title: T.ae_plus, onclick: () => aeZoom(0.5, null) }), el('button', { text: '－', title: T.ae_moins, onclick: () => aeZoom(2, null) }),
        el('button', { text: T.ae_tout, onclick: () => aeVue(0, AE.du) }), el('span', { class: 'aeTemps', id: 'aeTemps' })]),
      el('canvas', { id: 'aeToile' }), el('div', { id: 'aeInfo' }),
      el('div', { class: 'titre-bloc', text: T.ae_reperes }), el('div', { id: 'aeListe' }),
      el('audio', { id: 'aeSon', preload: 'auto' })]);
    document.body.appendChild(d);
    d.addEventListener('close', () => { g('aeSon').pause(); if (AE) AE.ferme = true; });
    aeBranche();
  }
  AE = { s, du: s.du > 0 ? s.du : 1, v0: 0, v1: 1, glob: null, det: null, marques: [], ferme: false, att: 0 };
  g('aeTitre').textContent = T.ae_titre + ' · ' + s.nom + ' · ' + hms(s.o) + ' · ' + duree(s.du);
  const a = g('aeSon'); a.pause(); a.src = url('/son', { id: P.id, n: s.n }); a.currentTime = 0;
  g('aeInfo').textContent = T.ae_charge; g('aeListe').textContent = '';
  d.showModal();
  aeCharge(0, s.du, 1600).then(r => {
    if (!r || !AE || AE.s !== s) { g('aeInfo').textContent = T.ae_echec; return; }
    AE.glob = r; AE.marques = r.marques; AE.v0 = 0; AE.v1 = s.du; g('aeInfo').textContent = '';
    aeListeMarques(); aeDessine(); aeBoucle();
  });
}
async function aeCharge(de, a, b) {
  try { const r = await (await fetch(url('/audio/explore', { id: P.id, n: AE.s.n, de: Math.round(de), a: Math.round(a), b: b }))).json(); return r.ok ? r : null; } catch (x) { return null; }
}
function aeLegende(k) { return T['ae_k_' + k] || k; }
function aeListeMarques() {
  const z = g('aeListe'); z.textContent = '';
  if (!AE.marques.length) { z.appendChild(el('p', { class: 'aide', text: T.ae_aucun })); return; }
  AE.marques.forEach(m => z.appendChild(el('div', { class: 'aeLigne', onclick: () => aeVa(m.de - AE.s.o) }, [
    el('span', { class: 'h', text: hms(m.de) }),
    el('span', { class: 'p', text: aeLegende(m.k), style: 'background:' + (AE_COUL[m.k] || '#9AA7B4') }),
    el('span', { class: 'x', text: m.l })].concat(m.k === 'sperdu' && window.SATME_PC ? [el('button', { class: 'discret', text: T.ae_decoder_zone, onclick: ev => { ev.stopPropagation(); aeDecodeZone(m, ev.target); } })] : []))));
}
// « Décoder cette zone en SSTV »: the decoder on the stretch of the recording (the picture joins the gallery).
async function aeDecodeZone(m, bt) {
  bt.disabled = true;
  let j = null; try { j = await lire('/sstv-zone', { id: P.id, n: AE.s.n, de: Math.round(m.de), a: Math.round(m.a) }); } catch (x) {}
  bt.textContent = j && j.ok ? T.ae_zone_lancee : (j && j.erreur) || T.echec;
  if (!(j && j.ok)) bt.disabled = false;
}
function aeVue(v0, v1) {
  const du = AE.du, min = Math.min(2000, du);
  if (v1 - v0 < min) { const c = (v0 + v1) / 2; v0 = c - min / 2; v1 = c + min / 2; }
  if (v0 < 0) { v1 -= v0; v0 = 0; } if (v1 > du) { v0 = Math.max(0, v0 - (v1 - du)); v1 = du; }
  AE.v0 = v0; AE.v1 = v1; aeDessine();
  // A finer shape of what is looked at, a moment after the last move (the whole one is kept for the first sight).
  clearTimeout(AE.att); const r = AE.s;
  if (v1 - v0 >= du * 0.98) { AE.det = null; return; }
  AE.att = setTimeout(async () => {
    const e = v1 - v0, de = Math.max(0, v0 - e / 2), a = Math.min(du, v1 + e / 2), w = g('aeToile').clientWidth || 600;
    const d = await aeCharge(de, a, Math.min(4000, Math.round(2 * w * (a - de) / e)));
    if (d && AE && AE.s === r) { AE.det = d; aeDessine(); }
  }, 250);
}
function aeZoom(f, centre) { const c = centre == null ? (AE.v0 + AE.v1) / 2 : centre, e = (AE.v1 - AE.v0) * f; aeVue(c - (c - AE.v0) * f, c - (c - AE.v0) * f + e); }
function aePan(f) { const e = AE.v1 - AE.v0; aeVue(AE.v0 + e * f, AE.v1 + e * f); }
function aeVa(ms) { const a = g('aeSon'); a.currentTime = Math.max(0, Math.min(AE.du, ms)) / 1000; const e = AE.v1 - AE.v0; if (ms < AE.v0 || ms > AE.v1) aeVue(ms - e / 2, ms + e / 2); else aeDessine(); }
function aeBascule() { const a = g('aeSon'); if (a.paused) a.play().catch(() => {}); else a.pause(); }
function aeBoucle() {
  if (!AE || AE.ferme) return;
  const a = g('aeSon'), l = g('aeLire'), t = a.currentTime * 1000;
  l.textContent = (a.paused ? '▶ ' + T.ae_lire : '⏸ ' + T.ae_pause);
  // Playing past the right edge: the view follows.
  if (!a.paused && t > AE.v1 - 0.02 * (AE.v1 - AE.v0) && AE.v1 < AE.du) aePan(0.9);
  else aeDessine();
  requestAnimationFrame(aeBoucle);
}
function aeBranche() {
  const c = g('aeToile'); let bouton = null, dep = null;
  const tAt = ev => { const r = c.getBoundingClientRect(); return AE.v0 + (ev.clientX - r.left) / r.width * (AE.v1 - AE.v0); };
  c.addEventListener('wheel', ev => { if (!AE || !AE.glob) return; ev.preventDefault(); aeZoom(ev.deltaY < 0 ? 0.7 : 1 / 0.7, tAt(ev)); }, { passive: false });
  c.addEventListener('pointerdown', ev => { if (!AE || !AE.glob) return; c.setPointerCapture(ev.pointerId); bouton = { x: ev.clientX, v0: AE.v0, v1: AE.v1, deplace: false }; });
  c.addEventListener('pointermove', ev => {
    if (!AE || !AE.glob) return;
    if (bouton) {
      const r = c.getBoundingClientRect(), dx = ev.clientX - bouton.x;
      if (Math.abs(dx) > 5) bouton.deplace = true;
      if (bouton.deplace) { const e = bouton.v1 - bouton.v0, d = -dx / r.width * e; aeVue(bouton.v0 + d, bouton.v1 + d); }
      return;
    }
    const t = tAt(ev), pres = AE.marques.filter(m => m.de - AE.s.o - 1500 * (AE.v1 - AE.v0) / 20000 <= t && m.a - AE.s.o + 1500 * (AE.v1 - AE.v0) / 20000 >= t).slice(0, 3);
    g('aeInfo').textContent = mmss(t) + (pres.length ? ' · ' + pres.map(m => aeLegende(m.k) + (m.l ? ' ' + m.l : '')).join(' · ') : '');
  });
  c.addEventListener('pointerup', ev => { if (bouton && !bouton.deplace && AE && AE.glob) aeVa(tAt(ev)); bouton = null; });
  c.addEventListener('pointercancel', () => { bouton = null; });
  window.addEventListener('resize', () => { if (AE && !AE.ferme) aeDessine(); });
}
function aeDessine() {
  const c = g('aeToile'); if (!c || !AE || !AE.glob) return;
  const dpr = window.devicePixelRatio || 1, W = c.clientWidth, H = c.clientHeight;
  if (!W || !H) return;
  if (c.width !== Math.round(W * dpr) || c.height !== Math.round(H * dpr)) { c.width = Math.round(W * dpr); c.height = Math.round(H * dpr); }
  const x = c.getContext('2d'); x.setTransform(dpr, 0, 0, dpr, 0, 0); x.clearRect(0, 0, W, H);
  const bas = 18, voie = 11, nv = 4, hOnde = H - bas - voie * nv - 4, mid = hOnde / 2, v0 = AE.v0, e = AE.v1 - AE.v0, px = t => (t - v0) / e * W;
  // Time scale: a tick at a round step.
  const pas = [100, 200, 500, 1000, 2000, 5000, 10000, 15000, 30000, 60000, 120000, 300000, 600000].find(p => e / p <= W / 70) || 600000;
  x.font = '10px system-ui,sans-serif'; x.textBaseline = 'alphabetic'; x.fillStyle = '#9AA7B4'; x.strokeStyle = 'rgba(154,167,180,.18)'; x.lineWidth = 1;
  for (let t = Math.ceil(v0 / pas) * pas; t <= AE.v1; t += pas) { const X = Math.round(px(t)) + .5; x.beginPath(); x.moveTo(X, 0); x.lineTo(X, hOnde + voie * nv + 2); x.stroke(); x.fillText(pas < 1000 ? (t / 1000).toFixed(1) + 's' : mmss(t), X + 3, H - 5); }
  // The shape: the finer one when it covers the view, else the whole one.
  const f = AE.det && AE.det.de <= v0 && AE.det.a >= AE.v1 ? AE.det : AE.glob, nb = f.min.length, larg = (f.a - f.de) / nb;
  x.fillStyle = '#3FE0C8';
  for (let i = 0; i < W; i++) {
    const t0 = v0 + i / W * e, t1 = v0 + (i + 1) / W * e;
    let b0 = Math.floor((t0 - f.de) / larg), b1 = Math.max(b0, Math.ceil((t1 - f.de) / larg) - 1);
    if (b1 < 0 || b0 >= nb) continue; b0 = Math.max(0, b0); b1 = Math.min(nb - 1, b1);
    let lo = 127, hi = -128; for (let b = b0; b <= b1; b++) { if (f.min[b] < lo) lo = f.min[b]; if (f.max[b] > hi) hi = f.max[b]; }
    const y0 = mid - hi / 128 * mid, y1 = mid - lo / 128 * mid; x.fillRect(i, y0, 1, Math.max(1, y1 - y0));
  }
  x.fillStyle = 'rgba(154,167,180,.35)'; x.fillRect(0, Math.round(mid), W, 1);
  // The markers: ranges as bars in their lane, instants as a flag (the pass's own ones also cross the shape).
  const o = AE.s.o;
  AE.marques.forEach(m => {
    const a = px(m.de - o), b = px(m.a - o), v = AE_VOIE[m.k] != null ? AE_VOIE[m.k] : 0, Y = hOnde + 2 + v * voie;
    if (b < 0 || a > W) return;
    x.fillStyle = AE_COUL[m.k] || '#9AA7B4';
    if (b - a > 2) { x.globalAlpha = .75; x.fillRect(a, Y, b - a, voie - 3); x.globalAlpha = 1; }
    else { x.fillRect(Math.round(a) - 1, Y, 2, voie - 1); if (v === 0) { x.globalAlpha = .45; x.fillRect(Math.round(a), 0, 1, hOnde); x.globalAlpha = 1; } }
  });
  // The playing cursor.
  const t = g('aeSon').currentTime * 1000, X = px(t);
  if (X >= 0 && X <= W) { x.fillStyle = '#FFB454'; x.fillRect(Math.round(X) - 1, 0, 2, hOnde + voie * nv + 2); }
  g('aeTemps').textContent = mmss(t) + ' / ' + mmss(AE.du) + ' · ' + hms(o + t) + ' · ' + (e >= 1000 ? (e / 1000).toFixed(e < 10000 ? 1 : 0) + ' s' : Math.round(e) + ' ms');
}
"""
}

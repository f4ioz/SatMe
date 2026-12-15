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
 * The APRS tab's « Passage » pane: a satellite pass as heard, summed up on
 * a card (stations, squares, the farthest, a radar of who was where), and
 * the same as a picture to share. Drawn in the page from what the map
 * already has (api/aprs/stations). Plain strings, no dollar sign.
 */
object AprsPassageJs {

    const val CSS = """
  .fpa-tete { border-radius:var(--r3, 12px); padding:10px 14px; color:#fff; background:linear-gradient(120deg, #0E7C86 0%, #2B5BD7 55%, #7A4BD9 100%); box-shadow:0 6px 18px rgba(30,60,160,.28); display:flex; flex-wrap:wrap; align-items:center; gap:4px 10px; }
  .fpa-tete b { font-size:19px; font-weight:900; text-shadow:0 2px 6px rgba(0,0,0,.3); }
  .fpa-tete select { margin-left:auto; max-width:180px; background:rgba(255,255,255,.16); color:#fff; border-color:rgba(255,255,255,.4); border-radius:999px; padding:2px 8px; }
  .fpa-tete select option { color:#10151b; }
  .fpa-tete span { flex-basis:100%; font-size:var(--fs-s); opacity:.92; }
  .fpa-tuiles { display:grid; grid-template-columns:repeat(4, minmax(0,1fr)); gap:6px; margin:8px 0; }
  .fpa-tuile { border-radius:var(--r2, 8px); padding:6px 8px; background:var(--s1); border:1px solid var(--ligne); border-top:3px solid var(--c); min-width:0; }
  .fpa-tuile b { display:block; font-size:17px; line-height:1.1; color:var(--c); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .fpa-tuile span { font-size:var(--fs-xs); color:var(--texte-2); text-transform:uppercase; letter-spacing:.04em; }
  .fpa-corps { display:grid; grid-template-columns:150px minmax(0,1fr); gap:8px; align-items:start; }
  #fpa-radar { width:150px; height:150px; display:block; }
  .fpa-st { display:flex; flex-wrap:wrap; gap:4px; align-content:flex-start; }
  .fpa-st span { padding:1px 8px; border-radius:999px; font-size:var(--fs-s); background:var(--s1); border:1px solid var(--ligne); white-space:nowrap; }
  .fpa-st span i { font-style:normal; color:var(--sat); margin-left:4px; }
  .fpa-actions { display:flex; gap:6px; align-items:center; margin:8px 0 14px; }
  .fpa-actions .fpa-img { padding:5px 16px; border-radius:999px; font-weight:800; border:0; color:#fff; background:linear-gradient(120deg, #0E7C86, #2B5BD7); }
  .fpa-vide { font-size:var(--fs-s); color:var(--texte-2); padding:10px 2px; }
"""

    const val HTML = """
  <div class="fpa-tete"><b id="fpa-titre">Fiche de passage</b><select id="fpa-choix" aria-label="Quel passage" onchange="fpaPasse = +this.value; fpaVu = ''; fpaRend()"></select><span id="fpa-sous"></span></div>
  <div id="fpa-fiche" hidden>
    <div class="fpa-tuiles">
      <div class="fpa-tuile" style="--c:#3FE0C8"><b id="fpa-n-st">0</b><span>stations</span></div>
      <div class="fpa-tuile" style="--c:#FFD166"><b id="fpa-n-ca">0</b><span>carrés</span></div>
      <div class="fpa-tuile" style="--c:#FF7AB6"><b id="fpa-n-km">—</b><span id="fpa-n-km-s">plus loin</span></div>
      <div class="fpa-tuile" style="--c:#6F8CFF"><b id="fpa-n-pq">0</b><span>trames</span></div>
    </div>
    <div class="fpa-corps"><canvas id="fpa-radar" width="300" height="300" aria-label="Où étaient les stations entendues : azimut et distance depuis ma station"></canvas><div class="fpa-st" id="fpa-st"></div></div>
    <div class="fpa-actions"><button type="button" class="fpa-img" onclick="fpaImage()" title="La fiche de ce passage en image (PNG 1200 × 675), à partager">Image à partager</button><span class="petit" id="fpa-info"></span></div>
  </div>
  <div class="fpa-vide" id="fpa-vide">Aucun passage entendu sur la période affichée. Après un passage de l’ISS (ou d’un autre satellite APRS), sa fiche vient ici : stations, carrés, plus longue distance.</div>
"""

    const val CODE = """
// « Passage »: a pass as heard, from what the map has (AQ: its stations and its passes).
let fpaPasse = 0, fpaVu = '';
function fpaDonnees() {
  const P = (typeof AQ !== 'undefined' && AQ && AQ.passages) || [];
  if (!P.length) return null;
  const p = P[Math.min(fpaPasse, P.length - 1)];
  const st = p.stations.map(c => AQ.stations.find(s => s.id === c) || AQ.stations.find(s => s.call === c) || { id: c, call: c }).filter(s => !s.moi);
  st.sort((a, b) => (b.km == null ? -1 : b.km) - (a.km == null ? -1 : a.km));
  const carres = Array.from(new Set(st.map(s => (s.loc || '').slice(0, 4).toUpperCase()).filter(Boolean)));
  return { P, p, st, carres, loin: st.find(s => s.km != null) || null };
}
function fpaQuand(p) { const d = new Date(p.debut); return d.toLocaleDateString([], { day: 'numeric', month: 'long' }) + ' · ' + hm(p.debut) + (p.fin - p.debut > 30000 ? ' – ' + hm(p.fin) : ''); }
// The radar: north up, my station at the centre, a ring every third of the farthest distance.
function fpaRadar(c, st, taille, clair) {
  const x = c.getContext('2d'), R = taille / 2 - 16, cx = taille / 2, cy = taille / 2;
  const max = Math.max(500, ...st.map(s => s.km || 0)), ech = Math.ceil(max / 300) * 300;
  x.clearRect(0, 0, taille, taille);
  x.lineWidth = Math.max(1, taille / 300); x.strokeStyle = clair ? 'rgba(255,255,255,.28)' : 'rgba(154,167,180,.35)'; x.fillStyle = clair ? 'rgba(255,255,255,.75)' : '#9AA7B4';
  x.font = '600 ' + Math.round(taille / 27) + 'px system-ui, sans-serif'; x.textAlign = 'center'; x.textBaseline = 'middle';
  for (let i = 1; i <= 3; i++) { x.beginPath(); x.arc(cx, cy, R * i / 3, 0, 2 * Math.PI); x.stroke(); }
  x.beginPath(); x.moveTo(cx, cy - R); x.lineTo(cx, cy + R); x.moveTo(cx - R, cy); x.lineTo(cx + R, cy); x.stroke();
  x.fillText('N', cx, cy - R - taille / 40 - 2); x.fillText(ech + ' km', cx + R * 0.72, cy + R * 0.82);
  x.fillStyle = '#3FE0C8'; x.beginPath(); x.arc(cx, cy, taille / 60, 0, 2 * Math.PI); x.fill();
  st.forEach(s => {
    if (s.km == null || s.az == null) return;
    const r = R * Math.min(1, s.km / ech), a = s.az * Math.PI / 180, px = cx + r * Math.sin(a), py = cy - r * Math.cos(a);
    x.fillStyle = '#FFD166'; x.shadowColor = '#FFD166'; x.shadowBlur = taille / 30; x.beginPath(); x.arc(px, py, taille / 50, 0, 2 * Math.PI); x.fill(); x.shadowBlur = 0;
  });
}
function fpaRend() {
  if (!ouverte('aprs') || !g('aq-p-passe') || g('aq-p-passe').hidden) return;
  const d = fpaDonnees();
  g('fpa-fiche').hidden = !d; g('fpa-vide').hidden = !!d; g('fpa-choix').hidden = !d || d.P.length < 2;
  if (!d) { txt('fpa-titre', 'Fiche de passage'); txt('fpa-sous', ''); return; }
  const cle = JSON.stringify([fpaPasse, d.P.length, d.p.debut, d.p.fin, d.p.n, d.st.map(s => [s.id, s.km])]);
  if (cle === fpaVu) return;
  fpaVu = cle;
  const ch = g('fpa-choix');
  ch.innerHTML = d.P.slice(0, 20).map((p, i) => '<option value="' + i + '">' + esc(p.sat) + ' · ' + new Date(p.debut).toLocaleDateString([], { day: '2-digit', month: '2-digit' }) + ' ' + hm(p.debut) + '</option>').join('');
  ch.value = String(Math.min(fpaPasse, d.P.length - 1));
  txt('fpa-titre', 'APRS par ' + d.p.sat); txt('fpa-sous', fpaQuand(d.p));
  txt('fpa-n-st', String(d.st.length)); txt('fpa-n-ca', String(d.carres.length)); txt('fpa-n-pq', String(d.p.n));
  txt('fpa-n-km', d.loin ? Math.round(d.loin.km) + ' km' : '—'); txt('fpa-n-km-s', d.loin ? 'plus loin : ' + d.loin.call : 'plus loin');
  g('fpa-st').innerHTML = d.st.map(s => '<span title="' + escA((s.loc || 'position inconnue') + (s.com ? ' · ' + s.com : '')) + '">' + esc(s.call) + (s.km != null ? '<i>' + Math.round(s.km) + ' km</i>' : '') + '</span>').join('') || '<span>la balise du satellite seulement</span>';
  fpaRadar(g('fpa-radar'), d.st, 300, false);
  txt('fpa-info', d.carres.length ? d.carres.slice(0, 8).join(' ') + (d.carres.length > 8 ? ' …' : '') : '');
}
setInterval(fpaRend, 2000);
// The same as a picture: 1200 × 675, drawn here, saved by the browser.
function fpaImage() {
  const d = fpaDonnees(); if (!d) return;
  const W = 1200, H = 675, c = document.createElement('canvas'); c.width = W; c.height = H;
  const x = c.getContext('2d');
  const f = x.createLinearGradient(0, 0, W, H); f.addColorStop(0, '#0B2B3A'); f.addColorStop(.55, '#1B2C6B'); f.addColorStop(1, '#4A2A7A');
  x.fillStyle = f; x.fillRect(0, 0, W, H);
  const b = x.createLinearGradient(0, 0, W, 0); b.addColorStop(0, '#0E7C86'); b.addColorStop(.55, '#2B5BD7'); b.addColorStop(1, '#7A4BD9');
  x.fillStyle = b; x.fillRect(0, 0, W, 118);
  x.fillStyle = '#fff'; x.textBaseline = 'alphabetic'; x.textAlign = 'left';
  x.font = '900 54px system-ui, sans-serif'; x.fillText('APRS par ' + d.p.sat, 40, 66);
  x.font = '600 26px system-ui, sans-serif'; x.fillText(fpaQuand(d.p) + ' (heure locale)', 42, 102);
  const moi = AQ.moi;
  if (moi) { x.textAlign = 'right'; x.font = '900 40px system-ui, sans-serif'; x.fillText(moi.call, W - 40, 62); x.font = '600 24px system-ui, sans-serif'; x.fillText((moi.loc || '').slice(0, 6), W - 40, 98); }
  const tuiles = [[String(d.st.length), 'stations', '#3FE0C8'], [String(d.carres.length), 'carrés', '#FFD166'], [d.loin ? Math.round(d.loin.km) + ' km' : '—', d.loin ? 'plus loin : ' + d.loin.call : 'plus loin', '#FF7AB6'], [String(d.p.n), 'trames', '#6F8CFF']];
  tuiles.forEach((t, i) => {
    const tx = 40 + (i % 2) * 250, ty = 150 + Math.floor(i / 2) * 140;
    x.fillStyle = 'rgba(255,255,255,.08)'; x.beginPath(); x.roundRect(tx, ty, 232, 122, 16); x.fill();
    x.fillStyle = t[2]; x.fillRect(tx, ty, 232, 6);
    x.textAlign = 'left'; x.font = '900 50px system-ui, sans-serif'; x.fillText(t[0], tx + 16, ty + 68);
    x.fillStyle = 'rgba(255,255,255,.8)'; x.font = '600 19px system-ui, sans-serif'; x.fillText(t[1].toUpperCase().slice(0, 21), tx + 16, ty + 102);
  });
  const r = document.createElement('canvas'); r.width = 380; r.height = 380; fpaRadar(r, d.st, 380, true); x.drawImage(r, 545, 140);
  x.textAlign = 'left';
  d.st.slice(0, 13).forEach((s, i) => {
    const ly = 172 + i * 33;
    x.fillStyle = '#fff'; x.font = '800 24px system-ui, sans-serif'; x.fillText(s.call, 950, ly);
    x.fillStyle = '#FFD166'; x.font = '600 20px system-ui, sans-serif'; x.textAlign = 'right'; x.fillText(s.km != null ? Math.round(s.km) + ' km' : (s.loc || '').slice(0, 4), W - 40, ly); x.textAlign = 'left';
  });
  if (d.st.length > 13) { x.fillStyle = 'rgba(255,255,255,.7)'; x.font = '600 20px system-ui, sans-serif'; x.fillText('+ ' + (d.st.length - 13) + ' autres', 950, 172 + 13 * 33); }
  x.fillStyle = 'rgba(255,255,255,.75)'; x.font = '600 20px system-ui, sans-serif';
  x.fillText(d.carres.slice(0, 22).join('  '), 40, 470, 480);
  x.fillStyle = 'rgba(255,255,255,.55)'; x.font = '600 18px system-ui, sans-serif'; x.fillText('Reçu et décodé avec SatMe', 40, H - 28);
  c.toBlob(bl => { const a = document.createElement('a'); a.href = URL.createObjectURL(bl);
    a.download = 'aprs-' + String(d.p.sat).replace(/[^A-Za-z0-9-]/g, '') + '-' + new Date(d.p.debut).toISOString().slice(0, 16).replace(/[:T]/g, '-') + '.png';
    document.body.appendChild(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 5000); }, 'image/png');
}
"""
}

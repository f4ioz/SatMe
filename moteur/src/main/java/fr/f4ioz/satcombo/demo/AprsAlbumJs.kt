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
 * The APRS tab's « Album d'aventures » (panel « Trophées »): the records,
 * the passport of the countries heard through a satellite, the passes as
 * pages. `api/aprs/album`; read only.
 */
object AprsAlbumJs {

    const val CSS = """
  #alb-carte { flex:none; margin:0 0 10px; padding:8px 10px; }
  .alb-tete { border-radius:var(--r3, 12px); padding:10px 14px; color:#fff; background:linear-gradient(120deg, #2B5BD7 0%, #8B5CF6 50%, #F0508C 100%); box-shadow:0 6px 18px rgba(90,70,200,.3); }
  .alb-tete b { font-size:19px; font-weight:900; text-shadow:0 2px 6px rgba(0,0,0,.3); display:block; }
  .alb-tete span { font-size:var(--fs-s); opacity:.95; }
  .alb-rec { display:grid; grid-template-columns:repeat(3, minmax(0,1fr)); gap:6px; margin:8px 0; }
  .alb-rec div { border-radius:var(--r2, 8px); padding:6px 8px; background:var(--s1); border:1px solid var(--ligne); border-top:3px solid var(--c); min-width:0; }
  .alb-rec b { display:block; font-size:18px; line-height:1.1; color:var(--texte); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .alb-rec span { font-size:var(--fs-xs); color:var(--texte-2); text-transform:uppercase; letter-spacing:.04em; display:block; }
  .alb-rec i { font-style:normal; font-size:var(--fs-xs); color:var(--texte-2); display:block; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .alb-t { font-weight:800; margin:8px 0 5px; }
  .alb-t small { font-weight:500; color:var(--texte-2); margin-left:6px; }
  .alb-pass { display:flex; flex-wrap:wrap; gap:6px; }
  .alb-tampon { width:86px; padding:6px 4px 5px; text-align:center; border:2px dashed var(--c, #8B5CF6); border-radius:10px; background:var(--s1); transform:rotate(var(--r, 0deg)); }
  .alb-tampon .alb-d { font-size:26px; line-height:1.1; }
  .alb-tampon b { display:block; font-size:var(--fs-xs); line-height:1.15; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .alb-tampon i { font-style:normal; display:block; font-size:10px; color:var(--texte-2); }
  .alb-pages { display:flex; flex-direction:column; gap:5px; }
  .alb-page { display:grid; grid-template-columns:auto minmax(0,1fr) auto; gap:2px 10px; align-items:baseline; padding:5px 9px; border:1px solid var(--ligne); border-left:4px solid var(--c, #6F8CFF); border-radius:var(--r2, 8px); background:var(--s1); }
  .alb-page .alb-q { font-weight:700; font-variant-numeric:tabular-nums; white-space:nowrap; }
  .alb-page .alb-et { color:#FFD166; letter-spacing:1px; white-space:nowrap; }
  .alb-page .alb-s { grid-column:1 / -1; font-size:var(--fs-s); color:var(--texte-2); overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
  .alb-vide { font-size:var(--fs-s); color:var(--texte-2); padding:8px 2px; }
"""

    const val HTML = """
  <div class="carte" id="alb-carte">
    <div class="alb-tete"><b>📖 Album d’aventures</b><span id="alb-sous">Tes passages entendus, tes records et ton passeport.</span></div>
    <div id="alb-corps"><div class="alb-vide">Lecture…</div></div>
  </div>
"""

    const val CODE = """
// ------------------------------------------------------------------ « Album d'aventures » (api/aprs/album): read only
let ALB = null, albVu = 0, albCle = '';
function albDate(t, heure) { const d = new Date(t), p = n => String(n).padStart(2, '0'); return p(d.getDate()) + '/' + p(d.getMonth() + 1) + (heure ? ' ' + p(d.getHours()) + ':' + p(d.getMinutes()) : '/' + String(d.getFullYear()).slice(2)); }
// A two-letter country code as its flag (two regional indicator letters); anything else as it is.
function albDrapeau(c) { return c && c.length === 2 && /[A-Za-z]{2}/.test(c) ? String.fromCodePoint(127397 + c.toUpperCase().charCodeAt(0), 127397 + c.toUpperCase().charCodeAt(1)) : c ? esc(c) : '🏳'; }
function albRend() {
  const C = g('alb-corps'); if (!C || !ALB) return;
  const cle = JSON.stringify(ALB); if (cle === albCle) return; albCle = cle;
  txt('alb-sous', ALB.passages ? ALB.passages + ' passage' + (ALB.passages > 1 ? 's' : '') + ' · ' + ALB.stations + ' stations · ' + ALB.carres + ' carrés · ★ ' + ALB.etoiles : 'Tes passages entendus, tes records et ton passeport.');
  if (!ALB.passages) { C.innerHTML = '<div class="alb-vide">L’album est vide pour l’instant : il se remplit au premier passage où ta station entend quelqu’un par satellite.</div>'; return; }
  const n = x => Number(x).toLocaleString('fr-FR');
  const rec = (c, r, titre, val, sous) => '<div style="--c:' + c + '"><span>' + titre + '</span><b>' + (r ? val : '—') + '</b><i>' + (r ? sous : '') + '</i></div>';
  const coul = ['#3FE0C8', '#FFD166', '#FF7AB6', '#6F8CFF', '#5BD68A', '#FFB454', '#C79BFF'];
  C.innerHTML = '<div class="alb-rec">' +
    rec('#FF7AB6', ALB.loin, 'Plus loin', ALB.loin ? n(ALB.loin.v) + ' km' : '', ALB.loin ? esc(ALB.loin.qui) + ' · ' + albDate(ALB.loin.t) : '') +
    rec('#FFB454', ALB.salle, 'Plus de stations', ALB.salle ? ALB.salle.v + ' stations' : '', ALB.salle ? 'en un passage · ' + albDate(ALB.salle.t) : '') +
    rec('#3FE0C8', ALB.carresPasse, 'Plus de carrés', ALB.carresPasse ? ALB.carresPasse.v + ' carrés' : '', ALB.carresPasse ? 'en un passage · ' + albDate(ALB.carresPasse.t) : '') + '</div>' +
    '<div class="alb-t">🛂 Passeport<small>' + ALB.tampons.length + ' pays entendu' + (ALB.tampons.length > 1 ? 's' : '') + ' par satellite</small></div>' +
    '<div class="alb-pass">' + ALB.tampons.map((t, i) => '<div class="alb-tampon" style="--c:' + coul[i % coul.length] + ';--r:' + ((i * 37) % 7 - 3) + 'deg" title="' + escA(t.pays + ' : première fois le ' + albDate(t.t) + ' avec ' + t.station + ' · ' + t.n + ' station' + (t.n > 1 ? 's' : '')) + '">' +
      '<div class="alb-d">' + albDrapeau(t.drapeau) + '</div><b>' + esc(t.pays) + '</b><i>' + albDate(t.t) + '</i></div>').join('') + (ALB.tampons.length ? '' : '<span class="alb-vide">Un tampon par pays, au premier indicatif reconnu.</span>') + '</div>' +
    '<div class="alb-t">Les pages<small>les passages où quelqu’un a été entendu, le plus récent d’abord</small></div>' +
    '<div class="alb-pages">' + ALB.pages.map((p, i) => '<div class="alb-page" style="--c:' + coul[i % coul.length] + '"><span class="alb-q">' + albDate(p.debut, true) + '</span><span><b>' + esc(p.sat) + '</b> · ' + p.n + ' station' + (p.n > 1 ? 's' : '') +
      (p.carres ? ' · ' + p.carres + ' carré' + (p.carres > 1 ? 's' : '') : '') + (p.km != null ? ' · ' + n(p.km) + ' km' : '') + '</span><span class="alb-et" title="' + p.etoiles + ' défi' + (p.etoiles > 1 ? 's' : '') + ' sur 3">' + '★'.repeat(p.etoiles) + '☆'.repeat(3 - p.etoiles) + '</span>' +
      '<span class="alb-s">' + esc(p.stations.join(' · ')) + (p.n > p.stations.length ? ' …' : '') + '</span></div>').join('') + '</div>';
}
async function albCharge() {
  albVu = Date.now();
  try { const j = await (await fetch('api/aprs/album')).json(); if (j && j.pages) { ALB = j; albRend(); } } catch (x) {}
}
setTimeout(() => { const p = g('aq-p-tr'), c = g('alb-carte'); if (p && c) p.insertBefore(c, p.firstChild); }, 0);
setInterval(() => { if (typeof ouverte === 'function' && ouverte('aprs') && g('aq-p-tr') && !g('aq-p-tr').hidden && Date.now() - albVu > 60000) albCharge(); }, 1500);
"""
}

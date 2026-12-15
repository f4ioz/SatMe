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
 * The APRS tab's « Défis du passage » card (panel « Passage »): the three
 * goals of the ISS's next pass, filling as the frames come, the last pass
 * heard and the tally. `api/aprs/defis`; a game on the reception, nothing
 * is sent.
 */
object AprsDefisJs {

    const val CSS = """
  .dfp { margin-bottom:12px; }
  .dfp-tete { border-radius:var(--r3, 12px); padding:10px 14px; color:#fff; background:linear-gradient(120deg, #FF8A3D 0%, #F0508C 55%, #8B5CF6 100%); box-shadow:0 6px 18px rgba(200,70,120,.3); display:flex; flex-wrap:wrap; align-items:center; gap:8px; }
  .dfp-tete b { font-size:19px; font-weight:900; text-shadow:0 2px 6px rgba(0,0,0,.3); }
  .dfp-tete .dfp-score { margin-left:auto; font-weight:800; background:rgba(255,255,255,.2); border-radius:999px; padding:2px 12px; white-space:nowrap; }
  .dfp-tete span.dfp-sous { flex-basis:100%; font-size:var(--fs-s); opacity:.95; }
  .dfp-l { display:grid; grid-template-columns:repeat(3, minmax(0,1fr)); gap:6px; margin:8px 0; }
  .dfp-d { position:relative; border-radius:var(--r2, 8px); padding:8px 9px 9px; background:var(--s1); border:1px solid var(--ligne); border-top:3px solid var(--c); min-width:0; display:flex; flex-direction:column; gap:3px; }
  .dfp-d .dfp-i { font-size:22px; line-height:1; }
  .dfp-d b { font-size:14px; line-height:1.15; }
  .dfp-d .dfp-t { font-size:var(--fs-xs); color:var(--texte-2); line-height:1.25; flex:1; }
  .dfp-d .dfp-b { height:7px; border-radius:999px; background:var(--creux); overflow:hidden; }
  .dfp-d .dfp-b i { display:block; height:100%; border-radius:999px; background:var(--c); transition:width .6s ease; }
  .dfp-d .dfp-v { font-size:var(--fs-s); font-weight:700; font-variant-numeric:tabular-nums; }
  .dfp-d .dfp-e { font-size:var(--fs-xs); color:var(--texte-2); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; min-height:1.2em; }
  .dfp-d .dfp-s { position:absolute; top:5px; right:7px; font-size:20px; color:var(--ligne-forte); }
  .dfp-d.fait { background:linear-gradient(180deg, color-mix(in srgb, var(--c) 16%, var(--s1)), var(--s1)); border-color:var(--c); }
  .dfp-d.fait .dfp-s { color:#FFD166; text-shadow:0 0 10px rgba(255,209,102,.7); }
  .dfp-d.gagne { animation:dfp-pop .9s ease; }
  @keyframes dfp-pop { 0% { transform:scale(1); } 30% { transform:scale(1.07) rotate(-1deg); box-shadow:0 0 0 4px color-mix(in srgb, var(--c) 45%, transparent); } 100% { transform:scale(1); } }
  @media (prefers-reduced-motion: reduce) { .dfp-d.gagne { animation:none; } .dfp-d .dfp-b i { transition:none; } }
  .dfp-CARRE { --c:#3FE0C8; } .dfp-NOUVELLE { --c:#6F8CFF; } .dfp-PAYS { --c:#5BD68A; } .dfp-LOIN { --c:#FF7AB6; } .dfp-NOMBRE { --c:#FFB454; } .dfp-BALISE { --c:#FFD166; } .dfp-MESSAGE { --c:#C79BFF; } .dfp-ECHO { --c:#7FD6E0; }
  .dfp-qui { border:1px solid var(--ligne); border-radius:var(--r2, 8px); background:var(--s1); padding:7px 9px; margin-bottom:8px; }
  .dfp-qui > b { display:block; margin-bottom:5px; }
  .dfp-qui > b small { font-weight:500; color:var(--texte-2); margin-left:6px; }
  .dfp-qui .dfp-q { display:flex; flex-wrap:wrap; gap:5px; }
  .dfp-qui button { padding:2px 10px; border-radius:999px; font-size:var(--fs-s); border:1px solid var(--ligne-forte); background:var(--s2); color:var(--texte); display:inline-flex; gap:6px; align-items:baseline; }
  .dfp-qui button.cote { border-color:#F0508C; box-shadow:0 0 0 1px rgba(240,80,140,.35) inset; font-weight:700; }
  .dfp-qui button i { font-style:normal; font-size:var(--fs-xs); color:var(--texte-2); font-weight:500; }
  .dfp-dern { font-size:var(--fs-s); color:var(--texte-2); margin:2px 0 4px; display:flex; flex-wrap:wrap; gap:6px; align-items:center; }
  .dfp-dern b { color:var(--texte); }
  .dfp-dern .dfp-et { color:#FFD166; letter-spacing:2px; font-size:15px; }
  .dfp-r { display:flex; flex-wrap:wrap; gap:4px; margin-bottom:6px; }
  .dfp-r span { font-size:var(--fs-s); padding:1px 9px; border-radius:999px; border:1px solid var(--ligne); background:var(--s1); white-space:nowrap; }
  .dfp-r span.fait { border-color:var(--c); color:var(--texte); } .dfp-r span:not(.fait) { color:var(--texte-3); }
  @media (max-width: 520px) { .dfp-l { grid-template-columns:1fr; } }
"""

    const val HTML = """
  <div class="dfp" id="dfp">
    <div class="dfp-tete"><b>🎯 Défis du passage</b><span class="dfp-score" id="dfp-score" title="Les défis réussis sur les passages entendus, trente jours"></span><span class="dfp-sous" id="dfp-sous">Trois défis à chaque passage de l’ISS.</span></div>
    <div class="dfp-l" id="dfp-l"></div>
    <div class="dfp-qui" id="dfp-qui" hidden></div>
    <div class="dfp-dern" id="dfp-dern" hidden></div>
    <div class="dfp-r" id="dfp-r" hidden></div>
    <div class="petit aide">Trois défis tirés de ce que ta station a déjà entendu par satellite (trente jours) : ils changent à chaque passage. C’est un jeu sur la réception : cette carte n’émet rien.</div>
  </div>
"""

    const val CODE = """
// ------------------------------------------------------------------ « Défis du passage » (api/aprs/defis): read only
let DFP = null, dfpVu = 0, dfpFaits = '';
const DFP_I = { CARRE: '🗺️', NOUVELLE: '👋', PAYS: '🌍', LOIN: '🚀', NOMBRE: '👥', BALISE: '🛰️', MESSAGE: '💬', ECHO: '🔁' };
function dfpVal(d) { const n = x => x.toLocaleString('fr-FR'); return d.sorte === 'LOIN' ? n(d.valeur) + ' / ' + n(d.objectif) + ' km' : d.objectif === 1 ? (d.fait ? 'réussi' : 'à faire') : Math.min(d.valeur, 99) + ' / ' + d.objectif; }
function dfpDans(ms) { const m = Math.max(0, Math.round(ms / 60000)); return m < 1 ? 'moins d’une minute' : m < 60 ? m + ' min' : Math.floor(m / 60) + ' h ' + String(m % 60).padStart(2, '0'); }
function dfpRend() {
  if (!DFP || !g('dfp-l')) return;
  const b = DFP.bilan || {}, p = DFP.prochain, d = DFP.dernier;
  txt('dfp-score', '★ ' + (b.etoiles || 0) + (b.serie > 1 ? ' · série de ' + b.serie + ' passages' : '') + (b.parfaits ? ' · ' + b.parfaits + ' sans faute' : ''));
  txt('dfp-sous', !p ? 'Aucun passage de l’ISS prévu pour l’instant : les défis reviennent avec le prochain.' :
    p.enCours ? 'Passage en cours — à toi de jouer, fin dans ' + dfpDans(p.los - DFP.maintenant) + '.' :
    'Prochain passage de l’ISS dans ' + dfpDans(p.aos - DFP.maintenant) + (p.elMax != null ? ' · élévation max ' + Math.round(p.elMax) + '°' : '') + '.');
  const L = g('dfp-l'), faits = p ? p.aos + ':' + p.defis.map(x => x.fait ? 1 : 0).join('') : '';
  // A goal just reached during the pass: it pops once.
  const gagne = p && dfpFaits && dfpFaits.split(':')[0] === String(p.aos) ? p.defis.map((x, i) => x.fait && dfpFaits.split(':')[1][i] === '0') : [];
  L.innerHTML = !p ? '' : p.defis.map((x, i) => '<div class="dfp-d dfp-' + x.sorte + (x.fait ? ' fait' : '') + (gagne[i] ? ' gagne' : '') + '" title="' + escA(x.detail) + '">' +
    '<span class="dfp-s" aria-hidden="true">★</span><span class="dfp-i" aria-hidden="true">' + (DFP_I[x.sorte] || '🎯') + '</span><b>' + esc(x.titre) + '</b><span class="dfp-t">' + esc(x.detail) + '</span>' +
    '<div class="dfp-b" role="progressbar" aria-valuemin="0" aria-valuemax="' + x.objectif + '" aria-valuenow="' + Math.min(x.valeur, x.objectif) + '" aria-label="' + escA(x.titre) + '"><i style="width:' + Math.round(100 * Math.min(1, x.valeur / x.objectif)) + '%"></i></div>' +
    '<span class="dfp-v">' + dfpVal(x) + (x.fait ? ' ✓' : '') + '</span><span class="dfp-e">' + esc(x.exemples.join(' · ')) + '</span></div>').join('');
  dfpFaits = faits;
  // « Qui sera là ? »: the regulars of this station's passes, those of this side of the sky first.
  const Q = g('dfp-qui'), A = (p && DFP.attendus) || []; Q.hidden = !A.length;
  if (A.length) Q.innerHTML = '<b>👀 Qui sera là ?<small>d’après tes passages déjà entendus — une habitude, pas une promesse</small></b><div class="dfp-q">' + A.map(a =>
    '<button type="button" class="' + (a.cote ? 'cote' : '') + '" onclick="if (typeof aqChoisit === \'function\') aqChoisit(\'' + escA(a.call) + '\', true)" title="Entendue sur ' + a.passages + ' passages' +
    (a.cote ? ', dont ' + a.cote + ' du même côté du ciel que celui qui vient' : '') + (a.carre ? ' · ' + escA(a.carre) : '') + ' · dernière fois ' + (typeof aqIlYa === 'function' ? aqIlYa(a.dernier) : '') + '">' +
    esc(a.call) + '<i>' + (a.km != null ? Number(a.km).toLocaleString('fr-FR') + ' km · ' : '') + a.passages + ' passages</i></button>').join('') + '</div>';
  const D = g('dfp-dern'), R = g('dfp-r'); D.hidden = R.hidden = !d;
  if (d) {
    const n = d.defis.filter(x => x.fait).length, quand = new Date(d.debut), p2 = v => String(v).padStart(2, '0');
    D.innerHTML = 'Dernier passage entendu : <b>' + esc(d.satellite) + '</b> le ' + p2(quand.getDate()) + '/' + p2(quand.getMonth() + 1) + ' à ' + p2(quand.getHours()) + ':' + p2(quand.getMinutes()) +
      ' · ' + d.stations + ' station' + (d.stations > 1 ? 's' : '') + ' <span class="dfp-et" title="' + n + ' défi' + (n > 1 ? 's' : '') + ' sur 3">' + '★'.repeat(n) + '☆'.repeat(3 - n) + '</span>';
    R.innerHTML = d.defis.map(x => '<span class="dfp-' + x.sorte + (x.fait ? ' fait' : '') + '" title="' + escA(x.detail + (x.exemples.length ? ' : ' + x.exemples.join(', ') : '')) + '">' + (DFP_I[x.sorte] || '') + ' ' + esc(x.titre) + (x.fait ? ' ✓' : '') + '</span>').join('');
  }
}
async function dfpCharge() {
  dfpVu = Date.now();
  try { const j = await (await fetch('api/aprs/defis')).json(); if (j && j.bilan) { DFP = j; dfpRend(); } } catch (x) {}
}
setInterval(() => {
  if (typeof ouverte !== 'function' || !ouverte('aprs') || !g('aq-p-passe') || g('aq-p-passe').hidden) return;
  // Every few seconds while the pass goes on, else now and then.
  if (Date.now() - dfpVu > (DFP && DFP.prochain && DFP.prochain.enCours ? 5000 : 30000)) dfpCharge();
}, 1000);
"""
}

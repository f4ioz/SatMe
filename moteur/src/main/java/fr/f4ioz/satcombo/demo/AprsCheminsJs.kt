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
 * The APRS tab's « Chemins par satellite » card (panel « Radio »): each
 * satellite digipeater with its frequency, the path a frame through it
 * carries (the operator may set his own), and what was really heard.
 * `api/aprs/chemins`; it sends nothing.
 */
object AprsCheminsJs {

    const val CSS = """
  #chs-carte { flex:none; margin:0; padding:8px 10px; }
  #aq-p-kiss > * { flex:none; }
  .chs-tete { border-radius:var(--r3, 12px); padding:8px 12px; color:#fff; background:linear-gradient(120deg, #7A4BD9 0%, #2B5BD7 60%, #0E7C86 100%); box-shadow:0 6px 18px rgba(60,50,170,.28); margin-bottom:8px; }
  .chs-tete b { font-size:17px; font-weight:900; text-shadow:0 2px 6px rgba(0,0,0,.3); display:block; }
  .chs-tete span { font-size:var(--fs-s); opacity:.94; }
  .chs-l { border:1px solid var(--ligne); border-left:4px solid var(--c, var(--ligne-forte)); border-radius:var(--r2, 8px); background:var(--s1); padding:6px 8px; margin-bottom:6px; }
  .chs-l.suivi { border-color:var(--c); box-shadow:0 0 0 1px var(--c) inset; }
  .chs-l .chs-n { display:flex; flex-wrap:wrap; align-items:center; gap:6px; }
  .chs-l .chs-n b { font-size:15px; }
  .chs-l .chs-f { font-family:var(--mono); font-size:var(--fs-s); padding:0 8px; border-radius:999px; border:1px solid var(--ligne-forte); color:var(--texte-2); }
  .chs-l .chs-s { font-size:var(--fs-xs); font-weight:800; padding:0 8px; border-radius:999px; color:#10151b; background:var(--c); text-transform:uppercase; letter-spacing:.04em; }
  .chs-l .chs-ch { display:flex; flex-wrap:wrap; align-items:center; gap:6px; margin:5px 0 3px; }
  .chs-l .chs-ch input { flex:1; min-width:110px; max-width:190px; font-family:var(--mono); text-transform:uppercase; }
  .chs-l .chs-ch button { padding:2px 10px; border-radius:999px; font-size:var(--fs-s); }
  .chs-l .chs-vu { font-size:var(--fs-s); }
  .chs-l .chs-vu i { font-style:normal; color:var(--texte-2); }
  .chs-l .chs-note { font-size:var(--fs-s); color:var(--texte-2); }
"""

    const val HTML = """
  <div class="carte" id="chs-carte">
    <div class="chs-tete"><b>Chemins par satellite</b><span id="chs-sous">Le chemin que porte une trame envoyée par chaque satellite digipeater.</span></div>
    <div id="chs-liste"></div>
    <div class="petit aide">Le chemin dit au satellite de répéter la trame. Celui de la table vient de la page « Live Digipeater Satellites » de l’AMSAT (mars 2026) ; tu peux en mettre un autre, depuis la page de ce PC. « Entendu ici » : les digipeaters que ta station a vraiment reçus, sept jours. Un satellite absent de la table garde ARISS. Cette carte n’émet rien.</div>
  </div>
"""

    const val CODE = """
// ------------------------------------------------------------------ APRS paths per satellite (api/aprs/chemins): read, and set from this PC
let CHS = null, chsVu = 0, chsCle = '';
const CHS_C = { 'ISS': '#3FE0C8', 'NO-44': '#FFD166', 'SONATE-2': '#FF7AB6', 'IO-86': '#6F8CFF' };
function chsMHz(hz) { return (hz / 1e6).toFixed(3).replace('.', ',') + ' MHz'; }
function chsRend() {
  const L = g('chs-liste'); if (!L || !CHS || !CHS.table) return;
  // Not while a path is being typed.
  if (L.contains(document.activeElement) && document.activeElement.tagName === 'INPUT') return;
  const cle = JSON.stringify(CHS); if (cle === chsCle) return; chsCle = cle;
  txt('chs-sous', CHS.suivi ? 'Satellite suivi : ' + CHS.suivi + ' → chemin ' + CHS.chemin + (CHS.cle ? '' : ' (hors table)') : 'Aucun satellite suivi : une trame par satellite porterait ' + CHS.chemin + '.');
  L.innerHTML = CHS.table.map(t => {
    const vus = t.vus.length ? t.vus.map(o => '<b>' + esc(o.digi) + '</b> × ' + o.n + ' <i>(' + (typeof aqIlYa === 'function' ? aqIlYa(o.dernier) : '') + ')</i>').join(' · ') : '<i>pas encore entendu ici</i>';
    return '<div class="chs-l' + (CHS.cle === t.cle ? ' suivi' : '') + '" style="--c:' + (CHS_C[t.cle] || '#9AA7B4') + '">' +
      '<div class="chs-n"><b>' + esc(t.nom) + '</b><span class="chs-f">' + chsMHz(t.hz) + '</span><span class="chs-f" title="L’indicatif du digipeater : celui que portent les trames répétées">' + esc(t.digi) + '</span>' + (CHS.cle === t.cle ? '<span class="chs-s">suivi</span>' : '') + '</div>' +
      '<div class="chs-ch"><span class="petit">Chemin</span><input id="chs-i-' + escA(t.cle) + '" value="' + escA(t.chemin) + '" maxlength="19" aria-label="Chemin pour ' + escA(t.nom) + '" onkeydown="if (event.key === \'Enter\') chsRegle(\'' + escA(t.cle) + '\')">' +
      '<button type="button" onclick="chsRegle(\'' + escA(t.cle) + '\')">Enregistrer</button>' +
      (t.perso ? '<button type="button" onclick="chsRegle(\'' + escA(t.cle) + '\', true)" title="Revenir au chemin de la table : ' + escA(t.defaut) + '">↺ ' + esc(t.defaut) + '</button><span class="petit">chemin choisi par toi</span>' : '') + '</div>' +
      '<div class="chs-vu">Entendu ici : ' + vus + '</div><div class="chs-note">' + esc(t.note) + '</div></div>';
  }).join('');
  // The KISS card's choice of path: the table's satellites beside the two fixed ones.
  const s = g('kiss-chemin');
  if (s && !s.dataset.chs) { s.dataset.chs = '1'; CHS.table.forEach(t => { const o = document.createElement('option'); o.value = t.cle; o.textContent = t.nom + ' (table)'; s.appendChild(o); }); }
}
async function chsCharge() {
  chsVu = Date.now();
  try { const j = await (await fetch('api/aprs/chemins')).json(); if (j && !j.absent) { CHS = j; chsRend(); if (typeof aeApercu === 'function') aeApercu(); } } catch (x) {}
}
async function chsRegle(cle, defaut) {
  const i = g('chs-i-' + cle), val = defaut ? '' : (i ? i.value.trim() : '');
  if (!defaut && !val) return;
  let j = null;
  try { j = await post('api/aprs/chemins?cle=' + encodeURIComponent(cle) + '&chemin=' + encodeURIComponent(val)); } catch (x) {}
  if (!j || !j.ok) { if (!j) msgAvertit('Le chemin n’a pas pu être enregistré.'); return; }
  if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
  CHS = j; chsCle = ''; chsRend(); if (typeof aeApercu === 'function') aeApercu();
}
// The path a frame sent now would carry (the satellite followed, by the table).
function chsChemin() { return (CHS && CHS.chemin) || 'ARISS'; }
setInterval(() => { if (typeof ouverte === 'function' && ouverte('aprs') && Date.now() - chsVu > 20000) chsCharge(); }, 2000);
"""
}

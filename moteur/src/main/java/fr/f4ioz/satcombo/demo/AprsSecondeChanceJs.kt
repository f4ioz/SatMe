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
 * The APRS tab's « Seconde chance » pane: the passes' recordings read again
 * for APRS, the frames found afterwards joining the log. Plain strings (no
 * dollar sign): the page includes them.
 */
object AprsSecondeChanceJs {

    const val CSS = """
  .sc-tete { border-radius:var(--r3, 12px); padding:12px 14px; color:#fff; background:linear-gradient(120deg, #2B5BD7 0%, #7A4BD9 55%, #C2409B 100%); box-shadow:0 6px 18px rgba(60,40,160,.28); }
  .sc-tete b { display:block; font-size:19px; font-weight:900; letter-spacing:.01em; text-shadow:0 2px 6px rgba(0,0,0,.3); }
  .sc-tete span { display:block; font-size:var(--fs-s); opacity:.92; margin-top:2px; line-height:1.35; }
  .sc-choix { display:flex; flex-wrap:wrap; gap:6px 8px; align-items:center; margin:10px 0 6px; }
  .sc-choix select { padding:3px 6px; }
  .sc-choix .sc-go { margin-left:auto; padding:5px 16px; border-radius:999px; font-weight:800; border:0; color:#fff; background:linear-gradient(120deg, #2B5BD7, #7A4BD9); }
  .sc-choix .sc-go:disabled { opacity:.45; }
  .sc-choix .sc-stop { padding:5px 14px; border-radius:999px; border-color:var(--warn); color:var(--warn); }
  .sc-barre { height:8px; border-radius:4px; background:var(--creux); overflow:hidden; margin:4px 0; }
  .sc-barre i { display:block; height:100%; width:0; border-radius:4px; background:linear-gradient(90deg, #3FE0C8, #6F8CFF); transition:width .4s; }
  .sc-etat { font-size:var(--fs-s); color:var(--texte-2); min-height:1.3em; }
  .sc-etat.bon { color:var(--ok); font-weight:700; }
  .sc-faits { display:flex; flex-direction:column; gap:6px; margin-top:8px; }
  .sc-fait { border:1px solid var(--ligne); border-left:4px solid var(--ligne-forte); border-radius:var(--r2, 8px); background:var(--s1); padding:6px 10px; }
  .sc-fait.neuf { border-left-color:var(--sat); background:color-mix(in srgb, var(--sat) 6%, var(--s1)); }
  .sc-fait.err { border-left-color:var(--danger); }
  .sc-fait .sc-l1 { display:flex; gap:8px; align-items:baseline; flex-wrap:wrap; }
  .sc-fait .sc-l1 b { font-size:var(--fs-m, 14px); }
  .sc-fait .sc-n { margin-left:auto; font-size:var(--fs-s); color:var(--texte-2); white-space:nowrap; }
  .sc-fait.neuf .sc-n { color:var(--sat); font-weight:800; }
  .sc-trame { font-family:ui-monospace,Consolas,monospace; font-size:11px; color:var(--texte); word-break:break-all; margin-top:3px; padding-top:3px; border-top:1px dashed var(--ligne); }
  .sc-trame time { color:var(--sat); margin-right:6px; }
  .aq-retrouvee { display:inline-block; padding:0 6px; border-radius:999px; font-size:10px; line-height:16px; font-weight:800; color:#1b1400; background:var(--sat); vertical-align:middle; }
"""

    const val HTML = """
  <div class="sc-tete"><b>Seconde chance</b><span>Un filet de sécurité : les enregistrements des passages relus après coup. Si le décodage était coupé, le son troué ou SatMe relancé pendant le passage, les trames APRS manquées rejoignent le journal à leur heure, marquées « retrouvée ». Quand le direct a bien marché, il n’y a rien de plus à trouver.</span></div>
  <div class="sc-choix">
    <select id="sc-sat" aria-label="Satellite" title="Les enregistrements de quel satellite"></select>
    <span class="aq-seg" id="sc-periode" role="group" aria-label="Période">
      <button type="button" data-h="0" aria-pressed="true" title="Le dernier passage enregistré de ce satellite">Dernier passage</button><button type="button" data-h="24" aria-pressed="false">24 h</button><button type="button" data-h="168" aria-pressed="false">7 jours</button><button type="button" data-h="720" aria-pressed="false">30 jours</button></span>
    <label class="petit" title="Sinon, un enregistrement déjà relu n’est pas repris"><input type="checkbox" id="sc-tout"> reprendre ceux déjà relus</label>
    <button type="button" class="sc-stop" id="sc-stop" hidden onclick="scArrete()">Arrêter</button>
    <button type="button" class="sc-go" id="sc-go" onclick="scLance()">Relire</button>
  </div>
  <div class="sc-barre" aria-hidden="true"><i id="sc-avance"></i></div>
  <div class="sc-etat" id="sc-etat" role="status"></div>
  <div class="sc-faits" id="sc-faits"></div>
"""

    const val CODE = """
// « Seconde chance »: the recordings read again for APRS (api/aprs/relecture).
let SC = null, scVu = '', scHeures = 0;
function scPeriode(h) { scHeures = h; document.querySelectorAll('#sc-periode button').forEach(b => b.setAttribute('aria-pressed', String(+b.dataset.h === h))); }
document.querySelectorAll('#sc-periode button').forEach(b => { b.onclick = () => scPeriode(+b.dataset.h); });
async function scLance() {
  const j = await post('api/aprs/relecture?sat=' + enc(v('sc-sat')) + '&h=' + scHeures + '&tout=' + (g('sc-tout').checked ? 1 : 0));
  if (j) scRend(j);
}
async function scArrete() { const j = await post('api/aprs/relecture?arret=1'); if (j) scRend(j); }
function scRend(j) {
  if (!j || j.absent) return;
  SC = j;
  const s = g('sc-sat');
  const liste = ['*'].concat(j.satellites || []), cle = liste.join('|');
  if (s.dataset.cle !== cle) {
    const avant = s.value || (liste.includes('ISS') ? 'ISS' : '*');
    s.innerHTML = liste.map(x => '<option value="' + escA(x) + '">' + (x === '*' ? 'Tous les satellites' : esc(x)) + '</option>').join('');
    s.value = liste.includes(avant) ? avant : '*'; s.dataset.cle = cle;
  }
  g('sc-go').disabled = !!j.enCours; g('sc-stop').hidden = !j.enCours;
  g('sc-avance').style.width = (j.enCours ? Math.max(2, ((j.rang - 1) * 100 + j.progres) / Math.max(1, j.total)) : 0) + '%';
  const e = g('sc-etat');
  e.className = 'sc-etat' + (!j.enCours && /retrouvée/.test(j.message || '') ? ' bon' : '');
  e.textContent = j.enCours ? (j.attend ? 'En attente : un passage est en cours, la relecture reprendra après. ' : 'Relecture ') + j.rang + ' / ' + j.total + ' · ' + j.fichier
    : (j.message || (j.aRelire ? j.aRelire.j7 + ' enregistrement' + (j.aRelire.j7 > 1 ? 's' : '') + ' pas encore relu' + (j.aRelire.j7 > 1 ? 's' : '') + ' sur 7 jours' : ''));
  const cleF = JSON.stringify((j.faits || []).map(f => [f.nom, f.trouvees, f.nouvelles.length]));
  if (cleF === scVu) return;
  scVu = cleF;
  g('sc-faits').innerHTML = (j.faits || []).map(f => {
    const n = f.nouvelles.length;
    return '<div class="sc-fait' + (f.erreur ? ' err' : n ? ' neuf' : '') + '"><div class="sc-l1"><b>' + esc(f.sat) + '</b><span class="petit">' + new Date(f.debut).toLocaleString([], { day:'2-digit', month:'2-digit', hour:'2-digit', minute:'2-digit' }) + '</span>' +
      '<span class="sc-n">' + (f.erreur ? 'illisible : ' + esc(f.erreur) : f.trouvees + ' trame' + (f.trouvees > 1 ? 's' : '') + (n ? ' · ' + n + ' retrouvée' + (n > 1 ? 's' : '') : f.trouvees ? ' · déjà au journal' : '')) + '</span></div>' +
      f.nouvelles.map(x => '<div class="sc-trame"><time>' + hm(x.t, true) + '</time>' + esc(x.ligne) + '</div>').join('') + '</div>';
  }).join('');
  if ((j.faits || []).some(f => f.nouvelles.length)) { aVus = ''; if (typeof aqTic === 'function') aqTic(); }
}
async function scTic() {
  if (!ouverte('aprs') || !g('aq-p-passe') || g('aq-p-passe').hidden) return;
  try { scRend(await (await fetch('api/aprs/relecture')).json()); } catch (x) { /* nothing */ }
}
setInterval(scTic, 1500);
"""
}

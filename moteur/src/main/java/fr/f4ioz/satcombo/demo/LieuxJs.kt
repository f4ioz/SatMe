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
 * The Carnet tab's « Lieux de la station » card: the places the station
 * operates from (read from Wavelog or typed), the one it is at, those whose
 * satellite contacts are brought in. `api/lieux`; nothing is written to the
 * online log.
 */
object LieuxJs {

    const val CSS = """
  .lx-tete { border-radius:var(--r3, 12px); padding:9px 14px; color:#fff; background:linear-gradient(120deg, #0E9F6E 0%, #0E7C86 50%, #2B5BD7 100%); box-shadow:0 6px 18px rgba(20,120,120,.28); margin:8px 0; }
  .lx-tete b { font-size:17px; font-weight:900; text-shadow:0 2px 6px rgba(0,0,0,.3); display:block; }
  .lx-tete span { font-size:var(--fs-s); opacity:.95; }
  .lx-l { border:1px solid var(--ligne); border-left:4px solid var(--c, var(--ligne-forte)); border-radius:var(--r2, 8px); background:var(--s1); padding:6px 9px; margin-bottom:6px; }
  .lx-l.ici { border-color:var(--c); box-shadow:0 0 0 1px var(--c) inset; }
  .lx-l .lx-n { display:flex; flex-wrap:wrap; align-items:center; gap:6px; }
  .lx-l .lx-n b { font-size:15px; }
  .lx-l .lx-p { font-family:var(--mono); font-size:var(--fs-s); padding:0 8px; border-radius:999px; border:1px solid var(--ligne-forte); color:var(--texte-2); }
  .lx-l .lx-ici { font-size:var(--fs-xs); font-weight:800; padding:0 8px; border-radius:999px; color:#10151b; background:var(--c); text-transform:uppercase; letter-spacing:.04em; }
  .lx-l .lx-act { margin-left:auto; display:flex; gap:4px; }
  .lx-l .lx-act button { padding:2px 10px; border-radius:999px; font-size:var(--fs-s); }
  .lx-l .lx-e { display:flex; flex-wrap:wrap; gap:4px; margin-top:4px; }
  .lx-l .lx-e span { font-size:var(--fs-xs); padding:0 7px; border-radius:999px; background:var(--s2); border:1px solid var(--ligne); color:var(--texte-2); }
  .lx-l .lx-e span b { color:var(--texte); font-weight:600; }
  .lx-l .lx-m { display:flex; flex-wrap:wrap; gap:10px; align-items:center; margin-top:4px; font-size:var(--fs-s); color:var(--texte-2); }
  .lx-vide { font-size:var(--fs-s); color:var(--texte-2); padding:6px 2px; }
  .lx-ajout { display:flex; flex-wrap:wrap; gap:6px; margin-top:6px; }
  .lx-ajout input { flex:1; min-width:90px; }
"""

    const val HTML = """
    <details class="carte" id="lx-carte">
      <summary class="t" style="cursor:pointer;margin:0">📍 Lieux de la station <span class="petit" id="lx-resume"></span></summary>
      <div class="lx-tete"><b>Mes lieux</b><span id="lx-sous">D’où trafique la station : la maison, un sommet, un carré de vacances.</span></div>
      <div class="ligne"><button onclick="lxAction('releve')" title="Lit les lieux de station déclarés dans Wavelog (une clé de lecture suffit) ; rien n’y est écrit">Récupérer depuis Wavelog</button>
        <button class="primaire" id="lx-imp" onclick="lxAction('importer')" title="Fait entrer au carnet de SatMe les contacts satellite des lieux cochés, lus dans Wavelog">Importer les contacts des lieux cochés</button></div>
      <div class="etat" id="lx-etat"></div>
      <div id="lx-liste"></div>
      <div class="lx-ajout"><input id="lx-nom" placeholder="Nom du lieu" maxlength="40" aria-label="Nom du lieu"><input id="lx-car" placeholder="Locator (JN18FS) ou carrés (JN16,JN06)" maxlength="40" style="text-transform:uppercase" aria-label="Locator ou carrés"><button onclick="lxAjoute()">Ajouter ce lieu</button></div>
      <div class="petit aide" style="margin-top:6px">« M’y placer » donne à la station le locator du lieu : les passages sont recalculés. La case cochée désigne les lieux dont les contacts sont importés. Pour l’instant seuls les contacts <b>satellite</b> viennent de Wavelog ; rien n’est écrit dans Wavelog par cette carte.</div>
    </details>
"""

    const val CODE = """
// ------------------------------------------------------------------ « Lieux de la station » (api/lieux)
let LX = null, lxVu = 0, lxCle = '';
const LX_C = ['#3FE0C8', '#FFD166', '#FF7AB6', '#6F8CFF', '#5BD68A', '#FFB454', '#C79BFF'];
function lxRend() {
  const L = g('lx-liste'); if (!L || !LX || !LX.lieux) return;
  const ici = LX.lieux.find(l => l.cle === LX.ici);
  txt('lx-resume', ici ? '— ici : ' + ici.nom + ' (' + LX.locator + ')' : LX.lieux.length ? '— ' + LX.lieux.length + ' lieu' + (LX.lieux.length > 1 ? 'x' : '') + ' · locator actuel ' + LX.locator : '— locator actuel ' + LX.locator);
  txt('lx-sous', LX.lieux.length ? LX.lieux.length + ' lieu' + (LX.lieux.length > 1 ? 'x' : '') + ' · ' + LX.lieux.filter(l => l.actif).length + ' coché' + (LX.lieux.filter(l => l.actif).length > 1 ? 's' : '') + ' pour l’import · la station est en ' + LX.locator : 'D’où trafique la station : la maison, un sommet, un carré de vacances.');
  g('lx-imp').disabled = !LX.lieux.some(l => l.actif && l.enLigne);
  const cle = JSON.stringify(LX.lieux) + LX.ici + LX.locator; if (cle === lxCle) return; lxCle = cle;
  L.innerHTML = LX.lieux.length ? LX.lieux.map((l, i) => '<div class="lx-l' + (l.cle === LX.ici ? ' ici' : '') + '" style="--c:' + LX_C[i % LX_C.length] + '">' +
    '<div class="lx-n"><b>' + esc(l.nom) + '</b><span class="lx-p">' + esc(l.carres) + '</span>' + (l.indicatif ? '<span class="lx-p">' + esc(l.indicatif) + '</span>' : '') +
    (l.cle === LX.ici ? '<span class="lx-ici">ici</span>' : '') +
    '<span class="lx-act">' + (l.cle === LX.ici ? '' : '<button type="button" onclick="lxChoisit(\'' + escA(l.cle) + '\')" title="La station prend le locator de ce lieu ; les passages sont recalculés">M’y placer</button>') +
    (l.enLigne ? '' : '<button type="button" class="discret" onclick="lxSupprime(\'' + escA(l.cle) + '\')" title="Retirer ce lieu saisi à la main (ses contacts restent au carnet)">Retirer</button>') + '</span></div>' +
    (l.elements.length ? '<div class="lx-e">' + l.elements.map(e => '<span>' + esc(e[0]) + ' <b>' + esc(e[1]) + '</b></span>').join('') + '</div>' : '') +
    '<div class="lx-m">' + (l.enLigne ? '<label title="Coché : ses contacts satellite sont importés de Wavelog"><input type="checkbox"' + (l.actif ? ' checked' : '') + ' onchange="lxAction(\'marque\', \'cle=' + escA(l.cle) + '&actif=\' + (this.checked ? 1 : 0))"> importer ses contacts</label><span>lieu de Wavelog</span>' : '<span>saisi à la main</span>') +
    '<span>' + l.contacts + ' contact' + (l.contacts > 1 ? 's' : '') + ' au carnet de SatMe</span></div></div>').join('')
    : '<div class="lx-vide">Aucun lieu pour l’instant. ' + (LX.carnetRegle ? 'Récupère ceux de Wavelog, ou ajoute-en un ci-dessous.' : 'Renseigne l’adresse et la clé du carnet en ligne dans les Réglages pour récupérer ceux de Wavelog, ou ajoute-en un ci-dessous.') + '</div>';
}
async function lxCharge() {
  lxVu = Date.now();
  try { const j = await (await fetch('api/lieux')).json(); if (j && j.lieux) { LX = j; lxRend(); if (typeof cvxLieux === 'function') cvxLieux(); } } catch (x) {}
}
async function lxAction(action, params) {
  txt('lx-etat', action === 'importer' ? 'import en cours (tout le carnet en ligne des lieux cochés : patience)…' : action === 'releve' ? 'lecture des lieux dans Wavelog…' : '');
  let j = null;
  try { j = await (await fetch('api/lieux?action=' + action + (params ? '&' + params : ''), { method: 'POST' })).json(); } catch (x) {}
  if (!j) { txt('lx-etat', 'SatMe-PC ne répond pas'); return false; }
  if (j.lieux) { LX = j; lxCle = ''; lxRend(); }
  txt('lx-etat', j.ok === false ? msgRaison(j) : action === 'importer' ? (j.bilan || 'fait') : action === 'releve' ? j.lieux.filter(l => l.enLigne).length + ' lieu(x) lus dans Wavelog' : '');
  if (action === 'importer' && j.ok !== false && typeof chargeCarnet === 'function') chargeCarnet();
  return j.ok !== false;
}
async function lxChoisit(cle) {
  const l = LX && LX.lieux.find(x => x.cle === cle); if (!l) return;
  if (!(await msgDemande('Placer la station à « ' + l.nom + ' » (' + l.carres.split(',')[0] + ') ? Les passages seront recalculés depuis ce lieu.'))) return;
  await lxAction('choisir', 'cle=' + encodeURIComponent(cle));
}
async function lxSupprime(cle) {
  const l = LX && LX.lieux.find(x => x.cle === cle); if (!l || !(await msgDemande('Retirer le lieu « ' + l.nom + ' » ? Ses contacts restent au carnet.'))) return;
  await lxAction('supprimer', 'cle=' + encodeURIComponent(cle));
}
async function lxAjoute() {
  const ok = await lxAction('ajouter', 'nom=' + encodeURIComponent(v('lx-nom')) + '&carres=' + encodeURIComponent(v('lx-car')));
  if (ok) { g('lx-nom').value = ''; g('lx-car').value = ''; }
}
setInterval(() => { if (typeof ouverte === 'function' && ouverte('carnet') && Date.now() - lxVu > 20000) lxCharge(); }, 2000);
"""
}

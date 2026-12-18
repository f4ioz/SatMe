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
 * The « Planning » tab, next to Sked: a window (start and end, in the
 * computer's zone, UTC shown too), the satellites (the favourites to begin
 * with), a minimum elevation, and every pass possible in it for the station
 * (`api/planning`, [fr.f4ioz.satcombo.domain.PlanningDemo]); the text to copy,
 * save or print, as a sked's output, comes from the same call.
 *
 * What the host page gives the script: `g`, `v`, `txt`, `esc`, `duree`,
 * `ckCopieTexte`; the satellites come from `api/planning/satellites`.
 */
object OngletPlanning {

    /** The tab's markup (`#v-planning`). */
    const val HTML = """<div class="vue" id="v-planning" hidden>
<div class="grille2" id="pl-grille">
  <div class="pl-gauche">
    <div class="carte">
      <div class="t">Planning de démo</div>
      <div class="ligne" style="margin-top:0"><label for="pl-de" class="petit" style="min-width:42px">Début</label><input type="datetime-local" id="pl-de"><span class="petit" id="pl-de-u"></span></div>
      <div class="ligne"><label for="pl-a" class="petit" style="min-width:42px">Fin</label><input type="datetime-local" id="pl-a"><span class="petit" id="pl-a-u"></span></div>
      <div class="ligne"><span class="petit">Élévation minimale</span><input id="pl-min" type="number" min="0" max="89" value="10" style="max-width:64px"><span class="petit">°</span>
        <button class="primaire" id="pl-calcule" onclick="plCalcule()">Afficher les passages</button></div>
      <div class="ligne"><label for="pl-lieu" class="petit" style="min-width:42px">Lieu</label>
        <select id="pl-lieu" onchange="plLieuChange()" title="Par défaut ta station (réglages) ; un autre lieu pour prévoir un déplacement. Les réglages ne changent pas."></select></div>
      <div class="ligne" id="pl-lieu-champs" hidden>
        <input id="pl-lieu-loc" placeholder="JN18FS" maxlength="6" size="7" aria-label="Locator" oninput="plLieuSaisie()">
        <input id="pl-lieu-lat" placeholder="lat °" size="7" aria-label="Latitude" oninput="plLieuSaisie()">
        <input id="pl-lieu-lon" placeholder="lon °" size="7" aria-label="Longitude" oninput="plLieuSaisie()">
        <input id="pl-lieu-alt" placeholder="alt m" size="5" aria-label="Altitude en mètres" oninput="plLieuSaisie()"></div>
      <div class="ligne" id="pl-lieu-gere" hidden>
        <input id="pl-lieu-nom" placeholder="Nom (Vacances…)" size="14" aria-label="Nom du lieu">
        <button onclick="plLieuAjoute()" title="Garder ce lieu dans la liste (sur ce PC)">Enregistrer</button>
        <button id="pl-lieu-ren" onclick="plLieuRenomme()" hidden>Renommer</button>
        <button id="pl-lieu-sup" onclick="plLieuSupprime()" hidden>Supprimer</button></div>
      <div class="petit" id="pl-lieu-info"></div>
      <div class="ligne"><label for="pl-fuseau" class="petit" style="min-width:42px">Fuseau</label>
        <select id="pl-fuseau" onchange="plFuseauChange()" title="Fuseau de l'heure locale affichée ; l'UTC reste affiché. Ne change ni ta station ni le lieu."></select>
        <input id="pl-fuseau-id" list="pl-fuseau-liste" placeholder="Europe/Madrid…" size="18" hidden aria-label="Fuseau horaire" onchange="plFuseauChoisi()">
        <datalist id="pl-fuseau-liste"></datalist></div>
      <div class="etat" id="pl-etat"></div>
      <div class="petit aide" style="margin-top:6px">Heures du poste (fuseau <span id="pl-zone"></span>), UTC à côté. Tous les passages des satellites cochés dans la fenêtre (jusqu'à <span id="pl-jmax">30</span> jours), au-dessus de l'élévation choisie. Au-delà d'une semaine, rafraîchis les TLE avant la sortie.</div>
    </div>
    <div class="carte pl-sats">
      <div class="ligne" style="margin-top:0;flex-wrap:wrap">
        <span class="t" style="margin:0">Satellites</span>
        <button onclick="plChoix('fav')" title="Cocher seulement mes favoris">★ Favoris</button>
        <button onclick="plChoix('aucun')">Aucun</button>
        <button onclick="plChoix('tous')" title="Cocher tous ceux qui sont affichés">Tous</button>
        <input id="pl-cherche" placeholder="Filtrer…" style="max-width:110px" oninput="plListe()">
        <span class="petit" id="pl-nb"></span>
      </div>
      <div id="pl-sats" class="pl-cadre"></div>
    </div>
  </div>
  <div class="pl-droite">
    <div class="carte pl-res">
      <div class="ligne" style="margin-top:0;flex-wrap:wrap">
        <span class="t" style="margin:0" id="pl-titre">Passages</span>
        <span class="pl-vues" id="pl-vues"><button data-v="frise" onclick="plVue('frise')" title="Une ligne par satellite, chaque passage avec son arc d'élévation">Frise</button><button data-v="table" onclick="plVue('table')">Tableau</button></span>
        <button id="pl-copie" onclick="plCopie()" disabled>Copier le texte</button>
        <button id="pl-fichier" onclick="plFichier()" disabled>Enregistrer .txt</button>
        <button id="pl-imprime" onclick="plImprime()" disabled>Imprimer</button>
        <button class="primaire" id="pl-pdf" onclick="plFiche('pdf')" disabled title="La fiche A4 à emporter : polar plots, Doppler, fréquences, âge des TLE">Fiche PDF</button>
        <button id="pl-png" onclick="plFiche('png')" disabled title="Toute la fiche en une seule image à partager : résumé, polar plots, détail des passages, Doppler">Image PNG</button>
        <span class="petit" id="pl-copie-etat"></span>
      </div>
      <div class="pl-alerte" id="pl-alerte" hidden></div>
      <div class="ligne pl-partage" style="flex-wrap:wrap">
        <span class="petit">Partager (rien n'est envoyé : la page de partage s'ouvre préremplie)</span>
        <button id="pl-wa" onclick="plPartage('wa')" disabled>WhatsApp</button>
        <button id="pl-x" onclick="plPartage('x')" disabled>X</button>
        <button id="pl-cwa" onclick="plCopieTexte('wa')" disabled>Copier WhatsApp</button>
        <button id="pl-cx" onclick="plCopieTexte('x')" disabled>Copier X</button>
        <span class="petit" id="pl-nx"></span>
      </div>
      <div class="pl-cadre pl-frise cld-pl" id="pl-frise" hidden></div>
      <div class="pl-cadre pl-table" id="pl-table">
        <table><thead><tr><th>Satellite</th><th>Début</th><th>Max</th><th>Fin</th><th>Durée</th><th>Él.</th><th>Az</th><th>Mode · fréquences</th></tr></thead><tbody id="pl-liste"></tbody></table>
      </div>
      <details class="pl-texte"><summary>Textes de partage (modifiables)</summary>
        <div class="pl-deux"><textarea id="pl-t-wa" rows="4" aria-label="Texte WhatsApp"></textarea><textarea id="pl-t-x" rows="4" aria-label="Texte X" oninput="plNx()"></textarea></div></details>
      <details class="pl-texte"><summary>Texte à remettre</summary><pre id="pl-texte"></pre></details>
    </div>
  </div>
</div>
</div>"""

    /** Its styles. */
    const val CSS = """  #pl-grille { grid-template-columns:minmax(360px,1fr) minmax(520px,2fr); }
  .pl-cadre { overflow:auto; }
  /* Rows as high as their text: without it a long list squeezed every row to nothing (labels hide their overflow). */
  #pl-sats { max-height:300px; display:grid; grid-template-columns:repeat(auto-fill,minmax(150px,1fr)); grid-auto-rows:max-content; gap:3px 10px; margin-top:6px; }
  #pl-sats label { min-height:20px; }
  #pl-sats label { display:flex; gap:5px; align-items:center; font-size:var(--fs-s); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .pl-table { max-height:62vh; margin-top:8px; }
  .pl-frise { max-height:62vh; margin-top:8px; border:1px solid var(--ligne); border-radius:var(--r3, 10px); background:var(--s1); }
  .pl-vues { display:inline-flex; gap:2px; }
  .pl-vues button.actif { border-color:var(--rx); color:var(--rx); background:color-mix(in srgb, var(--rx) 10%, transparent); font-weight:800; }
  .pl-fr-j { position:absolute; top:0; bottom:0; border-left:2px dashed color-mix(in srgb, var(--rx) 55%, transparent); z-index:1; pointer-events:none; }
  .pl-table th { position:sticky; top:0; background:var(--s2); }
  .pl-table td { vertical-align:top; }
  .pl-u { display:block; color:var(--texte-3); font-size:var(--fs-xs); }
  .pl-chev { color:var(--ambre); font-size:var(--fs-xs); display:block; }
  .pl-alerte { margin-top:8px; padding:6px 10px; border:1px solid var(--ambre); border-radius:6px; font-size:var(--fs-s); }
  .pl-alerte.vieux { border-width:2px; }
  .pl-partage { margin-top:8px; }
  .pl-deux { display:grid; grid-template-columns:1fr 1fr; gap:8px; margin-top:6px; }
  .pl-deux textarea { width:100%; font-size:var(--fs-xs); resize:none; }
  .pl-texte { margin-top:8px; font-size:var(--fs-s); }
  .pl-texte pre { max-height:30vh; overflow:auto; white-space:pre-wrap; user-select:all; font-size:var(--fs-xs); }
  @media (min-width:1101px) and (min-height:600px) {
    #pl-grille { height:100%; }
    .pl-gauche, .pl-droite { display:flex; flex-direction:column; }
    .pl-sats { flex:1; min-height:0; display:flex; flex-direction:column; }
    #pl-sats { flex:1; max-height:none; min-height:0; align-content:start; }
    .pl-res { flex:1; min-height:0; display:flex; flex-direction:column; margin-bottom:0; }
    .pl-table, .pl-frise { flex:1; max-height:none; min-height:0; }
    .pl-texte { flex:none; }
    .pl-texte[open] pre { max-height:22vh; }
  }
  @media (max-width:900px) { #pl-grille { grid-template-columns:minmax(0,1fr); } }"""

    /** The satellites, the call, the table, the text. */
    const val JS = """// ---------------------------------------------------------------- demo planning
let plLieux = { lieux: [], habituel: null };
// The place chosen: '' = the usual station (the settings'), 'n:<name>' = a saved one, 'loc' / 'll' = typed.
function plLieuListe() {
  const s = g('pl-lieu'), cur = s.value;
  s.innerHTML = '<option value="">Ma station' + (plLieux.habituel ? ' (' + esc(plLieux.habituel.loc) + ')' : '') + '</option>' +
    plLieux.lieux.map(l => '<option value="n:' + esc(l.nom) + '">' + esc(l.nom) + ' (' + esc(l.loc) + ')</option>').join('') +
    '<option value="loc">Autre : locator…</option><option value="ll">Autre : latitude / longitude…</option>';
  if ([...s.options].some(o => o.value === cur)) s.value = cur;
  plLieuChange();
}
function plLieuChange() {
  const k = v('pl-lieu'), saisie = k === 'loc' || k === 'll', nomme = k.startsWith('n:');
  g('pl-lieu-champs').hidden = !(saisie || nomme);
  g('pl-lieu-gere').hidden = !(saisie || nomme);
  g('pl-lieu-loc').hidden = k === 'll'; g('pl-lieu-lat').hidden = g('pl-lieu-lon').hidden = k === 'loc' || nomme;
  g('pl-lieu-loc').disabled = g('pl-lieu-lat').disabled = g('pl-lieu-lon').disabled = nomme;
  g('pl-lieu-ren').hidden = g('pl-lieu-sup').hidden = !nomme;
  if (nomme) {
    const l = plLieux.lieux.find(x => 'n:' + x.nom === k);
    if (l) { g('pl-lieu-loc').value = l.loc; g('pl-lieu-alt').value = l.alt; g('pl-lieu-nom').value = l.nom; g('pl-lieu-loc').hidden = false; }
  } else if (k === '') g('pl-lieu-nom').value = '';
  plLieuSaisie();
}
// What the fields say, with a check before asking: null = the usual station, false = not valid.
function plLieuParams() {
  const k = v('pl-lieu'); if (k === '') return null;
  const alt = v('pl-lieu-alt').trim(), nom = v('pl-lieu-nom').trim();
  let p = '';
  if (k === 'll') {
    const la = parseFloat(v('pl-lieu-lat').replace(',', '.')), lo = parseFloat(v('pl-lieu-lon').replace(',', '.'));
    if (!(la >= -90 && la <= 90) || !(lo >= -180 && lo <= 180)) return false;
    p = '&lat=' + la + '&lon=' + lo;
  } else if (k === 'loc') {
    const loc = v('pl-lieu-loc').trim().toUpperCase();
    if (!/^[A-R]{2}[0-9]{2}([A-X]{2})?$/.test(loc)) return false;
    p = '&loc=' + loc;
  } else {
    const l = plLieux.lieux.find(x => 'n:' + x.nom === k); if (!l) return false;
    return '&nom=' + encodeURIComponent(l.nom) + '&loc=' + l.loc + '&lat=' + l.lat + '&lon=' + l.lon + '&alt=' + (alt === '' ? l.alt : encodeURIComponent(alt));
  }
  if (alt !== '') { if (isNaN(parseFloat(alt.replace(',', '.')))) return false; p += '&alt=' + encodeURIComponent(alt); }
  if (nom) p += '&nom=' + encodeURIComponent(nom);
  return p;
}
function plLieuSaisie() {
  const p = plLieuParams();
  txt('pl-lieu-info', p === null ? '' : p === false ? 'lieu à compléter : locator de 4 ou 6 caractères (JN18, JN18FS) ou latitude / longitude en degrés' : '⚠ Autre lieu que ta station : les passages et les azimuts seront ceux de ce lieu (réglages inchangés).');
}
async function plLieuRecharge(j) {
  try { plLieux = j || await (await fetch('api/planning/lieux')).json(); } catch (x) {}
  plLieuListe();
}
async function plLieuAction(chemin, q) {
  let j = null;
  try { j = await (await fetch(chemin + '?' + q, { method: 'POST' })).json(); } catch (x) {}
  if (!j || !j.ok) { txt('pl-etat', j && j.erreur ? j.erreur : 'échec'); return null; }
  return j;
}
async function plLieuAjoute() {
  const p = plLieuParams(), nom = v('pl-lieu-nom').trim();
  if (!p) { txt('pl-etat', 'lieu à compléter avant de l\'enregistrer'); return; }
  if (!nom) { txt('pl-etat', 'donne un nom au lieu'); return; }
  const j = await plLieuAction('api/planning/lieu/ajoute', p.slice(1) + (p.includes('&nom=') ? '' : '&nom=' + encodeURIComponent(nom)));
  if (j) { g('pl-lieu').value = 'n:' + nom; await plLieuRecharge(j); g('pl-lieu').value = 'n:' + nom; plLieuChange(); txt('pl-etat', 'lieu enregistré'); }
}
async function plLieuRenomme() {
  const k = v('pl-lieu'); if (!k.startsWith('n:')) return;
  const nouveau = ((await msgSaisie('Nouveau nom du lieu', k.slice(2))) || '').trim(); if (!nouveau) return;
  const j = await plLieuAction('api/planning/lieu/renomme', 'ancien=' + encodeURIComponent(k.slice(2)) + '&nouveau=' + encodeURIComponent(nouveau));
  if (j) { await plLieuRecharge(j); g('pl-lieu').value = 'n:' + nouveau; plLieuChange(); }
}
async function plLieuSupprime() {
  const k = v('pl-lieu'); if (!k.startsWith('n:') || !(await msgDemande('Supprimer le lieu « ' + k.slice(2) + ' » de la liste ?'))) return;
  const j = await plLieuAction('api/planning/lieu/supprime', 'nom=' + encodeURIComponent(k.slice(2)));
  if (j) { g('pl-lieu').value = ''; await plLieuRecharge(j); }
}
let plSats = [], plCoches = new Set(), plTexte = '', plVu = false, plQuery = '', plPartageJ = null;
const plP2 = n => String(n).padStart(2, '0');
let plFuseau = '', plFuseauIds = [], plFuseauSys = '';
function plZ() { return plFuseau || plZone() || 'UTC'; }
// Offset (ms) of the displayed zone at an instant; summer/winter times are the browser's tz database.
function plOff(t) {
  try {
    const p = {}; new Intl.DateTimeFormat('en-CA', { timeZone: plZ(), hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit' })
      .formatToParts(new Date(t)).forEach(x => p[x.type] = x.value);
    return Date.UTC(+p.year, +p.month - 1, +p.day, +p.hour, +p.minute, +p.second) - Math.floor(t / 1000) * 1000;
  } catch (x) { return -new Date(t).getTimezoneOffset() * 60000; }
}
const plD = t => new Date(t + plOff(t));
const plLocal = t => plD(t).toISOString().slice(0, 16);
const plHl = t => { const d = plD(t); return plP2(d.getUTCHours()) + ':' + plP2(d.getUTCMinutes()); };
const plHu = t => { const d = new Date(t); return plP2(d.getUTCHours()) + ':' + plP2(d.getUTCMinutes()); };
const plJour = t => { try { return new Date(t).toLocaleDateString(undefined, { timeZone: plZ(), weekday: 'short', day: '2-digit', month: '2-digit' }); } catch (x) { return plP2(plD(t).getUTCDate()) + '/' + plP2(plD(t).getUTCMonth() + 1); } };
const plJourU = t => { const d = new Date(t); return plP2(d.getUTCDate()) + '/' + plP2(d.getUTCMonth() + 1); };
function plZone() { try { return Intl.DateTimeFormat().resolvedOptions().timeZone || ''; } catch (x) { return ''; } }
// The date-time fields are read in the displayed zone.
function plInstant(id) {
  const m = v(id); if (!m) return NaN;
  const n = Date.parse(m + ':00Z'); if (isNaN(n)) return NaN;
  return n - plOff(n - plOff(n));
}
function plFuseauListe() {
  const s = g('pl-fuseau');
  s.innerHTML = '<option value="">Automatique (' + esc(plZone() || plFuseauSys || 'système') + ')</option><option value="choisir">Choisir…</option>';
  g('pl-fuseau-liste').innerHTML = plFuseauIds.map(i => '<option value="' + esc(i) + '">').join('');
  s.value = plFuseau ? 'choisir' : '';
  g('pl-fuseau-id').hidden = !plFuseau; g('pl-fuseau-id').value = plFuseau;
  txt('pl-zone', plZ());
}
// Changing the zone keeps the same instants: the fields are re-written in the new zone.
function plFuseauApplique(nouveau) {
  const de = plInstant('pl-de'), a = plInstant('pl-a');
  plFuseau = nouveau; plFuseauListe();
  if (!isNaN(de)) g('pl-de').value = plLocal(de);
  if (!isNaN(a)) g('pl-a').value = plLocal(a);
  plUtcEtiquettes();
  fetch('api/planning/fuseau?id=' + encodeURIComponent(nouveau), { method: 'POST' }).catch(() => {});
}
function plFuseauChange() {
  if (v('pl-fuseau') === '') plFuseauApplique('');
  else { g('pl-fuseau-id').hidden = false; g('pl-fuseau-id').focus(); }
}
function plFuseauChoisi() {
  const id = v('pl-fuseau-id').trim();
  if (id && plFuseauIds.includes(id)) plFuseauApplique(id); else txt('pl-etat', 'fuseau inconnu : choisis dans la liste (ex. Europe/Madrid)');
}
function plUtcEtiquettes() {
  [['pl-de', 'pl-de-u'], ['pl-a', 'pl-a-u']].forEach(([i, u]) => { const t = plInstant(i); txt(u, isNaN(t) ? '' : plJourU(t) + ' ' + plHu(t) + ' UTC'); });
}
async function planningOuvre() {
  plVue(plVueChoisie);
  if (!plFuseauIds.length) {
    try { const f = await (await fetch('api/planning/fuseaux')).json(); plFuseauIds = f.ids || []; plFuseau = f.choix || ''; plFuseauSys = f.systeme || ''; } catch (x) {}
  }
  plFuseauListe();
  if (!g('pl-de').value) {
    let de = null, a = null, mn = null;
    try { de = localStorage.getItem('pl-de'); a = localStorage.getItem('pl-a'); mn = localStorage.getItem('pl-min'); } catch (x) {}
    const h0 = Math.ceil(Date.now() / 3600000) * 3600000;
    g('pl-de').value = de || plLocal(h0); g('pl-a').value = a || plLocal(h0 + 12 * 3600000);
    if (mn) g('pl-min').value = mn;
    g('pl-de').oninput = g('pl-a').oninput = plUtcEtiquettes;
  }
  plUtcEtiquettes();
  plLieuRecharge();
  if (!plSats.length) {
    try { plSats = await (await fetch('api/planning/satellites')).json(); } catch (x) { plSats = []; }
    let m = null; try { m = JSON.parse(localStorage.getItem('pl-sats') || 'null'); } catch (x) {}
    plCoches = new Set(Array.isArray(m) ? m : plSats.filter(s => s.fav).map(s => s.catnum));
    plListe();
  }
}
function plListe() {
  const q = v('pl-cherche').toUpperCase().replace(/[^A-Z0-9]/g, '');
  const l = plSats.slice().sort((a, b) => (plCoches.has(b.catnum) - plCoches.has(a.catnum)) || (b.fav - a.fav) || a.nom.localeCompare(b.nom))
    .filter(s => !q || s.nom.toUpperCase().replace(/[^A-Z0-9]/g, '').includes(q));
  g('pl-sats').innerHTML = l.map(s => '<label title="' + esc(s.nom) + '"><input type="checkbox" ' + (plCoches.has(s.catnum) ? 'checked ' : '') + 'onchange="plBascule(' + s.catnum + ',this.checked)">' +
    (s.fav ? '★ ' : '') + esc(s.nom) + '</label>').join('') || '<span class="petit">aucun satellite</span>';
  txt('pl-nb', plCoches.size + ' coché(s)');
}
function plBascule(n, on) { if (on) plCoches.add(n); else plCoches.delete(n); txt('pl-nb', plCoches.size + ' coché(s)'); }
function plChoix(k) {
  const q = v('pl-cherche').toUpperCase().replace(/[^A-Z0-9]/g, '');
  const visibles = plSats.filter(s => !q || s.nom.toUpperCase().replace(/[^A-Z0-9]/g, '').includes(q));
  if (k === 'fav') plCoches = new Set(plSats.filter(s => s.fav).map(s => s.catnum));
  else if (k === 'aucun') plCoches = new Set();
  else visibles.forEach(s => plCoches.add(s.catnum));
  plListe();
}
// The passes as a frieze (the Calendrier's planning look, its .cld-pl styles): one lane a satellite, the window's hours across.
let plDernier = null, plVueChoisie = 'frise';
try { if (localStorage.getItem('pl-vue') === 'table') plVueChoisie = 'table'; } catch (x) {}
const PL_COUL = ['#3FE0C8', '#FFB454', '#B07CFF', '#6F8CFF', '#FF7AA8', '#5BD68A', '#FFD166', '#4FC3F7', '#FF8A65', '#C5E1A5', '#E57373', '#80CBC4'];
function plVue(k) {
  plVueChoisie = k === 'table' ? 'table' : 'frise';
  try { localStorage.setItem('pl-vue', plVueChoisie); } catch (x) {}
  g('pl-frise').hidden = plVueChoisie !== 'frise'; g('pl-table').hidden = plVueChoisie === 'frise';
  document.querySelectorAll('#pl-vues button').forEach(b => b.classList.toggle('actif', b.dataset.v === plVueChoisie));
  if (plVueChoisie === 'frise') plFrise();
}
function plFrise() {
  const z = g('pl-frise'), j = plDernier; if (!z) return;
  if (!j) { z.innerHTML = '<div class="cld-pl-vide">Choisis la fenêtre et les satellites, puis « Afficher les passages ».</div>'; return; }
  const ps = j.passages || [];
  if (!ps.length) { z.innerHTML = '<div class="cld-pl-vide">Aucun passage dans cette fenêtre.</div>'; return; }
  // From the hour before the first pass to the hour after the last: the scale follows the length (a day stays readable, a month stays light).
  const H = 3600000, d0 = Math.floor(Math.min(j.de, ps[0].aos) / H) * H, d1 = Math.ceil(Math.max.apply(null, ps.map(p => p.los)) / H) * H, lg = Math.max(1, (d1 - d0) / H);
  const PXH = lg <= 12 ? 260 : lg <= 48 ? 130 : 60, W = Math.round(lg * PXH), pas = PXH >= 130 ? 1 : 6;
  const X = ms => (ms - d0) / H * PXH;
  const lignes = [], parSat = {};
  ps.forEach(p => { const k = p.catnum || p.sat; if (!parSat[k]) { parSat[k] = { nom: p.sat, c: PL_COUL[(Number(p.catnum) || 0) % PL_COUL.length], l: [] }; lignes.push(parSat[k]); } parSat[k].l.push(p); });
  let t = '<div class="cld-pl-in" style="width:' + (150 + W) + 'px;--pxh:' + (PXH * pas) + 'px"><div class="cld-pl-axe"><div class="cld-pl-coin">' + lignes.length + ' satellite' + (lignes.length > 1 ? 's' : '') + ' · ' + ps.length + ' passage' + (ps.length > 1 ? 's' : '') + '</div>';
  let jour = '';
  for (let h = 0; h < lg; h += pas) {
    const ms = d0 + h * H, jj = plJour(ms), neuf = jj !== jour; jour = jj;
    t += '<div class="h" style="width:' + (PXH * pas) + 'px">' + (neuf ? jj + ' ' : '') + plHl(ms) + '</div>';
  }
  t += '</div>';
  lignes.forEach(r => {
    t += '<div class="cld-pl-l"><div class="cld-pl-nom" style="--c:' + r.c + '" title="' + esc(r.nom) + '"><i></i>' + esc(r.nom) + '</div><div class="cld-pl-piste" style="width:' + W + 'px">' + r.l.map(p => {
      const e = Math.max(0.06, Math.min(1, p.el / 90)), w = Math.max(PXH >= 130 ? 30 : 12, X(p.los) - X(p.aos));
      const tt = p.sat + ' · ' + plJour(p.aos) + ' ' + plHl(p.aos) + ' → ' + plHl(p.los) + ' · ' + p.el + '° max · az ' + p.azAos + '° → ' + p.azLos + '°' + (p.chevauche.length ? ' · en même temps : ' + p.chevauche.map(c => c.sat).join(', ') : '');
      return '<div class="cld-pb' + (p.los < Date.now() ? ' passe' : '') + '" style="--c:' + r.c + ';left:' + X(p.aos).toFixed(1) + 'px;width:' + w.toFixed(1) + 'px" title="' + esc(tt) + '">' +
        '<svg viewBox="0 0 100 40" preserveAspectRatio="none"><path d="M4,30 Q50,' + (30 - 52 * e).toFixed(1) + ' 96,30" fill="none" stroke="rgba(255,255,255,.92)" stroke-width="3" stroke-linecap="round" vector-effect="non-scaling-stroke"/></svg>' + (w >= 26 ? '<b>' + p.el + '°</b>' : '') + '</div>';
    }).join('') + '</div></div>';
  });
  const now = Date.now();
  if (now >= d0 && now < d1) t += '<div class="cld-pl-now" style="left:' + (150 + X(now)).toFixed(1) + 'px"></div>';
  z.innerHTML = t + '</div>';
  z.scrollLeft = Math.max(0, X(Math.max(d0, Math.min(now, ps[0].aos)) ) - 40);
}
async function plCalcule() {
  const de = plInstant('pl-de'), a = plInstant('pl-a');
  if (isNaN(de) || isNaN(a)) { txt('pl-etat', 'dates à renseigner'); return; }
  if (a <= de) { txt('pl-etat', 'la fin doit suivre le début'); return; }
  if (!plCoches.size) { txt('pl-etat', 'coche au moins un satellite'); return; }
  try { localStorage.setItem('pl-de', g('pl-de').value); localStorage.setItem('pl-a', g('pl-a').value); localStorage.setItem('pl-min', v('pl-min')); localStorage.setItem('pl-sats', JSON.stringify([...plCoches])); } catch (x) {}
  const lp = plLieuParams();
  if (lp === false) { plLieuSaisie(); txt('pl-etat', 'lieu invalide'); return; }
  txt('pl-etat', 'calcul…'); g('pl-calcule').disabled = true;
  let j = null;
  const qs = 'de=' + de + '&a=' + a + '&minEl=' + encodeURIComponent(v('pl-min') || 10) + '&sats=' + [...plCoches].join(',') + '&tz=' + encodeURIComponent(plZ()) + (lp || '');
  try { j = await (await fetch('api/planning?' + qs)).json(); } catch (x) {}
  g('pl-calcule').disabled = false;
  if (!j || !j.ok) { txt('pl-etat', j && j.erreur ? j.erreur : 'échec'); return; }
  plTexte = j.texte; plQuery = qs; plPartageJ = j.partage || null;
  const al = g('pl-alerte');
  if (j.avertissement) { al.hidden = false; al.className = 'pl-alerte' + (j.niveau === 'VIEUX' ? ' vieux' : ''); al.textContent = '⚠ ' + j.avertissement; }
  else if (j.tle && j.tle.length) { al.hidden = false; al.className = 'pl-alerte'; al.style.borderColor = ''; al.textContent = 'TLE à jour : le plus ancien a ' + Math.max(...j.tle.map(t => t.ageFinJ || 0)).toFixed(1) + ' j à la fin de la fenêtre.'; }
  else al.hidden = true;
  if (j.partage) { g('pl-t-wa').value = j.partage.wa; g('pl-t-x').value = j.partage.x; plNx(); }
  txt('pl-etat', j.passages.length + ' passage(s)'); txt('pl-titre', 'Passages · ' + j.passages.length + (j.lieu ? ' · Lieu : ' + j.lieu : ''));
  g('pl-liste').innerHTML = j.passages.map(p => '<tr><td><b>' + esc(p.sat) + '</b>' + (p.chevauche.length ? '<span class="pl-chev" title="Au même moment">⚠ avec ' + p.chevauche.map(c => esc(c.sat)).join(', ') + '</span>' : '') + '</td>' +
    '<td>' + plJour(p.aos) + ' ' + plHl(p.aos) + '<span class="pl-u">' + plJourU(p.aos) + ' ' + plHu(p.aos) + ' UTC</span></td>' +
    '<td>' + plHl(p.tca) + '<span class="pl-u">' + plHu(p.tca) + ' UTC</span></td>' +
    '<td>' + plHl(p.los) + '<span class="pl-u">' + plHu(p.los) + ' UTC</span></td>' +
    '<td>' + duree(p.los - p.aos) + '</td><td>' + p.el + '°</td><td>' + p.azAos + '° → ' + p.azLos + '°</td>' +
    '<td class="petit">' + (p.freq.length ? p.freq.map(esc).join('<br>') : '—') + '</td></tr>').join('') ||
    '<tr><td colspan="8" class="petit">aucun passage dans cette fenêtre</td></tr>';
  g('pl-texte').textContent = plTexte;
  plDernier = { de: de, a: a, passages: j.passages }; plVue(plVueChoisie);
  ['pl-copie', 'pl-fichier', 'pl-imprime', 'pl-pdf', 'pl-png', 'pl-wa', 'pl-x', 'pl-cwa', 'pl-cx'].forEach(i => g(i).disabled = false);
}
async function plCopie() { txt('pl-copie-etat', (await ckCopieTexte(plTexte)) ? 'copié' : 'copie impossible : ouvre « Texte à remettre » et copie à la main'); setTimeout(() => txt('pl-copie-etat', ''), 4000); }
function plFichier() { enregistreTexte('planning-' + g('pl-de').value.slice(0, 10) + '.txt', plTexte); }
/** A text saved as a file (the Planning's, the Sked's). */
function enregistreTexte(nom, t) {
  const b = new Blob([t], { type: 'text/plain;charset=utf-8' }), a = document.createElement('a');
  a.href = URL.createObjectURL(b); a.download = nom; document.body.appendChild(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(a.href), 2000);
}
function plFiche(f) {
  if (!plQuery) return;
  if (!window.open('api/planning/fiche.' + f + '?' + plQuery + (f === 'png' ? '&dl=1' : ''), '_blank')) txt('pl-copie-etat', 'fenêtre bloquée par le navigateur');
}
function plNx() { const n = [...g('pl-t-x').value].length; txt('pl-nx', n + '/280 pour X'); g('pl-nx').style.color = n > 280 ? 'var(--rouge, #d33)' : ''; }
// The share pages open prefilled with the (possibly edited) text; nothing is sent from here.
function plPartage(k) { if (!partagePrerempli(k, g(k === 'wa' ? 'pl-t-wa' : 'pl-t-x').value)) txt('pl-copie-etat', 'fenêtre bloquée par le navigateur'); }
/** WhatsApp's or X's share page opened with [t] (false: the window was blocked); nothing is sent from here. */
function partagePrerempli(k, t) {
  const u = (k === 'wa' ? 'https://wa.me/?text=' : 'https://twitter.com/intent/tweet?text=') + encodeURIComponent(t);
  return !!window.open(u, '_blank', 'noopener');
}
async function plCopieTexte(k) { txt('pl-copie-etat', (await ckCopieTexte(g(k === 'wa' ? 'pl-t-wa' : 'pl-t-x').value)) ? 'copié' : 'copie impossible : copie à la main dans « Textes de partage »'); setTimeout(() => txt('pl-copie-etat', ''), 4000); }
function plImprime() { if (!imprimeTexte('Planning de passages', plTexte)) txt('pl-copie-etat', 'fenêtre bloquée par le navigateur'); }
/** [t] printed from a window of its own (false: blocked). */
function imprimeTexte(titre, t) {
  const w = window.open('', '_blank'); if (!w) return false;
  w.document.write('<!doctype html><meta charset="utf-8"><title>' + esc(titre) + '</title><pre style="font:13px/1.35 ui-monospace,Consolas,monospace;white-space:pre-wrap">' + esc(t) + '</pre>');
  w.document.close(); w.focus(); w.print(); return true;
}
"""
}

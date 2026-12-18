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
 * The « Sked » tab as a part of its own: the windows two stations share
 * (`api/sked`), each replayed on the map or on the Orbites globe
 * (`api/sked/trace`), with both skies. SatMe-PC's page ([PagePc]) and the
 * F4IOZ web site (module `site`) both put it in.
 *
 * What the host page gives the script: `g`, `v`, `txt`, `enc`, `esc`, `hm`,
 * `jourHeure`, `duree`, `polaire`, `utc`, `post`; `E` (the station:
 * `indicatif`, `locator`, `suivi`), `tous` and `chargeSatellites()`; the map
 * tiles (`qTuile`, `wyq`); [OrbitesJs]; and [VideoSkedJs]'s `kfFormats`,
 * `kfAnime`, `filmeSked` (the video, SatMe-PC's alone). `skedAgenda(i)`,
 * when the page has one, adds the agenda's button to each window;
 * `skedMoi()`, when it has one, adds « my » station to the routes' query
 * (`&moi=JN18FS`: the web site, where anyone is « me »).
 *
 * `skedPlus()`, when the page has one and it says true (SatMe-PC), adds what
 * the Planning has: several satellites at once, the other station's
 * callsign, a panel over the page telling a window in full
 * (`api/sked/detail`), skeds ticked and planned into the agenda
 * (`api/agenda/skeds`), their sheet, calendar file and texts to share
 * (`api/skeds/…`, the Planning's own outputs). Without it the tab is as it
 * was (the web site, the phone).
 */
object OngletSked {

    /** The tab's markup (`#v-sked`). */
    const val HTML = """<div class="vue" id="v-sked" hidden>
<div class="grille2" id="k-grille">
  <div class="k-gauche">
    <div class="carte">
      <div class="t">Sked avec une autre station</div>
      <div class="ligne" style="margin-top:0"><input id="k-loc" placeholder="Son locator (IN80, FN31…)" style="text-transform:uppercase"><input id="k-ind" placeholder="Son indicatif" aria-label="Son indicatif" maxlength="16" style="text-transform:uppercase;max-width:140px" hidden></div>
      <div class="ligne" id="k-sat-l"><select id="k-sat"></select></div>
      <div class="ligne" id="k-de-l" hidden><label for="k-de" class="petit" style="min-width:42px">Début</label><input type="datetime-local" id="k-de"><span class="petit" id="k-de-u"></span></div>
      <div class="ligne" id="k-a-l" hidden><label for="k-a" class="petit" style="min-width:42px">Fin</label><input type="datetime-local" id="k-a"><span class="petit" id="k-a-u"></span></div>
      <div class="ligne"><span class="petit">Il voit au-dessus de</span><input id="k-min" value="0" style="max-width:60px"><span class="petit">°</span>
        <button class="primaire" id="k-go" onclick="calculeSked()">Chercher</button><button id="k-annule" onclick="annuleSked()" hidden>Annuler</button></div>
      <div class="petit aide" style="margin-top:6px">Les fenêtres des 48 h où vous voyez tous deux le satellite (une minute au moins), avec l'élévation maximale de chaque côté. ▶ les rejoue sur la carte.</div>
      <div class="petit aide" id="k-aide-plus" hidden>Avec Début et Fin (jusqu'à <span id="k-jmax">90</span> jours ; au-delà de 30, les éléments orbitaux vieillissent et le calcul est plus long), la recherche couvre cette période pour tous les satellites cochés. Un clic sur une fenêtre ouvre ses informations ; cochez-en pour les planifier ou les exporter.</div>
      <div class="etat" id="k-etat"></div>
    </div>
    <div class="carte k-sats-c" id="k-sats-c" hidden>
      <div class="ligne" style="margin-top:0;flex-wrap:wrap">
        <span class="t" style="margin:0">Satellites</span>
        <button onclick="kChoix('fav')" title="Cocher seulement mes favoris">★ Favoris</button>
        <button onclick="kChoix('aucun')">Aucun</button>
        <button onclick="kChoix('tous')" title="Cocher tous ceux qui sont affichés">Tous</button>
        <input id="k-cherche" placeholder="Filtrer…" style="max-width:110px" oninput="kListe()">
        <span class="petit" id="k-nb"></span>
      </div>
      <div id="k-sats" class="k-sats"></div>
    </div>
    <div class="carte k-fenetres">
      <div class="k-outils" id="k-outils" hidden>
        <div class="ligne" style="margin-top:0;flex-wrap:wrap">
          <b class="petit" id="k-nsel">0 coché</b>
          <input id="k-note" placeholder="Note (fréquence, mode…)" aria-label="Note du sked" maxlength="300" style="flex:1;min-width:120px">
          <select id="k-avance" aria-label="Rappel" title="Le rappel de l’agenda avant le début du sked" style="flex:none;width:auto"><option value="5">rappel 5 min</option><option value="10" selected>rappel 10 min</option><option value="15">rappel 15 min</option><option value="30">rappel 30 min</option><option value="60">rappel 1 h</option></select>
          <button class="primaire" id="k-planifie" onclick="kPlanifie()" disabled title="Mettre les skeds cochés à l’agenda, avec son indicatif, son locator, la note et le rappel">📅 Planifier</button>
          <span class="petit" id="k-plan-etat"></span>
        </div>
        <div class="ligne" style="flex-wrap:wrap">
          <span class="petit" title="Les skeds cochés, sinon toutes les fenêtres de la liste">Exporter :</span>
          <button class="primaire" id="k-pdf" onclick="kFiche('pdf')" disabled title="La fiche A4 du Planning : les fenêtres, mon polar plot et le Doppler pendant chacune, son côté (azimuts, élévation), l’âge des TLE">Fiche PDF</button>
          <button id="k-png" onclick="kFiche('png')" disabled title="Toute la fiche en une seule image à partager">Image PNG</button>
          <button id="k-ics" onclick="kIcs()" disabled title="Les skeds dans un fichier d’agenda (Google Agenda, Outlook, Thunderbird…), avec un rappel">Agenda .ics</button>
          <button id="k-copie" onclick="kCopie()" disabled>Copier le texte</button>
          <button id="k-fichier" onclick="kFichier()" disabled>Enregistrer .txt</button>
          <button id="k-imprime" onclick="kImprime()" disabled>Imprimer</button>
        </div>
        <div class="ligne" style="flex-wrap:wrap">
          <span class="petit" title="Rien n'est envoyé : la page de partage s'ouvre préremplie">Partager :</span>
          <button id="k-wa" onclick="kPartage('wa')" disabled>WhatsApp</button>
          <button id="k-x" onclick="kPartage('x')" disabled>X</button>
          <button id="k-cwa" onclick="kCopieTexte('wa')" disabled>Copier WhatsApp</button>
          <button id="k-cx" onclick="kCopieTexte('x')" disabled>Copier X</button>
          <span class="petit" id="k-copie-etat"></span>
        </div>
      </div>
      <div class="k-table"><table><thead><tr><th id="k-th-c" hidden><input type="checkbox" id="k-tout" onchange="kCocheTout(this.checked)" aria-label="Tout cocher" title="Tout cocher"></th><th id="k-th-sat" hidden>Satellite</th><th>Début</th><th>Fin</th><th>Durée</th><th>Moi</th><th>Lui</th><th></th></tr></thead><tbody id="k-liste"></tbody></table></div>
      <details class="k-textes" id="k-textes" hidden><summary>Textes (modifiables)</summary>
        <div class="k-deux"><textarea id="k-t-wa" rows="4" aria-label="Texte WhatsApp"></textarea><textarea id="k-t-x" rows="4" aria-label="Texte X" oninput="kNx()"></textarea></div>
        <div class="petit" id="k-nx"></div>
        <pre id="k-texte"></pre></details>
    </div>
  </div>
  <div class="k-droite">
    <div class="carte" id="k-vide"><div class="petit aide-texte k-vide-t">Cherche les fenêtres communes avec une station : la première se rejoue ici, les deux ciels et la carte.</div></div>
    <div class="carte" id="k-anim" hidden>
      <div class="ligne" style="margin-top:0;flex-wrap:wrap">
        <span class="t" id="k-titre" style="margin:0"></span>
        <button id="k-joue" onclick="basculeSked()" style="min-width:44px">⏸</button>
        <input type="range" id="k-curseur" min="0" max="1000" value="0" style="flex:1;min-width:160px">
        <span id="k-heure" style="font-variant-numeric:tabular-nums;min-width:70px"></span>
        <span id="k-ensemble" class="petit"></span>
        <span class="bascule-c" role="group" aria-label="Rejouer sur"><button id="k-b-carte" onclick="vueSked('carte')" title="Le sked rejoué sur la carte">Carte</button><button id="k-b-globe" onclick="vueSked('globe')" title="Le sked rejoué sur le globe de l’onglet Orbites, avec ses rendus et ses réglages">Globe</button></span>
        <button id="k-video" onclick="videoSked()" title="Le sked rejoué en vidéo (MP4), à envoyer à l'autre station : sur la carte ou sur le globe, comme affiché (le globe avec son rendu, sa caméra et ses réglages)">Vidéo</button>
        <select id="k-video-format" style="flex:none;width:auto" aria-label="Format de la vidéo" title="Le format de la vidéo : l'écran (16:9) ou un téléphone debout (9:16) ; le globe animé en 1920×1080, 1280×720 ou 1080×1920" onchange="try { localStorage.setItem('sked-video-format', this.value); } catch (x) {}"><option value="paysage">16:9</option><option value="paysage720" hidden disabled>16:9 · 720p</option><option value="telephone">9:16</option></select>
        <label id="k-anime-l" class="petit" style="flex:none;white-space:nowrap" hidden title="La vidéo filmée par le navigateur sur le vrai globe de la page (relief, nuages, monuments, décor animé, le rendu et la caméra des Réglages du globe) au lieu d’être dessinée par SatMe : 24 s du passage et 3 s de la fenêtre. Gardez l’onglet visible pendant l’enregistrement ; SatMe-PC en fait ensuite un MP4."><input type="checkbox" id="k-anime"> Globe animé (comme à l’écran)</label>
        <span class="petit" id="k-video-etat"></span>
      </div>
      <details class="k-reglages" id="k-reglages" hidden><summary>Réglages du globe</summary><div id="k-reglages-c"></div></details>
      <div class="petit" id="k-globe-etat"></div>
      <div class="k-corps">
        <canvas id="k-carte" title="Glisser pour déplacer, molette pour zoomer, double-clic pour recadrer"></canvas>
        <canvas id="k-globe" hidden title="Glisser pour tourner, molette pour zoomer, double-clic pour recadrer" aria-label="Le sked rejoué sur le globe"></canvas>
        <div class="k-ciels">
          <div><div class="petit" id="k-lmoi">Moi</div><svg id="k-cmoi" viewBox="-112 -112 224 224"></svg></div>
          <div><div class="petit" id="k-llui">Lui</div><svg id="k-clui" viewBox="-112 -112 224 224"></svg></div>
        </div>
      </div>
      <div class="petit aide" style="margin-top:6px">En vert, la fenêtre où vous voyez tous deux le satellite ; la zone claire autour du satellite est la partie de la Terre qui le voit à cet instant.</div>
    </div>
  </div>
</div>
<dialog id="k-info" class="dlg-mt k-info" aria-labelledby="k-info-t" onclick="if (event.target === this) this.close()">
  <div class="ligne" style="margin-top:0"><b id="k-info-t"></b><span class="petit" id="k-info-s"></span><button class="discret" style="margin-left:auto" onclick="g('k-info').close()" aria-label="Fermer" title="Fermer (Échap)">✕</button></div>
  <div id="k-info-c"></div>
</dialog>
</div>"""

    /** Its styles. */
    const val CSS = """  #k-grille { grid-template-columns:minmax(380px,1fr) minmax(420px,1.7fr); }
  .k-fenetres { max-height:360px; overflow:auto; }
  #k-grille.k-plus { grid-template-columns:minmax(560px,1.2fr) minmax(420px,1.3fr); }
  .k-sats { max-height:300px; overflow:auto; display:grid; grid-template-columns:repeat(auto-fill,minmax(130px,1fr)); grid-auto-rows:max-content; gap:3px 10px; margin-top:6px; }
  .k-sats label { display:flex; gap:5px; align-items:center; min-height:20px; font-size:var(--fs-s); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .k-outils .ligne { gap:5px; margin-top:4px; }
  .k-outils button { padding:3px 8px; font-size:var(--fs-s); }
  .k-table { overflow:auto; margin-top:6px; }
  .k-table th { position:sticky; top:0; background:var(--s2); z-index:1; }
  .k-table tr.k-ligne { cursor:pointer; }
  .k-table tr.k-ligne:hover td { background:color-mix(in srgb, var(--cyan, #3FE0C8) 7%, transparent); }
  .k-sat-n { white-space:nowrap; font-weight:700; }
  .k-sat-n i { display:inline-block; width:8px; height:8px; border-radius:50%; background:var(--c); margin-right:5px; }
  .k-textes { margin-top:6px; font-size:var(--fs-s); }
  .k-textes pre { max-height:18vh; overflow:auto; white-space:pre-wrap; font-size:var(--fs-xs); }
  .k-deux { display:grid; grid-template-columns:1fr 1fr; gap:8px; margin-top:6px; }
  .k-deux textarea { width:100%; font-size:var(--fs-xs); resize:none; }
  .k-info { width:min(900px,96vw); }
  .k-info-g { display:grid; grid-template-columns:minmax(0,1.25fr) minmax(0,1fr); gap:12px; margin-top:8px; }
  .k-info table { width:100%; font-size:var(--fs-s); border-collapse:collapse; }
  .k-info th, .k-info td { padding:3px 6px; text-align:left; border-bottom:1px solid var(--ligne); font-variant-numeric:tabular-nums; }
  .k-info th { color:var(--texte-3); font-weight:600; }
  .k-info .k-u { display:block; color:var(--texte-3); font-size:var(--fs-xs); }
  .k-info-ciels { display:grid; grid-template-columns:1fr 1fr; gap:8px; }
  .k-info-ciels svg { width:100%; display:block; }
  .k-info-dop { width:100%; height:70px; display:block; margin-top:4px; }
  .k-info-bas { display:flex; gap:8px; flex-wrap:wrap; margin-top:10px; }
  @media (max-width:760px) { .k-info-g { grid-template-columns:minmax(0,1fr); } }
  @media (min-width:1101px) and (min-height:600px) {
    #k-grille.k-plus { height:100%; }
    /* The search and the satellites side by side (the list 300 px high), the windows below on the whole width. */
    #k-grille.k-plus .k-gauche { display:grid; grid-template-columns:minmax(0,1fr) minmax(0,1fr); grid-template-rows:auto minmax(0,1fr); column-gap:var(--gap-carte, 10px); min-height:0; }
    #k-grille.k-plus .k-gauche > .carte:first-child { grid-column:1; grid-row:1; }
    #k-grille.k-plus .k-sats-c { grid-column:2; grid-row:1; min-width:0; }
    #k-grille.k-plus .k-gauche > .carte:first-child:has(+ .k-sats-c[hidden]) { grid-column:1 / -1; }
    #k-grille.k-plus .k-sats { height:300px; max-height:none; }
    #k-grille.k-plus .k-fenetres { grid-column:1 / -1; grid-row:2; min-height:0; max-height:none; overflow:hidden; display:flex; flex-direction:column; margin-bottom:0; }
    #k-grille.k-plus .k-table { flex:1; min-height:0; }
  }
  .k-corps { display:flex; gap:12px; flex-wrap:wrap; margin-top:10px; }
  #k-carte, #k-globe { flex:3; min-width:320px; height:460px; border-radius:var(--r2); cursor:grab; touch-action:none; }
  .k-reglages { margin-top:8px; font-size:var(--fs-s); }
  .k-reglages summary { cursor:pointer; color:var(--texte2, var(--texte-2)); }
  #k-reglages-c { display:flex; flex-wrap:wrap; gap:6px 14px; align-items:center; margin-top:6px; }
  #k-reglages-c label { display:flex; align-items:center; gap:4px; }
  #k-reglages-c .k-montypes { flex-basis:100%; display:flex; flex-wrap:wrap; gap:2px 12px; }
  @media (max-width:1100px) { #k-grille.k-plus { grid-template-columns:minmax(0,1fr); } }
  @media (max-width:900px) { #k-grille { grid-template-columns:minmax(0,1fr); } }
  @media (max-width:760px) { #k-carte, #k-globe { min-width:0; flex-basis:100%; height:360px; } .k-ciels { max-width:none; flex-direction:row; } .k-ciels > div { flex:1; min-width:0; } }
  .k-ciels { flex:1; min-width:180px; max-width:240px; display:flex; flex-direction:column; gap:6px; }
  .k-ciels svg { width:100%; display:block; }
  .k-vide-t { padding:32px 16px; text-align:center; color:var(--texte-3); font-size:var(--fs-m); }"""

    /** The windows, their replay on the map and on the globe, the globe's settings. */
    const val JS = """// ------------------------------------------------------------------ skeds
let satsSked = '';
async function prepareSked() {
  if (!tous.length) await chargeSatellites();
  const cle = tous.map(s => s.catnum).join();
  if (cle !== satsSked) {
    satsSked = cle;
    g('k-sat').innerHTML = tous.map(s => '<option value="' + s.catnum + '">' + esc(s.nom) + '</option>').join('');
    if (E && E.suivi) g('k-sat').value = String(E.suivi.catnum);
  }
  try { const l = localStorage.getItem('sked-loc'); if (l && !v('k-loc')) g('k-loc').value = l; } catch (x) {}
  if (kPlus()) await preparePlus();
}
let K = [];
/* SatMe-PC's additions (the host's `skedPlus()`): several satellites, a period, the panel, planning and exports. */
const kPlus = () => typeof skedPlus === 'function' && !!skedPlus();
let kSats = [], kCoches = new Set(), kSel = new Set(), kLoc = '', kPeriode = null, kPret = false;
const K_COUL = ['#3FE0C8', '#FFB454', '#B07CFF', '#6F8CFF', '#FF7AA8', '#5BD68A', '#FFD166', '#4FC3F7', '#FF8A65', '#C5E1A5', '#E57373', '#80CBC4'];
async function preparePlus() {
  g('k-grille').classList.add('k-plus');
  ['k-ind', 'k-sats-c', 'k-outils', 'k-th-c', 'k-th-sat', 'k-de-l', 'k-a-l', 'k-aide-plus', 'k-textes'].forEach(i => g(i).hidden = false);
  g('k-sat-l').hidden = true;
  if (kPret) { kUtc(); return; }
  kPret = true;
  try { const l = localStorage.getItem('sked-ind'); if (l && !v('k-ind')) g('k-ind').value = l; } catch (x) {}
  // The period: the Planning's fields, defaults and bounds (its helpers: plLocal, plInstant, its time zone).
  let de = null, a = null;
  try { de = localStorage.getItem('sked-de'); a = localStorage.getItem('sked-a'); } catch (x) {}
  const h0 = Math.ceil(Date.now() / 3600000) * 3600000;
  g('k-de').value = de && plInstant0(de) > Date.now() - 86400000 ? de : plLocal(h0);
  g('k-a').value = a && plInstant0(a) > plInstant('k-de') ? a : plLocal(h0 + 12 * 3600000);
  g('k-de').oninput = g('k-a').oninput = kUtc;
  kUtc();
  try { kSats = await (await fetch('api/planning/satellites')).json(); } catch (x) { kSats = []; }
  let m = null; try { m = JSON.parse(localStorage.getItem('sked-sats') || 'null'); } catch (x) {}
  kCoches = new Set(Array.isArray(m) && m.length ? m : E && E.suivi ? [E.suivi.catnum] : kSats.filter(s => s.fav).map(s => s.catnum));
  kListe();
}
// A saved field's value as an instant (the Planning's reading of its fields).
function plInstant0(val) { const n = Date.parse(val + ':00Z'); return isNaN(n) ? NaN : n - plOff(n - plOff(n)); }
function kUtc() { [['k-de', 'k-de-u'], ['k-a', 'k-a-u']].forEach(([i, u]) => { const t = plInstant(i); txt(u, isNaN(t) ? '' : plJourU(t) + ' ' + plHu(t) + ' UTC'); }); }
// The satellites ticked first, then the ★ favourites, then by name. Ticking a box does not move its row: the order is taken when the list is drawn.
function triSats(l, coches) {
  return l.slice().sort((a, b) => (coches.has(b.catnum) - coches.has(a.catnum)) || (b.fav - a.fav) || a.nom.localeCompare(b.nom));
}
function kListe() {
  const q = v('k-cherche').toUpperCase().replace(/[^A-Z0-9]/g, '');
  const l = triSats(kSats, kCoches).filter(s => !q || s.nom.toUpperCase().replace(/[^A-Z0-9]/g, '').includes(q));
  g('k-sats').innerHTML = l.map(s => '<label title="' + esc(s.nom) + '"><input type="checkbox" ' + (kCoches.has(s.catnum) ? 'checked ' : '') + 'onchange="kBascule(' + s.catnum + ',this.checked)">' +
    (s.fav ? '★ ' : '') + esc(s.nom) + '</label>').join('') || '<span class="petit">aucun satellite</span>';
  kNb();
}
function kNb() {
  txt('k-nb', kCoches.size + ' coché(s)');
  // The single choice kept in step (the first ticked), for whatever still reads it.
  const n = [...kCoches][0]; if (n != null && [...g('k-sat').options].some(o => o.value === String(n))) g('k-sat').value = String(n);
}
function kBascule(n, on) { if (on) kCoches.add(n); else kCoches.delete(n); kNb(); }
function kChoix(k) {
  const q = v('k-cherche').toUpperCase().replace(/[^A-Z0-9]/g, '');
  if (k === 'fav') kCoches = new Set(kSats.filter(s => s.fav).map(s => s.catnum));
  else if (k === 'aucun') kCoches = new Set();
  else kSats.filter(s => !q || s.nom.toUpperCase().replace(/[^A-Z0-9]/g, '').includes(q)).forEach(s => kCoches.add(s.catnum));
  kListe();
}
/* « My » station when the page says it (the web site: any locator, its own field), else the station's own. */
const skedIci = () => typeof skedMoi === 'function' ? skedMoi() : '';
let kRecherche = '';   // id of the search under way (the server stops it on Cancel)
function kOccupe(oui) { g('k-go').hidden = oui; g('k-annule').hidden = !oui; g('k-annule').disabled = false; }
async function annuleSked() {
  if (!kRecherche) return;
  g('k-annule').disabled = true; txt('k-etat', 'annulation…');
  try { await fetch('api/skeds/annule?id=' + kRecherche); } catch (x) {}
}
async function calculeSked() {
  if (kRecherche) return;
  const loc = v('k-loc').toUpperCase(); if (!loc) return;
  try { localStorage.setItem('sked-loc', loc); } catch (x) {}
  const plus = kPlus();
  let qp = '';
  if (plus) {
    // Several satellites over the period (the Planning's checks: dates given, the end after the start).
    const de = plInstant('k-de'), a = plInstant('k-a');
    if (isNaN(de) || isNaN(a)) { txt('k-etat', 'dates à renseigner'); return; }
    if (a <= de) { txt('k-etat', 'la fin doit suivre le début'); return; }
    if (!kCoches.size) { txt('k-etat', 'coche au moins un satellite'); return; }
    try { localStorage.setItem('sked-sats', JSON.stringify([...kCoches])); localStorage.setItem('sked-ind', v('k-ind').toUpperCase()); localStorage.setItem('sked-de', g('k-de').value); localStorage.setItem('sked-a', g('k-a').value); } catch (x) {}
    kPeriode = [de, a]; qp = '&de=' + de + '&a=' + a;
  }
  const longue = plus && kPeriode && kPeriode[1] - kPeriode[0] > 30 * 86400000;
  txt('k-etat', longue ? 'calcul d’une longue période, cela peut prendre un moment…' : 'calcul…');
  let j = null;
  kRecherche = plus ? Date.now().toString(36) + Math.random().toString(36).slice(2, 8) : '';
  if (plus) kOccupe(true);
  if (plus) { try { j = await (await fetch('api/skeds?id=' + kRecherche + '&catnums=' + [...kCoches].join(',') + '&loc=' + enc(loc) + '&minEl=' + enc(v('k-min')) + qp)).json(); } catch (x) {} }
  else try { j = await (await fetch('api/sked?catnum=' + g('k-sat').value + '&loc=' + enc(loc) + '&minEl=' + enc(v('k-min')) + skedIci())).json(); } catch (x) {}
  if (plus) { kRecherche = ''; kOccupe(false); }
  if (j && j.annule) { txt('k-etat', 'recherche annulée'); return; }
  if (!j || !j.ok) { txt('k-etat', j && j.erreur ? j.erreur : 'échec'); return; }
  K = j.fenetres;
  // One satellite asked: each window carries it, as when several are.
  const o = g('k-sat').selectedOptions[0];
  K.forEach(w => { if (!w.catnum) { w.catnum = +g('k-sat').value; w.sat = o ? o.textContent : ''; } });
  kLoc = loc; kSel = new Set();
  txt('k-etat', K.length + ' fenêtre(s) commune(s)' + (j.avertissement ? ' · ' + j.avertissement : ''));
  kRendListe();
  if (K.length) rejoueSked(0); else { g('k-anim').hidden = true; g('k-vide').hidden = false; KT = null; }
}
function kRendListe() {
  const plus = kPlus(), coul = {};
  [...new Set(K.map(w => w.catnum))].forEach((n, k) => coul[n] = K_COUL[k % K_COUL.length]);
  g('k-liste').innerHTML = K.map((w, i) => '<tr' + (plus ? ' class="k-ligne" onclick="kInfo(' + i + ')" title="Les informations du passage"' : '') + '>' +
    (plus ? '<td><input type="checkbox" ' + (kSel.has(i) ? 'checked ' : '') + 'onclick="event.stopPropagation()" onchange="kCoche(' + i + ',this.checked)" aria-label="Choisir ce sked"></td>' +
      '<td class="k-sat-n" style="--c:' + coul[w.catnum] + '"><i></i>' + esc(w.sat || '') + '</td>' : '') +
    '<td>' + jourHeure(w.de) + '</td><td>' + hm(w.a) + '</td><td>' + duree(w.a - w.de) +
    '</td><td>' + w.elMoi + '° · az ' + w.azMoi + '°</td><td>' + w.elAutre + '° · az ' + w.azAutre + '°</td><td style="white-space:nowrap" onclick="event.stopPropagation()"><button title="Rejouer sur la carte" onclick="rejoueSked(' + i + ')">▶</button> ' +
    (plus ? '<button title="Les informations du passage" onclick="kInfo(' + i + ')">ⓘ</button> ' : '') +
    (typeof skedAgenda === 'function' ? '<button title="Mettre à l’agenda" onclick="skedAgenda(' + i + ')">📅</button>' : '') + '</td></tr>').join('') ||
    '<tr><td colspan="8" class="petit">' + (plus ? 'aucune fenêtre commune sur la période' : 'aucune fenêtre commune en 48 h') + '</td></tr>';
  kMajSel();
}
// The sked replayed: both skies and the map, as on the phone.
let KT = null, kF = 0, kJoue = false, kAvant = 0, kId = 0;
const K_DUREE = 15000;   // one full replay, ms
async function rejoueSked(i) {
  const w = K[i];
  let j = null;
  try { j = await (await fetch('api/sked/trace?catnum=' + w.catnum + '&loc=' + enc(kLoc || v('k-loc')) + '&de=' + w.debutTrace + '&a=' + w.finTrace + skedIci())).json(); } catch (x) {}
  if (!j || !j.ok || !j.points.length) return;
  // Longitudes made continuous (from mine), so a track over the date line stays one line.
  let ref = j.moi.lon;
  j.points.forEach(p => { while (p[6] - ref > 180) p[6] -= 360; while (p[6] - ref < -180) p[6] += 360; ref = p[6]; });
  while (j.autre.lon - j.moi.lon > 180) j.autre.lon -= 360; while (j.autre.lon - j.moi.lon < -180) j.autre.lon += 360;
  KT = j; KT.w = w; KT.loc = (kLoc || v('k-loc')).toUpperCase(); KT.nom = w.sat || g('k-sat').selectedOptions[0].textContent; KT.id = ++kId;
  [...g('k-liste').rows].forEach((r, k) => r.classList.toggle('choisi', k === i));
  txt('k-titre', KT.nom + ' · ' + jourHeure(w.de) + ' → ' + hm(w.a));
  txt('k-lmoi', 'Moi' + (E && E.locator ? ' (' + E.locator + ')' : '') + ' · max ' + w.elMoi + '°');
  txt('k-llui', KT.loc + ' · max ' + w.elAutre + '°');
  g('k-anim').hidden = false; g('k-vide').hidden = true;
  kF = 0; kJoue = true; kAvant = 0; txt('k-joue', '⏸');
  majVueSked();
  requestAnimationFrame(boucleSked);
}
async function videoSked() {
  if (!KT) return;
  // « Globe animé »: the page's own globe filmed by the browser (VideoSkedJs).
  if (kfAnime()) { filmeSked(); return; }
  const w = KT.w;
  // As shown: the map, or the globe with the look, camera and settings chosen (the server draws them itself).
  let q = '&format=' + (g('k-video-format').value === 'telephone' ? 'telephone' : 'paysage');
  if (kVue === 'globe') q += '&vue=globe&style=' + enc(Orbites.styleActif()) + '&camera=' + enc(Orbites.cameraActive()) + '&detail=' + Orbites.detailActif() +
    '&villes=' + enc(Orbites.villesActives()) + '&etiquettes=' + enc(Orbites.etiquettesActives()) + '&monuments=' + enc(Orbites.monumentsActifs()) +
    '&montaille=' + Orbites.monumentsTailleActive() + '&traces=' + Orbites.tracesActives();
  const j = await post('api/sked/video?catnum=' + w.catnum + '&loc=' + enc(KT.loc) + '&de=' + w.de + '&a=' + w.a + '&debutTrace=' + w.debutTrace + '&finTrace=' + w.finTrace + q);
  if (j && j.ok) suisVideoSked();
}
async function suisVideoSked() {
  let e = null;
  try { e = await (await fetch('api/sked/video')).json(); } catch (x) { return; }
  g('k-video').disabled = e.enCours;
  if (e.enCours) { txt('k-video-etat', 'vidéo ' + Math.round(e.progression * 100) + ' %'); setTimeout(suisVideoSked, 500); return; }
  if (e.erreur) { txt('k-video-etat', e.erreur); return; }
  if (e.nom) g('k-video-etat').innerHTML = '<a style="color:var(--cyan)" href="sked-video/' + encodeURIComponent(e.nom) + '">' + esc(e.nom) + '</a>';
}
function basculeSked() { kJoue = !kJoue; txt('k-joue', kJoue ? '⏸' : '▶'); if (kJoue) { kAvant = 0; if (kF >= 1) kF = 0; requestAnimationFrame(boucleSked); } }
function boucleSked(ts) {
  if (!kJoue || !KT) return;
  if (!g('v-sked').hidden) {
    if (kAvant) kF += (ts - kAvant) / K_DUREE;
    if (kF >= 1) kF = 0;
    dessineSked();
  }
  kAvant = ts;
  requestAnimationFrame(boucleSked);
}
g('k-curseur').oninput = () => { kF = (+g('k-curseur').value) / 1000; kJoue = false; txt('k-joue', '▶'); dessineSked(); };
/** The instant at [f] (0..1): time, my az/el, his az/el, lat, lon, altitude — interpolated. */
function instantSked(f) {
  const P = KT.points, t = P[0][0] + f * (P[P.length - 1][0] - P[0][0]);
  let k = 0; while (k < P.length - 2 && P[k + 1][0] <= t) k++;
  const a = P[k], b = P[Math.min(k + 1, P.length - 1)], u = b[0] > a[0] ? Math.max(0, Math.min(1, (t - a[0]) / (b[0] - a[0]))) : 0;
  const az = (x, y) => { let d = y - x; if (d > 180) d -= 360; if (d < -180) d += 360; return ((x + d * u) % 360 + 360) % 360; };
  const li = (x, y) => x + (y - x) * u;
  return [t, az(a[1], b[1]), li(a[2], b[2]), az(a[3], b[3]), li(a[4], b[4]), li(a[5], b[5]), li(a[6], b[6]), li(a[7], b[7])];
}
function cielSked(id, iAz, iEl, cour) {
  let s = '';
  for (const el of [0, 30, 60]) s += '<circle r="' + (100 * (1 - el / 90)) + '" fill="none" stroke="#22303B"/>';
  s += '<line x1="-100" y1="0" x2="100" y2="0" stroke="#22303B"/><line x1="0" y1="-100" x2="0" y2="100" stroke="#22303B"/>';
  for (const [t, x, y] of [['N', 0, -103], ['E', 104, 4], ['S', 0, 110], ['O', -104, 4]])
    s += '<text x="' + x + '" y="' + y + '" fill="#9AA7B4" font-size="8" text-anchor="middle">' + t + '</text>';
  const pts = KT.points.filter(p => p[iEl] >= 0), com = pts.filter(p => p[0] >= KT.w.de && p[0] <= KT.w.a);
  const ligne = (l, c, w, o) => l.length > 1 ? '<polyline fill="none" stroke="' + c + '" stroke-opacity="' + o + '" stroke-width="' + w + '" points="' +
    l.map(p => polaire(p[iAz], p[iEl]).map(x => x.toFixed(1)).join(',')).join(' ') + '"/>' : '';
  s += ligne(pts, '#3FE0C8', 1.4, .45) + ligne(com, '#5BD68A', 3, .9);
  if (pts.length) { const a = polaire(pts[0][iAz], pts[0][iEl]);
    s += '<text x="' + a[0].toFixed(1) + '" y="' + (a[1] - 4).toFixed(1) + '" fill="#3FE0C8" font-size="7" text-anchor="middle">AOS</text>'; }
  const az = cour[iAz], el = cour[iEl];
  if (el >= 0) { const p = polaire(az, el); s += '<circle cx="' + p[0].toFixed(1) + '" cy="' + p[1].toFixed(1) + '" r="5" fill="#FFB454" stroke="#06131A"/>'; }
  s += '<text x="-110" y="108" fill="' + (el >= 0 ? '#E8F0F7' : '#9AA7B4') + '" font-size="9">' + (el >= 0 ? 'az ' + Math.round(az) + '° · él ' + Math.round(el) + '°' : 'sous l’horizon (' + Math.round(el) + '°)') + '</text>';
  g(id).innerHTML = s;
}
function wxk(lon) { return (lon + 180) / 360; }
/** OpenStreetMap under canvas [c] for view [v] ({cx, cy, z}): the tiles drawn; the context and projections handed back. */
function fondCarte(c, v) {
  const w = c.clientWidth, h = c.clientHeight, dpr = window.devicePixelRatio || 1;
  if (c.width !== Math.round(w * dpr) || c.height !== Math.round(h * dpr)) { c.width = Math.round(w * dpr); c.height = Math.round(h * dpr); }
  const x = c.getContext('2d'); x.setTransform(dpr, 0, 0, dpr, 0, 0);
  x.fillStyle = '#AAD3DF'; x.fillRect(0, 0, w, h);
  const z = Math.max(0, Math.min(16, Math.floor(v.z))), ts = 256 * Math.pow(2, v.z - z), s = 256 * Math.pow(2, v.z);
  const n = 1 << z, ox = w / 2 - v.cx * s, oy = h / 2 - v.cy * s;
  for (let ty = Math.max(0, Math.floor(-oy / ts)); ty <= Math.min(n - 1, Math.floor((h - oy) / ts)); ty++)
    for (let tx = Math.floor(-ox / ts); tx <= Math.floor((w - ox) / ts); tx++) { const i = qTuile(z, tx, ty); if (i) x.drawImage(i, ox + tx * ts, oy + ty * ts, ts + 0.5, ts + 0.5); }
  return { x, w, h, px: lon => ox + wxk(lon) * s, py: lat => oy + wyq(lat) * s, boites: [] };
}
/** Drag, wheel and double-click on a map canvas. */
function attacheCarte(c, v, redessine, recadre, zMin) {
  let pres = null;
  c.addEventListener('pointerdown', ev => { c.setPointerCapture(ev.pointerId); pres = { x: ev.clientX, y: ev.clientY, cx: v.cx, cy: v.cy }; c.style.cursor = 'grabbing'; });
  c.addEventListener('pointermove', ev => { if (!pres) return; const s = 256 * Math.pow(2, v.z);
    v.cx = pres.cx - (ev.clientX - pres.x) / s; v.cy = Math.max(0, Math.min(1, pres.cy - (ev.clientY - pres.y) / s)); v.libre = true; redessine(); });
  c.addEventListener('pointerup', () => { pres = null; c.style.cursor = 'grab'; });
  c.addEventListener('wheel', ev => { ev.preventDefault(); const r = c.getBoundingClientRect(), s = 256 * Math.pow(2, v.z);
    const mx = v.cx + (ev.clientX - r.left - r.width / 2) / s, my = v.cy + (ev.clientY - r.top - r.height / 2) / s;
    v.z = Math.max(zMin || 0, Math.min(12, v.z + (ev.deltaY > 0 ? -0.35 : 0.35))); const s2 = 256 * Math.pow(2, v.z);
    v.cx = mx - (ev.clientX - r.left - r.width / 2) / s2; v.cy = my - (ev.clientY - r.top - r.height / 2) / s2; v.libre = true; redessine(); }, { passive: false });
  c.addEventListener('dblclick', () => { v.libre = false; recadre(); redessine(); });
  window.addEventListener('resize', redessine);
}
/** The earth that sees a satellite at [alt] km over [lat, lon], shaded, a turn each side too. */
function empreinte(m, lat, lon, alt) {
  const fp = cercle(lat, lon, Math.acos(6371 / (6371 + Math.max(150, alt)))), bord = fp.slice(0, 91), x = m.x;
  for (const d of [-360, 0, 360]) {
    x.fillStyle = 'rgba(63,224,200,.16)'; x.beginPath(); fp.forEach((p, k) => k ? x.lineTo(m.px(p[1] + d), m.py(p[0])) : x.moveTo(m.px(p[1] + d), m.py(p[0]))); x.closePath(); x.fill();
    traceCarte(m, bord.map(p => [p[0], p[1] + d]), 'rgba(20,120,110,.8)', 1.2);
  }
}
function traceCarte(m, l, couleur, larg, tirets) {
  if (l.length < 2) return; const x = m.x;
  x.strokeStyle = couleur; x.lineWidth = larg; x.setLineDash(tirets || []);
  x.beginPath(); l.forEach((p, k) => k ? x.lineTo(m.px(p[1]), m.py(p[0])) : x.moveTo(m.px(p[1]), m.py(p[0]))); x.stroke(); x.setLineDash([]);
}
function pointCarte(m, lat, lon, couleur, r, nom) {
  const x = m.x;
  x.fillStyle = couleur; x.strokeStyle = '#06131A'; x.lineWidth = 1.5; x.beginPath(); x.arc(m.px(lon), m.py(lat), r, 0, 7); x.fill(); x.stroke();
  if (m.boites) m.boites.push({ x: m.px(lon) - r, y: m.py(lat) - r, w: 2 * r, h: 2 * r });
  if (!nom) return;
  x.font = 'bold 12px Drapeaux,system-ui'; x.textAlign = 'left'; x.lineWidth = 3; x.strokeStyle = 'rgba(255,255,255,.85)';
  if (m.boites) m.boites.push({ x: m.px(lon) + r + 2, y: m.py(lat) - 18, w: x.measureText(nom).width + 2, h: 16 });
  x.strokeText(nom, m.px(lon) + r + 3, m.py(lat) - 5); x.fillStyle = '#06131A'; x.fillText(nom, m.px(lon) + r + 3, m.py(lat) - 5);
}
const KV = { cx: 0.5, cy: 0.35, z: 3 };
function cadreSked() {
  const c = g('k-carte'); if (!c.clientWidth || !KT) return;
  const pts = KT.points.filter(p => p[2] >= 0 || p[4] >= 0).map(p => [p[5], p[6]]);
  pts.push([KT.moi.lat, KT.moi.lon], [KT.autre.lat, KT.autre.lon]);
  const xs = pts.map(p => wxk(p[1])), ys = pts.map(p => wyq(p[0]));
  const x0 = Math.min(...xs), x1 = Math.max(...xs), y0 = Math.min(...ys), y1 = Math.max(...ys);
  KV.cx = (x0 + x1) / 2; KV.cy = (y0 + y1) / 2;
  KV.z = Math.max(1, Math.min(8, Math.log2(Math.min(c.clientWidth / 256 / Math.max(x1 - x0, 0.005), c.clientHeight / 256 / Math.max(y1 - y0, 0.005)) * 0.8)));
}
/** The points [lat, lon] at an angular radius [rho] (rad) around [lat0, lon0]: the footprint. */
function cercle(lat0, lon0, rho) {
  const f0 = lat0 * Math.PI / 180, out = [];
  for (let b = 0; b <= 360; b += 4) {
    const br = b * Math.PI / 180;
    const f = Math.asin(Math.sin(f0) * Math.cos(rho) + Math.cos(f0) * Math.sin(rho) * Math.cos(br));
    const dl = Math.atan2(Math.sin(br) * Math.sin(rho) * Math.cos(f0), Math.cos(rho) - Math.sin(f0) * Math.sin(f));
    let lon = lon0 + dl * 180 / Math.PI;
    // Continuous from the previous point: a footprint over a pole goes round the whole map.
    if (out.length) { const pr = out[out.length - 1][1]; while (lon - pr > 180) lon -= 360; while (lon - pr < -180) lon += 360; }
    out.push([f * 180 / Math.PI, lon]);
  }
  // Round the pole: closed along the map's top (or bottom) edge.
  const fin = out[out.length - 1][1], debut = out[0][1];
  if (Math.abs(fin - debut) > 180) { const pole = lat0 >= 0 ? 85 : -85; out.push([pole, fin], [pole, debut]); }
  return out;
}
function dessineSked() {
  if (!KT || g('v-sked').hidden) return;
  const cour = instantSked(kF);
  if (document.activeElement !== g('k-curseur')) g('k-curseur').value = Math.round(kF * 1000);
  txt('k-heure', hm(cour[0], true) + (utc() ? ' UTC' : ''));
  const moi = cour[2] >= 0, lui = cour[4] >= 0;
  g('k-ensemble').innerHTML = moi && lui ? '<b style="color:#5BD68A">vous le voyez tous deux</b>' : moi ? 'vous seul le voyez' : lui ? KT.loc + ' seul le voit' : 'personne ne le voit';
  cielSked('k-cmoi', 1, 2, cour); cielSked('k-clui', 3, 4, cour);
  if (kVue === 'globe') return;   // the globe draws itself, at the replay's time
  // The map.
  const m = fondCarte(g('k-carte'), KV), x = m.x;
  empreinte(m, cour[5], cour[6], cour[7]);
  // The ground track, the common window in green, the part already flown darker.
  const P = KT.points.map(p => [p[5], p[6], p[0]]);
  // As marked as « Traces » asks (shared with the globes): wider and more opaque, a light halo under the green.
  const kt = Orbites.tracesActives() / 100, ht = kt < .05 ? 0 : 1 + 2 * kt;
  traceCarte(m, P, 'rgba(30,40,55,' + (.4 + .45 * kt).toFixed(2) + ')', 1 + 2 * kt, [5, 4]);
  if (ht) traceCarte(m, P.filter(p => p[2] >= KT.w.de && p[2] <= KT.w.a), 'rgba(255,255,255,' + (.75 * kt).toFixed(2) + ')', 3 + 3 * kt + 2 * ht);
  traceCarte(m, P.filter(p => p[2] >= KT.w.de && p[2] <= KT.w.a), '#2E9E5B', 3 + 3 * kt);
  traceCarte(m, P.filter(p => p[2] <= cour[0]).concat([[cour[5], cour[6]]]), '#0B6E63', 1.5 + 2.5 * kt);
  // Each station, its line to the satellite while it sees it.
  const station = (st, vu, couleur, nom) => {
    if (vu) { x.strokeStyle = couleur; x.lineWidth = 1.5; x.beginPath(); x.moveTo(m.px(st.lon), m.py(st.lat)); x.lineTo(m.px(cour[6]), m.py(cour[5])); x.stroke(); }
    pointCarte(m, st.lat, st.lon, couleur, 6, nom);
  };
  station(KT.moi, moi, '#FFB454', E && E.indicatif ? E.indicatif : 'Moi');
  station(KT.autre, lui, '#E86FA8', KT.loc);
  pointCarte(m, cour[5], cour[6], moi && lui ? '#5BD68A' : '#3FE0C8', 7, KT.nom);
}
attacheCarte(g('k-carte'), KV, dessineSked, cadreSked, 1);
// The replay on the map or on the globe (the Orbites tab's: its looks and settings, kept with it), as last chosen.
let kVue = 'carte';
try { if (localStorage.getItem('sked-vue') === 'globe' && !window.SATME_TELEPHONE) kVue = 'globe'; } catch (x) {}
if (window.SATME_TELEPHONE) g('k-b-globe').hidden = true;
try { if (localStorage.getItem('sked-video-format') === 'telephone') g('k-video-format').value = 'telephone'; } catch (x) {}
if (window.SATME_TELEPHONE) g('k-video-format').hidden = true;
function vueSked(q) {
  kVue = q;
  try { localStorage.setItem('sked-vue', q); } catch (x) {}
  majVueSked();
}
async function majVueSked() {
  const globe = kVue === 'globe';
  g('k-b-carte').classList.toggle('actif', !globe); g('k-b-globe').classList.toggle('actif', globe);
  g('k-carte').hidden = globe; g('k-globe').hidden = !globe; g('k-reglages').hidden = !globe;
  g('k-anime-l').hidden = !globe; kfFormats();
  txt('k-globe-etat', '');
  if (!globe) { cadreSked(); dessineSked(); return; }
  if (!KT) return;
  reglagesGlobeSked();
  txt('k-globe-etat', 'Chargement du globe…');
  const ok = await Orbites.sked(g('k-globe'), donneesGlobeSked());
  if (kVue !== 'globe') return;
  if (!ok) { kVue = 'carte'; majVueSked(); txt('k-globe-etat', 'Le globe n’a pas pu se charger : le sked est rejoué sur la carte.'); return; }
  txt('k-globe-etat', '');
  dessineSked();
}
/** The window as the globe takes it: the track [t, lat, lon, alt], both stations, the replay's clock. */
function donneesGlobeSked() {
  return { id: 'sked:' + KT.id, sat: KT.nom, points: KT.points.map(p => [p[0], p[5], p[6], p[7]]), de: KT.w.de, a: KT.w.a,
    moi: { lat: KT.moi.lat, lon: KT.moi.lon, indicatif: E && E.indicatif ? E.indicatif : 'Moi', locator: E && E.locator ? E.locator : '' },
    autre: { lat: KT.autre.lat, lon: KT.autre.lon, locator: KT.loc }, horloge: () => KT ? instantSked(kF)[0] : Date.now() };
}
/** The globe's settings, the Orbites tab's own (shared with it): look, camera, details, cities, names, landmarks. */
function reglagesGlobeSked() {
  const box = g('k-reglages-c'); box.innerHTML = '';
  const choix = (lib, cls, l, val, change, titre) => {
    const lab = document.createElement('label'), s = document.createElement('select');
    if (cls) s.className = cls; if (titre) lab.title = titre;
    l.forEach(c => { const o = document.createElement('option'); o.value = c[0]; o.textContent = c[1]; s.appendChild(o); });
    s.value = String(val); s.onchange = () => change(s.value);
    lab.append(document.createTextNode(lib + ' '), s); box.appendChild(lab);
  };
  choix('Rendu', 'ob-style-choix', Orbites.styles(), Orbites.styleActif(), q => Orbites.style(q));
  choix('Caméra', 'ob-cam-choix', [['espace', 'les deux stations'], ['poursuite', 'poursuite du satellite'], ['sol', 'depuis ma station'], ['satellite', 'vue du satellite']], Orbites.cameraActive(),
    q => { Orbites.camera(q); Orbites.skedRecadre(); }, 'Glisser le globe le libère ; double-clic : le recadrer');
  choix('Détails', '', [['0', 'simples'], ['1', 'normaux'], ['2', 'riches']], Orbites.detailActif(), q => Orbites.detail(+q), 'Villes, montagnes, monuments et décor du dessin animé');
  choix('Villes', '', [['toutes', 'toutes'], ['capitales', 'capitales'], ['aucune', 'aucune']], Orbites.villesActives(), q => Orbites.villes(q));
  choix('Noms', '', [['nom', 'nom'], ['drapeau', 'drapeau'], ['nomdrapeau', 'nom et drapeau']], Orbites.etiquettesActives(), q => Orbites.etiquettes(q));
  choix('Monuments', 'ob-mon-choix', [['aucun', 'aucun'], ['principaux', 'principaux'], ['tous', 'tous']], Orbites.monumentsActifs(), q => Orbites.monuments(q));
  choix('Taille', 'ob-montaille-choix', [['0.7', 'petite'], ['1', 'normale'], ['1.6', 'grande'], ['2.4', 'très grande']], Orbites.monumentsTailleActive(), q => Orbites.monumentsTaille(+q),
    'La taille des monuments (plus grands : lisibles de loin)');
  box.appendChild(rangeTraces());
  box.appendChild(rangeTransparence());
  const ty = document.createElement('div'); ty.className = 'k-montypes'; box.appendChild(ty); Orbites.typesMonuments(ty);
}
/** « Transparence » 0 (opaque) … 80 %: the globe lets the orbits and satellites behind the Earth show; shared by the globes. */
function rangeTransparence() {
  const l = document.createElement('label'), r = document.createElement('input');
  r.type = 'range'; r.min = 0; r.max = 80; r.step = 5; r.className = 'ob-transparence-choix'; r.value = String(Orbites.transparenceActive());
  r.setAttribute('aria-label', 'Transparence du globe : opaque à très transparent'); l.title = 'Le globe transparent : ce qui est derrière la Terre se voit (à gauche opaque)';
  r.oninput = () => Orbites.transparence(+r.value);
  l.append(document.createTextNode('Transparence '), r); return l;
}
/** « Traces » 0 (discreet) … 100 (very marked): the ground tracks, shared by the globes and the maps; the Sked's map follows. */
function rangeTraces() {
  const l = document.createElement('label'), r = document.createElement('input');
  r.type = 'range'; r.min = 0; r.max = 100; r.step = 5; r.className = 'ob-traces-choix'; r.value = String(Orbites.tracesActives());
  r.setAttribute('aria-label', 'Traces au sol : discrètes à très marquées'); l.title = 'Les traces au sol : de discrètes (à gauche) à très marquées';
  r.oninput = () => { Orbites.traces(+r.value); dessineSked(); };
  l.append(document.createTextNode('Traces '), r); return l;
}
// ------------------------------------------------- skeds ticked: planned, exported, shared (SatMe-PC)
function kCoche(i, on) { if (on) kSel.add(i); else kSel.delete(i); kMajSel(); }
function kCocheTout(on) { kSel = on ? new Set(K.map((w, i) => i)) : new Set(); kRendListe(); }
let kTexteT = '', kTexteMinuterie = 0;
function kMajSel() {
  if (!kPlus()) return;
  const n = kSel.size;
  txt('k-nsel', n + ' coché' + (n > 1 ? 's' : ''));
  g('k-tout').checked = n > 0 && n === K.length; g('k-tout').indeterminate = n > 0 && n < K.length;
  g('k-planifie').disabled = !n;
  ['k-pdf', 'k-png', 'k-ics', 'k-copie', 'k-fichier', 'k-imprime', 'k-wa', 'k-x', 'k-cwa', 'k-cx'].forEach(i => g(i).disabled = !K.length);
  clearTimeout(kTexteMinuterie); if (K.length) kTexteMinuterie = setTimeout(kTextes, 300);
}
/** The skeds an output is for: those ticked, else every window listed. */
function kChoisis(l) { const k = l || (kSel.size ? [...kSel].sort((a, b) => a - b) : K.map((w, i) => i)); return k.map(i => K[i]).filter(Boolean); }
function kZone() { return typeof plZ === 'function' ? plZ() : (Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'); }
function kQ(l) {
  return 'sel=' + kChoisis(l).map(w => w.catnum + ':' + w.de + ':' + w.a).join(',') + '&loc=' + enc(kLoc) + '&ind=' + enc(v('k-ind').toUpperCase()) +
    '&note=' + enc(v('k-note')) + '&tz=' + enc(kZone()) + '&minEl=' + enc(v('k-min')) + (kPeriode ? '&de=' + kPeriode[0] + '&a=' + kPeriode[1] : '');
}
async function kPlanifie(l) {
  const k = l || [...kSel];
  if (!k.length) { txt('k-plan-etat', 'coche au moins un sked'); return; }
  txt('k-plan-etat', '…');
  const j = await post('api/agenda/skeds?' + kQ(k) + '&avance=' + enc(v('k-avance')));
  if (!j || !j.ok) { txt('k-plan-etat', j && j.erreur ? j.erreur : 'échec'); return; }
  if (g('k-info').open && g('k-info-etat')) txt('k-info-etat', j.ajoutes ? 'mis à l’agenda' : 'déjà à l’agenda');
  txt('k-plan-etat', j.ajoutes + ' mis à l’agenda' + (j.deja ? ' · ' + j.deja + ' déjà présent' + (j.deja > 1 ? 's' : '') : '') + (j.perdus ? ' · ' + j.perdus + ' introuvable' + (j.perdus > 1 ? 's' : '') : ''));
  setTimeout(() => txt('k-plan-etat', ''), 8000);
}
async function kTextes() {
  let j = null;
  try { j = await (await fetch('api/skeds/export?' + kQ())).json(); } catch (x) {}
  if (!j || !j.ok) { kTexteT = ''; txt('k-texte', j && j.erreur ? j.erreur : ''); return; }
  kTexteT = j.texte; g('k-texte').textContent = j.texte;
  g('k-t-wa').value = j.partage.wa; g('k-t-x').value = j.partage.x; kNx();
}
function kNx() { const n = [...g('k-t-x').value].length; txt('k-nx', n + '/280 pour X'); g('k-nx').style.color = n > 280 ? 'var(--rouge, #d33)' : ''; }
function kEtat(t) { txt('k-copie-etat', t); setTimeout(() => txt('k-copie-etat', ''), 4000); }
// The Planning's outputs: its sheet (PDF, PNG), the text copied, saved or printed, the share pages opened prefilled; nothing sent from here.
function kFiche(f, l) { if (K.length && !window.open('api/skeds/fiche.' + f + '?' + kQ(l) + (f === 'png' ? '&dl=1' : ''), '_blank')) kEtat('fenêtre bloquée par le navigateur'); }
function kIcs() {
  if (!K.length) return;
  const a = document.createElement('a'); a.href = 'api/skeds.ics?' + kQ(); a.download = ''; document.body.appendChild(a); a.click(); a.remove();
}
async function kPret2() { if (!kTexteT) await kTextes(); return kTexteT; }
async function kCopie() { const t = await kPret2(); kEtat(t && (await ckCopieTexte(t)) ? 'copié' : 'copie impossible : ouvre « Textes » et copie à la main'); }
async function kFichier() { const t = await kPret2(); if (t) enregistreTexte('skeds-' + kLoc + '.txt', t); }
async function kImprime() { const t = await kPret2(); if (t && !imprimeTexte('Skeds satellites', t)) kEtat('fenêtre bloquée par le navigateur'); }
async function kPartage(k) { await kPret2(); if (!partagePrerempli(k, g(k === 'wa' ? 'k-t-wa' : 'k-t-x').value)) kEtat('fenêtre bloquée par le navigateur'); }
async function kCopieTexte(k) { await kPret2(); kEtat((await ckCopieTexte(g(k === 'wa' ? 'k-t-wa' : 'k-t-x').value)) ? 'copié' : 'copie impossible : copie à la main dans « Textes »'); }
// ------------------------------------------------- one window in full, over the page (Escape closes it)
let kInfoI = -1;
const kU = t => new Date(t).toISOString().slice(11, 16);
const kKhz = hz => (hz > 0 ? '+' : hz < 0 ? '−' : '') + Math.abs(hz / 1000).toFixed(1);
async function kInfo(i) {
  const w = K[i]; if (!w) return;
  kInfoI = i;
  txt('k-info-t', (w.sat || '') + ' · ' + jourHeure(w.de) + ' → ' + hm(w.a)); txt('k-info-s', '');
  g('k-info-c').innerHTML = '<div class="petit" style="margin-top:8px">calcul…</div>';
  if (!g('k-info').open) g('k-info').showModal();
  let j = null;
  try { j = await (await fetch('api/sked/detail?catnum=' + w.catnum + '&loc=' + enc(kLoc) + '&ind=' + enc(v('k-ind').toUpperCase()) + '&de=' + w.de + '&a=' + w.a)).json(); } catch (x) {}
  if (kInfoI !== i) return;
  if (!j || !j.ok) { g('k-info-c').innerHTML = '<div class="etat">' + esc(j && j.erreur ? j.erreur : 'échec') + '</div>'; return; }
  g('k-info-c').innerHTML = kInfoHtml(j, i);
}
function kInfoHtml(j, i) {
  const moiN = (E && E.indicatif ? E.indicatif : 'Moi') + (E && E.locator ? ' · ' + E.locator : ''), luiN = (j.lui.indicatif ? j.lui.indicatif + ' · ' : '') + j.lui.locator;
  const h = t => hm(t) + '<span class="k-u">' + kU(t) + ' UTC</span>';
  const m = j.moiCote, l = j.luiCote, c = j.commune;
  txt('k-info-s', ' · fenêtre ' + duree(j.a - j.de) + ' · ' + j.distanceKm + ' km entre les stations');
  const ligne = (n, a, b) => '<tr><th>' + n + '</th><td>' + a + '</td><td>' + b + '</td></tr>';
  let t = '<div class="k-info-g"><div><table><tr><th></th><th>' + esc(moiN) + '</th><th>' + esc(luiN) + '</th></tr>' +
    ligne('AOS', h(m.aos), h(l.aos)) + ligne('TCA', h(m.tca), h(l.tca)) + ligne('LOS', h(m.los), h(l.los)) +
    ligne('Durée', duree(m.los - m.aos), duree(l.los - l.aos)) + ligne('Él. max', m.elMax + '°', l.elMax + '°') +
    ligne('Az AOS · TCA · LOS', m.azAos + '° · ' + m.azTca + '° · ' + m.azLos + '°', l.azAos + '° · ' + l.azTca + '° · ' + l.azLos + '°') +
    ligne('Fenêtre commune', h(j.de) + ' → ' + h(j.a), duree(j.a - j.de) + ' · ' + j.distanceKm + ' km') +
    ligne('Dans la fenêtre', 'max ' + j.elMoiFenetre + '° · az ' + c.azAos + '° → ' + c.azLos + '°', 'max ' + j.elLuiFenetre + '°') + '</table>';
  const D = j.doppler, montee = j.refMonteeHz > 0;
  t += '<table style="margin-top:8px"><tr><th>Doppler (kHz)</th>' + D.map(x => '<th>' + x.nom + ' ' + hm(x.t) + '</th>').join('') + '</tr>' +
    '<tr><th>↓ moi</th>' + D.map(x => '<td>' + kKhz(x.moi) + '<span class="k-u">' + mhz(j.refHz + x.moi) + '</span></td>').join('') + '</tr>' +
    '<tr><th>↓ lui</th>' + D.map(x => '<td>' + kKhz(x.lui) + '<span class="k-u">' + mhz(j.refHz + x.lui) + '</span></td>').join('') + '</tr>' +
    (montee ? '<tr><th>↑ moi</th>' + D.map(x => '<td>' + kKhz(x.montee) + '<span class="k-u">' + mhz(j.refMonteeHz + x.montee) + '</span></td>').join('') + '</tr>' : '') + '</table>';
  t += '<div class="petit" style="margin-top:6px">' + (j.exemple ? 'Doppler à titre d’exemple sur ↓ ' + mhz(j.refHz) + ' MHz (aucune descente connue)' : 'Descente ↓ ' + mhz(j.refHz) + ' MHz (' + esc(j.refNom) + ')' + (montee ? ' · montée ↑ ' + mhz(j.refMonteeHz) + ' MHz' : '')) + '</div>';
  t += '<div class="petit" style="margin-top:4px"><b>Fréquences :</b> ' + (j.frequences.length ? j.frequences.map(esc).join(' · ') : 'aucune connue') + '</div></div>';
  t += '<div><div class="k-info-ciels"><div><div class="petit">' + esc(moiN) + '</div>' + kCielMini(j.cielMoi, j.de, j.a) + '</div><div><div class="petit">' + esc(luiN) + '</div>' + kCielMini(j.cielLui, j.de, j.a) + '</div></div>' +
    '<div class="petit" style="margin-top:6px">Mon Doppler pendant la fenêtre</div>' + kCourbeDoppler(j.courbe) + '</div></div>';
  t += '<div class="k-info-bas"><button onclick="g(\'k-info\').close(); rejoueSked(' + i + ')">▶ Rejouer</button><button class="primaire" onclick="kPlanifie([' + i + '])">📅 Planifier ce sked</button>' +
    '<button onclick="kFiche(\'pdf\', [' + i + '])">Fiche PDF</button><span class="petit" id="k-info-etat"></span><button style="margin-left:auto" onclick="g(\'k-info\').close()">Fermer</button></div>';
  return t;
}
/** A small polar plot: the whole pass, the common window in green, AOS marked. */
function kCielMini(P, de, a) {
  let s = '<svg viewBox="-112 -112 224 224">';
  for (const el of [0, 30, 60]) s += '<circle r="' + (100 * (1 - el / 90)) + '" fill="none" stroke="#22303B"/>';
  s += '<line x1="-100" y1="0" x2="100" y2="0" stroke="#22303B"/><line x1="0" y1="-100" x2="0" y2="100" stroke="#22303B"/>';
  for (const [t, x, y] of [['N', 0, -103], ['E', 104, 4], ['S', 0, 110], ['O', -104, 4]]) s += '<text x="' + x + '" y="' + y + '" fill="#9AA7B4" font-size="8" text-anchor="middle">' + t + '</text>';
  const pts = P.filter(p => p[2] >= 0), com = pts.filter(p => p[0] >= de && p[0] <= a);
  const ligne = (l, c, w) => l.length > 1 ? '<polyline fill="none" stroke="' + c + '" stroke-width="' + w + '" points="' + l.map(p => polaire(p[1], p[2]).map(x => x.toFixed(1)).join(',')).join(' ') + '"/>' : '';
  s += ligne(pts, 'rgba(63,224,200,.5)', 1.4) + ligne(com, '#5BD68A', 3);
  if (pts.length) { const q = polaire(pts[0][1], pts[0][2]); s += '<circle cx="' + q[0].toFixed(1) + '" cy="' + q[1].toFixed(1) + '" r="3.5" fill="#3FE0C8"/><text x="' + q[0].toFixed(1) + '" y="' + (q[1] - 5).toFixed(1) + '" fill="#3FE0C8" font-size="8" text-anchor="middle">AOS</text>'; }
  return s + '</svg>';
}
/** My downlink's Doppler shift over the window, its zero dashed. */
function kCourbeDoppler(C) {
  if (C.length < 2) return '';
  const t0 = C[0][0], t1 = C[C.length - 1][0], amp = Math.max(500, ...C.map(p => Math.abs(p[1])));
  const X = t => 4 + (t - t0) / Math.max(1, t1 - t0) * 292, Y = hz => 35 - hz / amp * 30;
  return '<svg class="k-info-dop" viewBox="0 0 300 70" preserveAspectRatio="none"><line x1="0" y1="35" x2="300" y2="35" stroke="#22303B" stroke-dasharray="3 3"/>' +
    '<polyline fill="none" stroke="#3FE0C8" stroke-width="2" vector-effect="non-scaling-stroke" points="' + C.map(p => X(p[0]).toFixed(1) + ',' + Y(p[1]).toFixed(1)).join(' ') + '"/></svg>' +
    '<div class="petit" style="display:flex;justify-content:space-between"><span>' + hm(t0) + ' · ' + kKhz(C[0][1]) + ' kHz</span><span>0 en pointillés</span><span>' + hm(t1) + ' · ' + kKhz(C[C.length - 1][1]) + ' kHz</span></div>';
}"""
}
